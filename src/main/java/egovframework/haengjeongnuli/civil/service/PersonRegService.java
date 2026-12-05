package egovframework.haengjeongnuli.civil.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import egovframework.haengjeongnuli.civil.service.impl.PersonRegMapper;
import egovframework.haengjeongnuli.cmm.LoginUser;

/**
 * 가상 행정등록부. 출생신고나 다른 기관에서 이관받아 사람을 등록하고 행정등록번호를 매긴다.
 * 행정등록번호: 생년월일(YYYYMMDD)-무작위 5자리-무작위 7자리-검증번호 1자리 (예: 20000101-48213-0937265-4).
 * 검증번호: 앞의 숫자 20개에 2,3,4,5,6,7,8,9,2,3,… 를 차례로 곱해 더하고, (11 - 합 % 11) % 10.
 * 숫자 하나를 잘못 적거나 이웃한 두 숫자를 바꿔 적으면 대부분 검증번호가 맞지 않아 걸러진다.
 * 세대는 세대주의 번호로 묶어 등본을 만들고, 주소가 바뀐 이력으로 초본을 만든다. 등록·변경은 창구 직원·관리자만.
 */
@Service
public class PersonRegService {

    public record Result(boolean ok, String message, Long id) {
        static Result fail(String m) { return new Result(false, m, null); }
    }

    /** 세대주와의 관계 */
    public static final List<String> RELATIONS = List.of("배우자", "자녀", "부", "모", "손자녀", "형제자매", "동거인", "기타");
    public static final Pattern REG_NO = Pattern.compile("(\\d{8})-(\\d{5})-(\\d{7})-(\\d)");
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    private final PersonRegMapper mapper;

    public PersonRegService(PersonRegMapper mapper) {
        this.mapper = mapper;
    }

    public boolean canUse(LoginUser u) {
        return u != null && (u.isCounterStaff() || u.isAdmin());
    }

    public PersonVO get(long id) { return mapper.selectById(id); }
    public PersonVO byRegNo(String regNo) { return regNo == null ? null : mapper.selectByRegNo(regNo.trim()); }
    public List<PersonVO> search(String q) { return mapper.search(q == null || q.isBlank() ? null : q.trim()); }
    public List<PersonVO> household(long householdId) { return mapper.selectHousehold(householdId); }
    public List<PersonVO> children(long id) { return mapper.selectChildren(id); }
    public List<PersonHistVO> history(long id) { return mapper.selectHist(id); }

    /** 검증번호: 숫자 20개에 2~9 가중치를 차례로 곱한 합으로 (11 - 합 % 11) % 10 */
    public static int checkDigit(String digits20) {
        int sum = 0;
        for (int i = 0; i < digits20.length(); i++) {
            sum += (digits20.charAt(i) - '0') * (2 + i % 8);
        }
        return (11 - sum % 11) % 10;
    }

    /** 앞 세 부분(YYYYMMDD-5자리-7자리)에 검증번호를 붙인다 */
    public static String withCheck(String body) {
        return body + "-" + checkDigit(body.replace("-", ""));
    }

    /** 새 행정등록번호 (무작위, 겹치지 않는 것은 저장 전에 확인) */
    public static String newRegNo(LocalDate birth) {
        String body = String.format("%04d%02d%02d-%05d-%07d", birth.getYear(), birth.getMonthValue(), birth.getDayOfMonth(),
                RANDOM.nextInt(100_000), RANDOM.nextInt(10_000_000));
        return withCheck(body);
    }

    /** 형식·생년월일·검증번호가 맞는지 */
    public static boolean validRegNo(String no, LocalDate birth) {
        if (no == null || birth == null) return false;
        var m = REG_NO.matcher(no.trim());
        if (!m.matches()) return false;
        if (!m.group(1).equals(String.format("%04d%02d%02d", birth.getYear(), birth.getMonthValue(), birth.getDayOfMonth()))) return false;
        return checkDigit(m.group(1) + m.group(2) + m.group(3)) == Integer.parseInt(m.group(4));
    }

