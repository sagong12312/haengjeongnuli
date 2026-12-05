package egovframework.haengjeongnuli.hr.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.notification.NotificationService;
import egovframework.haengjeongnuli.cmm.org.OrgService;
import egovframework.haengjeongnuli.hr.service.impl.HrLeaveMapper;

/**
 * 자녀 등록(육아시간·육아휴직 대상 확인), 휴직·복직.
 * <ul>
 *   <li>육아시간: 8세 이하 또는 초등학교 2학년 이하 자녀 (만 9세 생일 전날, 또는 3학년이 되는 해 3월 1일 전날까지 중 늦은 날), 하루 최대 2시간 (복무규정).</li>
 *   <li>육아휴직: 자녀 1명당 3년 이내. 대상 자녀 나이는 법령 개정에 따라 달라질 수 있어 기관 설정(hr.parentalChildAge, 기본 8세)으로 둔다.</li>
 *   <li>질병휴직 1년 이내(부득이하면 1년 연장), 가족돌봄휴직 1년 이내(재직 중 총 3년), 자기개발휴직 1년 이내, 배우자 동반휴직 3년 이내 (지방공무원법 제63조 요지).</li>
 * </ul>
 */
@Service
public class HrLeaveService {

    public static final Map<String, String> KINDS = new LinkedHashMap<>();
    /** 한 번에 신청할 수 있는 최대 일수 */
    static final Map<String, Integer> MAX_DAYS = new LinkedHashMap<>();
    static {
        KINDS.put("PARENTAL", "육아휴직");
        KINDS.put("SICK", "질병휴직");
        KINDS.put("FAMILY", "가족돌봄휴직");
        KINDS.put("SELFDEV", "자기개발휴직");
        KINDS.put("SPOUSE", "배우자 동반휴직");
        KINDS.put("OTHER", "그 밖의 휴직");
        MAX_DAYS.put("PARENTAL", 1096);
        MAX_DAYS.put("SICK", 731);
        MAX_DAYS.put("FAMILY", 366);
        MAX_DAYS.put("SELFDEV", 366);
        MAX_DAYS.put("SPOUSE", 1096);
        MAX_DAYS.put("OTHER", 1096);
    }
    public static final Map<String, String> STATUS = new LinkedHashMap<>();
    static {
        STATUS.put("REQ", "신청");
        STATUS.put("APPROVED", "휴직 중·승인");
        STATUS.put("RETURNED", "복직");
        STATUS.put("REJECTED", "반려");
        STATUS.put("CANCELED", "취소");
    }
    public static final String PARENTAL_AGE_KEY = "hr.parentalChildAge";

    public record Result(boolean ok, String message) {}

    private final HrLeaveMapper mapper;
    private final OrgService org;
    private final NotificationService notifications;

    public HrLeaveService(HrLeaveMapper mapper, OrgService org, NotificationService notifications) {
        this.mapper = mapper;
        this.org = org;
        this.notifications = notifications;
    }

    /* ------------------------------------------------------------ 자녀 */

    /** 만 (age+1)세 생일 전날과 (age+1)학년... 즉 '만 age세 이하 또는 그 나이에 해당하는 학년 이하'인 마지막 날 */
    public static LocalDate eligibleUntil(LocalDate birth, int age) {
        LocalDate byAge = birth.plusYears(age + 1L).minusDays(1);
        // 초등학교는 만 6세가 되는 해의 다음 해 3월에 들어간다 → (age-5)학년이 끝나는 날 = 출생연도+age+1 년 3월 1일 전날
        LocalDate byGrade = LocalDate.of(birth.getYear() + age + 1, 3, 1).minusDays(1);
        return byAge.isAfter(byGrade) ? byAge : byGrade;
    }

    public static LocalDate childcareUntil(LocalDate birth) {
        return eligibleUntil(birth, 8);
    }

