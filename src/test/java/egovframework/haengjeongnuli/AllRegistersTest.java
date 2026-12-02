package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.reg.RegCatalog;
import egovframework.haengjeongnuli.reg.RegDef;
import egovframework.haengjeongnuli.reg.RegService;
import egovframework.haengjeongnuli.user.service.UserForm;
import egovframework.haengjeongnuli.user.service.UserService;

/** 모든 대장(200종): 목록·새로 쓰기 화면이 열리고, 필수 칸만 채워 저장되며, 저장한 글이 열린다 */
@SpringBootTest
class AllRegistersTest {

    @Autowired WebApplicationContext ctx;
    @Autowired RegService reg;
    @Autowired UserService users;

    @Test
    void 모든_대장이_열리고_저장된다() throws Exception {
        assertThat(RegCatalog.all()).hasSizeGreaterThanOrEqualTo(200);
        String id = "r" + UUID.randomUUID().toString().substring(0, 8);
        UserForm f = new UserForm();
        f.setLoginId(id);
        f.setUserName("대장점검");
        f.setDeptName("대장점검과");
        f.setRole(LoginUser.Role.GENERAL);
        f.setPassword("Staff-pass-77!");
        users.create(f);
        LoginUser u = users.findByLoginId(id);
        u.setPasswordChangedAt(LocalDateTime.now());
        MockMvc mvc = TestUsers.mvcAs(ctx, u);
        for (RegDef d : RegCatalog.all()) {
            Map<String, String> p = new HashMap<>();
            for (RegDef.Field fld : d.getFields()) {
                if (!fld.isRequired()) {
                    continue;
                }
                p.put("f_" + fld.getKey(), switch (fld.getType()) {
                    case "D" -> LocalDate.now().toString();
                    case "N" -> "3";
                    case "S" -> fld.getOptions().get(0);
                    case "P" -> "010-1234-5678";
                    default -> "점검 " + d.getCode();
                });
            }
            RegService.Result r = reg.save(d, null, p, null, u);
            assertThat(r.ok()).as(d.getCode() + ": " + r.message()).isTrue();
            String list = mvc.perform(get("/reg/" + d.getCode())).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(list).as(d.getCode()).contains(d.getName());
            assertThat(mvc.perform(get("/reg/" + d.getCode() + "/new")).andReturn().getResponse().getStatus()).as(d.getCode()).isEqualTo(200);
            assertThat(mvc.perform(get("/reg/" + d.getCode() + "/" + r.id())).andReturn().getResponse().getStatus()).as(d.getCode() + " 보기").isEqualTo(200);
        }
        assertThat(mvc.perform(get("/reg")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("인사·복무").contains("복지·돌봄").contains("정보·홍보");
    }
}
