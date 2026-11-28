package egovframework.haengjeongnuli.cmm.secapp;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 안티바이러스 설치 파일: 관리자가 올리면 직원·민원인이 제조사 사이트 대신 파일로 바로 받는다.
 * 받은 파일이 바뀌지 않았는지 확인할 수 있게 SHA-256 을 같이 보여 준다.
 */
@Service
public class SecurityAppFiles {

    public static final long MAX_BYTES = 300L * 1024 * 1024;
    private static final java.util.Set<String> EXT = java.util.Set.of("exe", "msi", "zip");

    private final SecurityAppMapper mapper;
    private final Path dir;

    public SecurityAppFiles(SecurityAppMapper mapper, @Value("${app.secapp.file-dir:./data/security-apps}") String dir) {
        this.mapper = mapper;
        this.dir = Path.of(dir).toAbsolutePath().normalize();
    }

    /** 문제가 있으면 안내 문구, 없으면 null */
    @Transactional
    public String store(long id, MultipartFile file, String by) {
        SecurityAppVO a = mapper.selectById(id);
        if (a == null) {
            return "없는 항목입니다.";
        }
        if (file == null || file.isEmpty()) {
            return "설치 파일을 고르세요.";
        }
        if (file.getSize() > MAX_BYTES) {
            return "설치 파일은 300MB 까지 올릴 수 있습니다.";
        }
        // 폴더 부분은 글자로 잘라 낸다 (Path 로 다루면 서버 문자 설정에 따라 한글 이름에서 오류가 난다)
        String original = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        original = original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1);
        original = original.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").strip();
        int dot = original.lastIndexOf('.');
        String ext = dot < 0 ? "" : original.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (original.isEmpty() || original.length() > 200 || !EXT.contains(ext)) {
            return "설치 파일은 .exe · .msi · .zip 만 올릴 수 있습니다 (이름 200자까지).";
        }
        try {
            Files.createDirectories(dir);
            String stored = UUID.randomUUID().toString().replace("-", "") + "." + ext;
            Path target = dir.resolve(stored);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(file.getInputStream(), md)) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
            String sha = HexFormat.of().formatHex(md.digest());
            if (a.getFileStored() != null) {
                Files.deleteIfExists(resolve(a.getFileStored()));
            }
            mapper.setFile(id, original, stored, Files.size(target), sha, by, LocalDateTime.now());
            return null;
        } catch (IOException | java.security.NoSuchAlgorithmException e) {
            return "파일을 저장하지 못했습니다: " + e.getMessage();
        }
    }

    @Transactional
    public boolean remove(long id, String by) {
        SecurityAppVO a = mapper.selectById(id);
        if (a == null || a.getFileStored() == null) {
            return false;
        }
        try {
            Files.deleteIfExists(resolve(a.getFileStored()));
        } catch (IOException e) {
            // 파일이 이미 없어도 기록은 지운다
        }
        mapper.setFile(id, null, null, null, null, by, LocalDateTime.now());
        return true;
    }

    /** 저장된 파일 경로 (저장 폴더 밖으로 나가는 이름은 받지 않는다) */
    public Path resolve(String stored) {
        if (stored == null || !stored.matches("[0-9a-f]{32}\\.(exe|msi|zip)")) {
            throw new IllegalArgumentException("bad stored name");
        }
        return dir.resolve(stored);
    }

    public void copyTo(SecurityAppVO a, OutputStream out) throws IOException {
        Files.copy(resolve(a.getFileStored()), out);
    }
}
