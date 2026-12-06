package egovframework.haengjeongnuli.cmm.hwp;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import kr.dogfoot.hwplib.object.HWPFile;
import kr.dogfoot.hwplib.object.bodytext.ParagraphListInterface;
import kr.dogfoot.hwplib.object.bodytext.Section;
import kr.dogfoot.hwplib.object.bodytext.control.Control;
import kr.dogfoot.hwplib.object.bodytext.control.ControlTable;
import kr.dogfoot.hwplib.object.bodytext.control.table.Cell;
import kr.dogfoot.hwplib.object.bodytext.control.table.Row;
import kr.dogfoot.hwplib.object.bodytext.paragraph.Paragraph;
import kr.dogfoot.hwplib.object.bodytext.paragraph.charshape.CharPositionShapeIdPair;
import kr.dogfoot.hwplib.object.bodytext.paragraph.header.ParaHeader;
import kr.dogfoot.hwplib.object.bodytext.paragraph.text.HWPChar;
import kr.dogfoot.hwplib.object.bodytext.paragraph.text.HWPCharNormal;
import kr.dogfoot.hwplib.reader.HWPReader;
import kr.dogfoot.hwplib.writer.HWPWriter;

/**
 * 누름틀이 없는 증명서 서식을 표 칸의 이름으로 찾아 채운다. 서식에 견본 글자가 들어 있어도 지우고 새 값으로 쓴다.
 * <ul>
 * <li>이름 칸: '등록기준지', '성명(한자)', '행정등록번호', '현주소:', '기타 행정 참고 사항' 칸의 오른쪽 칸들</li>
 * <li>가족 표: 첫 칸이 '구분'이고 '행정등록번호' 칸이 있는 머리줄 아래 줄. '본인' 줄이면 본인, 아니면 부·모·배우자·자녀 (줄이 모자라면 늘린다)</li>
 * <li>목록 표: 첫 칸이 '번호'인 머리줄 아래 같은 모양의 줄 (등본의 세대원, 초본의 주소 변동). '이하 여백'은 마지막 줄 다음으로 옮긴다</li>
 * <li>머리글로 시작하는 문단: '[출생장소]', '신청인:'처럼 시작하는 문단 전체를 바꾼다</li>
 * <li>'????년 ??월 ??일' 같은 날짜 칸은 발급일로</li>
 * </ul>
 * 서식에 누름틀이 있으면 그 이름의 값도 채운다 (HwpFormFiller와 같은 규칙).
 */
public final class CertDocWriter {

    /** 채울 내용. 칸 값은 줄 목록(한 칸에 여러 줄) */
    public static final class Sheet {
        public final Map<String, String> values = new LinkedHashMap<>();
        public final Map<String, List<List<String>>> labels = new LinkedHashMap<>();
        public List<String> self;
        public final List<List<String>> family = new ArrayList<>();
        public final List<List<List<String>>> slots = new ArrayList<>();
        public final Map<String, String> prefixes = new LinkedHashMap<>();
        public LocalDate issueDate = LocalDate.now();
        public String note;
        /** 진위확인 안내 한 줄 (note 아래에 쓴다) */
        public String verifyLine;
        /** 머리말에 문서확인번호가 없으면 머리말 맨 앞에 "문서확인번호: 이 값" 을 넣는다 */
        public String headerNo;

        public Sheet label(String name, List<List<String>> cells) {
            labels.put(norm(name), cells);
            return this;
        }
    }

    private static final Pattern DATE = Pattern.compile("([0-9?]{4})(\\s*년\\s*)([0-9?]{2})(\\s*월\\s*)([0-9?]{2})(\\s*일)");
    private static final String MARKER = "==  이하 여백  ==";

    private CertDocWriter() {}

