package egovframework.haengjeongnuli.epetition;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertPathValidator;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateFactory;
import java.security.cert.PKIXParameters;
import java.security.cert.PKIXRevocationChecker;
import java.security.cert.TrustAnchor;
import java.security.cert.X509CRL;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumSet;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.naming.Context;
import javax.naming.directory.Attribute;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 공동인증서 폐지·효력정지 확인.
 *
 * <ol>
 * <li>OCSP: 인증서의 '기관 정보 접근(AIA)'에 적힌 OCSP 주소로 묻는다 (JDK 표준 검증기).</li>
 * <li>CRL: OCSP 로 답을 못 받으면 '폐지목록 배포지점(CRLDP)'의 http·ldap 주소에서 폐지목록을 받아 확인한다.
 *     받은 목록은 발급기관 서명과 다음 갱신일을 확인하고, 다음 갱신일까지 메모리에 둔다.</li>
 * </ol>
 * 발급기관 인증서는 haengjeongnuli.npki.trust-dir 에 있는 것을 먼저 쓰고, 없으면 AIA 의 caIssuers 주소에서 받아 서명을 확인한다.
 *
 * <p>haengjeongnuli.npki.revocation: off(확인 안 함) | soft(폐지면 거절, 확인을 못 하면 통과·기록, 기본) | strict(확인 못 하면 거절)
 */
@Component
public class NpkiRevocation {

    private static final Logger log = LoggerFactory.getLogger(NpkiRevocation.class);

    public enum Status { GOOD, REVOKED, UNKNOWN }

    public record Result(Status status, String via, String detail) {
        public boolean revoked() { return status == Status.REVOKED; }
    }

    public enum Mode { OFF, SOFT, STRICT }

    private static final String OID_AIA = "1.3.6.1.5.5.7.1.1";
    private static final String OID_CRLDP = "2.5.29.31";
    private static final String OID_OCSP = "1.3.6.1.5.5.7.48.1";
    private static final String OID_CA_ISSUERS = "1.3.6.1.5.5.7.48.2";

    private final Mode mode;
    private final int timeoutMs;
    private final Map<String, X509CRL> crlCache = new ConcurrentHashMap<>();
    private final Map<String, X509Certificate> issuerCache = new ConcurrentHashMap<>();
    /** 확인 결과 (발급기관+일련번호 → 결과, 만료 시각). 같은 인증서로 잇달아 발급할 때 다시 묻지 않는다 */
    private final Map<String, Object[]> resultCache = new ConcurrentHashMap<>();
    /** 응답하지 않은 주소 → 다시 물어볼 시각. 그동안은 기다리지 않고 건너뛴다 (매번 시간 초과만큼 늦어지지 않게) */
    private final Map<String, Long> downUntil = new ConcurrentHashMap<>();
    static final long RESULT_TTL_MS = 10 * 60_000L;
    static final long DOWN_MS = 10 * 60_000L;

    private boolean down(String key) {
        Long t = downUntil.get(key);
        if (t == null) return false;
        if (t > System.currentTimeMillis()) return true;
        downUntil.remove(key);
        return false;
    }

    /** 기억한 결과와 '응답 없음' 표시를 지운다 (시험용, 설정 바꾼 뒤) */
    public void forget() {
        resultCache.clear();
        downUntil.clear();
    }

    private void markDown(String key) {
        downUntil.put(key, System.currentTimeMillis() + DOWN_MS);
    }

    public NpkiRevocation(@Value("${haengjeongnuli.npki.revocation:soft}") String mode,
                          @Value("${haengjeongnuli.npki.revocation-timeout-ms:3000}") int timeoutMs) {
        this.mode = switch (mode == null ? "" : mode.trim().toLowerCase()) {
            case "off" -> Mode.OFF;
            case "strict" -> Mode.STRICT;
            default -> Mode.SOFT;
        };
        this.timeoutMs = Math.max(500, timeoutMs);
        // JDK OCSP 검증기의 응답 대기 (초). 이미 정해져 있으면 그대로 둔다
        if (System.getProperty("com.sun.security.ocsp.timeout") == null)
            System.setProperty("com.sun.security.ocsp.timeout", String.valueOf(Math.max(1, this.timeoutMs / 1000)));
    }

