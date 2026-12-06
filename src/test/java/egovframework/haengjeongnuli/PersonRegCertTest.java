package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import egovframework.haengjeongnuli.civil.service.CertService;
import egovframework.haengjeongnuli.civil.service.PersonRegService;
import egovframework.haengjeongnuli.civil.service.PersonVO;
import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.hwp.HwpFormService;
import egovframework.haengjeongnuli.cmm.hwp.HwpFormVO;
import egovframework.haengjeongnuli.user.service.UserForm;
import egovframework.haengjeongnuli.user.service.UserService;
import kr.dogfoot.hwplib.reader.HWPReader;
import kr.dogfoot.hwplib.tool.textextractor.TextExtractMethod;
import kr.dogfoot.hwplib.tool.textextractor.TextExtractor;

/** 가상 행정등록부(출생신고·이관)와 증명서 채워 발급·진위확인 */
@SpringBootTest
class PersonRegCertTest {

    @Autowired WebApplicationContext ctx;
    @Autowired UserService users;
    @Autowired PersonRegService persons;
    @Autowired CertService certs;
    @Autowired HwpFormService forms;

    LoginUser counter() {
        String id = "p" + UUID.randomUUID().toString().substring(0, 8);
        UserForm f = new UserForm();
        f.setLoginId(id);
        f.setUserName("창구주무관");
        f.setDeptName("민원봉사과");
        f.setRole(LoginUser.Role.COUNTER);
        f.setPassword("Staff-pass-77!");
        users.create(f);
        LoginUser u = users.findByLoginId(id);
        u.setPasswordChangedAt(LocalDateTime.now());
        return u;
    }

    PersonRegService.Form form(String name, String sex, LocalDate birth) {
        PersonRegService.Form f = new PersonRegService.Form();
        f.name = name;
        f.sex = sex;
        f.birthDate = birth;
        f.basePlace = "가상특별시 누리구 행정로 1";
        f.address = "가상특별시 누리구 행정로 1, 101동 1111호";
        f.fromOrg = "가상도 이전군";
        f.bon = "金海";
        return f;
    }

    @Test
    void 행정등록번호_규칙() {
        LocalDate d = LocalDate.of(2000, 1, 1);
        // 2·0·0·0·0·1·0·1 / 1·2·3·4·5 / 1·2·3·4·5·6·7 에 2~9 가중치 → 합 222, (11 - 222 % 11) % 10 = 9
        assertThat(PersonRegService.withCheck("20000101-12345-1234567")).isEqualTo("20000101-12345-1234567-9");
        for (int i = 0; i < 200; i++) {
            String no = PersonRegService.newRegNo(d);
            assertThat(no).matches("20000101-\\d{5}-\\d{7}-\\d");
            assertThat(PersonRegService.validRegNo(no, d)).as(no).isTrue();
        }
        assertThat(PersonRegService.validRegNo("20000101-12345-1234567-8", d)).as("검증번호 틀림").isFalse();
        assertThat(PersonRegService.validRegNo("20000101-12345-1234576-9", d)).as("두 숫자 바꿔 적음").isFalse();
        assertThat(PersonRegService.validRegNo("20000102-12345-1234567-9", d)).as("생년월일 다름").isFalse();
        assertThat(PersonRegService.validRegNo("20000101-1234-1234567-9", d)).as("자리수").isFalse();
    }

