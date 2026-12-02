package egovframework.haengjeongnuli.hr.service.impl;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 자녀 등록, 휴직·복직 */
@Mapper
public interface HrLeaveMapper {

    @Select("SELECT SEQ_HR_CHILD.NEXTVAL FROM DUAL")
    long nextChildId();

    @Insert("INSERT INTO HR_CHILD (CHILD_ID, LOGIN_ID, CHILD_NAME, BIRTH_DATE, CREATED_AT) VALUES (#{id}, #{loginId}, #{name}, #{birth, jdbcType=DATE}, #{at})")
    int insertChild(@Param("id") long id, @Param("loginId") String loginId, @Param("name") String name, @Param("birth") LocalDate birth,
                    @Param("at") LocalDateTime at);

    @Select("SELECT CHILD_ID AS \"id\", CHILD_NAME AS \"name\", BIRTH_DATE AS \"birth\" FROM HR_CHILD WHERE LOGIN_ID = #{loginId} ORDER BY BIRTH_DATE")
    List<Map<String, Object>> children(@Param("loginId") String loginId);

    @Delete("DELETE FROM HR_CHILD WHERE CHILD_ID = #{id} AND LOGIN_ID = #{loginId}")
    int deleteChild(@Param("id") long id, @Param("loginId") String loginId);

    String A_COLS = "ABS_ID AS \"id\", LOGIN_ID AS \"loginId\", USER_NAME AS \"userName\", DEPT_NAME AS \"deptName\", KIND AS \"kind\", CHILD_ID AS \"childId\", "
            + "START_DATE AS \"startDate\", END_DATE AS \"endDate\", REASON AS \"reason\", STATUS AS \"status\", RETURN_DATE AS \"returnDate\", "
            + "DECIDED_BY AS \"decidedBy\", DECIDED_AT AS \"decidedAt\", NOTE AS \"note\", CREATED_AT AS \"createdAt\"";

    @Select("SELECT SEQ_HR_ABSENCE.NEXTVAL FROM DUAL")
    long nextAbsenceId();

    @Insert("INSERT INTO HR_ABSENCE (ABS_ID, LOGIN_ID, USER_NAME, DEPT_NAME, KIND, CHILD_ID, START_DATE, END_DATE, REASON, STATUS, CREATED_AT) "
            + "VALUES (#{id}, #{loginId}, #{userName}, #{dept, jdbcType=VARCHAR}, #{kind}, #{childId, jdbcType=NUMERIC}, #{start, jdbcType=DATE}, "
            + "#{end, jdbcType=DATE}, #{reason}, 'REQ', #{at})")
    int insertAbsence(@Param("id") long id, @Param("loginId") String loginId, @Param("userName") String userName, @Param("dept") String dept,
                      @Param("kind") String kind, @Param("childId") Long childId, @Param("start") LocalDate start, @Param("end") LocalDate end,
                      @Param("reason") String reason, @Param("at") LocalDateTime at);

    @Select("SELECT " + A_COLS + " FROM HR_ABSENCE WHERE ABS_ID = #{id}")
    Map<String, Object> absence(@Param("id") long id);

    @Select("SELECT " + A_COLS + " FROM HR_ABSENCE WHERE LOGIN_ID = #{loginId} ORDER BY START_DATE DESC")
    List<Map<String, Object>> absencesOf(@Param("loginId") String loginId);

    @Select("<script>SELECT " + A_COLS + " FROM HR_ABSENCE <if test='status != null'>WHERE STATUS = #{status} </if>ORDER BY "
            + "CASE STATUS WHEN 'REQ' THEN 0 WHEN 'APPROVED' THEN 1 ELSE 2 END, START_DATE DESC</script>")
    List<Map<String, Object>> absences(@Param("status") String status);

