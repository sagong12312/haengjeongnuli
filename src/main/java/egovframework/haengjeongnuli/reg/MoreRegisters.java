package egovframework.haengjeongnuli.reg;

import static egovframework.haengjeongnuli.reg.RegCatalog.reg;

import egovframework.haengjeongnuli.reg.RegDef.Scope;

/**
 * 대장 추가분 (60종). RegCatalog 와 같은 규칙: "키|이름|종류|표시|선택지".
 * 법령 안내는 요지만 적었다. 기관 규정·최신 법령을 확인할 것.
 */
final class MoreRegisters {

    private MoreRegisters() {}

    static void load() {
        String G1 = "청렴·감사";
        reg("solicit", G1, "부정청탁 신고", Scope.SELF, "부정청탁을 받으면 거절 의사를 분명히 밝히고, 다시 받으면 소속 기관장에게 신고합니다 (청탁금지법 제7조).")
                .f("on|받은 날|D|rl").f("party|청탁한 사람|T|rp").f("duty|관련 직무|T|rt").f("content|청탁 내용|L|r").f("refused|거절 의사 표시|S|rl|했음,못함")
                .st("신고,확인 중,조치 완료*");
        reg("retiree", G1, "퇴직자 사적 접촉 신고", Scope.SELF, "직무관련자인 퇴직 공직자(퇴직 2년 이내)와 골프·여행 등 사적으로 접촉하면 신고합니다 (이해충돌방지법 제15조).")
                .f("on|접촉한 날|D|rl").f("person|퇴직자|T|rtp").f("kind|접촉 유형|S|rl|골프,경기·오락,여행,기타").f("memo|내용|L|").st("신고,확인*");
        reg("conduct", G1, "행동강령 위반 신고", Scope.SELF, "공무원 행동강령 위반 사실을 신고·상담합니다. 신고자 신분은 보호됩니다.")
                .f("on|신고일|D|rl").f("subject|위반 요지|T|rt").f("target|대상자|T|p").f("dueOn|처리 기한|D|d").f("result|처리 결과|L|").st("접수,조사 중,종결*");
        reg("selfAudit", G1, "자체감사 계획·결과", Scope.ALL, "기관 자체감사의 대상·기간·결과와 처분 요구를 관리합니다.")
                .f("name|감사명|T|rt").f("target|대상 부서|T|l").f("from|시작|D|").f("to|끝|D|ld").f("findings|지적 건수|N|l").f("memo|주요 결과|L|")
                .st("계획,실시 중,결과 처리,종결*");

        String G2 = "개인정보·보안";
        reg("privacyRequest", G2, "개인정보 열람·정정·삭제 요구", Scope.DEPT, "정보주체가 열람을 요구하면 10일 안에 열람하게 하고, 정정·삭제 요구도 지체 없이 처리합니다 (개인정보 보호법 제35조·제36조).")
                .f("on|요구 받은 날|D|rld+10").f("person|정보주체|T|rtp").f("kind|요구|S|rl|열람,정정,삭제,처리정지").f("file|대상 개인정보파일|T|").f("result|처리 결과|L|")
                .st("접수,처리 중,처리 완료*,거절*");
        reg("privacyBreach", G2, "개인정보 유출 사고", Scope.ALL, "유출을 안 때에는 정보주체에게 지체 없이(72시간 이내) 알리고, 피해를 줄일 조치를 합니다 (개인정보 보호법 제34조). 일정 규모 이상은 보호위원회·전문기관에 신고합니다.")
                .f("knownAt|안 날|D|rld+3").f("subject|사고 요지|T|rt").f("count|정보주체 수|N|l").f("items|유출 항목|T|").f("action|조치|L|")
                .st("확인,통지·신고 완료,재발 방지 완료*");
        reg("access", G2, "시스템 접근권한 부여·회수", Scope.ALL, "개인정보처리시스템 접근권한을 부여·변경·회수한 기록은 3년 이상 보관합니다 (개인정보의 안전성 확보조치 기준).")
                .f("on|날짜|D|rl").f("system|시스템|T|rt").f("user|대상 직원|T|l").f("kind|구분|S|rl|부여,변경,회수").f("reason|사유|T|").st("기록*");
        reg("pcCheck", G2, "PC 보안 점검", Scope.DEPT, "매월 PC 보안 점검(사이버 보안진단의 날)을 하고 결과를 기록합니다.")
                .f("on|점검일|D|rl").f("user|사용자|T|rt").f("result|결과|S|rl|양호,미흡").f("issue|미흡 항목|T|").f("nextOn|다음 점검일|D|d").st("점검*,조치 필요");
        reg("dataExport", G2, "자료 반출 승인", Scope.DEPT, "업무 자료를 외부로 가져갈 때 반출 승인과 반입·파기를 기록합니다.")
                .f("on|반출일|D|rl").f("data|자료|T|rt").f("by|반출자|T|l").f("purpose|목적|T|").f("returnOn|반입·파기 예정일|D|ld").st("승인,반입·파기 완료*");
        reg("visitorPc", G2, "외부 반입 기기 기록", Scope.ALL, "외부인이 노트북·저장매체를 청사에 가져올 때 보안 확인을 기록합니다.")
                .f("on|날짜|D|rl").f("person|방문자|T|rtp").f("org|소속|T|l").f("device|기기|T|").f("check|확인|S|l|백신 검사,반입 금지,확인만").st("기록*");
        reg("cert", G2, "도메인·인증서 만료 관리", Scope.ALL, "홈페이지 도메인과 보안 인증서(SSL)의 만료일을 관리합니다. 만료되면 접속이 끊기니 미리 갱신하세요.")
                .f("name|도메인·인증서|T|rt").f("kind|구분|S|rl|도메인,SSL 인증서,GPKI 인증서,기타").f("expireOn|만료일|D|ld").f("vendor|발급·등록 기관|T|").st("사용 중,갱신 중,종료*");

        String G3 = "총무·관리";
        reg("corpCard", G3, "법인카드 사용", Scope.DEPT, "법인카드 사용 내역과 증빙을 관리합니다 (업무추진비는 집행 기준에 따라 공개).")
                .f("on|사용일|D|rl").f("place|사용처|T|rt").f("purpose|용도|T|rl").f("amount|금액(원)|N|la").f("people|인원|N|").st("사용,증빙 완료*");
        reg("giftStock", G3, "기념품 수불", Scope.DEPT, "기념품·홍보물의 입고와 나눠 준 내역을 기록합니다.")
                .f("on|날짜|D|rl").f("item|품목|T|rt").f("inQty|입고|N|l").f("outQty|지급|N|l").f("to|받은 곳|T|").st("기록*");
        reg("parking", G3, "청사 주차 등록", Scope.ALL, "직원·공무 차량의 청사 주차 등록을 관리합니다.")
                .f("plate|차량번호|T|rt").f("owner|소유자|T|lp").f("kind|구분|S|l|직원,공무,장애인,임산부·유아,기타").f("to|등록 기간 끝|D|ld").st("등록,해지*");
        reg("repairRequest", G3, "청사 시설 수리 요청", Scope.ALL, "청사 시설 고장·수리 요청을 받아 처리합니다.")
                .f("on|요청일|D|rl").f("place|위치|T|rt").f("kind|구분|S|l|전기,설비,건축,통신,기타").f("dueOn|처리 목표일|D|ld").f("result|처리 내용|L|")
                .st("요청,처리 중,완료*");
        reg("spaceRent", G3, "청사 공간 대관", Scope.ALL, "강당·회의실 등을 외부 단체에 빌려준 내역을 관리합니다 (사용료는 조례 기준).")
                .f("on|사용일|D|rld").f("space|공간|T|rt").f("org|사용 단체|T|l").f("fee|사용료(원)|N|a").st("신청,허가,사용 완료*,불허*");
        reg("donation", G3, "기부금품 접수", Scope.ALL, "기관이 받는 기부금품은 접수 경위와 사용처를 투명하게 기록합니다 (기부금품의 모집 및 사용에 관한 법률).")
                .f("on|접수일|D|rl").f("donor|기부자|T|rp").f("item|기부 내용|T|rt").f("value|금액·평가액(원)|N|la").f("use|사용처|T|").st("접수,심의,사용 완료*,반환*");
        reg("award", G3, "포상 수여", Scope.ALL, "기관이 수여한 표창·포상의 대상과 공적을 관리합니다.")
                .f("on|수여일|D|rl").f("person|받은 사람|T|rt").f("kind|구분|S|rl|기관장 표창,감사장,공로패,기타").f("reason|공적 요지|T|").st("기록*");

        String G4 = "민원·현장";
        reg("pothole", G4, "도로 파손 신고", Scope.ALL, "포트홀 등 도로 파손 신고를 받아 보수합니다. 사고 위험이 크면 바로 임시 조치합니다.")
                .f("on|신고일|D|rl").f("place|위치|T|rt").f("size|크기|T|").f("reporter|신고자 연락처|P|p").f("dueOn|보수 목표일|D|ld").st("접수,임시 조치,보수 완료*");
        reg("parkingEnforce", G4, "불법 주정차 단속", Scope.DEPT, "불법 주정차 단속과 과태료 부과를 기록합니다 (도로교통법).")
                .f("on|단속일|D|rl").f("place|장소|T|rt").f("plate|차량번호|T|lp").f("fine|과태료(원)|N|a").st("단속,부과*,의견 수용*");
        reg("streetTree", G4, "가로수 정비 요청", Scope.ALL, "가로수 가지치기·쓰러짐·병해충 신고를 처리합니다.")
                .f("on|요청일|D|rl").f("place|위치|T|rt").f("kind|구분|S|l|가지치기,쓰러짐,병해충,제거 요청,기타").f("dueOn|처리 목표일|D|d").st("접수,처리 중,완료*");
        reg("drain", G4, "배수구·맨홀 막힘 신고", Scope.ALL, "배수구 막힘·맨홀 뚜껑 파손 신고를 처리합니다. 장마철 전에 일제 점검하세요.")
                .f("on|신고일|D|rl").f("place|위치|T|rt").f("kind|구분|S|l|배수구 막힘,맨홀 뚜껑,악취,기타").f("dueOn|처리 목표일|D|d").st("접수,처리 중,완료*");
        reg("illegalBuilding", G4, "위반 건축물 단속", Scope.DEPT, "무허가·무단 증축 등 위반 건축물에 시정명령과 이행강제금을 관리합니다 (건축법).")
                .f("found|적발일|D|rl").f("address|소재지|T|rt").f("owner|소유자|T|p").f("kind|위반 내용|T|l").f("dueOn|시정 기한|D|ld").f("fine|이행강제금(원)|N|a")
                .st("적발,시정명령,이행강제금 부과,시정 완료*");
        reg("abandonedCar", G4, "무단방치 자동차 처리", Scope.DEPT, "무단방치 자동차는 소유자에게 자진 처리를 명령하고, 따르지 않으면 강제 처리합니다 (자동차관리법).")
                .f("found|발견일|D|rl").f("place|장소|T|rt").f("plate|차량번호|T|l").f("owner|소유자|T|p").f("dueOn|자진 처리 기한|D|ld")
                .st("발견,자진 처리 명령,강제 처리,처리 완료*");
        reg("toilet", G4, "공중화장실 점검", Scope.DEPT, "공중화장실 청결·비상벨·불법 촬영 장비를 점검합니다.")
                .f("place|화장실|T|rt").f("on|점검일|D|rl").f("result|결과|S|l|양호,청소 필요,시설 보수,비상벨 이상").f("nextOn|다음 점검일|D|d").st("점검*,조치 필요");
        reg("busStop", G4, "버스정류장 시설 정비", Scope.ALL, "버스정류장 쉘터·안내판·의자 고장을 처리합니다.")
                .f("on|신고일|D|rl").f("stop|정류장|T|rt").f("kind|구분|S|l|쉘터,안내판,의자,조명,기타").f("dueOn|처리 목표일|D|d").st("접수,처리 중,완료*");
        reg("snowWork", G4, "제설 작업 기록", Scope.DEPT, "강설 때 제설 구간·인력·자재 사용을 기록합니다.")
                .f("on|작업일|D|rl").f("area|구간|T|rt").f("people|인원|N|l").f("material|자재 사용(포)|N|l").f("memo|특이 사항|L|").st("기록*");
        reg("schoolZone", G4, "어린이보호구역 시설 점검", Scope.ALL, "어린이보호구역 표지·과속방지턱·CCTV 등 시설을 점검합니다 (도로교통법).")
                .f("zone|보호구역|T|rt").f("on|점검일|D|rl").f("result|결과|S|l|양호,보수 필요").f("nextOn|다음 점검일|D|d").st("점검*,보수 필요");

        String G5 = "주민·복지";
        reg("elderlyCheck", G5, "홀몸어르신 안부 확인", Scope.DEPT, "돌봄이 필요한 어르신의 안부를 정기적으로 확인합니다.")
                .f("name|어르신|T|rtp").f("on|확인일|D|rl").f("how|방법|S|l|방문,전화,돌봄 기기").f("state|상태|S|l|양호,관심 필요,긴급").f("nextOn|다음 확인일|D|d")
                .st("확인*,연계 필요");
        reg("aidDevice", G5, "장애인 보조기기 대여", Scope.DEPT, "휠체어·보행기 등 보조기기 대여와 반납을 관리합니다.")
                .f("person|이용자|T|rtp").f("device|기기|T|l").f("from|대여일|D|").f("dueOn|반납 예정일|D|ld").st("대여 중,반납*");
        reg("childMeal", G5, "아동 급식카드 발급", Scope.DEPT, "결식 우려 아동 급식 지원 대상과 카드 발급을 관리합니다.")
                .f("child|아동|T|rtp").f("guardian|보호자 연락처|P|p").f("on|신청일|D|l").f("to|지원 기간 끝|D|d").st("신청,발급,지원 종료*");
        reg("emergencyAid", G5, "긴급복지 지원", Scope.DEPT, "갑작스러운 위기 상황의 가구에 생계·의료·주거 지원을 먼저 하고 나중에 조사합니다 (긴급복지지원법).")
                .f("on|신청일|D|rl").f("person|대상자|T|rtp").f("kind|지원 종류|S|rl|생계,의료,주거,교육,기타").f("amount|지원액(원)|N|la").f("dueOn|사후 조사 기한|D|d")
                .st("신청,지원 결정,사후 조사,종결*,불가*");
        reg("housingCheck", G5, "주거 취약가구 점검", Scope.DEPT, "반지하·쪽방 등 주거 취약가구의 안전 상태를 점검합니다.")
                .f("address|주소|T|rtp").f("on|점검일|D|rl").f("risk|위험|S|l|침수,화재,붕괴,난방,없음").f("action|조치|L|").st("점검*,조치 필요");
        reg("youthCounsel", G5, "청소년 상담", Scope.DEPT, "청소년 상담 접수와 연계 기관을 기록합니다. 상담 내용은 꼭 필요한 만큼만 적으세요.")
                .f("on|상담일|D|rl").f("name|청소년|T|rtp").f("topic|분야|S|l|학업,진로,가족,또래,위기,기타").f("link|연계 기관|T|").st("상담,연계,종결*");
        reg("villageEvent", G5, "마을 행사 지원", Scope.DEPT, "마을 단위 행사의 지원 내용과 정산을 관리합니다.")
                .f("name|행사|T|rt").f("on|일자|D|rld").f("org|주관 단체|T|l").f("amount|지원액(원)|N|a").st("신청,지원,정산 완료*");
        reg("publicWork", G5, "공공근로 참여자", Scope.DEPT, "공공근로 사업 참여자의 사업장·기간을 관리합니다.")
                .f("name|참여자|T|rtp").f("project|사업|T|l").f("from|시작일|D|").f("to|끝일|D|ld").st("참여 중,종료*,중도 포기*");
        reg("seniorJob", G5, "노인 일자리 참여자", Scope.DEPT, "노인 일자리 사업 참여자와 활동처를 관리합니다.")
                .f("name|참여자|T|rtp").f("kind|유형|S|l|공익활동,사회서비스형,시장형,취업알선형").f("place|활동처|T|l").f("to|활동 기간 끝|D|d").st("참여 중,종료*");
        reg("libraryProgram", G5, "도서관 프로그램 신청", Scope.ALL, "도서관 강좌·체험 프로그램 신청을 받습니다.")
                .f("program|프로그램|T|rl").f("name|신청자|T|rtp").f("contact|연락처|P|p").f("on|운영일|D|ld").st("신청,확정,수료*,취소*");
        reg("sportsFacility", G5, "체육시설 사용 신청", Scope.ALL, "공공 체육시설 사용 신청과 사용료를 관리합니다.")
                .f("facility|시설|T|rl").f("org|신청 단체|T|rt").f("on|사용일|D|ld").f("fee|사용료(원)|N|a").st("신청,허가,사용 완료*,불허*");
        reg("lifelong", G5, "평생학습 강좌", Scope.ALL, "평생학습 강좌 개설과 수강 인원을 관리합니다.")
                .f("name|강좌|T|rt").f("teacher|강사|T|l").f("from|개강일|D|").f("to|종강일|D|ld").f("people|수강 인원|N|l").st("모집,운영 중,종강*,폐강*");

        String G6 = "안전·환경";
        reg("weatherRisk", G6, "폭염·한파 취약계층 확인", Scope.DEPT, "특보 때 취약계층에 안부 전화·방문을 하고 기록합니다.")
                .f("on|확인일|D|rl").f("name|대상자|T|rtp").f("kind|구분|S|l|폭염,한파").f("state|상태|S|l|양호,관심 필요,긴급 연계").st("확인*,연계 필요");
        reg("hazardZone", G6, "재해위험지구 점검", Scope.ALL, "침수·산사태 등 재해위험지구를 정기 점검합니다 (자연재해대책법).")
                .f("zone|지구|T|rt").f("kind|유형|S|l|침수,산사태,붕괴,해일,기타").f("on|점검일|D|l").f("nextOn|다음 점검일|D|ld").st("점검*,조치 필요");
        reg("river", G6, "소하천 점검", Scope.DEPT, "소하천 제방·배수 상태를 점검합니다 (소하천정비법).")
                .f("river|하천|T|rt").f("on|점검일|D|rl").f("result|결과|S|l|양호,정비 필요,위험").f("nextOn|다음 점검일|D|d").st("점검*,정비 필요");
        reg("asbestos", G6, "석면 건축물 관리", Scope.ALL, "석면이 있는 공공건축물의 위해성 평가와 관리 상태를 기록합니다 (석면안전관리법).")
                .f("building|건축물|T|rt").f("grade|위해성 등급|S|l|높음,중간,낮음").f("checkOn|다음 조사일|D|ld").f("memo|관리 사항|L|").st("관리 중,해체·제거 완료*");
        reg("bulkyWaste", G6, "대형폐기물 배출 신고", Scope.ALL, "가구·가전 등 대형폐기물 배출 신고와 수거를 관리합니다.")
                .f("on|신고일|D|rl").f("address|배출 장소|T|rtp").f("item|품목|T|l").f("fee|수수료(원)|N|a").f("pickupOn|수거 예정일|D|d").st("신고,수거 완료*,취소*");
        reg("dustAction", G6, "미세먼지 비상저감조치 이행", Scope.ALL, "비상저감조치 발령 때 공공기관 이행 사항(차량 2부제 등)을 점검합니다.")
                .f("on|발령일|D|rl").f("measure|조치|S|rt|차량 2부제,사업장 단축 운영,공사장 조정,기타").f("result|이행|S|l|이행,일부 이행,미이행").st("점검*");
        reg("slope", G6, "급경사지 점검", Scope.ALL, "급경사지 붕괴 위험을 정기 점검합니다 (급경사지 재해예방에 관한 법률).")
                .f("place|위치|T|rt").f("grade|등급|S|l|A,B,C,D,E").f("on|점검일|D|l").f("nextOn|다음 점검일|D|ld").st("점검*,보수 필요");

        String G7 = "재정·계약";
        reg("bid", G7, "입찰 공고 관리", Scope.DEPT, "입찰 공고·개찰·낙찰 일정을 관리합니다 (지방계약법).")
                .f("name|건명|T|rt").f("noticeOn|공고일|D|l").f("openOn|개찰일|D|ld").f("estimate|추정가격(원)|N|a").f("winner|낙찰자|T|")
                .st("공고,개찰,낙찰,유찰,계약 완료*");
        reg("contractChange", G7, "계약 변경", Scope.DEPT, "설계 변경·물가 변동 등에 따른 계약 금액·기간 변경을 관리합니다.")
                .f("contract|계약명|T|rt").f("kind|변경 사유|S|rl|설계 변경,물가 변동,기타 계약 내용 변경,기간 연장").f("amount|변경 후 금액(원)|N|a").f("on|변경일|D|l")
                .st("검토,변경 계약 완료*");
        reg("advance", G7, "선금 지급·정산", Scope.DEPT, "선금을 지급하면 보증서를 받고 기성·준공 때 정산합니다.")
                .f("contract|계약명|T|rt").f("amount|선금(원)|N|la").f("paidOn|지급일|D|").f("dueOn|정산 예정일|D|ld").st("지급,정산 완료*");
        reg("grantEval", G7, "보조사업 성과 평가", Scope.DEPT, "보조사업의 성과를 평가하고 다음 해 지원에 반영합니다.")
                .f("project|보조사업|T|rt").f("year|연도|N|l").f("grade|평가 등급|S|l|우수,보통,미흡").f("memo|평가 의견|L|").st("평가 중,확정*");
        reg("refund", G7, "세외수입 과오납 환급", Scope.DEPT, "잘못 받은 세외수입을 확인해 환급합니다.")
                .f("payer|납부자|T|rtp").f("kind|수입 종류|T|l").f("amount|환급액(원)|N|la").f("dueOn|환급 기한|D|d").st("확인,환급 완료*");
        reg("newProject", G7, "신규 사업 예산 요구", Scope.DEPT, "다음 해 신규 사업의 필요성·예산을 정리해 요구합니다.")
                .f("name|사업명|T|rt").f("year|대상 연도|N|l").f("amount|요구액(원)|N|la").f("basis|근거|T|").st("작성,요구,반영*,미반영*");
        reg("trespass", G7, "공유재산 무단점유 변상금", Scope.DEPT, "공유재산을 허가 없이 쓰면 변상금을 부과합니다 (공유재산 및 물품 관리법).")
                .f("property|재산|T|rt").f("person|점유자|T|lp").f("amount|변상금(원)|N|la").f("dueOn|납부 기한|D|d").st("조사,부과,납부*,체납");

        String G8 = "법무·행정";
        reg("regulation", G8, "규제 개선 과제", Scope.ALL, "불합리한 규제를 발굴하고 개선 진행을 관리합니다.")
                .f("title|과제|T|rt").f("basis|근거 법규|T|l").f("dueOn|개선 목표일|D|ld").f("memo|개선 내용|L|").st("발굴,검토,개선 완료*,수용 불가*");
        reg("hearing", G8, "공청회·설명회", Scope.ALL, "정책 공청회·주민설명회 개최와 의견을 기록합니다 (행정절차법).")
                .f("title|주제|T|rt").f("on|일시|D|rld").f("place|장소|T|").f("people|참석 인원|N|l").f("opinions|의견 요지|L|").st("계획,개최,결과 정리*");
        reg("massPetition", G8, "다수인관련민원", Scope.ALL, "다섯 세대 이상 공동 이해와 관련된 민원은 따로 관리합니다 (민원 처리에 관한 법률).")
                .f("on|접수일|D|rl").f("subject|민원 요지|T|rt").f("households|관련 세대 수|N|l").f("dueOn|처리 기한|D|d").f("result|처리 결과|L|")
                .st("접수,처리 중,처리 완료*");
        reg("prePublish", G8, "정보 사전공표 목록", Scope.ALL, "국민이 알아야 할 정보는 청구가 없어도 미리 공개합니다 (정보공개법 제7조). 공표 주기를 관리하세요.")
                .f("title|정보|T|rt").f("cycle|공표 주기|S|l|수시,월,분기,반기,연").f("nextOn|다음 공표일|D|ld").f("url|게시 위치|T|").st("공표 중,중단*");
        reg("hearingProc", G8, "청문 실시", Scope.ALL, "인허가 취소 등 처분 전 청문을 실시하고 조서를 남깁니다 (행정절차법 제22조·제28조~제37조).")
                .f("on|청문일|D|rld").f("party|당사자|T|rtp").f("decision|대상 처분|T|l").f("chair|주재자|T|").f("result|청문 결과|L|").st("통지,실시,조서 작성*");
        reg("lawQuestion", G8, "법령 질의·해석 요청", Scope.ALL, "법령 해석이 필요하면 소관 부처·법제처에 질의하고 회신을 관리합니다.")
                .f("on|질의일|D|rl").f("subject|질의 요지|T|rt").f("to|질의 기관|T|l").f("answer|회신 요지|L|").st("질의,회신*");
        reg("webPost", G8, "홈페이지 게시물 관리", Scope.ALL, "홈페이지 공지·채용·고시 게시 기간을 관리합니다. 기간이 끝나면 내리거나 보존 처리합니다.")
                .f("title|게시물|T|rt").f("kind|구분|S|l|공지,고시·공고,채용,입찰,보도,기타").f("from|게시일|D|").f("to|게시 끝|D|ld").st("게시 중,내림*");
    }
}