    public int parentalAge() {
        try {
            int a = Integer.parseInt(org.get(PARENTAL_AGE_KEY, "8").trim());
            return a < 1 || a > 18 ? 8 : a;
        } catch (NumberFormatException e) {
            return 8;
        }
    }

    public List<Map<String, Object>> children(LoginUser me) {
        LocalDate today = LocalDate.now();
        return mapper.children(me.getLoginId()).stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>(r);
            LocalDate b = toDate(r.get("birth"));
            m.put("birth", b);
            m.put("childcareUntil", childcareUntil(b));
            m.put("childcareOk", !today.isAfter(childcareUntil(b)));
            m.put("label", r.get("name") + "(" + b + ")");
            return m;
        }).toList();
    }

    public Map<String, Object> child(LoginUser me, Long id) {
        if (id == null) {
            return null;
        }
        return children(me).stream().filter(c -> ((Number) c.get("id")).longValue() == id).findFirst().orElse(null);
    }

    @Transactional
    public Result addChild(String name, LocalDate birth, LoginUser me) {
        return addChild(name, birth, true, me);
    }

    /** 자녀 등록: 자녀(제3자) 정보이므로 수집·이용 안내에 동의해야 한다 */
    @Transactional
    public Result addChild(String name, LocalDate birth, boolean consent, LoginUser me) {
        if (!consent) {
            return new Result(false, "자녀 이름·생년월일 수집·이용에 동의해야 등록할 수 있습니다 (육아시간·육아휴직 대상 확인에만 씁니다).");
        }
        String n = name == null ? "" : name.strip();
        if (n.isEmpty() || n.length() > 50) {
            return new Result(false, "자녀 이름을 50자 이내로 적으세요.");
        }
        if (birth == null || birth.isAfter(LocalDate.now().plusMonths(10)) || birth.isBefore(LocalDate.now().minusYears(30))) {
            return new Result(false, "생년월일(출산 예정일)을 바르게 적으세요.");
        }
        if (mapper.children(me.getLoginId()).size() >= 10) {
            return new Result(false, "자녀는 10명까지 등록할 수 있습니다.");
        }
        mapper.insertChild(mapper.nextChildId(), me.getLoginId(), n, birth, LocalDateTime.now());
        return new Result(true, "자녀를 등록했습니다. 육아시간은 " + childcareUntil(birth) + "까지 쓸 수 있습니다.");
    }

    @Transactional
    public Result deleteChild(long id, LoginUser me) {
        return mapper.deleteChild(id, me.getLoginId()) == 1 ? new Result(true, "지웠습니다.") : new Result(false, "없는 자녀입니다.");
    }

    /* ------------------------------------------------------------ 휴직·복직 */

    public boolean canManage(LoginUser u) {
        return u.isAdmin() || "인사".equals(u.dept()) || u.dept().contains("총무") || u.dept().contains("인사");
    }

    public List<Map<String, Object>> mine(LoginUser me) {
        return mapper.absencesOf(me.getLoginId()).stream().map(HrLeaveService::view).toList();
    }

    public List<Map<String, Object>> all(String status) {
        return mapper.absences(status != null && STATUS.containsKey(status) ? status : null).stream().map(HrLeaveService::view).toList();
    }

    /** 오늘 휴직 중인 직원 아이디 → 휴직 종류 */
    public Map<String, String> onLeaveToday() {
        Map<String, String> m = new LinkedHashMap<>();
        for (Map<String, Object> r : mapper.onLeave(LocalDate.now())) {
            m.put((String) r.get("loginId"), KINDS.getOrDefault(String.valueOf(r.get("kind")), "휴직"));
        }
        return m;
    }

    static Map<String, Object> view(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>(r);
        LocalDate s = toDate(r.get("startDate"));
        LocalDate e = toDate(r.get("endDate"));
        m.put("startDate", s);
        m.put("endDate", e);
        m.put("returnDate", r.get("returnDate") == null ? null : toDate(r.get("returnDate")));
        m.put("kindLabel", KINDS.getOrDefault(String.valueOf(r.get("kind")), ""));
        m.put("statusLabel", STATUS.getOrDefault(String.valueOf(r.get("status")), ""));
        m.put("days", ChronoUnit.DAYS.between(s, e) + 1);
        m.put("endingSoon", "APPROVED".equals(r.get("status")) && !e.isBefore(LocalDate.now()) && !e.isAfter(LocalDate.now().plusDays(30)));
        return m;
    }

    static LocalDate toDate(Object o) {
        if (o instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        if (o instanceof java.sql.Timestamp t) {
            return t.toLocalDateTime().toLocalDate();
        }
        if (o instanceof LocalDateTime t) {
            return t.toLocalDate();
        }
        return (LocalDate) o;
    }

    /** 이 자녀로 이미 쓴(쓸) 육아휴직 일수 */
    long parentalUsedDays(long childId) {
        long used = 0;
        for (Map<String, Object> r : mapper.parentalOfChild(childId)) {
            LocalDate s = toDate(r.get("startDate"));
            LocalDate e = r.get("returnDate") != null ? toDate(r.get("returnDate")).minusDays(1) : toDate(r.get("endDate"));
            if (!e.isBefore(s)) {
                used += ChronoUnit.DAYS.between(s, e) + 1;
            }
        }
        return used;
    }

    @Transactional
    public Result apply(String kind, Long childId, LocalDate start, LocalDate end, String reason, LoginUser me) {
        return apply(kind, childId, start, end, reason, true, me);
    }

    /** 휴직 신청. 질병휴직은 건강 정보(민감정보)를 다루므로 별도 동의를 받는다 (개인정보 보호법 제23조) */
    @Transactional
    public Result apply(String kind, Long childId, LocalDate start, LocalDate end, String reason, boolean sensitiveConsent, LoginUser me) {
        if ("SICK".equals(kind) && !sensitiveConsent) {
            return new Result(false, "질병휴직은 건강 정보(민감정보) 처리에 따로 동의해야 신청할 수 있습니다. 진단서 등은 휴직 심사에만 씁니다.");
        }
        if (kind == null || !KINDS.containsKey(kind)) {
            return new Result(false, "휴직 종류를 고르세요.");
        }
        if (start == null || end == null || end.isBefore(start)) {
            return new Result(false, "휴직 시작일과 끝나는 날을 바르게 적으세요.");
        }
        if (start.isBefore(LocalDate.now().minusDays(30))) {
            return new Result(false, "지난 날짜로는 30일 전까지만 신청할 수 있습니다.");
        }
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        if (days > MAX_DAYS.get(kind)) {
            return new Result(false, KINDS.get(kind) + "은(는) 한 번에 " + (MAX_DAYS.get(kind) > 400 ? (MAX_DAYS.get(kind) > 800 ? "3년" : "2년") : "1년")
                    + " 이내로 신청합니다. 더 필요하면 기간이 끝나기 전에 연장하세요.");
        }
        String r = reason == null ? "" : reason.strip();
        if (r.length() < 2 || r.length() > 1000) {
            return new Result(false, "휴직 사유를 2~1,000자로 적으세요.");
        }
        if (mapper.overlap(me.getLoginId(), start, end) > 0) {
            return new Result(false, "이미 신청했거나 승인된 휴직 기간과 겹칩니다.");
        }
        Long cid = null;
        if ("PARENTAL".equals(kind)) {
            Map<String, Object> c = child(me, childId);
            if (c == null) {
                return new Result(false, "육아휴직은 대상 자녀를 고르세요 (먼저 '자녀 등록'에서 등록).");
            }
            LocalDate birth = (LocalDate) c.get("birth");
            int age = parentalAge();
            LocalDate until = eligibleUntil(birth, age);
            if (start.isAfter(until)) {
                return new Result(false, "육아휴직 대상 자녀가 아닙니다: 만 " + age + "세 이하(또는 그 나이 학년 이하) 자녀는 " + until + "까지 시작할 수 있습니다.");
            }
            cid = ((Number) c.get("id")).longValue();
            long used = parentalUsedDays(cid);
            long limit = 1096;
            if (used + days > limit) {
                return new Result(false, "육아휴직은 자녀 1명당 3년 이내입니다. 이 자녀로 이미 " + used + "일을 썼거나 신청했습니다 (남은 " + Math.max(0, limit - used) + "일).");
            }
        }
        mapper.insertAbsence(mapper.nextAbsenceId(), me.getLoginId(), me.getUserName(), me.dept().isEmpty() ? null : me.dept(), kind, cid, start, end, r,
                LocalDateTime.now());
        return new Result(true, KINDS.get(kind) + "을(를) 신청했습니다 (" + start + " ~ " + end + ", " + days + "일). 인사 담당이 승인하면 알려 드립니다.");
    }

    @Transactional
    public Result cancel(long id, LoginUser me) {
        Map<String, Object> a = mapper.absence(id);
        if (a == null || !me.getLoginId().equals(a.get("loginId"))) {
            return new Result(false, "본인이 신청한 휴직만 취소할 수 있습니다.");
        }
        return mapper.decide(id, "REQ", "CANCELED", me.getUserName(), LocalDateTime.now(), "본인 취소") == 1
                ? new Result(true, "휴직 신청을 취소했습니다.") : new Result(false, "승인 전에만 취소할 수 있습니다.");
    }

    @Transactional
    public Result decide(long id, boolean approve, String note, LoginUser me) {
        if (!canManage(me)) {
            return new Result(false, "휴직 승인은 인사 담당과 관리자만 합니다.");
        }
        Map<String, Object> a = mapper.absence(id);
        if (a == null) {
            return new Result(false, "없는 신청입니다.");
        }
        if (me.getLoginId().equals(a.get("loginId"))) {
            return new Result(false, "본인 신청은 다른 담당자가 처리합니다.");
        }
        String n = note == null || note.isBlank() ? null : note.strip();
        if (!approve && (n == null || n.length() < 2)) {
            return new Result(false, "반려 사유를 적으세요.");
        }
        if (n != null && n.length() > 300) {
            return new Result(false, "메모는 300자 이내로 적으세요.");
        }
        if (mapper.decide(id, "REQ", approve ? "APPROVED" : "REJECTED", me.getUserName(), LocalDateTime.now(), n) != 1) {
            return new Result(false, "이미 처리한 신청입니다.");
        }
        notifications.notify((String) a.get("loginId"), KINDS.get(a.get("kind")) + " 신청이 " + (approve ? "승인" : "반려") + "되었습니다"
                + (n == null ? "." : ": " + n), "/hr/absence");
        return new Result(true, approve ? "승인했습니다." : "반려했습니다.");
    }

    /** 복직 (기간이 끝나 복직하거나, 사유가 없어져 일찍 복직) */
    @Transactional
    public Result returnToWork(long id, LocalDate day, String note, LoginUser me) {
        if (!canManage(me)) {
            return new Result(false, "복직 처리는 인사 담당과 관리자만 합니다.");
        }
        Map<String, Object> a = mapper.absence(id);
        if (a == null || !"APPROVED".equals(a.get("status"))) {
            return new Result(false, "휴직 중인 건만 복직 처리할 수 있습니다.");
        }
        LocalDate s = toDate(a.get("startDate"));
        LocalDate e = toDate(a.get("endDate"));
        if (day == null || day.isBefore(s.plusDays(1)) || day.isAfter(e.plusDays(1))) {
            return new Result(false, "복직일은 휴직 시작 다음 날부터 끝나는 날 다음 날(" + e.plusDays(1) + ") 사이로 적으세요.");
        }
        String n = note == null || note.isBlank() ? null : note.strip();
        if (n != null && n.length() > 300) {
            return new Result(false, "메모는 300자 이내로 적으세요.");
        }
        mapper.returned(id, day, n);
        notifications.notify((String) a.get("loginId"), day + " 자로 복직 처리되었습니다.", "/hr/absence");
        return new Result(true, day + " 자로 복직 처리했습니다." + (day.isBefore(e.plusDays(1)) ? " (예정보다 일찍 복직)" : ""));
    }

    /* ------------------------------------------------------------ 대체휴무 부여 */

    public List<Map<String, Object>> substitutes() {
        return mapper.substitutes();
    }

    /** 휴일·정규 근무시간 외에 8시간 이상 근무한 직원에게 대체휴무 1일을 준다 (인사혁신처 복무 예규: 줄 수 있음) */
    @Transactional
    public Result grantSubstitute(LoginUser target, LocalDate workDate, Double hours, String reason, LoginUser me) {
        if (!canManage(me)) {
            return new Result(false, "대체휴무 부여는 인사 담당과 관리자만 합니다.");
        }
        if (target == null || !target.isEnabled()) {
            return new Result(false, "직원을 고르세요.");
        }
        if (workDate == null || workDate.isAfter(LocalDate.now()) || workDate.isBefore(LocalDate.now().minusYears(1))) {
            return new Result(false, "근무한 날을 1년 안의 지난 날짜로 적으세요.");
        }
        if (hours == null || hours < 8 || hours > 24) {
            return new Result(false, "정규 근무시간 외에 8시간 이상 근무해야 대체휴무를 줄 수 있습니다 (8~24시간).");
        }
        String r = reason == null ? "" : reason.strip();
        if (r.length() < 2 || r.length() > 300) {
            return new Result(false, "근무 내용을 2~300자로 적으세요 (예: 산불 비상근무).");
        }
        if (mapper.substituteOn(target.getLoginId(), workDate) > 0) {
            return new Result(false, "그날 근무로 이미 대체휴무를 주었습니다.");
        }
        mapper.insertSubstitute(mapper.nextSubstituteId(), target.getLoginId(), workDate, hours, r, me.getUserName(), LocalDateTime.now());
        notifications.notify(target.getLoginId(), workDate + " 근무(" + hours + "시간)로 대체휴무 1일이 생겼습니다.", "/hr/duty/new?kind=SUBSTITUTE");
        return new Result(true, target.getUserName() + "님에게 대체휴무 1일을 주었습니다.");
    }

    /** 휴직 기간 연장 (승인된 휴직, 종류별 한도 안에서) */
    @Transactional
    public Result extend(long id, LocalDate newEnd, LoginUser me) {
        if (!canManage(me)) {
            return new Result(false, "휴직 연장은 인사 담당과 관리자만 합니다.");
        }
        Map<String, Object> a = mapper.absence(id);
        if (a == null || !"APPROVED".equals(a.get("status"))) {
            return new Result(false, "휴직 중인 건만 연장할 수 있습니다.");
        }
        LocalDate s = toDate(a.get("startDate"));
        LocalDate e = toDate(a.get("endDate"));
        String kind = String.valueOf(a.get("kind"));
        if (newEnd == null || !newEnd.isAfter(e)) {
            return new Result(false, "새 끝나는 날은 지금(" + e + ")보다 뒤여야 합니다.");
        }
        long days = ChronoUnit.DAYS.between(s, newEnd) + 1;
        if (days > MAX_DAYS.get(kind)) {
            return new Result(false, KINDS.get(kind) + "의 기간 한도를 넘습니다.");
        }
        if ("PARENTAL".equals(kind) && a.get("childId") != null) {
            long used = parentalUsedDays(((Number) a.get("childId")).longValue());
            if (used + ChronoUnit.DAYS.between(e, newEnd) > 1096) {
                return new Result(false, "육아휴직은 자녀 1명당 3년 이내입니다.");
            }
        }
        mapper.extend(id, newEnd);
        notifications.notify((String) a.get("loginId"), KINDS.get(kind) + " 기간이 " + newEnd + "까지로 연장되었습니다.", "/hr/absence");
        return new Result(true, newEnd + "까지로 연장했습니다.");
    }
}
