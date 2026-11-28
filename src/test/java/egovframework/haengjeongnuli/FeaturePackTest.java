package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.context.WebApplicationContext;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.notification.NotificationService;
import egovframework.haengjeongnuli.mail.MailService;
import egovframework.haengjeongnuli.reg.MoreTools;
import egovframework.haengjeongnuli.reg.RegCatalog;
import egovframework.haengjeongnuli.reg.RegDef;
import egovframework.haengjeongnuli.reg.RegService;
import egovframework.haengjeongnuli.user.service.UserForm;
import egovframework.haengjeongnuli.user.service.UserService;

/** 기능 묶음: 대장 추가·달력·일괄·알림, 계산 도구 2, 우편·택배 부과 */
@SpringBootTest
class FeaturePackTest {

    @Autowired WebApplicationContext ctx;
    @Autowired RegService reg;
    @Autowired MailService mail;
    @Autowired UserService users;
    @Autowired NotificationService notifications;

    LoginUser staff(String name, String dept) {
        String id = "f" + UUID.randomUUID().toString().substring(0, 8);
        UserForm f = new UserForm();
        f.setLoginId(id);
        f.setUserName(name);
        f.setDeptName(dept);
        f.setRole(LoginUser.Role.GENERAL);
        f.setPassword("Staff-pass-77!");
        users.create(f);
        LoginUser u = users.findByLoginId(id);
        u.setPasswordChangedAt(LocalDateTime.now());
        return u;
    }

