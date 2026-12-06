package egovframework.haengjeongnuli.cmm.hwp;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;

import kr.dogfoot.hwplib.object.HWPFile;
import kr.dogfoot.hwplib.object.bindata.EmbeddedBinaryData;
import kr.dogfoot.hwplib.object.bodytext.Section;
import kr.dogfoot.hwplib.object.bodytext.control.Control;
import kr.dogfoot.hwplib.object.bodytext.control.ControlFooter;
import kr.dogfoot.hwplib.object.bodytext.control.ControlHeader;
import kr.dogfoot.hwplib.object.bodytext.control.ControlSectionDefine;
import kr.dogfoot.hwplib.object.bodytext.control.ControlTable;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.CtrlHeaderGso;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.gso.HorzRelTo;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.gso.RelativeArrange;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.gso.VertRelTo;
import kr.dogfoot.hwplib.object.bodytext.control.gso.ControlPicture;
import kr.dogfoot.hwplib.object.bodytext.control.gso.ControlRectangle;
import kr.dogfoot.hwplib.object.bodytext.control.gso.GsoControl;
import kr.dogfoot.hwplib.object.bodytext.control.sectiondefine.PageDef;
import kr.dogfoot.hwplib.object.bodytext.control.table.Cell;
import kr.dogfoot.hwplib.object.bodytext.control.table.ListHeaderForCell;
import kr.dogfoot.hwplib.object.bodytext.control.table.Row;
import kr.dogfoot.hwplib.object.bodytext.paragraph.Paragraph;
import kr.dogfoot.hwplib.object.bodytext.paragraph.charshape.CharPositionShapeIdPair;
import kr.dogfoot.hwplib.object.bodytext.paragraph.text.HWPChar;
import kr.dogfoot.hwplib.object.bodytext.paragraph.text.HWPCharType;
import kr.dogfoot.hwplib.object.docinfo.BinData;
import kr.dogfoot.hwplib.object.docinfo.BorderFill;
import kr.dogfoot.hwplib.object.docinfo.CharShape;
import kr.dogfoot.hwplib.object.docinfo.DocInfo;
import kr.dogfoot.hwplib.object.docinfo.ParaShape;
import kr.dogfoot.hwplib.object.docinfo.borderfill.BorderType;
import kr.dogfoot.hwplib.object.docinfo.borderfill.EachBorder;
import kr.dogfoot.hwplib.object.docinfo.parashape.LineSpaceSort;
import kr.dogfoot.hwplib.object.etc.Color4Byte;
import kr.dogfoot.hwplib.reader.HWPReader;

/**
 * 채운 한글(HWP) 증명서를 PDF 로 바꾼다. 한글 프로그램 없이 서버에서 만든다.
 * 쪽 크기·여백, 머리말·꼬리말, 표(칸 너비·합친 칸·테두리·배경), 글자 크기·굵기, 문단 정렬·줄 간격,
 * 종이·쪽 기준으로 놓인 그림(관인 등)을 옮긴다. 장평·글꼴 종류는 옮기지 않고 나눔고딕(OFL)으로 쓴다.
 * 만든 PDF 는 고칠 수 없게(인쇄·복사만 되게) 권한을 건다.
 */
public final class HwpPdf {

    private static final String FONT = "NanumGothic";
    /** 나눔고딕에 없는 한자는 이 글꼴로 (글자마다 대체) */
    private static final String HANJA = "HanjaFallback";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final HWPFile hwp;
    private final DocInfo info;
    private final StringBuilder out = new StringBuilder(64 * 1024);

    /** 지금 그리는 문단의 글자 크기 배율 (칸에 한 줄로 들어가게 줄일 때) */
    private double scale = 1.0;
    /** 지금 그리는 문단을 줄바꿈 없이 그릴지 */
    private boolean noWrap = false;

    /** 종이를 1/fit 배로 키워 그린다 (나중에 fit 배로 줄여 원래 크기로) */
    private final double fit;

    /**
     * 직인: anchor 글이 든 문단의 끝 글자에 겹쳐 찍는다. png 가 null 이면 서식에 종이 기준으로 놓인 직인 그림을 쓰고,
     * 그것도 없으면 text 로 붉은 네모 직인을 만든다. 서식의 종이 기준 직인 그림은 그리지 않는다(옮겨 찍으므로).
     */
    public record Seal(String anchor, String text, byte[] png) {}

    private Seal seal;
    private String pad = "";
    private String sealSrc;
    private double sealMm = 22;
    private boolean sealDone;
    /** 직인 찍은 문단 뒤에 직인 아래쪽 반만큼 자리를 비운다 (쪽 끝에서 잘리지 않게) */
    private boolean sealGap;
    /** 키운 종이에서 원래 종이가 놓인 왼쪽 위치 */
    private double extraX;

    private HwpPdf(HWPFile hwp, double fit) {
        this.hwp = hwp;
        this.fit = fit;
        this.info = hwp.getDocInfo();
    }

    /**
     * HWP 바이트 → PDF 바이트. 채운 값 때문에 한 쪽을 넘치면 종이를 조금씩 키워(최대 1/0.76배) 다시 그린 뒤
     * 원래 종이 크기로 줄여 담는다 — 증명서가 둘째 쪽으로 밀리지 않게.
     */
    public static byte[] toPdf(byte[] hwpBytes, String title) throws Exception {
        return toPdf(hwpBytes, title, null);
    }

