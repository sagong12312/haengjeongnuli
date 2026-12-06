package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateFactory;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import egovframework.haengjeongnuli.epetition.NpkiRevocation;

/**
 * 공동인증서 폐지 확인: 시험 인증기관의 OCSP 응답과 폐지목록(CRL)을 127.0.0.1:18089 에서 내준다.
 * 시험 인증서는 OCSP·CRL·발급기관 주소를 이 서버로 적어 발급했다 (src/test/resources/npki/revocation).
 */
class NpkiRevocationTest {

    static final Path DIR = Path.of("src/test/resources/npki/revocation");
    static HttpServer server;
    static final AtomicBoolean ocspUp = new AtomicBoolean(true);
    static final AtomicBoolean crlUp = new AtomicBoolean(true);

    static X509Certificate cert(Path p) throws Exception {
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(Files.readAllBytes(p)));
    }

    @BeforeAll
    static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 18089), 0);
        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getRawPath();
            byte[] body;
            int code = 200;
            if (path.startsWith("/ocsp")) {
                byte[] req = ex.getRequestMethod().equals("POST") ? ex.getRequestBody().readAllBytes()
                        : Base64.getDecoder().decode(URLDecoder.decode(path.substring("/ocsp/".length()), StandardCharsets.UTF_8));
                // 일련번호 0x1001 (폐지 인증서) 이 요청에 있으면 폐지 응답
                boolean revoked = HexFormat.of().formatHex(req).contains("02021001");
                body = Files.readAllBytes(DIR.resolve(revoked ? "revoked.ocsp" : "good.ocsp"));
                if (!ocspUp.get()) { code = 503; body = new byte[0]; }
            } else if (path.equals("/ca.crl")) {
                body = Files.readAllBytes(DIR.resolve("ca.crl"));
                if (!crlUp.get()) { code = 503; body = new byte[0]; }
            } else if (path.equals("/ca.der")) {
                body = Files.readAllBytes(Path.of("src/test/resources/npki/trust/ca.der"));
            } else {
                code = 404;
                body = new byte[0];
            }
            ex.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
            try (OutputStream o = ex.getResponseBody()) { o.write(body); }
        });
        server.start();
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    @Test
    void OCSP로_정상과_폐지를_가리고_OCSP가_안되면_CRL로_확인한다() throws Exception {
        X509Certificate good = cert(DIR.resolve("good.der"));
        X509Certificate revoked = cert(DIR.resolve("revoked.der"));
        Set<TrustAnchor> anchors = Set.of(new TrustAnchor(cert(Path.of("src/test/resources/npki/trust/ca.der")), null));
        NpkiRevocation r = new NpkiRevocation("soft", 3000);

        ocspUp.set(true);
        crlUp.set(true);
        assertThat(r.check(good, anchors)).extracting(NpkiRevocation.Result::status, NpkiRevocation.Result::via)
                .containsExactly(NpkiRevocation.Status.GOOD, "OCSP");
        assertThat(r.check(revoked, anchors)).extracting(NpkiRevocation.Result::status, NpkiRevocation.Result::via)
                .containsExactly(NpkiRevocation.Status.REVOKED, "OCSP");

        // 같은 인증서는 10분 동안 다시 묻지 않는다 (서버가 꺼져도 앞 결과)
        ocspUp.set(false);
        assertThat(r.check(revoked, anchors).via()).isEqualTo("OCSP");

        // OCSP 가 안 되면 폐지목록으로
        r.forget();
        assertThat(r.check(revoked, anchors)).extracting(NpkiRevocation.Result::status, NpkiRevocation.Result::via)
                .containsExactly(NpkiRevocation.Status.REVOKED, "CRL");
        assertThat(r.check(good, anchors)).extracting(NpkiRevocation.Result::status, NpkiRevocation.Result::via)
                .containsExactly(NpkiRevocation.Status.GOOD, "CRL");

        // 발급기관 인증서를 신뢰 폴더에 두지 않아도 AIA 주소에서 받아 확인한다 (새 검사기 = 빈 캐시, 둘 다 안 되면 '모름')
        NpkiRevocation fresh = new NpkiRevocation("soft", 3000);
        crlUp.set(false);
        NpkiRevocation.Result unknown = fresh.check(good, Set.of());
        assertThat(unknown.status()).isEqualTo(NpkiRevocation.Status.UNKNOWN);
        assertThat(unknown.detail()).contains("CRL");
        ocspUp.set(true);
        // 방금 응답하지 않은 주소는 10분 동안 기다리지 않고 건너뛴다
        NpkiRevocation.Result skipped = fresh.check(revoked, Set.of());
        assertThat(skipped.status()).isEqualTo(NpkiRevocation.Status.UNKNOWN);
        assertThat(skipped.detail()).contains("건너뜀");
        fresh.forget();
        assertThat(fresh.check(revoked, Set.of()).status()).isEqualTo(NpkiRevocation.Status.REVOKED);

        // 끄면 확인하지 않는다
        assertThat(new NpkiRevocation("off", 3000).check(revoked, anchors).status()).isEqualTo(NpkiRevocation.Status.UNKNOWN);
        // 주소가 없는 인증서
        NpkiRevocation.Result none = r.check(cert(Path.of("src/test/resources/npki/user.der")), anchors);
        assertThat(none.status()).isEqualTo(NpkiRevocation.Status.UNKNOWN);
        assertThat(none.detail()).contains("주소가 없음");
    }
}
