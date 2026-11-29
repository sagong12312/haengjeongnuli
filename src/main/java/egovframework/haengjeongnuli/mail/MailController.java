package egovframework.haengjeongnuli.mail;

import java.time.YearMonth;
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
import egovframework.haengjeongnuli.cmm.text.Csv;
import egovframework.haengjeongnuli.user.service.UserService;

/** 우편·택배 수령과 부과 화면 */
@Controller
public class MailController {

    private final MailService mail;
    private final UserService users;
    private final AuditService audit;
    private final MailSendService send;

    public MailController(MailService mail, UserService users, AuditService audit, MailSendService send) {
        this.mail = mail;
        this.users = users;
        this.audit = audit;
        this.send = send;
    }

    private LoginUser fresh(LoginUser me) {
        LoginUser u = users.findByLoginId(me.getLoginId());
        return u == null ? me : u;
    }

    private static YearMonth ym(String s) {
        try {
            YearMonth m = s == null || s.isBlank() ? YearMonth.now() : YearMonth.parse(s);
            return m.isBefore(YearMonth.now().minusYears(5)) || m.isAfter(YearMonth.now().plusMonths(1)) ? YearMonth.now() : m;
        } catch (java.time.format.DateTimeParseException e) {
            return YearMonth.now();
        }
    }

    @GetMapping("/mail")
    public String list(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String status,
                       @RequestParam(required = false) String view, @RequestParam(required = false) String q, Model model) {
        LoginUser u = fresh(me);
        boolean mine = "mine".equals(view);
        model.addAttribute("items", mail.list(status == null ? (mine ? null : "WAIT") : status, mine, q, u));
        model.addAttribute("status", status == null ? (mine ? "" : "WAIT") : status);
        model.addAttribute("view", mine ? "mine" : "");
        model.addAttribute("q", q == null ? "" : q);
        model.addAttribute("kinds", MailService.KINDS);
        model.addAttribute("carriers", MailService.CARRIERS);
        model.addAttribute("chargeKinds", MailService.CHARGE_KINDS);
        model.addAttribute("statuses", MailService.STATUS);
        model.addAttribute("staff", users.list().stream().filter(LoginUser::isEnabled)
                .sorted((a, b) -> (a.dept() + a.getUserName()).compareTo(b.dept() + b.getUserName())).toList());
        model.addAttribute("canSettle", mail.canSettle(u));
        model.addAttribute("managerDept", mail.getManagerDept());
        model.addAttribute("sendWaiting", send.waiting());
        return "mail/list";
    }

