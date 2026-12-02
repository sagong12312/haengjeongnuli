package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import egovframework.haengjeongnuli.civil.service.CivilProcessService;
import egovframework.haengjeongnuli.civil.service.ResultType;
import egovframework.haengjeongnuli.epetition.EPetitionAuthFilter;

/** 행정누리 전자민원 연동 API */
@SpringBootTest
class EPetitionApiTest {

    static final byte[] SECRET = "test-secret-for-epetition-api-0123456789".getBytes(StandardCharsets.UTF_8);

    @Autowired WebApplicationContext ctx;
    @Autowired CivilProcessService process;
    final ObjectMapper json = new ObjectMapper();

    MockMvc mvc() {
        return MockMvcBuilders.webAppContextSetup(ctx)
                .apply(org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity()).build();
    }

    /** 전자민원 서버가 하는 것처럼 서명해 보낸다 */
    static MockHttpServletRequestBuilder signed(String method, String path, String body, String nonce) {
        return signed(method, path, body, nonce, "203.0.113.7");
    }

    static MockHttpServletRequestBuilder signed(String method, String path, String body, String nonce, String clientIp) {
        String ts = String.valueOf(Instant.now().getEpochSecond());
        byte[] b = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        String sig = EPetitionAuthFilter.sign(SECRET, method, path, ts, nonce, b);
        MockHttpServletRequestBuilder r = "POST".equals(method) ? post(path) : get(path);
        if (body != null) {
            r.contentType(MediaType.APPLICATION_JSON).content(b);
        }
        return r.header("X-EP-Timestamp", ts).header("X-EP-Nonce", nonce).header("X-EP-Signature", sig).header("X-EP-Client-IP", clientIp);
    }

    static String nonce() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    @org.springframework.beans.factory.annotation.Autowired
    egovframework.haengjeongnuli.civil.service.CivilSupplementService supplements;