    /** 같은 자녀로 쓴(쓰는) 육아휴직: 신청·승인·복직(복직 전날까지) */
    @Select("SELECT START_DATE AS \"startDate\", END_DATE AS \"endDate\", RETURN_DATE AS \"returnDate\", STATUS AS \"status\" FROM HR_ABSENCE "
            + "WHERE CHILD_ID = #{childId} AND KIND = 'PARENTAL' AND STATUS IN ('REQ', 'APPROVED', 'RETURNED')")
    List<Map<String, Object>> parentalOfChild(@Param("childId") long childId);

    @Select("SELECT COUNT(*) FROM HR_ABSENCE WHERE LOGIN_ID = #{loginId} AND STATUS IN ('REQ', 'APPROVED') "
            + "AND START_DATE <= #{end, jdbcType=DATE} AND END_DATE >= #{start, jdbcType=DATE}")
    int overlap(@Param("loginId") String loginId, @Param("start") LocalDate start, @Param("end") LocalDate end);

    @Update("UPDATE HR_ABSENCE SET STATUS = #{to}, DECIDED_BY = #{by}, DECIDED_AT = #{at}, NOTE = #{note, jdbcType=VARCHAR} WHERE ABS_ID = #{id} AND STATUS = #{from}")
    int decide(@Param("id") long id, @Param("from") String from, @Param("to") String to, @Param("by") String by, @Param("at") LocalDateTime at,
               @Param("note") String note);

    @Update("UPDATE HR_ABSENCE SET STATUS = 'RETURNED', RETURN_DATE = #{day, jdbcType=DATE}, NOTE = #{note, jdbcType=VARCHAR} WHERE ABS_ID = #{id} AND STATUS = 'APPROVED'")
    int returned(@Param("id") long id, @Param("day") LocalDate day, @Param("note") String note);

    @Update("UPDATE HR_ABSENCE SET END_DATE = #{end, jdbcType=DATE} WHERE ABS_ID = #{id} AND STATUS = 'APPROVED'")
    int extend(@Param("id") long id, @Param("end") LocalDate end);

    @Select("SELECT SEQ_HR_SUBSTITUTE.NEXTVAL FROM DUAL")
    long nextSubstituteId();

    @Insert("INSERT INTO HR_SUBSTITUTE (SUB_ID, LOGIN_ID, WORK_DATE, HOURS, REASON, GRANTED_BY, CREATED_AT) "
            + "VALUES (#{id}, #{loginId}, #{day, jdbcType=DATE}, #{hours}, #{reason}, #{by}, #{at})")
    int insertSubstitute(@Param("id") long id, @Param("loginId") String loginId, @Param("day") LocalDate day, @Param("hours") double hours,
                         @Param("reason") String reason, @Param("by") String by, @Param("at") LocalDateTime at);

    @Select("SELECT COUNT(*) FROM HR_SUBSTITUTE WHERE LOGIN_ID = #{loginId} AND WORK_DATE = #{day, jdbcType=DATE}")
    int substituteOn(@Param("loginId") String loginId, @Param("day") LocalDate day);

    @Select("SELECT S.SUB_ID AS \"id\", S.LOGIN_ID AS \"loginId\", U.USER_NAME AS \"userName\", U.DEPT_NAME AS \"deptName\", S.WORK_DATE AS \"day\", "
            + "S.HOURS AS \"hours\", S.REASON AS \"reason\", S.GRANTED_BY AS \"grantedBy\" FROM HR_SUBSTITUTE S "
            + "LEFT JOIN USER_ACCOUNT U ON U.LOGIN_ID = S.LOGIN_ID ORDER BY S.SUB_ID DESC")
    List<Map<String, Object>> substitutes();

    /** 오늘 휴직 중인 직원 */
    @Select("SELECT LOGIN_ID AS \"loginId\", KIND AS \"kind\" FROM HR_ABSENCE WHERE STATUS = 'APPROVED' AND START_DATE <= #{day, jdbcType=DATE} AND END_DATE >= #{day, jdbcType=DATE}")
    List<Map<String, Object>> onLeave(@Param("day") LocalDate day);
}
