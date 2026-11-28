package egovframework.haengjeongnuli.cmm.secapp;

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

/** 안티바이러스 프로그램 설치 안내 (직원), 항목 관리·확인 현황 (관리자, /admin/** ) */
@Controller
public class SecurityAppController {

    private final SecurityAppService apps;
    private final AuditService audit;

    @org.springframework.beans.factory.annotation.Autowired
    private SecurityAppFiles files;

    @org.springframework.beans.factory.annotation.Autowired
    private egovframework.haengjeongnuli.security.SecurityWeb.Reauth reauth;

    public SecurityAppController(SecurityAppService apps, AuditService audit) {
        this.apps = apps;
        this.audit = audit;
    }

    @GetMapping("/security-apps")
    public String list(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String required, Model model) {
        model.addAttribute("apps", apps.forUser(me.getLoginId()));
        model.addAttribute("blocked", apps.pending(me.getLoginId()) > 0);
        return "cmm/security-apps";
    }

    @PostMapping("/security-apps/{id:\\d+}/ack")
    public String ack(@AuthenticationPrincipal LoginUser me, @PathVariable long id, RedirectAttributes ra) {
        if (apps.ack(id, me.getLoginId())) {
            SecurityAppVO a = apps.get(id);
            audit.record(AuditAction.SECURITY_APP_ACK, "안티바이러스 프로그램 " + id, a.getName() + " 판 " + a.getVersion());
            ra.addFlashAttribute("message", a.getName() + " 설치를 확인했습니다."
                    + (apps.pending(me.getLoginId()) == 0 ? " 이제 행정누리를 쓸 수 있습니다." : ""));
        } else {
            ra.addFlashAttribute("message", "안내 중인 항목이 아닙니다.");
        }
        return "redirect:/security-apps";
    }

