package egovframework.haengjeongnuli.mail;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 우편·택배 수령과 부과 */
@Mapper
public interface MailMapper {

    String COLS = "MAIL_ID AS \"id\", RECEIVED_AT AS \"receivedAt\", KIND AS \"kind\", CARRIER AS \"carrier\", TRACKING_NO AS \"trackingNo\", "
            + "SENDER AS \"sender\", RECIPIENT_ID AS \"recipientId\", RECIPIENT_NAME AS \"recipientName\", RECIPIENT_DEPT AS \"recipientDept\", "
            + "STORE_PLACE AS \"storePlace\", STATUS AS \"status\", PICKED_AT AS \"pickedAt\", PICKED_BY AS \"pickedBy\", CHARGE_KIND AS \"chargeKind\", "
            + "CHARGE_AMOUNT AS \"chargeAmount\", CHARGE_STATUS AS \"chargeStatus\", CHARGE_NOTE AS \"chargeNote\", SETTLED_AT AS \"settledAt\", "
            + "SETTLED_BY AS \"settledBy\", MEMO AS \"memo\", CREATED_BY AS \"createdBy\", CREATED_NAME AS \"createdName\"";

    @Select("SELECT SEQ_MAIL.NEXTVAL FROM DUAL")
    long nextId();

    @Insert("INSERT INTO MAIL_ITEM (MAIL_ID, RECEIVED_AT, KIND, CARRIER, TRACKING_NO, SENDER, RECIPIENT_ID, RECIPIENT_NAME, RECIPIENT_DEPT, STORE_PLACE, "
            + "STATUS, CHARGE_KIND, CHARGE_AMOUNT, CHARGE_STATUS, MEMO, CREATED_BY, CREATED_NAME) VALUES (#{id}, #{at}, #{kind}, #{carrier, jdbcType=VARCHAR}, "
            + "#{trackingNo, jdbcType=VARCHAR}, #{sender, jdbcType=VARCHAR}, #{recipientId, jdbcType=VARCHAR}, #{recipientName}, #{recipientDept, jdbcType=VARCHAR}, "
            + "#{storePlace, jdbcType=VARCHAR}, 'WAIT', #{chargeKind, jdbcType=VARCHAR}, #{chargeAmount, jdbcType=NUMERIC}, #{chargeStatus}, #{memo, jdbcType=VARCHAR}, "
            + "#{by}, #{byName})")
    int insert(@Param("id") long id, @Param("at") LocalDateTime at, @Param("kind") String kind, @Param("carrier") String carrier,
               @Param("trackingNo") String trackingNo, @Param("sender") String sender, @Param("recipientId") String recipientId,
               @Param("recipientName") String recipientName, @Param("recipientDept") String recipientDept, @Param("storePlace") String storePlace,
               @Param("chargeKind") String chargeKind, @Param("chargeAmount") Long chargeAmount, @Param("chargeStatus") String chargeStatus,
               @Param("memo") String memo, @Param("by") String by, @Param("byName") String byName);

    @Select("SELECT " + COLS + " FROM MAIL_ITEM WHERE MAIL_ID = #{id}")
    Map<String, Object> get(@Param("id") long id);

    String WHERE = "WHERE 1 = 1 "
            + "<if test='status != null'>AND STATUS = #{status} </if>"
            + "<if test='mine != null'>AND RECIPIENT_ID = #{mine} </if>"
            + "<if test='q != null'>AND (SENDER LIKE #{q} ESCAPE '\\' OR RECIPIENT_NAME LIKE #{q} ESCAPE '\\' OR TRACKING_NO LIKE #{q} ESCAPE '\\' "
            + "OR RECIPIENT_DEPT LIKE #{q} ESCAPE '\\') </if>";

    @Select("<script>SELECT * FROM (SELECT " + COLS + " FROM MAIL_ITEM " + WHERE
            + "ORDER BY CASE WHEN STATUS = 'WAIT' THEN 0 ELSE 1 END, MAIL_ID DESC) WHERE ROWNUM &lt;= 300</script>")
    List<Map<String, Object>> list(@Param("status") String status, @Param("mine") String mine, @Param("q") String q);

    @Update("UPDATE MAIL_ITEM SET STATUS = #{status}, PICKED_AT = #{at}, PICKED_BY = #{by} WHERE MAIL_ID = #{id} AND STATUS = 'WAIT'")
    int close(@Param("id") long id, @Param("status") String status, @Param("at") LocalDateTime at, @Param("by") String by);

    @Update("UPDATE MAIL_ITEM SET CHARGE_STATUS = #{status}, CHARGE_NOTE = #{note, jdbcType=VARCHAR}, SETTLED_AT = #{at}, SETTLED_BY = #{by} "
            + "WHERE MAIL_ID = #{id} AND CHARGE_STATUS = 'BILLED'")
    int setCharge(@Param("id") long id, @Param("status") String status, @Param("note") String note, @Param("at") LocalDateTime at, @Param("by") String by);

    /** 그 달 부서별 부과 합계 (부과·정산·면제 나눠서) */
    @Select("SELECT COALESCE(RECIPIENT_DEPT, '(부서 없음)') AS \"dept\", COUNT(*) AS \"n\", "
            + "COALESCE(SUM(CASE WHEN CHARGE_STATUS = 'BILLED' THEN CHARGE_AMOUNT ELSE 0 END), 0) AS \"billed\", "
            + "COALESCE(SUM(CASE WHEN CHARGE_STATUS = 'SETTLED' THEN CHARGE_AMOUNT ELSE 0 END), 0) AS \"settled\", "
            + "COALESCE(SUM(CASE WHEN CHARGE_STATUS = 'WAIVED' THEN CHARGE_AMOUNT ELSE 0 END), 0) AS \"waived\" "
            + "FROM MAIL_ITEM WHERE CHARGE_STATUS <> 'NONE' AND RECEIVED_AT >= #{from} AND RECEIVED_AT < #{to} "
            + "GROUP BY COALESCE(RECIPIENT_DEPT, '(부서 없음)') ORDER BY 1")
    List<Map<String, Object>> chargeByDept(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Select("<script>SELECT " + COLS + " FROM MAIL_ITEM WHERE CHARGE_STATUS &lt;&gt; 'NONE' AND RECEIVED_AT &gt;= #{from} AND RECEIVED_AT &lt; #{to} "
            + "<if test='dept != null'>AND COALESCE(RECIPIENT_DEPT, '(부서 없음)') = #{dept} </if>ORDER BY RECIPIENT_DEPT, MAIL_ID</script>")
    List<Map<String, Object>> charges(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("dept") String dept);

    @Update("UPDATE MAIL_ITEM SET CHARGE_STATUS = 'SETTLED', SETTLED_AT = #{at}, SETTLED_BY = #{by} WHERE CHARGE_STATUS = 'BILLED' "
            + "AND COALESCE(RECIPIENT_DEPT, '(부서 없음)') = #{dept} AND RECEIVED_AT >= #{from} AND RECEIVED_AT < #{to}")
    int settleDept(@Param("dept") String dept, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("at") LocalDateTime at,
                   @Param("by") String by);

    /** 찾아가지 않은 우편물 (받는 사람별 아침 알림) */
    @Select("SELECT RECIPIENT_ID AS \"to\", COUNT(*) AS \"n\" FROM MAIL_ITEM WHERE STATUS = 'WAIT' AND RECIPIENT_ID IS NOT NULL GROUP BY RECIPIENT_ID")
    List<Map<String, Object>> waitingByRecipient();
}
