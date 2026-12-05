package egovframework.haengjeongnuli.civil.service;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 행정등록부 변동 이력 (출생등록·이관·전입·혼인·사망). 주소가 있는 줄이 초본의 주소 변동 내역이 된다 */
public class PersonHistVO {
    private Long histId;
    private Long personId;
    private String event;
    private String address;
    private LocalDate eventDate;
    private LocalDate reportDate;
    private String headName;
    private String relation;
    private String detail;
    private String recordedBy;
    private LocalDateTime recordedAt;

    public Long getHistId() { return histId; }
    public void setHistId(Long v) { histId = v; }
    public Long getPersonId() { return personId; }
    public void setPersonId(Long v) { personId = v; }
    public String getEvent() { return event; }
    public void setEvent(String v) { event = v; }
    public String getAddress() { return address; }
    public void setAddress(String v) { address = v; }
    public LocalDate getEventDate() { return eventDate; }
    public void setEventDate(LocalDate v) { eventDate = v; }
    public LocalDate getReportDate() { return reportDate; }
    public void setReportDate(LocalDate v) { reportDate = v; }
    public String getHeadName() { return headName; }
    public void setHeadName(String v) { headName = v; }
    public String getRelation() { return relation; }
    public void setRelation(String v) { relation = v; }
    public String getDetail() { return detail; }
    public void setDetail(String v) { detail = v; }
    public String getRecordedBy() { return recordedBy; }
    public void setRecordedBy(String v) { recordedBy = v; }
    public LocalDateTime getRecordedAt() { return recordedAt; }
    public void setRecordedAt(LocalDateTime v) { recordedAt = v; }
}