    JsonNode call(MockHttpServletRequestBuilder r, int expect) throws Exception {
        MvcResult res = mvc().perform(r).andExpect(status().is(expect)).andReturn();
        return json.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void 접수하고_비밀번호로_조회하고_공개_상담으로_게시한다() throws Exception {
        String title = "가로등 고장 " + UUID.randomUUID().toString().substring(0, 6);
        String body = "{\"kind\":\"OTHER\",\"name\":\"홍길동\",\"mobile\":\"010-1234-5678\",\"title\":\"" + title + "\","
                + "\"content\":\"중앙로 가로등이 꺼져 있습니다.\",\"password\":\"abc12345\",\"publicConsent\":true,\"privacyConsent\":true}";

        // 서명 없이·틀린 서명·다른 경로 서명은 막는다
        mvc().perform(post("/api/epetition/v1/complaints").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        mvc().perform(post("/api/epetition/v1/complaints").contentType(MediaType.APPLICATION_JSON).content(body + " ")
                .header("X-EP-Timestamp", Instant.now().getEpochSecond()).header("X-EP-Nonce", nonce())
                .header("X-EP-Signature", "00")).andExpect(status().isUnauthorized());
        // 다른 곳에서 오면 막는다
        mvc().perform(signed("POST", "/api/epetition/v1/complaints", body, nonce()).with(r -> { r.setRemoteAddr("10.9.9.9"); return r; }))
                .andExpect(status().isForbidden());

        // 전화번호: 엉터리는 막고, 하이픈 없이 보내도 같은 꼴로 저장
        assertThat(call(signed("POST", "/api/epetition/v1/complaints", body.replace("010-1234-5678", "abc"), nonce()), 422)
                .get("error").asText()).isEqualTo("invalid_input");
        // 비밀번호 규칙
        assertThat(call(signed("POST", "/api/epetition/v1/complaints", body.replace("abc12345", "1234"), nonce()), 422)
                .get("error").asText()).isEqualTo("invalid_password");
        // 법정민원은 받지 않는다
        assertThat(call(signed("POST", "/api/epetition/v1/complaints", body.replace("OTHER", "LEGAL"), nonce()), 422)
                .get("error").asText()).isEqualTo("invalid_kind");

        String n = nonce();
        JsonNode ok = call(signed("POST", "/api/epetition/v1/complaints", body, n), 200);
        String receiptNo = ok.get("data").get("receiptNo").asText();
        assertThat(receiptNo).matches("\\d{4}-\\d{6}");
        assertThat(ok.get("data").has("complaintId")).isFalse();
        assertThat(process.get(Long.parseLong(receiptNo.substring(5))).getMobile()).isEqualTo("010-1234-5678");
        // 같은 논스로 다시 보내면 막는다 (재전송)
        call(signed("POST", "/api/epetition/v1/complaints", body, n), 401);

        // 조회: 틀린 비밀번호, 없는 번호는 같은 답
        String look = "{\"receiptNo\":\"" + receiptNo + "\",\"password\":\"%s\"}";
        assertThat(call(signed("POST", "/api/epetition/v1/complaints/lookup", look.formatted("wrong999"), nonce()), 401)
                .get("error").asText()).isEqualTo("not_matched");
        assertThat(call(signed("POST", "/api/epetition/v1/complaints/lookup", "{\"receiptNo\":\"1999-999999\",\"password\":\"abc12345\"}", nonce()), 401)
                .get("error").asText()).isEqualTo("not_matched");
        JsonNode d = call(signed("POST", "/api/epetition/v1/complaints/lookup", look.formatted("abc12345"), nonce()), 200).get("data");
        assertThat(d.get("title").asText()).isEqualTo(title);
        assertThat(d.get("statusLabel").asText()).isEqualTo("접수");
        assertThat(d.get("steps").get(0).get("step").asText()).isEqualTo("접수");
        assertThat(d.get("deadlineMoved").asBoolean()).isFalse();
        assertThat(d.has("supplement")).isFalse();
        // 보완요구를 하면 본인 조회에 무엇을 언제까지 내야 하는지 나온다
        long cid = Long.parseLong(receiptNo.substring(5));
        var sr = supplements.request(cid, "현장 사진을 보내 주세요", java.time.LocalDate.now().plusDays(5), "전자문서", TestUsers.admin());
        assertThat(sr.ok()).as(sr.message()).isTrue();
        d = call(signed("POST", "/api/epetition/v1/complaints/lookup", look.formatted("abc12345"), nonce()), 200).get("data");
        assertThat(d.get("supplement").get("items").asText()).isEqualTo("현장 사진을 보내 주세요");
        assertThat(d.get("supplement").get("again").asBoolean()).isFalse();
        assertThat(d.get("steps").toString()).contains("보완 요구");
        long sid = ((Number) supplements.open(cid).get("id")).longValue();
        assertThat(supplements.done(cid, sid, TestUsers.admin()).ok()).isTrue();
        d = call(signed("POST", "/api/epetition/v1/complaints/lookup", look.formatted("abc12345"), nonce()), 200).get("data");
        assertThat(d.has("supplement")).isFalse();

        // 처리 완료 → 결과가 보이고, 게시하면 공개 상담 목록에 이름을 가려 나온다
        long id = process.get(Long.parseLong(receiptNo.substring(5))) != null ? Long.parseLong(receiptNo.substring(5)) : -1;
        assertThat(process.complete(id, ResultType.ANSWER, "가로등을 고쳤습니다.", null, "문자", TestUsers.admin()).ok()).isTrue();
        d = call(signed("POST", "/api/epetition/v1/complaints/lookup", look.formatted("abc12345"), nonce()), 200).get("data");
        assertThat(d.get("result").get("text").asText()).isEqualTo("가로등을 고쳤습니다.");
        assertThat(d.toString()).doesNotContain("admin-t"); // 담당 직원 아이디는 보내지 않는다

        assertThat(call(signed("GET", "/api/epetition/v1/consultations/" + id, null, nonce()), 404).get("error").asText()).isEqualTo("not_found");
        MockMvc admin = TestUsers.mvcAs(ctx, TestUsers.admin());
        admin.perform(post("/civil/" + id + "/publish").param("on", "true"));
        String tag = title.substring(title.length() - 6);
        JsonNode list = call(signed("GET", "/api/epetition/v1/consultations?page=1&q=" + tag, null, nonce()), 200).get("data");
        assertThat(list.get("total").asInt()).isEqualTo(1);
        assertThat(list.get("items").get(0).get("name").asText()).isEqualTo("홍*동");
        assertThat(call(signed("GET", "/api/epetition/v1/consultations/" + id, null, nonce()), 200).get("data").get("result").get("text").asText())
                .isEqualTo("가로등을 고쳤습니다.");

        // 다섯 번 틀리면 잠긴다 (맞는 비밀번호도 잠시 안 됨)
        for (int i = 0; i < 5; i++) {
            call(signed("POST", "/api/epetition/v1/complaints/lookup", look.formatted("wrong999"), nonce()), 401);
        }
        assertThat(call(signed("POST", "/api/epetition/v1/complaints/lookup", look.formatted("abc12345"), nonce()), 423).get("error").asText())
                .isEqualTo("locked");

        // 직원 화면 경로는 이 연동 인증으로 열리지 않는다
        mvc().perform(signed("GET", "/civil", null, nonce())).andExpect(status().is3xxRedirection());
    }

    @Test
    void 한_IP가_여러_접수번호에_비밀번호를_넣어_보면_막는다() throws Exception {
        String ip = "198.51.100." + (int) (Math.random() * 200 + 1);
        // 서로 다른 접수번호(없는 번호 포함)에 같은 비밀번호를 10번 → 그 IP는 잠시 조회 불가
        for (int i = 0; i < 10; i++) {
            String look = "{\"receiptNo\":\"2025-" + String.format("%06d", 900000 + i) + "\",\"password\":\"qwer1234\"}";
            call(signed("POST", "/api/epetition/v1/complaints/lookup", look, nonce(), ip), 401);
        }
        String look = "{\"receiptNo\":\"2025-999999\",\"password\":\"qwer1234\"}";
        assertThat(call(signed("POST", "/api/epetition/v1/complaints/lookup", look, nonce(), ip), 429).get("error").asText())
                .isEqualTo("too_many_attempts");
        // 다른 IP는 영향 없음
        call(signed("POST", "/api/epetition/v1/complaints/lookup", look, nonce(), "192.0.2.55"), 401);
    }

    @Test
    void HTTPS를_요구하면_http_요청은_막는다() throws Exception {
        EPetitionAuthFilter f = new EPetitionAuthFilter(true, new String(SECRET, StandardCharsets.UTF_8), "127.0.0.1/32", 300, true);
        org.springframework.mock.web.MockHttpServletRequest req = new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/epetition/v1/consultations");
        req.setRemoteAddr("127.0.0.1");
        org.springframework.mock.web.MockHttpServletResponse res = new org.springframework.mock.web.MockHttpServletResponse();
        f.doFilter(req, res, new org.springframework.mock.web.MockFilterChain());
        assertThat(res.getStatus()).isEqualTo(403);
        assertThat(res.getContentAsString()).contains("https_required");
        // 한글 비밀값은 연동을 열지 않는다 (양쪽이 길이를 다르게 세는 문제)
        EPetitionAuthFilter korean = new EPetitionAuthFilter(true, "내PC-시험용-비밀값-0123456789abcdefghijk", "127.0.0.1/32", 300, false);
        org.springframework.mock.web.MockHttpServletResponse r2 = new org.springframework.mock.web.MockHttpServletResponse();
        korean.doFilter(req, r2, new org.springframework.mock.web.MockFilterChain());
        assertThat(r2.getStatus()).isEqualTo(404);
    }

    @Test
    void 비밀번호를_잊으면_직원이_본인_확인_뒤_새로_정해_준다() throws Exception {
        String body = "{\"kind\":\"OTHER\",\"name\":\"김잊음\",\"mobile\":\"010-2222-3333\",\"title\":\"재설정 시험\","
                + "\"content\":\"내용\",\"password\":\"forget123\",\"privacyConsent\":true}";
        String receiptNo = call(signed("POST", "/api/epetition/v1/complaints", body, nonce(), "192.0.2.77"), 200).get("data").get("receiptNo").asText();
        long id = Long.parseLong(receiptNo.substring(5));
        MockMvc counter = TestUsers.mvcAs(ctx, TestUsers.counter());
        // 본인 확인 표시 없이는 안 된다
        counter.perform(post("/civil/" + id + "/lookup-password"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("message",
                        org.hamcrest.Matchers.containsString("본인인지 먼저 확인")));
        MvcResult r = counter.perform(post("/civil/" + id + "/lookup-password").param("identityChecked", "true")).andReturn();
        String pw = (String) r.getFlashMap().get("newLookupPassword");
        assertThat(pw).matches("[a-z]{6}\\d{4}");
        String look = "{\"receiptNo\":\"" + receiptNo + "\",\"password\":\"%s\"}";
        call(signed("POST", "/api/epetition/v1/complaints/lookup", look.formatted("forget123"), nonce(), "192.0.2.77"), 401);
        assertThat(call(signed("POST", "/api/epetition/v1/complaints/lookup", look.formatted(pw), nonce(), "192.0.2.77"), 200)
                .get("data").get("title").asText()).isEqualTo("재설정 시험");
        // 창구에서 직접 받은 민원은 조회 비밀번호가 없어 재설정할 수 없다 (화면에도 안 나옴)
        String page = counter.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/civil/" + id))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("전자민원 조회 비밀번호").doesNotContain(pw);
    }

    @Test
    void 사진_PDF를_붙이면_구비서류로_들어가고_형식을_속인_파일은_접수하지_않는다() throws Exception {
        java.util.Base64.Encoder b64 = java.util.Base64.getEncoder();
        byte[] png = new byte[64];
        byte[] sig = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        System.arraycopy(sig, 0, png, 0, sig.length);
        String pdf = b64.encodeToString("%PDF-1.4\n%fake\n".getBytes(StandardCharsets.US_ASCII));
        String head = "{\"kind\":\"OTHER\",\"name\":\"첨부시험\",\"mobile\":\"010-3333-4444\",\"title\":\"첨부 민원\","
                + "\"content\":\"사진을 붙입니다\",\"password\":\"attach123\",\"privacyConsent\":true,\"files\":";
        // 형식을 속인 파일(png 이름에 다른 내용) → 접수 안 함
        String bad = head + "[{\"name\":\"현장.png\",\"contentBase64\":\"" + b64.encodeToString("MZ not png".getBytes()) + "\"}]}";
        assertThat(call(signed("POST", "/api/epetition/v1/complaints", bad, nonce(), "192.0.2.88"), 422).get("error").asText()).isEqualTo("invalid_file");
        // 허용하지 않는 형식
        String exe = head + "[{\"name\":\"a.exe\",\"contentBase64\":\"AAAA\"}]}";
        assertThat(call(signed("POST", "/api/epetition/v1/complaints", exe, nonce(), "192.0.2.88"), 422).get("message").asText()).contains("사진");
        // 4개는 안 됨
        String one = "{\"name\":\"a.pdf\",\"contentBase64\":\"" + pdf + "\"}";
        String four = head + "[" + String.join(",", one, one, one, one) + "]}";
        assertThat(call(signed("POST", "/api/epetition/v1/complaints", four, nonce(), "192.0.2.88"), 422).get("message").asText()).contains("3개");
        // 정상
        String ok = head + "[{\"name\":\"현장 사진.png\",\"contentBase64\":\"" + b64.encodeToString(png) + "\"}," + one + "]}";
        JsonNode d = call(signed("POST", "/api/epetition/v1/complaints", ok, nonce(), "192.0.2.88"), 200).get("data");
        assertThat(d.get("files").asInt()).isEqualTo(2);
        long id = Long.parseLong(d.get("receiptNo").asText().substring(5));
        assertThat(ctx.getBean(egovframework.haengjeongnuli.civil.service.CivilFileService.class).list(id))
                .extracting(f -> f.getOriginalName()).containsExactlyInAnyOrder("현장 사진.png", "a.pdf");
    }
}
