package egovframework.haengjeongnuli.security;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.audit.AuditAction;
import egovframework.haengjeongnuli.cmm.audit.AuditService;

/**
 * 로그인 인증서. 직원의 브라우저가 ECDSA P-256 열쇠 쌍을 만들고, 개인키는 직원이 정한 인증서 비밀번호로 암호화해
 * 인증서 파일(.hjncert)로 내려받는다(서버는 개인키도 인증서 비밀번호도 모른다). 서버에는 공개키만 둔다.
 * 비밀번호로 로그인한 뒤 마지막 인증서 인증이 정한 날수(기본 10일)보다 오래됐으면 인증서로 서명해야 쓸 수 있다.
 * 인증서가 없는 계정(새 계정 포함)은 첫 로그인 때 등록한다.
 * 잃어버리면: 시스템 관리자가 본인 확인 뒤 만든 1회용 재발급 코드(24시간) 또는 2단계 인증(OTP) 번호로 다시 등록한다.
 */
@Service
public class LoginCertService {

    public record Result(boolean ok, String message) {}

    public record CertInfo(String serial, String status, String issueReason, LocalDateTime issuedAt, LocalDateTime lastAuthAt) {
        public String getSerial() { return serial; }
        public LocalDateTime getIssuedAt() { return issuedAt; }
        public LocalDateTime getLastAuthAt() { return lastAuthAt; }
        public String getIssueReason() { return issueReason; }
    }

    @Mapper
    public interface LoginCertMapper {
        @Select("SELECT SEQ_USER_CERT.NEXTVAL FROM DUAL")
        long nextId();

        @Select("SELECT SEQ_USER_CERT_RECOVERY.NEXTVAL FROM DUAL")
        long nextRecoveryId();

        @Select("SELECT SERIAL AS \"serial\", PUB_X AS \"x\", PUB_Y AS \"y\", STATUS AS \"status\", ISSUE_REASON AS \"issueReason\", "
                + "ISSUED_AT AS \"issuedAt\", LAST_AUTH_AT AS \"lastAuthAt\" FROM USER_CERT WHERE LOGIN_ID = #{id} AND STATUS = 'ACTIVE'")
        Map<String, Object> active(String id);

        @Insert("INSERT INTO USER_CERT (CERT_ID, LOGIN_ID, SERIAL, PUB_X, PUB_Y, STATUS, ISSUE_REASON, ISSUED_AT, LAST_AUTH_AT) "
                + "VALUES (#{certId}, #{loginId}, #{serial}, #{x}, #{y}, 'ACTIVE', #{reason}, #{at}, #{at})")
        void insert(@Param("certId") long certId, @Param("loginId") String loginId, @Param("serial") String serial, @Param("x") String x,
                    @Param("y") String y, @Param("reason") String reason, @Param("at") LocalDateTime at);

        @Update("UPDATE USER_CERT SET STATUS = 'REVOKED', REVOKED_AT = #{at}, REVOKE_REASON = #{why} WHERE LOGIN_ID = #{id} AND STATUS = 'ACTIVE'")
        int revoke(@Param("id") String id, @Param("at") LocalDateTime at, @Param("why") String why);

        @Update("UPDATE USER_CERT SET LAST_AUTH_AT = #{at} WHERE LOGIN_ID = #{id} AND STATUS = 'ACTIVE'")
        void touch(@Param("id") String id, @Param("at") LocalDateTime at);

        @Select("SELECT COUNT(*) FROM USER_CERT WHERE SERIAL = #{s}")
        int serialCount(String s);

        @Insert("INSERT INTO USER_CERT_RECOVERY (RECOVERY_ID, LOGIN_ID, CODE_HASH, EXPIRES_AT, ISSUED_BY, ISSUED_AT) "
                + "VALUES (#{rid}, #{id}, #{hash}, #{exp}, #{by}, #{at})")
        void insertRecovery(@Param("rid") long rid, @Param("id") String id, @Param("hash") String hash, @Param("exp") LocalDateTime exp,
                            @Param("by") String by, @Param("at") LocalDateTime at);

        @Update("UPDATE USER_CERT_RECOVERY SET USED_AT = #{at} WHERE LOGIN_ID = #{id} AND USED_AT IS NULL")
        void closeRecoveries(@Param("id") String id, @Param("at") LocalDateTime at);

        @Update("UPDATE USER_CERT_RECOVERY SET USED_AT = #{at} WHERE LOGIN_ID = #{id} AND CODE_HASH = #{hash} AND USED_AT IS NULL AND EXPIRES_AT > #{at}")
        int useRecovery(@Param("id") String id, @Param("hash") String hash, @Param("at") LocalDateTime at);

