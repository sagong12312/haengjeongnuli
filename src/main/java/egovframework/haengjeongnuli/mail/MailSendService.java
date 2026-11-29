package egovframework.haengjeongnuli.mail;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.notification.NotificationService;
import egovframework.haengjeongnuli.cmm.org.OrgService;
import egovframework.haengjeongnuli.cmm.text.Money;
import egovframework.haengjeongnuli.cmm.text.PhoneNumbers;
import egovframework.haengjeongnuli.user.service.UserService;

/**
 * 우편·택배 발송 대장.
 *  - 직원이 발송을 요청하면(받는 곳·주소·종류·통수) 우편 담당이 발송하면서 등기·송장 번호와 요금을 적는다.
 *  - 요금은 요청한 부서에 부과되어 수령 쪽 부과와 함께 달마다 부서별로 정산한다 (면제 가능).
 *  - 발송 뒤 배달 완료·반송(사유)을 기록하고, 반송된 것은 그대로 다시 요청할 수 있다.
 *  - 부가 기능: 예상 요금(우편 담당이 고치는 요금표), 받는 곳 주소록, 여러 곳 한꺼번에 요청, 주소 라벨 인쇄, 배송 조회 링크.
 */
@Service
public class MailSendService {

    public static final List<String> KINDS = List.of("일반우편", "준등기", "등기우편", "익일특급", "내용증명", "배달증명", "택배", "국제우편", "퀵·화물");
    public static final Map<String, String> STATUS = new LinkedHashMap<>();
    static {
        STATUS.put("REQ", "발송 대기");
        STATUS.put("SENT", "발송함");
        STATUS.put("DONE", "배달 완료");
        STATUS.put("RETURNED", "반송");
        STATUS.put("CANCELED", "요청 취소");
    }
    public static final List<String> RETURN_REASONS = List.of("수취인 불명", "주소 불명", "이사 감", "수취 거절", "폐문 부재", "중량 초과", "요금 부족", "기타");
    /** 창구에서 접수가 안 될 때 (발송 전 되돌림) */
    public static final List<String> REJECT_REASONS = List.of("중량 초과", "규격 초과(크기)", "요금 부족", "포장 불량", "주소 불명확", "기타");
    /** 종류별 1통 최대 무게(g). 준등기는 200g을 넘으면 준등기로 접수되지 않는다 (우정사업본부 공고) */
    public static final Map<String, Integer> MAX_WEIGHT = Map.of("준등기", 200);

    /** 요금표 기본값 (원, 1통·25g 규격 기준). 2026. 7. 1. 국내 통상우편 요금 조정(규격 25g 500원) 기준. 등기류는 수수료 확인 뒤 우편 담당이 고친다 */
    public static final Map<String, Long> DEFAULT_RATES = new LinkedHashMap<>();
    static {
        DEFAULT_RATES.put("일반우편", 500L);
        DEFAULT_RATES.put("준등기", 1_800L);   // 우정사업본부 요금표(2026. 5. 11. 시행): 1통 1,800원, 200g까지 단일 요금, 우편함에 넣고 배달 완료 알림
        DEFAULT_RATES.put("등기우편", 2_900L);
        DEFAULT_RATES.put("익일특급", 3_900L);
        DEFAULT_RATES.put("내용증명", 4_200L);
        DEFAULT_RATES.put("배달증명", 4_500L);
        DEFAULT_RATES.put("택배", 0L);
        DEFAULT_RATES.put("국제우편", 0L);
        DEFAULT_RATES.put("퀵·화물", 0L);
    }
    static final String RATE_KEY = "mail.sendRates";

    public record Result(boolean ok, String message, Long id) {
        static Result fail(String m) { return new Result(false, m, null); }
    }

    private final MailSendMapper mapper;
    private final MailService mail;
    private final UserService users;
    private final NotificationService notifications;
    private final OrgService org;