    public Mode mode() { return mode; }

    /** 폐지 여부. anchors: 신뢰하는 인증기관 인증서 (없으면 AIA 에서 받음) */
    public Result check(X509Certificate cert, Set<TrustAnchor> anchors) {
        if (mode == Mode.OFF) return new Result(Status.UNKNOWN, "off", "폐지 확인을 끈 상태");
        String key = cert.getIssuerX500Principal().getName() + "#" + cert.getSerialNumber().toString(16);
        Object[] hit = resultCache.get(key);
        if (hit != null && (long) hit[1] > System.currentTimeMillis()) return (Result) hit[0];
        Result r = checkNow(cert, anchors);
        if (r.status() != Status.UNKNOWN) {
            if (resultCache.size() > 5000) resultCache.clear();
            resultCache.put(key, new Object[] {r, System.currentTimeMillis() + RESULT_TTL_MS});
        }
        return r;
    }

    private Result checkNow(X509Certificate cert, Set<TrustAnchor> anchors) {
        X509Certificate issuer = issuerOf(cert, anchors);
        if (issuer == null) return new Result(Status.UNKNOWN, "-", "발급기관 인증서를 찾지 못함");
        List<String> notes = new ArrayList<>();
        Uris aia = uris(cert, OID_AIA);
        if (!aia.ocsp.isEmpty()) {
            String ok = "ocsp:" + aia.ocsp.get(0);
            if (down(ok)) {
                notes.add("OCSP 최근 응답 없음, 건너뜀");
            } else {
                Result r = ocsp(cert, issuer);
                if (r.status() != Status.UNKNOWN) return r;
                markDown(ok);
                notes.add(r.detail());
            }
        }
        for (String url : uris(cert, OID_CRLDP).all) {
            if (down("crl:" + url)) {
                notes.add("CRL 최근 받지 못함, 건너뜀 " + url);
                continue;
            }
            try {
                X509CRL crl = crl(url, issuer);
                if (crl == null) {
                    notes.add("CRL 기한 지남 " + url);
                    continue;
                }
                return crl.isRevoked(cert)
                        ? new Result(Status.REVOKED, "CRL", "폐지목록에 있음")
                        : new Result(Status.GOOD, "CRL", "폐지목록에 없음");
            } catch (Exception e) {
                markDown("crl:" + url);
                notes.add("CRL " + url + " " + e.getClass().getSimpleName());
            }
        }
        if (aia.ocsp.isEmpty() && uris(cert, OID_CRLDP).all.isEmpty()) notes.add("인증서에 OCSP·CRL 주소가 없음");
        return new Result(Status.UNKNOWN, "-", String.join("; ", notes));
    }

    /* ------------------------------------------------------------------ OCSP (JDK) */

    private Result ocsp(X509Certificate cert, X509Certificate issuer) {
        try {
            CertPathValidator v = CertPathValidator.getInstance("PKIX");
            PKIXRevocationChecker rc = (PKIXRevocationChecker) v.getRevocationChecker();
            rc.setOptions(EnumSet.of(PKIXRevocationChecker.Option.ONLY_END_ENTITY, PKIXRevocationChecker.Option.NO_FALLBACK));
            PKIXParameters params = new PKIXParameters(Set.of(new TrustAnchor(issuer, null)));
            params.setRevocationEnabled(true);
            params.addCertPathChecker(rc);
            v.validate(CertificateFactory.getInstance("X.509").generateCertPath(List.of(cert)), params);
            return new Result(Status.GOOD, "OCSP", "정상");
        } catch (CertPathValidatorException e) {
            if (e.getReason() == CertPathValidatorException.BasicReason.REVOKED)
                return new Result(Status.REVOKED, "OCSP", "폐지·효력정지된 인증서");
            return new Result(Status.UNKNOWN, "OCSP", "OCSP 응답 없음(" + e.getReason() + ")");
        } catch (Exception e) {
            return new Result(Status.UNKNOWN, "OCSP", "OCSP 오류(" + e.getClass().getSimpleName() + ")");
        }
    }

