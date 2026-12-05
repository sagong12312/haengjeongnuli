package egovframework.haengjeongnuli.civil.web;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import egovframework.haengjeongnuli.civil.service.CertDocService;
import egovframework.haengjeongnuli.civil.service.PersonRegService;
import egovframework.haengjeongnuli.civil.service.PersonVO;
import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.audit.AuditAction;
import egovframework.haengjeongnuli.cmm.audit.AuditService;

/** 민원 › 행정등록부 (가상): 출생신고·이관 등록, 전입·혼인·사망, 증명서 발급으로 이어짐 */
@Controller
public class PersonRegController {

    private final PersonRegService persons;
    private final CertDocService docs;
    private final AuditService audit;

    public PersonRegController(PersonRegService persons, CertDocService docs, AuditService audit) {
        this.persons = persons;
        this.docs = docs;
        this.audit = audit;
    }

    private void guard(LoginUser me) {
        if (!persons.canUse(me)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    @GetMapping("/civil/persons")
    public String list(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String q,
                       @RequestParam(required = false) String type, Model model) {
        guard(me);
        model.addAttribute("q", q);
        model.addAttribute("rows", persons.search(q));
        model.addAttribute("total", persons.count());
        model.addAttribute("type", "transfer".equals(type) ? "transfer" : "birth");
        model.addAttribute("relations", PersonRegService.RELATIONS);
        return "civil/persons";
    }

    private static PersonRegService.Form form(String name, String nameHanja, String sex, LocalDate birthDate, String birthPlace, String bon,
                                              String basePlace, String address, String reporter, LocalDate reportDate, String fatherRegNo,
                                              String motherRegNo, String fromOrg, String regNo, String headRegNo, String relation) {
        PersonRegService.Form f = new PersonRegService.Form();
        f.name = name;
        f.nameHanja = nameHanja;
        f.sex = sex;
        f.birthDate = birthDate;
        f.birthPlace = birthPlace;
        f.bon = bon;
        f.basePlace = basePlace;
        f.address = address;
        f.reporter = reporter;
        f.reportDate = reportDate;
        f.fatherRegNo = fatherRegNo;
        f.motherRegNo = motherRegNo;
        f.fromOrg = fromOrg;
        f.regNo = regNo;
        f.headRegNo = headRegNo;
        f.relation = relation;
        return f;
    }

    @PostMapping("/civil/persons")
    public String create(@AuthenticationPrincipal LoginUser me, @RequestParam String type,
                         @RequestParam(required = false) String name, @RequestParam(required = false) String nameHanja,
                         @RequestParam(required = false) String sex,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate birthDate,
                         @RequestParam(required = false) String birthPlace, @RequestParam(required = false) String bon,
                         @RequestParam(required = false) String basePlace, @RequestParam(required = false) String address,
                         @RequestParam(required = false) String reporter,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate reportDate,
                         @RequestParam(required = false) String fatherRegNo, @RequestParam(required = false) String motherRegNo,
                         @RequestParam(required = false) String fromOrg, @RequestParam(required = false) String regNo,
                         @RequestParam(required = false) String headRegNo, @RequestParam(required = false) String relation,
                         RedirectAttributes ra) {
        guard(me);
        PersonRegService.Form f = form(name, nameHanja, sex, birthDate, birthPlace, bon, basePlace, address, reporter, reportDate,
                fatherRegNo, motherRegNo, fromOrg, regNo, headRegNo, relation);
        boolean transfer = "transfer".equals(type);
        PersonRegService.Result r = transfer ? persons.transfer(f, me) : persons.birth(f, me);
        ra.addFlashAttribute("message", r.message());
        if (!r.ok()) {
            return "redirect:/civil/persons?type=" + (transfer ? "transfer" : "birth");
        }
        audit.record(AuditAction.PERSON_REG, "행정등록부 " + r.id(), transfer ? "이관" : "출생신고");
        return "redirect:/civil/persons/" + r.id();
    }

    @GetMapping("/civil/persons/{id:\\d+}")
    public String view(@AuthenticationPrincipal LoginUser me, @PathVariable long id, Model model) {
        guard(me);
        PersonVO p = persons.get(id);
        if (p == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        audit.record(AuditAction.PERSON_VIEW, "행정등록부 " + id, p.getName());
        model.addAttribute("p", p);
        model.addAttribute("family", persons.family(p));
        model.addAttribute("household", p.getHouseholdId() == null ? java.util.List.of() : persons.household(p.getHouseholdId()));
        model.addAttribute("head", p.getHouseholdId() == null ? null : persons.get(p.getHouseholdId()));
        model.addAttribute("history", persons.history(id));
        model.addAttribute("npkiLink", npki.linkOfPerson(id));
        model.addAttribute("relations", PersonRegService.RELATIONS);
        model.addAttribute("forms", docs.certForms());
        return "civil/person-view";
    }

    @PostMapping("/civil/persons/{id:\\d+}/move")
    public String move(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @RequestParam(required = false) String address,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                       @RequestParam(defaultValue = "false") boolean whole, @RequestParam(required = false) String headRegNo,
                       @RequestParam(required = false) String relation, RedirectAttributes ra) {
        guard(me);
        PersonRegService.Result r = persons.move(id, address, date, whole, headRegNo, relation, me);
        if (r.ok()) audit.record(AuditAction.PERSON_REG, "행정등록부 " + id, "전입");
        ra.addFlashAttribute("message", r.message());
        return "redirect:/civil/persons/" + id;
    }

    @PostMapping("/civil/persons/{id:\\d+}/marry")
    public String marry(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @RequestParam(required = false) String spouseRegNo,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, RedirectAttributes ra) {
        guard(me);
        PersonRegService.Result r = persons.marry(id, spouseRegNo, date, me);
        if (r.ok()) audit.record(AuditAction.PERSON_REG, "행정등록부 " + id, "혼인");
        ra.addFlashAttribute("message", r.message());
        return "redirect:/civil/persons/" + id;
    }

    @PostMapping("/civil/persons/{id:\\d+}/remark")
    public String remark(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @RequestParam(required = false) String remark,
                         RedirectAttributes ra) {
        guard(me);
        PersonRegService.Result r = persons.remark(id, remark, me);
        if (r.ok()) audit.record(AuditAction.PERSON_REG, "행정등록부 " + id, "기타 행정 참고 사항");
        ra.addFlashAttribute("message", r.message());
        return "redirect:/civil/persons/" + id;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private egovframework.haengjeongnuli.epetition.CitizenCertService npki;

    /** 창구: 신분증으로 본인 확인 뒤 전자민원 공동인증서 연결코드(1회용, 24시간)를 만든다. 코드는 이 화면에 한 번만 보인다 */
    @PostMapping("/civil/persons/{id:\\d+}/npki-code")
    public String npkiCode(@AuthenticationPrincipal LoginUser me, @PathVariable long id,
                           @RequestParam(required = false) String idChecked, @RequestParam(required = false) String consent,
                           RedirectAttributes ra) {
        guard(me);
        if (idChecked == null || consent == null) {
            ra.addFlashAttribute("message", "신분증 확인과 개인정보 수집·이용 동의서(서면) 받음을 모두 체크하세요.");
            return "redirect:/civil/persons/" + id;
        }
        try {
            String code = npki.issueCode(id, me);
            audit.record(AuditAction.PERSON_REG, "행정등록부 " + id, "공동인증서 연결코드 발급 (신분증 확인·서면 동의)");
            ra.addFlashAttribute("npkiCode", code);
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("message", e.getMessage());
        }
        return "redirect:/civil/persons/" + id;
    }

    @PostMapping("/civil/persons/{id:\\d+}/npki-unlink")
    public String npkiUnlink(@AuthenticationPrincipal LoginUser me, @PathVariable long id, RedirectAttributes ra) {
        guard(me);
        boolean done = npki.unlinkPerson(id, me);
        if (done) audit.record(AuditAction.PERSON_REG, "행정등록부 " + id, "공동인증서 연결 해지");
        ra.addFlashAttribute("message", done ? "공동인증서 연결을 끊었습니다." : "연결된 공동인증서가 없습니다.");
        return "redirect:/civil/persons/" + id;
    }

    @PostMapping("/civil/persons/{id:\\d+}/death")
    public String death(@AuthenticationPrincipal LoginUser me, @PathVariable long id,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, RedirectAttributes ra) {
        guard(me);
        PersonRegService.Result r = persons.death(id, date, me);
        if (r.ok()) audit.record(AuditAction.PERSON_REG, "행정등록부 " + id, "사망");
        ra.addFlashAttribute("message", r.message());
        return "redirect:/civil/persons/" + id;
    }
}
