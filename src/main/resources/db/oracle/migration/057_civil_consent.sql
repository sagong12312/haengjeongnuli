-- 민원 개인정보 동의 기록: 수집·이용(필수), 제3자 제공·민감정보(선택), 만 14세 미만 법정대리인 동의 (한 번만 실행)

CREATE TABLE CIVIL_CONSENT (
    COMPLAINT_ID     NUMBER(19)          NOT NULL,
    PRIVACY_YN       CHAR(1)             NOT NULL,
    THIRD_PARTY_YN   CHAR(1)             NOT NULL,
    SENSITIVE_YN     CHAR(1)             NOT NULL,
    SURVEY_YN        CHAR(1)             DEFAULT 'N' NOT NULL,
    MINOR_YN         CHAR(1)             NOT NULL,
    GUARDIAN_NAME    VARCHAR2(100 CHAR),
    GUARDIAN_PHONE   VARCHAR2(20 CHAR),
    NOTICE_VERSION   VARCHAR2(20 CHAR)   NOT NULL,
    CHANNEL          VARCHAR2(20 CHAR),
    CONSENTED_AT     TIMESTAMP           NOT NULL,
    CONSTRAINT PK_CIVIL_CONSENT PRIMARY KEY (COMPLAINT_ID)
);