    /* ------------------------------------------------------------------ CRL */

    private X509CRL crl(String url, X509Certificate issuer) throws Exception {
        X509CRL cached = crlCache.get(url);
        Date now = new Date();
        if (cached != null && cached.getNextUpdate() != null && cached.getNextUpdate().after(now)) return cached;
        byte[] der = url.startsWith("ldap") ? ldap(url, "certificateRevocationList;binary") : http(url, 20 * 1024 * 1024);
        X509CRL crl = (X509CRL) CertificateFactory.getInstance("X.509").generateCRL(new ByteArrayInputStream(der));
        crl.verify(issuer.getPublicKey());
        if (!crl.getIssuerX500Principal().equals(issuer.getSubjectX500Principal())) throw new IllegalStateException("CRL 발급자 다름");
        if (crl.getNextUpdate() != null && crl.getNextUpdate().before(now)) return null;
        crlCache.put(url, crl);
        return crl;
    }

    /* ------------------------------------------------------------------ 발급기관 인증서 */

    /** 인증서의 AIA(caIssuers) 주소에서 발급기관 인증서를 받아 서명을 확인해 돌려줌. 못 받으면 null */
    public X509Certificate issuerFromAia(X509Certificate cert) {
        return issuerOf(cert, Set.of());
    }

    /** ldap://host:port/dn?attr 에서 인증서 바이트 (기본 속성 cACertificate;binary) */
    public byte[] ldapGet(String url) throws Exception {
        return ldap(url, "cACertificate;binary");
    }

    private X509Certificate issuerOf(X509Certificate cert, Set<TrustAnchor> anchors) {
        for (TrustAnchor a : anchors) {
            X509Certificate c = a.getTrustedCert();
            if (c != null && c.getSubjectX500Principal().equals(cert.getIssuerX500Principal()) && signs(c, cert)) return c;
        }
        for (String url : uris(cert, OID_AIA).caIssuers) {
            X509Certificate c = issuerCache.get(url);
            if (c == null && down("aia:" + url)) continue;
            try {
                if (c == null) {
                    byte[] der = url.startsWith("ldap") ? ldap(url, "cACertificate;binary") : http(url, 64 * 1024);
                    c = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
                }
                if (c.getSubjectX500Principal().equals(cert.getIssuerX500Principal()) && signs(c, cert)) {
                    issuerCache.put(url, c);
                    return c;
                }
            } catch (Exception e) {
                markDown("aia:" + url);
                log.info("공동인증서 발급기관 인증서를 받지 못함 {}: {}", url, e.toString());
            }
        }
        return null;
    }

