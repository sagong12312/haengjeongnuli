package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.security.LoginCertService;
import egovframework.haengjeongnuli.user.service.UserForm;
import egovframework.haengjeongnuli.user.service.UserService;

/** 로그인 인증서: 첫 로그인 등록, 열흘 지나면 서명, 분실 시 재발급 코드 */
@SpringBootTest(properties = "app.security.cert.enabled=true")
class LoginCertTest {

    static final String PW = "Staff-pass-77!";
    @Autowired WebApplicationContext ctx;
    @Autowired UserService users;
    @Autowired LoginCertService certs;
    @Autowired JdbcTemplate jdbc;

    MockMvc mvc() {
        return MockMvcBuilders.webAppContextSetup(ctx)
                .apply(org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity()).build();
    }

    String staff() {
        String id = "c" + UUID.randomUUID().toString().substring(0, 8);
        UserForm f = new UserForm();
        f.setLoginId(id);
        f.setUserName("인증서직원");
        f.setDeptName("총무과");
        f.setRole(LoginUser.Role.GENERAL);
        f.setPassword(PW);
        users.create(f);
        jdbc.update("UPDATE USER_ACCOUNT SET PASSWORD_CHANGED_AT = ? WHERE LOGIN_ID = ?", LocalDateTime.now(), id);
        return id;
    }

    MockHttpSession login(MockMvc m, String id) throws Exception {
        var r = m.perform(post("/login").with(csrf()).param("loginId", id).param("password", PW)).andReturn();
        assertThat(r.getResponse().getRedirectedUrl()).isEqualTo("/");
        return (MockHttpSession) r.getRequest().getSession(false);
    }

    static String challenge(MockMvc m, MockHttpSession s) throws Exception {
        String page = m.perform(get("/login/cert").session(s)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        Matcher mm = Pattern.compile("data-challenge=\"([^\"]+)\"").matcher(page);
        assertThat(mm.find()).as(page).isTrue();
        return mm.group(1);
    }

    static KeyPair keys() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        return g.generateKeyPair();
    }

    static String b64(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }

    static String coord(BigInteger v) {
        byte[] b = v.toByteArray();
        byte[] out = new byte[32];
        System.arraycopy(b, Math.max(0, b.length - 32), out, Math.max(0, 32 - b.length), Math.min(32, b.length));
        return b64(out);
    }

    static String sign(KeyPair k, String msg) throws Exception {
        Signature s = Signature.getInstance("SHA256withECDSAinP1363Format");
        s.initSign(k.getPrivate());
        s.update(msg.getBytes(StandardCharsets.UTF_8));
        return b64(s.sign());
    }

