package egovframework.haengjeongnuli.mail;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 등기·송장 번호로 배송 업체 누리집의 조회 화면 주소를 만든다 (새 창으로 연다).
 * 업체가 조회 주소를 바꾸면 여기만 고치면 된다. 쿠팡·기타는 공개 조회 주소가 없어 만들지 않는다.
 */
public final class MailTrack {

    private static final Map<String, String> URLS = Map.of(
            "우체국", "https://service.epost.go.kr/trace.RetrieveDomRigiTraceList.comm?sid1=",
            "CJ대한통운", "https://trace.cjlogistics.com/next/tracking.html?wblNo=",
            "한진택배", "https://www.hanjin.com/kor/CMS/DeliveryMgr/WaybillResult.do?mCode=MN038&schLang=KR&wblnumText2=",
            "롯데택배", "https://www.lotteglogis.com/home/reservation/tracking/linkView?InvNo=",
            "로젠택배", "https://www.ilogen.com/m/personal/trace.pop/");

    private MailTrack() {}

    /** 조회 주소. 업체를 모르거나 번호가 없으면 null */
    public static String url(String carrier, String trackingNo) {
        if (carrier == null || trackingNo == null || !trackingNo.matches("[0-9A-Za-z]{6,30}")) {
            return null;
        }
        String base = URLS.get(carrier);
        return base == null ? null : base + URLEncoder.encode(trackingNo, StandardCharsets.UTF_8);
    }
}
