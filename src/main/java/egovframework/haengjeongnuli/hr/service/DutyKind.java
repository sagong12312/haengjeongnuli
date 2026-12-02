package egovframework.haengjeongnuli.hr.service;

/** 복무 신청 종류 (지방공무원 복무규정: 연가 제7조, 병가 제7조의5, 공가 제7조의6, 특별휴가 제7조의7 이하) */
public enum DutyKind {
    ANNUAL("연가", true),
    SICK("병가", true),
    OFFICIAL("공가", true),
    SPECIAL("특별휴가", true),
    /** 휴일·정규 근무시간 외 8시간 이상 근무로 인사 담당이 부여한 날만큼 쉬는 날 (인사혁신처 복무 예규) */
    SUBSTITUTE("대체휴무", true),
    /** 8세 이하 또는 초2 이하 자녀 돌봄: 하루 최대 2시간, 시간 단위 (복무규정 특별휴가) */
    CHILDCARE("육아시간", false),
    TRIP("출장", false),
    OVERTIME("시간외근무", false);

    private final String label;
    private final boolean leave;

    DutyKind(String label, boolean leave) {
        this.label = label;
        this.leave = leave;
    }

    public String getLabel() { return label; }

    /** 근무일 수로 세는 휴가인지 */
    public boolean isLeave() { return leave; }
}
