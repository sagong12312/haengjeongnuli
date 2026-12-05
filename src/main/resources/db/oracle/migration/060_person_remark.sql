-- 행정등록부: 기타 행정 참고 사항(병역·장애 등). 기본등록표의 같은 이름 칸에 그대로 나온다 (한 번만 실행)

ALTER TABLE PERSON_REG ADD (REMARK VARCHAR2(500 CHAR));