        @Select("SELECT SERIAL AS \"serial\", STATUS AS \"status\", ISSUE_REASON AS \"issueReason\", ISSUED_AT AS \"issuedAt\", "
                + "LAST_AUTH_AT AS \"lastAuthAt\", REVOKED_AT AS \"revokedAt\", REVOKE_REASON AS \"revokeReason\" "
                + "FROM USER_CERT WHERE LOGIN_ID = #{id} ORDER BY CERT_ID DESC")
        List<Map<String, Object>> history(String id);
    }

    /** 세션 표시 이름 */
    public static final String PENDING = "cert.pending";
    public static final String PENDING_AT = "cert.pendingAt";
    public static final String CHALLENGE = "cert.challenge";
    public static final String FAILS = "cert.fails";
    public static final String OK_AT = "cert.okAt";
    /** 재발급 허락 (재발급 코드·OTP 확인 뒤) */
    public static final String RECOVER_OK = "cert.recoverOk";

    public static final String MODE_VERIFY = "verify";
    public static final String MODE_REGISTER = "register";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final LoginCertMapper mapper;
    private final AuditService audit;
    private final SecurityService security;
    private final boolean enabled;
    private final int days;

    public LoginCertService(LoginCertMapper mapper, AuditService audit, SecurityService security,
                            @Value("${app.security.cert.enabled:true}") boolean enabled,
                            @Value("${app.security.cert.days:10}") int days) {
        this.mapper = mapper;
        this.audit = audit;
        this.security = security;
        this.enabled = enabled;
        this.days = Math.max(1, days);
    }

    public boolean enabled() { return enabled; }
    public int days() { return days; }

    public CertInfo active(String loginId) {
        Map<String, Object> m = mapper.active(loginId);
        if (m == null) return null;
        return new CertInfo((String) m.get("serial"), (String) m.get("status"), (String) m.get("issueReason"),
                ts(m.get("issuedAt")), ts(m.get("lastAuthAt")));
    }

    public List<Map<String, Object>> history(String loginId) { return mapper.history(loginId); }

    private static LocalDateTime ts(Object o) {
        if (o instanceof java.sql.Timestamp t) return t.toLocalDateTime();
        if (o instanceof LocalDateTime l) return l;
        return null;
    }

    /** 로그인 직후: 이 직원이 해야 할 인증서 단계 (없으면 null) */
    public String modeAfterLogin(String loginId) {
        if (!enabled) return null;
        CertInfo c = active(loginId);
        if (c == null) return MODE_REGISTER;
        if (c.lastAuthAt() == null || c.lastAuthAt().isBefore(LocalDateTime.now().minusDays(days))) return MODE_VERIFY;
        return null;
    }

    /** 다음 인증서 인증이 필요한 날 */
    public LocalDateTime nextDue(CertInfo c) {
        return c == null || c.lastAuthAt() == null ? null : c.lastAuthAt().plusDays(days);
    }

    public static String newChallenge() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    /** 서명할 글: 용도·아이디·1회용 값 (다른 사람·다른 때 서명을 재사용 못 하게) */
    public static String message(String mode, String loginId, String challenge) {
        return "HJN-CERT|" + mode + "|" + loginId + "|" + challenge;
    }

    static boolean verify(String x, String y, String message, String signature) {
        try {
            byte[] bx = Base64.getUrlDecoder().decode(x);
            byte[] by = Base64.getUrlDecoder().decode(y);
            byte[] sig = Base64.getUrlDecoder().decode(signature);
            if (bx.length != 32 || by.length != 32 || sig.length != 64) return false;
            AlgorithmParameters ap = AlgorithmParameters.getInstance("EC");
            ap.init(new ECGenParameterSpec("secp256r1"));
            ECParameterSpec spec = ap.getParameterSpec(ECParameterSpec.class);
            PublicKey pk = KeyFactory.getInstance("EC").generatePublic(
                    new ECPublicKeySpec(new ECPoint(new BigInteger(1, bx), new BigInteger(1, by)), spec));
            Signature s = Signature.getInstance("SHA256withECDSAinP1363Format");
            s.initVerify(pk);
            s.update(message.getBytes(StandardCharsets.UTF_8));
            return s.verify(sig);
        } catch (Exception e) {
            return false;
        }
    }

    /** 인증서 서명 확인 (열흘마다) */
    @Transactional
    public Result verifyLogin(LoginUser me, String challenge, String signature) {
        Map<String, Object> m = mapper.active(me.getLoginId());
        if (m == null) return new Result(false, "등록된 인증서가 없습니다.");
        if (challenge == null || signature == null
                || !verify((String) m.get("x"), (String) m.get("y"), message(MODE_VERIFY, me.getLoginId(), challenge), signature)) {
            audit.record(AuditAction.CERT_LOGIN, me.getLoginId(), "실패");
            return new Result(false, "인증서 서명이 맞지 않습니다. 이 계정에 등록된 인증서 파일과 인증서 비밀번호인지 확인하세요.");
        }
        mapper.touch(me.getLoginId(), LocalDateTime.now());
        audit.record(AuditAction.CERT_LOGIN, me.getLoginId(), "성공 " + m.get("serial"));
        return new Result(true, "인증서로 확인했습니다.");
    }

