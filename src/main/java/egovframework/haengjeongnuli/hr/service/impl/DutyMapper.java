package egovframework.haengjeongnuli.hr.service.impl;

import java.time.LocalDate;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import egovframework.haengjeongnuli.hr.service.DutyRequestVO;

@Mapper
public interface DutyMapper {
    long nextId();
    void insert(DutyRequestVO r);
    List<DutyRequestVO> selectByUser(@Param("loginId") String loginId, @Param("year") Integer year, @Param("limit") int limit);
    /** 결재 중·승인된 휴가 중 기간이 겹치는 건수 */
    int countOverlap(@Param("loginId") String loginId, @Param("from") LocalDate from, @Param("to") LocalDate to,
                     @Param("overtime") boolean overtime);
    /** 그 해 종류별 일수 합계 (status: DONE / PROG) */
    Double sumDays(@Param("loginId") String loginId, @Param("kind") String kind, @Param("year") int year,
                   @Param("status") String status);

    /** 인사 담당이 부여한 대체휴무 (휴일·정규시간 외 8시간 이상 근무 1건당 1일) */
    @org.apache.ibatis.annotations.Select("SELECT WORK_DATE AS \"day\", HOURS AS \"hours\", REASON AS \"reason\", GRANTED_BY AS \"grantedBy\" "
            + "FROM HR_SUBSTITUTE WHERE LOGIN_ID = #{loginId} ORDER BY WORK_DATE DESC")
    java.util.List<java.util.Map<String, Object>> substituteEarned(@Param("loginId") String loginId);

    /** 종류별 일수 합계 (결재 중·승인, 해 구분 없이) */
    @org.apache.ibatis.annotations.Select("SELECT NVL(SUM(R.DAYS), 0) FROM DUTY_REQUEST R JOIN APPROVAL_DOC D ON D.DOC_ID = R.DOC_ID "
            + "WHERE R.LOGIN_ID = #{loginId} AND R.KIND = #{kind} AND D.STATUS IN ('PROG', 'DONE') AND D.DELETED_YN = 'N'")
    Double sumDaysAll(@Param("loginId") String loginId, @Param("kind") String kind);

    /** 육아시간을 쓴 날 수 (자녀별, 결재 중·승인) — 2시간 미만을 써도 하루로 센다 */
    @org.apache.ibatis.annotations.Select("SELECT COUNT(DISTINCT R.START_DATE) FROM DUTY_REQUEST R JOIN APPROVAL_DOC D ON D.DOC_ID = R.DOC_ID "
            + "WHERE R.LOGIN_ID = #{loginId} AND R.KIND = 'CHILDCARE' AND R.DESTINATION = #{child} AND D.STATUS IN ('PROG', 'DONE') AND D.DELETED_YN = 'N'")
    int childcareDays(@Param("loginId") String loginId, @Param("child") String child);
}