    public static byte[] toPdf(byte[] hwpBytes, String title, Seal seal) throws Exception {
        double[] fits = {1.0, 0.94, 0.88, 0.82, 0.76};
        byte[] pdf = null;
        double used = 1.0;
        for (double f : fits) {
            HWPFile hwp = HWPReader.fromInputStream(new ByteArrayInputStream(hwpBytes));
            int sections = Math.max(1, hwp.getBodyText().getSectionList().size());
            HwpPdf r = new HwpPdf(hwp, f);
            r.seal = seal;
            pdf = render(r.html(title));
            used = f;
            int pages;
            try (PDDocument d = Loader.loadPDF(pdf)) {
                pages = d.getNumberOfPages();
            }
            if (pages <= sections) break;
        }
        if (used < 1.0) pdf = shrink(pdf, used);
        return protect(pdf);
    }

    private static byte[] render(String html) throws Exception {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        PdfRendererBuilder b = new PdfRendererBuilder();
        b.useFastMode();
        b.useFont(() -> font("NanumGothic-Regular.ttf"), FONT, 400, FontStyle.NORMAL, true);
        b.useFont(() -> font("NanumGothic-Bold.ttf"), FONT, 700, FontStyle.NORMAL, true);
        b.useFont(() -> font("NotoSansKR-Hanja.ttf"), HANJA, 400, FontStyle.NORMAL, true);
        b.useFont(() -> font("NotoSansKR-Hanja.ttf"), HANJA, 700, FontStyle.NORMAL, true);
        b.withHtmlContent(html, null);
        b.toStream(raw);
        b.run();
        return raw.toByteArray();
    }

    /** 키운 종이에 그린 쪽들을 f 배로 줄여 원래 크기 종이에 담는다 */
    private static byte[] shrink(byte[] pdf, double f) throws Exception {
        try (PDDocument src = Loader.loadPDF(pdf); PDDocument dst = new PDDocument()) {
            org.apache.pdfbox.multipdf.LayerUtility lu = new org.apache.pdfbox.multipdf.LayerUtility(dst);
            for (int i = 0; i < src.getNumberOfPages(); i++) {
                org.apache.pdfbox.pdmodel.PDPage sp = src.getPage(i);
                org.apache.pdfbox.pdmodel.common.PDRectangle box = sp.getMediaBox();
                org.apache.pdfbox.pdmodel.PDPage page = new org.apache.pdfbox.pdmodel.PDPage(
                        new org.apache.pdfbox.pdmodel.common.PDRectangle((float) (box.getWidth() * f), (float) (box.getHeight() * f)));
                dst.addPage(page);
                org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject form = lu.importPageAsForm(src, i);
                try (org.apache.pdfbox.pdmodel.PDPageContentStream cs = new org.apache.pdfbox.pdmodel.PDPageContentStream(dst, page)) {
                    cs.transform(org.apache.pdfbox.util.Matrix.getScaleInstance((float) f, (float) f));
                    cs.drawForm(form);
                }
            }
            dst.getDocumentInformation().setTitle(src.getDocumentInformation().getTitle());
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            dst.save(o);
            return o.toByteArray();
        }
    }

    /** 시험·미리보기용: 변환에 쓰는 XHTML */
    public static String toHtml(byte[] hwpBytes, String title) throws Exception {
        return new HwpPdf(HWPReader.fromInputStream(new ByteArrayInputStream(hwpBytes)), 1.0).html(title);
    }

    /** 글꼴 파일은 한 번만 읽어 둔다 (증명서마다 7MB 를 다시 읽지 않게) */
    private static final java.util.Map<String, byte[]> FONTS = new java.util.concurrent.ConcurrentHashMap<>();

    private static InputStream font(String name) {
        byte[] b = FONTS.computeIfAbsent(name, n -> {
            try (InputStream in = HwpPdf.class.getResourceAsStream("/fonts/" + n)) {
                if (in == null) throw new IllegalStateException("글꼴 파일이 없습니다: " + n);
                return in.readAllBytes();
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
        return new ByteArrayInputStream(b);
    }

    /** 서버를 켤 때 한 번 미리 그려 둔다 (첫 발급이 느리지 않게: 글꼴 읽기, 변환기 준비) */
    public static void warmUp() {
        try {
            protect(render("<html><head><style>body{font-family:'" + FONT + "','" + HANJA + "';}</style></head>"
                    + "<body><p>행정누리 準備</p><p style='font-weight:700'>증명서</p></body></html>"));
        } catch (Exception e) {
            // 미리 그리기는 실패해도 상관없다
        }
    }

    /** 고치기·주석 달기를 막는다. 여는 데는 비밀번호가 없고, 권한 비밀번호는 아무도 모르게 매번 새로 만든다 */
    private static byte[] protect(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            AccessPermission ap = new AccessPermission();
            ap.setCanModify(false);
            ap.setCanModifyAnnotations(false);
            ap.setCanAssembleDocument(false);
            ap.setCanFillInForm(false);
            ap.setCanPrint(true);
            ap.setCanPrintFaithful(true);
            ap.setCanExtractContent(true);
            ap.setCanExtractForAccessibility(true);
            byte[] owner = new byte[24];
            RANDOM.nextBytes(owner);
            StandardProtectionPolicy pp = new StandardProtectionPolicy(HexFormat.of().formatHex(owner), "", ap);
            pp.setEncryptionKeyLength(256);
            doc.protect(pp);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            doc.save(o);
            return o.toByteArray();
        }
    }

    // ===== 단위 =====

    /** HWPUNIT(1/7200 인치) → mm */
    static String mm(double hu) {
        return String.format(Locale.ROOT, "%.2fmm", hu / 7200.0 * 25.4);
    }

    static String color(Color4Byte c) {
        return String.format("#%02x%02x%02x", c.getR(), c.getG(), c.getB());
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '&' -> b.append("&amp;");
                case '"' -> b.append("&quot;");
                default -> {
                    if (ch >= 0x20 || ch == '\n') b.append(ch);
                }
            }
        }
        return b.toString();
    }

