package egovframework.haengjeongnuli.hr.service;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import egovframework.haengjeongnuli.approval.service.ApprovalForm;
import egovframework.haengjeongnuli.approval.service.ApprovalService;
import egovframework.haengjeongnuli.cmm.LoginUser;
import egovframework.haengjeongnuli.cmm.holiday.HolidayService;
import egovframework.haengjeongnuli.hr.service.impl.DutyMapper;

/**
 * 복무 신청: 신청 내용을 확인하고 전자결재 문서('복무 신청')로 올린다. 결재 결과가 곧 신청 결과다.
 * 연가는 남은 일수(부여 − 승인 − 결재 중) 안에서, 병가는 연 60일 안에서만 신청할 수 있다.
 */
@Service
public class DutyService {

    public record Result(boolean ok, String message, Long docId) {}

    /** 연가 현황 */
    public record LeaveSummary(Integer granted, double used, double pending) {
        public Double remaining() {
            return granted == null ? null : granted - used - pending;
        }
    }

    private final DutyMapper mapper;
    private final ApprovalService approvalService;
    private final HolidayService holidays;

    @org.springframework.beans.factory.annotation.Autowired
    private WorkPayService workPay;

    /** 출장 신청에 더 받는 값: 관내·관외, 하루 여행시간, 공용차량, 숙박 밤 수·지역 */
    public record TripInput(String area, Double hours, boolean officialCar, Integer nights, String region) {}

    public DutyService(DutyMapper mapper, ApprovalService approvalService, HolidayService holidays) {
        this.mapper = mapper;
        this.approvalService = approvalService;
        this.holidays = holidays;
    }

    public LeaveSummary leave(LoginUser u, int year) {
        return new LeaveSummary(LeavePolicy.granted(u.getHiredOn(), year),
                nz(mapper.sumDays(u.getLoginId(), DutyKind.ANNUAL.name(), year, "DONE")),
                nz(mapper.sumDays(u.getLoginId(), DutyKind.ANNUAL.name(), year, "PROG")));
    }

    public double sickUsed(LoginUser u, int year) {
        return nz(mapper.sumDays(u.getLoginId(), DutyKind.SICK.name(), year, "DONE"))
                + nz(mapper.sumDays(u.getLoginId(), DutyKind.SICK.name(), year, "PROG"));
    }

    public List<DutyRequestVO> list(LoginUser u, Integer year, int limit) {
        return mapper.selectByUser(u.getLoginId(), year, limit);
    }

