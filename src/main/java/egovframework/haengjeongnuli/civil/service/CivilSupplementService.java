package egovframework.haengjeongnuli.civil.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import egovframework.haengjeongnuli.civil.service.impl.CivilMapper;
import egovframework.haengjeongnuli.civil.service.impl.CivilSupplementMapper;
import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.text.PhoneNumbers;

/**
 * 민원문서 보완요구·반려, 사소한 오류 직권 보정, 정보시스템 장애 기간.
 * <ul>
 *   <li>보완요구(민원처리법 제22조, 시행령 제24조): 문서·구술 등으로, 민원인이 특별히 요청하면 문서로. 보완 기간은 처리기간에 넣지 않는다.
 *       민원인이 요청하면 보완기간을 다시 정한다(2회까지). 기간 안에 보완하지 않으면 10일 이내 기간을 정해 다시 보완요구.</li>
 *   <li>반려(시행령 제25조제1항): 다시 정한 기간에도 보완하지 않으면 이유를 밝혀 민원문서를 되돌려 보낼 수 있다.</li>
 *   <li>취하 간주 종결(시행령 제25조제2항, 2026. 5. 6.): 민원인 소재가 분명하지 않아 보완요구서가 2회 반송되면 취하한 것으로 보아 종결.</li>
 *   <li>직권 보정(2026. 5. 6. 개정): 민원 서류의 사소한 오류는 담당 공무원이 직접 바로잡는다 (고치기 전·후와 사유를 이력에 남김).</li>
 *   <li>정보시스템 장애(2026. 5. 6. 개정): 장애로 처리할 수 없었던 기간은 처리기간에 넣지 않는다.</li>
 * </ul>
 */
@Service
public class CivilSupplementService {

    public static final List<String> METHODS = List.of("문서(우편·교부)", "전자문서", "문자", "전자우편", "전화", "구술");
    public static final Map<String, String> STATUS = new LinkedHashMap<>();
    static {
        STATUS.put("WAIT", "보완 기다림");
        STATUS.put("DONE", "보완함");
        STATUS.put("LAPSED", "기간 지남");
        STATUS.put("CLOSED", "종결");
    }
    /** 직권 보정할 수 있는 칸 */
    public static final Map<String, String> CORRECTABLE = new LinkedHashMap<>();
    static {
        CORRECTABLE.put("applicantName", "민원인 이름");
        CORRECTABLE.put("address", "주소");
        CORRECTABLE.put("mobile", "휴대전화");
        CORRECTABLE.put("homePhone", "집 전화");
        CORRECTABLE.put("email", "전자우편");
        CORRECTABLE.put("title", "민원 제목");
    }
    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public record Result(boolean ok, String message) {}

    private final CivilSupplementMapper mapper;
    private final CivilMapper civil;
    private final CivilProcessService process;
    private final DeadlineCalculator calculator;

    public CivilSupplementService(CivilSupplementMapper mapper, CivilMapper civil, CivilProcessService process, DeadlineCalculator calculator) {
        this.mapper = mapper;
        this.civil = civil;
        this.process = process;
        this.calculator = calculator;
    }

    public List<Map<String, Object>> list(long complaintId) {
        return mapper.byComplaint(complaintId).stream().map(CivilSupplementService::view).toList();
    }

    /** 지금 기다리는 보완요구 (없으면 null) */
    public Map<String, Object> open(long complaintId) {
        return list(complaintId).stream().filter(s -> "WAIT".equals(s.get("status"))).findFirst().orElse(null);
    }

    /** 다시 보완요구했는데도 기간이 지나 반려할 수 있는가 */
    public boolean canSendBack(long complaintId) {
        List<Map<String, Object>> all = list(complaintId);
        return !all.isEmpty() && "LAPSED".equals(all.get(all.size() - 1).get("status")) && ((Number) all.get(all.size() - 1).get("round")).intValue() >= 2;
    }

    /** 앞선 보완요구가 기간 지남으로 끝났으면 다음 요구는 '다시 보완요구'(10일 이내) */
    int nextRound(long complaintId) {
        List<Map<String, Object>> all = list(complaintId);
        if (all.isEmpty()) {
            return 1;
        }
        Map<String, Object> last = all.get(all.size() - 1);
        return "LAPSED".equals(last.get("status")) ? 2 : 1;
    }

