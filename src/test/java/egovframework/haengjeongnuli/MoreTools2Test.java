package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import egovframework.haengjeongnuli.reg.MoreTools;

/** 업무 도구 2차 10종 */
@SpringBootTest
class MoreTools2Test {

    @Autowired WebApplicationContext ctx;

    @Test
    void 계산이_맞다() {
        assertThat(MoreTools.koreanMoney(1_200_000)).isEqualTo("일백이십만");
        assertThat(MoreTools.koreanMoney(305_000_010)).isEqualTo("삼억오백만일십");
        assertThat(MoreTools.retireDate(LocalDate.of(1966, 3, 5), 60)).isEqualTo(LocalDate.of(2026, 6, 30));
        assertThat(MoreTools.retireDate(LocalDate.of(1966, 8, 5), 60)).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(MoreTools.vat(110_000, true)).containsEntry("supply", 100_000L).containsEntry("tax", 10_000L);
        assertThat(MoreTools.vat(100_000, false)).containsEntry("total", 110_000L);
        assertThat(MoreTools.withholding(500_000, "biz")).containsEntry("income", 15_000L).containsEntry("local", 1_500L).containsEntry("net", 483_500L);
        assertThat(MoreTools.withholding(500_000, "other")).containsEntry("income", 40_000L).containsEntry("local", 4_000L);
        assertThat(MoreTools.deposit(12_345_678, new BigDecimal("10"))).isEqualTo(1_234_567L);
        assertThat(MoreTools.age(LocalDate.of(2000, 12, 31), LocalDate.of(2026, 12, 30))).isEqualTo(25);
    }

    @Test
    void 화면에서_계산된다() throws Exception {
        MockMvc mvc = TestUsers.mvcAs(ctx, TestUsers.general());
        String p = mvc.perform(get("/tools/more").param("tool", "korMoney").param("a", "1,200,000")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(p).contains("일금 일백이십만원정");
        p = mvc.perform(get("/tools/more").param("tool", "workdays").param("d1", "2026-12-07").param("d2", "2026-12-11")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(p).contains("근무일 5일");
        p = mvc.perform(get("/tools/more").param("tool", "addWorkdays").param("d1", "2026-12-04").param("a", "1")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(p).contains("2026-12-07");
        p = mvc.perform(get("/tools/more").param("tool", "childcare").param("d1", "2018-05-10")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(p).contains("2027-05-09");
        p = mvc.perform(get("/tools/more").param("tool", "withhold").param("a", "abc")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(p).contains("금액");
        for (String t : new String[] {"age", "retire", "parental", "vat", "deposit"}) {
            assertThat(mvc.perform(get("/tools/more").param("tool", t)).andReturn().getResponse().getStatus()).isEqualTo(200);
        }
    }
}