    public MailSendService(MailSendMapper mapper, MailService mail, UserService users, NotificationService notifications, OrgService org) {
        this.mapper = mapper;
        this.mail = mail;
        this.users = users;
        this.notifications = notifications;
        this.org = org;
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

    private static boolean tooLong(String raw, String trimmed) {
        return raw != null && !raw.isBlank() && trimmed == null;
    }

    /* ------------------------------------------------------------ 요금표 */

    /** 종류별 1통 요금 (우편 담당이 고친 값이 있으면 그것) */
    public Map<String, Long> rates() {
        Map<String, Long> m = new LinkedHashMap<>(DEFAULT_RATES);
        String saved = org.get(RATE_KEY);
        if (saved != null) {
            for (String line : saved.split("\n")) {
                int eq = line.indexOf('=');
                if (eq > 0 && m.containsKey(line.substring(0, eq).strip())) {
                    try {
                        m.put(line.substring(0, eq).strip(), Long.parseLong(line.substring(eq + 1).strip()));
                    } catch (NumberFormatException e) {
                        // 잘못 저장된 줄은 기본값
                    }
                }
            }
        }
        return m;
    }

    public long estimate(String kind, int qty) {
        Long r = rates().get(kind);
        return r == null ? 0 : r * Math.max(qty, 1);
    }

    @Transactional
    public Result saveRates(Map<String, String> values, LoginUser me) {
        if (!mail.canSettle(me)) {
            return Result.fail("요금표는 " + mail.getManagerDept() + " 직원과 관리자만 고칩니다.");
        }
        StringBuilder sb = new StringBuilder();
        Map<String, Long> current = rates();
        for (String k : KINDS) {
            String raw = values.get("rate_" + k);
            if (raw == null) {
                // 칸이 없으면(예: 새로 생긴 종류) 지금 값을 그대로 둔다
                sb.append(k).append('=').append(current.get(k)).append('\n');
                continue;
            }
            long v;
            try {
                Long p = raw == null || raw.isBlank() ? Long.valueOf(0) : Money.parse(raw);
                v = p == null ? 0 : p;
            } catch (IllegalArgumentException | ArithmeticException e) {
                return Result.fail(k + " 요금: " + e.getMessage());
            }
            if (v < 0 || v > 1_000_000) {
                return Result.fail(k + " 요금은 0~100만 원으로 적어 주세요.");
            }
            sb.append(k).append('=').append(v).append('\n');
        }
        org.put(RATE_KEY, sb.toString().strip(), me.getLoginId());
        return new Result(true, "요금표를 저장했습니다. 앞으로 발송할 때 예상 요금으로 미리 채웁니다.", null);
    }

    /* ------------------------------------------------------------ 요청 */

    record Address(String name, String zip, String addr, String addr2, String tel) {}

    /** 받는 곳 검사. 문제가 있으면 안내 문구를 담은 예외 */
    static Address address(String name, String zip, String addr, String addr2, String tel) {
        String n = trim(name, 100);
        if (n == null) {
            throw new IllegalArgumentException("받는 분(기관)을 100자 이내로 적어 주세요.");
        }
        String z = zip == null ? null : zip.replaceAll("[\\s\\-]", "");
        if (z != null && z.isEmpty()) {
            z = null;
        }
        if (z != null && !z.matches("\\d{5}")) {
            throw new IllegalArgumentException("우편번호는 숫자 5자리(도로명주소 우편번호)로 적어 주세요: " + zip.strip());
        }
        String a = trim(addr, 200);
        if (a == null || a.length() < 5) {
            throw new IllegalArgumentException("주소를 5~200자로 적어 주세요.");
        }
        String a2 = trim(addr2, 100);
        if (tooLong(addr2, a2)) {
            throw new IllegalArgumentException("상세 주소는 100자까지 적을 수 있습니다.");
        }
        String t = null;
        if (tel != null && !tel.isBlank()) {
            t = PhoneNumbers.phone(tel);
            if (t == null) {
                throw new IllegalArgumentException("전화번호를 확인해 주세요: " + tel.strip());
            }
        }
        return new Address(n, z, a, a2, t);
    }

    @Transactional
    public Result request(String kind, String toName, String toZip, String toAddr, String toAddr2, String toTel, String contents, String docNo,
                          String qty, String memo, LoginUser me) {
        return request(kind, toName, toZip, toAddr, toAddr2, toTel, contents, docNo, qty, null, memo, me);
    }

    /** 무게(g) 검사: 문제가 있으면 안내 문구, 없으면 null. 결과 무게는 w[0] */
    static String checkWeight(String kind, String weight, Integer[] w) {
        w[0] = null;
        if (weight == null || weight.isBlank()) {
            return null;
        }
        try {
            w[0] = Integer.parseInt(weight.strip().replace(",", "").replaceAll("(?i)\\s*g$", "").strip());
        } catch (NumberFormatException e) {
            return "무게는 g 단위 숫자로 적어 주세요 (예: 120).";
        }
        if (w[0] < 1 || w[0] > 30_000) {
            return "무게는 1g~30,000g(30kg)으로 적어 주세요.";
        }
        Integer max = MAX_WEIGHT.get(kind);
        if (max != null && w[0] > max) {
            return kind + "은(는) " + max + "g까지만 접수됩니다 (지금 " + w[0] + "g). 등기우편이나 택배(소포)로 바꿔 주세요.";
        }
        return null;
    }

    @Transactional
    public Result request(String kind, String toName, String toZip, String toAddr, String toAddr2, String toTel, String contents, String docNo,
                          String qty, String weight, String memo, LoginUser me) {
        if (!KINDS.contains(kind)) {
            return Result.fail("발송 종류를 고르세요.");
        }
        Address a;
        try {
            a = address(toName, toZip, toAddr, toAddr2, toTel);
        } catch (IllegalArgumentException e) {
            return Result.fail(e.getMessage());
        }
        if (a.zip() == null && !"퀵·화물".equals(kind) && !"국제우편".equals(kind)) {
            return Result.fail("우편번호(5자리)를 적어 주세요. 우편번호가 없으면 배달이 늦어지거나 반송됩니다.");
        }
        int q;
        try {
            q = qty == null || qty.isBlank() ? 1 : Integer.parseInt(qty.strip().replace(",", ""));
        } catch (NumberFormatException e) {
            return Result.fail("통수는 숫자로 적어 주세요.");
        }
        if (q < 1 || q > 9999) {
            return Result.fail("통수는 1~9,999로 적어 주세요.");
        }
        Integer[] w = new Integer[1];
        String wp = checkWeight(kind, weight, w);
        if (wp != null) {
            return Result.fail(wp);
        }
        String c = trim(contents, 200);
        String d = trim(docNo, 50);
        String m = trim(memo, 300);
        if (tooLong(contents, c) || tooLong(docNo, d) || tooLong(memo, m)) {
            return Result.fail("내용물은 200자, 문서번호는 50자, 메모는 300자까지 적을 수 있습니다.");
        }
        long id = mapper.nextId();
        mapper.insert(id, LocalDateTime.now(), me.getLoginId(), me.getUserName(), me.dept().isEmpty() ? null : me.dept(), kind, null,
                a.name(), a.zip(), a.addr(), a.addr2(), a.tel(), c, d, q, w[0], m);
        return new Result(true, "발송을 요청했습니다. " + mail.getManagerDept() + "에서 발송하면 알림이 갑니다."
                + (estimate(kind, q) > 0 ? " (예상 요금 " + Money.won(estimate(kind, q)) + ", 부서 부과)" : ""), id);
    }

    /**
     * 여러 곳에 한꺼번에 요청: 한 줄에 한 곳, 칸은 탭(엑셀에서 복사) 또는 쉼표로 나눈다.
     * 받는 분, 우편번호, 주소, 상세 주소, 전화 순서. 하나라도 틀리면 아무것도 넣지 않고 틀린 줄을 알려 준다.
     */
    @Transactional
    public Result requestBulk(String kind, String lines, String contents, String docNo, String memo, LoginUser me) {
        if (!KINDS.contains(kind)) {
            return Result.fail("발송 종류를 고르세요.");
        }
        if (lines == null || lines.isBlank()) {
            return Result.fail("받는 곳을 한 줄에 하나씩 붙여 넣어 주세요.");
        }
        List<Address> list = new ArrayList<>();
        List<String> bad = new ArrayList<>();
        int no = 0;
        for (String line : lines.split("\r?\n")) {
            no++;
            if (line.isBlank() || line.startsWith("받는")) {
                continue;
            }
            String[] f = line.contains("\t") ? line.split("\t", -1) : line.split(",", -1);
            try {
                if (f.length < 3) {
                    throw new IllegalArgumentException("칸이 모자랍니다 (받는 분, 우편번호, 주소는 꼭)");
                }
                Address a = address(f[0], f[1], f[2], f.length > 3 ? f[3] : null, f.length > 4 ? f[4] : null);
                if (a.zip() == null) {
                    throw new IllegalArgumentException("우편번호가 없습니다");
                }
                list.add(a);
            } catch (IllegalArgumentException e) {
                bad.add(no + "번째 줄: " + e.getMessage());
            }
        }
        if (!bad.isEmpty()) {
            return Result.fail("틀린 줄이 있어 넣지 않았습니다. " + String.join(" / ", bad.subList(0, Math.min(5, bad.size())))
                    + (bad.size() > 5 ? " 외 " + (bad.size() - 5) + "줄" : ""));
        }
        if (list.isEmpty()) {
            return Result.fail("넣을 받는 곳이 없습니다.");
        }
        if (list.size() > 500) {
            return Result.fail("한 번에 500곳까지 넣을 수 있습니다.");
        }
        String c = trim(contents, 200);
        String d = trim(docNo, 50);
        String m = trim(memo, 300);
        if (tooLong(contents, c) || tooLong(docNo, d) || tooLong(memo, m)) {
            return Result.fail("내용물은 200자, 문서번호는 50자, 메모는 300자까지 적을 수 있습니다.");
        }
        LocalDateTime now = LocalDateTime.now();
        for (Address a : list) {
            mapper.insert(mapper.nextId(), now, me.getLoginId(), me.getUserName(), me.dept().isEmpty() ? null : me.dept(), kind, null,
                    a.name(), a.zip(), a.addr(), a.addr2(), a.tel(), c, d, 1, null, m);
        }
        return new Result(true, list.size() + "곳에 발송을 요청했습니다." + (estimate(kind, list.size()) > 0
                ? " (예상 요금 " + Money.won(estimate(kind, list.size())) + ", 부서 부과)" : ""), null);
    }

    /** 요청 취소 (요청한 사람, 발송 전에만) */
    @Transactional
    public Result cancel(long id, LoginUser me) {
        Map<String, Object> r = mapper.get(id);
        if (r == null) {
            return Result.fail("없는 발송 건입니다.");
        }
        if (!me.getLoginId().equals(r.get("reqBy")) && !mail.canSettle(me)) {
            return Result.fail("요청한 사람이나 우편 담당만 취소할 수 있습니다.");
        }
        return mapper.move(id, "REQ", "CANCELED", LocalDateTime.now(), null) == 1
                ? new Result(true, "발송 요청을 취소했습니다.", id) : Result.fail("이미 발송한 건은 취소할 수 없습니다.");
    }

    @Transactional
    public Result resend(long id, String toZip, String toAddr, String toAddr2, LoginUser me) {
        return resend(id, null, null, toZip, toAddr, toAddr2, me);
    }

    /** 반송·접수 불가된 건을 다시 요청: 주소를 고치거나, 중량 초과면 종류(예: 준등기 → 등기우편·택배)와 무게를 바꿔서 */
    @Transactional
    public Result resend(long id, String kind, String weight, String toZip, String toAddr, String toAddr2, LoginUser me) {
        Map<String, Object> r = mapper.get(id);
        if (r == null || !"RETURNED".equals(r.get("status"))) {
            return Result.fail("반송된 건만 다시 보낼 수 있습니다.");
        }
        if (!me.getLoginId().equals(r.get("reqBy")) && !mail.canSettle(me)) {
            return Result.fail("요청한 사람이나 우편 담당만 다시 보낼 수 있습니다.");
        }
        String zip = toZip == null || toZip.isBlank() ? (String) r.get("toZip") : toZip;
        String addr = toAddr == null || toAddr.isBlank() ? (String) r.get("toAddr") : toAddr;
        String addr2 = toAddr == null || toAddr.isBlank() ? (String) r.get("toAddr2") : toAddr2;
        String k = kind == null || kind.isBlank() ? (String) r.get("kind") : kind;
        String wt = weight == null || weight.isBlank() ? (r.get("weightG") == null ? null : String.valueOf(r.get("weightG"))) : weight;
        return request(k, (String) r.get("toName"), zip, addr, addr2, (String) r.get("toTel"), (String) r.get("contents"),
                (String) r.get("docNo"), String.valueOf(r.get("qty")), wt, "다시 보냄 (처음 " + id + "번 " + r.get("kind") + ", 반송: " + r.get("returnReason") + ")", me);
    }

    /* ------------------------------------------------------------ 우편 담당: 발송·배달 완료·반송 */

    @Transactional
    public Result send(long id, String carrier, String trackingNo, String fee, LoginUser me) {
        if (!mail.canSettle(me)) {
            return Result.fail("발송 처리는 " + mail.getManagerDept() + " 직원과 관리자만 합니다.");
        }
        Map<String, Object> r = mapper.get(id);
        if (r == null || !"REQ".equals(r.get("status"))) {
            return Result.fail("발송 대기 중인 건이 아닙니다.");
        }
        String kind = (String) r.get("kind");
        String c = carrier == null || carrier.isBlank() ? null : carrier;
        if (c != null && !MailService.CARRIERS.contains(c)) {
            return Result.fail("배송 업체를 목록에서 고르세요.");
        }
        boolean postal = List.of("일반우편", "준등기", "등기우편", "익일특급", "내용증명", "배달증명", "국제우편").contains(kind);
        if (c == null && postal) {
            c = "우체국";
        }
        String track = trackingNo == null ? null : trackingNo.replaceAll("[\\s\\-]", "");
        if (track != null && track.isEmpty()) {
            track = null;
        }
        // 우체국 국내 등기류는 등기번호 13자리
        boolean registered = List.of("준등기", "등기우편", "익일특급", "내용증명", "배달증명").contains(kind);
        if (registered && track == null) {
            return Result.fail(kind + "은(는) 등기번호를 꼭 적어 주세요 (우체국 접수증의 13자리).");
        }
        if (registered && "우체국".equals(c) && !track.matches("\\d{13}")) {
            return Result.fail("우체국 등기번호는 숫자 13자리입니다: " + trackingNo.strip());
        }
        if (track != null && !track.matches("[0-9A-Za-z]{6,30}")) {
            return Result.fail("등기·송장 번호는 숫자·영문 6~30자로 적어 주세요.");
        }
        if ("택배".equals(kind) && track == null) {
            return Result.fail("택배는 송장 번호를 꼭 적어 주세요.");
        }
        Long amount;
        try {
            amount = fee == null || fee.isBlank() ? Long.valueOf(estimate(kind, ((Number) r.get("qty")).intValue())) : Money.parse(fee);
        } catch (IllegalArgumentException | ArithmeticException e) {
            return Result.fail("요금: " + e.getMessage());
        }
        if (amount != null && (amount < 0 || amount > 100_000_000)) {
            return Result.fail("요금을 0원~1억 원으로 적어 주세요.");
        }
        Long billed = amount == null || amount == 0 ? null : amount;
        mapper.send(id, c, track, LocalDateTime.now(), me.getUserName(), billed, billed == null ? "NONE" : "BILLED");
        notifications.notify((String) r.get("reqBy"), "요청한 " + kind + "을(를) 보냈습니다: " + r.get("toName")
                + (track == null ? "" : " · 번호 " + track) + (billed == null ? "" : " · 요금 " + Money.won(billed) + " 부서 부과"), "/mail/send?view=mine");
        return new Result(true, "발송으로 기록하고 요청한 직원에게 알렸습니다." + (billed == null ? "" : " 요금 " + Money.won(billed) + "은 "
                + (r.get("reqDept") == null ? "(부서 없음)" : r.get("reqDept")) + "에 부과했습니다."), id);
    }

    @Transactional
    public Result finish(long id, String action, String reason, LoginUser me) {
        Map<String, Object> r = mapper.get(id);
        if (r == null) {
            return Result.fail("없는 발송 건입니다.");
        }
        boolean owner = me.getLoginId().equals(r.get("reqBy"));
        if (!mail.canSettle(me) && !owner) {
            return Result.fail("요청한 사람이나 우편 담당만 기록할 수 있습니다.");
        }
        if ("done".equals(action)) {
            return mapper.move(id, "SENT", "DONE", LocalDateTime.now(), null) == 1
                    ? new Result(true, "배달 완료로 기록했습니다.", id) : Result.fail("발송한 건만 배달 완료로 기록할 수 있습니다.");
        }
        if ("reject".equals(action)) {
            // 창구에서 접수가 안 됨(중량·규격 초과 등): 보내지 않고 요청한 사람에게 되돌린다. 요금은 부과하지 않는다
            if (!mail.canSettle(me)) {
                return Result.fail("접수 불가 처리는 우편 담당만 합니다.");
            }
            String why = reason == null || reason.isBlank() ? null : reason.strip();
            if (why == null || why.length() > 180) {
                return Result.fail("접수가 안 된 이유를 고르세요.");
            }
            if (mapper.move(id, "REQ", "RETURNED", LocalDateTime.now(), "접수 불가: " + why) != 1) {
                return Result.fail("발송 대기 중인 건만 접수 불가로 되돌릴 수 있습니다.");
            }
            notifications.notify((String) r.get("reqBy"), "요청한 " + r.get("kind") + "이(가) 우체국 창구에서 접수되지 않았습니다: " + r.get("toName")
                    + " (" + why + "). " + (why.contains("중량") || why.contains("규격") ? "등기우편·택배 등으로 종류를 바꿔 " : "고쳐서 ")
                    + "다시 보내 주세요. 요금은 부과되지 않았습니다.", "/mail/send?view=mine&status=RETURNED");
            return new Result(true, "접수 불가로 되돌리고 요청한 직원에게 알렸습니다 (요금 부과 없음).", id);
        }
        String why = reason == null || reason.isBlank() ? null : reason.strip();
        if (why == null || why.length() > 200) {
            return Result.fail("반송 사유를 고르거나 200자 이내로 적어 주세요.");
        }
        if (mapper.move(id, "SENT", "RETURNED", LocalDateTime.now(), why) != 1) {
            return Result.fail("발송한 건만 반송으로 기록할 수 있습니다.");
        }
        boolean heavy = why.contains("중량") || why.contains("요금 부족");
        if (!owner) {
            notifications.notify((String) r.get("reqBy"), "보낸 " + r.get("kind") + "이(가) 반송되었습니다: " + r.get("toName") + " (" + why + "). "
                    + (heavy ? "종류(등기우편·택배 등)나 무게를 바꿔 다시 보낼 수 있습니다." : "주소를 고쳐 다시 보낼 수 있습니다."), "/mail/send?view=mine&status=RETURNED");
        }
        if (heavy && "BILLED".equals(r.get("chargeStatus"))) {
            return new Result(true, "반송으로 기록했습니다. 처음 낸 요금(" + Money.won(((Number) r.get("fee")).longValue())
                    + ")은 부과로 남아 있습니다. 우체국에서 돌려받았으면 부과·정산 화면에서 면제하세요.", id);
        }
        return new Result(true, "반송으로 기록했습니다.", id);
    }

    @Transactional
    public Result waive(long id, String reason, LoginUser me) {
        if (!mail.canSettle(me)) {
            return Result.fail("면제는 " + mail.getManagerDept() + " 직원과 관리자만 합니다.");
        }
        String why = trim(reason, 200);
        if (why == null || why.length() < 2) {
            return Result.fail("면제 사유를 2~200자로 적어 주세요.");
        }
        return mapper.setCharge(id, "WAIVED", why, LocalDateTime.now(), me.getUserName()) == 1
                ? new Result(true, "발송 요금 부과를 면제했습니다.", id) : Result.fail("면제할 수 있는 부과가 아닙니다.");
    }

    /* ------------------------------------------------------------ 조회 */

    public List<Map<String, Object>> list(String status, boolean mine, String q, LoginUser me) {
        String st = status != null && STATUS.containsKey(status) ? status : null;
        String like = q == null || q.isBlank() ? null
                : "%" + q.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return mapper.list(st, mine ? me.getLoginId() : null, like).stream().map(MailSendService::view).toList();
    }

    public List<Map<String, Object>> byIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return mapper.byIds(ids.stream().distinct().limit(300).toList()).stream().map(MailSendService::view).toList();
    }

