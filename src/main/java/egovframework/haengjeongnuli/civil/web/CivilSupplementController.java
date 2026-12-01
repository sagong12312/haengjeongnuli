package egovframework.haengjeongnuli.civil.web;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;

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

import egovframework.haengjeongnuli.civil.service.CivilComplaintVO;
import egovframework.haengjeongnuli.civil.service.CivilProcessService;
import egovframework.haengjeongnuli.civil.service.CivilSupplementService;
import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.audit.AuditAction;
import egovframework.haengjeongnuli.cmm.audit.AuditService;

/** 민원 보완요구·반려·취하 간주 종결, 직권 보정, 정보시스템 장애 기간 */
@Controller
public class CivilSupplementController {

    private final CivilSupplementService supp;
    private final CivilProcessService process;
    private final AuditService audit;

    public CivilSupplementController(CivilSupplementService supp, CivilProcessService process, AuditService audit) {
        this.supp = supp;
        this.process = process;
        this.audit = audit;
    }

    private CivilComplaintVO visible(long id, LoginUser me) {
        CivilComplaintVO c = process.get(id);
        if (c == null || !process.canView(c, me)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return c;
    }

    private static LocalDate date(String s) {
        try {
            return s == null || s.isBlank() ? null : LocalDate.parse(s.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static LocalDateTime dateTime(String s) {
        try {
            return s == null || s.isBlank() ? null : LocalDateTime.parse(s.strip().replace(' ', 'T'));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private String done(long id, CivilSupplementService.Result r, CivilComplaintVO c, String what, RedirectAttributes ra) {
        if (r.ok()) {
            audit.record(AuditAction.CIVIL_SUPPLEMENT, "민원 " + c.getReceiptNo(), what);
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/civil/" + id;
    }

    @PostMapping("/civil/{id:\\d+}/supplement")
    public String request(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @RequestParam(required = false) String items,
                          @RequestParam(required = false) String due, @RequestParam(required = false) String method, RedirectAttributes ra) {
        CivilComplaintVO c = visible(id, me);
        return done(id, supp.request(id, items, date(due), method, me), c, "보완요구", ra);
    }

    @PostMapping("/civil/{id:\\d+}/supplement/{sid:\\d+}/{action:extend|returned|done|lapse}")
    public String step(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @PathVariable long sid, @PathVariable String action,
                       @RequestParam(required = false) String due, RedirectAttributes ra) {
        CivilComplaintVO c = visible(id, me);
        CivilSupplementService.Result r = switch (action) {
            case "extend" -> supp.extendDue(id, sid, date(due), me);
            case "returned" -> supp.returned(id, sid, me);
            case "done" -> supp.done(id, sid, me);
            default -> supp.lapse(id, sid, me);
        };
        return done(id, r, c, "보완 " + action, ra);
    }

    @PostMapping("/civil/{id:\\d+}/send-back")
    public String sendBack(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @RequestParam(required = false) String reason,
                           RedirectAttributes ra) {
        CivilComplaintVO c = visible(id, me);
        return done(id, supp.sendBack(id, reason, me), c, "반려", ra);
    }

    @PostMapping("/civil/{id:\\d+}/close-returned")
    public String closeReturned(@AuthenticationPrincipal LoginUser me, @PathVariable long id, RedirectAttributes ra) {
        CivilComplaintVO c = visible(id, me);
        return done(id, supp.closeAsWithdrawn(id, me), c, "취하 간주 종결", ra);
    }

    @PostMapping("/civil/{id:\\d+}/correct")
    public String correct(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @RequestParam(required = false) String field,
                          @RequestParam(required = false) String value, @RequestParam(required = false) String reason, RedirectAttributes ra) {
        CivilComplaintVO c = visible(id, me);
        CivilSupplementService.Result r = supp.correct(id, field, value, reason, me);
        if (r.ok()) {
            audit.record(AuditAction.CIVIL_CORRECT, "민원 " + c.getReceiptNo(), CivilSupplementService.CORRECTABLE.get(field));
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/civil/" + id;
    }

    @GetMapping("/admin/civil-outages")
    public String outages(Model model) {
        model.addAttribute("outages", supp.outages());
        return "civil/admin-outages";
    }

    @PostMapping("/admin/civil-outages")
    public String addOutage(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String from,
                            @RequestParam(required = false) String to, @RequestParam(required = false) String cause, RedirectAttributes ra) {
        CivilSupplementService.Result r = supp.registerOutage(dateTime(from), dateTime(to), cause, me);
        if (r.ok()) {
            audit.record(AuditAction.CIVIL_OUTAGE, "장애 " + from + " ~ " + to, cause);
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/admin/civil-outages";
    }
}
