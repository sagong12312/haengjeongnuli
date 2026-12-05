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
import org.springframework.web.context.WebApplicationContext;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.holiday.HolidayService;
import egovframework.haengjeongnuli.hr.service.DutyKind;
import egovframework.haengjeongnuli.hr.service.DutyService;
import egovframework.haengjeongnuli.hr.service.HrLeaveService;
import egovframework.haengjeongnuli.user.service.UserForm;
import egovframework.haengjeongnuli.user.service.UserService;

/** 대체휴무, 육아시간, 자녀 등록, 휴직·복직 */
@SpringBootTest
class HrLeaveTest {

    @Autowired WebApplicationContext ctx;
    @Autowired UserService users;
    @Autowired DutyService duty;
    @Autowired HrLeaveService leave;
    @Autowired HolidayService holidays;

    LoginUser staff(String name, String dept) {
        String id = "h" + UUID.randomUUID().toString().substring(0, 8);
        UserForm f = new UserForm();
        f.setLoginId(id);
        f.setUserName(name);
        f.setDeptName(dept);
        f.setPositionName("주무관");
        f.setRole(LoginUser.Role.GENERAL);
        f.setPassword("Staff-pass-77!");
        users.create(f);
        LoginUser u = users.findByLoginId(id);
        u.setPasswordChangedAt(LocalDateTime.now());
        return u;
    }

    LocalDate nextWorkday() {
        LocalDate d = LocalDate.now().plusDays(1);
        while (!holidays.isWorkingDay(d)) {
            d = d.plusDays(1);
        }
        return d;
    }

    @Test
    void 육아시간_대상_자녀_날짜_계산() {
        // 2018-05-10 생: 만 9세 생일 전날 2027-05-09, 3학년 되는 해(2027) 3월 1일 전날 2027-02-28 → 늦은 날
        assertThat(HrLeaveService.childcareUntil(LocalDate.of(2018, 5, 10))).isEqualTo(LocalDate.of(2027, 5, 9));
        // 2018-01-10 생: 생일 기준 2027-01-09, 학년 기준 2027-02-28 → 학년 기준
        assertThat(HrLeaveService.childcareUntil(LocalDate.of(2018, 1, 10))).isEqualTo(LocalDate.of(2027, 2, 28));
    }

