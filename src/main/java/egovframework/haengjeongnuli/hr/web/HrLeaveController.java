package egovframework.haengjeongnuli.hr.web;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.audit.AuditAction;
import egovframework.haengjeongnuli.cmm.audit.AuditService;
import egovframework.haengjeongnuli.cmm.org.OrgService;
import egovframework.haengjeongnuli.hr.service.HrLeaveService;
import egovframework.haengjeongnuli.user.service.UserService;

/** 자녀 등록, 휴직·복직 */
@Controller
public class HrLeaveController {

    private final HrLeaveService leave;
    private final UserService users;
    private final AuditService audit;
    private final OrgService org;

    public HrLeaveController(HrLeaveService leave, UserService users, AuditService audit, OrgService org) {
        this.leave = leave;
        this.users = users;
        this.audit = audit;
        this.org = org;
    }

    private LoginUser fresh(LoginUser me) {
        LoginUser u = users.findByLoginId(me.getLoginId());
        return u == null ? me : u;
    }

    private static LocalDate date(String s) {
        try {
            return s == null || s.isBlank() ? null : LocalDate.parse(s.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Long id(String s) {
        try {
            return s == null || s.isBlank() ? null : Long.valueOf(s.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String back(HrLeaveService.Result r, RedirectAttributes ra, String what) {
        if (r.ok()) {
            audit.record(AuditAction.HR_ABSENCE, what, r.message());
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/hr/absence";
    }

    @GetMapping("/hr/absence")
    public String page(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String status, Model model) {
        LoginUser u = fresh(me);
        model.addAttribute("children", leave.children(u));
        model.addAttribute("mine", leave.mine(u));
        model.addAttribute("kinds", HrLeaveService.KINDS);
        model.addAttribute("statuses", HrLeaveService.STATUS);
        model.addAttribute("canManage", leave.canManage(u));
        model.addAttribute("parentalAge", leave.parentalAge());
        model.addAttribute("today", LocalDate.now());
        if (leave.canManage(u)) {
            model.addAttribute("substitutes", leave.substitutes());
            model.addAttribute("staff", users.list().stream().filter(LoginUser::isEnabled)
                    .sorted((a, b) -> (a.dept() + a.getUserName()).compareTo(b.dept() + b.getUserName())).toList());
            model.addAttribute("status", status == null ? "" : status);
            model.addAttribute("all", leave.all(status == null || status.isBlank() ? null : status));
        }
        return "hr/absence";
    }

    @PostMapping("/hr/children")
    public String addChild(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String name,
                           @RequestParam(required = false) String birth, @RequestParam(defaultValue = "false") boolean consent, RedirectAttributes ra) {
        HrLeaveService.Result r = leave.addChild(name, date(birth), consent, fresh(me));
        ra.addFlashAttribute("message", r.message());
        return "redirect:/hr/absence";
    }

    @PostMapping("/hr/children/{id:\\d+}/delete")
    public String deleteChild(@AuthenticationPrincipal LoginUser me, @PathVariable long id, RedirectAttributes ra) {
        ra.addFlashAttribute("message", leave.deleteChild(id, fresh(me)).message());
        return "redirect:/hr/absence";
    }

    @PostMapping("/hr/absence")
    public String apply(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String kind, @RequestParam(required = false) String childId,
                        @RequestParam(required = false) String start, @RequestParam(required = false) String end,
                        @RequestParam(required = false) String reason, @RequestParam(defaultValue = "false") boolean sensitiveConsent,
                        RedirectAttributes ra) {
        return back(leave.apply(kind, id(childId), date(start), date(end), reason, sensitiveConsent, fresh(me)), ra, "휴직 신청 " + kind);
    }

    @PostMapping("/hr/absence/{id:\\d+}/{action:cancel|approve|reject|return|extend}")
    public String act(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @PathVariable String action,
                      @RequestParam(required = false) String note, @RequestParam(required = false) String day, RedirectAttributes ra) {
        LoginUser u = fresh(me);
        HrLeaveService.Result r = switch (action) {
            case "cancel" -> leave.cancel(id, u);
            case "approve" -> leave.decide(id, true, note, u);
            case "reject" -> leave.decide(id, false, note, u);
            case "return" -> leave.returnToWork(id, date(day), note, u);
            default -> leave.extend(id, date(day), u);
        };
        return back(r, ra, "휴직 " + id + " " + action);
    }

    @PostMapping("/hr/substitute")
    public String grant(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String loginId, @RequestParam(required = false) String day,
                        @RequestParam(required = false) String hours, @RequestParam(required = false) String reason, RedirectAttributes ra) {
        Double h;
        try {
            h = hours == null || hours.isBlank() ? null : Double.valueOf(hours.strip());
        } catch (NumberFormatException e) {
            h = null;
        }
        LoginUser target = loginId == null || loginId.isBlank() ? null : users.findByLoginId(loginId.strip());
        return back(leave.grantSubstitute(target, date(day), h, reason, fresh(me)), ra, "대체휴무 부여 " + loginId);
    }

    @PostMapping("/hr/absence/settings")
    public String settings(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String age, RedirectAttributes ra) {
        LoginUser u = fresh(me);
        if (!u.isAdmin()) {
            ra.addFlashAttribute("message", "관리자만 바꿀 수 있습니다.");
            return "redirect:/hr/absence";
        }
        int a;
        try {
            a = Integer.parseInt(age == null ? "" : age.strip());
        } catch (NumberFormatException e) {
            a = -1;
        }
        if (a < 1 || a > 18) {
            ra.addFlashAttribute("message", "나이를 1~18로 적으세요.");
            return "redirect:/hr/absence";
        }
        org.put(HrLeaveService.PARENTAL_AGE_KEY, String.valueOf(a), u.getLoginId());
        audit.record(AuditAction.ORG_UPDATE, "육아휴직 대상 자녀 나이", a + "세");
        ra.addFlashAttribute("message", "육아휴직 대상 자녀를 만 " + a + "세 이하(또는 그 나이 학년 이하)로 정했습니다.");
        return "redirect:/hr/absence";
    }
}