    public List<Map<String, Object>> addressBook(LoginUser me) {
        return mapper.addressBook(me.dept().isEmpty() ? null : me.dept(), me.getLoginId());
    }

    public int waiting() {
        return mapper.countWaiting();
    }

    static Map<String, Object> view(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>(r);
        m.put("requestedAt", MailService.at(r.get("requestedAt")));
        m.put("sentAt", MailService.at(r.get("sentAt")));
        m.put("doneAt", MailService.at(r.get("doneAt")));
        m.put("statusLabel", STATUS.getOrDefault(String.valueOf(r.get("status")), ""));
        m.put("chargeStatusLabel", MailService.CHARGE_STATUS.getOrDefault(String.valueOf(r.get("chargeStatus")), ""));
        m.put("trackUrl", MailTrack.url((String) r.get("carrier"), (String) r.get("trackingNo")));
        String why = r.get("returnReason") == null ? "" : String.valueOf(r.get("returnReason"));
        m.put("heavy", why.contains("중량") || why.contains("규격") || why.contains("요금 부족"));
        // 다시 보낼 때 권하는 종류: 준등기가 무게 때문에 안 됐으면 등기우편
        m.put("suggestKind", Boolean.TRUE.equals(m.get("heavy")) && "준등기".equals(r.get("kind")) ? "등기우편" : r.get("kind"));
        return m;
    }