    public static byte[] write(InputStream template, Sheet s) throws Exception {
        HWPFile hwp = HWPReader.fromInputStream(template);
        if (HwpFormFiller.locked(hwp)) {
            throw new IllegalArgumentException("암호가 걸렸거나 배포용으로 저장된 서식은 채울 수 없습니다.");
        }
        boolean[] noteDone = {false};
        for (Section sec : hwp.getBodyText().getSectionList()) {
            widen(sec);
        }
        for (Section sec : hwp.getBodyText().getSectionList()) {
            for (int i = 0; i < sec.getParagraphCount(); i++) {
                Paragraph host = sec.getParagraph(i);
                if (host.getControlList() != null) {
                    for (Control c : host.getControlList()) {
                        if (c instanceof ControlTable t) {
                            table(t, host, s, noteDone);
                        } else if (c instanceof kr.dogfoot.hwplib.object.bodytext.control.ControlFooter ft) {
                            prefixes(ft.getParagraphList(), s.prefixes);
                        } else if (c instanceof kr.dogfoot.hwplib.object.bodytext.control.ControlHeader hd) {
                            prefixes(hd.getParagraphList(), s.prefixes);
                            headerNo(hd.getParagraphList(), s.headerNo);
                        }
                    }
                }
                date(host, s.issueDate);
            }
        }
        if (!noteDone[0] && s.note != null) {
            note(hwp, s.note, s.verifyLine);
        }
        HwpFormFiller.fillInto(hwp, s.values);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HWPWriter.toStream(hwp, out);
        return out.toByteArray();
    }

    private static void headerNo(ParagraphListInterface pl, String no) {
        if (no == null) return;
        for (int j = 0; j < pl.getParagraphCount(); j++) {
            if (norm(text(pl.getParagraph(j))).contains("문서확인번호")) return;
        }
        for (int j = 0; j < pl.getParagraphCount(); j++) {
            Paragraph p = pl.getParagraph(j);
            String tx = text(p);
            if (!tx.isBlank() && !hasControls(p)) {
                rewrite(p, "문서확인번호: " + no + "      " + tx.trim(), charShape(p));
                return;
            }
        }
    }

    /** 좌우 여백을 이만큼까지 줄인다 (15mm) */
    static final int SIDE = 4252;

    /**
     * 좌우 여백이 15mm 보다 넓은 서식은 여백을 15mm 로 줄이고, 생긴 폭을 본문 너비 표들에 더한다.
     * 행정등록번호 열이 있으면 그 열을, 없으면 가장 넓은 칸이 든 열을 넓힌다 — 번호가 한 줄에 들어가게.
     */
    static void widen(Section sec) {
        if (sec.getParagraphCount() == 0 || sec.getParagraph(0).getControlList() == null) return;
        kr.dogfoot.hwplib.object.bodytext.control.sectiondefine.PageDef pd = null;
        for (Control c : sec.getParagraph(0).getControlList()) {
            if (c instanceof kr.dogfoot.hwplib.object.bodytext.control.ControlSectionDefine sd) pd = sd.getPageDef();
        }
        if (pd == null) return;
        long left = pd.getLeftMargin(), right = pd.getRightMargin();
        long delta = Math.max(0, left - SIDE) + Math.max(0, right - SIDE);
        if (delta < 1000) return;
        long body = pd.getPaperWidth() - left - right;
        pd.setLeftMargin(Math.min(left, SIDE));
        pd.setRightMargin(Math.min(right, SIDE));
        for (int i = 0; i < sec.getParagraphCount(); i++) {
            Paragraph host = sec.getParagraph(i);
            if (host.getControlList() == null) continue;
            for (Control c : host.getControlList()) {
                if (c instanceof ControlTable t && t.getHeader().getWidth() >= body * 0.9) {
                    widenTable(t, delta);
                    if (host.getLineSeg() != null) host.deleteLineSeg();
                }
            }
        }
    }

