package egovframework.haengjeongnuli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.context.WebApplicationContext;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.text.Money;
import egovframework.haengjeongnuli.finance.service.AssetStandard;
import egovframework.haengjeongnuli.finance.service.AssetVO;
import egovframework.haengjeongnuli.finance.service.PurchaseService;
import egovframework.haengjeongnuli.user.service.UserForm;
import egovframework.haengjeongnuli.user.service.UserService;

/** 입력 규격화: 금액 공통 규칙, 물품 분류·단위·비고·ISBN */
@SpringBootTest
class StandardInputTest {

    @Autowired WebApplicationContext ctx;
    @Autowired UserService users;
    @Autowired PurchaseService purchases;

    @Test
    void 금액은_여러_꼴로_적어도_같은_금액으로_읽는다() {
        assertThat(Money.parse("1,200,000")).isEqualTo(1_200_000L);
        assertThat(Money.parse("1200000원")).isEqualTo(1_200_000L);
        assertThat(Money.parse("₩ 1,200,000")).isEqualTo(1_200_000L);
        assertThat(Money.parse("120만")).isEqualTo(1_200_000L);
        assertThat(Money.parse("120만 원")).isEqualTo(1_200_000L);
        assertThat(Money.parse("1억 2천만")).isEqualTo(120_000_000L);
        assertThat(Money.parse("1억2,000만원")).isEqualTo(120_000_000L);
        assertThat(Money.parse("1.5억")).isEqualTo(150_000_000L);
        assertThat(Money.parse("3천원")).isEqualTo(3_000L);
        assertThat(Money.parse("1천2백만")).isEqualTo(12_000_000L);
        assertThat(Money.parse("일금 1,000원정")).isEqualTo(1_000L);
        assertThat(Money.parse("  ")).isNull();
        assertThatThrownBy(() -> Money.parse("10.5")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.parse("abc")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.parse("만")).isInstanceOf(IllegalArgumentException.class);
        assertThat(Money.parseOrMinus("이상한 값")).isEqualTo(-1L);
        assertThat(Money.won(1_234_500)).isEqualTo("1,234,500원");
    }

    @Test
    void ISBN은_확인_숫자까지_검사하고_13자리로_맞춘다() {
        assertThat(AssetStandard.isbn("978-89-5582-016-0")).isNull(); // 확인 숫자 틀림
        assertThat(AssetStandard.isbn("9788955820160")).isNull();
        // 확인 숫자가 맞는 예 (978-0-306-40615-7)
        assertThat(AssetStandard.isbn("978-0-306-40615-7")).isEqualTo("9780306406157");
        assertThat(AssetStandard.isbn("ISBN 0-306-40615-2")).isEqualTo("9780306406157");
        assertThat(AssetStandard.isbn("0-8044-2957-X")).isEqualTo("9780804429573");
        assertThat(AssetStandard.isbn("12345")).isNull();
        assertThat(AssetStandard.spec(" 삼성전자 ", "NT750", "15.6인치")).isEqualTo("삼성전자 / NT750 / 15.6인치");
        assertThat(AssetStandard.spec("", null, " ")).isNull();
        // 사업자등록번호 확인 숫자
        assertThat(egovframework.haengjeongnuli.cmm.text.BizNo.normalize("1234567891")).isEqualTo("123-45-67891");
        assertThat(egovframework.haengjeongnuli.cmm.text.BizNo.normalize("123-45-67890")).isNull();
        assertThat(egovframework.haengjeongnuli.cmm.text.BizNo.normalize("123-45-678")).isNull();
    }

    LoginUser staff(String dept) {
        String id = "s" + UUID.randomUUID().toString().substring(0, 8);
        UserForm f = new UserForm();
        f.setLoginId(id);
        f.setUserName("규격" + id.substring(1, 4));
        f.setDeptName(dept);
        f.setRole(LoginUser.Role.GENERAL);
        f.setPassword("Staff-pass-77!");
        users.create(f);
        LoginUser u = users.findByLoginId(id);
        u.setPasswordChangedAt(LocalDateTime.now());
        return u;
    }

    @Test
    void 물품대장은_분류_단위_비고를_정해진_값으로_받고_도서는_ISBN이_필수() throws Exception {
        LoginUser me = staff("규격과-" + UUID.randomUUID().toString().substring(0, 4));
        AssetVO a = new AssetVO();
        a.setName("행정법 해설");
        a.setQuantity(2);
        a.setUnitPrice(30_000L);
        a.setAcquiredDate(LocalDate.now());
        a.setCategory("도서");
        a.setUnit("권");
        assertThat(purchases.registerAsset(a, me).ok()).isFalse(); // ISBN 없음
        a.setIsbn("978-0-306-40615-8");
        assertThat(purchases.registerAsset(a, me).message()).contains("ISBN");
        a.setIsbn("978-0-306-40615-7");
        a.setNoteType("기타");
        assertThat(purchases.registerAsset(a, me).message()).contains("비고 내용");
        a.setNoteType("기증 받음");
        a.setNote("○○도서관 기증");
        var r = purchases.registerAsset(a, me);
        assertThat(r.ok()).isTrue();
        AssetVO saved = purchases.asset(r.id());
        assertThat(saved.getIsbn()).isEqualTo("9780306406157");
        assertThat(saved.getUnit()).isEqualTo("권");
        assertThat(saved.getNoteLabel()).isEqualTo("기증 받음 (○○도서관 기증)");

        // 분류·단위·비고 구분은 목록 밖 값을 받지 않는다
        AssetVO b = new AssetVO();
        b.setName("의자");
        b.setQuantity(1);
        b.setUnitPrice(1L);
        b.setAcquiredDate(LocalDate.now());
        b.setCategory("아무거나");
        assertThat(purchases.registerAsset(b, me).ok()).isFalse();
        b.setCategory("사무용 가구");
        b.setUnit("자루");
        assertThat(purchases.registerAsset(b, me).ok()).isFalse();
        b.setUnit("개");
        b.setIsbn("9780306406157");
        assertThat(purchases.registerAsset(b, me).message()).contains("도서");

        // 화면: 단가를 '125만'으로 적어도 등록, 규격은 제조사 / 모델 / 세부 규격으로
        var mvc = TestUsers.mvcAs(ctx, me);
        mvc.perform(post("/finance/assets").param("category", "전산장비").param("name", "노트북").param("specMaker", "삼성전자")
                .param("specModel", "NT750").param("spec", "15.6인치").param("quantity", "1").param("unit", "대")
                .param("unitPrice", "125만").param("acquiredDate", LocalDate.now().toString()).param("noteType", "보증기간 중"));
        String page = mvc.perform(get("/finance/assets").param("q", "NT750")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("삼성전자 / NT750 / 15.6인치").contains("1,250,000원").contains("1대").contains("보증기간 중");
        // ISBN 은 하이픈을 넣어 찾아도 찾는다
        String books = mvc.perform(get("/finance/assets").param("q", "978-0-306-40615-7")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(books).contains("행정법 해설").contains("ISBN 978-030640615-7");
        // 비고 고치기
        mvc.perform(post("/finance/assets/" + saved.getAssetId() + "/note").param("noteType", "수리 중").param("note", "제본 수선"));
        assertThat(purchases.asset(saved.getAssetId()).getNoteLabel()).isEqualTo("수리 중 (제본 수선)");
    }
}
