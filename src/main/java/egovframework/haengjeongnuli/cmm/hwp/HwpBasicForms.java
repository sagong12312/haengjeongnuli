package egovframework.haengjeongnuli.cmm.hwp;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import egovframework.haengjeongnuli.cmm.LoginUser;

/**
 * 기본 한글 서식 (forms/basic/*.hwp): 처음 켤 때 서식함에 없으면 넣는다. 관리자가 지우거나 멈춘 서식은 다시 넣지 않는다(이름으로 확인).
 * 시정명령서·시정권고서·처리요청서·처리서 (기관에서 받은 양식).
 */
@Component
public class HwpBasicForms implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(HwpBasicForms.class);

    /** 파일 이름(영문, 어느 PC에서도 깨지지 않게) → 서식 이름 */
    static final java.util.Map<String, String> NAMES = java.util.Map.of(
            "correction-order.hwp", "시정명령서",
            "correction-advice.hwp", "시정권고서",
            "process-request.hwp", "처리요청서",
            "process-result.hwp", "처리서");

    private final HwpFormService forms;

    public HwpBasicForms(HwpFormService forms) {
        this.forms = forms;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath*:forms/basic/*.hwp");
            Set<String> have = forms.list(false).stream().map(HwpFormVO::getName).collect(Collectors.toSet());
            LoginUser system = new LoginUser();
            system.setLoginId("system");
            system.setUserName("행정누리");
            for (Resource r : files) {
                String file = r.getFilename();
                if (file == null) {
                    continue;
                }
                String name = NAMES.get(file);
                if (name == null) {
                    continue;
                }
                if (have.contains(name)) {
                    continue;
                }
                byte[] bytes;
                try (InputStream in = r.getInputStream()) {
                    bytes = in.readAllBytes();
                }
                HwpFormService.Result res = forms.upload(name, "민원", new Bytes(name + ".hwp", bytes), system);
                log.info("기본 서식 {}: {}", name, res.message());
            }
        } catch (Exception e) {
            log.warn("기본 서식을 넣지 못했습니다: {}", e.getMessage());
        }
    }

    /** 메모리에 있는 파일 (서식 올리기 처리를 그대로 쓰려고) */
    record Bytes(String name, byte[] bytes) implements MultipartFile {
        @Override public String getName() { return "file"; }
        @Override public String getOriginalFilename() { return name; }
        @Override public String getContentType() { return "application/x-hwp"; }
        @Override public boolean isEmpty() { return bytes.length == 0; }
        @Override public long getSize() { return bytes.length; }
        @Override public byte[] getBytes() { return bytes.clone(); }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
        @Override public void transferTo(File dest) throws IOException { Files.write(dest.toPath(), bytes); }
    }
}
