package egovframework.haengjeongnuli.civil.service;

import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.hwp.CertDocWriter;
import egovframework.haengjeongnuli.cmm.hwp.HwpFormService;
import egovframework.haengjeongnuli.cmm.hwp.HwpFormVO;
import egovframework.haengjeongnuli.cmm.org.OrgService;

/**
 * 증명 분류의 한글 서식을 행정등록부 값으로 채워 발급한다. 발급할 때마다 증명 발급대장에 기록하고
 * 발급번호를 문서확인번호로 서식에 적는다. 서식 종류는 이름으로 가린다 (가족관계·기본증명·등본·초본, 그 밖은 누름틀만).
 */
@Service
public class CertDocService {

    public enum Kind { FAMILY, BASIC, FULL, ABSTRACT, OTHER }

    /** bytes 는 PDF, hwp 는 채운 한글 원본 (시험·점검용) */
    public record Issued(boolean ok, String message, String issueNo, String fileName, byte[] bytes, byte[] hwp) {
        public static Issued fail(String m) { return new Issued(false, m, null, null, null, null); }
    }

    private static final DateTimeFormatter KO = DateTimeFormatter.ofPattern("yyyy년 MM월 dd일");
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE;

    private final PersonRegService persons;
    private final CertService certs;
    private final HwpFormService forms;
    private final OrgService org;
    private static final Logger LOG = LoggerFactory.getLogger(CertDocService.class);
    private final java.nio.file.Path store;

    public CertDocService(PersonRegService persons, CertService certs, HwpFormService forms, OrgService org,
                          egovframework.haengjeongnuli.cmm.file.FileStorage files) {
        this.persons = persons;
        this.certs = certs;
        this.forms = forms;
        this.org = org;
        this.store = files.getRoot().resolve("certs");
    }

    /** 전자민원(국민용) 주소. 증명서에 '어디서 진위확인하는지' 적는다. 비우면 기관 이름으로 안내 */
    @org.springframework.beans.factory.annotation.Value("${app.epetition.public-url:}")
    private String epetitionUrl = "";

    @jakarta.annotation.PostConstruct
    void warmUp() {
        Thread t = new Thread(egovframework.haengjeongnuli.cmm.hwp.HwpPdf::warmUp, "cert-pdf-warmup");
        t.setDaemon(true);
        t.start();
    }

    /** 증명서에 적는 진위확인 안내 */
    String verifyLine(String orgName) {
        String u = epetitionUrl == null ? "" : epetitionUrl.trim().replaceAll("/+$", "");
        if (!u.matches("https?://[A-Za-z0-9.\\-:\\[\\]]+(/[A-Za-z0-9._~\\-/]*)?")) u = "";
        String where = u.isEmpty()
                ? (orgName == null || orgName.isBlank() ? "" : orgName + " ") + "전자민원 누리집의 '문서 진위확인'"
                : u + "/verify (전자민원 › 문서 진위확인) ";
        return "진위확인: " + where + "에서 문서확인번호와 발급일자로 확인할 수 있습니다 (PDF 파일은 원본 그대로인지도 확인).";
    }

    private static final java.util.regex.Pattern NO = java.util.regex.Pattern.compile("\\d{4}-\\d{6,}");

