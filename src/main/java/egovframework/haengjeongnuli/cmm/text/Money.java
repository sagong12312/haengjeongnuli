package egovframework.haengjeongnuli.cmm.text;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 금액 입력을 한 가지 규칙으로 읽고 쓴다 (모든 화면 공통).
 * 받는 꼴: 1,200,000 · 1200000원 · ₩1,200,000 · 120만 · 120만 원 · 1억 2천만 · 1억2,000만원 · 1.5억 · 3천원 · 일금 1,000원정
 * 막는 것: 음수, 원 단위 아래 소수(10.5원), 숫자가 아닌 글자, 999조 원 넘는 금액.
 */
public final class Money {

    /** 15자리 (999조 9999억…) */
    public static final long MAX = 999_999_999_999_999L;

    /** 숫자+단위, 또는 앞의 천·백·십을 묶는 단위만 (1억2천만 의 '만') */
    private static final Pattern PART = Pattern.compile("(\\d+(?:\\.\\d+)?)(조|억|만|천|백|십)?|(조|억|만)");

    private Money() {}

    /** 비었으면 null, 읽을 수 없으면 IllegalArgumentException */
    public static Long parse(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        String t = s.strip().replace("일금", "").replace("₩", "").replace("￦", "").replaceAll("원정?$", "").replaceAll("\\s+", "")
                .replace(",", "");
        if (t.isEmpty()) {
            throw new IllegalArgumentException("금액을 숫자로 적어 주세요.");
        }
        if (t.matches("\\d{1,15}")) {
            return Long.valueOf(t);
        }
        // 한글 단위: 큰 단위(조·억·만)마다 끊어서 더한다. 천·백·십은 그 안에서 곱한다
        Matcher m = PART.matcher(t);
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal group = BigDecimal.ZERO;
        int pos = 0;
        boolean any = false;
        while (m.find()) {
            if (m.start() != pos) {
                throw new IllegalArgumentException("금액을 숫자로 적어 주세요 (예: 1,200,000 또는 120만).");
            }
            pos = m.end();
            any = true;
            if (m.group(3) != null) {
                // 숫자 없이 큰 단위만: 앞에서 모은 천·백·십 묶음에 곱한다
                if (group.signum() == 0) {
                    throw new IllegalArgumentException("금액을 숫자로 적어 주세요 (예: 1,200,000 또는 120만).");
                }
                long mul = "조".equals(m.group(3)) ? 1_000_000_000_000L : "억".equals(m.group(3)) ? 100_000_000L : 10_000L;
                total = total.add(group.multiply(BigDecimal.valueOf(mul)));
                group = BigDecimal.ZERO;
                continue;
            }
            BigDecimal n = new BigDecimal(m.group(1));
            String unit = m.group(2);
            if (unit == null) {
                group = group.add(n);
                continue;
            }
            switch (unit) {
                case "조" -> { total = total.add(group.add(n).multiply(BigDecimal.valueOf(1_000_000_000_000L))); group = BigDecimal.ZERO; }
                case "억" -> { total = total.add(group.add(n).multiply(BigDecimal.valueOf(100_000_000L))); group = BigDecimal.ZERO; }
                case "만" -> { total = total.add(group.add(n).multiply(BigDecimal.valueOf(10_000L))); group = BigDecimal.ZERO; }
                case "천" -> group = group.add(n.multiply(BigDecimal.valueOf(1000)));
                case "백" -> group = group.add(n.multiply(BigDecimal.valueOf(100)));
                default -> group = group.add(n.multiply(BigDecimal.TEN));
            }
        }
        if (!any || pos != t.length()) {
            throw new IllegalArgumentException("금액을 숫자로 적어 주세요 (예: 1,200,000 또는 120만).");
        }
        total = total.add(group);
        if (total.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException("금액은 원 단위까지만 적어 주세요.");
        }
        if (total.compareTo(BigDecimal.valueOf(MAX)) > 0) {
            throw new IllegalArgumentException("금액이 너무 큽니다.");
        }
        return total.setScale(0, RoundingMode.UNNECESSARY).longValueExact();
    }

    /** 읽을 수 없으면 null (기존 화면의 '잘못된 값이면 null' 규칙용) */
    public static Long parseOrNull(String s) {
        try {
            return parse(s);
        } catch (IllegalArgumentException | ArithmeticException e) {
            return null;
        }
    }

    /** 읽을 수 없으면 -1 (기존 화면의 '잘못된 값이면 -1' 규칙용), 비었으면 null */
    public static Long parseOrMinus(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        Long v = parseOrNull(s);
        return v == null ? -1L : v;
    }

    /** 1234500 → "1,234,500" */
    public static String format(long v) {
        return String.format("%,d", v);
    }

    /** 1234500 → "1,234,500원" */
    public static String won(long v) {
        return format(v) + "원";
    }
}