    String register(MockMvc m, MockHttpSession s, String id, KeyPair k) throws Exception {
        String ch = challenge(m, s);
        String serial = HexFormat.of().formatHex(UUID.randomUUID().toString().replace("-", "").getBytes(StandardCharsets.US_ASCII)).substring(0, 32);
        ECPublicKey pub = (ECPublicKey) k.getPublic();
        return m.perform(post("/login/cert/register").session(s).with(csrf()).param("serial", serial)
                        .param("x", coord(pub.getW().getAffineX())).param("y", coord(pub.getW().getAffineY()))
                        .param("signature", sign(k, LoginCertService.message("register", id, ch) + "|" + serial)))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void 첫_로그인에_등록하고_열흘_지나면_서명하고_잃어버리면_재발급() throws Exception {
        String id = staff();
        MockMvc m = mvc();
        // 1) 첫 로그인: 등록 전에는 다른 화면을 못 쓴다
        MockHttpSession s = login(m, id);
        assertThat(m.perform(get("/").session(s)).andReturn().getResponse().getRedirectedUrl()).isEqualTo("/login/cert");
        String page = m.perform(get("/login/cert").session(s)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("인증서 등록").contains("cert.js");
        KeyPair k1 = keys();
        // 다른 키로 서명하면 거절
        String ch = challenge(m, s);
        ECPublicKey pub = (ECPublicKey) k1.getPublic();
        String bad = m.perform(post("/login/cert/register").session(s).with(csrf()).param("serial", "0123456789abcdef0123456789abcdef")
                .param("x", coord(pub.getW().getAffineX())).param("y", coord(pub.getW().getAffineY()))
                .param("signature", sign(keys(), LoginCertService.message("register", id, ch) + "|0123456789abcdef0123456789abcdef")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(bad).contains("\"ok\":false");
        assertThat(register(m, s, id, k1)).contains("\"ok\":true");
        assertThat(m.perform(get("/").session(s)).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(certs.active(id)).isNotNull();

        // 2) 열흘 안에 다시 로그인: 인증서 단계 없음
        MockHttpSession s2 = login(mvc(), id);
        assertThat(s2.getAttribute(LoginCertService.PENDING)).isNull();

        // 3) 11일 지남: 서명해야 한다. 틀린 키는 거절, 맞는 키는 통과
        jdbc.update("UPDATE USER_CERT SET LAST_AUTH_AT = ? WHERE LOGIN_ID = ? AND STATUS = 'ACTIVE'", LocalDateTime.now().minusDays(11), id);
        MockMvc m3 = mvc();
        MockHttpSession s3 = login(m3, id);
        assertThat(s3.getAttribute(LoginCertService.PENDING)).isEqualTo("verify");
        assertThat(m3.perform(get("/civil").session(s3)).andReturn().getResponse().getRedirectedUrl()).isEqualTo("/login/cert");
        String c3 = challenge(m3, s3);
        assertThat(m3.perform(post("/login/cert/verify").session(s3).with(csrf()).param("signature", sign(keys(), LoginCertService.message("verify", id, c3))))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("\"ok\":false").contains("4번 더");
        c3 = challenge(m3, s3);
        // 다른 용도(등록)용 서명은 재사용 못 한다
        assertThat(m3.perform(post("/login/cert/verify").session(s3).with(csrf()).param("signature", sign(k1, LoginCertService.message("register", id, c3))))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("\"ok\":false");
        c3 = challenge(m3, s3);
        assertThat(m3.perform(post("/login/cert/verify").session(s3).with(csrf()).param("signature", sign(k1, LoginCertService.message("verify", id, c3))))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("\"ok\":true");
        assertThat(m3.perform(get("/").session(s3)).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(certs.active(id).lastAuthAt()).isAfter(LocalDateTime.now().minusMinutes(1));
        // 교체: 방금 인증서로 확인했으니 바로 된다
        assertThat(m3.perform(get("/mypage/cert").session(s3)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("인증서 교체");

        // 4) 분실: 관리자 재발급 코드 → 새 인증서, 예전 것 폐기
        jdbc.update("UPDATE USER_CERT SET LAST_AUTH_AT = ? WHERE LOGIN_ID = ? AND STATUS = 'ACTIVE'", LocalDateTime.now().minusDays(11), id);
        String code = certs.recoveryCode(id, TestUsers.admin());
        assertThat(certs.recoveryCode(id, TestUsers.general())).isNull();
        MockMvc m4 = mvc();
        MockHttpSession s4 = login(m4, id);
        assertThat(m4.perform(post("/login/cert/recover").session(s4).with(csrf()).param("code", "AAAAA-BBBBB")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8)).contains("맞지 않거나");
        assertThat(m4.perform(post("/login/cert/recover").session(s4).with(csrf()).param("code", code.toLowerCase().replace("-", "")))
                .andReturn().getResponse().getRedirectedUrl()).isEqualTo("/login/cert");
        String oldSerial = certs.active(id).serial();
        KeyPair k2 = keys();
        assertThat(register(m4, s4, id, k2)).contains("\"ok\":true");
        assertThat(certs.active(id).serial()).isNotEqualTo(oldSerial);
        assertThat(certs.active(id).issueReason()).isEqualTo("분실 재발급");
        assertThat(certs.useRecoveryCode(id, code)).as("코드는 한 번만").isFalse();
        // 재발급 확인 없이 인증서가 있는 계정에 새 인증서를 올릴 수는 없다
        assertThat(certs.register(users.findByLoginId(id), "ffffffffffffffffffffffffffffffff", "x", "y", "c", "s", null, false).ok()).isFalse();

        // 5) 관리자 폐기 → 다음 로그인 때 등록
        assertThat(certs.revoke(id, "퇴직", TestUsers.admin()).ok()).isTrue();
        assertThat(login(mvc(), id).getAttribute(LoginCertService.PENDING)).isEqualTo("register");
    }
}
