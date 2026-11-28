package egovframework.haengjeongnuli.cmm.secapp;

import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 올리기 크기: 안티바이러스 설치 파일만 300MB 까지, 그 밖의 모든 첨부는 전처럼 한 파일 20MB 까지.
 * (서버 전체 한도를 설치 파일에 맞춰 올렸으므로 다른 화면은 여기서 다시 막는다)
 */
@Component
public class UploadSizeGuard implements HandlerInterceptor {

    static final long DEFAULT_MAX = 20L * 1024 * 1024;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // 보안 필터가 요청을 감싸 둘 수 있으므로 안쪽의 파일 요청을 찾아 본다
        MultipartHttpServletRequest mr = org.springframework.web.util.WebUtils.getNativeRequest(request, MultipartHttpServletRequest.class);
        if (mr == null) {
            return true;
        }
        if (request.getRequestURI().matches("/admin/security-apps/\\d+/file")) {
            return true;
        }
        for (MultipartFile f : mr.getFileMap().values()) {
            if (f.getSize() > DEFAULT_MAX) {
                return tooBig(response);
            }
        }
        for (java.util.List<MultipartFile> list : mr.getMultiFileMap().values()) {
            for (MultipartFile f : list) {
                if (f.getSize() > DEFAULT_MAX) {
                    return tooBig(response);
                }
            }
        }
        return true;
    }

    private static boolean tooBig(HttpServletResponse response) throws java.io.IOException {
        response.setStatus(413);
        response.setContentType("text/html; charset=utf-8");
        response.getWriter().write("<!doctype html><html lang=\"ko\"><head><meta charset=\"utf-8\"><title>파일이 큽니다</title></head><body>"
                + "<p>첨부파일은 한 파일에 20MB 까지 올릴 수 있습니다. 이전 화면으로 돌아가 파일을 줄여 다시 올려 주세요.</p></body></html>");
        return false;
    }
}