    @Test
    void 이관_출생신고_혼인_전입과_증명서_발급() throws Exception {
        LoginUser me = counter();
        assertThat(persons.transfer(form("아빠", "M", LocalDate.of(1990, 5, 5)), TestUsers.general()).ok()).isFalse();
        PersonRegService.Form ff = form("누리아빠", "M", LocalDate.of(1990, 5, 5));
        ff.nameHanja = "累理";
        ff.regNo = PersonRegService.withCheck("19900505-77777-0049750");
        var rf = persons.transfer(ff, me);
        assertThat(rf.ok()).as(rf.message()).isTrue();
        PersonVO father = persons.get(rf.id());
        assertThat(father.getRegNo()).isEqualTo(ff.regNo);
        PersonRegService.Form wrong = form("틀린번호", "M", LocalDate.of(1990, 5, 5));
        wrong.regNo = "19900505-77777-0049750-" + ((PersonRegService.checkDigit("19900505777770049750") + 1) % 10);
        assertThat(persons.transfer(wrong, me).message()).contains("검증번호");
        assertThat(persons.transfer(ff, me).message()).contains("이미 등록된");
        PersonRegService.Form mf = form("누리엄마", "F", LocalDate.of(1992, 7, 8));
        mf.headRegNo = father.getRegNo();
        mf.relation = "배우자";
        var rm = persons.transfer(mf, me);
        assertThat(rm.ok()).as(rm.message()).isTrue();
        PersonVO mother = persons.get(rm.id());
        assertThat(mother.getHouseholdId()).isEqualTo(father.getPersonId());
        assertThat(persons.marry(father.getPersonId(), mother.getRegNo(), LocalDate.of(2018, 4, 1), me).ok()).isTrue();

        PersonRegService.Form bf = form("누리아기", "F", LocalDate.now().minusDays(10));
        bf.address = null;
        bf.reporter = "부 누리아빠";
        bf.fatherRegNo = father.getRegNo();
        bf.motherRegNo = mother.getRegNo();
        var rb = persons.birth(bf, me);
        assertThat(rb.ok()).as(rb.message()).isTrue();
        PersonVO baby = persons.get(rb.id());
        assertThat(baby.getRegNo()).startsWith(baby.getBirthDate().toString().replace("-", "") + "-");
        assertThat(PersonRegService.validRegNo(baby.getRegNo(), baby.getBirthDate())).isTrue();
        assertThat(baby.getHouseholdId()).isEqualTo(father.getPersonId());
        assertThat(baby.getRelation()).isEqualTo("자녀");
        PersonRegService.Form bad = form("이상", "M", LocalDate.now().minusDays(3));
        bad.motherRegNo = father.getRegNo();
        assertThat(persons.birth(bad, me).message()).contains("성별");

        // 세대 전체 전입 → 초본에 주소 두 줄
        assertThat(persons.move(father.getPersonId(), "가상광역시 새주소로 77", LocalDate.now(), true, null, null, me).ok()).isTrue();
        assertThat(persons.get(baby.getPersonId()).getAddress()).isEqualTo("가상광역시 새주소로 77");

        MockMvc mvc = TestUsers.mvcAs(ctx, me);
        assertThat(mvc.perform(get("/civil/persons")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("누리아기");
        assertThat(mvc.perform(get("/civil/persons/" + baby.getPersonId())).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains(baby.getRegNo()).contains("누리아빠").contains("증명서 발급");
        assertThat(TestUsers.mvcAs(ctx, TestUsers.general()).perform(get("/civil/persons")).andReturn().getResponse().getStatus()).isEqualTo(403);

        assertThat(mvc.perform(post("/civil/persons/" + father.getPersonId() + "/remark").param("remark", "병역: 육군 병장 만기전역"))
                .andReturn().getResponse().getStatus()).isEqualTo(302);
        assertThat(persons.remark(baby.getPersonId(), "장애: 경증 시각", me).ok()).isTrue();
        assertThat(persons.get(father.getPersonId()).getRemark()).isEqualTo("병역: 육군 병장 만기전역");
        String[][] cases = {
            {"가족관계기록부(일반)", "누리아빠(累理)", "누리엄마", "누리아기", "배우자", "자녀"},
            {"기본증명서(일반)", "누리아기", "부 누리아빠", "[출생장소]", baby.getRegNo()},
            {"기본등록표(등본)", "누리아빠(累理)", "가상광역시 새주소로 77", "누리아기", "세대원", "병역: 육군 병장 만기전역"},
            {"기본등록표(초본)", "가상특별시 누리구 행정로 1", "가상광역시 새주소로 77", "전입", "용도 및 목적: 금융기관 제출", "장애: 경증 시각"},
        };
        for (String[] c : cases) {
            HwpFormVO f = forms.list(true).stream().filter(x -> c[0].equals(x.getName())).findFirst().orElseThrow();
            // 가족관계기록부는 아빠 기준 (배우자·자녀 줄이 늘어난다), 나머지는 아기 기준
            long subject = c[0].startsWith("가족") ? father.getPersonId() : baby.getPersonId();
            // 신분증 확인 안 하면 발급 안 됨
            var no = mvc.perform(post("/civil/certs/doc").param("formId", "" + f.getFormId()).param("personId", "" + baby.getPersonId())
                    .param("applicantName", "누리엄마").param("applicantType", "세대원").param("purpose", "금융기관 제출")).andReturn().getResponse();
            assertThat(no.getStatus()).isEqualTo(302);
            var res = mvc.perform(post("/civil/certs/doc").param("formId", "" + f.getFormId()).param("personId", "" + subject)
                    .param("applicantName", "누리엄마").param("applicantType", "세대원").param("purpose", "금융기관 제출").param("idChecked", "true"))
                    .andReturn().getResponse();
            assertThat(res.getStatus()).as(c[0] + " " + res.getRedirectedUrl()).isEqualTo(302);
            String issueNo = res.getRedirectedUrl().substring(res.getRedirectedUrl().lastIndexOf('/') + 1);
            assertThat(mvc.perform(get("/civil/certs/doc/" + issueNo)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .contains(issueNo).contains("PDF 내려받기");
            var pdfRes = mvc.perform(get("/civil/certs/doc/" + issueNo + "/pdf").param("download", "true")).andReturn().getResponse();
            assertThat(pdfRes.getContentType()).isEqualTo("application/pdf");
            assertThat(pdfRes.getHeader("Content-Disposition")).startsWith("attachment").contains(".pdf");
            byte[] pdf = pdfRes.getContentAsByteArray();
            if (System.getenv("CERT_DUMP") != null) {
                java.nio.file.Files.write(java.nio.file.Paths.get(System.getenv("CERT_DUMP")).resolve("cert" + java.util.Arrays.asList(cases).indexOf(c) + ".pdf"), pdf);
            }
            String text;
            try (var doc = org.apache.pdfbox.Loader.loadPDF(pdf)) {
                assertThat(doc.getNumberOfPages()).as(c[0] + " 한 쪽").isEqualTo(1);
                assertThat(doc.isEncrypted()).isTrue();
                assertThat(doc.getCurrentAccessPermission().canModify()).isFalse();
                assertThat(doc.getCurrentAccessPermission().canPrint()).isTrue();
                text = new org.apache.pdfbox.text.PDFTextStripper().getText(doc).replace("\r", "");
            }
            text = text.replaceAll("\\s+", " ");
            for (int i = 1; i < c.length; i++) {
                assertThat(text.replace(" ", "")).as(c[0] + " → " + c[i]).contains(c[i].replace(" ", ""));
            }
            assertThat(text).as(c[0]).contains(issueNo).doesNotContain("홍길동").doesNotContain("????");
            assertThat(text.replace(" ", "")).as(c[0] + " 진위확인 안내").contains("진위확인:").contains("문서진위확인").contains("발급일자로확인할수있습니다");
            assertThat(text.replace(" ", "")).as(c[0] + " 머리말 문서확인번호").containsPattern("문서확인번호:?" + issueNo);
            assertThat(certs.find(issueNo).getRegNo()).isEqualTo(persons.get(subject).getRegNo());
            String v = TestUsers.mvcAs(ctx, TestUsers.general()).perform(get("/civil/certs/verify").param("no", issueNo)).andReturn().getResponse()
                    .getContentAsString(StandardCharsets.UTF_8);
            assertThat(v).contains("행정누리에서 발급한 증명서입니다").contains(c[0]).contains("누**마").doesNotContain("누리엄마");
            // 받은 PDF 파일 진본확인: 원본 그대로면 같음, 한 바이트라도 바뀌면 다름
            byte[] orig = pdf;
            byte[] changed = orig.clone();
            changed[changed.length / 2] ^= 1;
            String same = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/civil/certs/verify")
                    .file(new org.springframework.mock.web.MockMultipartFile("file", "a.pdf", "application/pdf", orig)).param("no", issueNo)
                    .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(same).contains("보관된 원본과 같은 파일입니다").contains("보관된 원본 보기");
            String diff = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/civil/certs/verify")
                    .file(new org.springframework.mock.web.MockMultipartFile("file", "a.pdf", "application/pdf", changed)).param("no", issueNo)
                    .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(diff).contains("원본과 다른 파일입니다");
        }
        assertThat(mvc.perform(get("/civil/certs/verify").param("no", "2026-999999")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("발급 기록이 없습니다");
        assertThat(mvc.perform(get("/civil/certs/doc").param("personId", "" + baby.getPersonId())).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8)).contains("누리아기").contains("기본등록표(초본)");
    }
}
