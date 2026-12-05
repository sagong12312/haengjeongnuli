package egovframework.haengjeongnuli.civil.service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.stereotype.Service;

import egovframework.haengjeongnuli.cmm.text.PhoneNumbers;

/**
 * 민원 개인정보 동의 기록 (언제, 어떤 안내문 판으로, 무엇에 동의했는지).
 * 각각의 동의 사항은 구분해 알리고 따로 받는다 (개인정보 보호법 제22조): 수집·이용(필수, 제15조), 제3자 제공(선택, 제17조),
 * 민감정보(선택, 제23조), 만 14세 미만이면 법정대리인 동의(제22조의2).
 */
@Service
public class CivilConsentService {

    /** 동의 안내문 판. 안내 문구를 바꾸면 올린다 */
    public static final String NOTICE_VERSION = "2026-12";

    @Mapper
    public interface ConsentMapper {
        @Insert("INSERT INTO CIVIL_CONSENT (COMPLAINT_ID, PRIVACY_YN, THIRD_PARTY_YN, SENSITIVE_YN, SURVEY_YN, MINOR_YN, GUARDIAN_NAME, GUARDIAN_PHONE, "
                + "NOTICE_VERSION, CHANNEL, CONSENTED_AT) VALUES (#{id}, #{privacy}, #{third}, #{sensitive}, #{survey}, #{minor}, #{gName, jdbcType=VARCHAR}, "
                + "#{gPhone, jdbcType=VARCHAR}, #{version}, #{channel, jdbcType=VARCHAR}, #{at})")
        int insert(@Param("id") long id, @Param("privacy") String privacy, @Param("third") String third, @Param("sensitive") String sensitive,
                   @Param("survey") String survey, @Param("minor") String minor, @Param("gName") String gName, @Param("gPhone") String gPhone, @Param("version") String version,
                   @Param("channel") String channel, @Param("at") LocalDateTime at);

        @Select("SELECT PRIVACY_YN AS \"privacy\", THIRD_PARTY_YN AS \"thirdParty\", SENSITIVE_YN AS \"sensitive\", SURVEY_YN AS \"survey\", MINOR_YN AS \"minor\", "
                + "GUARDIAN_NAME AS \"guardianName\", GUARDIAN_PHONE AS \"guardianPhone\", NOTICE_VERSION AS \"version\", CHANNEL AS \"channel\", "
                + "CONSENTED_AT AS \"at\" FROM CIVIL_CONSENT WHERE COMPLAINT_ID = #{id}")
        Map<String, Object> get(@Param("id") long id);
    }

    /** 동의서 한 항목 (인쇄·화면 공통 안내 문구) */
    public record Item(String key, String title, boolean required, List<String[]> rows, boolean agreed) {}

    /** 동의서 항목. consent 가 있으면 받은 동의를 표시한다 */
    public List<Item> items(Map<String, Object> consent, String retention) {
        String keep = retention == null || retention.isBlank() ? "민원 처리 기록 보존기간 (기관 기록관리 기준)" : retention;
        boolean has = consent != null;
        return List.of(
                new Item("privacy", "개인정보 수집·이용 동의", true, List.of(
                        new String[] {"수집 항목", "이름, 연락처(휴대전화·집 전화·이메일·팩스), 주소, 민원 내용, 첨부 서류"},
                        new String[] {"수집·이용 목적", "민원 접수·처리(담당 부서 이관·부서 간 협의 포함), 처리 상황·결과 통지, 민원 처리 기록 관리"},
                        new String[] {"보유·이용 기간", keep},
                        new String[] {"거부 권리와 불이익", "동의를 거부할 수 있습니다. 다만 거부하면 민원을 접수·처리할 수 없습니다."}), has),
                new Item("thirdParty", "개인정보 제3자 제공 동의", false, List.of(
                        new String[] {"제공받는 자", "민원 소관 행정기관·공공기관 (민원 이송·처리 협조 기관)"},
                        new String[] {"제공 목적", "민원 이송, 관계 기관 협조·사실 확인"},
                        new String[] {"제공 항목", "이름, 연락처, 주소, 민원 내용, 첨부 서류"},
                        new String[] {"보유·이용 기간", "제공받는 기관의 민원 처리 기록 보존기간"},
                        new String[] {"거부 권리와 불이익", "거부해도 민원은 접수됩니다. 다만 다른 기관 협조가 필요한 처리가 늦어질 수 있습니다 (법령에 따른 이송은 동의와 관계없이 할 수 있습니다)."}),
                        has && "Y".equals(consent.get("thirdParty"))),
                new Item("sensitive", "민감정보 처리 동의", false, List.of(
                        new String[] {"처리 항목", "민원 내용·첨부에 들어 있는 건강, 장애 등 민감정보"},
                        new String[] {"처리 목적", "민원 처리"},
                        new String[] {"보유·이용 기간", keep},
                        new String[] {"거부 권리와 불이익", "거부할 수 있습니다. 거부하면 민감정보를 빼고 처리하며, 처리가 어려울 수 있습니다."}),
                        has && "Y".equals(consent.get("sensitive"))),
                new Item("survey", "만족도 조사·민원서비스 평가를 위한 제공 동의", false, List.of(
                        new String[] {"제공받는 자", "민원서비스 평가 기관(국민권익위원회 등), 만족도 조사 수행 기관"},
                        new String[] {"목적", "민원 처리 만족도 조사, 민원서비스 평가"},
                        new String[] {"항목", "이름, 연락처, 민원 종류·처리 결과"},
                        new String[] {"보유·이용 기간", "조사·평가가 끝날 때까지 (끝나면 지움)"},
                        new String[] {"거부 권리와 불이익", "거부해도 불이익이 없습니다."}),
                        has && "Y".equals(consent.get("survey"))));
    }

    private final ConsentMapper mapper;

    public CivilConsentService(ConsentMapper mapper) {
        this.mapper = mapper;
    }

    private static String yn(boolean b) {
        return b ? "Y" : "N";
    }

    /** 접수할 때 함께 기록 */
    public void record(long complaintId, CivilForm f, LocalDateTime at) {
        mapper.insert(complaintId, yn(f.isPrivacyConsent()), yn(f.isThirdPartyConsent()), yn(f.isSensitiveConsent()), yn(f.isSurveyConsent()), yn(f.isMinor()),
                f.isMinor() ? f.getGuardianName().trim() : null, f.isMinor() ? PhoneNumbers.phone(f.getGuardianPhone()) : null,
                NOTICE_VERSION, f.getRoute(), at);
    }

    /** 화면용: 동의 여부 (기록이 없으면 이 기능 전에 접수한 민원) */
    public Map<String, Object> view(long complaintId) {
        Map<String, Object> r = mapper.get(complaintId);
        if (r == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>(r);
        m.put("thirdPartyOk", "Y".equals(r.get("thirdParty")));
        m.put("sensitiveOk", "Y".equals(r.get("sensitive")));
        m.put("surveyOk", "Y".equals(r.get("survey")));
        m.put("isMinor", "Y".equals(r.get("minor")));
        Object at = r.get("at");
        m.put("at", at instanceof java.sql.Timestamp t ? t.toLocalDateTime() : at);
        return m;
    }
}
