package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import egovframework.haengjeongnuli.cmm.secapp.SecurityAppService;
import egovframework.haengjeongnuli.cmm.secapp.SecurityAppVO;
import egovframework.haengjeongnuli.cmm.siteblock.SiteBlockService;

/** 안티바이러스: 사이트·파일 두 가지로 받기, 올리기 크기, 차단 스크립트 점검 모드 */
@SpringBootTest
class AntivirusFileTest {

    @Autowired WebApplicationContext ctx;
    @Autowired SecurityAppService apps;
    @Autowired SiteBlockService siteBlock;

    @Test
    void 관리자가_설치_파일을_올리면_직원과_전자민원이_파일로_바로_받는다() throws Exception {
        var admin = TestUsers.mvcAs(ctx, TestUsers.admin());
        String name = "시험백신-" + UUID.randomUUID().toString().substring(0, 6);
        admin.perform(post("/admin/security-apps").param("name", name).param("purpose", "악성코드 검사")
                .param("url", "https://vendor.example.com/av").param("target", "BOTH"));
        SecurityAppVO a = apps.all().stream().filter(x -> name.equals(x.getName())).findFirst().orElseThrow();
        byte[] bytes = ("MZ 시험 설치 파일 " + name).getBytes(StandardCharsets.UTF_8);

        // 확장자 제한
        admin.perform(multipart("/admin/security-apps/" + a.getAppId() + "/file").file(new MockMultipartFile("file", "virus.bat", "application/octet-stream", bytes)));
        assertThat(apps.get(a.getAppId()).isHasFile()).isFalse();
        // 올리기
        admin.perform(multipart("/admin/security-apps/" + a.getAppId() + "/file").file(new MockMultipartFile("file", "시험백신_setup.exe", "application/octet-stream", bytes)));
        SecurityAppVO saved = apps.get(a.getAppId());
        assertThat(saved.isHasFile()).isTrue();
        assertThat(saved.getFileName()).isEqualTo("시험백신_setup.exe");
        assertThat(saved.getFileSha256()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));

