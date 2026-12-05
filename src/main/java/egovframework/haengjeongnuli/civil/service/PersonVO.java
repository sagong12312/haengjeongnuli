package egovframework.haengjeongnuli.civil.service;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 가상 행정등록부의 한 사람 (출생신고·이관으로 등록). 세대는 세대주의 PERSON_ID(HOUSEHOLD_ID)로 묶는다 */
public class PersonVO {
    private Long personId;
    private String regNo;
    private String name;
    private String nameHanja;
    private String sex;
    private LocalDate birthDate;
    private String birthPlace;
    private String bon;
    private String basePlace;
    private String address;
    private Long householdId;
    private String relation;
    private Long fatherId;
    private Long motherId;
    private Long spouseId;
    private String regReason;
    private String fromOrg;
    private LocalDate reportDate;
    private String reporter;
    private String status;
    private LocalDate deathDate;
    private String registeredBy;
    private LocalDateTime registeredAt;
    /** 기타 행정 참고 사항 (병역·장애 등). 기본등록표의 같은 이름 칸에 그대로 적는다 */
    private String remark;
    public String getRemark() { return remark; }
    public void setRemark(String v) { this.remark = v; }

    public String getSexLabel() { return "M".equals(sex) ? "남" : "F".equals(sex) ? "여" : ""; }
    /** 홍길동(洪吉洞) */
    public String getFullName() { return nameHanja == null || nameHanja.isBlank() ? name : name + "(" + nameHanja + ")"; }
    public boolean isHead() { return personId != null && personId.equals(householdId); }
    public boolean isDead() { return "DEAD".equals(status); }
    public String getStatusLabel() { return isDead() ? "사망" : "거주자"; }

    public Long getPersonId() { return personId; }
    public void setPersonId(Long v) { personId = v; }
    public String getRegNo() { return regNo; }
    public void setRegNo(String v) { regNo = v; }
    public String getName() { return name; }
    public void setName(String v) { name = v; }
    public String getNameHanja() { return nameHanja; }
    public void setNameHanja(String v) { nameHanja = v; }
    public String getSex() { return sex; }
    public void setSex(String v) { sex = v; }
    public LocalDate getBirthDate() { return birthDate; }
    public void setBirthDate(LocalDate v) { birthDate = v; }
    public String getBirthPlace() { return birthPlace; }
    public void setBirthPlace(String v) { birthPlace = v; }
    public String getBon() { return bon; }
    public void setBon(String v) { bon = v; }
    public String getBasePlace() { return basePlace; }
    public void setBasePlace(String v) { basePlace = v; }
    public String getAddress() { return address; }
    public void setAddress(String v) { address = v; }
    public Long getHouseholdId() { return householdId; }
    public void setHouseholdId(Long v) { householdId = v; }
    public String getRelation() { return relation; }
    public void setRelation(String v) { relation = v; }
    public Long getFatherId() { return fatherId; }
    public void setFatherId(Long v) { fatherId = v; }
    public Long getMotherId() { return motherId; }
    public void setMotherId(Long v) { motherId = v; }
    public Long getSpouseId() { return spouseId; }
    public void setSpouseId(Long v) { spouseId = v; }
    public String getRegReason() { return regReason; }
    public void setRegReason(String v) { regReason = v; }
    public String getFromOrg() { return fromOrg; }
    public void setFromOrg(String v) { fromOrg = v; }
    public LocalDate getReportDate() { return reportDate; }
    public void setReportDate(LocalDate v) { reportDate = v; }
    public String getReporter() { return reporter; }
    public void setReporter(String v) { reporter = v; }
    public String getStatus() { return status; }
    public void setStatus(String v) { status = v; }
    public LocalDate getDeathDate() { return deathDate; }
    public void setDeathDate(LocalDate v) { deathDate = v; }
    public String getRegisteredBy() { return registeredBy; }
    public void setRegisteredBy(String v) { registeredBy = v; }
    public LocalDateTime getRegisteredAt() { return registeredAt; }
    public void setRegisteredAt(LocalDateTime v) { registeredAt = v; }
}
