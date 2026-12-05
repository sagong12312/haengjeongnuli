package egovframework.haengjeongnuli.security;

import java.time.Instant;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.user.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/** 로그인 인증서: 열흘마다 서명, 첫 로그인 때 등록, 분실 시 재발급, 내 인증서, 관리자 재발급 코드·폐기 */
@Controller
public class LoginCertController {

    static final int MAX_FAILS = 5;

    private final LoginCertService certs;
    private final UserService users;

    public LoginCertController(LoginCertService certs, UserService users) {
        this.certs = certs;
        this.users = users;
    }

    private static String challenge(HttpSession s) {
        String c = LoginCertService.newChallenge();
        s.setAttribute(LoginCertService.CHALLENGE, c);
        return c;
    }

    private static void done(HttpSession s) {
        s.removeAttribute(LoginCertService.PENDING);
        s.removeAttribute(LoginCertService.PENDING_AT);
        s.removeAttribute(LoginCertService.CHALLENGE);
        s.removeAttribute(LoginCertService.FAILS);
        s.removeAttribute(LoginCertService.RECOVER_OK);
        s.setAttribute(LoginCertService.OK_AT, Instant.now());
    }

    @GetMapping("/login/cert")
    public String page(@AuthenticationPrincipal LoginUser me, HttpSession session, Model model) {
        Object mode = session.getAttribute(LoginCertService.PENDING);
        if (mode == null) {
            return "redirect:/";
        }
        model.addAttribute("mode", mode);
        model.addAttribute("loginId", me.getLoginId());
        model.addAttribute("userName", me.getUserName());
        model.addAttribute("challenge", challenge(session));
        model.addAttribute("days", certs.days());
        model.addAttribute("recover", Boolean.TRUE.equals(session.getAttribute(LoginCertService.RECOVER_OK)));
        model.addAttribute("info", certs.active(me.getLoginId()));
        return "user/login-cert";
    }

    /** 서명 확인. 화면 스크립트가 JSON 으로 결과를 받는다 */
    @PostMapping("/login/cert/verify")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> verify(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String signature,
                                                      HttpServletRequest request) {
        HttpSession s = request.getSession(false);
        if (s == null || !LoginCertService.MODE_VERIFY.equals(s.getAttribute(LoginCertService.PENDING))) {
            return ResponseEntity.ok(Map.of("ok", true, "next", "/"));
        }
        String ch = (String) s.getAttribute(LoginCertService.CHALLENGE);
        LoginCertService.Result r = certs.verifyLogin(me, ch, signature);
        if (r.ok()) {
            done(s);
            return ResponseEntity.ok(Map.of("ok", true, "next", "/"));
        }
        int fails = s.getAttribute(LoginCertService.FAILS) instanceof Integer i ? i + 1 : 1;
        if (fails >= MAX_FAILS) {
            SecurityWeb.logout(request);
            return ResponseEntity.ok(Map.of("ok", false, "next", "/login?error=cert", "message", "인증서 확인에 " + MAX_FAILS + "번 실패해 로그아웃했습니다."));
        }
        s.setAttribute(LoginCertService.FAILS, fails);
        return ResponseEntity.ok(Map.of("ok", false, "challenge", challenge(s),
                "message", r.message() + " (" + (MAX_FAILS - fails) + "번 더 틀리면 로그아웃)"));
    }

    /** 새 인증서 등록 (공개키 + 일련번호 + 새 개인키로 한 서명) */
    @PostMapping("/login/cert/register")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> register(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String serial,
                                                        @RequestParam(required = false) String x, @RequestParam(required = false) String y,
                                                        @RequestParam(required = false) String signature, HttpServletRequest request) {
        HttpSession s = request.getSession(false);
        if (s == null || !LoginCertService.MODE_REGISTER.equals(s.getAttribute(LoginCertService.PENDING))) {
            return ResponseEntity.ok(Map.of("ok", false, "message", "인증서 등록 단계가 아닙니다. 다시 로그인하세요.", "next", "/login"));
        }
        boolean recover = Boolean.TRUE.equals(s.getAttribute(LoginCertService.RECOVER_OK));
        String ch = (String) s.getAttribute(LoginCertService.CHALLENGE);
        LoginCertService.Result r = certs.register(me, serial, x, y, ch, signature,
                s.getAttribute("cert.reason") instanceof String why ? why : null, recover);
        if (r.ok()) {
            s.removeAttribute("cert.reason");
            done(s);
            return ResponseEntity.ok(Map.of("ok", true, "message", r.message(), "next", "/mypage/cert"));
        }
        return ResponseEntity.ok(Map.of("ok", false, "message", r.message(), "challenge", challenge(s)));
    }

    /** 인증서를 잃어버렸을 때: 재발급 코드 또는 OTP */
    @GetMapping("/login/cert/recover")
    public String recoverForm(@AuthenticationPrincipal LoginUser me, HttpSession session, Model model) {
        if (session.getAttribute(LoginCertService.PENDING) == null) {
            return "redirect:/";
        }
        model.addAttribute("otp", certs.otpEnabled(me.getLoginId()));
        return "user/cert-recover";
    }