    /** 직원: 설치 파일 바로 받기 (직원 PC 용으로 안내 중인 것만, 관리자는 모두) */
    @GetMapping("/security-apps/{id:\\d+}/file")
    public org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> download(@AuthenticationPrincipal LoginUser me,
                                                                                                    @PathVariable long id) {
        SecurityAppVO a = apps.get(id);
        boolean forStaff = a != null && "Y".equals(a.getUseYn()) && !"CITIZEN".equals(a.getTarget());
        if (a == null || !a.isHasFile() || !(forStaff || me.isAdmin())) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        }
        audit.record(AuditAction.SECURITY_APP_ACK, "안티바이러스 프로그램 " + id, "설치 파일 받기: " + a.getFileName());
        return fileResponse(a, files);
    }

    static org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> fileResponse(SecurityAppVO a, SecurityAppFiles files) {
        java.nio.file.Path p = files.resolve(a.getFileStored());
        if (!java.nio.file.Files.exists(p)) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        }
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.APPLICATION_OCTET_STREAM)
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, org.springframework.http.ContentDisposition.attachment()
                        .filename(a.getFileName(), java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("X-File-SHA256", a.getFileSha256() == null ? "" : a.getFileSha256())
                .contentLength(a.getFileSize() == null ? 0 : a.getFileSize())
                .body(new org.springframework.core.io.FileSystemResource(p));
    }

    @PostMapping("/admin/security-apps/{id:\\d+}/file")
    public String uploadFile(@AuthenticationPrincipal LoginUser me, @PathVariable long id,
                             @RequestParam(value = "file", required = false) org.springframework.web.multipart.MultipartFile file, RedirectAttributes ra) {
        String problem = files.store(id, file, me.getLoginId());
        if (problem == null) {
            SecurityAppVO a = apps.get(id);
            audit.record(AuditAction.SECURITY_APP_SAVE, "안티바이러스 프로그램 " + id, "설치 파일 올림: " + a.getFileName() + " SHA-256 " + a.getFileSha256());
        }
        ra.addFlashAttribute("message", problem == null ? "설치 파일을 올렸습니다. 직원·민원인이 파일로 바로 받을 수 있습니다." : problem);
        return "redirect:/admin/security-apps";
    }

    @PostMapping("/admin/security-apps/{id:\\d+}/file/delete")
    public String deleteFile(@AuthenticationPrincipal LoginUser me, @PathVariable long id, RedirectAttributes ra) {
        boolean ok = files.remove(id, me.getLoginId());
        if (ok) {
            audit.record(AuditAction.SECURITY_APP_SAVE, "안티바이러스 프로그램 " + id, "설치 파일 지움");
        }
        ra.addFlashAttribute("message", ok ? "설치 파일을 지웠습니다. 사이트 주소로만 안내합니다." : "올린 파일이 없습니다.");
        return "redirect:/admin/security-apps";
    }

    @GetMapping("/admin/security-apps")
    public String admin(@RequestParam(required = false) Long app, @RequestParam(required = false) Long edit, Model model,
                        jakarta.servlet.http.HttpSession session) {
        model.addAttribute("apps", apps.all());
        // 파일 올리기는 비밀번호 확인 뒤 이어서 할 수 없으므로(파일은 다시 골라야 함) 미리 알려 준다
        model.addAttribute("needReauth", !reauth.fresh(session));
        model.addAttribute("reauthMinutes", reauth.minutes());
        model.addAttribute("activeUsers", apps.activeUsers());
        if (app != null && apps.get(app) != null) {
            model.addAttribute("target", apps.get(app));
            model.addAttribute("notAcked", apps.notAcked(app));
        }
        model.addAttribute("editing", edit == null ? null : apps.get(edit));
        return "cmm/admin-security-apps";
    }

    @PostMapping("/admin/security-apps")
    public String save(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) Long appId,
                       @RequestParam(required = false) String name, @RequestParam(required = false) String purpose,
                       @RequestParam(required = false) String guide, @RequestParam(required = false) String url,
                       @RequestParam(defaultValue = "false") boolean required, @RequestParam(required = false) Integer sortNo,
                       @RequestParam(required = false) String target, @RequestParam(required = false) String checkUrl,
                       @RequestParam(value = "file", required = false) org.springframework.web.multipart.MultipartFile file,
                       RedirectAttributes ra) {
        java.util.Set<Long> before = new java.util.HashSet<>();
        apps.all().forEach(x -> before.add(x.getAppId()));
        String problem = apps.save(appId, name, purpose, guide, url, required, sortNo, target, checkUrl, me.getLoginId());
        if (problem != null) {
            ra.addFlashAttribute("message", problem);
            return "redirect:/admin/security-apps";
        }
        audit.record(AuditAction.SECURITY_APP_SAVE, "안티바이러스 프로그램 " + (appId == null ? "새 항목" : appId), name + " " + (url == null ? "" : url));
        String msg = "저장했습니다: " + name;
        if (file != null && !file.isEmpty()) {
            Long id = appId;
            if (id == null) {
                id = apps.all().stream().map(SecurityAppVO::getAppId).filter(x -> !before.contains(x)).findFirst().orElse(null);
            }
            String fp = id == null ? "설치 파일을 붙일 항목을 찾지 못했습니다." : files.store(id, file, me.getLoginId());
            if (fp == null) {
                SecurityAppVO a = apps.get(id);
                audit.record(AuditAction.SECURITY_APP_SAVE, "안티바이러스 프로그램 " + id, "설치 파일 올림: " + a.getFileName() + " SHA-256 " + a.getFileSha256());
                msg += " · 설치 파일도 올렸습니다 (" + a.getFileName() + "). 직원·민원인이 ② 파일로 바로 받을 수 있습니다.";
            } else {
                msg += " · 설치 파일은 올리지 못했습니다: " + fp;
            }
        }
        ra.addFlashAttribute("message", msg);
        return "redirect:/admin/security-apps";
    }

    @PostMapping("/admin/security-apps/{id:\\d+}/{action:bump|use|stop}")
    public String action(@AuthenticationPrincipal LoginUser me, @PathVariable long id, @PathVariable String action, RedirectAttributes ra) {
        boolean ok = switch (action) {
            case "bump" -> apps.bump(id, me.getLoginId());
            case "use" -> apps.setUse(id, true, me.getLoginId());
            default -> apps.setUse(id, false, me.getLoginId());
        };
        if (ok) {
            audit.record(AuditAction.SECURITY_APP_SAVE, "안티바이러스 프로그램 " + id, action);
        }
        ra.addFlashAttribute("message", !ok ? "없는 항목입니다." : switch (action) {
            case "bump" -> "모든 직원에게 다시 설치·확인을 요청했습니다.";
            case "use" -> "다시 안내합니다.";
            default -> "안내를 멈췄습니다.";
        });
        return "redirect:/admin/security-apps";
    }
}