    // ===== 문서 =====

    private String html(String title) {
        out.append("<!DOCTYPE html><html><head><meta charset=\"UTF-8\"/><title>").append(esc(title == null ? "증명서" : title)).append("</title><style>");
        PageDef pd = pageDef();
        double top = pd == null ? 5668 : pd.getTopMargin() + pd.getHeaderMargin();
        double bottom = pd == null ? 4252 : pd.getBottomMargin() + pd.getFooterMargin();
        double left = pd == null ? 8504 : pd.getLeftMargin();
        double right = pd == null ? 8504 : pd.getRightMargin();
        double w = (pd == null ? 59528 : pd.getPaperWidth()) / fit;
        double h = (pd == null ? 84186 : pd.getPaperHeight()) / fit;
        extraX = ((pd == null ? 59528 : pd.getPaperWidth()) / fit - (pd == null ? 59528 : pd.getPaperWidth())) / 2;
        left += extraX;
        right += extraX;
        sealPrepare();
        // 좌우 여백은 쪽 여백 대신 안쪽 띄움으로 — 종이 가장자리에 걸친 그림이 잘리지 않게
        pad = "padding-left:" + mm(left) + ";padding-right:" + mm(right) + ";";
        out.append("@page{size:").append(mm(w)).append(' ').append(mm(h)).append(";margin:")
                .append(mm(top)).append(" 0 ").append(mm(bottom)).append(" 0")
                .append(";@top-center{content:element(hd);vertical-align:bottom;width:100%}")
                .append("@bottom-center{content:element(ft);vertical-align:top;width:100%}}")
                .append("body{margin:0;font-family:'").append(FONT).append("','").append(HANJA).append("';font-size:10pt;color:#000}")
                .append("p{margin:0;white-space:pre-wrap;word-wrap:break-word}")
                .append("table{border-collapse:collapse;table-layout:fixed}")
                .append("td{overflow:hidden;word-wrap:break-word}")
                .append(".sec{position:relative}.abs{position:absolute}.fix{position:fixed}.hd{position:running(hd)}.ft{position:running(ft)}")
                .append("</style></head><body>");
        int si = 0;
        for (Section s : hwp.getBodyText().getSectionList()) {
            PageDef spd = sectionPage(s);
            double ox = spd == null ? left - extraX : spd.getLeftMargin();
            double oy = spd == null ? top : spd.getTopMargin() + spd.getHeaderMargin();
            out.append("<div class=\"sec\" style=\"").append(pad).append(si++ > 0 ? "page-break-before:always" : "").append("\">");
            for (Paragraph p : s.getParagraphs()) {
                headerFooter(p);
            }
            for (Paragraph p : s.getParagraphs()) {
                paragraph(p, ox, oy);
            }
            out.append("</div>");
        }
        out.append("</body></html>");
        return out.toString();
    }

    private PageDef pageDef() {
        for (Section s : hwp.getBodyText().getSectionList()) {
            PageDef pd = sectionPage(s);
            if (pd != null) return pd;
        }
        return null;
    }

    private static PageDef sectionPage(Section s) {
        if (s.getParagraphCount() == 0) return null;
        Paragraph p = s.getParagraph(0);
        if (p.getControlList() == null) return null;
        for (Control c : p.getControlList()) {
            if (c instanceof ControlSectionDefine sd) return sd.getPageDef();
        }
        return null;
    }

    private void headerFooter(Paragraph p) {
        if (p.getControlList() == null) return;
        for (Control c : p.getControlList()) {
            if (c instanceof ControlHeader hd) {
                out.append("<div class=\"hd\" style=\"").append(pad).append("\">");
                for (Paragraph x : hd.getParagraphList()) paragraph(x, 0, 0);
                out.append("</div>");
            } else if (c instanceof ControlFooter ft) {
                out.append("<div class=\"ft\" style=\"").append(pad).append("\">");
                for (Paragraph x : ft.getParagraphList()) paragraph(x, 0, 0);
                out.append("</div>");
            }
        }
    }

    // ===== 문단 =====

    private ParaShape paraShape(Paragraph p) {
        int id = p.getHeader().getParaShapeId();
        List<ParaShape> l = info.getParaShapeList();
        return id >= 0 && id < l.size() ? l.get(id) : null;
    }

    private CharShape charShape(long id) {
        List<CharShape> l = info.getCharShapeList();
        return id >= 0 && id < l.size() ? l.get((int) id) : null;
    }

    private String charStyle(CharShape cs) {
        if (cs == null) return "";
        StringBuilder b = new StringBuilder();
        b.append("font-size:").append(String.format(Locale.ROOT, "%.2fpt", cs.getBaseSize() / 100.0 * scale)).append(';');
        if (cs.getProperty().isBold()) b.append("font-weight:bold;");
        Color4Byte c = cs.getCharColor();
        if (c != null && (c.getR() | c.getG() | c.getB()) != 0) b.append("color:").append(color(c)).append(';');
        int sp = cs.getCharSpaces().getHangul();
        if (sp != 0) b.append(String.format(Locale.ROOT, "letter-spacing:%.3fem;", sp / 100.0));
        if (cs.getProperty().getUnderLineSort() != null && !"None".equals(cs.getProperty().getUnderLineSort().name())) b.append("text-decoration:underline;");
        return b.toString();
    }

    private double fontPt(CharShape cs) {
        return cs == null ? 10 : cs.getBaseSize() / 100.0;
    }

