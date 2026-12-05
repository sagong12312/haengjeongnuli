package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

import egovframework.haengjeongnuli.civil.service.CivilConsentService;
import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.hr.service.HrLeaveService;
import egovframework.haengjeongnuli.reg.RegCatalog;
import egovframework.haengjeongnuli.reg.RegDef;
import egovframework.haengjeongnuli.user.service.UserForm;
import egovframework.haengjeongnuli.user.service.UserService;

/** 개인정보 동의: 항목별 동의 기록, 만 14세 미만 법정대리인, 동의서 출력, 자녀·질병휴직 동의, 대장 수집 근거 */
@SpringBootTest
class ConsentTest {

    @Autowired WebApplicationContext ctx;
    @Autowired UserService users;
    @Autowired CivilConsentService consents;
    @Autowired HrLeaveService leave;

    LoginUser staff(String name, String dept, LoginUser.Role role) {
        String id = "k" + UUID.randomUUID().toString().substring(0, 8);
        UserForm f = new UserForm();
        f.setLoginId(id);
        f.setUserName(name);
        f.setDeptName(dept);
        f.setRole(role);
        f.setPassword("Staff-pass-77!");
        users.create(f);
        LoginUser u = (LoginUser) users.loadUserByUsername(id);
        u.setPasswordChangedAt(LocalDateTime.now());
        return u;
    }

    MockHttpServletRequestBuilder receive(String title) {
        return post("/civil/new").param("kind", "SUGGESTION").param("route", "방문").param("lawInterpretation", "false")
                .param("name", "홍길동").param("mobile", "010-1111-2222").param("notify", "우편").param("title", title).param("content", "고쳐 주세요")
                .param("privacyConsent", "true");
    }

    @Test
    void 창구에서_항목별_동의와_법정대리인_동의를_기록하고_동의서를_뽑는다() throws Exception {
        LoginUser counter = staff("창구", "민원봉사과", LoginUser.Role.COUNTER);
        MockMvc mvc = TestUsers.mvcAs(ctx, counter);
        // 만 14세 미만인데 법정대리인 동의가 없으면 접수하지 않는다
        int st = mvc.perform(receive("어린이 민원 " + UUID.randomUUID()).param("minor", "true")).andReturn().getResponse().getStatus();
        assertThat(st).isEqualTo(400);
        String url = mvc.perform(receive("어린이 민원 " + UUID.randomUUID()).param("minor", "true").param("guardianName", "홍부모")
                        .param("guardianPhone", "01098765432").param("guardianConsent", "true").param("thirdPartyConsent", "true").param("surveyConsent", "true"))
                .andReturn().getResponse().getRedirectedUrl();
        assertThat(url).startsWith("/civil/");
        long id = Long.parseLong(url.substring("/civil/".length()));
        Map<String, Object> c = consents.view(id);
        assertThat(c.get("thirdPartyOk")).isEqualTo(true);
        assertThat(c.get("sensitiveOk")).isEqualTo(false);
        assertThat(c.get("surveyOk")).isEqualTo(true);
        assertThat(c.get("isMinor")).isEqualTo(true);
        assertThat(c.get("guardianPhone")).isEqualTo("010-9876-5432");
        assertThat(c.get("version")).isEqualTo(CivilConsentService.NOTICE_VERSION);
        String view = mvc.perform(get("/civil/" + id)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(view).contains("제3자 제공(다른 기관 이송) 동의").contains("민감정보 미동의").contains("법정대리인 홍부모").contains("동의서 인쇄");
        // 동의서: 빈 양식과 이 민원 확인용
        String blank = mvc.perform(get("/civil/consent-form")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(blank).contains("개인정보 수집·이용 동의").contains("제3자 제공 동의").contains("민감정보 처리 동의").contains("법정대리인").contains("서명");
        String filled = mvc.perform(get("/civil/" + id + "/consent-form")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(filled).contains("홍길동").contains("box on").contains("홍부모");
        // 일반 직원은 빈 동의서를 뽑지 않는다 (창구 업무)
        LoginUser general = staff("일반", "도로과", LoginUser.Role.GENERAL);
        assertThat(TestUsers.mvcAs(ctx, general).perform(get("/civil/consent-form")).andReturn().getResponse().getStatus()).isEqualTo(403);
        // 선택 동의 없이도 접수된다
        String url2 = mvc.perform(receive("선택 동의 없음 " + UUID.randomUUID())).andReturn().getResponse().getRedirectedUrl();
        assertThat(consents.view(Long.parseLong(url2.substring("/civil/".length()))).get("thirdPartyOk")).isEqualTo(false);
    }

    @Test
    void 자녀_정보와_질병휴직은_동의가_있어야_한다() {
        LoginUser me = staff("직원", "세무과", LoginUser.Role.GENERAL);
        assertThat(leave.addChild("첫째", LocalDate.now().minusYears(3), false, me).ok()).isFalse();
        assertThat(leave.addChild("첫째", LocalDate.now().minusYears(3), true, me).ok()).isTrue();
        LocalDate s = LocalDate.now().plusDays(10);
        assertThat(leave.apply("SICK", null, s, s.plusDays(30), "치료", false, me).message()).contains("민감정보");
        assertThat(leave.apply("SICK", null, s, s.plusDays(30), "치료", true, me).ok()).isTrue();
    }

    @Test
    void 개인정보가_있는_대장은_수집_근거를_적는다() {
        RegDef d = RegCatalog.get("privacyRequest");
        assertThat(d.getFields()).anyMatch(f -> "privacyBasis".equals(f.getKey()) && f.getOptions().get(0).contains("소관 업무"));
        RegDef noPii = RegCatalog.get("software");
        assertThat(noPii.getFields().stream().anyMatch(RegDef.Field::isPii)).isFalse();
        assertThat(noPii.getFields()).noneMatch(f -> "privacyBasis".equals(f.getKey()));
    }
}