    @PostMapping("/login/cert/recover")
    public String recover(@AuthenticationPrincipal LoginUser me, @RequestParam(required = false) String code,
                          @RequestParam(required = false) String otp, HttpServletRequest request, Model model) {
        HttpSession s = request.getSession(false);
        if (s == null || s.getAttribute(LoginCertService.PENDING) == null) {
            return "redirect:/";
        }
        boolean ok = (code != null && !code.isBlank() && certs.useRecoveryCode(me.getLoginId(), code))
                || (otp != null && !otp.isBlank() && certs.useOtp(me.getLoginId(), otp));
        if (ok) {
            s.setAttribute(LoginCertService.PENDING, LoginCertService.MODE_REGISTER);
            s.setAttribute(LoginCertService.RECOVER_OK, Boolean.TRUE);
            s.setAttribute("cert.reason", "분실 재발급");
            s.removeAttribute(LoginCertService.FAILS);
            return "redirect:/login/cert";
        }
        int fails = s.getAttribute(LoginCertService.FAILS) instanceof Integer i ? i + 1 : 1;
        if (fails >= MAX_FAILS) {
            SecurityWeb.logout(request);
            return "redirect:/login?error=cert";
        }
        s.setAttribute(LoginCertService.FAILS, fails);
        model.addAttribute("otp", certs.otpEnabled(me.getLoginId()));
        model.addAttribute("error", "재발급 코드나 인증 번호가 맞지 않거나 기한이 지났습니다. (" + (MAX_FAILS - fails) + "번 더 틀리면 로그아웃)");
        return "user/cert-recover";
    }

    /* ---------------------------------------------------------------- 내 인증서 */

    @GetMapping("/mypage/cert")
    public String mine(@AuthenticationPrincipal LoginUser me, HttpSession session, Model model) {
        LoginCertService.CertInfo c = certs.active(me.getLoginId());
        model.addAttribute("info", c);
        model.addAttribute("nextDue", certs.nextDue(c));
        model.addAttribute("days", certs.days());
        model.addAttribute("enabled", certs.enabled());
        model.addAttribute("history", certs.history(me.getLoginId()));
        model.addAttribute("canReplace", session.getAttribute(LoginCertService.OK_AT) instanceof Instant at
                && at.isAfter(Instant.now().minusSeconds(1800)));
        return "user/my-cert";
    }

    /** 인증서 교체: 이 세션에서 30분 안에 인증서로 확인했으면 바로 새로 만든다 */
    @PostMapping("/mypage/cert/replace")
    public String replace(HttpSession session, RedirectAttributes ra) {
        if (!(session.getAttribute(LoginCertService.OK_AT) instanceof Instant at) || at.isBefore(Instant.now().minusSeconds(1800))) {
            ra.addFlashAttribute("message", "인증서를 바꾸려면 로그아웃 뒤 다시 로그인해 인증서로 확인하거나, 관리자에게 재발급 코드를 받으세요.");
            return "redirect:/mypage/cert";
        }
        session.setAttribute(LoginCertService.PENDING, LoginCertService.MODE_REGISTER);
        session.setAttribute(LoginCertService.PENDING_AT, Instant.now());
        session.setAttribute(LoginCertService.RECOVER_OK, Boolean.TRUE);
        session.setAttribute("cert.reason", "교체");
        return "redirect:/login/cert";
    }

    /* ---------------------------------------------------------------- 관리자 */

    private LoginUser user(long userId) {
        return users.list().stream().filter(x -> x.getUserId() == userId).findFirst().orElse(null);
    }

    @PostMapping("/admin/users/{userId:\\d+}/cert-code")
    public String code(@AuthenticationPrincipal LoginUser me, @PathVariable long userId, RedirectAttributes ra) {
        LoginUser u = user(userId);
        String code = u == null ? null : certs.recoveryCode(u.getLoginId(), me);
        ra.addFlashAttribute("message", code == null ? "직원을 찾을 수 없습니다."
                : u.getUserName() + "(" + u.getLoginId() + ")의 인증서 재발급 코드: " + code
                        + " — 24시간 안에 한 번만 쓸 수 있습니다. 본인에게 직접 전하고 이 화면을 닫으세요 (다시 볼 수 없습니다).");
        return "redirect:/admin/users";
    }

    @PostMapping("/admin/users/{userId:\\d+}/cert-revoke")
    public String revoke(@AuthenticationPrincipal LoginUser me, @PathVariable long userId, RedirectAttributes ra) {
        LoginUser u = user(userId);
        ra.addFlashAttribute("message", u == null ? "직원을 찾을 수 없습니다." : certs.revoke(u.getLoginId(), "관리자 폐기(분실 등)", me).message());
        return "redirect:/admin/users";
    }
}
