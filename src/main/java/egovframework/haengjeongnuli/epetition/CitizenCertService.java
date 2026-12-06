package egovframework.haengjeongnuli.epetition;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertPathValidator;
import java.security.cert.CertificateFactory;
import java.security.cert.PKIXParameters;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import egovframework.haengjeongnuli.civil.service.CertDocService;
import egovframework.haengjeongnuli.civil.service.CertIssueVO;
import egovframework.haengjeongnuli.civil.service.CertService;
import egovframework.haengjeongnuli.civil.service.PersonRegService;
import egovframework.haengjeongnuli.civil.service.PersonVO;
import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.hwp.HwpFormService;
import egovframework.haengjeongnuli.cmm.hwp.HwpFormVO;

/**
 * 전자민원 국민 공동인증서(NPKI).
 *
 * <p>국민은 갖고 있는 공동인증서(signCert.der + signPri.key)를 브라우저에서 열어 서명한다. 개인키와 인증서 비밀번호는
 * 브라우저 밖으로 나오지 않고, 이 서버는 인증서(공개 정보)와 서명값만 받는다.
 *
 * <ol>
 * <li>창구: 직원이 신분증으로 본인을 확인한 뒤 행정등록부 기록에서 1회용 '공동인증서 연결코드'(24시간)를 만들어 준다.</li>
 * <li>전자민원: 회원이 행정등록번호 + 연결코드를 넣고 공동인증서로 서명하면, 인증서 소유자 이름이 행정등록부 이름과 같을 때
 *     그 인증서(지문)를 회원·행정등록부 기록에 연결한다.</li>
 * <li>발급: 연결된 그 인증서로 다시 서명해야 본인 증명서를 내려받는다.</li>
 * </ol>
 *
 * <p>공인 루트 확인: {@code haengjeongnuli.npki.trust-dir} 에 최상위인증기관(KISA)·공인인증기관 인증서(.der/.cer/.crt)를 두면
 * 인증서 경로를 검증하고, 거기 없는 기관이 발급한 인증서는 받지 않는다. 비워 두면 창구 연결코드(대면 본인확인)로만 묶는다.
 * 폐지 여부(OCSP·CRL)는 인증기관 서버에 닿아야 하므로 이 서버에서는 확인하지 않는다.
 */
@Service
public class CitizenCertService {

    private static final Logger LOG = LoggerFactory.getLogger(CitizenCertService.class);
    public static final String PREFIX = "HJN-NPKI";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final long CHALLENGE_SECONDS = 300;
    private static final int MAX_CODE_FAILS = 5;

    @Mapper
    public interface CitizenCertMapper {
        @Select("SELECT SEQ_CITIZEN_CERT.NEXTVAL FROM DUAL")
        long nextLinkId();

        @Select("SELECT SEQ_CITIZEN_CERT_CODE.NEXTVAL FROM DUAL")
        long nextCodeId();

        @Insert("INSERT INTO CITIZEN_CERT (LINK_ID, MEMBER_ID, PERSON_ID, SUBJECT_DN, ISSUER_DN, SERIAL_NO, FINGERPRINT, NOT_AFTER, STATUS, LINKED_AT, CONSENT_AT) "
                + "VALUES (#{id}, #{memberId}, #{personId}, #{subject}, #{issuer}, #{serial}, #{fingerprint}, #{notAfter}, 'ACTIVE', #{at}, #{at})")
        void insertLink(@Param("id") long id, @Param("memberId") long memberId, @Param("personId") long personId,
                        @Param("subject") String subject, @Param("issuer") String issuer, @Param("serial") String serial,
                        @Param("fingerprint") String fingerprint, @Param("notAfter") LocalDateTime notAfter, @Param("at") LocalDateTime at);

        @Select("SELECT LINK_ID AS linkId, MEMBER_ID AS memberId, PERSON_ID AS personId, SUBJECT_DN AS subject, ISSUER_DN AS issuer, "
                + "SERIAL_NO AS serial, FINGERPRINT AS fingerprint, NOT_AFTER AS notAfter, LINKED_AT AS linkedAt, LAST_USED_AT AS lastUsedAt "
                + "FROM CITIZEN_CERT WHERE MEMBER_ID = #{memberId} AND STATUS = 'ACTIVE' ORDER BY LINK_ID DESC")
        List<Link> activeByMember(long memberId);

