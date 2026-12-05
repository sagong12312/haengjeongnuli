package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** config/npki-trust 의 KISA 인증서: 최상위 1 + 인증기관 5, 인증기관은 모두 RootCA 5 가 서명 */
class NpkiTrustBundleTest {

    @Test
    void 인증기관_인증서는_모두_KISA_RootCA_5가_서명했다() throws Exception {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        X509Certificate root = null;
        List<X509Certificate> cas = new ArrayList<>();
        try (var files = Files.list(Path.of("config/npki-trust"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".der")).toList()) {
                try (InputStream in = Files.newInputStream(f)) {
                    X509Certificate c = (X509Certificate) cf.generateCertificate(in);
                    if (c.getSubjectX500Principal().equals(c.getIssuerX500Principal())) root = c; else cas.add(c);
                }
            }
        }
        assertThat(root).isNotNull();
        assertThat(root.getSubjectX500Principal().getName()).contains("CN=KISA RootCA 5");
        root.verify(root.getPublicKey());
        assertThat(cas).hasSize(5);
        for (X509Certificate c : cas) {
            c.verify(root.getPublicKey());
            assertThat(c.getBasicConstraints()).as(c.getSubjectX500Principal().getName()).isGreaterThanOrEqualTo(0);
            assertThat(c.getKeyUsage()[5]).isTrue(); // keyCertSign
        }
    }
}
