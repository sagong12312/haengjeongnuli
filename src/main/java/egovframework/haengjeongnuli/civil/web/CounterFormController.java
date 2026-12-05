package egovframework.haengjeongnuli.civil.web;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import egovframework.haengjeongnuli.civil.service.CertConsent;
import egovframework.haengjeongnuli.civil.service.PersonRegService;
import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.org.OrgService;

/**
 * 창구 서식: 빈 서식을 A4 로 인쇄해 쓴다. 작은 서식은 A4 한 장에 2·4·8장을 찍고 점선을 따라 잘라 쓴다.
 * 개인정보 동의 문구는 전자민원과 같은 {@link CertConsent} 를 쓴다.
 */
@Controller
public class CounterFormController {

    /** id, 이름, 설명, 고를 수 있는 한 장당 개수 */
    public record Form(String id, String name, String desc, List<Integer> layouts) {
        public int getFirst() { return layouts.get(0); }
    }

    public static final List<Form> FORMS = List.of(
            new Form("cert-request", "증명서 교부 신청서", "기본·가족관계증명서, 기본등록표 등·초본 신청 (개인정보 동의 포함)", List.of(1, 2)),
            new Form("cert-consent", "증명서 발급 개인정보 수집·이용 동의서", "기본·가족관계증명서 발급에 받는 동의서", List.of(1, 2)),
            new Form("npki-consent", "공동인증서 연결 개인정보 수집·이용 동의서", "전자민원 공동인증서 연결코드를 만들기 전에 받는 동의서", List.of(1, 2)),
            new Form("delegation", "위임장", "대리인이 증명서를 신청할 때", List.of(1, 2)),
            new Form("npki-slip", "공동인증서 연결 안내 쪽지", "연결코드를 적어 주는 쪽지 (전자민원에서 넣는 순서)", List.of(4, 8)),
            new Form("verify-slip", "문서 진위확인 안내 쪽지", "증명서를 받을 기관에 주는 진위확인 방법", List.of(4, 8)),
            new Form("receipt-slip", "민원 접수증", "접수번호·처리 예정일을 적어 주는 보관용", List.of(4, 8)),
            new Form("callback-slip", "연락 요청 메모", "담당자 부재 시 받은 연락 요청", List.of(4, 8)),
            new Form("xfer-slip", "휴대폰으로 공동인증서 옮기기 안내 쪽지", "PC의 공동인증서를 휴대폰 전자민원으로 옮기는 순서 (12자리 인증번호)", List.of(4, 8)),
            new Form("npki-unlink", "공동인증서 연결 해지 신청서", "전자민원에 연결한 공동인증서를 창구에서 끊을 때 (분실·변경)", List.of(1, 2)),
            new Form("privacy-request", "개인정보 열람·정정·삭제·처리정지 요구서", "개인정보 보호법 제35~37조 권리 행사 (고시 별지 제8호 서식 구성)", List.of(1, 2)),
            new Form("death-report", "사망신고서", "사망 사실을 안 날부터 1개월 이내 (가족관계등록법 제84조·제85조 항목 기준)", List.of(1, 2)),
            new Form("birth-report", "출생신고서", "출생 후 1개월 이내 (가족관계등록법 제44조 항목 기준)", List.of(1)),
            new Form("marriage-report", "혼인신고서", "성년 증인 2명 서명 (가족관계등록법 제71조, 민법 제812조 항목 기준)", List.of(1)),
            new Form("epetition-guide", "전자민원 이용 안내문", "창구·게시판에 붙이는 인터넷 증명서 발급 안내", List.of(1, 2)));

    private final PersonRegService persons;
    private final OrgService org;

    public CounterFormController(PersonRegService persons, OrgService org) {
        this.persons = persons;
        this.org = org;
    }

    @GetMapping("/civil/counter-forms")
    public String list(@AuthenticationPrincipal LoginUser me, Model model) {
        guard(me);
        model.addAttribute("forms", FORMS);
        return "civil/counter-forms";
    }

    @GetMapping("/civil/counter-forms/print")
    public String print(@AuthenticationPrincipal LoginUser me, @RequestParam String form,
                        @RequestParam(required = false) Integer n, @RequestParam(defaultValue = "1") int pages, Model model) {
        guard(me);
        Form f = FORMS.stream().filter(x -> x.id().equals(form)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        int per = n != null && f.layouts().contains(n) ? n : f.getFirst();
        int sheets = Math.max(1, Math.min(pages, 20));
        List<Integer> cells = new ArrayList<>();
        for (int i = 0; i < per; i++) cells.add(i);
        List<Integer> pageList = new ArrayList<>();
        for (int i = 0; i < sheets; i++) pageList.add(i);
        String orgName = org.get("orgName", "○○기관");
        model.addAttribute("f", f);
        model.addAttribute("n", per);
        model.addAttribute("pages", sheets);
        model.addAttribute("pageList", pageList);
        model.addAttribute("cells", cells);
        model.addAttribute("orgName", orgName);
        model.addAttribute("orgTel", org.get("phone", ""));
        model.addAttribute("epetitionUrl", org.get("epetitionUrl", ""));
        model.addAttribute("issueNotice", CertConsent.issue(orgName));
        model.addAttribute("npkiNotice", CertConsent.npki(orgName));
        model.addAttribute("consentVersion", CertConsent.VERSION);
        model.addAttribute("today", LocalDate.now());
        return "civil/counter-print";
    }

    private void guard(LoginUser me) {
        if (!persons.canUse(me)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
}
