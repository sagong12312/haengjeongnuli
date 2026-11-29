package egovframework.haengjeongnuli.mail;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 우편·택배 발송 대장 */
@Mapper
public interface MailSendMapper {

    String COLS = "SEND_ID AS \"id\", REQUESTED_AT AS \"requestedAt\", REQ_BY AS \"reqBy\", REQ_NAME AS \"reqName\", REQ_DEPT AS \"reqDept\", "
            + "KIND AS \"kind\", CARRIER AS \"carrier\", TO_NAME AS \"toName\", TO_ZIP AS \"toZip\", TO_ADDR AS \"toAddr\", TO_ADDR2 AS \"toAddr2\", "
            + "TO_TEL AS \"toTel\", CONTENTS AS \"contents\", DOC_NO AS \"docNo\", QTY AS \"qty\", STATUS AS \"status\", TRACKING_NO AS \"trackingNo\", "
            + "SENT_AT AS \"sentAt\", SENT_BY AS \"sentBy\", FEE AS \"fee\", CHARGE_STATUS AS \"chargeStatus\", CHARGE_NOTE AS \"chargeNote\", "
            + "SETTLED_AT AS \"settledAt\", SETTLED_BY AS \"settledBy\", DONE_AT AS \"doneAt\", RETURN_REASON AS \"returnReason\", MEMO AS \"memo\", WEIGHT_G AS \"weightG\"";

    @Select("SELECT SEQ_MAIL_SEND.NEXTVAL FROM DUAL")
    long nextId();

    @Insert("INSERT INTO MAIL_SEND (SEND_ID, REQUESTED_AT, REQ_BY, REQ_NAME, REQ_DEPT, KIND, CARRIER, TO_NAME, TO_ZIP, TO_ADDR, TO_ADDR2, TO_TEL, "
            + "CONTENTS, DOC_NO, QTY, WEIGHT_G, STATUS, CHARGE_STATUS, MEMO) VALUES (#{id}, #{at}, #{by}, #{byName}, #{dept, jdbcType=VARCHAR}, #{kind}, "
            + "#{carrier, jdbcType=VARCHAR}, #{toName}, #{toZip, jdbcType=VARCHAR}, #{toAddr}, #{toAddr2, jdbcType=VARCHAR}, #{toTel, jdbcType=VARCHAR}, "
            + "#{contents, jdbcType=VARCHAR}, #{docNo, jdbcType=VARCHAR}, #{qty}, #{weightG, jdbcType=NUMERIC}, 'REQ', 'NONE', #{memo, jdbcType=VARCHAR})")
    int insert(@Param("id") long id, @Param("at") LocalDateTime at, @Param("by") String by, @Param("byName") String byName, @Param("dept") String dept,
               @Param("kind") String kind, @Param("carrier") String carrier, @Param("toName") String toName, @Param("toZip") String toZip,
               @Param("toAddr") String toAddr, @Param("toAddr2") String toAddr2, @Param("toTel") String toTel, @Param("contents") String contents,
               @Param("docNo") String docNo, @Param("qty") int qty, @Param("weightG") Integer weightG,
               @Param("memo") String memo);

    @Select("SELECT " + COLS + " FROM MAIL_SEND WHERE SEND_ID = #{id}")
    Map<String, Object> get(@Param("id") long id);

    @Select("<script>SELECT * FROM (SELECT " + COLS + " FROM MAIL_SEND WHERE 1 = 1 "
            + "<if test='status != null'>AND STATUS = #{status} </if>"
            + "<if test='mine != null'>AND REQ_BY = #{mine} </if>"
            + "<if test='q != null'>AND (TO_NAME LIKE #{q} ESCAPE '\\' OR TO_ADDR LIKE #{q} ESCAPE '\\' OR TRACKING_NO LIKE #{q} ESCAPE '\\' "
            + "OR REQ_DEPT LIKE #{q} ESCAPE '\\' OR REQ_NAME LIKE #{q} ESCAPE '\\' OR CONTENTS LIKE #{q} ESCAPE '\\' OR DOC_NO LIKE #{q} ESCAPE '\\') </if>"
            + "ORDER BY CASE STATUS WHEN 'REQ' THEN 0 WHEN 'SENT' THEN 1 ELSE 2 END, SEND_ID DESC) WHERE ROWNUM &lt;= 300</script>")
    List<Map<String, Object>> list(@Param("status") String status, @Param("mine") String mine, @Param("q") String q);

    @Select("<script>SELECT " + COLS + " FROM MAIL_SEND WHERE SEND_ID IN "
            + "<foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach> ORDER BY SEND_ID</script>")
    List<Map<String, Object>> byIds(@Param("ids") List<Long> ids);