    static Map<String, Object> view(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>(r);
        Object at = r.get("requestedAt");
        m.put("requestedAt", at instanceof java.sql.Timestamp t ? t.toLocalDateTime() : at);
        Object res = r.get("resolvedAt");
        m.put("resolvedAt", res instanceof java.sql.Timestamp t ? t.toLocalDateTime() : res);
        Object due = r.get("dueDate");
        LocalDate d = due instanceof java.sql.Date sd ? sd.toLocalDate() : due instanceof java.sql.Timestamp ts ? ts.toLocalDateTime().toLocalDate()
                : due instanceof LocalDateTime ldt ? ldt.toLocalDate() : (LocalDate) due;
        m.put("dueDate", d);
        m.put("statusLabel", STATUS.getOrDefault(String.valueOf(r.get("status")), ""));
        m.put("overdue", "WAIT".equals(r.get("status")) && d != null && LocalDate.now().isAfter(d));
        m.put("round", ((Number) r.get("round")).intValue());
        m.put("extCount", ((Number) r.get("extCount")).intValue());
        m.put("returnCount", ((Number) r.get("returnCount")).intValue());
        return m;
    }

    private CivilComplaintVO editable(long id, LoginUser by) {
        CivilComplaintVO c = process.get(id);
        if (c == null || !process.canProcess(c, by)) {
            throw new IllegalStateException("이 민원을 처리할 권한이 없습니다.");
        }
        if (c.isDone()) {
            throw new IllegalStateException("이미 처리를 마친 민원입니다.");
        }
        return c;
    }

    private Map<String, Object> supp(long complaintId, long suppId) {
        return list(complaintId).stream().filter(s -> ((Number) s.get("id")).longValue() == suppId).findFirst().orElse(null);
    }

    /* ------------------------------------------------------------ 보완요구 */

    @Transactional
    public Result request(long id, String items, LocalDate due, String method, LoginUser by) {
        CivilComplaintVO c;
        try {
            c = editable(id, by);
        } catch (IllegalStateException e) {
            return new Result(false, e.getMessage());
        }
        if (open(id) != null) {
            return new Result(false, "이미 보완을 기다리는 요구가 있습니다. 보완 완료·기간 지남을 먼저 기록하세요.");
        }
        String it = items == null ? "" : items.strip();
        if (it.length() < 2 || it.length() > 1000) {
            return new Result(false, "보완할 내용(빠진 서류·고칠 사항)을 2~1,000자로 적으세요.");
        }
        if (method == null || !METHODS.contains(method)) {
            return new Result(false, "보완요구 방법을 고르세요.");
        }
        int round = nextRound(id);
        LocalDate today = LocalDate.now();
        if (due == null || !due.isAfter(today)) {
            return new Result(false, "보완 기한을 내일 이후 날짜로 정하세요.");
        }
        if (round == 2 && due.isAfter(today.plusDays(10))) {
            return new Result(false, "기간 안에 보완하지 않아 다시 요구할 때는 10일 이내로 기간을 정합니다 (시행령 제24조): " + today.plusDays(10) + "까지");
        }
        if (round == 1 && due.isAfter(today.plusDays(90))) {
            return new Result(false, "보완 기한이 너무 깁니다. 90일 이내로 정하세요.");
        }
        mapper.insert(mapper.nextId(), id, round, LocalDateTime.now(), due, it, method, by.getLoginId(), by.getUserName());
        history(id, "SUPPLEMENT", (round == 2 ? "다시 보완요구" : "보완요구") + " · " + method + " · 기한 " + due + " · " + it, by);
        return new Result(true, (round == 2 ? "다시 보완을 요구했습니다" : "보완을 요구했습니다") + " (기한 " + due
                + "). 보완하는 동안은 처리기간에 넣지 않으며, 보완을 마치면 처리기한이 그만큼 늦춰집니다.");
    }

    /** 민원인이 요청해 보완기간을 다시 정함 (2회까지) */
    @Transactional
    public Result extendDue(long id, long suppId, LocalDate due, LoginUser by) {
        try {
            editable(id, by);
        } catch (IllegalStateException e) {
            return new Result(false, e.getMessage());
        }
        Map<String, Object> s = supp(id, suppId);
        if (s == null || !"WAIT".equals(s.get("status"))) {
            return new Result(false, "보완을 기다리는 요구가 아닙니다.");
        }
        if ((Integer) s.get("extCount") >= 2) {
            return new Result(false, "민원인 요청에 따른 보완기간 연장은 2회까지입니다 (시행령 제24조).");
        }
        if (due == null || !due.isAfter((LocalDate) s.get("dueDate"))) {
            return new Result(false, "새 기한은 지금 기한(" + s.get("dueDate") + ")보다 뒤여야 합니다.");
        }
        if (mapper.extend(suppId, due) != 1) {
            return new Result(false, "보완기간을 다시 정하지 못했습니다. 화면을 새로 고치세요.");
        }
        history(id, "SUPPLEMENT_EXT", "민원인 요청으로 보완기한 " + s.get("dueDate") + " → " + due + " (" + ((Integer) s.get("extCount") + 1) + "회)", by);
        return new Result(true, "보완기한을 " + due + "까지로 다시 정했습니다.");
    }

