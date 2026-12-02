package egovframework.haengjeongnuli.reg;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import egovframework.haengjeongnuli.cmm.text.Money;

/** 업무 계산 도구 2: 금액·날짜·비율·단위. 긴 글(숫자 목록·근무시간·문자·D-day)은 POST 로 받아 주소에 남지 않게 한다 */
@Controller
public class MoreToolsController {

    private static final int MAX_TEXT = 20_000;

    private static BigDecimal dec(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            BigDecimal v = new BigDecimal(s.strip().replace(",", ""));
            return v.abs().compareTo(new BigDecimal("1e15")) > 0 ? null : v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean ok(LocalDate d) {
        return d != null && d.getYear() >= 1900 && d.getYear() <= 2200;
    }

    @GetMapping("/tools/more")
    public String page(@RequestParam(required = false) String tool, @RequestParam(required = false) String a,
                       @RequestParam(required = false) String b, @RequestParam(required = false) String c,
                       @RequestParam(required = false) String d, @RequestParam(required = false) String how,
                       @RequestParam(required = false) String kind, @RequestParam(required = false) String from,
                       @RequestParam(required = false) String to,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate d1,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate d2, Model model) {
        base(model);
        String t = tool == null ? "" : tool;
        model.addAttribute("tool", t);
        model.addAttribute("pa", a == null ? "" : a);
        model.addAttribute("pb", b == null ? "" : b);
        model.addAttribute("pc", c == null ? "" : c);
        model.addAttribute("pd", d == null ? "" : d);
        model.addAttribute("pd1", d1);
        model.addAttribute("pd2", d2);
        try {
            switch (t) {
                case "delay" -> {
                    Long amt = Money.parse(a);
                    BigDecimal rate = dec(b);
                    BigDecimal days = dec(c);
                    if (amt == null || rate == null || days == null || rate.signum() < 0 || days.signum() < 0 || days.longValue() > 3650) {
                        throw new IllegalArgumentException("계약금액, 지체상금률(천분의 몇), 지체일수를 모두 적어 주세요.");
                    }
                    model.addAttribute("result", "지체상금 " + Money.won(MoreTools.delayPenalty(amt, rate, days.longValue()))
                            + " (" + Money.won(amt) + " × " + rate.stripTrailingZeros().toPlainString() + "/1000 × " + days.longValue() + "일)");
                }
                case "interest" -> {
                    Long p = Money.parse(a);
                    BigDecimal r = dec(b);
                    BigDecimal days = dec(c);
                    if (p == null || r == null || days == null || days.longValue() > 36500) {
                        throw new IllegalArgumentException("원금, 연이율(%), 일수를 적어 주세요.");
                    }
                    model.addAttribute("result", "이자 " + Money.won(MoreTools.simpleInterest(p, r, days.longValue())) + " (단리, 1년 365일)");
                }
                case "change" -> {
                    Long x = Money.parse(a);
                    Long y = Money.parse(b);
                    if (x == null || y == null) {
                        throw new IllegalArgumentException("이전 값과 이후 값을 적어 주세요.");
                    }
                    var m = MoreTools.change(x, y);
                    long diff = (long) m.get("diff");
                    model.addAttribute("result", (diff >= 0 ? "증가 " : "감소 ") + Money.format(Math.abs(diff))
                            + (m.get("rate") == null ? " (이전 값이 0이라 비율은 없음)" : " (" + m.get("rate") + "%)"));
                }
                case "ratio" -> {
                    BigDecimal x = dec(a);
                    BigDecimal y = dec(b);
                    BigDecimal r = x == null || y == null ? null : MoreTools.ratio(x, y);
                    if (r == null) {
                        throw new IllegalArgumentException("부분과 전체(0이 아닌 수)를 적어 주세요.");
                    }
                    model.addAttribute("result", r.toPlainString() + "%");
                }
                case "week" -> {
                    if (!ok(d1)) {
                        throw new IllegalArgumentException("날짜를 고르세요.");
                    }
                    var m = MoreTools.dayInfo(d1);
                    model.addAttribute("result", d1 + "은(는) " + m.get("weekday") + " · " + m.get("isoWeek") + "주차(ISO) · " + m.get("quarter")
                            + "분기 · 그 해 " + m.get("dayOfYear") + "번째 날");
                }
                case "round" -> {
                    Long amt = Money.parse(a);
                    BigDecimal unit = dec(b);
                    if (amt == null || unit == null || unit.signum() <= 0) {
                        throw new IllegalArgumentException("금액과 단위를 적어 주세요.");
                    }
                    String label = "up".equals(how) ? "올림" : "half".equals(how) ? "반올림" : "버림";
                    model.addAttribute("result", Money.format(unit.longValue()) + "원 단위 " + label + ": "
                            + Money.won(MoreTools.roundTo(amt, unit.longValue(), how)));
                }
                case "unit" -> {
                    BigDecimal v = dec(a);
                    BigDecimal r = v == null ? null : MoreTools.convert(kind, v, from, to);
                    if (r == null) {
                        throw new IllegalArgumentException("값과 단위를 고르세요.");
                    }
                    model.addAttribute("result", v.stripTrailingZeros().toPlainString() + " " + from + " = " + r.toPlainString() + " " + to);
                    model.addAttribute("pkind", kind);
                }
                case "discount" -> {
                    Long list = Money.parse(a);
                    Long sale = Money.parse(b);
                    BigDecimal r = list == null || sale == null ? null : MoreTools.discountRate(list, sale);
                    if (r == null) {
                        throw new IllegalArgumentException("정가와 판매가를 적어 주세요.");
                    }
                    model.addAttribute("result", "할인율 " + r.toPlainString() + "% (할인 금액 " + Money.won(list - sale) + ")");
                }
                case "depreciation" -> {
                    Long cost = Money.parse(a);
                    Long salvage = b == null || b.isBlank() ? Long.valueOf(0) : Money.parse(b);
                    BigDecimal life = dec(c);
                    BigDecimal used = dec(d);
                    if (cost == null || life == null || used == null || life.intValue() <= 0 || life.intValue() > 100) {
                        throw new IllegalArgumentException("취득가액, 내용연수(년), 경과 연수를 적어 주세요.");
                    }
                    var m = MoreTools.straightLine(cost, salvage, life.intValue(), used.intValue());
                    model.addAttribute("result", "연 상각액 " + Money.won(m.get("yearly")) + " · 상각 누계 " + Money.won(m.get("accumulated"))
                            + " · 장부가액 " + Money.won(m.get("book")) + " (정액법)");
                }
                case "life" -> {
                    BigDecimal years = dec(a);
                    if (!ok(d1) || years == null || years.intValue() <= 0 || years.intValue() > 100) {
                        throw new IllegalArgumentException("취득일과 내용연수(년)를 적어 주세요.");
                    }
                    var m = MoreTools.usefulLife(d1, years.intValue(), LocalDate.now());
                    model.addAttribute("result", "내용연수 끝나는 날 " + m.get("end")
                            + (Boolean.TRUE.equals(m.get("expired")) ? " (이미 지났습니다)" : " · 남은 날 " + m.get("left") + "일"));
                }
                case "months" -> {
                    if (!ok(d1) || !ok(d2)) {
                        throw new IllegalArgumentException("두 날짜를 고르세요.");
                    }
                    var m = MoreTools.months(d1, d2);
                    model.addAttribute("result", "만 " + m.get("months") + "개월 " + m.get("days") + "일");
                }
                case "age" -> {
                    if (!ok(d1)) {
                        throw new IllegalArgumentException("생년월일을 고르세요.");
                    }
                    LocalDate on = ok(d2) ? d2 : LocalDate.now();
                    model.addAttribute("result", on + " 기준 만 " + MoreTools.age(d1, on) + "세");
                }
                case "retire" -> {
                    if (!ok(d1)) {
                        throw new IllegalArgumentException("생년월일을 고르세요.");
                    }
                    int ra = a == null || a.isBlank() ? 60 : Integer.parseInt(a.strip());
                    if (ra < 50 || ra > 70) {
                        throw new IllegalArgumentException("정년은 50~70세로 적어 주세요.");
                    }
                    LocalDate r = MoreTools.retireDate(d1, ra);
                    model.addAttribute("result", "정년(" + ra + "세) 퇴직일 " + r + " · 공로연수는 보통 퇴직 6개월~1년 전부터 (기관 규정 확인)");
                }
                case "childcare" -> {
                    if (!ok(d1)) {
                        throw new IllegalArgumentException("자녀 생년월일을 고르세요.");
                    }
                    LocalDate until = egovframework.haengjeongnuli.hr.service.HrLeaveService.childcareUntil(d1);
                    model.addAttribute("result", "육아시간은 " + until + "까지 쓸 수 있습니다 (8세 이하 또는 초등학교 2학년 이하, 늦은 날 기준)"
                            + (LocalDate.now().isAfter(until) ? " — 이미 지났습니다" : ""));
                }
                case "parental" -> {
                    BigDecimal used = dec(a);
                    if (used == null || used.signum() < 0 || used.intValue() > 1096) {
                        throw new IllegalArgumentException("이 자녀로 이미 쓴 육아휴직 일수를 적어 주세요.");
                    }
                    long left = 1096 - used.longValue();
                    LocalDate start = ok(d1) ? d1 : LocalDate.now();
                    model.addAttribute("result", "남은 육아휴직 약 " + left + "일 (자녀 1명당 3년) · " + start + "부터 쓰면 " + start.plusDays(left - 1) + "까지");
                }
                case "vat" -> {
                    Long amt = Money.parse(a);
                    if (amt == null || amt < 0) {
                        throw new IllegalArgumentException("금액을 적어 주세요.");
                    }
                    var m = MoreTools.vat(amt, "total".equals(how));
                    model.addAttribute("result", "공급가액 " + Money.won(m.get("supply")) + " · 부가세 " + Money.won(m.get("tax")) + " · 합계 " + Money.won(m.get("total")));
                }
                case "withhold" -> {
                    Long amt = Money.parse(a);
                    if (amt == null || amt < 0) {
                        throw new IllegalArgumentException("지급액을 적어 주세요.");
                    }
                    var m = MoreTools.withholding(amt, how);
                    model.addAttribute("result", ("other".equals(how) ? "기타소득(8.8%)" : "사업소득(3.3%)") + " · 소득세 " + Money.won(m.get("income"))
                            + " · 지방소득세 " + Money.won(m.get("local")) + " · 실지급액 " + Money.won(m.get("net")));
                }
                case "deposit" -> {
                    Long amt = Money.parse(a);
                    BigDecimal pct = dec(b);
                    if (amt == null || pct == null || pct.signum() < 0 || pct.compareTo(BigDecimal.valueOf(100)) > 0) {
                        throw new IllegalArgumentException("계약금액과 비율(%)을 적어 주세요.");
                    }
                    model.addAttribute("result", "보증금 " + Money.won(MoreTools.deposit(amt, pct)) + " (" + Money.won(amt) + " × " + pct.stripTrailingZeros().toPlainString() + "%)");
                }
                case "workdays" -> {
                    if (!ok(d1) || !ok(d2) || d2.isBefore(d1) || d1.plusYears(5).isBefore(d2)) {
                        throw new IllegalArgumentException("시작일과 끝날을 5년 안으로 고르세요.");
                    }
                    int n = 0;
                    for (LocalDate x = d1; !x.isAfter(d2); x = x.plusDays(1)) {
                        if (holidays.isWorkingDay(x) && x.getDayOfWeek() != java.time.DayOfWeek.SUNDAY) {
                            n++;
                        }
                    }
                    model.addAttribute("result", d1 + " ~ " + d2 + " 근무일 " + n + "일 (토·일·공휴일 제외, 기간 " + (java.time.temporal.ChronoUnit.DAYS.between(d1, d2) + 1) + "일)");
                }
                case "addWorkdays" -> {
                    BigDecimal n = dec(a);
                    if (!ok(d1) || n == null || n.signum() <= 0 || n.intValue() > 1000) {
                        throw new IllegalArgumentException("시작일과 근무일 수(1~1000)를 적어 주세요.");
                    }
                    LocalDate x = d1;
                    int left = n.intValue();
                    while (left > 0) {
                        x = x.plusDays(1);
                        if (holidays.isWorkingDay(x) && x.getDayOfWeek() != java.time.DayOfWeek.SUNDAY) {
                            left--;
                        }
                    }
                    model.addAttribute("result", d1 + "부터 근무일 " + n.intValue() + "일 뒤: " + x + " (" + x.getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.KOREAN) + ")");
                }
                case "korMoney" -> {
                    Long amt = Money.parse(a);
                    if (amt == null) {
                        throw new IllegalArgumentException("금액을 적어 주세요.");
                    }
                    model.addAttribute("result", "일금 " + MoreTools.koreanMoney(amt) + "원정 (₩" + String.format("%,d", amt) + ")");
                }
                default -> { }
            }
        } catch (IllegalArgumentException | ArithmeticException e) {
            model.addAttribute("toolError", e.getMessage() == null ? "값을 확인해 주세요." : e.getMessage());
        }
        return "tools/more";
    }