    @PostMapping("/mail")
    public String register(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String kind,
                           @RequestParam(required = false) String carrier, @RequestParam(required = false) String trackingNo,
                           @RequestParam(required = false) String sender, @RequestParam(required = false) String recipientId,
                           @RequestParam(required = false) String recipientName, @RequestParam(required = false) String storePlace,
                           @RequestParam(required = false) String chargeKind, @RequestParam(required = false) String chargeAmount,
                           @RequestParam(required = false) String memo, RedirectAttributes ra) {
        MailService.Result r = mail.register(kind, carrier, trackingNo, sender, recipientId, recipientName, storePlace, chargeKind, chargeAmount, memo,
                fresh(me));
        if (r.ok()) {
            audit.record(AuditAction.MAIL, "우편 " + r.id(), "등록: " + kind);
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/mail";
    }

    @PostMapping("/mail/{id:\\d+}/{action:pick|return}")
    public String close(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @PathVariable String action,
                        @RequestParam(required = false) String byName, @RequestParam(required = false) String back, RedirectAttributes ra) {
        MailService.Result r = mail.close(id, action, byName, fresh(me));
        if (r.ok()) {
            audit.record(AuditAction.MAIL, "우편 " + id, "pick".equals(action) ? "수령" : "반송");
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/mail" + ("mine".equals(back) ? "?view=mine" : "");
    }

    @GetMapping("/mail/charges")
    public String charges(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String ym,
                          @RequestParam(required = false) String dept, Model model) {
        YearMonth m = ym(ym);
        model.addAttribute("ym", m);
        model.addAttribute("prev", m.minusMonths(1));
        model.addAttribute("next", m.plusMonths(1));
        model.addAttribute("dept", dept == null ? "" : dept);
        model.addAttribute("data", mail.monthly(m, dept));
        Map<String, Object> sd = send.monthly(m, dept);
        model.addAttribute("sendData", sd);
        // 부서별: 받은 우편 부과 + 발송 요금을 한 줄로
        Map<String, Map<String, Object>> merged = new java.util.TreeMap<>();
        long billed = 0;
        long settled = 0;
        for (String src : new String[] {"recv", "send"}) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> rows = (List<Map<String, Object>>) ("recv".equals(src) ? mail.monthly(m, dept) : sd).get("byDept");
            for (Map<String, Object> r : rows) {
                Map<String, Object> t = merged.computeIfAbsent(String.valueOf(r.get("dept")), k -> {
                    Map<String, Object> x = new java.util.LinkedHashMap<>();
                    x.put("dept", k);
                    for (String f : new String[] {"n", "billed", "settled", "waived", "recvBilled", "sendBilled"}) {
                        x.put(f, 0L);
                    }
                    return x;
                });
                for (String f : new String[] {"n", "billed", "settled", "waived"}) {
                    t.put(f, (Long) t.get(f) + ((Number) r.get(f)).longValue());
                }
                String key = "recv".equals(src) ? "recvBilled" : "sendBilled";
                t.put(key, (Long) t.get(key) + ((Number) r.get("billed")).longValue());
                billed += ((Number) r.get("billed")).longValue();
                settled += ((Number) r.get("settled")).longValue();
            }
        }
        model.addAttribute("byDept", new java.util.ArrayList<>(merged.values()));
        model.addAttribute("billedAll", billed);
        model.addAttribute("settledAll", settled);
        model.addAttribute("canSettle", mail.canSettle(fresh(me)));
        model.addAttribute("managerDept", mail.getManagerDept());
        return "mail/charges";
    }

    @PostMapping("/mail/charges/settle")
    public String settle(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String ym, @RequestParam(required = false) String dept,
                         RedirectAttributes ra) {
        YearMonth m = ym(ym);
        MailSendService.Result r = send.settleDept(m, dept, fresh(me));
        if (r.ok()) {
            audit.record(AuditAction.MAIL, "부과 " + m + " " + dept, "정산");
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/mail/charges?ym=" + m;
    }

    @PostMapping("/mail/{id:\\d+}/waive")
    public String waive(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @RequestParam(required = false) String reason,
                        @RequestParam(required = false) String ym, RedirectAttributes ra) {
        MailService.Result r = mail.waive(id, reason, fresh(me));
        if (r.ok()) {
            audit.record(AuditAction.MAIL, "우편 " + id, "부과 면제: " + reason);
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/mail/charges?ym=" + ym(ym);
    }

    @GetMapping("/mail/charges.csv")
    public ResponseEntity<byte[]> chargesCsv(@RequestParam(required = false) String ym, @RequestParam(required = false) String dept) {
        YearMonth m = ym(ym);
        Csv csv = Csv.of("번호", "받은 날", "종류", "업체", "등기·송장 번호", "보낸 곳", "받는 사람", "부서", "부과 종류", "금액", "부과 상태", "정산·면제", "처리한 사람");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) mail.monthly(m, dept).get("items");
        for (Map<String, Object> r : items) {
            csv.row(r.get("id"), r.get("receivedAt") == null ? "" : r.get("receivedAt").toString().replace('T', ' '), r.get("kind"), r.get("carrier"),
                    r.get("trackingNo"), r.get("sender"), r.get("recipientName"), r.get("recipientDept"), r.get("chargeKind"),
                    r.get("chargeAmount") == null ? null : ((Number) r.get("chargeAmount")).longValue(), r.get("chargeStatusLabel"),
                    r.get("chargeNote"), r.get("settledBy"));
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sent = (List<Map<String, Object>>) send.monthly(m, dept).get("items");
        for (Map<String, Object> r : sent) {
            csv.row("발송 " + r.get("id"), r.get("sentAt") == null ? "" : r.get("sentAt").toString().replace('T', ' '), r.get("kind"), r.get("carrier"),
                    r.get("trackingNo"), r.get("reqDept") + " (보냄)", r.get("toName"), r.get("reqDept"), "발송 요금",
                    r.get("fee") == null ? null : ((Number) r.get("fee")).longValue(), r.get("chargeStatusLabel"), r.get("chargeNote"), r.get("settledBy"));
        }
        return csv.download(m + "_우편택배_부과.csv");
    }
}
