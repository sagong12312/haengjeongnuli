package egovframework.haengjeongnuli.reg;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Period;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 업무 계산 도구 2 (15종). 모두 입력만으로 계산하며 저장하지 않는다. 결과는 참고용. */
public final class MoreTools {

    private MoreTools() {}

    /** 1. 지체상금 = 계약금액 × 지체상금률(1일, 천분율) × 지체일수 (원 미만 버림) */
    public static long delayPenalty(long amount, BigDecimal ratePerMille, long days) {
        return BigDecimal.valueOf(amount).multiply(ratePerMille).multiply(BigDecimal.valueOf(days))
                .divide(BigDecimal.valueOf(1000), 0, RoundingMode.DOWN).longValueExact();
    }

    /** 2. 단리 이자 = 원금 × 연이율(%) × 일수 / 365 (원 미만 버림) */
    public static long simpleInterest(long principal, BigDecimal ratePercent, long days) {
        return BigDecimal.valueOf(principal).multiply(ratePercent).multiply(BigDecimal.valueOf(days))
                .divide(BigDecimal.valueOf(36500), 0, RoundingMode.DOWN).longValueExact();
    }

    /** 3. 증감: 증감액과 증감률(%, 소수 둘째 자리) */
    public static Map<String, Object> change(long before, long after) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("diff", after - before);
        m.put("rate", before == 0 ? null : BigDecimal.valueOf(after - before).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(before), 2, RoundingMode.HALF_UP));
        return m;
    }

    /** 4. 비율(%) = 부분 / 전체 × 100 */
    public static BigDecimal ratio(BigDecimal part, BigDecimal whole) {
        return whole.signum() == 0 ? null : part.multiply(BigDecimal.valueOf(100)).divide(whole, 2, RoundingMode.HALF_UP);
    }

    /** 5. 숫자 목록의 합계·평균·최대·최소 (줄·쉼표·띄어쓰기로 나눔, 금액 꼴도 읽음) */
    public static Map<String, Object> stats(String text) {
        List<BigDecimal> nums = new ArrayList<>();
        int skipped = 0;
        for (String raw : text.split("[\\n\\t;]+|\\s{2,}")) {
            for (String part : raw.split("(?<=\\d)\\s+(?=\\d)")) {
                String t = part.strip();
                if (t.isEmpty()) {
                    continue;
                }
                String clean = t.replace(",", "").replace("원", "");
                try {
                    nums.add(new BigDecimal(clean));
                } catch (NumberFormatException e) {
                    Long v = egovframework.haengjeongnuli.cmm.text.Money.parseOrNull(t);
                    if (v == null) {
                        skipped++;
                    } else {
                        nums.add(BigDecimal.valueOf(v));
                    }
                }
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("count", nums.size());
        m.put("skipped", skipped);
        if (!nums.isEmpty()) {
            BigDecimal sum = nums.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            m.put("sum", sum);
            m.put("avg", sum.divide(BigDecimal.valueOf(nums.size()), 2, RoundingMode.HALF_UP));
            m.put("max", nums.stream().max(BigDecimal::compareTo).get());
            m.put("min", nums.stream().min(BigDecimal::compareTo).get());
        }
        return m;
    }

    /** 6. 요일·주차·연중 날짜 */
    public static Map<String, Object> dayInfo(LocalDate d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("weekday", d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.KOREAN));
        m.put("isoWeek", d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        m.put("dayOfYear", d.getDayOfYear());
        m.put("weekend", d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY);
        m.put("quarter", (d.getMonthValue() - 1) / 3 + 1);
        return m;
    }

    private static final Pattern RANGE = Pattern.compile("(\\d{1,2}):(\\d{2})\\s*[-~]\\s*(\\d{1,2}):(\\d{2})");

    /** 7. 근무시간 합계: "09:00-18:00" 줄마다, 휴게(분)는 줄마다 뺀다. 자정을 넘기면 다음 날로 본다 */
    public static Map<String, Object> workHours(String text, int breakMinutes) {
        long total = 0;
        int lines = 0;
        int bad = 0;
        for (String line : text.split("\\n")) {
            if (line.isBlank()) {
                continue;
            }
            Matcher m = RANGE.matcher(line);
            if (!m.find()) {
                bad++;
                continue;
            }
            try {
                LocalTime a = LocalTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
                LocalTime b = LocalTime.of(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)));
                long mins = ChronoUnit.MINUTES.between(a, b);
                if (mins <= 0) {
                    mins += 24 * 60;
                }
                total += Math.max(0, mins - breakMinutes);
                lines++;
            } catch (java.time.DateTimeException e) {
                bad++;
            }
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("lines", lines);
        r.put("bad", bad);
        r.put("minutes", total);
        r.put("hm", (total / 60) + "시간 " + (total % 60) + "분");
        return r;
    }

    /** 8. 단위 절사·반올림·올림 (예산은 보통 천 원 단위) */
    public static long roundTo(long amount, long unit, String how) {
        BigDecimal u = BigDecimal.valueOf(unit);
        RoundingMode mode = "up".equals(how) ? RoundingMode.UP : "half".equals(how) ? RoundingMode.HALF_UP : RoundingMode.DOWN;
        return BigDecimal.valueOf(amount).divide(u, 0, mode).multiply(u).longValueExact();
    }

    /** 9. 단위 환산 (기준 단위로 바꾼 뒤 다른 단위로) */
    public static final Map<String, Map<String, BigDecimal>> UNITS = new LinkedHashMap<>();
    static {
        Map<String, BigDecimal> len = new LinkedHashMap<>();
        len.put("mm", new BigDecimal("0.001"));
        len.put("cm", new BigDecimal("0.01"));
        len.put("m", BigDecimal.ONE);
        len.put("km", new BigDecimal("1000"));
        len.put("인치(in)", new BigDecimal("0.0254"));
        len.put("피트(ft)", new BigDecimal("0.3048"));
        len.put("자(척)", new BigDecimal("0.30303"));
        UNITS.put("길이", len);
        Map<String, BigDecimal> w = new LinkedHashMap<>();
        w.put("g", new BigDecimal("0.001"));
        w.put("kg", BigDecimal.ONE);
        w.put("t", new BigDecimal("1000"));
        w.put("파운드(lb)", new BigDecimal("0.45359237"));
        w.put("근(600g)", new BigDecimal("0.6"));
        UNITS.put("무게", w);
        Map<String, BigDecimal> v = new LinkedHashMap<>();
        v.put("mL", new BigDecimal("0.001"));
        v.put("L", BigDecimal.ONE);
        v.put("㎥", new BigDecimal("1000"));
        v.put("갤런(US gal)", new BigDecimal("3.785411784"));
        v.put("되", new BigDecimal("1.8039"));
        UNITS.put("부피", v);
    }

    public static BigDecimal convert(String kind, BigDecimal value, String from, String to) {
        Map<String, BigDecimal> u = UNITS.get(kind);
        if (u == null || !u.containsKey(from) || !u.containsKey(to)) {
            return null;
        }
        return value.multiply(u.get(from)).divide(u.get(to), 6, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    /** 10. 할인율(%) = (정가 - 판매가) / 정가 × 100 */
    public static BigDecimal discountRate(long list, long sale) {
        return list <= 0 ? null : BigDecimal.valueOf(list - sale).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(list), 2, RoundingMode.HALF_UP);
    }

    /** 11. 정액법 감가상각: 연 상각액과 경과 후 장부가액 (원 미만 버림) */
    public static Map<String, Long> straightLine(long cost, long salvage, int lifeYears, int elapsedYears) {
        Map<String, Long> m = new LinkedHashMap<>();
        long yearly = lifeYears <= 0 ? 0 : (cost - salvage) / lifeYears;
        int used = Math.min(Math.max(elapsedYears, 0), Math.max(lifeYears, 0));
        m.put("yearly", yearly);
        m.put("accumulated", yearly * used);
        m.put("book", Math.max(salvage, cost - yearly * used));
        return m;
    }

    /** 12. 내용연수 끝나는 날과 남은 날 */
    public static Map<String, Object> usefulLife(LocalDate acquired, int years, LocalDate today) {
        Map<String, Object> m = new LinkedHashMap<>();
        LocalDate end = acquired.plusYears(years).minusDays(1);
        m.put("end", end);
        m.put("left", ChronoUnit.DAYS.between(today, end));
        m.put("expired", end.isBefore(today));
        return m;
    }

    /** 13. 문자 메시지 길이: EUC-KR 기준 바이트로 단문(90)·장문(2,000)·초과 판정 */
    public static Map<String, Object> sms(String text) {
        Charset euc = Charset.isSupported("EUC-KR") ? Charset.forName("EUC-KR") : Charset.forName("UTF-8");
        int bytes = text.replace("\r\n", "\n").getBytes(euc).length;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bytes", bytes);
        m.put("kind", bytes <= 90 ? "단문(SMS, 90바이트 이하)" : bytes <= 2000 ? "장문(LMS, 2,000바이트 이하)" : "장문 한도 초과 (나눠 보내세요)");
        return m;
    }

    /** 14. 두 날짜 사이 만 개월 수와 나머지 일 */
    public static Map<String, Object> months(LocalDate a, LocalDate b) {
        LocalDate from = a.isAfter(b) ? b : a;
        LocalDate to = a.isAfter(b) ? a : b;
        Period p = Period.between(from, to);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("months", p.toTotalMonths());
        m.put("days", p.getDays());
        return m;
    }

    /** 15. 여러 날짜의 D-day: 줄마다 "2026-12-31 행사" */
    public static List<Map<String, Object>> ddays(String text, LocalDate today) {
        List<Map<String, Object>> out = new ArrayList<>();
        Pattern p = Pattern.compile("(\\d{4})[-./]\\s*(\\d{1,2})[-./]\\s*(\\d{1,2})\\.?\\s*(.*)");
        for (String line : text.split("\\n")) {
            Matcher m = p.matcher(line.strip());
            if (!m.matches()) {
                continue;
            }
            try {
                LocalDate d = LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
                long n = ChronoUnit.DAYS.between(today, d);
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("date", d);
                r.put("name", m.group(4).strip());
                r.put("dday", n == 0 ? "D-day" : n > 0 ? "D-" + n : "D+" + (-n));
                r.put("past", n < 0);
                out.add(r);
            } catch (java.time.DateTimeException e) {
                // 없는 날짜는 건너뛴다
            }
            if (out.size() >= 100) {
                break;
            }
        }
        out.sort((x, y) -> ((LocalDate) x.get("date")).compareTo((LocalDate) y.get("date")));
        return out;
    }

    /* ------------------------------------------------------------ 2차 추가 (10종) */

    /** 만 나이 */
    public static int age(LocalDate birth, LocalDate on) {
        return java.time.Period.between(birth, on).getYears();
    }

    /** 정년 퇴직일: 정년(기본 60세)이 되는 날이 1~6월이면 6월 30일, 7~12월이면 12월 31일 (지방공무원법 제66조의2) */
    public static LocalDate retireDate(LocalDate birth, int retireAge) {
        LocalDate reach = birth.plusYears(retireAge);
        return reach.getMonthValue() <= 6 ? LocalDate.of(reach.getYear(), 6, 30) : LocalDate.of(reach.getYear(), 12, 31);
    }

    /** 부가가치세 (10%): 합계 → 공급가액·세액, 또는 공급가액 → 세액·합계 */
    public static Map<String, Long> vat(long amount, boolean fromTotal) {
        Map<String, Long> m = new LinkedHashMap<>();
        long supply = fromTotal ? Math.round(amount / 1.1) : amount;
        long tax = fromTotal ? amount - supply : Math.round(amount * 0.1);
        m.put("supply", supply);
        m.put("tax", tax);
        m.put("total", supply + tax);
        return m;
    }

    /** 원천징수: 사업소득 3.3%(소득세 3% + 지방소득세 0.3%), 기타소득(필요경비 60%) 8.8%. 원 단위 미만 버림, 소득세 1,000원 이하는 징수하지 않는 기타소득 과세최저한은 따로 확인 */
    public static Map<String, Long> withholding(long gross, String kind) {
        Map<String, Long> m = new LinkedHashMap<>();
        long income;
        if ("other".equals(kind)) {
            income = (long) Math.floor(gross * 0.4 * 0.2 / 10) * 10; // 기타소득: (지급액 - 필요경비 60%) × 20%
        } else {
            income = (long) Math.floor(gross * 0.03 / 10) * 10;
        }
        long local = (long) Math.floor(income * 0.1 / 10) * 10;
        m.put("income", income);
        m.put("local", local);
        m.put("net", gross - income - local);
        return m;
    }

    /** 보증금: 계약금액 × 비율(%) */
    public static long deposit(long amount, BigDecimal percent) {
        return BigDecimal.valueOf(amount).multiply(percent).divide(BigDecimal.valueOf(100), 0, java.math.RoundingMode.DOWN).longValue();
    }

    private static final String[] NUM = {"", "일", "이", "삼", "사", "오", "육", "칠", "팔", "구"};
    private static final String[] SMALL = {"", "십", "백", "천"};
    private static final String[] BIG = {"", "만", "억", "조", "경"};

    /** 금액을 한글로 (공문서: 일금 일백이십만원정) */
    public static String koreanMoney(long amount) {
        if (amount == 0) {
            return "영";
        }
        if (amount < 0) {
            return "마이너스 " + koreanMoney(-amount);
        }
        StringBuilder sb = new StringBuilder();
        int group = 0;
        long n = amount;
        while (n > 0) {
            int part = (int) (n % 10000);
            if (part > 0) {
                StringBuilder g = new StringBuilder();
                for (int i = 3; i >= 0; i--) {
                    int dgt = part / (int) Math.pow(10, i) % 10;
                    if (dgt > 0) {
                        g.append(NUM[dgt]).append(SMALL[i]);
                    }
                }
                sb.insert(0, g + BIG[group]);
            }
            n /= 10000;
            group++;
        }
        return sb.toString();
    }
}