    @org.springframework.beans.factory.annotation.Autowired
    private egovframework.haengjeongnuli.cmm.holiday.HolidayService holidays;

    @PostMapping("/tools/more")
    public String text(@RequestParam(required = false) String tool, @RequestParam(required = false) String text,
                       @RequestParam(required = false) String brk, Model model) {
        base(model);
        String t = text == null ? "" : text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
        model.addAttribute("tool", tool == null ? "" : tool);
        model.addAttribute("text", t);
        switch (tool == null ? "" : tool) {
            case "stats" -> {
                var m = MoreTools.stats(t);
                model.addAttribute("result", (int) m.get("count") == 0 ? "숫자를 찾지 못했습니다."
                        : m.get("count") + "개 · 합계 " + plain(m.get("sum")) + " · 평균 " + plain(m.get("avg")) + " · 가장 큰 값 " + plain(m.get("max"))
                        + " · 가장 작은 값 " + plain(m.get("min")) + ((int) m.get("skipped") > 0 ? " (읽지 못한 값 " + m.get("skipped") + "개 뺌)" : ""));
            }
            case "hours" -> {
                int b = 0;
                try {
                    b = brk == null || brk.isBlank() ? 0 : Math.max(0, Math.min(600, Integer.parseInt(brk.strip())));
                } catch (NumberFormatException e) {
                    b = 0;
                }
                model.addAttribute("brk", b);
                var m = MoreTools.workHours(t, b);
                model.addAttribute("result", m.get("lines") + "줄 · 합계 " + m.get("hm") + ((int) m.get("bad") > 0 ? " (읽지 못한 줄 " + m.get("bad") + "개)" : ""));
            }
            case "sms" -> {
                var m = MoreTools.sms(t);
                model.addAttribute("result", m.get("bytes") + "바이트 · " + m.get("kind"));
            }
            case "dday" -> model.addAttribute("ddays", MoreTools.ddays(t, LocalDate.now()));
            default -> { }
        }
        return "tools/more";
    }

    private static String plain(Object o) {
        if (o instanceof BigDecimal b) {
            BigDecimal s = b.stripTrailingZeros();
            return s.scale() <= 0 ? String.format("%,d", s.toBigInteger()) : s.toPlainString();
        }
        return String.valueOf(o);
    }

    private static void base(Model model) {
        model.addAttribute("today", LocalDate.now());
        model.addAttribute("units", MoreTools.UNITS);
    }
}