        @Select("SELECT LINK_ID AS linkId, MEMBER_ID AS memberId, PERSON_ID AS personId, SUBJECT_DN AS subject, ISSUER_DN AS issuer, "
                + "SERIAL_NO AS serial, FINGERPRINT AS fingerprint, NOT_AFTER AS notAfter, LINKED_AT AS linkedAt, LAST_USED_AT AS lastUsedAt "
                + "FROM CITIZEN_CERT WHERE PERSON_ID = #{personId} AND STATUS = 'ACTIVE' ORDER BY LINK_ID DESC")
        List<Link> activeByPerson(long personId);

        @Update("UPDATE CITIZEN_CERT SET STATUS = 'REVOKED', REVOKED_AT = #{at}, REVOKE_REASON = #{reason} "
                + "WHERE STATUS = 'ACTIVE' AND (MEMBER_ID = #{memberId} OR PERSON_ID = #{personId})")
        int revokeFor(@Param("memberId") long memberId, @Param("personId") long personId, @Param("reason") String reason,
                      @Param("at") LocalDateTime at);

        @Update("UPDATE CITIZEN_CERT SET STATUS = 'REVOKED', REVOKED_AT = #{at}, REVOKE_REASON = #{reason} WHERE LINK_ID = #{id} AND STATUS = 'ACTIVE'")
        int revoke(@Param("id") long id, @Param("reason") String reason, @Param("at") LocalDateTime at);

        @Update("UPDATE CITIZEN_CERT SET LAST_USED_AT = #{at} WHERE LINK_ID = #{id}")
        void touch(@Param("id") long id, @Param("at") LocalDateTime at);

        @Update("UPDATE CITIZEN_CERT_CODE SET USED_AT = #{at} WHERE PERSON_ID = #{personId} AND USED_AT IS NULL")
        void closeCodes(@Param("personId") long personId, @Param("at") LocalDateTime at);

        @Insert("INSERT INTO CITIZEN_CERT_CODE (CODE_ID, PERSON_ID, CODE_HASH, EXPIRES_AT, FAILS, ISSUED_BY, ISSUED_AT) "
                + "VALUES (#{id}, #{personId}, #{hash}, #{expires}, 0, #{by}, #{at})")
        void insertCode(@Param("id") long id, @Param("personId") long personId, @Param("hash") String hash,
                        @Param("expires") LocalDateTime expires, @Param("by") String by, @Param("at") LocalDateTime at);

        @Select("SELECT CODE_ID AS codeId, CODE_HASH AS hash, EXPIRES_AT AS expiresAt, FAILS AS fails FROM CITIZEN_CERT_CODE "
                + "WHERE PERSON_ID = #{personId} AND USED_AT IS NULL ORDER BY CODE_ID DESC")
        List<Code> openCodes(long personId);

        @Update("UPDATE CITIZEN_CERT_CODE SET FAILS = FAILS + 1 WHERE CODE_ID = #{id}")
        void failCode(long id);

        @Update("UPDATE CITIZEN_CERT_CODE SET USED_AT = #{at} WHERE CODE_ID = #{id}")
        void useCode(@Param("id") long id, @Param("at") LocalDateTime at);
    }

    public static class Link {
        private long linkId; private long memberId; private long personId;
        private String subject; private String issuer; private String serial; private String fingerprint;
        private LocalDateTime notAfter; private LocalDateTime linkedAt; private LocalDateTime lastUsedAt;
        public long getLinkId() { return linkId; } public void setLinkId(long v) { linkId = v; }
        public long getMemberId() { return memberId; } public void setMemberId(long v) { memberId = v; }
        public long getPersonId() { return personId; } public void setPersonId(long v) { personId = v; }
        public String getSubject() { return subject; } public void setSubject(String v) { subject = v; }
        public String getIssuer() { return issuer; } public void setIssuer(String v) { issuer = v; }
        public String getSerial() { return serial; } public void setSerial(String v) { serial = v; }
        public String getFingerprint() { return fingerprint; } public void setFingerprint(String v) { fingerprint = v; }
        public LocalDateTime getNotAfter() { return notAfter; } public void setNotAfter(LocalDateTime v) { notAfter = v; }
        public LocalDateTime getLinkedAt() { return linkedAt; } public void setLinkedAt(LocalDateTime v) { linkedAt = v; }
        public LocalDateTime getLastUsedAt() { return lastUsedAt; } public void setLastUsedAt(LocalDateTime v) { lastUsedAt = v; }
        /** 인증서 소유자 표시 (CN 의 이름 부분) */
        public String getHolder() { return holderOf(cn(subject)); }
        public String getIssuerName() { return issuerName(issuer); }
    }