    /** 그 달 발송 요금(부서별·내역)과 종류별 통계 */
    public Map<String, Object> monthly(YearMonth ym, String dept) {
        LocalDateTime from = ym.atDay(1).atStartOfDay();
        LocalDateTime to = ym.plusMonths(1).atDay(1).atStartOfDay();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("byDept", mapper.chargeByDept(from, to));
        m.put("items", mapper.charges(from, to, dept == null || dept.isBlank() ? null : dept).stream().map(MailSendService::view).toList());
        m.put("byKind", mapper.statsByKind(from, to));
        return m;
    }

    /** 받은 우편 부과와 발송 요금을 함께 정산 */
    @Transactional
    public Result settleDept(YearMonth ym, String dept, LoginUser me) {
        if (!mail.canSettle(me)) {
            return Result.fail("정산은 " + mail.getManagerDept() + " 직원과 관리자만 합니다.");
        }
        if (dept == null || dept.isBlank()) {
            return Result.fail("부서를 고르세요.");
        }
        int a = mail.settleCount(ym, dept, me);
        int b = mapper.settleDept(dept, ym.atDay(1).atStartOfDay(), ym.plusMonths(1).atDay(1).atStartOfDay(), LocalDateTime.now(), me.getUserName());
        return a + b > 0 ? new Result(true, dept + " " + ym + " 정산 완료: 받은 우편 부과 " + a + "건, 발송 요금 " + b + "건", null)
                : Result.fail("정산할 부과가 없습니다.");
    }

    /** 평일 아침: 발송 대기가 있으면 우편 담당 부서에 알림 */
    @Scheduled(cron = "${app.mail.send-reminder-cron:0 35 8 * * MON-FRI}")
    public void remindManagers() {
        int n = mapper.countWaiting();
        if (n == 0) {
            return;
        }
        for (LoginUser u : users.list()) {
            if (u.isEnabled() && mail.getManagerDept().equals(u.dept())) {
                notifications.notify(u.getLoginId(), "발송 대기 중인 우편·택배 요청이 " + n + "건 있습니다.", "/mail/send?status=REQ");
            }
        }
    }
}