        // 직원 화면: 두 가지 단추
        var staff = TestUsers.mvcAs(ctx, TestUsers.general());
        String page = staff.perform(get("/security-apps")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("안티바이러스 프로그램").contains("① 사이트에서 내려받기").contains("② 파일로 바로 받기").contains(saved.getFileSha256());
        var got = staff.perform(get("/security-apps/" + a.getAppId() + "/file")).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(got.getContentAsByteArray()).isEqualTo(bytes);
        assertThat(got.getHeader("Content-Disposition")).contains("attachment");
        assertThat(got.getHeader("X-File-SHA256")).isEqualTo(saved.getFileSha256());

        // 전자민원 API: 목록에 파일 정보, 파일 받기
        String apiPath = "/api/epetition/v1/security-apps";
        JsonNode list = new ObjectMapper().readTree(TestUsers.mvcAs(ctx, TestUsers.general()).perform(EPetitionApiTest.signed("GET", apiPath, null, EPetitionApiTest.nonce()))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        JsonNode item = null;
        for (JsonNode n : list.get("data").get("items")) {
            if (n.get("id").asLong() == a.getAppId()) {
                item = n;
            }
        }
        assertThat(item).isNotNull();
        assertThat(item.get("hasFile").asBoolean()).isTrue();
        assertThat(item.get("sha256").asText()).isEqualTo(saved.getFileSha256());
        byte[] viaApi = TestUsers.mvcAs(ctx, TestUsers.general())
                .perform(EPetitionApiTest.signed("GET", apiPath + "/" + a.getAppId() + "/file", null, EPetitionApiTest.nonce()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(viaApi).isEqualTo(bytes);

        // 지우기
        admin.perform(post("/admin/security-apps/" + a.getAppId() + "/file/delete"));
        assertThat(apps.get(a.getAppId()).isHasFile()).isFalse();
        staff.perform(get("/security-apps/" + a.getAppId() + "/file")).andExpect(status().isNotFound());
    }

    @Test
    void 항목_추가할_때_설치_파일도_한_번에_올린다() throws Exception {
        var admin = TestUsers.mvcAs(ctx, TestUsers.admin());
        String page = admin.perform(get("/admin/security-apps")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("② 설치 파일 바로 받기").contains("enctype=\"multipart/form-data\"");
        String name = "한번에백신-" + UUID.randomUUID().toString().substring(0, 6);
        byte[] bytes = ("MZ " + name).getBytes(StandardCharsets.UTF_8);
        admin.perform(multipart("/admin/security-apps").file(new MockMultipartFile("file", "av_setup.msi", "application/octet-stream", bytes))
                .param("name", name).param("purpose", "검사").param("target", "STAFF"));
        SecurityAppVO a = apps.all().stream().filter(x -> name.equals(x.getName())).findFirst().orElseThrow();
        assertThat(a.isHasFile()).isTrue();
        assertThat(a.getFileName()).isEqualTo("av_setup.msi");
        // 파일 없이 고치면 올린 파일은 그대로
        admin.perform(multipart("/admin/security-apps").param("appId", String.valueOf(a.getAppId())).param("name", name).param("purpose", "검사2").param("target", "STAFF"));
        assertThat(apps.get(a.getAppId()).isHasFile()).isTrue();
        assertThat(apps.get(a.getAppId()).getPurpose()).isEqualTo("검사2");
    }

    @Test
    void 다른_첨부는_여전히_20MB_까지() throws Exception {
        byte[] big = new byte[21 * 1024 * 1024];
        var staff = TestUsers.mvcAs(ctx, TestUsers.general());
        var res = staff.perform(multipart("/board/write").file(new MockMultipartFile("files", "big.pdf", "application/pdf", big))
                .param("board", "suggest").param("scope", "전체 공개").param("title", "큰 파일").param("content", "x")).andReturn().getResponse();
        assertThat(res.getStatus()).as(res.getContentAsString(StandardCharsets.UTF_8) + " / " + res.getErrorMessage()).isEqualTo(413);
    }

    @Test
    void 차단_스크립트에_점검_모드와_브라우저_다시_열기가_있다() {
        String s = siteBlock.script("https://localhost:8443");
        assertThat(s).contains("param([switch]$Remove, [switch]$Check)").contains("Show-Status").contains("StartupBoostEnabled")
                .contains("BackgroundModeEnabled").contains("Stop-Process").contains("안티바이러스 프로그램");
        // 차단된 https 사이트도 '차단됨' 안내 화면으로: 이 PC 전용 인증서(CA 아님), 443 안내 프로그램, 실제 이동 확인 뒤에만 정책 예외
        assertThat(s).contains("New-SelfSignedCertificate").contains("CA=false").contains("NonExportable")
                .contains("AuthenticateAsServer").contains("@(80, 443)").contains("/site-blocked?site=")
                .contains("Test-Redirect").contains("if ($script:redirectOk)").contains("URLAllowlist").contains("ImportEnterpriseRoots")
                .contains("function Guard").contains("Remove-NoticeCert");
        // 점검만 할 때는 관리자 권한을 묻지 않는다
        assertThat(s).contains("if (-not $Check -and -not $me.IsInRole");
        // 관리자 목록이 비어 있어도 기본 목록으로 막는다 (빈 스크립트가 나가지 않음)
        assertThat(siteBlock.presetDomains()).hasSizeGreaterThan(10);
        if (siteBlock.rules().isEmpty()) {
            assertThat(s).contains("기본 차단 목록(").doesNotContain("$domains = @()");
        }
        // 목록이 비면 아무 말 없이 지나가지 않고 알려 준다
        assertThat(s).contains("차단 목록이 비어 있어 적용할 것이 없습니다").contains("기본 차단 목록 넣기");
    }

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    @org.springframework.transaction.annotation.Transactional
    void 관리자_목록이_비어도_받은_스크립트는_기본_목록으로_막는다() {
        jdbc.update("DELETE FROM SITE_BLOCK_RULE");
        assertThat(siteBlock.rules()).isEmpty();
        String s = siteBlock.script("https://localhost:8443");
        assertThat(s).contains("기본 차단 목록(").doesNotContain("$domains = @()");
        String line = s.lines().filter(l -> l.startsWith("$domains = @(")).findFirst().orElseThrow();
        assertThat(line.split(",").length).isEqualTo(siteBlock.presetDomains().size()).isGreaterThan(10);
    }
}