    /** 보완요구서가 주소 불분명으로 반송됨 */
    @Transactional
    public Result returned(long id, long suppId, LoginUser by) {
        try {
            editable(id, by);
        } catch (IllegalStateException e) {
            return new Result(false, e.getMessage());
        }
        Map<String, Object> s = supp(id, suppId);
        if (s == null || !"WAIT".equals(s.get("status"))) {
            return new Result(false, "보완을 기다리는 요구가 아닙니다.");
        }
        mapper.returned(suppId);
        int n = (Integer) s.get("returnCount") + 1;
        history(id, "SUPPLEMENT_RETURN", "보완요구서 반송 " + n + "회째 (주소 불분명)", by);
        return new Result(true, n >= 2 ? "보완요구서가 2회 반송되었습니다. 취하한 것으로 보아 종결할 수 있습니다 (시행령 제25조제2항)."
                : "반송을 기록했습니다. 주소를 확인해 다시 보내세요 (2회 반송되면 취하 간주 종결 가능).");
    }

    /** 민원인이 보완함: 보완하는 동안(요구한 다음 날부터 보완한 날까지의 근무일)을 처리기간에서 빼 처리기한을 늦춘다 */
    @Transactional
    public Result done(long id, long suppId, LoginUser by) {
        CivilComplaintVO c;
        try {
            c = editable(id, by);
        } catch (IllegalStateException e) {
            return new Result(false, e.getMessage());
        }
        Map<String, Object> s = supp(id, suppId);
        if (s == null || !"WAIT".equals(s.get("status"))) {
            return new Result(false, "보완을 기다리는 요구가 아닙니다.");
        }
        LocalDate from = ((LocalDateTime) s.get("requestedAt")).toLocalDate();
        LocalDate today = LocalDate.now();
        int days = 0;
        for (LocalDate d = from.plusDays(1); !d.isAfter(today); d = d.plusDays(1)) {
            if (calculator.isWorkingDay(d)) {
                days++;
            }
        }
        mapper.close(suppId, "WAIT", "DONE", LocalDateTime.now(), days);
        String moved = "";
        if (days > 0 && c.getDeadlineAt() != null && c.getPeriodDays() != null) {
            LocalDateTime nd = calculator.extend(c.getDeadlineAt(), c.getPeriodDays(), days);
            mapper.moveDeadline(id, nd.toLocalDate(), nd);
            moved = " 보완 기간 " + days + "근무일을 빼 처리기한을 " + nd.format(AT) + "까지로 늦췄습니다.";
        }
        history(id, "SUPPLEMENT_DONE", "보완함 · 처리기간에서 뺀 날 " + days + "근무일" + moved, by);
        return new Result(true, "보완 완료를 기록했습니다." + moved);
    }

    /** 기한 안에 보완하지 않음 → 다시 보완요구(10일 이내) 또는 (두 번째면) 반려 */
    @Transactional
    public Result lapse(long id, long suppId, LoginUser by) {
        try {
            editable(id, by);
        } catch (IllegalStateException e) {
            return new Result(false, e.getMessage());
        }
        Map<String, Object> s = supp(id, suppId);
        if (s == null || !"WAIT".equals(s.get("status"))) {
            return new Result(false, "보완을 기다리는 요구가 아닙니다.");
        }
        if (!Boolean.TRUE.equals(s.get("overdue"))) {
            return new Result(false, "보완 기한(" + s.get("dueDate") + ")이 아직 지나지 않았습니다.");
        }
        mapper.close(suppId, "WAIT", "LAPSED", LocalDateTime.now(), null);
        boolean second = (Integer) s.get("round") >= 2;
        history(id, "SUPPLEMENT_LAPSE", "보완 기한 " + s.get("dueDate") + "까지 보완하지 않음", by);
        return new Result(true, second ? "다시 정한 기간에도 보완하지 않았습니다. 이유를 밝혀 민원문서를 반려할 수 있습니다 (시행령 제25조제1항)."
                : "기간 안에 보완하지 않았습니다. 10일 이내 기간을 정해 다시 보완을 요구할 수 있습니다 (시행령 제24조).");
    }