    /** ox, oy: 이 문단이 든 영역의 왼쪽 위가 종이에서 어디인지 (종이 기준 그림 자리 계산용). 0 이면 종이 기준 그림을 흐름에 둔다 */
    private void paragraph(Paragraph p, double ox, double oy) {
        ParaShape ps = paraShape(p);
        List<CharPositionShapeIdPair> shapes = p.getCharShape() == null ? List.of() : p.getCharShape().getPositonShapeIdPairList();
        long firstShape = shapes.isEmpty() ? 0 : shapes.get(0).getShapeId();
        CharShape first = charShape(firstShape);
        StringBuilder st = new StringBuilder();
        if (ps != null) {
            switch (ps.getProperty1().getAlignment()) {
                case Left -> st.append("text-align:left;");
                case Right -> st.append("text-align:right;");
                case Center, Distribute, Divide -> st.append("text-align:center;");
                default -> st.append("text-align:justify;");
            }
            if (ps.getProperty1().getLineSpaceSort() == LineSpaceSort.RatioForLetter) {
                int ls = ps.getLineSpace();
                if (ls > 0) st.append(String.format(Locale.ROOT, "line-height:%.2f;", Math.max(0.8, ls / 100.0)));
            } else if (ps.getProperty1().getLineSpaceSort() == LineSpaceSort.FixedValue && ps.getLineSpace() > 0) {
                st.append("line-height:").append(mm(ps.getLineSpace() / 2.0)).append(';');
            }
            if (ps.getLeftMargin() > 0) st.append("margin-left:").append(mm(ps.getLeftMargin() / 2.0)).append(';');
            if (ps.getRightMargin() > 0) st.append("margin-right:").append(mm(ps.getRightMargin() / 2.0)).append(';');
            if (ps.getIndent() != 0) st.append("text-indent:").append(mm(ps.getIndent() / 2.0)).append(';');
            if (ps.getTopParaSpace() > 0) st.append("margin-top:").append(mm(ps.getTopParaSpace() / 2.0)).append(';');
            if (ps.getBottomParaSpace() > 0) st.append("margin-bottom:").append(mm(ps.getBottomParaSpace() / 2.0)).append(';');
        }
        st.append(charStyle(first));
        if (noWrap) st.append("white-space:pre;");
        boolean stamp = seal != null && !sealDone && sealSrc != null
                && plain(p).replaceAll("\\s+", "").contains(seal.anchor().replaceAll("\\s+", ""));
        if (stamp) {
            // 발급자 줄: 굵게, 오른쪽 정렬, 오른쪽에 직인 자리
            st.append("text-align:right;font-weight:bold;padding-right:")
                    .append(String.format(Locale.ROOT, "%.1fmm", sealMm * 0.85)).append(';');
        }

        List<Control> anchored = new ArrayList<>();
        List<Control> inline = new ArrayList<>();
        if (p.getControlList() != null) {
            for (Control c : p.getControlList()) {
                if (c instanceof ControlTable t) {
                    if (!t.getHeader().getProperty().isLikeWord() && pageAnchored(t.getHeader()) && ox > 0) anchored.add(c);
                    else inline.add(c);
                } else if (c instanceof GsoControl g) {
                    if (g.getHeader().getProperty().isLikeWord()) inline.add(c);
                    else anchored.add(c);
                }
            }
        }
        // 종이·쪽·문단 기준으로 떠 있는 개체: 높이 0 상자 안에 절대 위치로
        List<Control> paraAnchored = new ArrayList<>();
        for (Control c : anchored) {
            CtrlHeaderGso h = c instanceof ControlTable t ? t.getHeader() : ((GsoControl) c).getHeader();
            if (pageAnchored(h) && ox > 0) floating(c, ox, oy);
            else paraAnchored.add(c);
        }
        if (!paraAnchored.isEmpty()) {
            out.append("<div style=\"position:relative;height:0\">");
            for (Control c : paraAnchored) floating(c, 0, 0);
            out.append("</div>");
        }

        String text = runs(p, shapes);
        boolean onlyTables = text.isEmpty() && !inline.isEmpty() && inline.stream().allMatch(c -> c instanceof ControlTable);
        if (!onlyTables) {
            out.append("<p style=\"").append(st).append("\">");
            out.append(text.isEmpty() ? "&#160;" : text);
            if (stamp && !text.isEmpty()) {
                // 끝 글자에 반쯤 겹치게: 글자 줄 가운데에 직인 가운데가 오도록
                out.append("<span style=\"position:relative;display:inline-block;width:0;height:0\"><img src=\"").append(sealSrc)
                        .append("\" style=\"position:absolute;left:").append(String.format(Locale.ROOT, "%.1fmm", -sealMm * 0.22))
                        .append(";top:").append(String.format(Locale.ROOT, "%.1fmm", -sealMm * 0.5 - 2.2))
                        .append(";width:").append(String.format(Locale.ROOT, "%.1fmm", sealMm)).append(";height:")
                        .append(String.format(Locale.ROOT, "%.1fmm", sealMm)).append("\"/></span>");
                sealDone = true;
                sealGap = true;
            }
            for (Control c : inline) {
                if (c instanceof GsoControl g) inlineGso(g);
            }
            out.append("</p>");
            if (sealGap) {
                out.append("<div style=\"height:").append(String.format(Locale.ROOT, "%.1fmm", sealMm * 0.5)).append("\"></div>");
                sealGap = false;
            }
        }
        for (Control c : inline) {
            if (c instanceof ControlTable t) table(t, st.toString());
        }
    }

    private static boolean pageAnchored(CtrlHeaderGso h) {
        VertRelTo v = h.getProperty().getVertRelTo();
        return v == VertRelTo.Paper || v == VertRelTo.Page;
    }