    /**
     * 인증서 등록. 새 공개키로 1회용 값에 서명해 개인키를 가진 것을 보여야 한다.
     * 이미 인증서가 있으면 재발급 허락(recoverOk) 이 있어야 하고, 옛 인증서는 폐기한다.
     */
    @Transactional
    public Result register(LoginUser me, String serial, String x, String y, String challenge, String signature, String reason, boolean recoverOk) {
        if (serial == null || !serial.matches("[0-9a-f]{32}")) return new Result(false, "인증서 일련번호가 올바르지 않습니다.");
        if (x == null || y == null || challenge == null || signature == null
                || !verify(x, y, message(MODE_REGISTER, me.getLoginId(), challenge) + "|" + serial, signature)) {
            return new Result(false, "새 인증서 확인에 실패했습니다. 다시 만들어 주세요.");
        }
        boolean had = mapper.active(me.getLoginId()) != null;
        if (had && !recoverOk) return new Result(false, "이미 인증서가 있습니다. 바꾸려면 재발급 코드나 2단계 인증으로 먼저 확인하세요.");
        if (mapper.serialCount(serial) > 0) return new Result(false, "같은 일련번호가 있습니다. 다시 만들어 주세요.");
        LocalDateTime now = LocalDateTime.now();
        String why = reason == null ? (had ? "재발급" : "최초 등록") : reason;
        if (had) mapper.revoke(me.getLoginId(), now, why + "으로 교체");
        mapper.insert(mapper.nextId(), me.getLoginId(), serial, x, y, why, now);
        mapper.closeRecoveries(me.getLoginId(), now);
        audit.record(AuditAction.CERT_REGISTER, me.getLoginId(), why + " " + serial);
        return new Result(true, "인증서를 등록했습니다. 내려받은 인증서 파일을 USB 등에 안전하게 보관하세요.");
    }

    /** 관리자: 본인 확인 뒤 1회용 재발급 코드 (24시간). 화면에 한 번만 보여 준다 */
    @Transactional
    public String recoveryCode(String loginId, LoginUser admin) {
        if (admin == null || !admin.isAdmin()) return null;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            if (i == 5) b.append('-');
            b.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
        }
        String code = b.toString();
        LocalDateTime now = LocalDateTime.now();
        mapper.closeRecoveries(loginId, now);
        mapper.insertRecovery(mapper.nextRecoveryId(), loginId, hash(loginId, code), now.plusHours(24), admin.getLoginId(), now);
        audit.record(AuditAction.CERT_RECOVERY_CODE, loginId, "재발급 코드 발급 (24시간)");
        return code;
    }

    /** 관리자: 인증서 폐기 (분실·퇴직). 다음 로그인 때 새로 등록해야 한다 */
    @Transactional
    public Result revoke(String loginId, String why, LoginUser admin) {
        if (admin == null || !admin.isAdmin()) return new Result(false, "시스템 관리자만 할 수 있습니다.");
        int n = mapper.revoke(loginId, LocalDateTime.now(), why == null || why.isBlank() ? "관리자 폐기" : why.trim());
        audit.record(AuditAction.CERT_REVOKE, loginId, why);
        return new Result(n > 0, n > 0 ? loginId + "의 인증서를 폐기했습니다. 다음 로그인 때 새 인증서를 등록합니다." : "등록된 인증서가 없습니다.");
    }

    /** 재발급 코드 확인 (맞으면 그 코드는 다시 못 쓴다) */
    @Transactional
    public boolean useRecoveryCode(String loginId, String code) {
        if (code == null) return false;
        String c = code.trim().toUpperCase(java.util.Locale.ROOT).replace(" ", "");
        if (c.length() == 10) c = c.substring(0, 5) + "-" + c.substring(5);
        boolean ok = mapper.useRecovery(loginId, hash(loginId, c), LocalDateTime.now()) > 0;
        audit.record(AuditAction.CERT_RECOVERY_USE, loginId, ok ? "재발급 코드 확인" : "재발급 코드 틀림");
        return ok;
    }

    /** OTP 를 켠 직원은 인증 앱 번호로 스스로 재발급할 수 있다 */
    public boolean useOtp(String loginId, String code) {
        boolean ok = security.otpEnabled(loginId) && security.checkOtp(loginId, code) == SecurityService.OtpCheck.OK;
        audit.record(AuditAction.CERT_RECOVERY_USE, loginId, ok ? "2단계 인증으로 확인" : "2단계 인증 번호 틀림");
        return ok;
    }

    public boolean otpEnabled(String loginId) { return security.otpEnabled(loginId); }

    static String hash(String loginId, String code) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest((loginId + "|" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