    /** 다시 정한 기간에도 보완하지 않아 반려 (시행령 제25조제1항) */
    @Transactional
    public Result sendBack(long id, String reason, LoginUser by) {
        CivilComplaintVO c;
        try {
            c = editable(id, by);
        } catch (IllegalStateException e) {
            return new Result(false, e.getMessage());
        }
        if (!canSendBack(id)) {
            return new Result(false, "반려는 다시 보완을 요구한 기간까지 보완하지 않은 경우에만 할 수 있습니다.");
        }
        String r = reason == null ? "" : reason.strip();
        if (r.length() < 5 || r.length() > 1300) {
            return new Result(false, "반려 이유를 5~1,300자로 적으세요 (민원인에게 알립니다).");
        }
        return finish(c, ResultType.REJECT, "민원문서 반려: " + r + " (민원 처리에 관한 법률 시행령 제25조제1항)",
                "보완을 마친 뒤 다시 신청할 수 있으며, 이 처분에 이의가 있으면 행정심판·행정소송을 제기할 수 있습니다.", "문서(우편·교부)",
                "SEND_BACK", "반려 · " + r, by);
    }

    /** 보완요구서가 2회 반송되어 취하한 것으로 보아 종결 (시행령 제25조제2항) */
    @Transactional
    public Result closeAsWithdrawn(long id, LoginUser by) {
        CivilComplaintVO c;
        try {
            c = editable(id, by);
        } catch (IllegalStateException e) {
            return new Result(false, e.getMessage());
        }
        Map<String, Object> s = open(id);
        if (s == null || (Integer) s.get("returnCount") < 2) {
            return new Result(false, "보완요구서가 주소 불분명으로 2회 반송된 경우에만 취하로 보아 종결할 수 있습니다.");
        }
        mapper.close(((Number) s.get("id")).longValue(), "WAIT", "CLOSED", LocalDateTime.now(), null);
        return finish(c, ResultType.WITHDRAWN, "민원인의 소재가 분명하지 않아 보완요구서가 2회 반송되었으므로 민원을 취하한 것으로 보아 종결합니다"
                + " (민원 처리에 관한 법률 시행령 제25조제2항).", null, "통지 불가(소재 불분명)", "CLOSE_RETURNED", "보완요구서 2회 반송 · 취하 간주 종결", by);
    }

    private Result finish(CivilComplaintVO c, ResultType type, String text, String remedy, String notify, String action, String detail, LoginUser by) {
        c.setCompletedAt(LocalDateTime.now());
        c.setCompletedBy(by.getLoginId());
        c.setResultType(type.name());
        c.setResultText(text);
        c.setRejectRemedy(remedy);
        c.setResultNotify(notify);
        c.setResultFaxNo(null);
        if (civil.complete(c) == 0) {
            return new Result(false, "이미 처리를 마친 민원입니다.");
        }
        history(c.getComplaintId(), action, detail, by);
        return new Result(true, type == ResultType.WITHDRAWN ? "취하한 것으로 보아 종결했습니다." : "민원문서를 반려하고 처리를 마쳤습니다. 반려 이유를 민원인에게 문서로 알리세요.");
    }

    /* ------------------------------------------------------------ 직권 보정 */