    /** 글자 모양 바뀌는 자리마다 span 을 나눈다. 탭은 공백 넷, 줄바꿈은 br */
    private String runs(Paragraph p, List<CharPositionShapeIdPair> shapes) {
        if (p.getText() == null) return "";
        StringBuilder b = new StringBuilder();
        int pos = 0;
        int si = 0;
        long cur = -1;
        boolean open = false;
        boolean any = false;
        for (HWPChar ch : p.getText().getCharList()) {
            while (si < shapes.size() && shapes.get(si).getPosition() <= pos) {
                cur = shapes.get(si).getShapeId();
                si++;
                if (open) {
                    b.append("</span>");
                    open = false;
                }
            }
            String piece = null;
            if (ch.getType() == HWPCharType.Normal) {
                int code = ch.getCode();
                if (code >= 0x20) piece = esc(String.valueOf((char) code));
            } else if (ch.getCode() == 9) {
                piece = "    ";
            } else if (ch.getCode() == 10) {
                piece = "<br/>";
            } else if (ch.getCode() == 24 || ch.getCode() == 30) {
                piece = "-";
            } else if (ch.getCode() == 31) {
                piece = " ";
            }
            if (piece != null) {
                if (!open && cur >= 0) {
                    b.append("<span style=\"").append(charStyle(charShape(cur))).append("\">");
                    open = true;
                }
                b.append(piece);
                any = true;
            }
            pos += ch.getCharSize();
        }
        if (open) b.append("</span>");
        return any ? b.toString() : "";
    }

    // ===== 직인 =====

    private static String plain(Paragraph p) {
        try {
            String t = p.getNormalString();
            return t == null ? "" : t;
        } catch (Exception e) {
            return "";
        }
    }

    /** 서식에 종이·쪽 기준으로 놓인, 밝기·대비를 손대지 않은 15mm 넘는 그림 = 직인 */
    private static boolean isPaperSeal(ControlPicture pic) {
        CtrlHeaderGso h = pic.getHeader();
        var pi = pic.getShapeComponentPicture().getPictureInfo();
        return !h.getProperty().isLikeWord() && pageAnchored(h) && pi.getBrightness() == 0 && pi.getContrast() == 0
                && h.getWidth() >= 4252 && Math.abs(h.getWidth() - h.getHeight()) < h.getWidth() * 0.2;
    }

    private void sealPrepare() {
        if (seal == null) return;
        if (seal.png() != null) {
            sealSrc = "data:image/png;base64," + Base64.getEncoder().encodeToString(seal.png());
            return;
        }
        for (Section s : hwp.getBodyText().getSectionList()) {
            for (Paragraph p : s.getParagraphs()) {
                if (p.getControlList() == null) continue;
                for (Control c : p.getControlList()) {
                    if (c instanceof ControlPicture pic && isPaperSeal(pic)) {
                        sealSrc = image(pic.getShapeComponentPicture().getPictureInfo().getBinItemID(), 0, 0);
                        sealMm = pic.getHeader().getWidth() / 7200.0 * 25.4;
                        if (sealSrc != null) return;
                    }
                }
            }
        }
        if (seal.text() != null) {
            byte[] png = makeSeal(seal.text());
            if (png != null) sealSrc = "data:image/png;base64," + Base64.getEncoder().encodeToString(png);
        }
    }