    @Test
    void 대체휴무는_부여된_날만큼_쓴다() throws Exception {
        LoginUser me = staff("대체", "도로과");
        LoginUser boss = staff("과장", "도로과");
        LoginUser hr = staff("인사담당", "총무과");
        LocalDate d = nextWorkday();
        assertThat(duty.apply(DutyKind.SUBSTITUTE, d, d, null, null, null, null, "쉼", boss.getLoginId(), me).message()).contains("남은 대체휴무");
        // 부여: 인사 담당만, 8시간 이상, 같은 날 두 번 안 됨
        LocalDate worked = LocalDate.now().minusDays(3);
        assertThat(leave.grantSubstitute(me, worked, 8.0, "산불 비상근무", boss).ok()).isFalse();
        assertThat(leave.grantSubstitute(me, worked, 6.0, "산불 비상근무", hr).message()).contains("8시간 이상");
        assertThat(leave.grantSubstitute(me, worked, 9.0, "산불 비상근무", hr).ok()).isTrue();
        assertThat(leave.grantSubstitute(me, worked, 9.0, "산불 비상근무", hr).message()).contains("이미");
        assertThat(duty.substitute(me).remaining()).isEqualTo(1.0);
        var r = duty.apply(DutyKind.SUBSTITUTE, d, d, null, null, null, null, "산불 근무 대체휴무", boss.getLoginId(), me);
        assertThat(r.ok()).as(r.message()).isTrue();
        assertThat(duty.substitute(me).remaining()).isZero();
        LocalDate d2 = d.plusDays(7);
        while (!holidays.isWorkingDay(d2)) {
            d2 = d2.plusDays(1);
        }
        assertThat(duty.apply(DutyKind.SUBSTITUTE, d2, d2, null, null, null, null, "또", boss.getLoginId(), me).message()).contains("남은 대체휴무(0일)");
        String page = TestUsers.mvcAs(ctx, me).perform(get("/hr/duty/new").param("kind", "SUBSTITUTE")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("생긴 대체휴무").contains("산불 비상근무");
    }

    @Test
    void 육아시간은_대상_자녀만_하루_2시간_이내() throws Exception {
        LoginUser me = staff("육아", "복지과");
        LoginUser boss = staff("과장", "복지과");
        LocalDate d = nextWorkday();
        assertThat(duty.apply(DutyKind.CHILDCARE, d, d, null, "16:00", "18:00", "", "돌봄", boss.getLoginId(), me).message()).contains("자녀를 고르세요");
        assertThat(leave.addChild("첫째", LocalDate.now().minusYears(12), me).ok()).isTrue();
        assertThat(leave.addChild("둘째", LocalDate.now().minusYears(4), me).ok()).isTrue();
        Map<String, Object> big = leave.children(me).stream().filter(c -> "첫째".equals(c.get("name"))).findFirst().orElseThrow();
        Map<String, Object> small = leave.children(me).stream().filter(c -> "둘째".equals(c.get("name"))).findFirst().orElseThrow();
        assertThat(big.get("childcareOk")).isEqualTo(false);
        assertThat(duty.apply(DutyKind.CHILDCARE, d, d, null, "16:00", "18:00", String.valueOf(big.get("id")), "돌봄", boss.getLoginId(), me).message())
                .contains("8세 이하");
        String sid = String.valueOf(small.get("id"));
        assertThat(duty.apply(DutyKind.CHILDCARE, d, d, null, "15:00", "18:00", sid, "돌봄", boss.getLoginId(), me).message()).contains("2시간");
        var r = duty.apply(DutyKind.CHILDCARE, d, d, null, "16:00", "18:00", sid, "어린이집 하원", boss.getLoginId(), me);
        assertThat(r.ok()).as(r.message()).isTrue();
        assertThat(duty.apply(DutyKind.CHILDCARE, d, d, null, "09:00", "10:00", sid, "또", boss.getLoginId(), me).message()).contains("이미");
        assertThat(duty.childcareDays(me, (String) small.get("label"))).isEqualTo(1);
    }

    @Test
    void 육아휴직은_자녀_1명당_3년_이내_승인과_복직() throws Exception {
        LoginUser me = staff("휴직", "세무과");
        LoginUser hr = staff("인사", "총무과");
        LoginUser other = staff("남", "세무과");
        assertThat(leave.apply("PARENTAL", null, LocalDate.now().plusDays(10), LocalDate.now().plusDays(100), "양육", me).message()).contains("자녀");
        leave.addChild("막내", LocalDate.now().minusYears(2), me);
        long cid = ((Number) leave.children(me).get(0).get("id")).longValue();
        LocalDate s = LocalDate.now().plusDays(10);
        assertThat(leave.apply("PARENTAL", cid, s, s.plusYears(3).plusDays(5), "양육", me).message()).contains("3년");
        var r = leave.apply("PARENTAL", cid, s, s.plusYears(1).minusDays(1), "자녀 양육", me);
        assertThat(r.ok()).as(r.message()).isTrue();
        assertThat(leave.apply("SICK", null, s.plusDays(5), s.plusDays(20), "치료", me).message()).contains("겹칩니다");
        long id = ((Number) leave.mine(me).get(0).get("id")).longValue();
        assertThat(leave.decide(id, true, null, other).ok()).isFalse();
        assertThat(leave.decide(id, true, null, hr).ok()).isTrue();
        // 남은 기간: 3년 - 1년 = 약 2년, 넘으면 안 됨
        assertThat(leave.extend(id, s.plusYears(3).plusDays(10), hr).ok()).isFalse();
        assertThat(leave.extend(id, s.plusYears(2).minusDays(1), hr).ok()).isTrue();
        // 일찍 복직
        assertThat(leave.returnToWork(id, s, null, hr).ok()).isFalse();
        var back = leave.returnToWork(id, s.plusMonths(6), "어린이집 입소로 일찍 복직", hr);
        assertThat(back.ok()).as(back.message()).isTrue();
        assertThat(leave.mine(me).get(0).get("status")).isEqualTo("RETURNED");
        // 화면
        String page = TestUsers.mvcAs(ctx, hr).perform(get("/hr/absence")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("휴직 관리").contains("대체휴무 부여").contains("복직");
        TestUsers.mvcAs(ctx, me).perform(post("/hr/children").param("consent", "true").param("name", "넷째").param("birth", LocalDate.now().minusMonths(3).toString()));
        assertThat(leave.children(me)).anyMatch(c -> "넷째".equals(c.get("name")));
    }
}
