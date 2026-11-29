package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.context.WebApplicationContext;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.notification.NotificationService;
import egovframework.haengjeongnuli.mail.MailSendService;
import egovframework.haengjeongnuli.mail.MailService;
import egovframework.haengjeongnuli.mail.MailTrack;
import egovframework.haengjeongnuli.user.service.UserForm;
import egovframework.haengjeongnuli.user.service.UserService;

/** 우편·택배 발송: 요청 → 발송(번호·요금) → 배달 완료·반송 → 다시 보냄, 부서 부과·정산, 일괄 요청, 라벨, 요금표 */
@SpringBootTest
class MailSendTest {

    @Autowired WebApplicationContext ctx;
    @Autowired MailSendService send;
    @Autowired MailService mail;
    @Autowired UserService users;
    @Autowired NotificationService notifications;

    LoginUser staff(String name, String dept) {
        String id = "s" + UUID.randomUUID().toString().substring(0, 8);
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

    @Test
    void 발송_요청에서_정산까지() throws Exception {
        String dept = "보내는과-" + UUID.randomUUID().toString().substring(0, 4);
        LoginUser me = staff("가보냄", dept);
        LoginUser desk = staff("나총무", "총무과");
        LoginUser other = staff("다남", "남의과");

        // 잘못된 값
        assertThat(send.request("편지", "홍길동", "30128", "세종특별자치시 한누리대로 2130", null, null, null, null, "1", null, me).ok()).isFalse();
        assertThat(send.request("등기우편", "홍길동", "3012", "세종특별자치시 한누리대로 2130", null, null, null, null, "1", null, me).message()).contains("우편번호");
        assertThat(send.request("등기우편", "홍길동", null, "세종특별자치시 한누리대로 2130", null, null, null, null, "1", null, me).message()).contains("우편번호");
        assertThat(send.request("등기우편", "홍길동", "30128", "세종", null, null, null, null, "1", null, me).message()).contains("주소");
        assertThat(send.request("등기우편", "홍길동", "30128", "세종특별자치시 한누리대로 2130", null, "12345", null, null, "1", null, me).message()).contains("전화");
        assertThat(send.request("등기우편", "홍길동", "30128", "세종특별자치시 한누리대로 2130", null, null, null, null, "0", null, me).message()).contains("통수");

        // 요청 → 우편 담당 발송 (등기번호 13자리, 요금은 요금표로 미리)
        var r = send.request("등기우편", "○○시청 회계과", "301-28", "세종특별자치시 한누리대로 2130", "3층", "0443000000", "공문 원본", "총무과-1", "2", null, me);
        assertThat(r.ok()).as(r.message()).isTrue();
        assertThat(r.message()).contains("5,800원");
        assertThat(send.send(r.id(), null, "1234567890123", null, other).ok()).isFalse();
        assertThat(send.send(r.id(), null, null, null, desk).message()).contains("등기번호");
        assertThat(send.send(r.id(), "우체국", "12345", null, desk).message()).contains("13자리");
        var s = send.send(r.id(), null, "1234-5678-90123", null, desk);
        assertThat(s.ok()).as(s.message()).isTrue();
        assertThat(notifications.recent(me.getLoginId(), 10)).anyMatch(n -> n.getMessage().contains("등기우편") && n.getMessage().contains("5,800원"));
        Map<String, Object> row = send.list(null, true, null, me).get(0);
        assertThat(row.get("toZip")).isEqualTo("30128");
        assertThat(row.get("toTel")).isEqualTo("044-300-0000");
        assertThat(row.get("carrier")).isEqualTo("우체국");
        assertThat((String) row.get("trackUrl")).startsWith("https://service.epost.go.kr/").endsWith("1234567890123");
        assertThat(send.cancel(r.id(), me).ok()).isFalse();

        // 반송 → 요청한 사람에게 알림 → 주소 고쳐 다시 보냄
        assertThat(send.finish(r.id(), "return", "", desk).ok()).isFalse();
        assertThat(send.finish(r.id(), "return", "이사 감", desk).ok()).isTrue();
        assertThat(notifications.recent(me.getLoginId(), 10)).anyMatch(n -> n.getMessage().contains("반송"));
        var again = send.resend(r.id(), "06164", "서울특별시 강남구 테헤란로 521", "10층", me);
        assertThat(again.ok()).as(again.message()).isTrue();
        assertThat(send.cancel(again.id(), other).ok()).isFalse();
        assertThat(send.cancel(again.id(), me).ok()).isTrue();

        // 택배는 송장, 요금 직접
        var p = send.request("택배", "○○업체", "06164", "서울특별시 강남구 테헤란로 521", null, null, "견본", null, "1", null, me);
        assertThat(send.send(p.id(), "CJ대한통운", null, "4,000", desk).message()).contains("송장");
        assertThat(send.send(p.id(), "CJ대한통운", "123456789012", "4천원", desk).ok()).isTrue();
        assertThat(send.finish(p.id(), "done", null, me).ok()).isTrue();

        // 부서 부과: 등기 5,800 + 택배 4,000, 받은 우편 부과와 함께 정산
        YearMonth ym = YearMonth.now();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> byDept = (List<Map<String, Object>>) send.monthly(ym, null).get("byDept");
        assertThat(byDept).anyMatch(d -> dept.equals(d.get("dept")) && ((Number) d.get("billed")).longValue() == 9_800);
        String charges = page(desk, "/mail/charges");
        assertThat(charges).contains(dept).contains("발송 요금").contains("9,800원").contains("종류별");
        assertThat(send.settleDept(ym, dept, other).ok()).isFalse();
        var st = send.settleDept(ym, dept, desk);
        assertThat(st.ok()).as(st.message()).isTrue();
        assertThat(st.message()).contains("발송 요금 2건");

        // 주소록·라벨·화면·CSV
        assertThat(send.addressBook(me)).anyMatch(b -> "○○시청 회계과".equals(b.get("toName")));
        String mine = page(me, "/mail/send");
        assertThat(mine).contains("발송 요청").contains("○○시청 회계과").contains("배송 조회").contains("data-address-book");
        assertThat(page(me, "/mail/send/labels?ids=" + p.id())).contains("○○업체").contains("06164");
        assertThat(page(other, "/mail/send/labels?ids=" + p.id())).doesNotContain("○○업체");
        assertThat(page(desk, "/mail/send?view=all&status=ALL")).contains("요금표");
        var csv = TestUsers.mvcAs(ctx, desk).perform(get("/mail/send.csv").param("reason", "점검").param("view", "all")).andReturn().getResponse();
        assertThat(csv.getStatus()).isEqualTo(200);
        assertThat(csv.getContentAsString(StandardCharsets.UTF_8)).contains("○○시청 회계과");
        assertThat(page(me, "/mail")).contains("발송 요청·발송 대장");
    }

    @Test
    void 여러_곳_한꺼번에_요청과_요금표() throws Exception {
        LoginUser me = staff("라일괄", "일괄과-" + UUID.randomUUID().toString().substring(0, 4));
        LoginUser desk = staff("마총무", "총무과");
        String bad = "받는 분\t우편번호\t주소\n홍길동\t30128\t세종특별자치시 한누리대로 2130\n김철수\t1234\t서울특별시 중구 세종대로 110";
        var b = send.requestBulk("일반우편", bad, "안내문", null, null, me);
        assertThat(b.ok()).isFalse();
        assertThat(b.message()).contains("3번째 줄");
        assertThat(send.list(null, true, null, me)).isEmpty();
        String ok = "홍길동\t30128\t세종특별자치시 한누리대로 2130\t\t044-300-0000\n김철수, 04524, 서울특별시 중구 세종대로 110, 2층, 02-120";
        var g = send.requestBulk("일반우편", ok.replace("02-120", ""), "안내문", null, null, me);
        assertThat(g.ok()).as(g.message()).isTrue();
        assertThat(g.message()).contains("2곳").contains("1,000원");

        // 요금표: 담당만, 고친 값으로 미리 채움
        assertThat(send.saveRates(Map.of("rate_일반우편", "600"), me).ok()).isFalse();
        var mvc = TestUsers.mvcAs(ctx, desk);
        mvc.perform(post("/mail/send/rates").param("rate_일반우편", "520").param("rate_등기우편", "2,900"));
        assertThat(send.rates().get("일반우편")).isEqualTo(520L);
        assertThat(send.estimate("일반우편", 3)).isEqualTo(1_560L);
        mvc.perform(post("/mail/send/rates").param("rate_일반우편", "500").param("rate_등기우편", "2,900").param("rate_익일특급", "3,900")
                .param("rate_내용증명", "4,200").param("rate_배달증명", "4,500"));
        assertThat(send.rates().get("일반우편")).isEqualTo(500L);
        // 준등기: 1,800원, 우체국 번호 13자리
        assertThat(send.rates().get("준등기")).isEqualTo(1_800L);
        var j = send.request("준등기", "홍길동", "30128", "세종특별자치시 한누리대로 2130", null, null, "안내문", null, "2", null, me);
        assertThat(j.message()).contains("3,600원");
        assertThat(send.send(j.id(), null, null, null, desk).message()).contains("등기번호");
        assertThat(send.send(j.id(), null, "1234567890123", null, desk).ok()).isTrue();
        // 무게: 준등기는 200g까지
        assertThat(send.request("준등기", "홍길동", "30128", "세종특별자치시 한누리대로 2130", null, null, null, null, "1", "250g", null, me).message())
                .contains("200g까지").contains("등기우편");
        assertThat(send.request("일반우편", "홍길동", "30128", "세종특별자치시 한누리대로 2130", null, null, null, null, "1", "abc", null, me).message()).contains("무게");
        // 창구에서 접수 불가(중량 초과) → 요금 없이 되돌림 → 등기우편으로 바꿔 다시 보냄
        var h = send.request("준등기", "김철수", "04524", "서울특별시 중구 세종대로 110", null, null, "서류 묶음", null, "1", "180", null, me);
        assertThat(h.ok()).as(h.message()).isTrue();
        assertThat(send.finish(h.id(), "reject", "중량 초과", me).ok()).isFalse();
        var rj = send.finish(h.id(), "reject", "중량 초과", desk);
        assertThat(rj.ok()).as(rj.message()).isTrue();
        assertThat(notifications.recent(me.getLoginId(), 10)).anyMatch(n -> n.getMessage().contains("접수되지 않았습니다") && n.getMessage().contains("종류를 바꿔"));
        Map<String, Object> back = send.list("RETURNED", true, null, me).stream().filter(x -> h.id().equals(((Number) x.get("id")).longValue())).findFirst().orElseThrow();
        assertThat(back.get("chargeStatus")).isEqualTo("NONE");
        assertThat(back.get("suggestKind")).isEqualTo("등기우편");
        assertThat(send.resend(h.id(), "준등기", "260", null, null, null, me).message()).contains("200g까지");
        var re = send.resend(h.id(), "등기우편", "260", null, null, null, me);
        assertThat(re.ok()).as(re.message()).isTrue();
        Map<String, Object> again = send.list("REQ", true, null, me).stream().filter(x -> re.id().equals(((Number) x.get("id")).longValue())).findFirst().orElseThrow();
        assertThat(again.get("kind")).isEqualTo("등기우편");
        assertThat(((Number) again.get("weightG")).intValue()).isEqualTo(260);
        // 발송 뒤 중량 초과로 반송 → 낸 요금은 남고 면제 안내
        assertThat(send.send(re.id(), null, "1234567890124", null, desk).ok()).isTrue();
        assertThat(send.finish(re.id(), "return", "중량 초과", desk).message()).contains("면제");
        assertThat(TestUsers.mvcAs(ctx, me).perform(get("/mail/send").param("view", "mine").param("status", "RETURNED")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8)).contains("종류 바꿔 다시 보내기");
        assertThat(MailTrack.url("쿠팡", "123456789")).isNull();
        assertThat(MailTrack.url("한진택배", "<script>")).isNull();
    }
}
