package egovframework.haengjeongnuli;

import static egovframework.haengjeongnuli.EPetitionApiTest.nonce;
import static egovframework.haengjeongnuli.EPetitionApiTest.signed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import egovframework.haengjeongnuli.civil.service.PersonRegService;
import egovframework.haengjeongnuli.civil.service.PersonVO;
import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.epetition.CitizenCertService;
import egovframework.haengjeongnuli.user.service.UserForm;
import egovframework.haengjeongnuli.user.service.UserService;

/**
 * 전자민원 공동인증서(NPKI): 창구 연결코드 → 인증서 연결 → 증명서 인터넷 발급 → 문서 진위확인, 창구 서식 인쇄.
 * 시험 인증서: src/test/resources/npki (시험용 인증기관이 발급한 '홍길동' RSA 2048 인증서, 실제 사람 아님)
 */
@SpringBootTest(properties = "haengjeongnuli.npki.trust-dir=src/test/resources/npki/trust")
class CitizenNpkiTest {

    static final String API = "/api/epetition/v1";

    @Autowired WebApplicationContext ctx;
    @Autowired UserService users;
    @Autowired PersonRegService persons;
    @Autowired CitizenCertService npki;
    final ObjectMapper json = new ObjectMapper();

    MockMvc mvc() {
        return MockMvcBuilders.webAppContextSetup(ctx)
                .apply(org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity()).build();
    }