    private String uniqueRegNo(LocalDate birth) {
        for (int i = 0; i < 20; i++) {
            String no = newRegNo(birth);
            if (mapper.selectByRegNo(no) == null) return no;
        }
        throw new IllegalStateException("행정등록번호를 만들지 못했습니다.");
    }

    /** 입력 공통 */
    public static class Form {
        public String name, nameHanja, sex, birthPlace, bon, basePlace, address, reporter, fromOrg, regNo, relation;
        public LocalDate birthDate, reportDate;
        public String fatherRegNo, motherRegNo, headRegNo;
    }

    private static String t(String s, int max) {
        if (s == null) return null;
        String v = s.strip();
        return v.isEmpty() ? null : v.length() > max ? v.substring(0, max) : v;
    }

    private String check(Form f) {
        if (t(f.name, 50) == null) return "이름을 입력하세요.";
        if (!"M".equals(f.sex) && !"F".equals(f.sex)) return "성별을 고르세요.";
        if (f.birthDate == null || f.birthDate.isAfter(LocalDate.now()) || f.birthDate.getYear() < 1800) return "생년월일을 바르게 입력하세요.";
        if (t(f.basePlace, 200) == null) return "등록기준지를 입력하세요.";
        return null;
    }

    /** 출생신고: 부·모의 번호로 가족을 잇고, 주소를 비우면 모(없으면 부)의 세대에 자녀로 들어간다 */
    @Transactional
    public Result birth(Form f, LoginUser me) {
        if (!canUse(me)) return Result.fail("창구 직원·관리자만 등록할 수 있습니다.");
        String bad = check(f);
        if (bad != null) return Result.fail(bad);
        PersonVO father = byRegNo(t(f.fatherRegNo, 30));
        PersonVO mother = byRegNo(t(f.motherRegNo, 30));
        if (t(f.fatherRegNo, 30) != null && father == null) return Result.fail("부의 행정등록번호를 찾지 못했습니다.");
        if (t(f.motherRegNo, 30) != null && mother == null) return Result.fail("모의 행정등록번호를 찾지 못했습니다.");
        if (father == null && mother == null) return Result.fail("출생신고는 부나 모 중 한 사람의 행정등록번호가 필요합니다. 부모가 등록부에 없으면 먼저 이관으로 등록하세요.");
        if (father != null && !"M".equals(father.getSex())) return Result.fail("부로 적은 사람의 성별이 남이 아닙니다.");
        if (mother != null && !"F".equals(mother.getSex())) return Result.fail("모로 적은 사람의 성별이 여가 아닙니다.");
        for (PersonVO p : new PersonVO[] {father, mother}) {
            if (p != null && !p.getBirthDate().isBefore(f.birthDate.minusYears(12))) return Result.fail(p.getName() + "의 생년월일이 자녀와 너무 가깝습니다.");
        }
        PersonVO parent = mother != null ? mother : father;
        PersonVO head = parent.getHouseholdId() == null ? parent : get(parent.getHouseholdId());
        String addr = t(f.address, 300);
        PersonVO v = base(f, me);
        v.setRegReason("출생신고");
        v.setFatherId(father == null ? null : father.getPersonId());
        v.setMotherId(mother == null ? null : mother.getPersonId());
        if (addr == null || addr.equals(parent.getAddress())) {
            v.setAddress(parent.getAddress());
            v.setHouseholdId(head.getPersonId());
            v.setRelation(head.getPersonId().equals(parent.getPersonId()) || head.getPersonId().equals(parent.getSpouseId()) ? "자녀" : "손자녀");
        } else {
            v.setAddress(addr);
            v.setHouseholdId(v.getPersonId());
            v.setRelation("본인");
        }
        if (v.getBirthPlace() == null) v.setBirthPlace(v.getAddress());
        mapper.insert(v);
        hist(v, "출생등록", v.getAddress(), f.birthDate, v.getReportDate(), "출생신고 (신고인 " + (v.getReporter() == null ? "-" : v.getReporter()) + ")", me);
        return new Result(true, "출생신고로 등록했습니다. 행정등록번호 " + v.getRegNo(), v.getPersonId());
    }