    private static void widenTable(ControlTable t, long delta) {
        int target = -1;
        long widest = -1;
        for (Row row : t.getRowList()) {
            for (Cell c : row.getCellList()) {
                var lh = c.getListHeader();
                int last = lh.getColIndex() + Math.max(1, lh.getColSpan()) - 1;
                if (norm(text(c)).equals("행정등록번호")) {
                    target = last;
                }
            }
        }
        if (target < 0) {
            for (Row row : t.getRowList()) {
                for (Cell c : row.getCellList()) {
                    var lh = c.getListHeader();
                    if (lh.getWidth() > widest) {
                        widest = lh.getWidth();
                        target = lh.getColIndex() + Math.max(1, lh.getColSpan()) - 1;
                    }
                }
            }
        }
        if (target < 0) return;
        for (Row row : t.getRowList()) {
            for (Cell c : row.getCellList()) {
                var lh = c.getListHeader();
                int a = lh.getColIndex(), b = a + Math.max(1, lh.getColSpan()) - 1;
                if (a <= target && target <= b) {
                    lh.setWidth(lh.getWidth() + delta);
                    for (Paragraph p : c.getParagraphList()) {
                        if (p.getLineSeg() != null) p.deleteLineSeg();
                    }
                }
            }
        }
        t.getHeader().setWidth(t.getHeader().getWidth() + delta);
    }

    static String norm(String s) {
        return s == null ? "" : s.replaceAll("\\s+", "");
    }

    static String text(Cell c) {
        StringBuilder b = new StringBuilder();
        for (Paragraph p : c.getParagraphList()) {
            b.append(text(p));
        }
        return b.toString();
    }