    JsonNode call(MockHttpServletRequestBuilder r, int expect) throws Exception {
        var res = mvc().perform(r).andExpect(status().is(expect)).andReturn();
        return json.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    JsonNode apiPost(String path, Object body, int expect) throws Exception {
        return call(signed("POST", API + path, json.writeValueAsString(body), nonce()), expect);
    }

    JsonNode apiGet(String path, int expect) throws Exception {
        return call(signed("GET", API + path, null, nonce()), expect);
    }

    static String b64(Path p) throws Exception {
        return Base64.getEncoder().encodeToString(Files.readAllBytes(p));
    }

    static String sign(String message) throws Exception {
        PrivateKey key = KeyFactory.getInstance("RSA").generatePrivate(
                new PKCS8EncodedKeySpec(Files.readAllBytes(Path.of("src/test/resources/npki/user.pk8"))));
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(key);
        s.update(message.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(s.sign());
    }

    LoginUser counter() {
        String id = "n" + UUID.randomUUID().toString().substring(0, 8);
        UserForm f = new UserForm();
        f.setLoginId(id);
        f.setUserName("창구주무관");
        f.setDeptName("민원봉사과");
        f.setRole(LoginUser.Role.COUNTER);
        f.setPassword("Staff-pass-77!");
        users.create(f);
        LoginUser u = users.findByLoginId(id);
        u.setPasswordChangedAt(LocalDateTime.now());
        return u;
    }

    PersonVO hong(LoginUser me) {
        Random r = new Random();
        PersonRegService.Form f = new PersonRegService.Form();
        f.name = "홍길동";
        f.sex = "M";
        f.birthDate = LocalDate.of(1985, 3, 1);
        f.basePlace = "가상특별시 누리구 행정로 1";
        f.address = "가상특별시 누리구 행정로 1, 202동 1202호";
        f.fromOrg = "가상도 이전군";
        f.regNo = PersonRegService.withCheck(String.format("19850301-%05d-%07d", r.nextInt(100000), r.nextInt(10000000)));
        var res = persons.transfer(f, me);
        assertThat(res.ok()).as(res.message()).isTrue();
        return persons.get(res.id());
    }

    long member() throws Exception {
        String id = "np" + UUID.randomUUID().toString().substring(0, 8).replaceAll("[^a-z0-9]", "a");
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("loginId", id);
        b.put("password", "Tq7-Rivers-Blue!");
        b.put("name", "홍길동");
        b.put("mobile", "01098765432");
        b.put("email", "hong@example.com");
        b.put("termsConsent", true);
        b.put("privacyConsent", true);
        return apiPost("/members", b, 200).get("data").get("memberId").asLong();
    }

    String challenge(long mid, String purpose) throws Exception {
        return apiPost("/members/" + mid + "/npki/challenge", Map.of("purpose", purpose), 200).get("data").get("challenge").asText();
    }

    @Test
    void 창구_연결코드로_공동인증서를_연결하고_증명서를_발급받아_진위확인한다() throws Exception {
        assertThat(npki.checksChain()).isTrue();
        LoginUser me = counter();
        PersonVO p = hong(me);
        String cert = b64(Path.of("src/test/resources/npki/user.der"));

        // 창구: 신분증 확인·서면 동의 체크 없이는 코드가 안 나온다
        MockMvc staff = TestUsers.mvcAs(ctx, me);
        var none = staff.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/civil/persons/" + p.getPersonId() + "/npki-code"))
                .andReturn();
        assertThat(none.getFlashMap().get("npkiCode")).isNull();
        var ok = staff.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/civil/persons/" + p.getPersonId() + "/npki-code")
                .param("idChecked", "Y").param("consent", "Y")).andReturn();
        String code = (String) ok.getFlashMap().get("npkiCode");
        assertThat(code).matches("\\d{4}-\\d{4}");
        assertThat(staff.perform(get("/civil/persons/" + p.getPersonId())).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("전자민원 공동인증서").contains("연결된 공동인증서가 없습니다");

        long mid = member();
        assertThat(apiGet("/members/" + mid + "/npki", 200).get("data").get("linked").asBoolean()).isFalse();

        // 동의 안 하면 거절
        Map<String, Object> reg = new LinkedHashMap<>();
        reg.put("regNo", p.getRegNo());
        reg.put("code", code);
        reg.put("cert", cert);
        String ch = challenge(mid, "register");
        reg.put("signature", sign(CitizenCertService.registerMessage(mid, p.getRegNo(), ch)));
        reg.put("consent", false);
        assertThat(apiPost("/members/" + mid + "/npki", reg, 400).get("error").asText()).isEqualTo("consent_required");
        // 코드가 틀리면 거절
        reg.put("consent", true);
        reg.put("code", "0000-0000".equals(code) ? "1111-1111" : "0000-0000");
        assertThat(apiPost("/members/" + mid + "/npki", reg, 400).get("error").asText()).isEqualTo("not_matched");
        // 다른 내용에 서명하면 거절
        reg.put("code", code);
        ch = challenge(mid, "register");
        reg.put("signature", sign(CitizenCertService.registerMessage(mid, p.getRegNo(), ch + "x")));
        assertThat(apiPost("/members/" + mid + "/npki", reg, 400).get("error").asText()).isEqualTo("bad_signature");
        // 바르게
        ch = challenge(mid, "register");
        reg.put("signature", sign(CitizenCertService.registerMessage(mid, p.getRegNo(), ch)));
        JsonNode st = apiPost("/members/" + mid + "/npki", reg, 200).get("data");
        assertThat(st.get("linked").asBoolean()).isTrue();
        assertThat(st.get("holder").asText()).isEqualTo("홍길동");
        assertThat(st.get("name").asText()).isEqualTo("홍길동");
        // 같은 코드는 다시 못 쓴다
        ch = challenge(mid, "register");
        reg.put("signature", sign(CitizenCertService.registerMessage(mid, p.getRegNo(), ch)));
        assertThat(apiPost("/members/" + mid + "/npki", reg, 400).get("error").asText()).isEqualTo("code_expired");
        assertThat(staff.perform(get("/civil/persons/" + p.getPersonId())).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("연결됨").contains("Haengjeongnuli Test");

        // 발급할 수 있는 증명서와 동의 문구
        JsonNode forms = apiGet("/cert-forms", 200).get("data");
        long formId = -1;
        for (JsonNode f : forms.get("items")) if (f.get("name").asText().startsWith("기본증명서")) formId = f.get("formId").asLong();
        assertThat(formId).isPositive();
        assertThat(forms.get("consents").toString()).contains("보유·이용 기간").contains("동의를 거부할 권리");

        Map<String, Object> iss = new LinkedHashMap<>();
        // 발급 전 미리 확인: 연결된 인증서면 뒤에서 시작, 다른 회원·엉뚱한 값이면 하지 않음
        assertThat(apiPost("/members/" + mid + "/npki/precheck", Map.of("cert", cert), 200).get("data").get("started").asBoolean()).isTrue();
        assertThat(apiPost("/members/" + mid + "/npki/precheck", Map.of("cert", "not-a-cert"), 200).get("data").get("started").asBoolean()).isFalse();
        iss.put("formId", formId);
        iss.put("purpose", "회사 제출");
        iss.put("cert", cert);
        ch = challenge(mid, "issue");
        iss.put("signature", sign(CitizenCertService.issueMessage(mid, formId, "회사 제출", ch)));
        assertThat(apiPost("/members/" + mid + "/certs", iss, 400).get("error").asText()).isEqualTo("consent_required");
        iss.put("consent", true);
        JsonNode doc = apiPost("/members/" + mid + "/certs", iss, 200).get("data");
        String issueNo = doc.get("issueNo").asText();
        byte[] pdf = Base64.getDecoder().decode(doc.get("pdf").asText());
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        // 한 번 쓴 서명 값은 다시 못 쓴다
        assertThat(apiPost("/members/" + mid + "/certs", iss, 400).get("error").asText()).isEqualTo("challenge_expired");

        JsonNode mine = apiGet("/members/" + mid + "/certs", 200).get("data").get("items");
        assertThat(mine.get(0).get("issueNo").asText()).isEqualTo(issueNo);
        assertThat(apiGet("/members/" + mid + "/certs/" + issueNo, 200).get("data").get("pdf").asText()).isEqualTo(doc.get("pdf").asText());
        long other = member();
        apiGet("/members/" + other + "/certs/" + issueNo, 404);
        // 연결 안 된 회원은 발급 못 함
        ch = challenge(other, "issue");
        iss.put("signature", sign(CitizenCertService.issueMessage(other, formId, "회사 제출", ch)));
        assertThat(apiPost("/members/" + other + "/certs", iss, 403).get("error").asText()).isEqualTo("no_cert");

        // 문서 진위확인: 번호+발급일자 → 발급 사실, 행정등록번호까지 → 원본, 파일 지문 → 같은 파일인지
        String day = java.time.LocalDate.now().toString();
        JsonNode v = apiPost("/certs/verify", Map.of("issueNo", issueNo, "issueDate", day), 200).get("data");
        assertThat(v.get("found").asBoolean()).isTrue();
        assertThat(v.get("subject").asText()).isEqualTo("홍*동");
        assertThat(v.get("issuedBy").asText()).isEqualTo("인터넷 발급");
        assertThat(v.get("hasOriginal").asBoolean()).isTrue();
        assertThat(v.has("pdf")).isFalse();
        assertThat(v.has("fileChecked")).isFalse();
        // 발급일자가 다르면 없는 것과 같이 답한다 (번호 훑기 막기)
        JsonNode wrongDay = apiPost("/certs/verify", Map.of("issueNo", issueNo, "issueDate", "2001-01-01"), 200).get("data");
        assertThat(wrongDay.get("found").asBoolean()).isFalse();
        assertThat(wrongDay.has("certType")).isFalse();
        apiPost("/certs/verify", Map.of("issueNo", issueNo), 400);
        apiPost("/certs/verify", Map.of("issueNo", issueNo, "issueDate", day, "sha256", "zz"), 400);
        byte[] original = java.util.Base64.getDecoder().decode(doc.get("pdf").asText());
        String good = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(original));
        byte[] edited = original.clone();
        edited[edited.length / 2] ^= 1;
        String bad = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(edited));
        JsonNode f1 = apiPost("/certs/verify", Map.of("issueNo", issueNo, "issueDate", day, "sha256", good), 200).get("data");
        assertThat(f1.get("fileChecked").asBoolean()).isTrue();
        assertThat(f1.get("fileMatched").asBoolean()).isTrue();
        JsonNode f2 = apiPost("/certs/verify", Map.of("issueNo", issueNo, "issueDate", day, "sha256", bad), 200).get("data");
        assertThat(f2.get("fileMatched").asBoolean()).isFalse();
        JsonNode v2 = apiPost("/certs/verify", Map.of("issueNo", issueNo, "issueDate", day, "regNo", "000"), 200).get("data");
        assertThat(v2.get("regNoMatched").asBoolean()).isFalse();
        assertThat(v2.has("pdf")).isFalse();
        JsonNode v3 = apiPost("/certs/verify", Map.of("issueNo", issueNo, "issueDate", day, "regNo", p.getRegNo()), 200).get("data");
        assertThat(v3.get("regNoMatched").asBoolean()).isTrue();
        assertThat(v3.get("pdf").asText()).isEqualTo(doc.get("pdf").asText());
        assertThat(apiPost("/certs/verify", Map.of("issueNo", "1999-000001", "issueDate", day), 200).get("data").get("found").asBoolean()).isFalse();
        apiPost("/certs/verify", Map.of("issueNo", "abc", "issueDate", day), 400);

        // 해지하면 발급 못 함
        assertThat(apiPost("/members/" + mid + "/npki/revoke", Map.of(), 200).get("data").get("linked").asBoolean()).isFalse();
        ch = challenge(mid, "issue");
        iss.put("signature", sign(CitizenCertService.issueMessage(mid, formId, "회사 제출", ch)));
        assertThat(apiPost("/members/" + mid + "/certs", iss, 403).get("error").asText()).isEqualTo("no_cert");
    }

    @Test
    void 창구_서식을_A4에_여러장_찍어_인쇄한다() throws Exception {
        LoginUser me = counter();
        MockMvc staff = TestUsers.mvcAs(ctx, me);
        assertThat(staff.perform(get("/civil/counter-forms")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("증명서 교부 신청서").contains("공동인증서 연결 안내 쪽지").contains("A4에 8장");
        String consent = staff.perform(get("/civil/counter-forms/print").param("form", "cert-consent").param("n", "2"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(consent).contains("size: A4 landscape").contains("보유·이용 기간").contains("동의를 거부할 권리");
        assertThat(consent.split("class=\"cell\"").length - 1).isEqualTo(2);
        String slips = staff.perform(get("/civil/counter-forms/print").param("form", "npki-slip").param("n", "8").param("pages", "2"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(slips.split("class=\"cell\"").length - 1).isEqualTo(16);
        // 고를 수 없는 크기는 기본으로
        String req = staff.perform(get("/civil/counter-forms/print").param("form", "cert-request").param("n", "8"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(req.split("class=\"cell\"").length - 1).isEqualTo(1);
        assertThat(staff.perform(get("/civil/counter-forms/print").param("form", "nope")).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(TestUsers.mvcAs(ctx, TestUsers.general()).perform(get("/civil/counter-forms")).andReturn().getResponse().getStatus()).isEqualTo(403);
        // FORM_DUMP=폴더 를 주면 모든 서식·크기를 HTML 로 저장 (눈으로 확인용)
        String dump = System.getenv("FORM_DUMP");
        if (dump != null && !dump.isBlank()) {
            for (var f : egovframework.haengjeongnuli.civil.web.CounterFormController.FORMS) {
                for (int k : f.layouts()) {
                    String html = staff.perform(get("/civil/counter-forms/print").param("form", f.id()).param("n", "" + k))
                            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
                    Files.writeString(Path.of(dump).resolve(f.id() + "-" + k + ".html"), html);
                }
            }
        }
    }
}
