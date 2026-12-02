package egovframework.haengjeongnuli.reg;

import static egovframework.haengjeongnuli.reg.RegCatalog.reg;

import egovframework.haengjeongnuli.reg.RegDef.Scope;

/**
 * 대장 추가분 3차 (80종): 인사·복무, 자치·민원, 복지·돌봄, 환경·안전, 경제·문화, 재정·회계, 정보·홍보.
 * RegCatalog 와 같은 규칙: "키|이름|종류|표시|선택지". 안내 문구는 요지만 적었다. 기관 규정·최신 법령을 확인할 것.
 */
final class ExtraRegisters {

    private ExtraRegisters() {}

    static void load() {
        String H = "인사·복무";
        reg("probation", H, "시보 임용 관리", Scope.ALL, "시보 공무원의 임용일·시보 기간 만료일과 근무성적 평가를 관리합니다 (시보 기간: 6급 이하 6개월, 5급 1년 — 지방공무원법 제28조).")
                .f("person|시보 공무원|T|rt").f("from|시보 임용일|D|rl").f("to|시보 끝나는 날|D|rld").f("mentor|지도 공무원|T|l").f("eval|근무성적·교육 평가|L|")
                .st("시보 중,정규 임용*,면직*");
        reg("transfer", H, "인사발령·전보 기록", Scope.ALL, "전보·승진·직무대리 등 인사발령 사항과 사무 인계인수 여부를 기록합니다.")
                .f("on|발령일|D|rl").f("person|대상자|T|rt").f("kind|구분|S|rl|전보,승진,직무대리,겸임,파견,복직,기타").f("from|전 부서|T|l").f("to|새 부서|T|l")
                .f("handover|인계인수|S|l|완료,진행 중").st("발령*");
        reg("dispatch", H, "파견 근무자 관리", Scope.ALL, "다른 기관으로 파견 나가거나 받은 직원의 파견 기간·복귀를 관리합니다.")
                .f("person|직원|T|rt").f("org|파견 기관|T|rl").f("dir|구분|S|rl|파견 나감,파견 받음").f("from|시작|D|r").f("to|끝|D|rld").f("memo|업무·비고|L|")
                .st("파견 중,복귀*");
        reg("retire", H, "퇴직 예정자·공로연수", Scope.ALL, "정년퇴직 예정자의 공로연수·퇴직 준비 교육·포상 추천을 관리합니다.")
                .f("person|직원|T|rt").f("retireOn|퇴직 예정일|D|rld").f("kind|구분|S|rl|정년,명예,의원").f("leave|공로연수 시작|D|").f("award|퇴직 포상|S||추천,해당 없음")
                .st("예정,공로연수 중,퇴직*");
        reg("discipline", H, "징계·불문경고 기록", Scope.ALL, "징계 처분과 말소 예정일을 기록합니다. 개인정보이므로 인사 담당만 다룹니다.")
                .f("on|처분일|D|rl").f("person|대상자|T|rtp").f("kind|처분|S|rl|견책,감봉,정직,강등,해임,파면,불문경고").f("reason|사유 요지|L|")
                .f("eraseOn|말소 예정일|D|ld").st("처분,말소*");
        reg("healthCheck", H, "직원 건강검진", Scope.ALL, "직원 일반·특수 건강검진 대상과 수검 여부를 관리합니다 (공가로 받음).")
                .f("person|직원|T|rt").f("year|대상 연도|N|rl").f("kind|구분|S|rl|일반,종합,특수,야간작업").f("dueOn|수검 기한|D|ld").f("doneOn|받은 날|D|")
                .st("대상,수검 완료*,미수검");
        reg("training", H, "상시학습·교육 이수", Scope.SELF, "직무·소양 교육, 사이버 교육 이수 시간을 기록해 연간 상시학습 목표를 관리합니다.")
                .f("on|이수일|D|rl").f("course|과정명|T|rt").f("org|교육기관|T|l").f("hours|이수 시간|N|rla").f("kind|구분|S|l|직무,소양,법정,리더십,외국어")
                .st("이수*,수강 중");
        reg("mentoring", H, "신규자 멘토링", Scope.ALL, "신규 임용자와 멘토를 짝지어 적응·업무 지도 활동을 기록합니다.")
                .f("newbie|신규 직원|T|rt").f("mentor|멘토|T|rl").f("from|시작|D|").f("to|끝|D|ld").f("log|활동 기록|L|").st("진행 중,완료*");
        reg("remote", H, "재택·원격근무 기록", Scope.DEPT, "재택·스마트워크센터 근무일과 업무 계획·실적을 기록합니다.")
                .f("on|근무일|D|rl").f("person|직원|T|rt").f("kind|구분|S|rl|재택,스마트워크센터,모바일").f("plan|업무 계획|L|r").f("result|실적|L|")
                .st("계획,실적 확인*");
        reg("staffIdea", H, "직원 제안", Scope.ALL, "업무 개선·예산 절감 직원 제안을 접수·심사해 채택 여부와 실시 결과를 관리합니다.")
                .f("on|접수일|D|rl").f("title|제안 제목|T|rt").f("by|제안자|T|l").f("content|내용|L|r").f("effect|기대 효과|T|")
                .st("접수,심사 중,채택*,불채택*,실시 완료*");
        reg("club", H, "직원 동호회 지원", Scope.ALL, "직원 동호회 등록과 활동비 지원·정산을 관리합니다.")
                .f("name|동호회|T|rt").f("leader|회장|T|l").f("members|회원 수|N|l").f("amount|지원액|N|la").f("memo|활동 내용|L|").st("등록,지원,정산 완료*");
        reg("property", H, "재산등록 의무자 관리", Scope.ALL, "재산등록 의무자의 신고 기한(정기·임용·퇴직)과 신고 여부를 관리합니다 (공직자윤리법).")
                .f("person|의무자|T|rtp").f("kind|신고|S|rl|정기,최초(임용),변동,퇴직").f("dueOn|신고 기한|D|rld").f("doneOn|신고한 날|D|").st("대상,신고 완료*");
        reg("welfarePoint", H, "맞춤형 복지 포인트 정산", Scope.SELF, "맞춤형 복지 포인트 사용 내역과 정산 청구를 기록합니다.")
                .f("on|사용일|D|rl").f("item|항목|S|rl|건강관리,자기계발,여가활동,가족친화,기타").f("place|사용처|T|t").f("amount|금액|N|rla").st("청구,정산 완료*");

        String C = "자치·민원";
        reg("callback", C, "전화 회신 약속", Scope.DEPT, "담당자가 자리에 없어 받은 전화를 회신할 약속을 기록하고 빠짐없이 회신합니다.")
                .f("on|받은 때|D|rld+1").f("caller|전화한 분|T|rtp").f("phone|연락처|P|p").f("topic|용건|T|l").f("to|회신할 담당|T|l").st("회신 대기,회신 완료*");
        reg("kiosk", C, "무인민원발급기 점검", Scope.ALL, "무인민원발급기 위치별 용지·토너 보충, 고장·수리 내역을 기록합니다.")
                .f("place|설치 위치|T|rt").f("on|점검일|D|rl").f("kind|구분|S|rl|정기 점검,용지·토너 보충,고장,수리").f("memo|내용|L|").st("정상*,조치 필요,수리 중");
        reg("visitService", C, "찾아가는 민원 서비스", Scope.DEPT, "거동이 불편한 주민을 찾아가 민원서류를 발급·접수한 내역입니다.")
                .f("on|방문일|D|rl").f("person|주민|T|rtp").f("addr|방문 주소|T|p").f("service|민원 사무|T|l").f("staff|방문 직원|T|").st("예약,방문 완료*");
        reg("residenceCheck", C, "주민등록 사실조사", Scope.DEPT, "거주 사실과 주민등록이 다른 경우 사실조사·최고·공고 절차를 관리합니다 (주민등록법 제20조).")
                .f("person|대상자|T|rtp").f("addr|등록 주소|T|p").f("start|조사 시작|D|rl").f("noticeOn|최고·공고 기한|D|ld").f("result|결과|S|l|거주 확인,직권 말소,거주불명 등록,재등록")
                .st("조사 중,최고·공고,처리 완료*");
        reg("addressPlate", C, "건물번호판 교부", Scope.DEPT, "도로명주소 건물번호판 신청·교부·재교부를 관리합니다.")
                .f("on|신청일|D|rl").f("addr|도로명주소|T|rt").f("owner|신청인|T|p").f("kind|구분|S|rl|신규,재교부,변경").f("doneOn|교부일|D|").st("신청,제작 중,교부*");
        reg("honorary", C, "명예공무원·명예동장 위촉", Scope.ALL, "명예 공무원(명예동장·명예통장 등) 위촉 기간과 활동을 관리합니다.")
                .f("person|위촉자|T|rtp").f("role|명예 직함|T|l").f("from|위촉일|D|r").f("to|임기 끝|D|ld").f("memo|활동|L|").st("활동 중,임기 만료*,해촉*");
        reg("disabledHelp", C, "장애인 민원 편의 지원", Scope.DEPT, "수어통역·대필·휠체어 등 장애인 민원인 편의 지원 요청과 제공 내역입니다.")
                .f("on|요청일|D|rl").f("person|민원인|T|rtp").f("kind|지원|S|rl|수어 통역,대필·대독,휠체어,안내 보조,기타").f("memo|내용|T|").st("요청,지원 완료*");
        reg("vote", C, "선거·투표소 준비", Scope.ALL, "투표소 시설 점검·물품 준비·종사원 배치를 관리합니다.")
                .f("place|투표소|T|rt").f("check|점검 항목|T|l").f("dueOn|준비 기한|D|ld").f("staff|종사원|T|").f("memo|비고|L|").st("준비 중,점검 완료*");
        reg("villageGrant", C, "마을공동체 지원사업", Scope.ALL, "마을공동체·주민 제안 사업의 선정·교부·정산을 관리합니다.")
                .f("name|사업명|T|rt").f("group|공동체|T|l").f("amount|지원액|N|la").f("dueOn|정산 기한|D|ld").f("result|성과|L|").st("선정,교부,정산 완료*");

        String W = "복지·돌봄";
        reg("homeHealth", W, "방문 건강관리 대상자", Scope.DEPT, "방문 간호사가 관리하는 건강 취약 대상자와 방문 기록입니다.")
                .f("person|대상자|T|rtp").f("risk|위험군|S|rl|집중,정기,자기역량").f("last|최근 방문|D|l").f("next|다음 방문|D|ld").f("memo|건강 상태|L|p").st("관리 중,종결*");
        reg("dementia", W, "치매 어르신 실종 예방", Scope.DEPT, "배회 감지기·인식표 보급과 지문 사전등록 안내를 기록합니다.")
                .f("person|어르신|T|rtp").f("guard|보호자 연락처|P|p").f("item|보급|S|rl|배회 감지기,배회 인식표,지문 사전등록 안내").f("on|보급일|D|l").st("보급*,회수*");
        reg("mealDelivery", W, "어르신 도시락·밑반찬 배달", Scope.DEPT, "결식 우려 어르신 도시락·밑반찬 배달 대상과 배달 기록입니다.")
                .f("person|대상자|T|rtp").f("addr|주소|T|p").f("days|배달 요일|T|l").f("from|시작|D|").f("memo|특이사항|L|").st("배달 중,중지*");
        reg("disabledParking", W, "장애인 전용주차 표지 발급", Scope.DEPT, "장애인 자동차 표지 발급·재발급·반납을 관리합니다.")
                .f("on|신청일|D|rl").f("person|신청인|T|rtp").f("car|차량 번호|T|lp").f("kind|구분|S|rl|본인 운전,보호자 운전,재발급,반납").st("신청,발급*,반납*");
        reg("multiChild", W, "다자녀 가정 우대 카드", Scope.DEPT, "다자녀 가정 우대 카드 신청·발급을 관리합니다.")
                .f("on|신청일|D|rl").f("person|신청인|T|rtp").f("children|자녀 수|N|l").f("doneOn|발급일|D|").st("신청,발급*");
        reg("veteran", W, "보훈 명예수당 신청", Scope.DEPT, "국가보훈대상자 보훈 명예수당 신청과 지급을 관리합니다.")
                .f("on|신청일|D|rl").f("person|대상자|T|rtp").f("kind|대상 구분|T|l").f("amount|월 지급액|N|l").f("bank|지급 계좌|T|p").st("신청,지급 중,중지*");
        reg("unclaimed", W, "무연고 사망자 장례", Scope.ALL, "연고자가 없거나 시신 인수를 거부한 사망자의 장례·안치를 처리합니다 (장사법 제12조).")
                .f("on|사망 확인일|D|rl").f("person|사망자|T|rtp").f("place|안치 장소|T|l").f("notice|연고자 공고|D|ld").f("memo|처리 내용|L|").st("공고 중,장례 완료*");
        reg("heatShelter", W, "무더위·한파 쉼터", Scope.ALL, "무더위쉼터·한파쉼터 지정과 운영 점검을 관리합니다.")
                .f("place|쉼터|T|rt").f("kind|구분|S|rl|무더위쉼터,한파쉼터,둘 다").f("capacity|수용 인원|N|l").f("check|최근 점검|D|l").f("memo|냉난방기 상태|T|")
                .st("운영 중,운영 중지*");
        reg("careGap", W, "돌봄 공백 긴급 돌봄", Scope.DEPT, "보호자 입원 등으로 돌봄 공백이 생긴 가구의 긴급 돌봄 연계 기록입니다.")
                .f("on|요청일|D|rl").f("person|대상자|T|rtp").f("kind|돌봄|S|rl|가사,식사,동행,단기 보호,기타").f("to|연계 기관|T|l").f("until|지원 끝|D|ld")
                .st("연계 중,종결*");
        reg("lonelyDeath", W, "고독사 위험군 관리", Scope.DEPT, "사회적 고립·고독사 위험 가구를 발굴해 안부 확인·서비스 연계를 기록합니다.")
                .f("person|대상자|T|rtp").f("risk|위험도|S|rl|높음,보통").f("contact|안부 확인 주기|T|l").f("next|다음 확인|D|ld").f("service|연계 서비스|L|").st("관리 중,종결*");
        reg("youthIndependent", W, "자립준비청년 지원", Scope.DEPT, "보호가 끝난 자립준비청년의 자립수당·주거·상담 지원을 기록합니다.")
                .f("person|청년|T|rtp").f("support|지원|S|rl|자립수당,주거,취업,상담,기타").f("from|지원 시작|D|").f("next|다음 상담|D|ld").st("지원 중,종결*");
        reg("childcareVoucher", W, "아이돌봄 서비스 신청", Scope.DEPT, "아이돌봄 서비스(시간제·영아종일제) 신청과 정부 지원 판정을 기록합니다.")
                .f("on|신청일|D|rl").f("person|신청인|T|rtp").f("kind|서비스|S|rl|시간제,영아종일제,질병감염").f("grade|지원 유형|T|l").st("신청,판정,이용 중,종결*");

        String E = "환경·안전";
        reg("noise", E, "생활소음 측정", Scope.DEPT, "공사장·사업장 생활소음 민원의 현장 측정값과 조치를 기록합니다.")
                .f("on|측정일|D|rl").f("place|장소|T|rt").f("db|측정값(dB)|N|l").f("limit|기준(dB)|N|").f("action|조치|S|l|기준 이내,개선 권고,과태료,공사 중지 명령").st("측정,조치 완료*");
        reg("odor", E, "악취 측정·관리", Scope.DEPT, "악취 민원 현장 확인, 시료 채취와 배출 사업장 조치를 기록합니다.")
                .f("on|확인일|D|rl").f("place|발생원|T|rt").f("sample|시료 채취|S|l|했음,안 함").f("result|결과|T|").f("action|조치|L|").st("확인,조치 완료*");
        reg("disinfection", E, "방역 소독 요청", Scope.DEPT, "모기·해충 방역 소독 요청과 실시 내역입니다.")
                .f("on|요청일|D|rld+3").f("place|장소|T|rt").f("kind|대상|S|rl|모기,바퀴벌레,쥐,진드기,기타").f("doneOn|소독일|D|").st("요청,소독 완료*");
        reg("strayCat", E, "길고양이 중성화", Scope.DEPT, "길고양이 중성화(TNR) 포획·수술·방사를 기록합니다.")
                .f("on|포획일|D|rl").f("place|포획 장소|T|rt").f("hospital|수술 병원|T|l").f("release|방사일|D|").st("포획,수술,방사*");
        reg("cleanHouse", E, "클린하우스·재활용 거점 관리", Scope.DEPT, "생활쓰레기 배출 거점(클린하우스·재활용 동네마당) 시설 점검과 청소를 기록합니다.")
                .f("place|거점|T|rt").f("on|점검일|D|rl").f("state|상태|S|rl|양호,넘침,파손,무단투기").f("action|조치|T|").st("양호*,조치 필요");
        reg("pineWilt", E, "소나무재선충병 방제", Scope.ALL, "소나무재선충병 감염목 조사·벌채·훈증과 예방 나무주사를 관리합니다.")
                .f("place|지역|T|rt").f("count|감염 의심목|N|l").f("method|방제|S|rl|벌채·훈증,파쇄,나무주사,예찰").f("doneOn|방제일|D|").st("예찰,방제 중,완료*");
        reg("sinkhole", E, "지반침하(싱크홀) 신고", Scope.ALL, "지반침하 의심 신고를 받아 통제·조사·복구를 기록합니다.")
                .f("on|신고일|D|rld+1").f("place|위치|T|rt").f("size|규모|T|l").f("control|통제|S|l|했음,안 함").f("action|복구|L|").st("신고,통제·조사,복구 완료*");
        reg("aed", E, "자동심장충격기 점검", Scope.ALL, "청사·공공시설 자동심장충격기(AED)의 배터리·패드 유효기간과 월 점검을 기록합니다.")
                .f("place|설치 장소|T|rt").f("on|점검일|D|rl").f("battery|배터리 유효기간|D|ld").f("pad|패드 유효기간|D|d").f("state|상태|S|l|정상,교체 필요").st("정상*,교체 필요");
        reg("fireSafety", E, "청사 소방시설 점검", Scope.ALL, "소화기·옥내소화전·스프링클러·비상구 등 청사 소방시설 점검을 기록합니다.")
                .f("on|점검일|D|rl").f("place|위치|T|rt").f("item|시설|S|rl|소화기,옥내소화전,스프링클러,비상구·유도등,화재감지기").f("state|결과|S|l|양호,불량").f("action|조치|T|")
                .st("양호*,조치 필요,조치 완료*");
        reg("drill", E, "비상대피 훈련", Scope.ALL, "청사·시설 비상대피·소방 훈련 실시와 개선 사항을 기록합니다.")
                .f("on|훈련일|D|rl").f("kind|훈련|S|rl|화재 대피,지진 대피,민방위,복합 재난").f("people|참여 인원|N|l").f("lesson|개선 사항|L|").st("계획,실시*");
        reg("cctvFault", E, "방범 CCTV 고장 신고", Scope.ALL, "방범·어린이보호 CCTV 고장 신고와 수리 내역입니다.")
                .f("on|신고일|D|rld+3").f("place|위치·번호|T|rt").f("fault|고장 내용|T|l").f("doneOn|수리일|D|").st("신고,수리 중,수리 완료*");
        reg("pumpStation", E, "빗물펌프장·배수시설 점검", Scope.ALL, "우기 전 빗물펌프장·수문·배수시설 가동 점검을 기록합니다.")
                .f("place|시설|T|rt").f("on|점검일|D|rl").f("state|결과|S|rl|정상,부분 이상,가동 불가").f("action|조치|L|").f("next|다음 점검|D|ld").st("정상*,조치 필요");
        reg("chemical", E, "화학물질 취급 사업장 점검", Scope.DEPT, "유해화학물질 취급 사업장 지도·점검 결과를 기록합니다.")
                .f("on|점검일|D|rl").f("biz|사업장|T|rt").f("result|결과|S|rl|적합,지적,고발").f("action|조치|L|").f("dueOn|개선 기한|D|ld").st("점검,개선 확인*");
        reg("icyRoad", E, "결빙 취약구간 관리", Scope.ALL, "결빙 취약 도로·보도 구간의 염화칼슘함·자동 염수분사 설비를 점검합니다.")
                .f("place|구간|T|rt").f("item|설비|S|rl|제설함,자동 염수분사,열선,기타").f("on|점검일|D|l").f("state|상태|S|l|양호,보충 필요,고장").st("양호*,조치 필요");

        String K = "경제·문화";
        reg("smallBizAid", K, "소상공인 지원 신청", Scope.ALL, "소상공인 경영 안정·시설 개선 지원 신청과 지급을 관리합니다.")
                .f("on|신청일|D|rl").f("biz|사업장|T|rt").f("kind|지원|S|rl|경영 안정,시설 개선,이자 지원,컨설팅").f("amount|지원액|N|la").st("신청,심사,지급*,제외*");
        reg("market", K, "전통시장 시설 개선", Scope.ALL, "전통시장 아케이드·주차장·화재 알림 등 시설 개선 사업을 관리합니다.")
                .f("market|시장|T|rt").f("work|사업|T|l").f("amount|사업비|N|la").f("from|착공|D|").f("to|준공 예정|D|ld").st("계획,공사 중,준공*");
        reg("localCurrency", K, "지역화폐 가맹점 관리", Scope.DEPT, "지역사랑상품권 가맹점 등록·취소와 부정 유통 점검을 기록합니다.")
                .f("biz|가맹점|T|rt").f("on|등록일|D|rl").f("kind|구분|S|rl|등록,변경,취소,부정 유통 점검").f("memo|내용|L|").st("등록*,취소*,점검 중");
        reg("festival", K, "지역축제 안전관리", Scope.ALL, "지역축제 안전관리계획 수립·심의와 현장 점검을 관리합니다.")
                .f("name|축제|T|rt").f("from|시작|D|rl").f("to|끝|D|l").f("crowd|예상 인원|N|l").f("planOn|안전계획 심의|D|d").f("memo|점검 결과|L|")
                .st("계획,심의 완료,개최*");
        reg("heritage", K, "문화유산 순찰", Scope.ALL, "지정 문화유산 순찰과 훼손·위험 요소 발견·조치를 기록합니다.")
                .f("site|문화유산|T|rt").f("on|순찰일|D|rl").f("state|상태|S|rl|이상 없음,훼손,위험 요소").f("action|조치|L|").st("이상 없음*,조치 필요,조치 완료*");
        reg("tourCenter", K, "관광안내소 운영 일지", Scope.DEPT, "관광안내소 방문객 수·문의 내용·외국어 안내를 기록합니다.")
                .f("on|날짜|D|rl").f("center|안내소|T|rt").f("visitors|방문객|N|la").f("foreign|외국인|N|l").f("memo|주요 문의|L|").st("기록*");
        reg("busking", K, "거리공연 신청", Scope.DEPT, "공공장소 거리공연 장소 사용 신청과 승인을 관리합니다.")
                .f("on|공연일|D|rl").f("place|장소|T|rt").f("team|공연팀|T|l").f("phone|연락처|P|p").f("time|시간|T|").st("신청,승인*,불허*");
        reg("bookDonation", K, "도서 기증 접수", Scope.DEPT, "도서관 도서 기증 접수와 소장·재기증·폐기 처리입니다.")
                .f("on|접수일|D|rl").f("donor|기증자|T|rtp").f("count|권 수|N|la").f("result|처리|S|l|소장,재기증,폐기").st("접수,처리 완료*");
        reg("sportsClub", K, "생활체육 동호회 등록", Scope.DEPT, "생활체육 동호회 등록과 공공체육시설 우선 이용 배정을 관리합니다.")
                .f("name|동호회|T|rt").f("sport|종목|T|l").f("members|회원 수|N|l").f("leader|대표|T|p").st("등록*,해지*");
        reg("jobFair", K, "채용박람회·일자리 매칭", Scope.ALL, "채용박람회 참여 기업과 구직자 매칭·채용 결과를 기록합니다.")
                .f("on|행사일|D|rl").f("company|기업|T|rt").f("jobs|모집 인원|N|l").f("hired|채용|N|la").st("모집,매칭,결과 확인*");
        reg("farmSupport", K, "농업인 지원사업", Scope.ALL, "농기계·시설·종자 등 농업인 보조사업 신청·선정·정산을 관리합니다.")
                .f("on|신청일|D|rl").f("farmer|농업인|T|rtp").f("item|사업|T|l").f("amount|보조금|N|la").f("dueOn|정산 기한|D|d").st("신청,선정,정산 완료*,제외*");

        String F = "재정·회계";
        reg("pettyCash", F, "일상경비 출납", Scope.DEPT, "일상경비 교부·지출·정산 내역을 기록합니다.")
                .f("on|날짜|D|rl").f("kind|구분|S|rl|교부,지출,반납").f("item|내용|T|rt").f("amount|금액|N|rla").f("receipt|증빙|S|l|있음,없음").st("기록,정산 완료*");
        reg("budgetMove", F, "예산 전용·이용 신청", Scope.ALL, "예산 전용·이용 사유와 금액, 승인 여부를 관리합니다.")
                .f("on|신청일|D|rl").f("from|감액 과목|T|rl").f("to|증액 과목|T|rt").f("amount|금액|N|rla").f("reason|사유|L|r").st("신청,승인*,반려*");
        reg("disposal", F, "불용품 처분", Scope.ALL, "불용 결정된 물품의 매각·양여·폐기 처분을 기록합니다.")
                .f("on|불용 결정일|D|rl").f("item|물품|T|rt").f("count|수량|N|l").f("way|처분|S|rl|매각,양여,폐기,재활용").f("amount|매각 대금|N|a").st("결정,처분 완료*");
        reg("lease", F, "임차 계약 관리", Scope.ALL, "사무실·장비·차량 임차 계약 기간과 갱신을 관리합니다.")
                .f("item|임차 대상|T|rt").f("vendor|임대인|T|l").f("monthly|월 임차료|N|la").f("from|계약 시작|D|").f("to|계약 끝|D|ld").st("계약 중,갱신,종료*");
        reg("utility", F, "공공요금 납부", Scope.ALL, "청사·시설 전기·수도·가스·통신 요금 고지와 납부를 기록합니다.")
                .f("month|해당 월|T|rl").f("kind|요금|S|rl|전기,수도,가스,통신,기타").f("place|시설|T|t").f("amount|금액|N|rla").f("dueOn|납기|D|ld").st("고지,납부 완료*");
        reg("fuel", F, "관용차 유류 사용", Scope.DEPT, "관용차 주유 일자·주유량·금액과 주행거리를 기록합니다.")
                .f("on|주유일|D|rl").f("car|차량|T|rt").f("liter|주유량(L)|N|l").f("amount|금액|N|la").f("km|주행거리|N|").st("기록*");
        reg("liability", F, "영조물 배상 처리", Scope.ALL, "도로·시설물 하자로 생긴 주민 피해의 영조물 배상보험 접수·지급을 관리합니다.")
                .f("on|접수일|D|rl").f("person|청구인|T|rtp").f("place|사고 장소|T|l").f("damage|피해 내용|L|").f("amount|지급액|N|a").st("접수,조사,지급*,부지급*");
        reg("auditPrep", F, "결산·감사 자료 제출", Scope.ALL, "결산 검사·외부 감사 요구 자료의 담당과 제출 기한을 관리합니다.")
                .f("item|요구 자료|T|rt").f("org|요구 기관|T|l").f("owner|담당|T|l").f("dueOn|제출 기한|D|rld").st("작성 중,제출*");
        reg("donationCheck", F, "기부금품 모집 등록", Scope.ALL, "기부금품 모집 등록 신청과 사용 결과 보고를 관리합니다 (기부금품법).")
                .f("on|신청일|D|rl").f("org|모집자|T|rt").f("goal|목표액|N|l").f("from|모집 시작|D|").f("to|모집 끝|D|ld").st("등록,모집 중,결과 보고*");
        reg("taxRefund", F, "지방세 환급금 안내", Scope.DEPT, "지방세 과오납 환급금 발생과 환급 안내·지급을 기록합니다.")
                .f("on|발생일|D|rl").f("person|납세자|T|rtp").f("tax|세목|T|l").f("amount|환급액|N|la").f("doneOn|지급일|D|").st("안내,지급*,시효 소멸*");

        String I = "정보·홍보";
        reg("openData", I, "공공데이터 개방 목록", Scope.ALL, "개방 대상 공공데이터의 형식·갱신 주기와 포털 등록을 관리합니다.")
                .f("name|데이터|T|rt").f("format|형식|S|rl|CSV,JSON,XML,API,기타").f("cycle|갱신 주기|S|l|수시,월,분기,연").f("next|다음 갱신|D|ld").st("개방*,준비 중");
        reg("webAccess", I, "웹 접근성 점검", Scope.ALL, "홈페이지·모바일 앱의 웹 접근성 점검과 개선 사항을 기록합니다.")
                .f("on|점검일|D|rl").f("site|대상|T|rt").f("score|점수|N|l").f("issues|개선 사항|L|").f("dueOn|개선 기한|D|ld").st("점검,개선 완료*");
        reg("bulkSms", I, "대량 문자 발송 기록", Scope.ALL, "주민 대상 안내 문자의 발송 목적·건수·승인을 기록합니다 (수신 동의 확인).")
                .f("on|발송일|D|rl").f("purpose|목적|T|rt").f("count|발송 건수|N|la").f("approved|승인자|T|l").st("승인,발송 완료*");
        reg("sns", I, "SNS 게시물 관리", Scope.ALL, "기관 SNS 게시 계획과 게시물·댓글 대응을 기록합니다.")
                .f("on|게시일|D|rl").f("channel|채널|S|rl|블로그,인스타그램,유튜브,페이스북,엑스,기타").f("title|제목|T|rt").f("reach|도달·조회|N|l").st("계획,게시*");
        reg("newsClip", I, "언론 보도 모니터링", Scope.ALL, "기관 관련 언론 보도와 해명·정정 대응을 기록합니다.")
                .f("on|보도일|D|rl").f("media|매체|T|l").f("title|제목|T|rt").f("tone|성격|S|l|긍정,중립,부정").f("action|대응|L|").st("확인,대응 완료*");
        reg("photo", I, "사진·영상 자료 관리", Scope.ALL, "행사 사진·영상 자료의 촬영 정보와 초상권 동의 여부를 기록합니다.")
                .f("on|촬영일|D|rl").f("event|행사|T|rt").f("by|촬영자|T|l").f("consent|초상권 동의|S|l|받음,해당 없음,미확인").f("place|보관 위치|T|").st("보관*,폐기*");
        reg("sysChange", I, "정보시스템 변경 관리", Scope.ALL, "정보시스템 변경 요청·검토·반영과 되돌림 계획을 기록합니다.")
                .f("on|요청일|D|rl").f("system|시스템|T|rl").f("title|변경 내용|T|rt").f("risk|영향도|S|l|낮음,보통,높음").f("rollback|되돌림 계획|L|").st("요청,검토,반영*,반려*");
        reg("backup", I, "자료 백업 점검", Scope.ALL, "업무 자료·시스템 백업 실시와 복구 시험 결과를 기록합니다.")
                .f("on|점검일|D|rl").f("target|대상|T|rt").f("kind|구분|S|rl|전체,증분,복구 시험").f("result|결과|S|l|성공,실패").f("next|다음 점검|D|ld").st("성공*,조치 필요");
        reg("account", I, "업무 계정 관리 (외부 사이트)", Scope.DEPT, "부서가 쓰는 외부 업무 사이트 계정의 담당자와 비밀번호 변경 주기를 관리합니다 (비밀번호는 적지 않음).")
                .f("site|사이트|T|rt").f("owner|담당|T|l").f("changed|비밀번호 바꾼 날|D|l").f("next|다음 변경|D|ld").st("사용 중,폐기*");
        reg("eduMaterial", I, "주민 홍보물 제작", Scope.ALL, "홍보물 제작 의뢰·감수·배포를 관리합니다 (쉬운 말·외국어판 여부).")
                .f("name|홍보물|T|rt").f("kind|형태|S|rl|리플릿,포스터,현수막,영상,카드뉴스").f("count|수량|N|l").f("dueOn|배포 기한|D|ld").st("제작,감수,배포*");
        reg("aiUse", I, "AI 활용 업무 기록", Scope.DEPT, "생성형 AI로 만든 초안·번역·요약을 업무에 쓴 내역과 검토자를 기록합니다 (개인정보·비공개 정보 입력 금지).")
                .f("on|날짜|D|rl").f("task|업무|T|rt").f("tool|도구|T|l").f("checked|검토자|T|l").f("memo|검토 내용|L|").st("검토 완료*,수정 필요");
    }
}