    private static boolean signs(X509Certificate issuer, X509Certificate cert) {
        try {
            cert.verify(issuer.getPublicKey());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /* ------------------------------------------------------------------ 받기 */

    private byte[] http(String url, int max) throws Exception {
        HttpURLConnection c = (HttpURLConnection) URI.create(url).toURL().openConnection();
        c.setConnectTimeout(timeoutMs);
        c.setReadTimeout(timeoutMs);
        c.setInstanceFollowRedirects(false);
        if (c.getResponseCode() != 200) throw new IllegalStateException("HTTP " + c.getResponseCode());
        try (InputStream in = c.getInputStream()) {
            byte[] b = in.readNBytes(max + 1);
            if (b.length > max) throw new IllegalStateException("너무 큼");
            return b;
        }
    }

    /** ldap://host:port/dn?attr 에서 바이너리 속성 하나 (KISA 규격 디렉터리) */
    private byte[] ldap(String url, String defaultAttr) throws Exception {
        URI u = URI.create(url.replace(" ", "%20"));
        String dn = URLDecoder.decode(u.getRawPath() == null ? "" : u.getRawPath().replaceFirst("^/", ""), StandardCharsets.UTF_8);
        String attr = u.getRawQuery() != null && !u.getRawQuery().isBlank()
                ? URLDecoder.decode(u.getRawQuery().split("\\?")[0], StandardCharsets.UTF_8) : defaultAttr;
        Hashtable<String, String> env = new Hashtable<>();
        env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.ldap.LdapCtxFactory");
        env.put(Context.PROVIDER_URL, "ldap://" + u.getHost() + ":" + (u.getPort() > 0 ? u.getPort() : 389));
        env.put("com.sun.jndi.ldap.connect.timeout", String.valueOf(timeoutMs));
        env.put("com.sun.jndi.ldap.read.timeout", String.valueOf(timeoutMs));
        env.put("java.naming.ldap.attributes.binary", attr + " " + attr.replace(";binary", ""));
        DirContext ctx = new InitialDirContext(env);
        try {
            Attribute a = ctx.getAttributes(dn, new String[] {attr}).get(attr);
            if (a == null) a = ctx.getAttributes(dn, new String[] {attr.replace(";binary", "")}).get(attr.replace(";binary", ""));
            if (a == null || !(a.get() instanceof byte[] b)) throw new IllegalStateException("LDAP 속성 없음 " + attr);
            return b;
        } finally {
            ctx.close();
        }
    }

    /* ------------------------------------------------------------------ 확장에서 주소 꺼내기 */

    static final class Uris {
        final List<String> ocsp = new ArrayList<>();
        final List<String> caIssuers = new ArrayList<>();
        final List<String> all = new ArrayList<>();
    }

    static Uris uris(X509Certificate cert, String oid) {
        Uris out = new Uris();
        byte[] ext = cert.getExtensionValue(oid);
        if (ext == null) return out;
        try {
            Der outer = Der.read(ext, 0);
            byte[] inner = java.util.Arrays.copyOfRange(ext, outer.body, outer.end);
            walk(inner, 0, inner.length, null, out);
        } catch (RuntimeException e) {
            // 모양이 이상한 확장은 없는 것으로
        }
        return out;
    }

    /** DER 를 훑으며 URI(GeneralName [6]) 를 모은다. AIA 의 AccessDescription 이면 방법(OID)에 따라 나눈다 */
    private static void walk(byte[] b, int from, int to, String method, Uris out) {
        int o = from;
        while (o < to) {
            Der d = Der.read(b, o);
            if (d.tag == 0x30 && d.end - d.body > 2 && b[d.body] == 0x06) {
                Der first = Der.read(b, d.body);
                String m = oid(b, first.body, first.end);
                if (OID_OCSP.equals(m) || OID_CA_ISSUERS.equals(m)) {
                    walk(b, first.end, d.end, m, out);
                    o = d.end;
                    continue;
                }
            }
            if (d.tag == (byte) 0x86) {
                String uri = new String(b, d.body, d.end - d.body, StandardCharsets.US_ASCII);
                if (uri.startsWith("http://") || uri.startsWith("https://") || uri.startsWith("ldap://")) {
                    out.all.add(uri);
                    if (OID_OCSP.equals(method)) out.ocsp.add(uri);
                    if (OID_CA_ISSUERS.equals(method)) out.caIssuers.add(uri);
                }
            } else if ((d.tag & 0x20) != 0) {
                walk(b, d.body, d.end, method, out);
            }
            o = d.end;
        }
    }

    private static String oid(byte[] b, int from, int to) {
        StringBuilder s = new StringBuilder();
        int first = b[from] & 0xff;
        s.append(first / 40).append('.').append(first % 40);
        long v = 0;
        for (int i = from + 1; i < to; i++) {
            v = (v << 7) | (b[i] & 0x7f);
            if ((b[i] & 0x80) == 0) {
                s.append('.').append(v);
                v = 0;
            }
        }
        return s.toString();
    }

    private record Der(byte tag, int body, int end) {
        static Der read(byte[] b, int o) {
            byte tag = b[o];
            int len = b[o + 1] & 0xff;
            int hl = 2;
            if ((len & 0x80) != 0) {
                int n = len & 0x7f;
                if (n < 1 || n > 4) throw new IllegalArgumentException("DER");
                len = 0;
                for (int i = 0; i < n; i++) len = (len << 8) | (b[o + 2 + i] & 0xff);
                hl = 2 + n;
            }
            if (o + hl + len > b.length) throw new IllegalArgumentException("DER");
            return new Der(tag, o + hl, o + hl + len);
        }
    }
}