    String page(LoginUser u, String path) throws Exception {
        return TestUsers.mvcAs(ctx, u).perform(get(path)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    static Map<String, String> f(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put("f_" + kv[i], kv[i + 1]);
        }
        return m;
    }

    @Test
    void 대장은_120종_이상이고_새_대장도_화면이_열린다() throws Exception {
        assertThat(RegCatalog.all()).hasSizeGreaterThanOrEqualTo(120);
        LoginUser u = staff("가대장", "대장과");
        for (String code : List.of("privacyRequest", "corpCard", "pothole", "emergencyAid", "bid", "cert", "massPetition")) {
            assertThat(page(u, "/reg/" + code)).as(code).contains(RegCatalog.get(code).getName());
            assertThat(page(u, "/reg/" + code + "/new")).as(code).contains("f_");
        }
        // 개인정보 열람 요구: 받은 날부터 10일 뒤가 기한
        RegDef pr = RegCatalog.get("privacyRequest");
        LocalDate on = LocalDate.of(2026, 3, 2);
        var r = reg.save(pr, null, f("on", on.toString(), "person", "홍길동", "kind", "열람"), null, u);
        assertThat(r.ok()).as(r.message()).isTrue();
        assertThat(reg.get(r.id(), new RegService.Viewer(u)).get("due")).isEqualTo(on.plusDays(10));
        // 금액 칸은 공통 규칙 (120만)
        var c = reg.save(RegCatalog.get("corpCard"), null, f("on", on.toString(), "place", "○○식당", "purpose", "간담회", "amount", "12만"), null, u);
        assertThat(c.ok()).as(c.message()).isTrue();
        assertThat(((Map<?, ?>) reg.get(c.id(), new RegService.Viewer(u)).get("values")).get("amount")).isEqualTo("120000");
    }

    @Test
    void 내_담당_달력_일괄_상태_아침_알림() throws Exception {
        String dept = "달력과-" + UUID.randomUUID().toString().substring(0, 4);
        LoginUser a = staff("가달력", dept);
        LoginUser b = staff("나달력", dept);
        RegDef d = RegCatalog.get("repairRequest");
        LocalDate due = LocalDate.now().plusDays(2);
        var r1 = reg.save(d, null, f("on", LocalDate.now().toString(), "place", "3층 화장실 " + dept, "dueOn", due.toString()), null, a);
        var r2 = reg.save(d, null, f("on", LocalDate.now().toString(), "place", "2층 복도 " + dept, "dueOn", LocalDate.now().minusDays(1).toString()), null, b);
        // 내가 등록한 것만
        var mine = reg.page(d, new RegService.Viewer(a).mine(true), dept, null, false, false, null, 1);
        assertThat(((List<?>) mine.get("items"))).hasSize(1);
        // 달력: 그 날짜에 들어 있다
        var cal = reg.calendar(new RegService.Viewer(a), YearMonth.from(due));
        assertThat(cal.get(due)).anyMatch(m -> m.get("id").equals(r1.id()));
        assertThat(page(a, "/reg/calendar?ym=" + YearMonth.from(due))).contains("3층 화장실 " + dept);
        // 아침 알림: 담당자마다 한 번
        List<String[]> sent = new ArrayList<>();
        reg.remind((who, msg) -> sent.add(new String[] {who, msg}));
        assertThat(sent).anyMatch(s -> s[0].equals(a.getLoginId()) && s[1].contains("3일 안"));
        assertThat(sent).anyMatch(s -> s[0].equals(b.getLoginId()) && s[1].contains("지난 것 1건"));
        // 일괄 상태: 같은 부서 것은 바뀌고, 다른 부서 직원은 못 바꾼다
        LoginUser x = staff("다남", "남의과");
        assertThat(reg.bulkStatus(d, List.of(r1.id(), r2.id()), "완료", x).message()).contains("건너뛰었습니다");
        assertThat(reg.bulkStatus(d, List.of(r1.id(), r2.id()), "완료", a).message()).startsWith("2건");
        assertThat(reg.get(r2.id(), new RegService.Viewer(a)).get("status")).isEqualTo("완료");
        // 월별 등록
        long[] months = reg.monthly(d, new RegService.Viewer(a), LocalDate.now().getYear());
        assertThat(months[LocalDate.now().getMonthValue() - 1]).isGreaterThanOrEqualTo(2);
    }

    @Test
    void 계산_도구_2() throws Exception {
        assertThat(MoreTools.delayPenalty(100_000_000L, new BigDecimal("0.5"), 10)).isEqualTo(500_000L);
        assertThat(MoreTools.simpleInterest(10_000_000L, new BigDecimal("3.65"), 100)).isEqualTo(100_000L);
        assertThat(MoreTools.change(200, 250).get("rate")).isEqualTo(new BigDecimal("25.00"));
        assertThat(MoreTools.ratio(new BigDecimal(1), new BigDecimal(3))).isEqualTo(new BigDecimal("33.33"));
        var st = MoreTools.stats("1,000\n2,000\n3천원\n이상한값");
        assertThat(st.get("count")).isEqualTo(3);
        assertThat(st.get("skipped")).isEqualTo(1);
        assertThat(((BigDecimal) st.get("sum")).intValue()).isEqualTo(6000);
        assertThat(MoreTools.dayInfo(LocalDate.of(2026, 11, 28)).get("weekday")).isEqualTo("토요일");
        assertThat(MoreTools.workHours("09:00-18:00\n22:00-06:00", 60).get("hm")).isEqualTo("15시간 0분");
        assertThat(MoreTools.roundTo(1_234_567, 1000, "down")).isEqualTo(1_234_000L);
        assertThat(MoreTools.roundTo(1_234_567, 1000, "half")).isEqualTo(1_235_000L);
        assertThat(MoreTools.convert("길이", new BigDecimal("1"), "km", "m")).isEqualByComparingTo("1000");
        assertThat(MoreTools.discountRate(10_000, 8_000)).isEqualTo(new BigDecimal("20.00"));
        assertThat(MoreTools.straightLine(1_000_000, 0, 5, 2)).containsEntry("yearly", 200_000L).containsEntry("book", 600_000L);
        assertThat(MoreTools.usefulLife(LocalDate.of(2020, 3, 1), 5, LocalDate.of(2026, 1, 1)).get("expired")).isEqualTo(true);
        assertThat(MoreTools.sms("가".repeat(45)).get("kind").toString()).startsWith("단문");
        assertThat(MoreTools.sms("가".repeat(46)).get("kind").toString()).startsWith("장문");
        assertThat(MoreTools.months(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 4, 20))).containsEntry("months", 3L);
        var dd = MoreTools.ddays("2026-12-31 종무식\n2026.12.01 점검\n없는날 2026-02-30", LocalDate.of(2026, 11, 28));
        assertThat(dd).hasSize(2);
        assertThat(dd.get(0).get("dday")).isEqualTo("D-3");

        LoginUser u = staff("가도구", "도구과");
        var mvc = TestUsers.mvcAs(ctx, u);
        assertThat(page(u, "/tools/more?tool=delay&a=1억&b=0.5&c=10")).contains("지체상금 500,000원");
        assertThat(page(u, "/tools/more?tool=delay&a=abc&b=0.5&c=10")).contains("금액을 숫자로");
        String hours = mvc.perform(post("/tools/more").param("tool", "hours").param("text", "09:00-18:00").param("brk", "60"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(hours).contains("8시간 0분");
    }

    @Test
    void 우편_택배_등록_알림_수령_부과_정산() throws Exception {
        String dept = "우편받는과-" + UUID.randomUUID().toString().substring(0, 4);
        LoginUser to = staff("가받음", dept);
        LoginUser desk = staff("나총무", "총무과");
        LoginUser other = staff("다남", "남의과");
        // 잘못된 값
        assertThat(mail.register("편지", null, null, null, to.getLoginId(), null, null, null, null, null, desk).ok()).isFalse();
        assertThat(mail.register("택배", null, "12-34", null, to.getLoginId(), null, null, null, null, null, desk).message()).contains("송장");
        assertThat(mail.register("택배", null, null, null, null, null, null, null, null, null, desk).message()).contains("받는 사람");
        assertThat(mail.register("택배", null, null, null, to.getLoginId(), null, null, "착불 요금", "abc", null, desk).message()).contains("부과 금액");
        // 착불 택배 등록 → 받는 사람에게 알림, 부서에 부과
        var r = mail.register("택배", "CJ대한통운", "1234-5678-9012", "○○업체", to.getLoginId(), null, "총무과 캐비닛", "착불 요금", "4천원", "깨지기 쉬움", desk);
        assertThat(r.ok()).as(r.message()).isTrue();
        assertThat(notifications.recent(to.getLoginId(), 10)).anyMatch(n -> n.getMessage().contains("택배") && n.getMessage().contains("4,000원"));
        var mine = mail.list(null, true, null, to);
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).get("recipientDept")).isEqualTo(dept);
        assertThat(mine.get(0).get("trackingNo")).isEqualTo("123456789012");
        // 남은 수령 확인을 못 하고, 본인은 한다
        assertThat(mail.close(r.id(), "pick", "아무개", other).ok()).isFalse();
        assertThat(mail.close(r.id(), "pick", null, to).ok()).isTrue();
        assertThat(mail.close(r.id(), "pick", null, to).ok()).isFalse();
        // 부과: 그 부서 그 달 합계
        YearMonth ym = YearMonth.now();
        var month = mail.monthly(ym, dept);
        @SuppressWarnings("unchecked")
        var byDept = (List<Map<String, Object>>) month.get("byDept");
        assertThat(byDept).anyMatch(x -> dept.equals(x.get("dept")) && ((Number) x.get("billed")).longValue() == 4000);
        // 정산은 총무과·관리자만
        assertThat(mail.settleDept(ym, dept, other).ok()).isFalse();
        assertThat(mail.settleDept(ym, dept, desk).message()).contains("1건");
        var after = mail.monthly(ym, dept);
        @SuppressWarnings("unchecked")
        var byDept2 = (List<Map<String, Object>>) after.get("byDept");
        assertThat(byDept2).anyMatch(x -> dept.equals(x.get("dept")) && ((Number) x.get("settled")).longValue() == 4000);
        // 면제
        var r2 = mail.register("등기우편", "우체국", null, "법원", to.getLoginId(), null, null, "대납 우편료", "2,500", null, desk);
        assertThat(mail.waive(r2.id(), "", desk).ok()).isFalse();
        assertThat(mail.waive(r2.id(), "기관 공문 회신용", desk).ok()).isTrue();
        // 화면
        assertThat(page(to, "/mail?view=mine")).contains("○○업체").contains("찾아감");
        assertThat(page(desk, "/mail/charges")).contains(dept).contains("정산 완료");
        TestUsers.mvcAs(ctx, desk).perform(get("/mail/charges.csv")).andReturn().getResponse().getStatus();
        assertThat(TestUsers.mvcAs(ctx, desk).perform(get("/mail/charges.csv").param("reason", "월말 정산")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8).replaceAll("[​‌⁠]", "")).contains("착불 요금").contains(dept);
    }