    @Transactional
    public Result correct(long id, String field, String value, String reason, LoginUser by) {
        CivilComplaintVO c;
        try {
            c = editable(id, by);
        } catch (IllegalStateException e) {
            return new Result(false, e.getMessage());
        }
        if (field == null || !CORRECTABLE.containsKey(field)) {
            return new Result(false, "고칠 칸을 고르세요.");
        }
        String v = value == null ? "" : value.strip().replaceAll("\\s+", " ");
        String why = reason == null ? "" : reason.strip();
        if (why.length() < 2 || why.length() > 300) {
            return new Result(false, "보정 사유(무엇이 어떻게 틀렸는지)를 2~300자로 적으세요.");
        }
        String before;
        switch (field) {
            case "applicantName" -> {
                before = c.getApplicantName();
                if (v.isEmpty() || v.length() > 100) {
                    return new Result(false, "이름을 100자 이내로 적으세요.");
                }
            }
            case "address" -> {
                before = c.getAddress();
                if (v.length() > 500) {
                    return new Result(false, "주소는 500자 이내로 적으세요.");
                }
            }
            case "mobile" -> {
                before = c.getMobile();
                if (!v.isEmpty()) {
                    v = PhoneNumbers.mobile(v);
                    if (v == null) {
                        return new Result(false, "휴대전화 번호를 확인하세요 (예: 010-1234-5678).");
                    }
                }
            }
            case "homePhone" -> {
                before = c.getHomePhone();
                if (!v.isEmpty()) {
                    v = PhoneNumbers.phone(v);
                    if (v == null) {
                        return new Result(false, "전화번호를 지역번호부터 확인하세요.");
                    }
                }
            }
            case "email" -> {
                before = c.getEmail();
                if (!v.isEmpty() && (v.length() > 200 || !v.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))) {
                    return new Result(false, "전자우편 주소를 확인하세요.");
                }
            }
            default -> {
                before = c.getTitle();
                if (v.isEmpty() || v.length() > 300) {
                    return new Result(false, "제목을 300자 이내로 적으세요.");
                }
            }
        }
        if (v.equals(before == null ? "" : before)) {
            return new Result(false, "지금 값과 같습니다.");
        }
        if (mapper.correct(id, field, v.isEmpty() ? null : v) != 1) {
            return new Result(false, "고치지 못했습니다. 화면을 새로 고치세요.");
        }
        history(id, "CORRECT", CORRECTABLE.get(field) + ": '" + (before == null ? "" : before) + "' → '" + v + "' · 사유: " + why, by);
        return new Result(true, CORRECTABLE.get(field) + "을(를) 직권으로 바로잡았습니다. 고치기 전 값과 사유는 처리 이력에 남았습니다.");
    }

    /* ------------------------------------------------------------ 정보시스템 장애 기간 */

    public List<Map<String, Object>> outages() {
        return mapper.outages();
    }

    /** 장애 기간을 등록하고, 그동안 처리 중이던 민원의 처리기한을 장애로 잃은 근무시간만큼 늦춘다 */
    @Transactional
    public Result registerOutage(LocalDateTime from, LocalDateTime to, String cause, LoginUser by) {
        if (!by.isAdmin()) {
            return new Result(false, "장애 기간은 시스템 관리자만 등록합니다.");
        }
        if (from == null || to == null || !to.isAfter(from)) {
            return new Result(false, "장애 시작과 끝 시각을 바르게 적으세요 (끝이 시작보다 뒤).");
        }
        if (to.isAfter(LocalDateTime.now().plusMinutes(5))) {
            return new Result(false, "끝난 장애만 등록할 수 있습니다.");
        }
        if (java.time.Duration.between(from, to).toDays() > 30) {
            return new Result(false, "한 번에 30일까지 등록할 수 있습니다.");
        }
        String c = cause == null ? "" : cause.strip();
        if (c.length() < 2 || c.length() > 300) {
            return new Result(false, "장애 내용(원인·영향)을 2~300자로 적으세요.");
        }
        if (mapper.overlapping(from, to) > 0) {
            return new Result(false, "이미 등록한 장애 기간과 겹칩니다. 처리기한이 두 번 늦춰지지 않도록 겹치지 않게 등록하세요.");
        }
        int n = 0;
        for (Map<String, Object> r : mapper.affected(from, to)) {
            LocalDateTime received = toLdt(r.get("receivedAt"));
            LocalDateTime deadline = toLdt(r.get("deadlineAt"));
            LocalDateTime a = received.isAfter(from) ? received : from;
            LocalDateTime b = deadline.isBefore(to) ? deadline : to;
            long minutes = calculator.workMinutesBetween(a, b);
            if (minutes <= 0) {
                continue;
            }
            LocalDateTime nd = calculator.postpone(deadline, minutes);
            long id = ((Number) r.get("id")).longValue();
            if (mapper.moveDeadline(id, nd.toLocalDate(), nd) == 1) {
                n++;
                history(id, "OUTAGE", "정보시스템 장애 " + from.format(AT) + " ~ " + to.format(AT) + " (" + c + ") · 근무시간 "
                        + minutes + "분을 처리기간에서 빼 처리기한 " + deadline.format(AT) + " → " + nd.format(AT), by);
            }
        }
        mapper.insertOutage(mapper.nextOutageId(), from, to, c, n, LocalDateTime.now(), by.getLoginId(), by.getUserName());
        return new Result(true, "장애 기간을 등록했습니다. 처리 중이던 민원 " + n + "건의 처리기한을 장애로 처리하지 못한 근무시간만큼 늦췄습니다.");
    }

    private static LocalDateTime toLdt(Object o) {
        return o instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (LocalDateTime) o;
    }

    private void history(long id, String action, String detail, LoginUser by) {
        CivilHistoryVO h = new CivilHistoryVO();
        h.setHistId(civil.nextHistoryId());
        h.setComplaintId(id);
        h.setAction(action);
        h.setDetail(detail.length() > 1300 ? detail.substring(0, 1300) : detail);
        h.setActorId(by.getLoginId());
        h.setActorName(by.getUserName());
        h.setActedAt(LocalDateTime.now());
        civil.insertHistory(h);
    }
}