    /** 이관: 다른 기관에 등록돼 있던 사람을 받는다. 번호를 비우면 새로 매긴다 */
    @Transactional
    public Result transfer(Form f, LoginUser me) {
        if (!canUse(me)) return Result.fail("창구 직원·관리자만 등록할 수 있습니다.");
        String bad = check(f);
        if (bad != null) return Result.fail(bad);
        if (t(f.address, 300) == null) return Result.fail("주소를 입력하세요.");
        if (t(f.fromOrg, 100) == null) return Result.fail("이관 전 기관을 입력하세요.");
        String no = t(f.regNo, 30);
        if (no != null) {
            if (!validRegNo(no, f.birthDate)) return Result.fail("행정등록번호가 맞지 않습니다 (앞 8자리는 생년월일, 마지막 검증번호 확인). 형식: YYYYMMDD-5자리-7자리-검증번호");
            if (byRegNo(no) != null) return Result.fail("이미 등록된 행정등록번호입니다.");
        }
        PersonVO father = byRegNo(t(f.fatherRegNo, 30));
        PersonVO mother = byRegNo(t(f.motherRegNo, 30));
        if (t(f.fatherRegNo, 30) != null && father == null) return Result.fail("부의 행정등록번호를 찾지 못했습니다.");
        if (t(f.motherRegNo, 30) != null && mother == null) return Result.fail("모의 행정등록번호를 찾지 못했습니다.");
        PersonVO head = byRegNo(t(f.headRegNo, 30));
        if (t(f.headRegNo, 30) != null && (head == null || head.isDead())) return Result.fail("세대주의 행정등록번호를 찾지 못했습니다.");
        if (head != null && !head.isHead()) return Result.fail(head.getName() + "은(는) 세대주가 아닙니다.");
        String rel = head == null ? "본인" : t(f.relation, 20);
        if (head != null && (rel == null || !RELATIONS.contains(rel))) return Result.fail("세대주와의 관계를 고르세요.");
        PersonVO v = base(f, me);
        if (no != null) v.setRegNo(no);
        v.setRegReason("이관");
        v.setFromOrg(t(f.fromOrg, 100));
        v.setFatherId(father == null ? null : father.getPersonId());
        v.setMotherId(mother == null ? null : mother.getPersonId());
        v.setAddress(head == null ? t(f.address, 300) : head.getAddress());
        v.setHouseholdId(head == null ? v.getPersonId() : head.getPersonId());
        v.setRelation(rel);
        mapper.insert(v);
        hist(v, "이관", v.getAddress(), v.getReportDate(), v.getReportDate(), v.getFromOrg() + "에서 이관", me);
        return new Result(true, "이관으로 등록했습니다. 행정등록번호 " + v.getRegNo(), v.getPersonId());
    }

    private PersonVO base(Form f, LoginUser me) {
        PersonVO v = new PersonVO();
        v.setPersonId(mapper.nextId());
        v.setName(t(f.name, 50));
        v.setNameHanja(t(f.nameHanja, 50));
        v.setSex(f.sex);
        v.setBirthDate(f.birthDate);
        v.setRegNo(uniqueRegNo(f.birthDate));
        v.setBirthPlace(t(f.birthPlace, 200));
        v.setBon(t(f.bon, 20));
        v.setBasePlace(t(f.basePlace, 200));
        v.setAddress(t(f.address, 300));
        v.setReportDate(f.reportDate == null || f.reportDate.isAfter(LocalDate.now()) ? LocalDate.now() : f.reportDate);
        v.setReporter(t(f.reporter, 50));
        v.setStatus("ACTIVE");
        v.setRegisteredBy(me.getLoginId());
        v.setRegisteredAt(LocalDateTime.now());
        return v;
    }