    /** 받는 곳 주소록: 같은 부서가 보낸 적 있는 곳 (이름·주소가 같으면 하나만, 최근 순) */
    @Select("<script>SELECT * FROM (SELECT TO_NAME AS \"toName\", TO_ZIP AS \"toZip\", TO_ADDR AS \"toAddr\", TO_ADDR2 AS \"toAddr2\", TO_TEL AS \"toTel\", "
            + "MAX(SEND_ID) AS \"last\", COUNT(*) AS \"n\" FROM MAIL_SEND WHERE STATUS &lt;&gt; 'CANCELED' "
            + "<if test='dept != null'>AND REQ_DEPT = #{dept} </if><if test='dept == null'>AND REQ_BY = #{by} </if>"
            + "GROUP BY TO_NAME, TO_ZIP, TO_ADDR, TO_ADDR2, TO_TEL ORDER BY MAX(SEND_ID) DESC) WHERE ROWNUM &lt;= 50</script>")
    List<Map<String, Object>> addressBook(@Param("dept") String dept, @Param("by") String by);

    @Update("UPDATE MAIL_SEND SET STATUS = 'SENT', CARRIER = #{carrier, jdbcType=VARCHAR}, TRACKING_NO = #{trackingNo, jdbcType=VARCHAR}, "
            + "SENT_AT = #{at}, SENT_BY = #{by}, FEE = #{fee, jdbcType=NUMERIC}, CHARGE_STATUS = #{chargeStatus} WHERE SEND_ID = #{id} AND STATUS = 'REQ'")
    int send(@Param("id") long id, @Param("carrier") String carrier, @Param("trackingNo") String trackingNo, @Param("at") LocalDateTime at,
             @Param("by") String by, @Param("fee") Long fee, @Param("chargeStatus") String chargeStatus);

    @Update("UPDATE MAIL_SEND SET STATUS = #{to}, DONE_AT = #{at}, RETURN_REASON = #{reason, jdbcType=VARCHAR} WHERE SEND_ID = #{id} AND STATUS = #{from}")
    int move(@Param("id") long id, @Param("from") String from, @Param("to") String to, @Param("at") LocalDateTime at, @Param("reason") String reason);

    @Update("UPDATE MAIL_SEND SET CHARGE_STATUS = #{status}, CHARGE_NOTE = #{note, jdbcType=VARCHAR}, SETTLED_AT = #{at}, SETTLED_BY = #{by} "
            + "WHERE SEND_ID = #{id} AND CHARGE_STATUS = 'BILLED'")
    int setCharge(@Param("id") long id, @Param("status") String status, @Param("note") String note, @Param("at") LocalDateTime at, @Param("by") String by);

    /** 그 달 부서별 발송 요금 (발송한 날 기준) */
    @Select("SELECT COALESCE(REQ_DEPT, '(부서 없음)') AS \"dept\", COUNT(*) AS \"n\", "
            + "COALESCE(SUM(CASE WHEN CHARGE_STATUS = 'BILLED' THEN FEE ELSE 0 END), 0) AS \"billed\", "
            + "COALESCE(SUM(CASE WHEN CHARGE_STATUS = 'SETTLED' THEN FEE ELSE 0 END), 0) AS \"settled\", "
            + "COALESCE(SUM(CASE WHEN CHARGE_STATUS = 'WAIVED' THEN FEE ELSE 0 END), 0) AS \"waived\" "
            + "FROM MAIL_SEND WHERE CHARGE_STATUS <> 'NONE' AND SENT_AT >= #{from} AND SENT_AT < #{to} "
            + "GROUP BY COALESCE(REQ_DEPT, '(부서 없음)') ORDER BY 1")
    List<Map<String, Object>> chargeByDept(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Select("<script>SELECT " + COLS + " FROM MAIL_SEND WHERE CHARGE_STATUS &lt;&gt; 'NONE' AND SENT_AT &gt;= #{from} AND SENT_AT &lt; #{to} "
            + "<if test='dept != null'>AND COALESCE(REQ_DEPT, '(부서 없음)') = #{dept} </if>ORDER BY REQ_DEPT, SEND_ID</script>")
    List<Map<String, Object>> charges(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("dept") String dept);

    @Update("UPDATE MAIL_SEND SET CHARGE_STATUS = 'SETTLED', SETTLED_AT = #{at}, SETTLED_BY = #{by} WHERE CHARGE_STATUS = 'BILLED' "
            + "AND COALESCE(REQ_DEPT, '(부서 없음)') = #{dept} AND SENT_AT >= #{from} AND SENT_AT < #{to}")
    int settleDept(@Param("dept") String dept, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("at") LocalDateTime at,
                   @Param("by") String by);

    /** 그 달 발송 종류별 건수·요금 */
    @Select("SELECT KIND AS \"kind\", COUNT(*) AS \"n\", COALESCE(SUM(QTY), 0) AS \"qty\", COALESCE(SUM(FEE), 0) AS \"fee\" FROM MAIL_SEND "
            + "WHERE STATUS IN ('SENT', 'DONE', 'RETURNED') AND SENT_AT >= #{from} AND SENT_AT < #{to} GROUP BY KIND ORDER BY 2 DESC")
    List<Map<String, Object>> statsByKind(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Select("SELECT COUNT(*) FROM MAIL_SEND WHERE STATUS = 'REQ'")
    int countWaiting();
}
