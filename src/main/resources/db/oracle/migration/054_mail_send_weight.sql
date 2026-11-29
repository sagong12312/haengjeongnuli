-- 우편·택배 발송: 무게(g) (준등기 200g 등 무게 제한 확인용) (한 번만 실행)

ALTER TABLE MAIL_SEND ADD (WEIGHT_G NUMBER(7));
