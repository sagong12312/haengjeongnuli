package egovframework.haengjeongnuli.mail;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.notification.NotificationService;
import egovframework.haengjeongnuli.cmm.text.Money;
import egovframework.haengjeongnuli.user.service.UserService;

/**
 * 우편·택배 수령 대장과 부과.
 *  - 청사로 온 우편물·택배를 받는 직원 앞으로 등록하고 알림을 보낸다. 찾아가면 수령 확인.
 *  - 착불 요금·대납 우편료 등 비용은 받는 사람의 부서에 '부과'로 쌓이고, 우편 담당이 달마다 부서별로 정산한다 (면제도 가능).
 */
@Service
public class MailService {

    public static final List<String> KINDS = List.of("일반우편", "준등기", "등기우편", "택배", "소포", "퀵·화물", "기타");
    public static final List<String> CARRIERS = List.of("우체국", "CJ대한통운", "한진택배", "롯데택배", "로젠택배", "쿠팡", "기타");
    public static final List<String> CHARGE_KINDS = List.of("없음", "착불 요금", "대납 우편료", "보관료", "반송 요금", "기타");
    public static final Map<String, String> STATUS = Map.of("WAIT", "보관 중", "PICKED", "찾아감", "RETURNED", "반송");
    public static final Map<String, String> CHARGE_STATUS = Map.of("NONE", "없음", "BILLED", "부과", "SETTLED", "정산 완료", "WAIVED", "면제");

    public record Result(boolean ok, String message, Long id) {
        static Result fail(String m) { return new Result(false, m, null); }
    }

    private final MailMapper mapper;
    private final UserService users;
    private final NotificationService notifications;
    private final String managerDept;

    public MailService(MailMapper mapper, UserService users, NotificationService notifications,
                       @Value("${app.mail.manager-dept:총무과}") String managerDept) {
        this.mapper = mapper;
        this.users = users;
        this.notifications = notifications;
        this.managerDept = managerDept;
    }

    public String getManagerDept() { return managerDept; }

    /** 부과 정산·면제는 우편 담당 부서와 관리자만 */
    public boolean canSettle(LoginUser u) {
        return u.isAdmin() || managerDept.equals(u.dept());
    }

    private static String trim(String s, int max) {
        if (s == null) {
            return null;
        }
        String t = s.strip().replaceAll("\\s+", " ");
        if (t.isEmpty()) {
            return null;
        }
        return t.length() > max ? null : t;
    }

    @Transactional
    public Result register(String kind, String carrier, String trackingNo, String sender, String recipientId, String recipientName,
                           String storePlace, String chargeKind, String chargeAmount, String memo, LoginUser me) {
        if (!KINDS.contains(kind)) {
            return Result.fail("종류를 고르세요.");
        }
        if (carrier != null && !carrier.isBlank() && !CARRIERS.contains(carrier)) {
            return Result.fail("배송 업체를 목록에서 고르세요.");
        }
        String track = trackingNo == null ? null : trackingNo.replaceAll("[\\s\\-]", "");
        if (track != null && !track.isEmpty() && !track.matches("[0-9A-Za-z]{6,30}")) {
            return Result.fail("등기·송장 번호는 숫자·영문 6~30자로 적어 주세요.");
        }
        if (track != null && track.isEmpty()) {
            track = null;
        }
        // 받는 사람: 직원 아이디로 고르면 이름·부서를 계정에서 가져온다. 직원이 아니면 이름만 (부서 우편 등)
        String rid = recipientId == null || recipientId.isBlank() ? null : recipientId.strip();
        String rname = trim(recipientName, 100);
        String rdept = null;
        if (rid != null) {
            LoginUser r = users.findByLoginId(rid);
            if (r == null || !r.isEnabled()) {
                return Result.fail("받는 직원을 목록에서 고르세요.");
            }
            rname = r.getUserName();
            rdept = r.dept().isEmpty() ? null : r.dept();
        }
        if (rname == null) {
            return Result.fail("받는 사람을 고르거나 적어 주세요.");
        }
        String ck = chargeKind == null || chargeKind.isBlank() ? "없음" : chargeKind;
        if (!CHARGE_KINDS.contains(ck)) {
            return Result.fail("부과 종류를 목록에서 고르세요.");
        }
        Long amount = null;
        if (!"없음".equals(ck)) {
            try {
                amount = Money.parse(chargeAmount);
            } catch (IllegalArgumentException | ArithmeticException e) {
                return Result.fail("부과 금액: " + e.getMessage());
            }
            if (amount == null || amount <= 0 || amount > 10_000_000) {
                return Result.fail("부과 금액을 1원~1,000만 원으로 적어 주세요.");
            }
        }
        String snd = trim(sender, 200);
        String place = trim(storePlace, 100);
        String m = trim(memo, 300);
        if ((sender != null && !sender.isBlank() && snd == null) || (storePlace != null && !storePlace.isBlank() && place == null)
                || (memo != null && !memo.isBlank() && m == null)) {
            return Result.fail("보낸 곳은 200자, 보관 장소는 100자, 메모는 300자까지 적을 수 있습니다.");
        }
        long id = mapper.nextId();
        mapper.insert(id, LocalDateTime.now(), kind, carrier == null || carrier.isBlank() ? null : carrier, track, snd, rid, rname, rdept, place,
                "없음".equals(ck) ? null : ck, amount, amount == null ? "NONE" : "BILLED", m, me.getLoginId(), me.getUserName());
        if (rid != null) {
            notifications.notify(rid, kind + "이(가) 왔습니다" + (snd == null ? "" : " (보낸 곳: " + snd + ")") + (place == null ? "" : " · 보관: " + place)
                    + (amount == null ? "" : " · " + ck + " " + Money.won(amount) + " 부서 부과"), "/mail?view=mine");
        }
        return new Result(true, "등록했습니다." + (rid != null ? " 받는 직원에게 알림을 보냈습니다." : ""), id);
    }

