package egovframework.haengjeongnuli.epetition;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * KISA RootCA 4 받기.
 *
 * <p>지금 쓰이는 공동인증서 대부분은 KISA RootCA 4 아래 인증기관이 발급했다. KISA 누리집의 신뢰목록이 점검 중이라
 * 파일로 받을 수 없어, 공인 인증기관 디렉터리(LDAP, KISA 규격 KCAC.TS.LDAP)에 게시된 RootCA 4 를 받는다.
 * LDAP 은 암호화되지 않으므로 공개된 SHA-256 지문과 같을 때만 쓴다(자체 서명도 확인).
 */
public final class NpkiRootCa4 {

    private static final Logger LOG = LoggerFactory.getLogger(NpkiRootCa4.class);

    /** KISA RootCA 4 (RSA) SHA-256 지문. 공동인증서 이용기관 안내(KOICA 파트너 협업 시스템, Edu007)에 같은 값으로 게시됨 */
    public static final String SHA256 = "A002FF556C601863B08B9AA33A8E6666E97E72BBE552F66EB9F2395C68C7BC98";

    static final String DN = "CN=KISA-RootCA-4,OU=Korea-Certification-Authority-Central,O=KISA,C=KR";

    /** 다섯 공인 인증기관 디렉터리 (RootCA 5 인증기관 인증서의 CRL 배포지점에 적힌 주소) */
    static final List<String> DIRECTORIES = List.of(
            "ldap://ldap.signgate.com:389", "ldap://ds.yessign.or.kr:389", "ldap://dir.signkorea.com:389",
            "ldap://dir.crosscert.com:389", "ldap://ldap.tradesign.net:389");

    public static final String FILE = "KISA_RootCA_4.der";

    private NpkiRootCa4() {}

    /** 받은 바이트가 진짜 KISA RootCA 4 인지 (지문 + 자체 서명). 맞으면 인증서, 아니면 null */
    public static X509Certificate accept(byte[] der) {
        try {
            String fp = HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(der));
            if (!SHA256.equals(fp)) return null;
            X509Certificate c = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
            c.verify(c.getPublicKey());
            return c;
        } catch (Exception e) {
            return null;
        }
    }

    public interface Fetch {
        byte[] get(String ldapUrl) throws Exception;
    }

    /** 신뢰 폴더에 RootCA 4 가 없으면 디렉터리에서 받아 저장. 저장(또는 이미 있음)한 인증서, 못 받으면 null */
    public static X509Certificate ensure(Path trustDir, Fetch fetch) {
        Path f = trustDir.resolve(FILE);
        try {
            if (Files.isRegularFile(f)) return accept(Files.readAllBytes(f));
        } catch (Exception e) {
            return null;
        }
        for (String d : DIRECTORIES) {
            for (String attr : List.of("cACertificate;binary", "caCertificate")) {
                String url = d + "/" + DN + "?" + attr;
                try {
                    X509Certificate c = accept(fetch.get(url));
                    if (c != null) {
                        Files.write(f, c.getEncoded());
                        LOG.info("KISA RootCA 4 를 {} 에서 받아 {} 에 저장했습니다 (SHA-256 지문 확인)", d, f);
                        return c;
                    }
                    LOG.warn("KISA RootCA 4: {} 에서 받은 인증서의 지문이 맞지 않아 버림", d);
                } catch (Exception e) {
                    LOG.info("KISA RootCA 4: {} 에서 받지 못함: {}", url, e.toString());
                }
            }
        }
        LOG.warn("KISA RootCA 4 를 받지 못했습니다. 인증기관 디렉터리(LDAP 389) 접속을 확인하거나 {} 를 직접 넣어 주세요.", f);
        return null;
    }
}