    public static class Code {
        private long codeId; private String hash; private LocalDateTime expiresAt; private int fails;
        public long getCodeId() { return codeId; } public void setCodeId(long v) { codeId = v; }
        public String getHash() { return hash; } public void setHash(String v) { hash = v; }
        public LocalDateTime getExpiresAt() { return expiresAt; } public void setExpiresAt(LocalDateTime v) { expiresAt = v; }
        public int getFails() { return fails; } public void setFails(int v) { fails = v; }
    }

    private record Challenge(String value, long expiresAt) {}

    private final CitizenCertMapper mapper;
    private final PersonRegService persons;
    private final CertDocService docs;
    private final CertService certs;
    private final HwpFormService forms;
    @org.springframework.beans.factory.annotation.Autowired
    private egovframework.haengjeongnuli.cmm.org.OrgService org;
    @org.springframework.beans.factory.annotation.Autowired
    private NpkiRevocation revocation;
    private final Set<TrustAnchor> anchors = ConcurrentHashMap.newKeySet();
    private final String trustDir;
    @Value("${haengjeongnuli.npki.fetch-root4:true}")
    private boolean fetchRoot4 = true;
    private final Map<String, Challenge> challenges = new ConcurrentHashMap<>();

    public CitizenCertService(CitizenCertMapper mapper, PersonRegService persons, CertDocService docs, CertService certs,
                              HwpFormService forms, @Value("${haengjeongnuli.npki.trust-dir:}") String trustDir) {
        this.mapper = mapper;
        this.persons = persons;
        this.docs = docs;
        this.certs = certs;
        this.forms = forms;
        this.trustDir = trustDir == null ? "" : trustDir.trim();
        this.anchors.addAll(loadAnchors(trustDir));
    }

    /** 신뢰 폴더를 쓰는데 KISA RootCA 4 가 없으면 인증기관 디렉터리에서 받아 둔다 (지문 고정, 시작을 막지 않게 뒤에서) */
    @jakarta.annotation.PostConstruct
    void fetchRootCa4() {
        if (anchors.isEmpty() || !fetchRoot4 || revocation == null) return;
        Thread t = new Thread(() -> {
            X509Certificate c = NpkiRootCa4.ensure(Path.of(trustDir), revocation::ldapGet);
            if (c != null) anchors.add(new TrustAnchor(c, null));
        }, "npki-rootca4");
        t.setDaemon(true);
        t.start();
    }

    /** 공인 루트 확인을 하는지 (trust-dir 에 인증기관 인증서가 있는지) */
    public boolean checksChain() { return !anchors.isEmpty(); }

