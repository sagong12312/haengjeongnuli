package egovframework.haengjeongnuli.civil.service.impl;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 민원 보완요구, 직권 보정, 정보시스템 장애 기간 */
@Mapper
public interface CivilSupplementMapper {

    String COLS = "SUPP_ID AS \"id\", COMPLAINT_ID AS \"complaintId\", ROUND_NO AS \"round\", REQUESTED_AT AS \"requestedAt\", "
            + "DUE_DATE AS \"dueDate\", ITEMS AS \"items\", METHOD AS \"method\", STATUS AS \"status\", EXT_COUNT AS \"extCount\", "
            + "RETURN_COUNT AS \"returnCount\", RESOLVED_AT AS \"resolvedAt\", PAUSED_DAYS AS \"pausedDays\", CREATED_NAME AS \"createdName\"";

    @Select("SELECT SEQ_CIVIL_SUPPLEMENT.NEXTVAL FROM DUAL")
    long nextId();

    @Insert("INSERT INTO CIVIL_SUPPLEMENT (SUPP_ID, COMPLAINT_ID, ROUND_NO, REQUESTED_AT, DUE_DATE, ITEMS, METHOD, STATUS, EXT_COUNT, RETURN_COUNT, "
            + "CREATED_BY, CREATED_NAME) VALUES (#{id}, #{complaintId}, #{round}, #{at}, #{due, jdbcType=DATE}, #{items}, #{method}, 'WAIT', 0, 0, #{by}, #{byName})")
    int insert(@Param("id") long id, @Param("complaintId") long complaintId, @Param("round") int round, @Param("at") LocalDateTime at,
               @Param("due") LocalDate due, @Param("items") String items, @Param("method") String method, @Param("by") String by,
               @Param("byName") String byName);

    @Select("SELECT " + COLS + " FROM CIVIL_SUPPLEMENT WHERE COMPLAINT_ID = #{complaintId} ORDER BY SUPP_ID")
    List<Map<String, Object>> byComplaint(@Param("complaintId") long complaintId);

    @Update("UPDATE CIVIL_SUPPLEMENT SET DUE_DATE = #{due, jdbcType=DATE}, EXT_COUNT = EXT_COUNT + 1 WHERE SUPP_ID = #{id} AND STATUS = 'WAIT' AND EXT_COUNT < 2")
    int extend(@Param("id") long id, @Param("due") LocalDate due);

    @Update("UPDATE CIVIL_SUPPLEMENT SET RETURN_COUNT = RETURN_COUNT + 1 WHERE SUPP_ID = #{id} AND STATUS = 'WAIT'")
    int returned(@Param("id") long id);

    @Update("UPDATE CIVIL_SUPPLEMENT SET STATUS = #{to}, RESOLVED_AT = #{at}, PAUSED_DAYS = #{paused, jdbcType=NUMERIC} WHERE SUPP_ID = #{id} AND STATUS = #{from}")
    int close(@Param("id") long id, @Param("from") String from, @Param("to") String to, @Param("at") LocalDateTime at, @Param("paused") Integer paused);

    /** 민원 처리기한을 바꾼다 (보완 기간·장애 기간을 처리기간에 넣지 않음). 연장 횟수는 그대로 */
    @Update("UPDATE CIVIL_COMPLAINT SET DEADLINE = #{deadline, jdbcType=DATE}, DEADLINE_AT = #{deadlineAt} WHERE COMPLAINT_ID = #{id} AND STATUS <> 'DONE'")
    int moveDeadline(@Param("id") long id, @Param("deadline") LocalDate deadline, @Param("deadlineAt") LocalDateTime deadlineAt);

    /** 직권 보정: 고칠 수 있는 칸만 */
    @Update("<script>UPDATE CIVIL_COMPLAINT SET "
            + "<choose><when test=\"field == 'applicantName'\">APPLICANT_NAME</when><when test=\"field == 'address'\">ADDRESS</when>"
            + "<when test=\"field == 'mobile'\">MOBILE</when><when test=\"field == 'homePhone'\">HOME_PHONE</when>"
            + "<when test=\"field == 'email'\">EMAIL</when><otherwise>TITLE</otherwise></choose> = #{value} "
            + "WHERE COMPLAINT_ID = #{id} AND STATUS &lt;&gt; 'DONE'</script>")
    int correct(@Param("id") long id, @Param("field") String field, @Param("value") String value);

    /* ---------------------------------------------------------------- 장애 기간 */

    @Select("SELECT SEQ_CIVIL_OUTAGE.NEXTVAL FROM DUAL")
    long nextOutageId();

    @Insert("INSERT INTO CIVIL_OUTAGE (OUTAGE_ID, STARTED_AT, ENDED_AT, CAUSE, AFFECTED, CREATED_AT, CREATED_BY, CREATED_NAME) "
            + "VALUES (#{id}, #{from}, #{to}, #{cause}, #{affected}, #{at}, #{by}, #{byName})")
    int insertOutage(@Param("id") long id, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("cause") String cause,
                     @Param("affected") int affected, @Param("at") LocalDateTime at, @Param("by") String by, @Param("byName") String byName);

    @Select("SELECT OUTAGE_ID AS \"id\", STARTED_AT AS \"from\", ENDED_AT AS \"to\", CAUSE AS \"cause\", AFFECTED AS \"affected\", "
            + "CREATED_AT AS \"at\", CREATED_NAME AS \"byName\" FROM CIVIL_OUTAGE ORDER BY STARTED_AT DESC")
    List<Map<String, Object>> outages();

    @Select("SELECT COUNT(*) FROM CIVIL_OUTAGE WHERE STARTED_AT < #{to} AND ENDED_AT > #{from}")
    int overlapping(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** 장애 동안 처리 중이던 민원 (접수가 장애 끝 전, 처리기한이 장애 시작 뒤) */
    @Select("SELECT COMPLAINT_ID AS \"id\", RECEIVED_AT AS \"receivedAt\", DEADLINE_AT AS \"deadlineAt\" FROM CIVIL_COMPLAINT "
            + "WHERE STATUS <> 'DONE' AND DEADLINE_AT IS NOT NULL AND RECEIVED_AT < #{to} AND DEADLINE_AT > #{from}")
    List<Map<String, Object>> affected(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