    /**
     * 붉은 네모 직인을 그린다. 글자는 오른쪽 세로줄부터 위→아래로 (예: 9자면 3×3). 바탕은 투명.
     */
    public static byte[] makeSeal(String text) {
        try {
            String t = text.replaceAll("\\s+", "");
            int n = t.length();
            if (n == 0) return null;
            int cols = (int) Math.ceil(Math.sqrt(n));
            int rows = (int) Math.ceil(n / (double) cols);
            int size = 600;
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = img.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            java.awt.Color red = new java.awt.Color(206, 28, 36, 235);
            g.setColor(red);
            g.setStroke(new java.awt.BasicStroke(30));
            g.drawRect(24, 24, size - 48, size - 48);
            java.awt.Font font;
            try (InputStream in = font("NanumGothic-Bold.ttf")) {
                font = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, in);
            }
            int inner = size - 120;
            double cw = inner / (double) cols, ch = inner / (double) rows;
            font = font.deriveFont((float) (Math.min(cw, ch) * 0.86));
            g.setFont(font);
            java.awt.FontMetrics fm = g.getFontMetrics();
            for (int i = 0; i < n; i++) {
                int col = i / rows, row = i % rows;
                String c = String.valueOf(t.charAt(i));
                double cx = size - 60 - cw * (col + 0.5);
                double cy = 60 + ch * (row + 0.5);
                float gx = (float) (cx - fm.stringWidth(c) / 2.0), gy = (float) (cy + (fm.getAscent() - fm.getDescent()) / 2.0);
                java.awt.Shape glyph = font.createGlyphVector(g.getFontRenderContext(), c).getOutline(gx, gy);
                g.fill(glyph);
                g.setStroke(new java.awt.BasicStroke(6f));
                g.draw(glyph); // 획을 굵게
            }
            g.dispose();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", o);
            return o.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    // ===== 칸 너비 맞춤 =====

    private static volatile org.apache.fontbox.ttf.TrueTypeFont metrics;
    private static volatile org.apache.fontbox.ttf.CmapLookup cmap;

    private static synchronized void loadMetrics() throws Exception {
        if (metrics != null) return;
        try (InputStream in = font("NanumGothic-Regular.ttf")) {
            org.apache.fontbox.ttf.TrueTypeFont t = new org.apache.fontbox.ttf.TTFParser()
                    .parse(new org.apache.pdfbox.io.RandomAccessReadBuffer(in.readAllBytes()));
            cmap = t.getUnicodeCmapLookup();
            metrics = t;
        }
    }

    /** 글자 폭(1/1000 em). 나눔고딕에 없는 글자(한자 등)는 1em */
    private static double advance(int code) {
        try {
            loadMetrics();
            int gid = cmap.getGlyphId(code);
            if (gid <= 0) return 1000;
            return metrics.getAdvanceWidth(gid) * 1000.0 / metrics.getUnitsPerEm();
        } catch (Exception e) {
            return code < 128 ? 550 : 1000;
        }
    }

    /**
     * 한 줄짜리 글이 칸 폭을 조금(1.6배 안) 넘으면 한글 프로그램처럼 글자를 줄여(최소 60%) 한 줄에 맞춘다.
     * 원본 서식 글꼴이 나눔고딕보다 좁아서, 그대로 두면 번호·날짜가 두 줄로 꺾인다.
     */
    private void fitTo(Paragraph p, double innerPt) {
        if (p.getText() == null) return;
        List<CharPositionShapeIdPair> shapes = p.getCharShape() == null ? List.of() : p.getCharShape().getPositonShapeIdPairList();
        double width = 0;
        int pos = 0, si = 0;
        CharShape cur = shapes.isEmpty() ? null : charShape(shapes.get(0).getShapeId());
        for (HWPChar ch : p.getText().getCharList()) {
            while (si < shapes.size() && shapes.get(si).getPosition() <= pos) {
                cur = charShape(shapes.get(si).getShapeId());
                si++;
            }
            if (ch.getType() == HWPCharType.Normal && ch.getCode() >= 0x20) {
                double size = cur == null ? 10 : cur.getBaseSize() / 100.0;
                double sp = cur == null ? 0 : cur.getCharSpaces().getHangul() / 100.0;
                width += (advance(ch.getCode()) / 1000.0 + sp) * size;
            } else if (ch.getType() != HWPCharType.Normal && (ch.getCode() == 10 || ch.getCode() == 9)) {
                return; // 줄바꿈·탭이 든 문단은 그대로
            }
            pos += ch.getCharSize();
        }
        ParaShape ps = paraShape(p);
        if (ps != null) innerPt -= (Math.max(0, ps.getLeftMargin()) + Math.max(0, ps.getRightMargin())) / 200.0;
        innerPt -= 1.5; // 테두리·반올림 여유
        if (width <= innerPt) return;
        scale = Math.max(0.7, innerPt / width);
        if (scale * width > innerPt) return; // 70% 로도 안 들어가면 줄바꿈에 맡긴다
        noWrap = true;
    }

    // ===== 떠 있는 개체 =====

    private void floating(Control c, double ox, double oy) {
        CtrlHeaderGso h = c instanceof ControlTable t ? t.getHeader() : ((GsoControl) c).getHeader();
        double x = h.getxOffset();
        double y = h.getyOffset();
        HorzRelTo hr = h.getProperty().getHorzRelTo();
        VertRelTo vr = h.getProperty().getVertRelTo();
        PageDef pd = pageDef();
        double bodyW = pd == null ? 42520 : pd.getPaperWidth() - pd.getLeftMargin() - pd.getRightMargin();
        if (hr == HorzRelTo.Paper && ox > 0) {
            x -= ox;
        }
        RelativeArrange ha = h.getProperty().getHorzRelativeArrange();
        if (hr != HorzRelTo.Paper) {
            if (ha == RelativeArrange.Center) x = (bodyW - h.getWidth()) / 2 + x;
            else if (ha == RelativeArrange.BottomOrRight) x = bodyW - h.getWidth() - x;
        }
        if (vr == VertRelTo.Paper && oy > 0) {
            // 종이를 키워 그릴 때, 종이 아래쪽 절반에 놓인 그림(관인 등)은 아래 끝 기준으로 따라 내려간다
            double paperH = pd == null ? 84186 : pd.getPaperHeight();
            if (fit < 1.0 && y + h.getHeight() / 2.0 > paperH / 2) {
                y += paperH / fit - paperH;
            }
            y -= oy;
        }
        // 문단 기준(VertRelTo.Para)은 이 문단 위치에서 y 만큼 아래 — 높이 0 상자가 문단 자리에 있으므로 그대로 쓴다
        String z = h.getProperty().getTextFlowMethod().toString().contains("Behind") ? "z-index:-1;" : "z-index:1;";
        // 종이·쪽 기준 개체는 쪽에 고정(position:fixed) — 여백에 걸쳐도 잘리거나 다음 쪽으로 밀리지 않게
        boolean fixed = ox > 0 && (vr == VertRelTo.Paper || vr == VertRelTo.Page);
        if (fixed && pd != null) {
            // 고정 개체의 가로 기준은 이제 종이 왼쪽 끝 — 종이 안에 다 들어오게 맞춘다
            x = (hr == HorzRelTo.Paper ? h.getxOffset() : x + ox) + extraX;
            double paperW = pd.getPaperWidth() / fit;
            x = Math.max(0, Math.min(x, paperW - h.getWidth()));
            if (y < 0) y = 0;
            // 고정 개체가 본문 영역 아래로 삐져나가면 그리지 않으므로, 아래 끝에 맞춰 올린다 (관인이 꼬리말 쪽에 걸친 서식)
            double contentH = pd.getPaperHeight() / fit - pd.getTopMargin() - pd.getHeaderMargin() - pd.getBottomMargin() - pd.getFooterMargin();
            double room = contentH - h.getHeight() - 600; // 끝에 딱 붙으면 그림이 빠지므로 약 2mm 띄운다
            if (y > room) y = Math.max(0, room);
        }
        out.append("<div class=\"").append(fixed ? "fix" : "abs").append("\" style=\"left:").append(mm(x)).append(";top:").append(mm(y))
                .append(";width:").append(mm(h.getWidth())).append(";height:").append(mm(h.getHeight())).append(';').append(z).append("\">");
        if (c instanceof ControlTable t) {
            table(t, "");
        } else {
            gsoBody((GsoControl) c);
        }
        out.append("</div>");
    }

    private void inlineGso(GsoControl g) {
        CtrlHeaderGso h = g.getHeader();
        out.append("<span style=\"display:inline-block;width:").append(mm(h.getWidth())).append(";height:")
                .append(mm(h.getHeight())).append(";vertical-align:bottom\">");
        gsoBody(g);
        out.append("</span>");
    }

    private void gsoBody(GsoControl g) {
        if (g instanceof ControlPicture pic && seal != null && isPaperSeal(pic)) {
            return; // 직인은 문단 끝 글자에 옮겨 찍는다
        }
        if (g instanceof ControlPicture pic) {
            var pi = pic.getShapeComponentPicture().getPictureInfo();
            String src = image(pi.getBinItemID(), pi.getBrightness(), pi.getContrast());
            if (src != null) {
                out.append("<img src=\"").append(src).append("\" style=\"width:100%;height:100%\"/>");
            }
        } else if (g instanceof ControlRectangle r && r.getTextBox() != null) {
            for (Paragraph x : r.getTextBox().getParagraphList()) paragraph(x, 0, 0);
        }
    }

    private String image(int binItemId, int brightness, int contrast) {
        List<BinData> list = info.getBinDataList();
        if (binItemId < 1 || binItemId > list.size()) return null;
        BinData bd = list.get(binItemId - 1);
        String ext = bd.getExtensionForEmbedding() == null ? "" : bd.getExtensionForEmbedding().toLowerCase(Locale.ROOT);
        String mime = switch (ext) {
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "gif" -> "image/gif";
            case "bmp" -> "image/bmp";
            default -> null;
        };
        if (mime == null) return null;
        String name = String.format("BIN%04X.%s", bd.getBinDataID(), bd.getExtensionForEmbedding());
        for (EmbeddedBinaryData e : hwp.getBinData().getEmbeddedBinaryDataList()) {
            if (e.getName().equalsIgnoreCase(name) && e.getData() != null) {
                byte[] data = e.getData();
                if (brightness != 0 || contrast != 0) {
                    byte[] adj = adjust(data, brightness, contrast);
                    if (adj != null) {
                        data = adj;
                        mime = "image/png";
                    }
                }
                return "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(data);
            }
        }
        return null;
    }

    /**
     * 그림 밝기·대비를 한글처럼 적용한다 (예: 한글 '워터마크' 효과 = 밝기 70, 대비 -50).
     * hwplib 은 두 값을 (-50, 70) 처럼 바뀐 자리로 읽으므로, 음수 밝기와 양수 대비가 함께 오면 서로 바꿔 쓴다.
     */
    static byte[] adjust(byte[] data, int brightness, int contrast) {
        try {
            if (brightness < 0 && contrast > 0) {
                int t = brightness;
                brightness = contrast;
                contrast = t;
            }
            java.awt.image.BufferedImage src = javax.imageio.ImageIO.read(new ByteArrayInputStream(data));
            if (src == null) return null;
            int w = src.getWidth(), h = src.getHeight();
            java.awt.image.BufferedImage dst = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            // 워터마크(밝게+대비 낮춤)는 흰색 쪽으로 섞어 원래 색의 30% 만 남긴다 — 보이되 글자를 가리지 않게
            boolean watermark = brightness >= 40 && contrast < 0;
            double k = watermark ? 0.30 : 1 + contrast / 100.0;
            double add = watermark ? 255 * 0.70 + 128 * 0.30 - 128 : brightness * 2.55; // v → 0.3v + 0.7·255
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int argb = src.getRGB(x, y);
                    int a = argb >>> 24;
                    int r = ch((argb >> 16) & 255, k, add), g = ch((argb >> 8) & 255, k, add), b = ch(argb & 255, k, add);
                    dst.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
                }
            }
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(dst, "png", o);
            return o.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    private static int ch(int v, double k, double add) {
        return (int) Math.max(0, Math.min(255, Math.round((v - 128) * k + 128 + add)));
    }

    // ===== 표 =====

    private BorderFill borderFill(int id) {
        List<BorderFill> l = info.getBorderFillList();
        return id >= 1 && id <= l.size() ? l.get(id - 1) : null;
    }

    private static String border(EachBorder b) {
        if (b == null || b.getType() == null || b.getType() == BorderType.None) return "none";
        String t = b.getThickness() == null ? "MM0_12" : b.getThickness().name();
        double w = Double.parseDouble(t.substring(2).replace('_', '.'));
        String style = switch (b.getType()) {
            case Dash, LongDash, DashDot, DashDotDot -> "dashed";
            case Dot, CircleDot -> "dotted";
            case Double, ThinThick, ThickThin, ThinThickThin -> "double";
            default -> "solid";
        };
        if ("double".equals(style)) w = Math.max(w, 0.5);
        return String.format(Locale.ROOT, "%.2fmm %s %s", w, style, color(b.getColor()));
    }

    private void table(ControlTable t, String paraStyle) {
        int n = Math.max(1, t.getTable().getColumnCount());
        double[] widths = columns(t, n);
        double total = 0;
        for (double w : widths) total += w;
        CtrlHeaderGso h = t.getHeader();
        StringBuilder st = new StringBuilder("width:").append(mm(total)).append(';');
        if (!h.getProperty().isLikeWord()) {
            RelativeArrange ha = h.getProperty().getHorzRelativeArrange();
            if (ha == RelativeArrange.Center) st.append("margin-left:auto;margin-right:auto;");
            else if (ha == RelativeArrange.BottomOrRight) st.append("margin-left:auto;");
            else if (h.getProperty().getHorzRelTo() != HorzRelTo.Paper && h.getxOffset() > 0) st.append("margin-left:").append(mm(h.getxOffset())).append(';');
            if (h.getOutterMarginBottom() > 0) st.append("margin-bottom:").append(mm(h.getOutterMarginBottom())).append(';');
        } else if (paraStyle.contains("text-align:center")) {
            st.append("margin-left:auto;margin-right:auto;");
        }
        out.append("<table style=\"").append(st).append("\"><colgroup>");
        for (double w : widths) out.append("<col style=\"width:").append(mm(w)).append("\"/>");
        out.append("</colgroup>");
        for (Row r : t.getRowList()) {
            out.append("<tr>");
            List<Cell> cells = new ArrayList<>(r.getCellList());
            cells.sort((a, b) -> Integer.compare(a.getListHeader().getColIndex(), b.getListHeader().getColIndex()));
            for (Cell c : cells) cell(t, c);
            out.append("</tr>");
        }
        out.append("</table>");
    }

    /** 칸 너비로 열 경계를 푼다: 왼쪽 경계를 아는 칸에서 오른쪽 경계 = 왼쪽 + 칸 너비. 안 풀린 열은 고르게 나눈다 */
    static double[] columns(ControlTable t, int n) {
        double[] edge = new double[n + 1];
        boolean[] known = new boolean[n + 1];
        edge[0] = 0;
        known[0] = true;
        List<ListHeaderForCell> all = new ArrayList<>();
        for (Row r : t.getRowList()) for (Cell c : r.getCellList()) all.add(c.getListHeader());
        boolean changed = true;
        while (changed) {
            changed = false;
            for (ListHeaderForCell lh : all) {
                int a = lh.getColIndex();
                int b = Math.min(n, a + Math.max(1, lh.getColSpan()));
                if (a >= n) continue;
                if (known[a] && !known[b]) {
                    edge[b] = edge[a] + lh.getWidth();
                    known[b] = true;
                    changed = true;
                } else if (known[b] && !known[a]) {
                    edge[a] = edge[b] - lh.getWidth();
                    known[a] = true;
                    changed = true;
                }
            }
        }
        // 남은 빈 경계는 양옆 아는 경계 사이를 고르게
        for (int i = 1; i <= n; i++) {
            if (known[i]) continue;
            int j = i;
            while (j <= n && !known[j]) j++;
            double right = j <= n ? edge[j] : edge[i - 1] + 2000.0 * (j - i + 1);
            for (int k = i; k < j; k++) {
                edge[k] = edge[i - 1] + (right - edge[i - 1]) * (k - i + 1) / (j - i + 1);
                known[k] = true;
            }
            if (j > n) {
                edge[n] = right;
                known[n] = true;
            }
        }
        double[] w = new double[n];
        for (int i = 0; i < n; i++) w[i] = Math.max(0, edge[i + 1] - edge[i]);
        return w;
    }

    private void cell(ControlTable t, Cell c) {
        ListHeaderForCell lh = c.getListHeader();
        StringBuilder st = new StringBuilder();
        BorderFill bf = borderFill(lh.getBorderFillId());
        if (bf != null) {
            st.append("border-left:").append(border(bf.getLeftBorder())).append(';')
                    .append("border-right:").append(border(bf.getRightBorder())).append(';')
                    .append("border-top:").append(border(bf.getTopBorder())).append(';')
                    .append("border-bottom:").append(border(bf.getBottomBorder())).append(';');
            if (bf.getFillInfo() != null && bf.getFillInfo().getType().hasPatternFill() && bf.getFillInfo().getPatternFill() != null) {
                Color4Byte bg = bf.getFillInfo().getPatternFill().getBackColor();
                if (bg != null && bg.getValue() != 0xFFFFFFFFL && !(bg.getR() == 255 && bg.getG() == 255 && bg.getB() == 255)) {
                    st.append("background-color:").append(color(bg)).append(';');
                }
            }
        }
        int l = lh.getLeftMargin(), r = lh.getRightMargin(), tp = lh.getTopMargin(), b = lh.getBottomMargin();
        if (!lh.getProperty().isApplyInnerMagin()) {
            l = t.getTable().getLeftInnerMargin();
            r = t.getTable().getRightInnerMargin();
            tp = t.getTable().getTopInnerMargin();
            b = t.getTable().getBottomInnerMargin();
        }
        st.append("padding:").append(mm(tp)).append(' ').append(mm(r)).append(' ').append(mm(b)).append(' ').append(mm(l)).append(';');
        st.append("height:").append(mm(Math.max(0, lh.getHeight() - tp - b))).append(';');
        switch (lh.getProperty().getTextVerticalAlignment()) {
            case Top -> st.append("vertical-align:top;");
            case Bottom -> st.append("vertical-align:bottom;");
            default -> st.append("vertical-align:middle;");
        }
        out.append("<td");
        if (lh.getColSpan() > 1) out.append(" colspan=\"").append(lh.getColSpan()).append('"');
        if (lh.getRowSpan() > 1) out.append(" rowspan=\"").append(lh.getRowSpan()).append('"');
        out.append(" style=\"").append(st).append("\">");
        double inner = Math.max(1, lh.getWidth() - l - r) / 100.0; // HWPUNIT → pt
        for (Paragraph p : c.getParagraphList()) {
            fitTo(p, inner);
            paragraph(p, 0, 0);
            scale = 1.0;
            noWrap = false;
        }
        out.append("</td>");
    }
}