    static Set<TrustAnchor> loadAnchors(String dir) {
        Set<TrustAnchor> out = new HashSet<>();
        if (dir == null || dir.isBlank()) return out;
        Path p = Path.of(dir.trim());
        if (!Files.isDirectory(p)) throw new IllegalStateException("haengjeongnuli.npki.trust-dir 폴더가 없습니다: " + p);
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(p, "*.{der,cer,crt,pem}")) {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            for (Path f : ds) {
                try (var in = Files.newInputStream(f)) {
                    for (var c : cf.generateCertificates(in)) out.add(new TrustAnchor((X509Certificate) c, null));
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("공동인증서 인증기관 인증서를 읽지 못했습니다: " + e.getMessage(), e);
        }
        return out;
    }

    /* ------------------------------------------------------------------ 창구 */

    /** 창구: 본인확인 뒤 1회용 연결코드(숫자 8자리, 24시간). 같은 사람의 이전 코드는 못 쓰게 된다. 코드 원문은 저장하지 않는다 */
    @Transactional
    public String issueCode(long personId, LoginUser me) {
        if (!persons.canUse(me)) throw new IllegalArgumentException("창구 직원·관리자만 만들 수 있습니다.");
        PersonVO p = persons.get(personId);
        if (p == null) throw new IllegalArgumentException("행정등록부 기록이 없습니다.");
        if (p.isDead()) throw new IllegalArgumentException("사망으로 정리된 기록입니다.");
        LocalDateTime now = LocalDateTime.now();
        mapper.closeCodes(personId, now);
        String code = String.format("%04d-%04d", RANDOM.nextInt(10000), RANDOM.nextInt(10000));
        mapper.insertCode(mapper.nextCodeId(), personId, sha256(code.replace("-", "")), now.plusHours(24), me.getLoginId(), now);
        return code;
    }

    /** 창구: 이 사람에게 연결된 공동인증서 */
    public Link linkOfPerson(long personId) {
        List<Link> l = mapper.activeByPerson(personId);
        return l.isEmpty() ? null : l.get(0);
    }

    /** 창구: 연결 끊기 (인증서 분실·도용 신고 등) */
    @Transactional
    public boolean unlinkPerson(long personId, LoginUser me) {
        if (!persons.canUse(me)) return false;
        Link l = linkOfPerson(personId);
        return l != null && mapper.revoke(l.getLinkId(), "창구 해지 " + me.getLoginId(), LocalDateTime.now()) > 0;
    }

    /* ------------------------------------------------------------------ 전자민원 */

    /** 서명할 1회용 값 (5분). purpose: register | issue */
    /** 미리 확인 중인 회원 (한 회원에 하나만) */
    private final Set<Long> prechecking = ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.ExecutorService precheckPool = java.util.concurrent.Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "npki-precheck");
        t.setDaemon(true);
        return t;
    });

    /**
     * 발급 전에 미리 확인: 회원이 인증서를 고르고 비밀번호를 넣는 동안, 연결된 인증서의 발급기관 확인·폐지 확인을
     * 뒤에서 해 둔다 (결과는 10분 동안 기억되어 실제 발급 때 인증기관에 다시 묻지 않는다). 연결된 인증서일 때만.
     */
    public Map<String, Object> precheck(long memberId, String certB64) {
        boolean started = false;
        try {
            if (certB64 != null && !certB64.isBlank() && certB64.length() < 24000) {
                byte[] der = Base64.getDecoder().decode(certB64.trim());
                X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
                List<Link> l = mapper.activeByMember(memberId);
                if (!l.isEmpty() && fingerprint(cert).equals(l.get(0).getFingerprint()) && prechecking.add(memberId)) {
                    started = true;
                    precheckPool.execute(() -> {
                        long t0 = System.nanoTime();
                        try {
                            checkCert(certB64);
                            NpkiRevocation.Result rv = revocation == null ? null : revocation.check(cert, anchors);
                            LOG.info("공동인증서 미리 확인 {}ms ({})", (System.nanoTime() - t0) / 1_000_000, rv == null ? "-" : rv.via() + " " + rv.status());
                        } catch (Exception e) {
                            LOG.info("공동인증서 미리 확인 못 함: {}", e.getMessage());
                        } finally {
                            prechecking.remove(memberId);
                        }
                    });
                }
            }
        } catch (Exception e) {
            // 미리 확인은 실패해도 발급 때 다시 확인한다
        }
        return Map.of("started", started);
    }

    public Map<String, Object> challenge(long memberId, String purpose) {
        if (!"register".equals(purpose) && !"issue".equals(purpose)) throw bad("bad_request", "purpose 는 register 또는 issue 입니다.");
        long now = System.currentTimeMillis();
        challenges.values().removeIf(c -> c.expiresAt() < now);
        byte[] b = new byte[24];
        RANDOM.nextBytes(b);
        String v = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        challenges.put(memberId + ":" + purpose, new Challenge(v, now + CHALLENGE_SECONDS * 1000));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("challenge", v);
        out.put("expiresInSeconds", CHALLENGE_SECONDS);
        return out;
    }

    private String takeChallenge(long memberId, String purpose) {
        Challenge c = challenges.remove(memberId + ":" + purpose);
        if (c == null || c.expiresAt() < System.currentTimeMillis())
            throw bad("challenge_expired", "서명 시간이 지났습니다. 처음부터 다시 해 주세요.");
        return c.value();
    }

    public static String registerMessage(long memberId, String regNo, String challenge) {
        return PREFIX + "|register|" + memberId + "|" + regNo + "|" + challenge;
    }

    public static String issueMessage(long memberId, long formId, String purpose, String challenge) {
        return PREFIX + "|issue|" + memberId + "|" + formId + "|" + purpose + "|" + challenge;
    }

    /** consent: 공동인증서 연결·증명서 발급을 위한 개인정보 수집·이용 동의 (필수) */
    public record RegisterRequest(String regNo, String code, String cert, String signature, Boolean consent) {}

    /** 연결코드 + 공동인증서 서명으로 이 회원에게 인증서를 연결한다 */
    @Transactional(noRollbackFor = EPetitionService.Problem.class)
    public Map<String, Object> register(long memberId, RegisterRequest req) {
        if (req == null || blank(req.regNo()) || blank(req.code()) || blank(req.cert()) || blank(req.signature()))
            throw bad("bad_request", "행정등록번호, 연결코드, 인증서, 서명이 모두 필요합니다.");
        if (!Boolean.TRUE.equals(req.consent()))
            throw bad("consent_required", "개인정보 수집·이용에 동의해야 공동인증서를 연결할 수 있습니다.");
        String challenge = takeChallenge(memberId, "register");
        String regNo = req.regNo().trim();
        PersonVO p = persons.byRegNo(regNo);
        if (p == null || p.isDead()) throw bad("not_matched", "행정등록번호 또는 연결코드가 맞지 않습니다.");
        List<Code> open = mapper.openCodes(p.getPersonId());
        Code code = open.isEmpty() ? null : open.get(0);
        LocalDateTime now = LocalDateTime.now();
        if (code == null || code.getExpiresAt().isBefore(now) || code.getFails() >= MAX_CODE_FAILS)
            throw bad("code_expired", "연결코드가 없거나 기한이 지났습니다. 창구에서 새로 받아 주세요.");
        String given = req.code().replaceAll("[^0-9]", "");
        if (!MessageDigest.isEqual(sha256(given).getBytes(StandardCharsets.US_ASCII), code.getHash().getBytes(StandardCharsets.US_ASCII))) {
            mapper.failCode(code.getCodeId());
            throw bad("not_matched", "행정등록번호 또는 연결코드가 맞지 않습니다.");
        }
        X509Certificate cert = checkCert(req.cert());
        NpkiRevocation.Result rv = checkRevocation(cert);
        String holder = holderOf(cn(cert.getSubjectX500Principal().getName()));
        if (!normName(holder).equals(normName(p.getName())))
            throw bad("name_mismatch", "공동인증서 소유자 이름이 행정등록부 이름과 다릅니다. 본인 명의 인증서를 쓰세요.");
        if (!verifySig(cert, registerMessage(memberId, regNo, challenge), req.signature()))
            throw bad("bad_signature", "서명을 확인하지 못했습니다.");
        mapper.useCode(code.getCodeId(), now);
        mapper.revokeFor(memberId, p.getPersonId(), "새 인증서 연결", now);
        mapper.insertLink(mapper.nextLinkId(), memberId, p.getPersonId(), cert.getSubjectX500Principal().getName(),
                cert.getIssuerX500Principal().getName(), cert.getSerialNumber().toString(16), fingerprint(cert),
                LocalDateTime.ofInstant(cert.getNotAfter().toInstant(), ZoneId.systemDefault()), now);
        Map<String, Object> out = status(memberId);
        out.put("revocation", rv.status().name());
        return out;
    }

    public Map<String, Object> status(long memberId) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<Link> l = mapper.activeByMember(memberId);
        out.put("linked", !l.isEmpty());
        out.put("checksChain", checksChain());
        if (!l.isEmpty()) {
            Link k = l.get(0);
            PersonVO p = persons.get(k.getPersonId());
            out.put("holder", k.getHolder());
            out.put("issuer", k.getIssuerName());
            out.put("serial", k.getSerial());
            out.put("notAfter", k.getNotAfter().toString());
            out.put("linkedAt", k.getLinkedAt().toString());
            out.put("lastUsedAt", k.getLastUsedAt() == null ? null : k.getLastUsedAt().toString());
            out.put("name", p == null ? null : p.getName());
            out.put("regNo", p == null ? null : maskRegNo(p.getRegNo()));
        }
        return out;
    }

    @Transactional
    public Map<String, Object> revoke(long memberId) {
        LocalDateTime now = LocalDateTime.now();
        for (Link k : mapper.activeByMember(memberId)) mapper.revoke(k.getLinkId(), "회원 해지", now);
        return status(memberId);
    }

    /** 인터넷으로 발급할 수 있는 증명서 */
    public Map<String, Object> forms() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (HwpFormVO f : forms.list(true)) {
            if (!"증명".equals(f.getCategory())) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("formId", f.getFormId());
            m.put("name", f.getName());
            items.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        String orgName = org.get("orgName", "");
        out.put("consentVersion", egovframework.haengjeongnuli.civil.service.CertConsent.VERSION);
        out.put("consents", List.of(egovframework.haengjeongnuli.civil.service.CertConsent.npki(orgName).toMap(),
                egovframework.haengjeongnuli.civil.service.CertConsent.issue(orgName).toMap()));
        return out;
    }

    /** consent: 증명서 발급을 위한 개인정보 수집·이용 동의 (필수) */
    public record IssueRequest(Long formId, String purpose, String cert, String signature, Boolean consent) {}

    /** 연결된 공동인증서로 서명하면 본인 증명서 PDF 를 바로 발급한다 */
    @Transactional(noRollbackFor = EPetitionService.Problem.class)
    public Map<String, Object> issue(long memberId, IssueRequest req) {
        if (req == null || req.formId() == null || blank(req.purpose()) || blank(req.cert()) || blank(req.signature()))
            throw bad("bad_request", "증명서 종류, 용도, 인증서, 서명이 모두 필요합니다.");
        if (!Boolean.TRUE.equals(req.consent()))
            throw bad("consent_required", "개인정보 수집·이용에 동의해야 증명서를 발급할 수 있습니다.");
        String challenge = takeChallenge(memberId, "issue");
        List<Link> l = mapper.activeByMember(memberId);
        if (l.isEmpty()) throw new EPetitionService.Problem(403, "no_cert", "연결된 공동인증서가 없습니다. 먼저 인증서를 연결해 주세요.");
        Link k = l.get(0);
        long t0 = System.nanoTime();
        X509Certificate cert = checkCert(req.cert());
        if (!fingerprint(cert).equals(k.getFingerprint()))
            throw new EPetitionService.Problem(403, "other_cert", "연결된 공동인증서가 아닙니다. 인증서를 바꿨다면 다시 연결해 주세요.");
        long t1 = System.nanoTime();
        NpkiRevocation.Result rv = checkRevocation(cert);
        LOG.info("인터넷 발급 인증서 확인 {}ms, 폐지 확인 {}ms ({} {})", (t1 - t0) / 1_000_000, (System.nanoTime() - t1) / 1_000_000, rv.via(), rv.status());
        String purpose = req.purpose().trim();
        if (!verifySig(cert, issueMessage(memberId, req.formId(), purpose, challenge), req.signature()))
            throw bad("bad_signature", "서명을 확인하지 못했습니다.");
        CertDocService.Issued r = docs.issueOnline(req.formId(), k.getPersonId(), purpose, memberId);
        if (!r.ok()) throw bad("issue_failed", r.message());
        mapper.touch(k.getLinkId(), LocalDateTime.now());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("issueNo", r.issueNo());
        out.put("fileName", r.fileName());
        out.put("pdf", Base64.getEncoder().encodeToString(r.bytes()));
        out.put("revocation", rv.status().name());
        return out;
    }

    public Map<String, Object> issued(long memberId) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (CertIssueVO v : docs.memberIssued(memberId)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("issueNo", v.getIssueNo());
            m.put("certType", v.getCertType());
            m.put("purpose", v.getPurpose());
            m.put("issuedAt", v.getIssuedAt().toString());
            m.put("hasPdf", docs.hasPdf(v.getIssueNo()));
            items.add(m);
        }
        return Map.of("items", items);
    }

    /** 내가 발급받은 증명서 PDF 다시 내려받기 */
    public Map<String, Object> issuedPdf(long memberId, String issueNo) {
        CertIssueVO v = issueNo == null ? null : certs.find(issueNo.trim());
        if (v == null || v.getMemberId() == null || v.getMemberId() != memberId)
            throw new EPetitionService.Problem(404, "not_found", "발급 기록이 없습니다.");
        byte[] pdf = docs.pdf(v.getIssueNo());
        if (pdf == null) throw new EPetitionService.Problem(404, "not_found", "보관된 파일이 없습니다.");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("issueNo", v.getIssueNo());
        out.put("fileName", docs.fileName(v));
        out.put("pdf", Base64.getEncoder().encodeToString(pdf));
        return out;
    }

    /**
     * 문서 진위확인 (누구나): 문서확인번호와 발급일자로 발급 사실·종류·발급일·가린 이름을 보여 준다.
     * 번호가 차례로 매겨져 있어 번호만으로 남의 발급 내역을 훑지 못하게, 발급일자가 맞아야 '있음'으로 답한다.
     * 문서에 적힌 행정등록번호까지 맞게 넣으면 보관된 원본 PDF 를 돌려줘 받은 문서와 대조할 수 있다.
     * 받은 PDF 파일의 SHA-256(sha256, 16진수)을 주면 보관된 원본과 같은 파일인지 알려 준다.
     */
    public Map<String, Object> verify(String issueNo, String regNo, String issueDate, String sha256) {
        String no = issueNo == null ? "" : issueNo.trim();
        if (!no.matches("\\d{4}-\\d{6}")) throw bad("bad_request", "문서확인번호는 2026-000123 모양입니다.");
        java.time.LocalDate day;
        try {
            day = java.time.LocalDate.parse(issueDate == null ? "" : issueDate.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw bad("bad_request", "발급일자를 2026-01-31 모양으로 넣어 주세요.");
        }
        byte[] hash = null;
        if (sha256 != null && !sha256.isBlank()) {
            if (!sha256.trim().matches("[0-9a-fA-F]{64}")) throw bad("bad_request", "파일 확인값이 올바르지 않습니다.");
            hash = HexFormat.of().parseHex(sha256.trim());
        }
        CertIssueVO v = certs.find(no);
        if (v != null && (v.getIssuedAt() == null || !v.getIssuedAt().toLocalDate().equals(day))) v = null;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("issueNo", no);
        out.put("found", v != null);
        if (v == null) return out;
        PersonVO p = v.getRegNo() == null ? null : persons.byRegNo(v.getRegNo());
        out.put("certType", v.getCertType());
        out.put("issuedAt", v.getIssuedAt().toString());
        out.put("subject", p == null ? null : mask(p.getName()));
        out.put("applicant", mask(v.getApplicantName()));
        out.put("issuedBy", v.getMemberId() != null ? "인터넷 발급" : "창구 발급");
        out.put("hasOriginal", docs.hasPdf(v.getIssueNo()));
        if (hash != null) {
            Boolean same = docs.sameAsOriginal(v.getIssueNo(), hash);
            out.put("fileChecked", true);
            out.put("fileMatched", Boolean.TRUE.equals(same));
        }
        boolean regOk = regNo != null && !regNo.isBlank() && v.getRegNo() != null
                && MessageDigest.isEqual(v.getRegNo().replaceAll("[^0-9A-Za-z]", "").getBytes(StandardCharsets.UTF_8),
                        regNo.replaceAll("[^0-9A-Za-z]", "").getBytes(StandardCharsets.UTF_8));
        out.put("regNoChecked", regNo != null && !regNo.isBlank());
        out.put("regNoMatched", regOk);
        if (regOk) {
            byte[] pdf = docs.pdf(v.getIssueNo());
            if (pdf != null) out.put("pdf", Base64.getEncoder().encodeToString(pdf));
        }
        return out;
    }

    /* ------------------------------------------------------------------ 인증서 */

    X509Certificate checkCert(String b64) {
        X509Certificate cert;
        try {
            byte[] der = Base64.getDecoder().decode(b64.trim());
            if (der.length > 16384) throw new IllegalArgumentException();
            cert = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
        } catch (Exception e) {
            throw bad("bad_cert", "공동인증서(signCert.der)를 읽지 못했습니다.");
        }
        try {
            cert.checkValidity();
        } catch (Exception e) {
            throw bad("cert_expired", "유효기간이 지났거나 아직 쓸 수 없는 인증서입니다.");
        }
        if (!(cert.getPublicKey() instanceof RSAPublicKey rsa) || rsa.getModulus().bitLength() < 2048)
            throw bad("bad_cert", "RSA 2048비트 이상 공동인증서만 쓸 수 있습니다.");
        boolean[] ku = cert.getKeyUsage();
        if (ku != null && !(ku[0] || ku[1])) throw bad("bad_cert", "전자서명용 인증서가 아닙니다.");
        if (cert.getBasicConstraints() >= 0) throw bad("bad_cert", "인증기관 인증서는 쓸 수 없습니다.");
        if (!anchors.isEmpty()) {
            try {
                validatePath(List.of(cert));
            } catch (Exception direct) {
                // 발급 인증기관 인증서가 신뢰 폴더에 없으면 인증서에 적힌 주소(AIA)에서 받아 최상위인증기관까지 확인
                X509Certificate issuer = revocation == null ? null : revocation.issuerFromAia(cert);
                try {
                    if (issuer == null) throw direct;
                    validatePath(List.of(cert, issuer));
                } catch (Exception e) {
                    throw bad("untrusted_cert", "공인 인증기관이 발급한 공동인증서가 아닙니다.");
                }
            }
        }
        return cert;
    }

    private void validatePath(List<X509Certificate> chain) throws Exception {
        var path = CertificateFactory.getInstance("X.509").generateCertPath(chain);
        PKIXParameters params = new PKIXParameters(Set.copyOf(anchors));
        params.setRevocationEnabled(false);
        CertPathValidator.getInstance("PKIX").validate(path, params);
    }

    /** 폐지·효력정지 확인: 폐지면 거절, 확인을 못 하면 strict 일 때만 거절 */
    private NpkiRevocation.Result checkRevocation(X509Certificate cert) {
        NpkiRevocation.Result rv = revocation == null ? new NpkiRevocation.Result(NpkiRevocation.Status.UNKNOWN, "-", "off") : revocation.check(cert, anchors);
        if (rv.revoked()) throw bad("cert_revoked", "폐지되었거나 효력이 정지된 공동인증서입니다. 발급기관에서 새로 받아 주세요.");
        if (rv.status() == NpkiRevocation.Status.UNKNOWN) {
            LOG.info("공동인증서 폐지 확인 못 함 (serial {}): {}", cert.getSerialNumber().toString(16), rv.detail());
            if (revocation != null && revocation.mode() == NpkiRevocation.Mode.STRICT)
                throw bad("revocation_unknown", "인증서 폐지 여부를 확인하지 못했습니다. 잠시 뒤에 다시 해 주세요.");
        }
        return rv;
    }

    static boolean verifySig(X509Certificate cert, String message, String sigB64) {
        try {
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initVerify(cert.getPublicKey());
            s.update(message.getBytes(StandardCharsets.UTF_8));
            return s.verify(Base64.getDecoder().decode(sigB64.trim()));
        } catch (Exception e) {
            return false;
        }
    }

    static String fingerprint(X509Certificate c) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(c.getEncoded()));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String cn(String dn) {
        try {
            for (Rdn r : new LdapName(dn).getRdns()) if ("CN".equalsIgnoreCase(r.getType())) return String.valueOf(r.getValue());
        } catch (Exception ignored) {
            // 아래
        }
        return "";
    }

    static String issuerName(String dn) {
        try {
            for (Rdn r : new LdapName(dn).getRdns()) if ("O".equalsIgnoreCase(r.getType())) return String.valueOf(r.getValue());
        } catch (Exception ignored) {
            // 아래
        }
        return cn(dn);
    }

    /** 공동인증서 CN "홍길동()0011002026…" / "홍길동(HONG)00…" 에서 이름 부분 */
    static String holderOf(String cn) {
        int i = cn.indexOf('(');
        String s = i >= 0 ? cn.substring(0, i) : cn.replaceAll("\\d+$", "");
        return s.trim();
    }

    private static String normName(String s) {
        return s == null ? "" : s.replaceAll("\\s+", "");
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String mask(String name) {
        if (name == null || name.isEmpty()) return "";
        if (name.length() == 1) return "*";
        if (name.length() == 2) return name.charAt(0) + "*";
        return name.charAt(0) + "*".repeat(name.length() - 2) + name.charAt(name.length() - 1);
    }

    static String maskRegNo(String regNo) {
        if (regNo == null || regNo.length() < 4) return regNo;
        return regNo.substring(0, regNo.length() - 4).replaceAll("[0-9A-Za-z]", "*") + regNo.substring(regNo.length() - 4);
    }

    private static boolean blank(String s) { return s == null || s.isBlank(); }

    private static EPetitionService.Problem bad(String code, String message) {
        return new EPetitionService.Problem(400, code, message);
    }
}
