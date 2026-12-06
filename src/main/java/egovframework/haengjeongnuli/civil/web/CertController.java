package egovframework.haengjeongnuli.civil.web;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import egovframework.haengjeongnuli.civil.service.CertIssueVO;
import egovframework.haengjeongnuli.civil.service.CertService;
import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.audit.AuditAction;
import egovframework.haengjeongnuli.cmm.audit.AuditService;

/** 민원 › 증명 발급대장 (창구 직원·관리자) */
@Controller
public class CertController {

    private final CertService certs;
    private final AuditService audit;
    private final egovframework.haengjeongnuli.civil.service.CertDocService docs;
    private final egovframework.haengjeongnuli.civil.service.PersonRegService persons;

    public CertController(CertService certs, AuditService audit, egovframework.haengjeongnuli.civil.service.CertDocService docs,
                          egovframework.haengjeongnuli.civil.service.PersonRegService persons) {
        this.certs = certs;
        this.audit = audit;
        this.docs = docs;
        this.persons = persons;
    }

    /** 한글 증명서 발급: 서식과 행정등록부의 대상자를 고르고, 신청인·용도·신분증 확인 */
    @GetMapping("/civil/certs/doc")
    public String docForm(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) Long formId,
                          @RequestParam(required = false) Long personId, @RequestParam(required = false) String q, Model model) {
        if (!certs.canUse(me)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        model.addAttribute("forms", docs.certForms());
        model.addAttribute("formId", formId);
        model.addAttribute("q", q);
        model.addAttribute("found", q == null || q.isBlank() ? List.of() : persons.search(q));
        model.addAttribute("person", personId == null ? null : persons.get(personId));
        model.addAttribute("applicantTypes", CertIssueVO.APPLICANT_TYPES);
        return "civil/cert-doc";
    }

    @PostMapping("/civil/certs/doc")
    public String docIssue(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) Long formId,
                           @RequestParam(required = false) Long personId, @RequestParam(required = false) String applicantName,
                           @RequestParam(required = false) String applicantType, @RequestParam(required = false) String purpose,
                           @RequestParam(defaultValue = "false") boolean idChecked, RedirectAttributes ra) {
        if (!certs.canUse(me)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        egovframework.haengjeongnuli.civil.service.CertDocService.Issued r = formId == null || personId == null
                ? egovframework.haengjeongnuli.civil.service.CertDocService.Issued.fail("서식과 대상자를 고르세요.")
                : docs.issue(formId, personId, applicantName, applicantType, purpose, idChecked, me);
        if (!r.ok()) {
            ra.addFlashAttribute("message", r.message());
            return "redirect:/civil/certs/doc?" + (formId == null ? "" : "formId=" + formId + "&") + (personId == null ? "" : "personId=" + personId);
        }
        audit.record(AuditAction.CERT_DOC, "증명 " + r.issueNo(), r.fileName());
        ra.addFlashAttribute("message", r.message());
        return "redirect:/civil/certs/doc/" + r.issueNo();
    }

    /** 발급한 증명서: PDF 미리보기·인쇄·내려받기 */
    @GetMapping("/civil/certs/doc/{no}")
    public String docView(@AuthenticationPrincipal LoginUser me, @org.springframework.web.bind.annotation.PathVariable String no, Model model) {
        if (!certs.canUse(me)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        CertIssueVO v = certs.find(no);
        if (v == null || !docs.hasPdf(v.getIssueNo())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        model.addAttribute("v", v);
        model.addAttribute("fileName", docs.fileName(v));
        return "civil/cert-pdf";
    }

    /** 증명서 PDF. download=true 면 내려받기, 아니면 브라우저에서 열기(인쇄용) */
    @GetMapping("/civil/certs/doc/{no}/pdf")
    public org.springframework.http.ResponseEntity<byte[]> docPdf(@AuthenticationPrincipal LoginUser me, @org.springframework.web.bind.annotation.PathVariable String no,
                                                                  @RequestParam(defaultValue = "false") boolean download) {
        if (!certs.canUse(me)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        CertIssueVO v = certs.find(no);
        byte[] pdf = v == null ? null : docs.pdf(v.getIssueNo());
        if (pdf == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        String name = docs.fileName(v);
        if (download) {
            audit.record(AuditAction.CERT_DOC, "증명 내려받기 " + v.getIssueNo(), name);
        }
        String encoded = java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        (download ? "attachment" : "inline") + "; filename=\"certificate.pdf\"; filename*=UTF-8''" + encoded)
                .header("X-Issue-No", v.getIssueNo())
                .header(org.springframework.http.HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    /** 문서확인번호로 진위확인: 발급 사실·종류·발급일과 가린 이름만 보여 준다 */
    @GetMapping("/civil/certs/verify")
    public String verify(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String no, Model model) {
        CertIssueVO v = lookup(me, no, model);
        if (no != null && !no.isBlank()) {
            audit.record(AuditAction.CERT_VERIFY, "진위확인 " + no.trim(), v == null ? "없음" : "있음");
        }
        return "civil/cert-verify";
    }

    /** 받은 증명서 PDF 파일이 보관된 원본과 같은 파일인지 (내용 지문 SHA-256 비교) */
    @PostMapping("/civil/certs/verify")
    public String verifyFile(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String no,
                             @RequestParam(required = false) org.springframework.web.multipart.MultipartFile file, Model model) throws java.io.IOException {
        CertIssueVO v = lookup(me, no, model);
        if (v == null) {
            return "civil/cert-verify";
        }
        if (file == null || file.isEmpty()) {
            model.addAttribute("fileMessage", "확인할 PDF 파일을 고르세요.");
            return "civil/cert-verify";
        }
        if (file.getSize() > 20L * 1024 * 1024) {
            model.addAttribute("fileMessage", "20MB 넘는 파일은 증명서 PDF 가 아닙니다.");
            return "civil/cert-verify";
        }
        byte[] hash;
        try (java.io.InputStream in = file.getInputStream()) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
            hash = md.digest();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        Boolean same = docs.sameAsOriginal(v.getIssueNo(), hash);
        model.addAttribute("fileChecked", true);
        model.addAttribute("fileMatched", same);
        audit.record(AuditAction.CERT_VERIFY, "파일 진본확인 " + v.getIssueNo(), same == null ? "원본 없음" : same ? "같음" : "다름");
        return "civil/cert-verify";
    }

    private CertIssueVO lookup(LoginUser me, String no, Model model) {
        model.addAttribute("no", no);
        if (no == null || no.isBlank()) return null;
        CertIssueVO v = certs.find(no.trim());
        model.addAttribute("checked", true);
        model.addAttribute("hit", v);
        if (v != null) {
            model.addAttribute("maskedName", mask(v.getApplicantName()));
            egovframework.haengjeongnuli.civil.service.PersonVO p = v.getRegNo() == null ? null : persons.byRegNo(v.getRegNo());
            model.addAttribute("maskedSubject", p == null ? null : mask(p.getName()));
            model.addAttribute("issuedBy", v.getMemberId() != null ? "인터넷 발급" : "창구 발급");
            boolean has = docs.hasPdf(v.getIssueNo());
            model.addAttribute("hasOriginal", has);
            model.addAttribute("canViewOriginal", has && certs.canUse(me));
        }
        return v;
    }

    static String mask(String name) {
        if (name == null || name.isEmpty()) return "";
        if (name.length() == 1) return "*";
        if (name.length() == 2) return name.charAt(0) + "*";
        return name.charAt(0) + "*".repeat(name.length() - 2) + name.charAt(name.length() - 1);
    }

    @GetMapping("/civil/certs")
    public String list(@AuthenticationPrincipal LoginUser me,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day, Model model) {
        if (!certs.canUse(me)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        LocalDate d = day == null || day.isAfter(LocalDate.now()) ? LocalDate.now() : day;
        List<CertIssueVO> rows = certs.ofDay(d);
        model.addAttribute("day", d);
        model.addAttribute("rows", rows);
        model.addAttribute("pdfNos", rows.stream().map(CertIssueVO::getIssueNo).filter(docs::hasPdf).collect(java.util.stream.Collectors.toSet()));
        model.addAttribute("totalCopies", rows.stream().mapToInt(CertIssueVO::getCopies).sum());
        model.addAttribute("totalFee", rows.stream().mapToLong(CertIssueVO::getFee).sum());
        model.addAttribute("fees", CertIssueVO.FEES);
        model.addAttribute("applicantTypes", CertIssueVO.APPLICANT_TYPES);
        return "civil/certs";
    }

    /** 증명 발급 일계표(day) 또는 월계표(month=yyyy-MM): 발급 목록과 종류별 합계 */
    @GetMapping("/civil/certs.csv")
    public org.springframework.http.ResponseEntity<byte[]> csv(@AuthenticationPrincipal LoginUser me,
                                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day,
                                                              @RequestParam(required = false) String month) {
        if (!certs.canUse(me)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        LocalDate from;
        LocalDate to;
        String label;
        if (month != null && month.matches("\\d{4}-\\d{2}")) {
            from = LocalDate.parse(month + "-01");
            to = from.plusMonths(1);
            label = month + "_월계표";
        } else {
            from = day == null ? LocalDate.now() : day;
            to = from.plusDays(1);
            label = from + "_일계표";
        }
        List<CertIssueVO> rows = certs.between(from, to);
        egovframework.haengjeongnuli.cmm.text.Csv csv = egovframework.haengjeongnuli.cmm.text.Csv.of(
                "발급번호", "발급일시", "증명 종류", "신청인", "신청인 구분", "용도", "통수", "수수료", "면제 사유", "발급자");
        java.util.Map<String, long[]> byType = new java.util.TreeMap<>();
        for (CertIssueVO r : rows) {
            csv.row(r.getIssueNo(), r.getIssuedAt().toString().replace('T', ' '), r.getCertType(), r.getApplicantName(),
                    r.getApplicantType(), r.getPurpose(), r.getCopies(), r.getFee(), r.getExemptReason(), r.getIssuedName());
            long[] t = byType.computeIfAbsent(r.getCertType(), k -> new long[3]);
            t[0]++;
            t[1] += r.getCopies();
            t[2] += r.getFee();
        }
        csv.row();
        csv.row("종류별 합계", "", "증명 종류", "", "", "건수", "통수", "수수료");
        long[] all = new long[3];
        for (java.util.Map.Entry<String, long[]> e : byType.entrySet()) {
            csv.row("", "", e.getKey(), "", "", e.getValue()[0], e.getValue()[1], e.getValue()[2]);
            for (int i = 0; i < 3; i++) {
                all[i] += e.getValue()[i];
            }
        }
        csv.row("합계", "", "", "", "", all[0], all[1], all[2]);
        audit.record(AuditAction.CERT_EXPORT, label, rows.size() + "건");
        return csv.download("증명발급_" + label + ".csv");
    }

    @PostMapping("/civil/certs")
    public String issue(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String certType,
                        @RequestParam(required = false) String applicantName, @RequestParam(required = false) String applicantType,
                        @RequestParam(required = false) String purpose, @RequestParam(required = false) Integer copies,
                        @RequestParam(defaultValue = "false") boolean idChecked, @RequestParam(defaultValue = "false") boolean exempt,
                        @RequestParam(required = false) String exemptReason, RedirectAttributes ra) {
        if (!certs.canUse(me)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        CertService.Result r = certs.issue(certType, applicantName, applicantType, purpose, copies, idChecked, exempt, exemptReason, me);
        if (r.ok()) {
            audit.record(AuditAction.CERT_ISSUE, "증명 " + r.issueNo(), certType + " " + copies + "통");
        }
        ra.addFlashAttribute("message", r.message());
        return "redirect:/civil/certs";
    }
}
