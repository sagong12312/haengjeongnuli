package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.hwp.HwpFormService;
import egovframework.haengjeongnuli.cmm.hwp.HwpFormVO;
import egovframework.haengjeongnuli.user.service.UserForm;
import egovframework.haengjeongnuli.user.service.UserService;

/** 기관에서 받은 기본 한글 서식 4종이 서식함에 들어가고, 칸 이름(별칭)으로도 채워진다 */
@SpringBootTest
class BasicFormsTest {

    @Autowired WebApplicationContext ctx;
    @Autowired HwpFormService forms;
    @Autowired UserService users;

    @Test
    void 기본_서식이_들어가고_민원_화면에서_받는다() throws Exception {
        List<HwpFormVO> all = forms.list(true);
        for (String n : List.of("시정명령서", "시정권고서", "처리요청서", "처리서")) {
            HwpFormVO f = all.stream().filter(x -> n.equals(x.getName())).findFirst().orElseThrow(() -> new AssertionError(n + " 없음"));
            assertThat(f.getCategory()).isEqualTo("민원");
            MockMvc mvc = TestUsers.mvcAs(ctx, TestUsers.general());
            var res = mvc.perform(get("/forms/" + f.getFormId() + "/file")).andReturn().getResponse();
            assertThat(res.getStatus()).as(n).isEqualTo(200);
            assertThat(res.getContentAsByteArray().length).isGreaterThan(10_000);
        }
        // 법정 증명서 서식은 '증명' 분류, 채워 만들 수 없다 (보기·내려받기만)
        for (String n : List.of("가족관계기록부(일반)", "기본증명서(일반)", "기본등록표(등본)", "기본등록표(초본)")) {
            HwpFormVO f = all.stream().filter(x -> n.equals(x.getName())).findFirst().orElseThrow(() -> new AssertionError(n + " 없음"));
            assertThat(f.getCategory()).isEqualTo("증명");
            assertThat(f.isFillable()).isFalse();
            MockMvc g = TestUsers.mvcAs(ctx, TestUsers.general());
            assertThat(g.perform(get("/forms/" + f.getFormId() + "/file")).andReturn().getResponse().getStatus()).isEqualTo(200);
            assertThat(g.perform(get("/forms/" + f.getFormId() + "/fill")).andReturn().getResponse().getStatus()).isEqualTo(404);
        }
        // 창구에서 민원을 받고 그 민원 화면에 민원 서식이 보인다
        String id = "b" + UUID.randomUUID().toString().substring(0, 8);
        UserForm uf = new UserForm();
        uf.setLoginId(id);
        uf.setUserName("창구");
        uf.setDeptName("민원봉사과");
        uf.setRole(LoginUser.Role.COUNTER);
        uf.setPassword("Staff-pass-77!");
        users.create(uf);
        LoginUser counter = users.findByLoginId(id);
        counter.setPasswordChangedAt(LocalDateTime.now());
        MockMvc mvc = TestUsers.mvcAs(ctx, counter);
        String url = mvc.perform(post("/civil/new").param("kind", "SUGGESTION").param("route", "방문").param("lawInterpretation", "false")
                .param("name", "홍길동").param("mobile", "010-1111-2222").param("notify", "우편").param("title", "서식 시험 " + UUID.randomUUID())
                .param("content", "내용").param("privacyConsent", "true")).andReturn().getResponse().getRedirectedUrl();
        long cid = Long.parseLong(url.substring("/civil/".length()));
        String view = mvc.perform(get(url)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(view).contains("민원 서식 (한글)").contains("시정명령서").contains("처리요청서");
        // 칸 이름(별칭)으로도 값이 나온다
        Map<String, String> v = forms.values("civil", cid, counter);
        assertThat(v.get("처리요청자")).isEqualTo("홍길동");
        assertThat(v.get("행정처리번호")).isEqualTo(v.get("민원번호"));
        assertThat(v.get("명령담당자")).isEqualTo("창구");
        assertThat(HwpFormService.KNOWN).containsKey("권고일시");
    }
}
