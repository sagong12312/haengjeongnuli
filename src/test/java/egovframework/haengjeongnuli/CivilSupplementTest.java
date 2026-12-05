package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import egovframework.haengjeongnuli.civil.service.CivilComplaintVO;
import egovframework.haengjeongnuli.civil.service.CivilProcessService;
import egovframework.haengjeongnuli.civil.service.CivilStatus;
import egovframework.haengjeongnuli.civil.service.CivilSupplementService;
import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.file.FileStorage;
import egovframework.haengjeongnuli.cmm.org.OrgService;
import egovframework.haengjeongnuli.user.service.UserForm;
import egovframework.haengjeongnuli.user.service.UserService;

/** 민원 보완요구·반려·취하 간주 종결, 직권 보정, 정보시스템 장애 기간, 개방형 문서만 첨부 (2026. 5. 6. 민원처리법 시행령 개정 등) */
@SpringBootTest
class CivilSupplementTest {

    @Autowired WebApplicationContext ctx;
    @Autowired UserService users;
    @Autowired CivilProcessService process;
    @Autowired CivilSupplementService supp;
    @Autowired JdbcTemplate jdbc;
    @Autowired FileStorage files;
    @Autowired OrgService org;

    LoginUser staff(String name, String dept, LoginUser.Role role) {
        String id = "v" + UUID.randomUUID().toString().substring(0, 8);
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

    long receive(LoginUser counter, LoginUser worker) throws Exception {
        String url = TestUsers.mvcAs(ctx, counter).perform(post("/civil/new").param("kind", "SUGGESTION").param("route", "방문")
                        .param("lawInterpretation", "false").param("name", "홍길똥").param("mobile", "010-1111-2222").param("notify", "우편")
                        .param("title", "보도 파손 " + UUID.randomUUID()).param("content", "고쳐 주세요").param("staffId", worker.getLoginId())
                        .param("privacyConsent", "true"))
                .andReturn().getResponse().getRedirectedUrl();
        return Long.parseLong(url.substring("/civil/".length()));
    }

    static LocalDate workingDaysAgo(int n) {
        LocalDate d = LocalDate.now();
        while (n > 0) {
            d = d.minusDays(1);
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) {
                n--;
            }
        }
        return d;
    }

