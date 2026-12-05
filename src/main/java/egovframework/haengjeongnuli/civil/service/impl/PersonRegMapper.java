package egovframework.haengjeongnuli.civil.service.impl;

import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import egovframework.haengjeongnuli.civil.service.PersonHistVO;
import egovframework.haengjeongnuli.civil.service.PersonVO;

@Mapper
public interface PersonRegMapper {

    String COLS = "PERSON_ID, REG_NO, NAME, NAME_HANJA, SEX, BIRTH_DATE, BIRTH_PLACE, BON, BASE_PLACE, ADDRESS, HOUSEHOLD_ID, RELATION, "
            + "FATHER_ID, MOTHER_ID, SPOUSE_ID, REG_REASON, FROM_ORG, REPORT_DATE, REPORTER, STATUS, DEATH_DATE, REGISTERED_BY, REGISTERED_AT, REMARK";

    @Select("SELECT SEQ_PERSON_REG.NEXTVAL FROM DUAL")
    long nextId();

    @Select("SELECT SEQ_PERSON_REG_HIST.NEXTVAL FROM DUAL")
    long nextHistId();

    @Insert("INSERT INTO PERSON_REG (" + COLS + ") VALUES (#{personId}, #{regNo}, #{name}, #{nameHanja}, #{sex}, #{birthDate}, "
            + "#{birthPlace}, #{bon}, #{basePlace}, #{address}, #{householdId}, #{relation}, #{fatherId}, #{motherId}, #{spouseId}, "
            + "#{regReason}, #{fromOrg}, #{reportDate}, #{reporter}, #{status}, #{deathDate}, #{registeredBy}, #{registeredAt}, #{remark})")
    void insert(PersonVO v);

    @Select("SELECT " + COLS + " FROM PERSON_REG WHERE PERSON_ID = #{id}")
    PersonVO selectById(long id);

    @Select("SELECT " + COLS + " FROM PERSON_REG WHERE REG_NO = #{regNo}")
    PersonVO selectByRegNo(String regNo);

    @Select("SELECT * FROM (SELECT " + COLS + " FROM PERSON_REG WHERE (#{q} IS NULL OR NAME LIKE '%' || #{q} || '%' OR REG_NO LIKE #{q} || '%') "
            + "ORDER BY REGISTERED_AT DESC, PERSON_ID DESC) WHERE ROWNUM <= 200")
    List<PersonVO> search(@Param("q") String q);

    @Select("SELECT " + COLS + " FROM PERSON_REG WHERE HOUSEHOLD_ID = #{hh} AND STATUS = 'ACTIVE' ORDER BY CASE WHEN PERSON_ID = HOUSEHOLD_ID THEN 0 ELSE 1 END, BIRTH_DATE, PERSON_ID")
    List<PersonVO> selectHousehold(long hh);

    @Select("SELECT " + COLS + " FROM PERSON_REG WHERE FATHER_ID = #{id} OR MOTHER_ID = #{id} ORDER BY BIRTH_DATE, PERSON_ID")
    List<PersonVO> selectChildren(long id);

    @Select("SELECT COUNT(*) FROM PERSON_REG")
    int count();

    @Update("UPDATE PERSON_REG SET ADDRESS = #{address}, HOUSEHOLD_ID = #{householdId}, RELATION = #{relation} WHERE PERSON_ID = #{personId}")
    void updateAddress(PersonVO v);

    @Update("UPDATE PERSON_REG SET SPOUSE_ID = #{spouseId} WHERE PERSON_ID = #{personId}")
    void updateSpouse(@Param("personId") long personId, @Param("spouseId") Long spouseId);

    @Update("UPDATE PERSON_REG SET REMARK = #{remark} WHERE PERSON_ID = #{id}")
    void updateRemark(@org.apache.ibatis.annotations.Param("id") long id, @org.apache.ibatis.annotations.Param("remark") String remark);

    @Update("UPDATE PERSON_REG SET STATUS = 'DEAD', DEATH_DATE = #{d} WHERE PERSON_ID = #{id}")
    void markDead(@Param("id") long id, @Param("d") java.time.LocalDate d);

    @Insert("INSERT INTO PERSON_REG_HIST (HIST_ID, PERSON_ID, EVENT, ADDRESS, EVENT_DATE, REPORT_DATE, HEAD_NAME, RELATION, DETAIL, RECORDED_BY, RECORDED_AT) "
            + "VALUES (#{histId}, #{personId}, #{event}, #{address}, #{eventDate}, #{reportDate}, #{headName}, #{relation}, #{detail}, #{recordedBy}, #{recordedAt})")
    void insertHist(PersonHistVO h);

    @Select("SELECT HIST_ID, PERSON_ID, EVENT, ADDRESS, EVENT_DATE, REPORT_DATE, HEAD_NAME, RELATION, DETAIL, RECORDED_BY, RECORDED_AT "
            + "FROM PERSON_REG_HIST WHERE PERSON_ID = #{id} ORDER BY EVENT_DATE, HIST_ID")
    List<PersonHistVO> selectHist(long id);
}
