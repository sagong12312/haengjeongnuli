package egovframework.haengjeongnuli.finance.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 물품대장 입력 규격: 분류·단위·비고 구분은 정해진 값에서 고르고, 규격은 제조사·모델·세부 규격으로 나눠 적는다.
 * 도서는 ISBN 을 받아 확인 숫자까지 검사한다.
 */
public final class AssetStandard {

    private AssetStandard() {}

    /** 물품 분류와 규격 적는 예 */
    public static final Map<String, String> CATEGORIES = new LinkedHashMap<>();
    static {
        CATEGORIES.put("전산장비", "예: 15.6인치, i5 / 16GB / 512GB SSD");
        CATEGORIES.put("사무기기", "예: A3 컬러 복합기, 분당 30매");
        CATEGORIES.put("사무용 가구", "예: 1400×700×720mm, 철제");
        CATEGORIES.put("도서", "예: ○○출판사, 2026년 3판");
        CATEGORIES.put("냉난방기·가전", "예: 냉방 40㎡, 에너지효율 1등급");
        CATEGORIES.put("차량·운반구", "예: 2,000cc, 승용 5인승");
        CATEGORIES.put("공구·장비", "예: 18V 충전식");
        CATEGORIES.put("안전·방재", "예: ABC 분말 3.3kg");
        CATEGORIES.put("행사·홍보", "예: 3m × 3m 천막");
        CATEGORIES.put("기타", "예: 크기·재질·용량");
    }

    public static final List<String> UNITS = List.of("개", "대", "식", "세트", "권", "부", "벌", "켤레", "장", "매", "박스", "롤", "개소");

    /** 비고 구분 (기타만 직접 적는다) */
    public static final List<String> NOTE_TYPES = List.of("없음", "기증 받음", "이관 받음", "대여 중", "수리 중", "보증기간 중",
            "저장장치 있음(정보보호)", "공용 물품", "개인 지급", "부품 교체함", "기타");

    public static boolean category(String c) {
        return c != null && CATEGORIES.containsKey(c);
    }

    /** 제조사·모델·세부 규격을 한 줄로: "제조사 / 모델 / 세부 규격" (빈 칸은 뺀다) */
    public static String spec(String maker, String model, String detail) {
        StringBuilder b = new StringBuilder();
        for (String p : new String[] {maker, model, detail}) {
            String t = p == null ? "" : p.strip().replaceAll("\\s+", " ");
            if (!t.isEmpty()) {
                if (b.length() > 0) {
                    b.append(" / ");
                }
                b.append(t);
            }
        }
        return b.length() == 0 ? null : b.toString();
    }

    /**
     * ISBN 을 13자리로 맞춘다 (10자리는 978 을 붙여 바꾼다). 확인 숫자가 틀리거나 꼴이 아니면 null.
     * 하이픈·띄어쓰기·'ISBN' 글자는 지운다.
     */
    public static String isbn(String s) {
        if (s == null) {
            return null;
        }
        String t = s.toUpperCase().replace("ISBN", "").replaceAll("[\\s\\-:]", "");
        if (t.matches("\\d{13}")) {
            int sum = 0;
            for (int i = 0; i < 12; i++) {
                sum += (t.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
            }
            int check = (10 - sum % 10) % 10;
            return check == t.charAt(12) - '0' && (t.startsWith("978") || t.startsWith("979")) ? t : null;
        }
        if (t.matches("\\d{9}[\\dX]")) {
            int sum = 0;
            for (int i = 0; i < 9; i++) {
                sum += (t.charAt(i) - '0') * (10 - i);
            }
            int last = t.charAt(9) == 'X' ? 10 : t.charAt(9) - '0';
            if ((sum + last) % 11 != 0) {
                return null;
            }
            String core = "978" + t.substring(0, 9);
            int s13 = 0;
            for (int i = 0; i < 12; i++) {
                s13 += (core.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
            }
            return core + ((10 - s13 % 10) % 10);
        }
        return null;
    }

    /** 9791234567896 → 979-11-2345-678-9 처럼 보기 좋게 (발행자 구분은 나라마다 달라 3-나머지-1 로만 끊는다) */
    public static String isbnPretty(String isbn13) {
        if (isbn13 == null || isbn13.length() != 13) {
            return isbn13;
        }
        return isbn13.substring(0, 3) + "-" + isbn13.substring(3, 12) + "-" + isbn13.substring(12);
    }
}
