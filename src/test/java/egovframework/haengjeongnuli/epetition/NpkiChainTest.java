package egovframework.haengjeongnuli.epetition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import com.sun.net.httpserver.HttpServer;

/**
 * 신뢰 폴더에 최상위인증기관만 있고 발급 인증기관 인증서가 없을 때, 인증서의 AIA 주소에서 인증기관 인증서를 받아 최상위까지 확인한다.
 * 그리고 KISA RootCA 4 는 지문이 맞을 때만 받아 둔다.
 */
class NpkiChainTest {

    static final Path DIR = Path.of("src/test/resources/npki/chain");

    static CitizenCertService service(NpkiRevocation rv) {
        CitizenCertService s = new CitizenCertService(null, null, null, null, null, DIR.resolve("trust").toString());
        ReflectionTestUtils.setField(s, "revocation", rv);
        return s;
    }

    static String b64(Path p) throws Exception {
        return Base64.getEncoder().encodeToString(Files.readAllBytes(p));
    }

    @Test
    void 발급_인증기관_인증서를_AIA에서_받아_최상위까지_확인한다() throws Exception {
        AtomicBoolean up = new AtomicBoolean(true);
        AtomicInteger hits = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 18090), 0);
        server.createContext("/inter.der", ex -> {
            hits.incrementAndGet();
            byte[] b = up.get() ? Files.readAllBytes(DIR.resolve("inter.der")) : new byte[0];
            ex.sendResponseHeaders(up.get() ? 200 : 503, b.length == 0 ? -1 : b.length);
            try (OutputStream o = ex.getResponseBody()) { o.write(b); }
        });
        server.start();
        try {
            // 받을 수 있으면 통과 (한 번 받으면 캐시)
            CitizenCertService s = service(new NpkiRevocation("soft", 3000));
            assertThat(s.checkCert(b64(DIR.resolve("user.der"))).getSubjectX500Principal().getName()).contains("0011002026120599990000");
            s.checkCert(b64(DIR.resolve("user.der")));
            assertThat(hits.get()).isEqualTo(1);

            // 인증기관 인증서를 못 받으면 거절
            up.set(false);
            CitizenCertService fresh = service(new NpkiRevocation("soft", 3000));
            assertThatThrownBy(() -> fresh.checkCert(b64(DIR.resolve("user.der")))).hasMessageContaining("공인 인증기관");

            // 다른 체계 인증서(AIA 없음)는 거절
            assertThatThrownBy(() -> s.checkCert(b64(Path.of("src/test/resources/npki/user.der")))).hasMessageContaining("공인 인증기관");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void KISA_RootCA_4는_지문이_맞을_때만_저장한다(@TempDir Path tmp) throws Exception {
        assertThat(NpkiRootCa4.accept(Files.readAllBytes(DIR.resolve("trust/root.der")))).isNull();
        AtomicInteger asked = new AtomicInteger();
        // 디렉터리가 엉뚱한 인증서를 주면 버리고, 다섯 곳 모두 묻는다
        assertThat(NpkiRootCa4.ensure(tmp, url -> {
            asked.incrementAndGet();
            assertThat(url).contains("CN=KISA-RootCA-4,OU=Korea-Certification-Authority-Central,O=KISA,C=KR");
            return Files.readAllBytes(DIR.resolve("trust/root.der"));
        })).isNull();
        assertThat(asked.get()).isEqualTo(NpkiRootCa4.DIRECTORIES.size() * 2);
        assertThat(tmp.resolve(NpkiRootCa4.FILE)).doesNotExist();
        // 접속이 안 돼도 시작을 막지 않는다
        assertThat(NpkiRootCa4.ensure(tmp, url -> { throw new java.net.ConnectException("refused"); })).isNull();
    }
}