    @Test
    void 게시물_찾기는_본문_작성자_기간_모든_게시판에서_찾는다() throws Exception {
        LoginUser u = staff("가게시", "게시과");
        var mvc = TestUsers.mvcAs(ctx, u);
        String tag = "찾기" + UUID.randomUUID().toString().substring(0, 6);
        mvc.perform(post("/board/write").param("board", "suggest").param("scope", "전체 공개").param("title", "제안 " + tag)
                .param("content", "본문에만 있는 말 " + tag + "본문"));
        TestUsers.mvcAs(ctx, TestUsers.admin()).perform(post("/board/write").param("board", "notice").param("scope", "전체 공개")
                .param("title", "자유 글 50%_할인 " + tag).param("content", "그냥 글 " + tag));
        String inBody = mvc.perform(get("/board").param("tab", "suggest").param("q", tag + "본문").param("field", "content"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(inBody).contains("제안 " + tag).contains("전체 <b style=\"color:var(--text)\">1</b>건");
        String titleOnly = mvc.perform(get("/board").param("tab", "suggest").param("q", tag + "본문").param("field", "title"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(titleOnly).contains("전체 <b style=\"color:var(--text)\">0</b>건");
        String all = mvc.perform(get("/board").param("tab", "suggest").param("q", tag).param("scope", "all").param("period", "w"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(all).contains("제안 " + tag).contains("자유 글").contains("모든 게시판");
        String writer = mvc.perform(get("/board").param("tab", "suggest").param("q", "게시과").param("field", "writer"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(writer).contains("제안 " + tag);
        // % _ 는 글자 그대로
        String pct = mvc.perform(get("/board").param("tab", "notice").param("q", "50%_").param("field", "title"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(pct).contains("자유 글 50%_할인");
        String pct2 = mvc.perform(get("/board").param("tab", "notice").param("q", "5%할").param("field", "title"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(pct2).doesNotContain("자유 글 50%_할인");
    }
}
