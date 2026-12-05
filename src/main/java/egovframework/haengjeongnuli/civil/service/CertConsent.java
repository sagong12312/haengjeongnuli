package egovframework.haengjeongnuli.civil.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 증명서 발급·공동인증서 연결에 받는 개인정보 수집·이용 동의 문구 (개인정보 보호법 제15조 제2항의 알릴 사항:
 * 목적, 항목, 보유·이용 기간, 거부할 권리와 거부 시 불이익).
 * 전자민원 화면과 창구 종이 동의서가 같은 문구를 쓰도록 여기 한 곳에 둔다. 문구를 바꾸면 VERSION 을 올린다.
 */
public final class CertConsent {

    public static final String VERSION = "2026-12";

    public record Notice(String key, String title, boolean required, List<String[]> rows) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", key);
            m.put("title", title);
            m.put("required", required);
            List<Map<String, String>> r = new ArrayList<>();
            for (String[] row : rows) r.add(Map.of("label", row[0], "text", row[1]));
            m.put("rows", r);
            return m;
        }
    }

    private CertConsent() {}

    /** 기본증명서·가족관계증명서(및 등·초본) 발급 */
    public static Notice issue(String orgName) {
        return new Notice("issue", "증명서(기본·가족관계 등) 발급을 위한 개인정보 수집·이용", true, List.of(
                new String[] {"수집·이용 목적", "본인 확인, 기본증명서·가족관계증명서 등 증명서 발급과 발급대장 기록, 문서확인번호로 하는 진위확인"},
                new String[] {"수집 항목", "신청인 이름·행정등록번호·연락처, 신분증 확인 여부, 발급 용도. "
                        + "증명서에는 본인의 등록기준지·출생·사망 등 인적사항과, 가족관계증명서는 부모·배우자·자녀의 이름·출생연월일·행정등록번호가 함께 실립니다."},
                new String[] {"보유·이용 기간", "발급대장과 발급한 증명서 원본(PDF)은 진위확인을 위해 발급일부터 5년 보관 후 파기"},
                new String[] {"동의를 거부할 권리", "동의하지 않을 수 있습니다. 다만 동의하지 않으면 증명서를 발급할 수 없습니다."},
                new String[] {"처리 기관", orgName == null || orgName.isBlank() ? "행정기관" : orgName}));
    }

    /** 전자민원 공동인증서 연결 */
    public static Notice npki(String orgName) {
        return new Notice("npki", "전자민원 공동인증서 연결을 위한 개인정보 수집·이용", true, List.of(
                new String[] {"수집·이용 목적", "공동인증서와 행정등록부 기록을 연결해 전자민원에서 본인 증명서를 발급, 도용 방지"},
                new String[] {"수집 항목", "공동인증서의 소유자 이름·발급기관·일련번호·유효기간·인증서 지문(공개 정보), 전자민원 회원번호, 행정등록번호, 연결·사용 일시. "
                        + "인증서 비밀번호와 개인키는 받지 않습니다."},
                new String[] {"보유·이용 기간", "연결을 끊거나 회원 탈퇴할 때까지. 끊은 뒤 기록은 1년 보관 후 파기"},
                new String[] {"동의를 거부할 권리", "동의하지 않을 수 있습니다. 동의하지 않으면 전자민원에서 공동인증서로 증명서를 발급받을 수 없고, 창구에서 발급받을 수 있습니다."},
                new String[] {"처리 기관", orgName == null || orgName.isBlank() ? "행정기관" : orgName}));
    }
}
