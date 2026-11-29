package egovframework.haengjeongnuli.mail;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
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
import egovframework.haengjeongnuli.cmm.text.Csv;
import egovframework.haengjeongnuli.user.service.UserService;

/** 우편·택배 발송 화면 */
@Controller
public class MailSendController {

    private final MailSendService send;
    private final MailService mail;
    private final UserService users;
    private final AuditService audit;
    private final OrgService org;

    public MailSendController(MailSendService send, MailService mail, UserService users, AuditService audit, OrgService org) {
        this.send = send;
        this.mail = mail;
        this.users = users;
        this.audit = audit;
        this.org = org;
    }

    private LoginUser fresh(LoginUser me) {
        LoginUser u = users.findByLoginId(me.getLoginId());
        return u == null ? me : u;
    }

    private static String back(String view, String status) {
        StringBuilder sb = new StringBuilder("redirect:/mail/send");
        String sep = "?";
        if ("mine".equals(view)) {
            sb.append(sep).append("view=mine");
            sep = "&";
        }
        if (status != null && MailSendService.STATUS.containsKey(status)) {
            sb.append(sep).append("status=").append(status);
        }
        return sb.toString();
    }

    @GetMapping("/mail/send")
    public String list(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String status,
                       @RequestParam(required = false) String view, @RequestParam(required = false) String q, Model model) {
        LoginUser u = fresh(me);
        boolean manager = mail.canSettle(u);
        // 우편 담당은 처음에 발송 대기부터, 다른 직원은 내 요청부터 본다
        boolean mine = "mine".equals(view) || (view == null && !manager);
        String st = status == null ? (manager && !mine ? "REQ" : "") : status;
        model.addAttribute("items", send.list("ALL".equals(st) ? null : st, mine, q, u));
        model.addAttribute("status", st);
        model.addAttribute("view", mine ? "mine" : "all");
        model.addAttribute("q", q == null ? "" : q);
        model.addAttribute("kinds", MailSendService.KINDS);
        model.addAttribute("statuses", MailSendService.STATUS);
        model.addAttribute("carriers", MailService.CARRIERS);
        model.addAttribute("returnReasons", MailSendService.RETURN_REASONS);
        model.addAttribute("rejectReasons", MailSendService.REJECT_REASONS);
        model.addAttribute("rates", send.rates());
        model.addAttribute("book", send.addressBook(u));
        model.addAttribute("canSettle", manager);
        model.addAttribute("managerDept", mail.getManagerDept());
        model.addAttribute("waiting", send.waiting());
        return "mail/send";
    }