    public List<Map<String, Object>> list(String status, boolean mine, String q, LoginUser me) {
        String st = status != null && STATUS.containsKey(status) ? status : null;
        String like = q == null || q.isBlank() ? null
                : "%" + q.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return mapper.list(st, mine ? me.getLoginId() : null, like).stream().map(MailService::view).toList();
    }

    static Map<String, Object> view(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>(r);
        m.put("receivedAt", at(r.get("receivedAt")));
        m.put("pickedAt", at(r.get("pickedAt")));
        m.put("statusLabel", STATUS.getOrDefault(String.valueOf(r.get("status")), ""));
        m.put("chargeStatusLabel", CHARGE_STATUS.getOrDefault(String.valueOf(r.get("chargeStatus")), ""));
        LocalDateTime rec = (LocalDateTime) m.get("receivedAt");
        m.put("old", "WAIT".equals(r.get("status")) && rec != null && rec.isBefore(LocalDateTime.now().minusDays(3)));
        m.put("trackUrl", MailTrack.url((String) r.get("carrier"), (String) r.get("trackingNo")));
        return m;
    }

    static LocalDateTime at(Object o) {
        if (o instanceof LocalDateTime t) {
            return t;
        }
        if (o instanceof java.sql.Timestamp t) {
            return t.toLocalDateTime();
        }
        return null;
    }

    /** 찾아감(본인이나 우편 담당이 확인) 또는 반송 */
    @Transactional
    public Result close(long id, String action, String byName, LoginUser me) {
        Map<String, Object> r = mapper.get(id);
        if (r == null) {
            return Result.fail("없는 우편물입니다.");
        }
        if (!"WAIT".equals(r.get("status"))) {
            return Result.fail("이미 처리한 우편물입니다.");
        }
        boolean mineItem = me.getLoginId().equals(r.get("recipientId"));
        boolean staff = canSettle(me) || me.getLoginId().equals(r.get("createdBy"));
        if ("return".equals(action)) {
            if (!staff) {
                return Result.fail("반송은 등록한 사람이나 우편 담당만 합니다.");
            }
            mapper.close(id, "RETURNED", LocalDateTime.now(), me.getUserName());
            return new Result(true, "반송으로 기록했습니다.", id);
        }
        if (!mineItem && !staff) {
            return Result.fail("본인 우편물이거나 우편 담당만 수령을 확인할 수 있습니다.");
        }
        String who = mineItem ? me.getUserName() : trim(byName, 100);
        if (who == null) {
            return Result.fail("찾아간 사람 이름을 적어 주세요 (신분 확인 뒤).");
        }
        mapper.close(id, "PICKED", LocalDateTime.now(), who);
        return new Result(true, "찾아간 것으로 기록했습니다.", id);
    }

    /* ------------------------------------------------------------ 부과 */

    public Map<String, Object> monthly(YearMonth ym, String dept) {
        LocalDateTime from = ym.atDay(1).atStartOfDay();
        LocalDateTime to = ym.plusMonths(1).atDay(1).atStartOfDay();
        Map<String, Object> m = new LinkedHashMap<>();
        List<Map<String, Object>> byDept = mapper.chargeByDept(from, to);
        m.put("byDept", byDept);
        m.put("items", mapper.charges(from, to, dept == null || dept.isBlank() ? null : dept).stream().map(MailService::view).toList());
        long billed = 0;
        long settled = 0;
        for (Map<String, Object> r : byDept) {
            billed += ((Number) r.get("billed")).longValue();
            settled += ((Number) r.get("settled")).longValue();
        }
        m.put("billed", billed);
        m.put("settled", settled);
        return m;
    }

    @Transactional
    public Result settleDept(YearMonth ym, String dept, LoginUser me) {
        if (!canSettle(me)) {
            return Result.fail("정산은 " + managerDept + " 직원과 관리자만 합니다.");
        }
        if (dept == null || dept.isBlank()) {
            return Result.fail("부서를 고르세요.");
        }
        int n = settleCount(ym, dept, me);
        return new Result(n > 0, n > 0 ? dept + " " + ym + " 부과 " + n + "건을 정산 완료로 기록했습니다." : "정산할 부과가 없습니다.", null);
    }

    int settleCount(YearMonth ym, String dept, LoginUser me) {
        return mapper.settleDept(dept, ym.atDay(1).atStartOfDay(), ym.plusMonths(1).atDay(1).atStartOfDay(), LocalDateTime.now(), me.getUserName());
    }

    @Transactional
    public Result waive(long id, String reason, LoginUser me) {
        if (!canSettle(me)) {
            return Result.fail("면제는 " + managerDept + " 직원과 관리자만 합니다.");
        }
        String why = trim(reason, 200);
        if (why == null || why.length() < 2) {
            return Result.fail("면제 사유를 2~200자로 적어 주세요.");
        }
        return mapper.setCharge(id, "WAIVED", why, LocalDateTime.now(), me.getUserName()) == 1
                ? new Result(true, "부과를 면제했습니다.", id) : Result.fail("면제할 수 있는 부과가 아닙니다.");
    }

    /** 평일 아침: 찾아가지 않은 우편물이 있는 직원에게 알림 */
    @Scheduled(cron = "${app.mail.reminder-cron:0 40 8 * * MON-FRI}")
    public void remind() {
        for (Map<String, Object> r : mapper.waitingByRecipient()) {
            notifications.notify(String.valueOf(r.get("to")), "찾아가지 않은 우편·택배가 " + r.get("n") + "건 있습니다.", "/mail?view=mine");
        }
    }
}