    /** 근무일(토요일·일요일·공휴일 제외) 수 */
    public int workingDays(LocalDate from, LocalDate to) {
        int n = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            if (holidays.isWorkingDay(d)) {
                n++;
            }
        }
        return n;
    }

    /** 자녀 확인 (육아시간) — 없어도 동작 */
    private HrLeaveService hrLeave;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setHrLeave(HrLeaveService hrLeave) {
        this.hrLeave = hrLeave;
    }

    /** 대체휴무가 생기는 시간외근무 시간 (정규 근무시간 외 8시간 이상) */
    public static final double SUBSTITUTE_HOURS = 8;
    /** 육아시간 하루 최대 (분) */
    public static final int CHILDCARE_MAX_MINUTES = 120;

    public record Substitute(List<java.util.Map<String, Object>> earned, double used, double remaining) {}

    /** 대체휴무: 생긴 날(승인된 8시간 이상 시간외근무 1건당 1일) - 쓴 날(결재 중 포함) */
    public Substitute substitute(LoginUser me) {
        List<java.util.Map<String, Object>> earned = mapper.substituteEarned(me.getLoginId());
        double used = nz(mapper.sumDaysAll(me.getLoginId(), DutyKind.SUBSTITUTE.name()));
        return new Substitute(earned, used, Math.max(0, earned.size() - used));
    }

    /** 이 자녀로 육아시간을 쓴 날 수 */
    public int childcareDays(LoginUser me, String childLabel) {
        return childLabel == null ? 0 : mapper.childcareDays(me.getLoginId(), childLabel);
    }

    @Transactional
    public Result apply(DutyKind kind, LocalDate start, LocalDate end, String halfDay, String startTime, String endTime,
                        String destination, String reason, String approverId, LoginUser me) throws IOException {
        return apply(kind, start, end, halfDay, startTime, endTime, destination, reason, approverId, null, me);
    }

    @Transactional
    public Result apply(DutyKind kind, LocalDate start, LocalDate end, String halfDay, String startTime, String endTime,
                        String destination, String reason, String approverId, TripInput trip, LoginUser me) throws IOException {
        if (kind == null) {
            return fail("신청 종류를 고르세요.");
        }
        if (start == null) {
            return fail("날짜를 입력하세요.");
        }
        if (end == null || kind == DutyKind.OVERTIME) {
            end = start;
        }
        if (end.isBefore(start)) {
            return fail("끝나는 날이 시작하는 날보다 앞설 수 없습니다.");
        }
        if (ChronoUnit.DAYS.between(start, end) > 366) {
            return fail("기간이 너무 깁니다.");
        }
        String r = reason == null ? "" : reason.trim();
        if (r.isEmpty() || r.length() > 1000) {
            return fail("사유를 1,000자 이내로 적으세요.");
        }
        DutyRequestVO v = new DutyRequestVO();
        v.setKind(kind);
        v.setStartDate(start);
        v.setEndDate(end);
        v.setReason(r);

        if (kind.isLeave()) {
            String half = "AM".equals(halfDay) || "PM".equals(halfDay) ? halfDay : null;
            if (half != null && !start.equals(end)) {
                return fail("반일 휴가는 하루만 신청할 수 있습니다.");
            }
            int wd = workingDays(start, end);
            if (wd == 0) {
                return fail("고른 기간에 근무일이 없습니다 (토요일·일요일·공휴일 제외).");
            }
            double days = half != null ? 0.5 : wd;
            v.setHalfDay(half);
            v.setDays(days);
            if (mapper.countOverlap(me.getLoginId(), start, end, false) > 0) {
                return fail("이미 신청한 휴가·출장 기간과 겹칩니다.");
            }
            int year = start.getYear();
            if (end.getYear() != year) {
                return fail("해를 넘기는 휴가는 해마다 나누어 신청하세요.");
            }
            if (kind == DutyKind.ANNUAL) {
                LeaveSummary s = leave(me, year);
                if (s.granted() == null) {
                    return fail("임용일이 등록되지 않아 연가 일수를 계산할 수 없습니다. 관리자에게 인사정보 등록을 요청하세요.");
                }
                if (days > s.remaining()) {
                    return fail(String.format("남은 연가(%s일, 결재 중 포함)를 넘습니다.", fmt(s.remaining())));
                }
            }
            if (kind == DutyKind.SUBSTITUTE) {
                Substitute sub = substitute(me);
                if (days > sub.remaining()) {
                    return fail(String.format("남은 대체휴무(%s일)를 넘습니다. 대체휴무는 휴일·정규 근무시간 외에 %s시간 이상 근무해 인사 담당이 부여한 날만큼 생깁니다.",
                            fmt(sub.remaining()), fmt(SUBSTITUTE_HOURS)));
                }
            }
            if (kind == DutyKind.SICK && sickUsed(me, year) + days > LeavePolicy.SICK_LIMIT_DAYS) {
                return fail("병가는 연 60일 범위에서 허가할 수 있습니다 (지방공무원 복무규정 제7조의5).");
            }
        } else if (kind == DutyKind.TRIP) {
            String dest = destination == null ? "" : destination.trim();
            if (dest.isEmpty() || dest.length() > 200) {
                return fail("출장지를 입력하세요.");
            }
            if (mapper.countOverlap(me.getLoginId(), start, end, false) > 0) {
                return fail("이미 신청한 휴가·출장 기간과 겹칩니다.");
            }
            v.setDestination(dest);
            v.setDays((double) (ChronoUnit.DAYS.between(start, end) + 1));
            // 여비: 관내(근무지 내)·관외(근무지 외)
            TripInput t = trip == null ? new TripInput("OUT", null, false, null, null) : trip;
            TripExpenseCalculator.Area area = "IN".equals(t.area()) ? TripExpenseCalculator.Area.IN : TripExpenseCalculator.Area.OUT;
            double hrs = t.hours() == null ? 0 : t.hours();
            int nights = t.nights() == null ? 0 : t.nights();
            if (area == TripExpenseCalculator.Area.IN) {
                if (hrs <= 0 || hrs > 24) {
                    return fail("관내 출장은 하루 출장 여행시간(예: 3.5)을 적으세요. 4시간 이상이면 여비가 다릅니다.");
                }
                nights = 0;
            } else if (nights < 0 || nights > ChronoUnit.DAYS.between(start, end)) {
                return fail("숙박 밤 수는 0부터 출장 일수-1까지입니다.");
            }
            TripExpenseCalculator.Region region = WorkPayService.region(t.region());
            TripExpenseCalculator.Result est = workPay.estimateTrip(area, start, end, hrs, t.officialCar(), nights, region);
            v.setTripArea(area.name());
            v.setTripHours(area == TripExpenseCalculator.Area.IN ? hrs : null);
            v.setOfficialCar(t.officialCar() ? "Y" : "N");
            v.setLodgingNights(nights);
            v.setLodgingRegion(nights > 0 ? region.name() : null);
            v.setEstAmount(est.total());
        } else if (kind == DutyKind.CHILDCARE) {
            if (hrLeave == null) {
                return fail("육아시간을 신청할 수 없습니다.");
            }
            Long cid;
            try {
                cid = destination == null || destination.isBlank() ? null : Long.valueOf(destination.trim());
            } catch (NumberFormatException e) {
                cid = null;
            }
            java.util.Map<String, Object> child = hrLeave.child(me, cid);
            if (child == null) {
                return fail("육아시간을 쓸 자녀를 고르세요 (먼저 '자녀 등록'에서 등록).");
            }
            if (start.isAfter((LocalDate) child.get("childcareUntil"))) {
                return fail("육아시간은 8세 이하 또는 초등학교 2학년 이하 자녀에게 쓸 수 있습니다 (" + child.get("name") + ": " + child.get("childcareUntil") + "까지).");
            }
            LocalTime from;
            LocalTime to;
            try {
                from = LocalTime.parse(startTime);
                to = LocalTime.parse(endTime);
            } catch (DateTimeParseException | NullPointerException e) {
                return fail("시작·끝 시각을 입력하세요.");
            }
            long mins = ChronoUnit.MINUTES.between(from, to);
            if (mins <= 0) {
                return fail("끝 시각이 시작보다 뒤여야 합니다.");
            }
            if (mins > CHILDCARE_MAX_MINUTES) {
                return fail("육아시간은 하루 최대 2시간입니다.");
            }
            if (workingDays(start, start) == 0) {
                return fail("육아시간은 근무일에만 씁니다.");
            }
            if (start.isBefore(LocalDate.now().minusDays(7))) {
                return fail("지난 날짜는 7일 안에만 신청할 수 있습니다.");
            }
            if (mapper.countOverlap(me.getLoginId(), start, start, false) > 0) {
                return fail("그날 이미 휴가·출장·육아시간을 신청했습니다.");
            }
            v.setStartTime(from.toString());
            v.setEndTime(to.toString());
            v.setHours(Math.round(mins / 6.0) / 10.0);
            v.setDestination((String) child.get("label"));
        } else {
            LocalTime from;
            LocalTime to;
            try {
                from = LocalTime.parse(startTime);
                to = LocalTime.parse(endTime);
            } catch (DateTimeParseException | NullPointerException e) {
                return fail("시작·끝 시각을 입력하세요.");
            }
            if (to.equals(from)) {
                return fail("시작·끝 시각이 같습니다.");
            }
            // 끝 시각이 시작보다 이르면 자정을 넘겨 다음 날 끝나는 것으로 본다 (예: 22:00~01:00)
            long mins = to.isAfter(from) ? ChronoUnit.MINUTES.between(from, to) : ChronoUnit.MINUTES.between(from, to) + 24 * 60;
            double hours = Math.round(mins / 6.0) / 10.0;
            LocalDate todayDate = LocalDate.now();
            if (start.isBefore(todayDate.minusDays(7))) {
                return fail("시간외근무는 미리 명령을 받는 것이 원칙입니다. 부득이한 사후 신청도 7일 안에만 할 수 있습니다.");
            }
            if (start.isAfter(todayDate.plusDays(31))) {
                return fail("시간외근무는 한 달 안의 날짜만 신청할 수 있습니다.");
            }
            int dayCap = workPay.dailyCap();
            int monthCap = workPay.monthlyCap();
            if (hours > dayCap) {
                return fail("시간외근무 명령은 하루 " + dayCap + "시간을 넘을 수 없습니다 (지방공무원 수당 등에 관한 규정 제15조).");
            }
            java.time.YearMonth ym = java.time.YearMonth.from(start);
            double already = workPay.orderedHoursOf(me.getLoginId(), ym);
            if (already + hours > monthCap) {
                return fail(String.format("이달 시간외근무 명령이 %s시간이라 더하면 월 %d시간을 넘습니다.", fmt(already), monthCap));
            }
            if (mapper.countOverlap(me.getLoginId(), start, end, true) > 0) {
                return fail("그날 시간외근무를 이미 신청했습니다.");
            }
            v.setStartTime(from.toString());
            v.setEndTime(to.toString());
            v.setHours(hours);
        }

        // 전자결재 문서로 올린다
        ApprovalForm f = new ApprovalForm();
        f.setKind(ApprovalForm.DUTY);
        f.setRetention("1년");
        f.setDisclosure("공개");
        f.setReceiverType("internal");
        f.setTitle("[" + kind.getLabel() + "] " + me.getUserName() + " " + v.getPeriodText());
        f.setBody("1. 신청자: " + me.getUserName() + " " + me.position() + " (" + me.dept() + ")\n"
                + "2. 종류: " + kind.getLabel() + "\n"
                + "3. 기간: " + v.getPeriodText() + "\n"
                + (kind == DutyKind.CHILDCARE ? "4. 자녀: " + v.getDestination() + " (하루 최대 2시간, 2시간 미만도 하루 사용으로 셈)\n5. 사유: " + r : "")
                + (kind == DutyKind.CHILDCARE ? "" : (v.getDestination() != null ? "4. 출장지: " + v.getDestination() + " (" + v.getTripAreaLabel() + ")\n"
                        + "5. 어림 여비: " + String.format("%,d원", v.getEstAmount()) + " — "
                        + workPay.estimateTrip("IN".equals(v.getTripArea()) ? TripExpenseCalculator.Area.IN : TripExpenseCalculator.Area.OUT,
                                start, end, v.getTripHours() == null ? 0 : v.getTripHours(), "Y".equals(v.getOfficialCar()),
                                v.getLodgingNights() == null ? 0 : v.getLodgingNights(), WorkPayService.region(v.getLodgingRegion())).detail()
                        + "\n6. 사유: " : "4. 사유: ") + r));
        f.setFinalApprover(approverId);
        Map<String, String> errors = approvalService.validate(f, true, me, null);
        if (!errors.isEmpty()) {
            return fail(errors.containsKey("finalApprover") || errors.containsKey("reviewers")
                    ? "결재권자를 고르세요 (본인이 아닌 사용 중인 직원)." : errors.values().iterator().next());
        }
        long docId = approvalService.create(f, true, null, me);

        v.setReqId(mapper.nextId());
        v.setLoginId(me.getLoginId());
        v.setUserName(me.getUserName());
        v.setDeptName(me.getDeptName());
        v.setDocId(docId);
        v.setCreatedAt(LocalDateTime.now());
        mapper.insert(v);
        return new Result(true, kind.getLabel() + " 신청을 결재에 올렸습니다.", docId);
    }

    private static Result fail(String m) {
        return new Result(false, m, null);
    }

    private static double nz(Double d) {
        return d == null ? 0 : d;
    }

    public static String fmt(Double d) {
        if (d == null) {
            return "—";
        }
        return d == Math.floor(d) ? String.valueOf(d.longValue()) : String.valueOf(d);
    }
}