    static String text(Paragraph p) {
        try {
            String t = p.getNormalString();
            return t == null ? "" : t;
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean hasControls(Paragraph p) {
        return p.getControlList() != null && !p.getControlList().isEmpty();
    }

    private static void table(ControlTable t, Paragraph host, Sheet s, boolean[] noteDone) {
        List<Row> rows = t.getRowList();
        for (int r = 0; r < rows.size(); r++) {
            List<Cell> cells = rows.get(r).getCellList();
            if (cells.isEmpty()) continue;
            String first = norm(text(cells.get(0)));
            if (first.equals("구분") && cells.stream().anyMatch(c -> norm(text(c)).equals("행정등록번호"))) {
                r = grid(t, host, r, s);
                continue;
            }
            if (first.equals("번호") && !s.slots.isEmpty()) {
                r = slots(t, r, s);
                continue;
            }
            for (int i = 0; i < cells.size(); i++) {
                String n = norm(text(cells.get(i)));
                List<List<String>> after = s.labels.get(n);
                if (n.equals(norm("기타 행정 참고 사항")) && s.note != null && after == null) {
                    after = List.of(s.verifyLine == null ? List.of(s.note) : List.of(s.note, s.verifyLine));
                    noteDone[0] = true;
                }
                if (after != null) {
                    for (int k = 0; k < after.size() && i + 1 + k < cells.size(); k++) {
                        setLines(cells.get(i + 1 + k), after.get(k));
                    }
                    i += after.size();
                }
            }
            for (Cell c : cells) {
                prefixes(c, s.prefixes);
            }
        }
    }

    /** 가족 표: 머리줄 다음 줄부터 채운다. 돌려주는 값은 마지막으로 본 줄 번호 */
    private static int grid(ControlTable t, Paragraph host, int hdr, Sheet s) {
        List<Row> rows = t.getRowList();
        int cols = rows.get(hdr).getCellList().size();
        int end = hdr + 1;
        while (end < rows.size() && rows.get(end).getCellList().size() == cols) end++;
        if (end == hdr + 1) return hdr;
        boolean selfTable = norm(text(rows.get(hdr + 1).getCellList().get(0))).equals("본인");
        List<List<String>> data = selfTable ? (s.self == null ? List.of() : List.of(s.self)) : s.family;
        if (data.isEmpty()) return end - 1;
        int have = end - hdr - 1;
        boolean simple = rows.subList(hdr, end).stream().allMatch(row -> row.getCellList().stream().allMatch(c -> c.getListHeader().getRowSpan() == 1));
        while (simple && have < data.size()) {
            Row src = rows.get(hdr + have);
            Row copy = src.clone();
            rows.add(hdr + have + 1, copy);
            t.getTable().getCellCountOfRowList().add(hdr + have + 1, copy.getCellList().size());
            t.getTable().setRowCount(rows.size());
            long h = src.getCellList().get(0).getListHeader().getHeight();
            t.getHeader().setHeight(t.getHeader().getHeight() + h);
            have++;
            end++;
        }
        for (int k = 0; k < rows.size(); k++) {
            for (Cell c : rows.get(k).getCellList()) {
                c.getListHeader().setRowIndex(k);
            }
        }
        if (host.getLineSeg() != null) host.deleteLineSeg();
        for (int i = 0; i < have; i++) {
            List<Cell> cells = rows.get(hdr + 1 + i).getCellList();
            List<String> d = i < data.size() ? data.get(i) : null;
            for (int c = 0; c < cells.size(); c++) {
                if (d == null) {
                    if (c > 0) setLines(cells.get(c), List.of(""));
                } else {
                    setLines(cells.get(c), List.of(c < d.size() && d.get(c) != null ? d.get(c) : ""));
                }
            }
        }
        return end - 1;
    }

    /** 목록 표 (등본 세대원·초본 주소 변동) */
    private static int slots(ControlTable t, int hdr, Sheet s) {
        List<Row> rows = t.getRowList();
        List<Integer> sig = sig(rows.get(hdr));
        moveOddRowsDown(t, hdr, sig);
        List<Row> slots = new ArrayList<>();
        Cell marker = null;
        int r = hdr + 1;
        for (; r < rows.size(); r++) {
            Row row = rows.get(r);
            String first = norm(text(row.getCellList().get(0)));
            if (first.startsWith("기타")) break;
            boolean isMarker = row.getCellList().stream().anyMatch(c -> norm(text(c)).contains("이하여백"));
            if (isMarker) {
                marker = row.getCellList().stream().filter(c -> norm(text(c)).contains("이하여백")).findFirst().orElse(null);
            } else if (sig(row).equals(sig)) {
                slots.add(row);
            }
        }
        for (int i = 0; i < slots.size(); i++) {
            List<Cell> cells = slots.get(i).getCellList();
            List<List<String>> d = i < s.slots.size() ? s.slots.get(i) : null;
            for (int c = 0; c < cells.size(); c++) {
                setLines(cells.get(c), d != null && c < d.size() ? d.get(c) : List.of(""));
            }
        }
        if (marker != null) {
            setLines(marker, List.of(""));
        }
        if (s.slots.size() < slots.size()) {
            List<Cell> cells = slots.get(s.slots.size()).getCellList();
            if (cells.size() > 1) setLines(cells.get(1), List.of(MARKER));
        }
        return r - 1;
    }

    /**
     * 칸 나눔이 다른 줄(예: 칸이 합쳐진 빈 줄)이 목록 칸 사이에 끼어 있으면 목록 끝(기타 줄 바로 위)으로 옮긴다.
     * 그대로 두면 세대원 사이에 빈 줄이 생긴다. 줄 합침(rowSpan)이 있는 표는 건드리지 않는다.
     */
    private static void moveOddRowsDown(ControlTable t, int hdr, List<Integer> sig) {
        List<Row> rows = t.getRowList();
        int end = hdr + 1;
        while (end < rows.size() && !norm(text(rows.get(end).getCellList().get(0))).startsWith("기타")) end++;
        List<Row> region = new ArrayList<>(rows.subList(hdr + 1, end));
        for (Row row : region) {
            for (Cell c : row.getCellList()) if (c.getListHeader().getRowSpan() != 1) return;
        }
        List<Row> normal = new ArrayList<>();
        List<Row> odd = new ArrayList<>();
        for (Row row : region) (sig(row).equals(sig) ? normal : odd).add(row);
        if (odd.isEmpty() || normal.isEmpty()) return;
        // 맨 끝에 이미 몰려 있으면 그대로
        boolean already = true;
        for (int i = 0; i < normal.size(); i++) if (region.get(i) != normal.get(i)) already = false;
        if (already) return;
        List<Integer> counts = t.getTable().getCellCountOfRowList();
        List<Integer> oldCounts = new ArrayList<>();
        for (Row row : region) oldCounts.add(counts.get(hdr + 1 + region.indexOf(row)));
        List<Row> order = new ArrayList<>(normal);
        order.addAll(odd);
        for (int i = 0; i < order.size(); i++) {
            Row row = order.get(i);
            int idx = hdr + 1 + i;
            rows.set(idx, row);
            counts.set(idx, oldCounts.get(region.indexOf(row)));
            for (Cell c : row.getCellList()) c.getListHeader().setRowIndex(idx);
        }
    }

    private static List<Integer> sig(Row row) {
        List<Integer> out = new ArrayList<>();
        for (Cell c : row.getCellList()) out.add(c.getListHeader().getColIndex());
        return out;
    }

    private static void prefixes(Cell c, Map<String, String> prefixes) {
        prefixes(c.getParagraphList(), prefixes);
    }

    private static void prefixes(ParagraphListInterface pl, Map<String, String> prefixes) {
        if (prefixes.isEmpty()) return;
        for (int j = 0; j < pl.getParagraphCount(); j++) {
            Paragraph p = pl.getParagraph(j);
            String tx = norm(text(p));
            for (Map.Entry<String, String> e : prefixes.entrySet()) {
                if (!tx.isEmpty() && tx.startsWith(norm(e.getKey()))) {
                    replaceParagraph(pl, j, e.getValue());
                    break;
                }
            }
        }
    }

    /**
     * 칸의 글을 줄 목록으로 바꾼다. 첫 문단은 그 자리에서 글자만 바꾸고(단 정의 같은 개체는 그대로), 둘째 줄부터는
     * 첫 문단의 모양(글자·문단)으로 새 문단을 만든다. 둘째 문단 이후에 그림·표가 든 칸은 건드리지 않는다.
     */
    static boolean setLines(Cell cell, List<String> lines) {
        var pl = cell.getParagraphList();
        if (pl.getParagraphCount() == 0) return false;
        for (int i = 1; i < pl.getParagraphCount(); i++) {
            if (hasControls(pl.getParagraph(i))) return false;
        }
        List<String> ls = lines == null || lines.isEmpty() ? List.of("") : lines;
        Paragraph first = pl.getParagraph(0);
        Paragraph tpl = first;
        for (Paragraph p : pl) {
            if (!text(p).isBlank()) {
                tpl = p;
                break;
            }
        }
        long charShape = charShape(tpl);
        if (!rewrite(first, ls.get(0), charShape)) return false;
        while (pl.getParagraphCount() > 1) {
            pl.deleteParagraph(pl.getParagraphCount() - 1);
        }
        int paraShape = first.getHeader().getParaShapeId();
        short style = first.getHeader().getStyleId();
        first.getHeader().setLastInList(ls.size() == 1);
        for (int i = 1; i < ls.size(); i++) {
            build(pl.addNewParagraph(), ls.get(i), paraShape, style, charShape, i == ls.size() - 1);
        }
        cell.getListHeader().setParaCount(ls.size());
        return true;
    }

    /** 문단의 글자만 바꾼다. 개체 문자(단 정의·표·그림 등)는 남긴다 */
    static boolean rewrite(Paragraph p, String raw, long charShape) {
        String value = HwpFormFiller.clean(raw == null ? "" : raw);
        if (p.getText() == null) {
            p.createText();
        }
        List<HWPChar> chars = p.getText().getCharList();
        chars.removeIf(ch -> ch.getType() == kr.dogfoot.hwplib.object.bodytext.paragraph.text.HWPCharType.Normal
                || (ch.getType() == kr.dogfoot.hwplib.object.bodytext.paragraph.text.HWPCharType.ControlChar && ch.getCode() != 13));
        boolean hasEnd = !chars.isEmpty() && chars.get(chars.size() - 1).getCode() == 13;
        try {
            p.getText().insertString(hasEnd ? chars.size() - 1 : chars.size(), value);
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
        int size = p.getText().getCharSize();
        p.getHeader().setCharacterCount(size + (hasEnd ? 0 : 1));
        p.createCharShape();
        p.getCharShape().addParaCharShape(0, charShape);
        p.getHeader().setCharShapeCount(1);
        if (p.getRangeTag() != null && p.getHeader().getRangeTagCount() > 0) {
            p.getRangeTag().getRangeTagItemList().clear();
            p.getHeader().setRangeTagCount(0);
        }
        if (p.getLineSeg() != null) p.deleteLineSeg();
        return true;
    }

    private static void replaceParagraph(ParagraphListInterface pl, int j, String value) {
        Paragraph old = pl.getParagraph(j);
        rewrite(old, value, charShape(old));
    }

    private static long charShape(Paragraph p) {
        if (p.getCharShape() != null && !p.getCharShape().getPositonShapeIdPairList().isEmpty()) {
            List<CharPositionShapeIdPair> list = p.getCharShape().getPositonShapeIdPairList();
            return list.get(0).getShapeId();
        }
        return 0;
    }

    private static void build(Paragraph p, String raw, int paraShape, short style, long charShape, boolean last) {
        String text = HwpFormFiller.clean(raw == null ? "" : raw);
        ParaHeader h = p.getHeader();
        h.setLastInList(last);
        h.setParaShapeId(paraShape);
        h.setStyleId(style);
        h.setCharShapeCount(1);
        h.setRangeTagCount(0);
        h.setLineAlignCount(1);
        h.setInstanceID(0);
        h.setIsMergedByTrack(0);
        h.setCharacterCount(text.length() + 1);
        p.createText();
        try {
            p.getText().addString(text);
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
        p.createCharShape();
        p.getCharShape().addParaCharShape(0, charShape);
    }

    /** '????년 ??월 ??일'의 물음표를 발급일 숫자로 (글자 수가 같아 문단의 다른 개체는 그대로) */
    private static void date(Paragraph p, LocalDate d) {
        if (p.getText() == null) return;
        String tx = text(p);
        Matcher m = DATE.matcher(tx);
        if (!m.find() || !(m.group(1) + m.group(3) + m.group(5)).contains("?")) return;
        String target = tx.substring(0, m.start()) + String.format("%04d", d.getYear()) + m.group(2)
                + String.format("%02d", d.getMonthValue()) + m.group(4) + String.format("%02d", d.getDayOfMonth()) + m.group(6)
                + tx.substring(m.end());
        if (target.length() != tx.length()) return;
        List<HWPChar> chars = p.getText().getCharList();
        int k = 0;
        for (int i = 0; i < chars.size() && k < tx.length(); i++) {
            HWPChar ch = chars.get(i);
            if (ch instanceof HWPCharNormal n) {
                if (n.getCode() == '?' && target.charAt(k) != '?') {
                    chars.set(i, new HWPCharNormal(target.charAt(k)));
                }
                k++;
            }
        }
    }

    /** 참고 칸이 없는 서식: 발급 기관 줄 다음의 빈 문단에 문서확인번호를 쓴다 */
    private static void note(HWPFile hwp, String note, String verifyLine) {
        for (Section sec : hwp.getBodyText().getSectionList()) {
            int dateAt = -1;
            for (int i = 0; i < sec.getParagraphCount(); i++) {
                if (DATE.matcher(text(sec.getParagraph(i))).find()) dateAt = i;
            }
            if (dateAt < 0) continue;
            int i = dateAt + 1;
            while (i < sec.getParagraphCount() && text(sec.getParagraph(i)).isBlank()) i++;
            for (i = i + 1; i < sec.getParagraphCount(); i++) {
                Paragraph p = sec.getParagraph(i);
                if (text(p).isBlank() && !hasControls(p)) {
                    // 날짜 줄과 같은 보통 글자로 (발급기관 줄의 큰 굵은 글자를 물려받지 않게)
                    rewrite(p, note, charShape(sec.getParagraph(dateAt)));
                    if (verifyLine != null && i + 1 < sec.getParagraphCount()) {
                        Paragraph q = sec.getParagraph(i + 1);
                        if (text(q).isBlank() && !hasControls(q)) rewrite(q, verifyLine, charShape(sec.getParagraph(dateAt)));
                        else rewrite(p, note + "  " + verifyLine, charShape(sec.getParagraph(dateAt)));
                    }
                    return;
                }
            }
        }
    }
}