    private void hist(PersonVO p, String event, String address, LocalDate eventDate, LocalDate reportDate, String detail, LoginUser me) {
        PersonHistVO h = new PersonHistVO();
        h.setHistId(mapper.nextHistId());
        h.setPersonId(p.getPersonId());
        h.setEvent(event);
        h.setAddress(address);
        h.setEventDate(eventDate);
        h.setReportDate(reportDate);
        PersonVO head = p.getHouseholdId() == null || p.getHouseholdId().equals(p.getPersonId()) ? p : get(p.getHouseholdId());
        h.setHeadName(head == null ? p.getName() : head.getName());
        h.setRelation(p.getRelation());
        h.setDetail(detail);
        h.setRecordedBy(me.getLoginId());
        h.setRecordedAt(LocalDateTime.now());
        mapper.insertHist(h);
    }

    /**
     * 전입(주소 이전). 세대주가 세대 전체로 옮기면 세대원도 같이 옮긴다.
     * 세대원 혼자 옮기거나 다른 세대에 들어가면(세대주 번호) 그 세대로 바뀐다.
     */
    @Transactional
    public Result move(long id, String address, LocalDate date, boolean whole, String headRegNo, String relation, LoginUser me) {
        if (!canUse(me)) return Result.fail("창구 직원·관리자만 할 수 있습니다.");
        PersonVO p = get(id);
        if (p == null || p.isDead()) return Result.fail("등록된 사람이 아니거나 사망으로 정리된 사람입니다.");
        LocalDate d = date == null || date.isAfter(LocalDate.now()) ? LocalDate.now() : date;
        if (d.isBefore(p.getBirthDate())) return Result.fail("전입일이 생년월일보다 빠릅니다.");
        PersonVO head = byRegNo(t(headRegNo, 30));
        if (t(headRegNo, 30) != null) {
            if (head == null || head.isDead() || !head.isHead()) return Result.fail("들어갈 세대의 세대주 행정등록번호를 확인하세요.");
            if (head.getPersonId().equals(p.getPersonId())) return Result.fail("자기 세대로는 옮길 수 없습니다.");
            if (relation == null || !RELATIONS.contains(relation)) return Result.fail("세대주와의 관계를 고르세요.");
            if (p.isHead() && household(p.getPersonId()).size() > 1) return Result.fail("세대원이 있는 세대주는 다른 세대에 들어가기 전에 세대원을 먼저 정리하세요.");
            p.setAddress(head.getAddress());
            p.setHouseholdId(head.getPersonId());
            p.setRelation(relation);
            mapper.updateAddress(p);
            hist(p, "전입", p.getAddress(), d, LocalDate.now(), head.getName() + " 세대로 전입", me);
            return new Result(true, p.getName() + "을(를) " + head.getName() + " 세대로 옮겼습니다.", id);
        }
        String addr = t(address, 300);
        if (addr == null) return Result.fail("새 주소를 입력하세요.");
        if (p.isHead() && whole) {
            int n = 0;
            for (PersonVO m : household(p.getPersonId())) {
                m.setAddress(addr);
                mapper.updateAddress(m);
                hist(m, "전입", addr, d, LocalDate.now(), "세대 전체 전입", me);
                n++;
            }
            return new Result(true, "세대 " + n + "명의 주소를 옮겼습니다.", id);
        }
        if (p.isHead() && household(p.getPersonId()).size() > 1) return Result.fail("세대원이 있는 세대주는 '세대 전체'로 옮기세요.");
        p.setAddress(addr);
        p.setHouseholdId(p.getPersonId());
        p.setRelation("본인");
        mapper.updateAddress(p);
        hist(p, "전입", addr, d, LocalDate.now(), "세대주로 전입", me);
        return new Result(true, p.getName() + "의 주소를 옮겼습니다 (새 세대주).", id);
    }