    @PostMapping("/mail/send")
    public String request(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String kind,
                          @RequestParam(required = false) String toName, @RequestParam(required = false) String toZip,
                          @RequestParam(required = false) String toAddr, @RequestParam(required = false) String toAddr2,
                          @RequestParam(required = false) String toTel, @RequestParam(required = false) String contents,
                          @RequestParam(required = false) String docNo, @RequestParam(required = false) String qty,
                          @RequestParam(required = false) String weight, @RequestParam(required = false) String memo, RedirectAttributes ra) {
        MailSendService.Result r = send.request(kind, toName, toZip, toAddr, toAddr2, toTel, contents, docNo, qty, weight, memo, fresh(me));
        if (r.ok()) {
            audit.record(AuditAction.MAIL, "발송 " + r.id(), "요청: " + kind);
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/mail/send?view=mine";
    }

    @PostMapping("/mail/send/bulk")
    public String bulk(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String kind, @RequestParam(required = false) String lines,
                       @RequestParam(required = false) String contents, @RequestParam(required = false) String docNo,
                       @RequestParam(required = false) String memo, RedirectAttributes ra) {
        MailSendService.Result r = send.requestBulk(kind, lines, contents, docNo, memo, fresh(me));
        if (r.ok()) {
            audit.record(AuditAction.MAIL, "발송 일괄", r.message());
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/mail/send?view=mine";
    }

    @PostMapping("/mail/send/{id:\\d+}/cancel")
    public String cancel(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @RequestParam(required = false) String view,
                         @RequestParam(required = false) String status, RedirectAttributes ra) {
        MailSendService.Result r = send.cancel(id, fresh(me));
        if (r.ok()) {
            audit.record(AuditAction.MAIL, "발송 " + id, "요청 취소");
        }
        ra.addFlashAttribute("message", r.message());
        return back(view, status);
    }

    @PostMapping("/mail/send/{id:\\d+}/resend")
    public String resend(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @RequestParam(required = false) String kind,
                         @RequestParam(required = false) String weight, @RequestParam(required = false) String toZip,
                         @RequestParam(required = false) String toAddr, @RequestParam(required = false) String toAddr2, RedirectAttributes ra) {
        MailSendService.Result r = send.resend(id, kind, weight, toZip, toAddr, toAddr2, fresh(me));
        if (r.ok()) {
            audit.record(AuditAction.MAIL, "발송 " + r.id(), "다시 보냄 (처음 " + id + ")");
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/mail/send?view=mine";
    }

    @PostMapping("/mail/send/{id:\\d+}/ship")
    public String ship(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @RequestParam(required = false) String carrier,
                       @RequestParam(required = false) String trackingNo, @RequestParam(required = false) String fee,
                       @RequestParam(required = false) String view, @RequestParam(required = false) String status, RedirectAttributes ra) {
        MailSendService.Result r = send.send(id, carrier, trackingNo, fee, fresh(me));
        if (r.ok()) {
            audit.record(AuditAction.MAIL, "발송 " + id, "발송 " + (trackingNo == null ? "" : trackingNo));
        }
        ra.addFlashAttribute("message", r.message());
        return back(view, status);
    }

    @PostMapping("/mail/send/{id:\\d+}/{action:done|return|reject}")
    public String finish(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @PathVariable String action,
                         @RequestParam(required = false) String reason, @RequestParam(required = false) String view,
                         @RequestParam(required = false) String status, RedirectAttributes ra) {
        MailSendService.Result r = send.finish(id, action, reason, fresh(me));
        if (r.ok()) {
            audit.record(AuditAction.MAIL, "발송 " + id, "done".equals(action) ? "배달 완료" : ("reject".equals(action) ? "접수 불가: " : "반송: ") + reason);
        }
        ra.addFlashAttribute("message", r.message());
        return back(view, status);
    }

    @PostMapping("/mail/send/{id:\\d+}/waive")
    public String waive(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @RequestParam(required = false) String reason,
                        @RequestParam(required = false) String ym, RedirectAttributes ra) {
        MailSendService.Result r = send.waive(id, reason, fresh(me));
        if (r.ok()) {
            audit.record(AuditAction.MAIL, "발송 " + id, "요금 면제: " + reason);
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/mail/charges" + (ym == null || !ym.matches("\\d{4}-\\d{2}") ? "" : "?ym=" + ym);
    }

    @PostMapping("/mail/send/rates")
    public String rates(@AuthenticationPrincipal LoginUser me, @RequestParam Map<String, String> params, RedirectAttributes ra) {
        MailSendService.Result r = send.saveRates(params, fresh(me));
        if (r.ok()) {
            audit.record(AuditAction.MAIL, "발송 요금표", "고침");
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/mail/send";
    }

    /** 주소 라벨 인쇄 (A4, 한 장에 16칸). 고른 건이 없으면 발송 대기 전부 */
    @GetMapping("/mail/send/labels")
    public String labels(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) List<String> ids, Model model) {
        List<Long> list = new ArrayList<>();
        if (ids != null) {
            for (String s : ids) {
                for (String p : s.split(",")) {
                    if (p.strip().matches("\\d{1,18}")) {
                        list.add(Long.parseLong(p.strip()));
                    }
                }
            }
        }
        LoginUser u = fresh(me);
        List<Map<String, Object>> items = list.isEmpty()
                ? (mail.canSettle(u) ? send.list("REQ", false, null, u) : send.list("REQ", true, null, u))
                : send.byIds(list).stream().filter(m -> mail.canSettle(u) || u.getLoginId().equals(m.get("reqBy"))).toList();
        model.addAttribute("items", items);
        model.addAttribute("fromName", org.get("orgName", "행정기관"));
        model.addAttribute("fromZip", org.get("zipCode", ""));
        model.addAttribute("fromAddr", org.get("address", ""));
        model.addAttribute("fromTel", org.get("phone", ""));
        return "mail/labels";
    }

    @GetMapping("/mail/send.csv")
    public ResponseEntity<byte[]> csv(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String status,
                                      @RequestParam(required = false) String view, @RequestParam(required = false) String q) {
        LoginUser u = fresh(me);
        boolean mine = "mine".equals(view) || !mail.canSettle(u);
        Csv csv = Csv.of("번호", "요청한 때", "요청 부서", "요청한 사람", "종류", "받는 분", "우편번호", "주소", "상세 주소", "전화", "내용물", "문서번호", "통수",
                "상태", "업체", "등기·송장 번호", "발송한 때", "요금", "부과 상태", "반송 사유", "무게(g)");
        for (Map<String, Object> r : send.list("ALL".equals(status) ? null : status, mine, q, u)) {
            csv.row(r.get("id"), str(r.get("requestedAt")), r.get("reqDept"), r.get("reqName"), r.get("kind"), r.get("toName"), r.get("toZip"),
                    r.get("toAddr"), r.get("toAddr2"), r.get("toTel"), r.get("contents"), r.get("docNo"), r.get("qty"), r.get("statusLabel"),
                    r.get("carrier"), r.get("trackingNo"), str(r.get("sentAt")),
                    r.get("fee") == null ? null : ((Number) r.get("fee")).longValue(), r.get("chargeStatusLabel"), r.get("returnReason"), r.get("weightG"));
        }
        return csv.download(YearMonth.now() + "_우편택배_발송대장.csv");
    }

    private static String str(Object t) {
        return t == null ? "" : t.toString().replace('T', ' ');
    }
}
