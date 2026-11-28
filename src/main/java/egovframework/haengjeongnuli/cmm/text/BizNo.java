package egovframework.haengjeongnuli.cmm.text;

/**
 * 사업자등록번호: 000-00-00000 꼴로 맞추고 끝자리 확인 숫자를 검사한다
 * (가중치 1,3,7,1,3,7,1,3,5 를 곱해 더하고, 9번째 자리×5 의 십의 자리를 더한 값으로 확인).
 */
public final class BizNo {

    private static final int[] W = {1, 3, 7, 1, 3, 7, 1, 3, 5};

    private BizNo() {}

    /** 맞으면 000-00-00000, 꼴이 아니거나 확인 숫자가 틀리면 null */
    public static String normalize(String s) {
        if (s == null) {
            return null;
        }
        String d = s.replaceAll("[\\s\\-]", "");
        if (!d.matches("\\d{10}")) {
            return null;
        }
        int sum = 0;
        for (int i = 0; i < 9; i++) {
            sum += (d.charAt(i) - '0') * W[i];
        }
        sum += ((d.charAt(8) - '0') * 5) / 10;
        int check = (10 - sum % 10) % 10;
        if (check != d.charAt(9) - '0') {
            return null;
        }
        return d.substring(0, 3) + "-" + d.substring(3, 5) + "-" + d.substring(5);
    }
}