    @Transactional
    public Result marry(long id, String spouseRegNo, LocalDate date, LoginUser me) {
        if (!canUse(me)) return Result.fail("창구 직원·관리자만 할 수 있습니다.");
        PersonVO a = get(id);
        PersonVO b = byRegNo(t(spouseRegNo, 30));
        if (a == null || b == null) return Result.fail("배우자의 행정등록번호를 찾지 못했습니다.");
        if (a.getPersonId().equals(b.getPersonId())) return Result.fail("본인과는 혼인할 수 없습니다.");
        if (a.isDead() || b.isDead()) return Result.fail("사망으로 정리된 사람입니다.");
        if (a.getSpouseId() != null || b.getSpouseId() != null) return Result.fail("이미 배우자가 등록된 사람이 있습니다.");
        LocalDate d = date == null || date.isAfter(LocalDate.now()) ? LocalDate.now() : date;
        for (PersonVO p : List.of(a, b)) {
            if (p.getBirthDate().plusYears(18).isAfter(d)) return Result.fail(p.getName() + "은(는) 혼인일에 만 18세가 되지 않았습니다.");
        }
        mapper.updateSpouse(a.getPersonId(), b.getPersonId());
        mapper.updateSpouse(b.getPersonId(), a.getPersonId());
        hist(a, "혼인", null, d, LocalDate.now(), "배우자 " + b.getName(), me);
        hist(b, "혼인", null, d, LocalDate.now(), "배우자 " + a.getName(), me);
        return new Result(true, a.getName() + "·" + b.getName() + " 혼인을 기록했습니다.", id);
    }

    @Transactional
    public Result death(long id, LocalDate date, LoginUser me) {
        if (!canUse(me)) return Result.fail("창구 직원·관리자만 할 수 있습니다.");
        PersonVO p = get(id);
        if (p == null || p.isDead()) return Result.fail("이미 사망으로 정리됐거나 없는 사람입니다.");
        if (date == null || date.isAfter(LocalDate.now()) || date.isBefore(p.getBirthDate())) return Result.fail("사망일을 바르게 입력하세요.");
        if (p.isHead() && household(p.getPersonId()).size() > 1) return Result.fail("세대원이 있는 세대주입니다. 세대원을 다른 세대주로 먼저 옮기세요.");
        mapper.markDead(id, date);
        hist(p, "사망", null, date, LocalDate.now(), "사망신고", me);
        return new Result(true, p.getName() + " 사망을 기록했습니다.", id);
    }

    /** 기타 행정 참고 사항(병역·장애 등) 고치기. 빈칸이면 지운다 */
    @org.springframework.transaction.annotation.Transactional
    public Result remark(long id, String remark, LoginUser me) {
        if (!canUse(me)) return Result.fail("창구 직원·관리자만 할 수 있습니다.");
        PersonVO p = get(id);
        if (p == null) return Result.fail("없는 사람입니다.");
        String r = remark == null || remark.isBlank() ? null : remark.trim().replace("\r", "");
        if (r != null && r.length() > 500) return Result.fail("기타 행정 참고 사항은 500자까지 적을 수 있습니다.");
        mapper.updateRemark(id, r);
        hist(p, "참고사항", null, LocalDate.now(), LocalDate.now(), r == null ? "참고사항 지움" : (r.length() > 250 ? r.substring(0, 250) + "…" : r), me);
        return new Result(true, p.getName() + "의 기타 행정 참고 사항을 저장했습니다.", id);
    }

    /** 가족(부·모·배우자·자녀) */
    public List<PersonVO[]> family(PersonVO p) {
        List<PersonVO[]> out = new ArrayList<>();
        out.add(new PersonVO[] {p.getFatherId() == null ? null : get(p.getFatherId())});
        out.add(new PersonVO[] {p.getMotherId() == null ? null : get(p.getMotherId())});
        out.add(new PersonVO[] {p.getSpouseId() == null ? null : get(p.getSpouseId())});
        out.add(children(p.getPersonId()).toArray(new PersonVO[0]));
        return out;
    }

    public int count() { return mapper.count(); }
}