    @Test
    void 보완요구하면_보완하는_동안은_처리기간에서_빠진다() throws Exception {
        LoginUser counter = staff("창구", "민원봉사과", LoginUser.Role.COUNTER);
        LoginUser worker = staff("담당", "도로과" + UUID.randomUUID().toString().substring(0, 3), LoginUser.Role.GENERAL);
        LoginUser outsider = staff("남", "다른과", LoginUser.Role.GENERAL);
        long id = receive(counter, worker);
        LocalDate due = LocalDate.now().plusDays(7);

        assertThat(supp.request(id, "건축물대장 사본", due, "문서(우편·교부)", outsider).ok()).isFalse();
        assertThat(supp.request(id, "", due, "문서(우편·교부)", worker).ok()).isFalse();
        assertThat(supp.request(id, "건축물대장 사본", LocalDate.now(), "문서(우편·교부)", worker).ok()).isFalse();
        var r = supp.request(id, "건축물대장 사본", due, "문서(우편·교부)", worker);
        assertThat(r.ok()).as(r.message()).isTrue();
        assertThat(supp.request(id, "또", due, "문서(우편·교부)", worker).message()).contains("이미 보완을 기다리는");
        Map<String, Object> open = supp.open(id);
        long sid = ((Number) open.get("id")).longValue();

        // 민원인 요청으로 기한 다시 정하기: 2회까지
        assertThat(supp.extendDue(id, sid, due.plusDays(3), worker).ok()).isTrue();
        assertThat(supp.extendDue(id, sid, due.plusDays(5), worker).ok()).isTrue();
        assertThat(supp.extendDue(id, sid, due.plusDays(9), worker).message()).contains("2회까지");

        // 3근무일 전에 요구했다고 보고 보완함 → 처리기한이 3근무일 늦춰진다
        jdbc.update("UPDATE CIVIL_SUPPLEMENT SET REQUESTED_AT = ? WHERE SUPP_ID = ?", workingDaysAgo(3).atTime(10, 0), sid);
        CivilComplaintVO before = process.get(id);
        var d = supp.done(id, sid, worker);
        assertThat(d.ok()).as(d.message()).isTrue();
        assertThat(d.message()).contains("늦췄습니다");
        CivilComplaintVO after = process.get(id);
        assertThat(after.getDeadlineAt()).isAfter(before.getDeadlineAt());
        assertThat(after.getExtendCount()).isEqualTo(before.getExtendCount());
        // 요구한 다음 날부터 오늘까지의 근무일 (주말·공휴일에 시험해도 맞도록 직접 센다)
        var cal = new egovframework.haengjeongnuli.civil.service.DeadlineCalculator();
        int expect = 0;
        for (LocalDate x = workingDaysAgo(3).plusDays(1); !x.isAfter(LocalDate.now()); x = x.plusDays(1)) {
            if (cal.isWorkingDay(x) && x.getDayOfWeek() != DayOfWeek.SUNDAY) {
                expect++;
            }
        }
        int e = expect;
        assertThat(process.history(id)).anyMatch(h -> "SUPPLEMENT_DONE".equals(h.getAction()) && h.getDetail().contains(e + "근무일"));

        // 화면
        String page = TestUsers.mvcAs(ctx, worker).perform(get("/civil/" + id)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("보완요구").contains("보완함").contains("직권 보정").contains("건축물대장 사본");
    }

    @Test
    void 기간_안에_보완하지_않으면_다시_요구하고_그래도_안하면_반려() throws Exception {
        LoginUser counter = staff("창구", "민원봉사과", LoginUser.Role.COUNTER);
        LoginUser worker = staff("담당", "건축과" + UUID.randomUUID().toString().substring(0, 3), LoginUser.Role.GENERAL);
        long id = receive(counter, worker);
        supp.request(id, "도면", LocalDate.now().plusDays(5), "문서(우편·교부)", worker);
        long sid = ((Number) supp.open(id).get("id")).longValue();
        assertThat(supp.lapse(id, sid, worker).message()).contains("지나지 않았습니다");
        jdbc.update("UPDATE CIVIL_SUPPLEMENT SET DUE_DATE = ? WHERE SUPP_ID = ?", LocalDate.now().minusDays(1), sid);
        assertThat(supp.lapse(id, sid, worker).message()).contains("10일 이내");
        // 다시 요구는 10일 이내
        assertThat(supp.request(id, "도면", LocalDate.now().plusDays(20), "문서(우편·교부)", worker).message()).contains("10일 이내");
        assertThat(supp.request(id, "도면", LocalDate.now().plusDays(7), "문서(우편·교부)", worker).ok()).isTrue();
        assertThat(supp.sendBack(id, "두 번 요구했으나 도면을 내지 않음", worker).ok()).isFalse();
        long sid2 = ((Number) supp.open(id).get("id")).longValue();
        jdbc.update("UPDATE CIVIL_SUPPLEMENT SET DUE_DATE = ? WHERE SUPP_ID = ?", LocalDate.now().minusDays(1), sid2);
        assertThat(supp.lapse(id, sid2, worker).message()).contains("반려");
        assertThat(supp.canSendBack(id)).isTrue();
        assertThat(supp.sendBack(id, "짧", worker).ok()).isFalse();
        var r = supp.sendBack(id, "두 차례 보완을 요구했으나 도면을 내지 않아 처리할 수 없습니다", worker);
        assertThat(r.ok()).as(r.message()).isTrue();
        CivilComplaintVO c = process.get(id);
        assertThat(c.getStatus()).isEqualTo(CivilStatus.DONE);
        assertThat(c.getResultType()).isEqualTo("REJECT");
        assertThat(c.getResultText()).contains("시행령 제25조제1항");
        assertThat(c.getRejectRemedy()).contains("행정심판");
    }

    @Test
    void 보완요구서가_두_번_반송되면_취하로_보아_종결() throws Exception {
        LoginUser counter = staff("창구", "민원봉사과", LoginUser.Role.COUNTER);
        LoginUser worker = staff("담당", "세무과" + UUID.randomUUID().toString().substring(0, 3), LoginUser.Role.GENERAL);
        long id = receive(counter, worker);
        supp.request(id, "신분증 사본", LocalDate.now().plusDays(10), "문서(우편·교부)", worker);
        long sid = ((Number) supp.open(id).get("id")).longValue();
        assertThat(supp.closeAsWithdrawn(id, worker).ok()).isFalse();
        assertThat(supp.returned(id, sid, worker).message()).contains("2회 반송되면");
        assertThat(supp.returned(id, sid, worker).message()).contains("취하");
        var r = supp.closeAsWithdrawn(id, worker);
        assertThat(r.ok()).as(r.message()).isTrue();
        CivilComplaintVO c = process.get(id);
        assertThat(c.getStatus()).isEqualTo(CivilStatus.DONE);
        assertThat(c.getResultType()).isEqualTo("WITHDRAWN");
        assertThat(c.getResultText()).contains("제25조제2항");
    }

    @Test
    void 사소한_오류는_직권으로_바로잡고_이력에_남긴다() throws Exception {
        LoginUser counter = staff("창구", "민원봉사과", LoginUser.Role.COUNTER);
        LoginUser worker = staff("담당", "복지과" + UUID.randomUUID().toString().substring(0, 3), LoginUser.Role.GENERAL);
        LoginUser outsider = staff("남", "다른과", LoginUser.Role.GENERAL);
        long id = receive(counter, worker);
        assertThat(supp.correct(id, "applicantName", "홍길동", "이름 오타", outsider).ok()).isFalse();
        assertThat(supp.correct(id, "applicantName", "홍길동", "", worker).ok()).isFalse();
        assertThat(supp.correct(id, "password", "x", "사유", worker).ok()).isFalse();
        assertThat(supp.correct(id, "mobile", "123", "번호 오기", worker).message()).contains("휴대전화");
        var r = supp.correct(id, "applicantName", "홍길동", "이름 오타 (신분증 확인)", worker);
        assertThat(r.ok()).as(r.message()).isTrue();
        assertThat(process.get(id).getApplicantName()).isEqualTo("홍길동");
        assertThat(process.history(id)).anyMatch(h -> "CORRECT".equals(h.getAction()) && h.getDetail().contains("'홍길똥' → '홍길동'"));
        assertThat(supp.correct(id, "mobile", "01033334444", "번호 한 자리 오기", worker).ok()).isTrue();
        assertThat(process.get(id).getMobile()).isEqualTo("010-3333-4444");
    }

    @Test
    void 장애_기간은_처리기간에_넣지_않는다() throws Exception {
        LoginUser counter = staff("창구", "민원봉사과", LoginUser.Role.COUNTER);
        LoginUser worker = staff("담당", "정보과" + UUID.randomUUID().toString().substring(0, 3), LoginUser.Role.GENERAL);
        LoginUser admin = TestUsers.admin();
        long id = receive(counter, worker);
        // 접수를 5근무일 전으로 옮기고, 3근무일 전 오전 9시~12시(3시간) 장애
        LocalDate recv = workingDaysAgo(5);
        jdbc.update("UPDATE CIVIL_COMPLAINT SET RECEIVED_AT = ? WHERE COMPLAINT_ID = ?", recv.atTime(9, 0), id);
        LocalDate day = workingDaysAgo(3);
        // 공휴일이면 그날은 근무시간이 없으므로 확인용으로 평일 근무일을 다시 고른다
        LocalDateTime from = day.atTime(LocalTime.of(9, 0));
        LocalDateTime to = day.atTime(LocalTime.of(12, 0));
        CivilComplaintVO before = process.get(id);

        assertThat(supp.registerOutage(from, to, "전산센터 정전", worker).ok()).isFalse();
        assertThat(supp.registerOutage(to, from, "거꾸로", admin).ok()).isFalse();
        assertThat(supp.registerOutage(from, LocalDateTime.now().plusDays(2), "아직 안 끝남", admin).ok()).isFalse();
        var r = supp.registerOutage(from, to, "전산센터 정전", admin);
        assertThat(r.ok()).as(r.message()).isTrue();
        CivilComplaintVO after = process.get(id);
        boolean holiday = !new egovframework.haengjeongnuli.civil.service.DeadlineCalculator().isWorkingDay(day);
        if (!holiday) {
            assertThat(after.getDeadlineAt()).isAfter(before.getDeadlineAt());
            assertThat(process.history(id)).anyMatch(h -> "OUTAGE".equals(h.getAction()) && h.getDetail().contains("180분"));
        }
        assertThat(supp.registerOutage(from.plusHours(1), to.plusHours(1), "겹침", admin).message()).contains("겹칩니다");
        MockMvc a = TestUsers.mvcAs(ctx, admin);
        assertThat(a.perform(get("/admin/civil-outages")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("전산센터 정전").contains("장애 등록");
    }

    @Test
    void 개방형_문서만_첨부를_켜면_HWP는_막고_HWPX는_받는다() throws Exception {
        MockMvc a = TestUsers.mvcAs(ctx, TestUsers.admin());
        byte[] ole = new byte[] {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1, 0, 0, 0, 0};
        MockMultipartFile hwp = new MockMultipartFile("files", "보고서.hwp", "application/octet-stream", ole);
        try {
            a.perform(post("/admin/org/files").param("openOnly", "true"));
            assertThat(org.get(FileStorage.OPEN_ONLY_KEY)).isEqualTo("Y");
            assertThat(files.check(hwp)).contains("개방형 문서만").contains("HWPX");
            assertThat(a.perform(get("/admin/org")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("개방형 문서만 첨부");
            // 게시판에 HWP 를 올리면 막힌다
            String body = a.perform(multipart("/board/write").file(hwp).param("board", "suggest").param("scope", "전체 공개")
                    .param("title", "형식 시험").param("content", "x")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(body).contains("개방형 문서만");
        } finally {
            a.perform(post("/admin/org/files"));
        }
        assertThat(org.get(FileStorage.OPEN_ONLY_KEY)).isEqualTo("N");
        assertThat(String.valueOf(files.check(hwp))).doesNotContain("개방형");
    }
}