    /** 발급한 증명서 PDF (문서확인번호로). 없으면 null */
    public byte[] pdf(String issueNo) {
        if (issueNo == null || !NO.matcher(issueNo).matches()) return null;
        java.nio.file.Path f = store.resolve(issueNo + ".pdf");
        try {
            return java.nio.file.Files.exists(f) ? java.nio.file.Files.readAllBytes(f) : null;
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /**
     * 받은 PDF 파일이 보관된 원본과 같은 파일인지 (SHA-256 비교). 원본이 없으면 null.
     * 같은 파일을 다시 저장·인쇄·스캔하면 내용이 같아도 다르게 나온다.
     */
    public Boolean sameAsOriginal(String issueNo, byte[] sha256) {
        byte[] pdf = pdf(issueNo);
        if (pdf == null) return null;
        if (sha256 == null || sha256.length != 32) return false;
        try {
            return java.security.MessageDigest.isEqual(java.security.MessageDigest.getInstance("SHA-256").digest(pdf), sha256);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 회원이 인터넷으로 발급받은 증명서 */
    public List<CertIssueVO> memberIssued(long memberId) {
        return certs.byMember(memberId);
    }

    public boolean hasPdf(String issueNo) {
        return issueNo != null && NO.matcher(issueNo).matches() && java.nio.file.Files.exists(store.resolve(issueNo + ".pdf"));
    }

    /** 내려받기 파일 이름: 서식_대상자_발급번호.pdf */
    public String fileName(CertIssueVO v) {
        PersonVO p = v.getRegNo() == null ? null : persons.byRegNo(v.getRegNo());
        return (v.getCertType() + "_" + (p == null ? "" : p.getName() + "_") + v.getIssueNo() + ".pdf").replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
    }

    public static Kind kind(String formName) {
        String n = formName == null ? "" : formName.replace(" ", "");
        if (n.contains("가족관계")) return Kind.FAMILY;
        if (n.contains("기본증명")) return Kind.BASIC;
        if (n.contains("등본")) return Kind.FULL;
        if (n.contains("초본")) return Kind.ABSTRACT;
        return Kind.OTHER;
    }

    /** 발급할 수 있는 증명 서식 (사용 중, HWP) */
    public List<HwpFormVO> certForms() {
        return forms.list(true).stream().filter(f -> "증명".equals(f.getCategory()))
                .filter(f -> f.getOriginalName() != null && f.getOriginalName().toLowerCase(java.util.Locale.ROOT).endsWith(".hwp")).toList();
    }

    @Transactional
    public Issued issue(long formId, long personId, String applicantName, String applicantType, String purpose, boolean idChecked, LoginUser me) {
        HwpFormVO f = forms.get(formId);
        if (f == null || !f.isInUse() || !"증명".equals(f.getCategory())) return Issued.fail("증명 서식을 고르세요.");
        PersonVO p = persons.get(personId);
        if (p == null) return Issued.fail("행정등록부에서 대상자를 고르세요.");
        Kind kind = kind(f.getName());
        if (p.isDead() && (kind == Kind.FULL)) return Issued.fail("사망으로 정리된 사람은 등본을 발급할 수 없습니다. 초본·기본증명서를 쓰세요.");
        CertService.Result r = certs.issueDoc(f.getName(), applicantName, applicantType, purpose, idChecked, p.getRegNo(), me);
        if (!r.ok()) return Issued.fail(r.message());
        CertDocWriter.Sheet s = sheet(kind, p, r.issueNo(), applicantName.trim(), purpose.trim(), me.getUserName(), me.getExtension());
        return fill(f, p, kind, s, r);
    }

    /**
     * 전자민원(인터넷) 본인 발급: 회원 인증서 서명을 확인한 뒤 부른다. 신청인은 본인, 수수료 없음, 담당자 칸은 '전자민원(인터넷 발급)'.
     */
    @Transactional
    public Issued issueOnline(long formId, long personId, String purpose, long memberId) {
        HwpFormVO f = forms.get(formId);
        if (f == null || !f.isInUse() || !"증명".equals(f.getCategory())) return Issued.fail("증명서 종류를 고르세요.");
        PersonVO p = persons.get(personId);
        if (p == null) return Issued.fail("인증서에 연결된 행정등록부 기록이 없습니다.");
        Kind kind = kind(f.getName());
        if (p.isDead()) return Issued.fail("사망으로 정리된 기록은 인터넷으로 발급할 수 없습니다.");
        CertService.Result r = certs.issueOnline(f.getName(), p.getName(), purpose, p.getRegNo(), memberId);
        if (!r.ok()) return Issued.fail(r.message());
        CertDocWriter.Sheet s = sheet(kind, p, r.issueNo(), p.getName(), purpose.trim(), "전자민원(인터넷 발급)", "");
        return fill(f, p, kind, s, r);
    }

    private Issued fill(HwpFormVO f, PersonVO p, Kind kind, CertDocWriter.Sheet s, CertService.Result r) {
        byte[] bytes;
        byte[] pdf;
        long t0 = System.nanoTime();
        try (InputStream in = forms.open(f)) {
            bytes = CertDocWriter.write(in, s);
            long t1 = System.nanoTime();
            pdf = egovframework.haengjeongnuli.cmm.hwp.HwpPdf.toPdf(bytes, f.getName() + " " + r.issueNo(), seal(kind));
            long t2 = System.nanoTime();
            java.nio.file.Files.createDirectories(store);
            java.nio.file.Files.write(store.resolve(r.issueNo() + ".pdf"), pdf);
            LOG.info("증명서 {} 만들기: 서식 채우기 {}ms, PDF 만들기 {}ms", r.issueNo(), (t1 - t0) / 1_000_000, (t2 - t1) / 1_000_000);
        } catch (Exception e) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return Issued.fail("서식을 채우지 못했습니다. 서식 파일을 확인하세요 (" + e.getClass().getSimpleName() + ").");
        }
        String file = (f.getName() + "_" + p.getName() + "_" + r.issueNo() + ".pdf").replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
        return new Issued(true, r.message(), r.issueNo(), file, pdf, bytes);
    }

    /**
     * 직인: 등·초본은 서식의 직인 그림을 발급자 줄("…부처장") 끝에 붙여 찍고,
     * 가족관계·기본증명은 서식에 직인이 없으므로 "전산정보책임관지인" 직인을 만들어 "…책임관" 줄 끝에 찍는다.
     */
    static egovframework.haengjeongnuli.cmm.hwp.HwpPdf.Seal seal(Kind kind) {
        return switch (kind) {
            case FULL, ABSTRACT -> new egovframework.haengjeongnuli.cmm.hwp.HwpPdf.Seal("부처장", "행정문서관리부처장직인", null);
            case FAMILY, BASIC -> new egovframework.haengjeongnuli.cmm.hwp.HwpPdf.Seal("중앙전산정보책임관", "전산정보책임관지인", null);
            default -> null;
        };
    }

    /** 기본등록표 '기타 행정 참고 사항': 행정등록부에 적은 그대로 (줄바꿈은 줄로). 없으면 빈칸 */
    static List<String> remarks(PersonVO p) {
        if (p.getRemark() == null || p.getRemark().isBlank()) return List.of("");
        return List.of(p.getRemark().split("\n"));
    }

    /** 참고 사항 줄 아래에 진위확인 안내를 붙인다 (참고 사항이 비었으면 안내만) */
    static List<String> withVerify(List<String> lines, String verify) {
        List<String> out = new ArrayList<>();
        for (String l : lines) if (!l.isBlank()) out.add(l);
        out.add(verify);
        return out;
    }

    private static String d(LocalDate x) { return x == null ? "" : x.format(ISO); }
    private static String ko(LocalDate x) { return x == null ? "" : x.format(KO); }
    private static String nz(String s) { return s == null ? "" : s; }

    private List<String> personRow(String label, PersonVO x) {
        if (x == null) return new ArrayList<>(List.of(label, "", "", "", "", ""));
        return new ArrayList<>(List.of(label, x.getFullName() + (x.isDead() ? " (사망)" : ""), ko(x.getBirthDate()), x.getRegNo(), x.getSexLabel(), nz(x.getBon())));
    }

    /** 이 사람이 지금 주소로 들어온 기록 */
    private PersonHistVO lastMove(PersonVO p) {
        PersonHistVO last = null;
        for (PersonHistVO h : persons.history(p.getPersonId())) {
            if (h.getAddress() != null) last = h;
        }
        return last;
    }

    CertDocWriter.Sheet sheet(Kind kind, PersonVO p, String issueNo, String applicant, String purpose, String staffName, String staffTel) {
        CertDocWriter.Sheet s = new CertDocWriter.Sheet();
        LocalDateTime now = LocalDateTime.now();
        String orgName = org.get("orgName", "");
        s.issueDate = now.toLocalDate();
        s.headerNo = issueNo;
        s.note = "문서확인번호 " + issueNo + " · 발급 " + now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        s.verifyLine = verifyLine(orgName);
        PersonVO subject = p;
        if (kind == Kind.FULL && p.getHouseholdId() != null && !p.isHead()) {
            PersonVO head = persons.get(p.getHouseholdId());
            if (head != null) subject = head;
        }
        // 누름틀 값 (서식에 누름틀을 넣었을 때)
        s.values.put("성명", p.getName());
        s.values.put("한자성명", nz(p.getNameHanja()));
        s.values.put("성명한자", p.getFullName());
        s.values.put("행정등록번호", p.getRegNo());
        s.values.put("생년월일", ko(p.getBirthDate()));
        s.values.put("성별", p.getSexLabel());
        s.values.put("본", nz(p.getBon()));
        s.values.put("등록기준지", p.getBasePlace());
        s.values.put("주소", p.getAddress());
        s.values.put("출생장소", nz(p.getBirthPlace()));
        s.values.put("신고일", ko(p.getReportDate()));
        s.values.put("문서확인번호", issueNo);
        s.values.put("발급일", ko(s.issueDate));
        s.values.put("발급시각", now.format(DateTimeFormatter.ofPattern("HH:mm")));
        s.values.put("발급기관", orgName);
        s.values.put("신청인", applicant);
        s.values.put("용도", purpose);
        s.values.put("담당자", staffName);
        s.values.put("담당자전화", nz(staffTel));

        s.label("등록기준지", List.of(List.of(p.getBasePlace())));
        s.label("성명(한자)", List.of(List.of(subject.getFullName())));
        s.label("행정등록번호", List.of(List.of(subject.getRegNo())));
        s.prefixes.put("문서확인번호:", "문서확인번호: " + issueNo);
        s.prefixes.put("담당자:", "담당자: " + staffName + "     전화: " + nz(staffTel));
        s.prefixes.put("신청인:", "신청인: " + applicant + "(" + d(s.issueDate) + ")");
        s.prefixes.put("용도 및 목적:", "용도 및 목적: " + purpose);
        s.prefixes.put("발급시각", "발급시각 : " + now.format(DateTimeFormatter.ofPattern("HH시 mm분")));

        s.self = personRow("본인", p);
        switch (kind) {
            case FAMILY -> {
                List<PersonVO[]> fam = persons.family(p);
                s.family.add(personRow("부", fam.get(0)[0]));
                s.family.add(personRow("모", fam.get(1)[0]));
                if (fam.get(2)[0] != null) s.family.add(personRow("배우자", fam.get(2)[0]));
                for (PersonVO c : fam.get(3)) s.family.add(personRow("자녀", c));
            }
            case BASIC -> {
                s.prefixes.put("[가족관계등록부작성일]", "[가족관계등록부작성일] " + ko(p.getRegisteredAt().toLocalDate()));
                s.prefixes.put("[출생장소]", "[출생장소]  " + nz(p.getBirthPlace()));
                s.prefixes.put("[신고일]", "[신고일]  " + ko(p.getReportDate()));
                s.prefixes.put("[신고인]", "[신고인]  " + ("이관".equals(p.getRegReason()) ? "이관 (" + nz(p.getFromOrg()) + ")" : nz(p.getReporter())));
            }
            case FULL -> {
                s.label("기타 행정 참고 사항", List.of(withVerify(remarks(subject), s.verifyLine)));
                s.note = null; // 문서확인번호는 머리말에
                PersonHistVO hm = lastMove(subject);
                s.label("현주소:", List.of(List.of(subject.getAddress()),
                        List.of(hm == null ? "" : d(hm.getEventDate()), ""),
                        List.of(hm == null ? "" : d(hm.getReportDate()), hm == null ? "" : hm.getEvent())));
                int no = 1;
                List<PersonVO> members = subject.getHouseholdId() == null ? List.of(subject) : persons.household(subject.getHouseholdId());
                for (PersonVO m : members) {
                    PersonHistVO h = lastMove(m);
                    s.slots.add(List.of(List.of(String.valueOf(no++)),
                            List.of(m.isHead() ? "세대주" : "세대원", m.isHead() ? "본인" : nz(m.getRelation())),
                            List.of(m.getFullName(), m.getRegNo()),
                            List.of(h == null ? "" : d(h.getEventDate()) + "      " + d(h.getReportDate()), m.getStatusLabel()),
                            List.of(h == null ? "" : h.getEvent())));
                }
            }
            case ABSTRACT -> {
                s.label("기타 행정 참고 사항", List.of(withVerify(remarks(p), s.verifyLine)));
                s.note = null;
                int no = 1;
                for (PersonHistVO h : persons.history(p.getPersonId())) {
                    if (h.getAddress() == null) continue;
                    String rel = "본인".equals(h.getRelation()) ? "세대주" : nz(h.getRelation());
                    s.slots.add(List.of(List.of(String.valueOf(no++)),
                            List.of(h.getAddress()),
                            List.of(d(h.getEventDate()), ""),
                            List.of(d(h.getReportDate()), h.getEvent()),
                            List.of(nz(h.getHeadName()) + "의 " + rel, p.getStatusLabel())));
                }
            }
            default -> { }
        }
        return s;
    }
}
