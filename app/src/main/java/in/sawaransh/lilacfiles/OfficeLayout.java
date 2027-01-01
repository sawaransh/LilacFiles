package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Xml;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.*;
import java.util.zip.*;
import org.xmlpull.v1.XmlPullParser;

/**
 * Unified read-only visual layout engine for OOXML (.docx/.xlsx/.pptx + macro/template variants),
 * OpenDocument (.odt/.ods/.odp), Legacy Office OLE2 (.doc/.xls/.ppt), RTF, and CSV/TSV.
 * Only generated markup, inline vector SVGs, and decoded local images reach WebView.
 */
final class OfficeLayout implements Closeable {
  static final String EXT_REGEX =
      "docx|docm|dotx|dotm|xlsx|xlsm|xltx|xltm|pptx|pptm|ppsx|ppsm|potx|potm"
          + "|odt|ott|ods|ots|odp|otp"
          + "|doc|dot|xls|xlt|ppt|pps|pot|rtf|csv|tsv";

  static boolean supports(File file) {
    return file != null && Disk.ext(file).matches(EXT_REGEX);
  }

  static boolean supportsMime(String mime) {
    if (mime == null) return false;
    String m = mime.toLowerCase(Locale.ROOT);
    return m.contains("openxmlformats")
        || m.contains("opendocument")
        || m.equals("application/msword")
        || m.equals("application/vnd.ms-excel")
        || m.equals("application/vnd.ms-powerpoint")
        || m.equals("application/rtf")
        || m.equals("text/rtf")
        || m.equals("text/csv")
        || m.equals("text/tab-separated-values");
  }

  static final class Node {
    static final Node NONE = new Node("");
    final String tag;
    final Map<String, String> attrs = new HashMap<>();
    final List<Node> children = new ArrayList<>();
    String text = "";

    Node(String tag) {
      this.tag = tag;
    }

    String attr(String key) {
      String v = attrs.get(key);
      if (v != null) return v;
      int colon = key.indexOf(':');
      if (colon >= 0) v = attrs.get(key.substring(colon + 1));
      return v == null ? "" : v;
    }

    int num(String key, int fallback) {
      try {
        return Integer.parseInt(attr(key));
      } catch (NumberFormatException e) {
        return fallback;
      }
    }

    double dbl(String key, double fallback) {
      try {
        String s = attr(key);
        return s.isEmpty() ? fallback : Double.parseDouble(s);
      } catch (NumberFormatException e) {
        return fallback;
      }
    }

    Node child(String name) {
      for (Node n : children) if (n.tag.equals(name)) return n;
      return NONE;
    }

    Node find(String name) {
      if (tag.equals(name)) return this;
      for (Node n : children) {
        Node hit = n.find(name);
        if (hit != NONE) return hit;
      }
      return NONE;
    }

    List<Node> all(String name) {
      List<Node> found = new ArrayList<>();
      for (Node n : children) if (n.tag.equals(name)) found.add(n);
      return found;
    }

    Node at(int index) {
      return index >= 0 && index < children.size() ? children.get(index) : NONE;
    }

    String val() {
      return attr("val");
    }

    String content() {
      StringBuilder value = new StringBuilder();
      collect(value);
      return value.toString();
    }

    void collect(StringBuilder value) {
      if (tag.equals("t")) value.append(text);
      for (Node n : children) n.collect(value);
    }

    String flatText() {
      StringBuilder sb = new StringBuilder();
      collectAllText(sb);
      return sb.toString();
    }

    private void collectAllText(StringBuilder sb) {
      if (tag.equals("s")) {
        int c = Math.min(64, Math.max(1, num("c", 1)));
        for (int i = 0; i < c; i++) sb.append(' ');
      } else if (tag.equals("tab")) {
        sb.append('\t');
      } else if (tag.equals("line-break")) {
        sb.append('\n');
      }
      if (!text.isEmpty()) sb.append(text);
      for (Node n : children) n.collectAllText(sb);
    }
  }

  private static final class GroupTransform {
    final double gx, gy, sx, sy;

    GroupTransform(double gx, double gy, double sx, double sy) {
      this.gx = gx;
      this.gy = gy;
      this.sx = sx;
      this.sy = sy;
    }

    double x(double cx) {
      return gx + cx * sx;
    }

    double y(double cy) {
      return gy + cy * sy;
    }

    double w(double cw) {
      return cw * sx;
    }

    double h(double ch) {
      return ch * sy;
    }
  }

  final List<String> titles = new ArrayList<>();
  private final List<String> parts = new ArrayList<>();
  private final List<LegacyOffice.Page> legacyPages = new ArrayList<>();
  private final List<Node> odfNodes = new ArrayList<>();
  private final Map<String, Node> odfStyles = new HashMap<>();
  private final Map<String, String> colors = new HashMap<>();
  private final Map<String, String> themeFonts = new HashMap<>();
  private final Map<Integer, String> excelNumFmts = new HashMap<>();
  private final List<String> excelIndexedColors = new ArrayList<>();
  private final List<String> shared = new ArrayList<>();
  private final Map<String, Node> wordStyles = new HashMap<>();
  private final ZipFile zip;
  private Node styles = Node.NONE;
  private int width = 9144000, height = 6858000;
  private int docKind = LegacyOffice.KIND_DOC;
  private boolean isOdf;
  private int nodes, imageBytes;
  private final StringBuilder html = new StringBuilder();

  OfficeLayout(File cache, InputStream input) throws Exception {
    this(cache, input, "", false);
  }

  OfficeLayout(File cache, InputStream input, String extHint, boolean dark) throws Exception {
    String ext = extHint == null ? "" : extHint.toLowerCase(Locale.ROOT);
    File copy = File.createTempFile("office-", ".tmp", cache);
    ZipFile openedZip = null;
    try {
      try (OutputStream out = new FileOutputStream(copy)) {
        Disk.pump(input, out, 128L << 20);
      }
      byte[] magic = new byte[4];
      int n;
      try (InputStream head = new FileInputStream(copy)) {
        n = head.read(magic);
      }
      boolean zipMagic =
          n >= 4
              && (magic[0] & 0xFF) == 0x50
              && (magic[1] & 0xFF) == 0x4B
              && ((magic[2] & 0xFF) == 0x03 || (magic[2] & 0xFF) == 0x05);
      if (zipMagic) {
        openedZip = new ZipFile(copy);
      } else {
        try (InputStream in = new FileInputStream(copy)) {
          legacyPages.addAll(LegacyOffice.parse(in, ext, dark));
        }
        for (LegacyOffice.Page p : legacyPages) titles.add(p.title);
        if (!legacyPages.isEmpty()) docKind = legacyPages.get(0).kind;
      }
    } finally {
      copy.delete();
    }
    zip = openedZip;
    if (zip == null) {
      Disk.check(!titles.isEmpty(), "No readable pages");
      return;
    }

    try {
      if (zip.getEntry("word/document.xml") != null) {
        docKind = LegacyOffice.KIND_DOC;
        add("Document", "word/document.xml");
        for (Node n : xml("word/styles.xml").all("style")) wordStyles.put(n.attr("styleId"), n);
      } else if (zip.getEntry("ppt/presentation.xml") != null) {
        docKind = LegacyOffice.KIND_SLIDE;
        String root = "ppt/presentation.xml";
        Node book = xml(root);
        Map<String, String> links = links(root);
        width = Math.max(1, book.child("sldSz").num("cx", width));
        height = Math.max(1, book.child("sldSz").num("cy", height));
        for (Node n : book.child("sldIdLst").all("sldId"))
          add("Slide " + (parts.size() + 1), links.get(n.attr("r:id")));
      } else if (zip.getEntry("xl/workbook.xml") != null) {
        docKind = LegacyOffice.KIND_SHEET;
        String root = "xl/workbook.xml";
        Node book = xml(root);
        Map<String, String> links = links(root);
        OfficeVisuals.parseTheme(
            xml(links.getOrDefault("@theme", "xl/theme/theme1.xml")), colors, themeFonts);
        styles = xml("xl/styles.xml");
        for (Node nf : styles.child("numFmts").all("numFmt")) {
          int id = nf.num("numFmtId", -1);
          if (id >= 0) excelNumFmts.put(id, nf.attr("formatCode"));
        }
        for (Node ic : styles.child("colors").child("indexedColors").all("rgbColor")) {
          excelIndexedColors.add(OfficeVisuals.rawHex(ic.attr("rgb"), "#000000"));
        }
        for (Node n : xml("xl/sharedStrings.xml").all("si")) shared.add(n.content());
        for (Node n : book.child("sheets").all("sheet"))
          if (!n.attr("state").endsWith("idden")) add(n.attr("name"), links.get(n.attr("r:id")));
      } else if (zip.getEntry("content.xml") != null) {
        isOdf = true;
        initOdf();
      }
      Disk.check(!titles.isEmpty(), "No readable pages");
    } catch (Exception | OutOfMemoryError e) {
      zip.close();
      throw e;
    }
  }

  int kind(int index) {
    if (!legacyPages.isEmpty() && index >= 0 && index < legacyPages.size()) {
      return legacyPages.get(index).kind;
    }
    return docKind;
  }

  float slideAspect() {
    return docKind == LegacyOffice.KIND_SLIDE ? (float) width / height : 0f;
  }

  private void add(String title, String part) throws IOException {
    Disk.check(
        part != null && zip.getEntry(part) != null && parts.size() < 1000,
        "Unsupported document structure");
    titles.add(title);
    parts.add(part);
  }

  // ==================== OpenDocument (.odt / .ods / .odp) ====================

  private void initOdf() throws Exception {
    Node styleDoc = xml("styles.xml");
    collectOdfStyles(styleDoc.child("styles"));
    collectOdfStyles(styleDoc.child("automatic-styles"));
    Node pageLayout = styleDoc.find("page-layout-properties");
    if (pageLayout != Node.NONE) {
      int pw = parseOdfLengthEmu(pageLayout.attr("page-width"), 0);
      int ph = parseOdfLengthEmu(pageLayout.attr("page-height"), 0);
      if (pw > 0 && ph > 0) {
        width = pw;
        height = ph;
      }
    }

    Node content = xml("content.xml");
    collectOdfStyles(content.child("automatic-styles"));
    Node body = content.child("body");
    if (body.child("spreadsheet") != Node.NONE) {
      docKind = LegacyOffice.KIND_SHEET;
      for (Node tbl : body.child("spreadsheet").all("table")) {
        String name = tbl.attr("name");
        titles.add(name.isEmpty() ? "Sheet " + (titles.size() + 1) : name);
        odfNodes.add(tbl);
      }
    } else if (body.child("presentation") != Node.NONE) {
      docKind = LegacyOffice.KIND_SLIDE;
      if (width == 9144000 && height == 6858000) {
        width = 10080000;
        height = 5670000;
      }
      for (Node pg : body.child("presentation").all("page")) {
        String name = pg.attr("name");
        int num = titles.size() + 1;
        titles.add(name.isEmpty() || name.matches("(?i)page\\d+") ? "Slide " + num : name);
        odfNodes.add(pg);
      }
    } else if (body.child("text") != Node.NONE) {
      docKind = LegacyOffice.KIND_DOC;
      titles.add("Document");
      odfNodes.add(body.child("text"));
    }
  }

  private void collectOdfStyles(Node container) {
    if (container == Node.NONE) return;
    for (Node s : container.all("style")) {
      String name = s.attr("name");
      if (!name.isEmpty()) odfStyles.put(name, s);
    }
  }

  private static int parseOdfLengthEmu(String raw, int fallback) {
    if (raw == null || raw.isEmpty()) return fallback;
    String s = raw.trim().toLowerCase(Locale.ROOT);
    try {
      double factor = 360000;
      String num = s;
      if (s.endsWith("cm")) {
        factor = 360000;
        num = s.substring(0, s.length() - 2);
      } else if (s.endsWith("mm")) {
        factor = 36000;
        num = s.substring(0, s.length() - 2);
      } else if (s.endsWith("in")) {
        factor = 914400;
        num = s.substring(0, s.length() - 2);
      } else if (s.endsWith("pt")) {
        factor = 12700;
        num = s.substring(0, s.length() - 2);
      } else if (s.endsWith("px")) {
        factor = 9525;
        num = s.substring(0, s.length() - 2);
      }
      return (int) Math.round(Double.parseDouble(num.trim()) * factor);
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  private void renderOdfDoc(Node textRoot) throws IOException {
    out("<main class='doc'>");
    renderOdfBlocks(textRoot);
    out("</main>");
  }

  private void renderOdfBlocks(Node parent) throws IOException {
    for (Node n : parent.children) {
      switch (n.tag) {
        case "h": {
          int lvl = Math.min(4, Math.max(1, n.num("outline-level", 2)));
          out("<h" + lvl + ">");
          renderOdfInline(n);
          out("</h" + lvl + ">");
          break;
        }
        case "p": {
          Node st = odfStyles.getOrDefault(n.attr("style-name"), Node.NONE);
          Node pp = st.child("paragraph-properties");
          Node tp = st.child("text-properties");
          String align = pp.attr("text-align");
          out(
              "<p style='"
                  + (align.isEmpty() ? "" : "text-align:" + align(align) + ";")
                  + odfTextStyle(tp)
                  + "'>");
          renderOdfInline(n);
          out("</p>");
          break;
        }
        case "list": {
          out("<ul>");
          for (Node item : n.all("list-item")) {
            out("<li>");
            renderOdfBlocks(item);
            out("</li>");
          }
          out("</ul>");
          break;
        }
        case "table": {
          out("<div class='table-wrap'><table>");
          for (Node row : n.all("table-row")) {
            out("<tr>");
            for (Node cell : row.children) {
              if (!cell.tag.equals("table-cell")) continue;
              int rep = Math.min(32, Math.max(1, cell.num("number-columns-repeated", 1)));
              int colspan = Math.min(64, Math.max(1, cell.num("number-columns-spanned", 1)));
              for (int i = 0; i < rep; i++) {
                out("<td" + (colspan > 1 ? " colspan=" + colspan : "") + ">");
                renderOdfBlocks(cell);
                out("</td>");
              }
            }
            out("</tr>");
          }
          out("</table></div>");
          break;
        }
        case "section":
          renderOdfBlocks(n);
          break;
        case "frame":
          renderOdfFrameInline(n);
          break;
      }
    }
  }

  private void renderOdfInline(Node p) throws IOException {
    if (!p.text.isEmpty()) out(escape(p.text));
    for (Node c : p.children) {
      switch (c.tag) {
        case "span": {
          Node st = odfStyles.getOrDefault(c.attr("style-name"), Node.NONE);
          out("<span style='" + odfTextStyle(st.child("text-properties")) + "'>");
          renderOdfInline(c);
          out("</span>");
          break;
        }
        case "a":
          out("<u>");
          renderOdfInline(c);
          out("</u>");
          break;
        case "line-break":
          out("<br>");
          break;
        case "tab":
          out("&emsp;");
          break;
        case "s": {
          int count = Math.min(32, Math.max(1, c.num("c", 1)));
          for (int i = 0; i < count; i++) out("&nbsp;");
          break;
        }
        case "frame":
          renderOdfFrameInline(c);
          break;
        default:
          out(escape(c.flatText()));
          break;
      }
    }
  }

  private void renderOdfFrameInline(Node frame) throws IOException {
    Node img = frame.child("image");
    if (img != Node.NONE) {
      int wEmu = parseOdfLengthEmu(frame.attr("width"), 0);
      String style = wEmu > 0 ? "max-width:100%;width:" + (wEmu / 9525) + "px" : "max-width:100%";
      image(img.attr("href"), style);
    }
  }

  private static String odfTextStyle(Node tp) {
    if (tp == Node.NONE) return "";
    StringBuilder s = new StringBuilder();
    if ("bold".equals(tp.attr("font-weight"))) s.append("font-weight:bold;");
    if ("italic".equals(tp.attr("font-style"))) s.append("font-style:italic;");
    if (!tp.attr("text-underline-style").isEmpty() && !"none".equals(tp.attr("text-underline-style")))
      s.append("text-decoration:underline;");
    String color = tp.attr("color");
    if (color.startsWith("#") && color.length() == 7) s.append("color:").append(color).append(';');
    String fs = tp.attr("font-size");
    if (fs.endsWith("pt")) s.append("font-size:").append(fs).append(';');
    return s.toString();
  }

  private void renderOdfSheet(Node tbl) throws IOException {
    Map<Integer, Map<Integer, String>> grid = new TreeMap<>();
    Map<String, String> merges = new HashMap<>();
    int rIdx = 0, maxRow = 0, maxCol = 0;
    for (Node row : tbl.children) {
      if (!row.tag.equals("table-row")) continue;
      int rowRep = Math.min(64, Math.max(1, row.num("number-rows-repeated", 1)));
      boolean rowHasContent = false;
      int cIdx = 0;
      Map<Integer, String> rowCells = new HashMap<>();
      for (Node cell : row.children) {
        if (cell.tag.equals("covered-table-cell")) {
          int rep = Math.min(128, Math.max(1, cell.num("number-columns-repeated", 1)));
          cIdx += rep;
          continue;
        }
        if (!cell.tag.equals("table-cell")) continue;
        int colRep = Math.min(128, Math.max(1, cell.num("number-columns-repeated", 1)));
        int cs = Math.min(64, Math.max(1, cell.num("number-columns-spanned", 1)));
        int rs = Math.min(64, Math.max(1, cell.num("number-rows-spanned", 1)));
        StringBuilder val = new StringBuilder();
        for (Node p : cell.all("p")) {
          if (val.length() > 0) val.append('\n');
          val.append(p.flatText());
        }
        String text = val.toString();
        if (!text.isEmpty()) {
          rowHasContent = true;
          for (int k = 0; k < colRep && cIdx + k < 128; k++) {
            rowCells.put(cIdx + k, text);
            maxCol = Math.max(maxCol, cIdx + k + 1);
          }
        }
        if (cs > 1 || rs > 1) {
          rowHasContent = true;
          for (int rr = 0; rr < rs; rr++)
            for (int cc = 0; cc < cs; cc++) merges.put((rIdx + rr) + ":" + (cIdx + cc), "");
          merges.put(rIdx + ":" + cIdx, " colspan=" + cs + " rowspan=" + rs);
          maxCol = Math.max(maxCol, cIdx + cs);
          maxRow = Math.max(maxRow, rIdx + rs);
        }
        cIdx += colRep;
      }
      if (rowHasContent) {
        for (int k = 0; k < rowRep && rIdx + k < 2500; k++) {
          grid.put(rIdx + k, new HashMap<>(rowCells));
          maxRow = Math.max(maxRow, rIdx + k + 1);
        }
        rIdx += rowRep;
      } else {
        rIdx += Math.min(rowRep, 4);
      }
      if (rIdx >= 2500) break;
    }
    out(LegacyOffice.renderGridHtml(grid, merges, Math.max(1, maxRow), Math.max(1, maxCol)));
  }

  private void renderOdfSlide(Node page) throws IOException {
    double scale = 960d / width;
    double slideH = height * scale;
    out(
        "<div class='slide-stage'><main class='slide-card' style='width:960px;height:"
            + slideH
            + "px;background:#ffffff;color:#18181b'>");
    for (Node frame : page.all("frame")) {
      double x = parseOdfLengthEmu(frame.attr("x"), width / 20) * scale;
      double y = parseOdfLengthEmu(frame.attr("y"), height / 10) * scale;
      double w = parseOdfLengthEmu(frame.attr("width"), width * 9 / 10) * scale;
      double h = parseOdfLengthEmu(frame.attr("height"), height / 4) * scale;
      Node st = odfStyles.getOrDefault(frame.attr("style-name"), Node.NONE);
      String fill = st.child("graphic-properties").attr("fill-color");
      if (!fill.startsWith("#")) fill = "transparent";
      out(
          "<div style='position:absolute;box-sizing:border-box;overflow:hidden;left:"
              + x
              + "px;top:"
              + y
              + "px;width:"
              + w
              + "px;height:"
              + h
              + "px;background:"
              + fill
              + ";padding:6px 10px'>");
      Node img = frame.child("image");
      Node box = frame.child("text-box");
      if (img != Node.NONE) {
        image(img.attr("href"), "width:100%;height:100%;object-fit:contain");
      } else if (box != Node.NONE) {
        renderOdfBlocks(box);
      } else if (frame.child("table") != Node.NONE) {
        renderOdfBlocks(frame);
      }
      out("</div>");
    }
    out("</main></div>");
  }

  // ==================== XML & Relationship Parsing ====================

  private Node xml(String path) throws Exception {
    if (path == null || path.isEmpty()) return Node.NONE;
    ZipEntry entry = zip.getEntry(path);
    if (entry == null && path.startsWith("/")) entry = zip.getEntry(path.substring(1));
    if (entry == null) return Node.NONE;
    Disk.check(entry.getSize() >= 0 && entry.getSize() <= 16 * 1024 * 1024, "Part too large");
    try (InputStream in = zip.getInputStream(entry)) {
      XmlPullParser p = Xml.newPullParser();
      p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
      p.setInput(in, null);
      Deque<Node> stack = new ArrayDeque<>();
      Node root = new Node("root");
      stack.push(root);
      while (p.next() != XmlPullParser.END_DOCUMENT) {
        if (p.getEventType() == XmlPullParser.START_TAG) {
          Disk.check(
              ++nodes <= 240000 && stack.size() < 96 && p.getAttributeCount() < 128,
              "Complex document");
          Node n = new Node(stripNs(p.getName()));
          for (int i = 0; i < p.getAttributeCount(); i++) {
            String rawAttr = p.getAttributeName(i);
            String key = stripNs(rawAttr);
            String ns = p.getAttributeNamespace(i);
            if (key.equals("id") && ns != null && ns.endsWith("/relationships")) key = "r:id";
            n.attrs.put(key, p.getAttributeValue(i));
          }
          stack.peek().children.add(n);
          stack.push(n);
        } else if (p.getEventType() == XmlPullParser.END_TAG) {
          stack.pop();
        } else if (p.getEventType() == XmlPullParser.TEXT) {
          stack.peek().text += p.getText();
        }
      }
      return root.at(0);
    }
  }

  private static String stripNs(String name) {
    int c = name.indexOf(':');
    return c >= 0 ? name.substring(c + 1) : name;
  }

  private Map<String, String> links(String part) throws Exception {
    if (part == null || part.isEmpty()) return Collections.emptyMap();
    int i = part.lastIndexOf('/') + 1;
    String dir = part.substring(0, i);
    Map<String, String> links = new HashMap<>();
    for (Node n : xml(dir + "_rels/" + part.substring(i) + ".rels").children) {
      if (n.attr("TargetMode").equals("External")) continue;
      String target = n.attr("Target");
      if (target.isEmpty()) continue;
      String path =
          Paths.get(target.startsWith("/") ? target.substring(1) : dir + target)
              .normalize()
              .toString();
      links.put(n.attr("Id"), path);
      String type = n.attr("Type");
      links.put("@" + type.substring(type.lastIndexOf('/') + 1), path);
    }
    return links;
  }

  private void out(String value) throws IOException {
    Disk.check(html.length() + value.length() <= 16 * 1024 * 1024, "Layout too large");
    html.append(value);
  }

  private static String escape(String value) {
    if (value == null || value.isEmpty()) return "";
    try {
      String e = TextUtils.htmlEncode(value);
      if (e != null) return e;
    } catch (Throwable ignored) {
    }
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;");
  }

  private static String hex(String value, String fallback) {
    return OfficeVisuals.rawHex(value, fallback);
  }

  private String color(Node fill, String fallback) {
    return OfficeVisuals.resolveDrawingColor(fill, colors, null, fallback);
  }

  // ==================== Top-Level Page Renderer ====================

  String render(int index) throws Exception {
    return render(index, 0.55f, false);
  }

  String render(int index, float stageAspect, boolean dark) throws Exception {
    nodes = 0;
    imageBytes = 0;
    html.setLength(0);
    int k = kind(index);

    String stageBg = dark ? "#15121c" : "#f2eff8";
    String cardBg = dark ? "#1f1b28" : "#ffffff";
    String ink = dark ? "#edeaf3" : "#18181b";
    String muted = dark ? "#a8a1b5" : "#5e5968";
    String gridBorder = dark ? "#332e40" : "#dddce4";
    String hdrBg = dark ? "#282334" : "#f2f0f7";
    String hdrFg = dark ? "#d8d1e6" : "#494553";
    String accent = dark ? "#d5bced" : "#70538f";

    // Spreadsheets keep their authentic white paper canvas for OOXML (.xlsx) so original Excel
    // font colors, borders, subtle cell tints, and charts stay 100% true to the workbook!
    boolean authenticExcelPaper = (k == LegacyOffice.KIND_SHEET && zip != null && !isOdf);
    String sheetPaper = authenticExcelPaper ? "#ffffff" : cardBg;
    String sheetInk = authenticExcelPaper ? "#18181b" : ink;
    String sheetGrid = authenticExcelPaper ? "#e0dfe6" : gridBorder;

    String viewport;
    if (k == LegacyOffice.KIND_SLIDE) {
      float aspect = Math.max(0.35f, Math.min(3.5f, stageAspect <= 0 ? 0.55f : stageAspect));
      int slideH = Math.max(360, (int) Math.round(960d * height / Math.max(1, width)));
      int vpWidth = Math.max(1000, Math.round((slideH + 40) * aspect));
      viewport = "width=" + vpWidth + ", minimum-scale=0.35, maximum-scale=6.0, user-scalable=yes";
    } else if (k == LegacyOffice.KIND_SHEET) {
      viewport =
          "width=device-width, initial-scale=1.0, minimum-scale=0.18, maximum-scale=6.0, user-scalable=yes";
    } else {
      viewport =
          "width=device-width, initial-scale=1.0, minimum-scale=0.5, maximum-scale=5.0, user-scalable=yes";
    }

    out(
        "<!doctype html><html><head><meta charset=utf-8>"
            + "<meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; style-src 'unsafe-inline'; img-src data:\">"
            + "<meta name='viewport' content='"
            + viewport
            + "'>"
            + "<style>"
            + "html,body{margin:0;padding:0;background:"
            + (k == LegacyOffice.KIND_SHEET ? sheetPaper : stageBg)
            + ";color:"
            + ink
            + ";font:16px/1.5 system-ui,-apple-system,sans-serif;-webkit-text-size-adjust:100%}"
            + "p{margin:0;white-space:pre-wrap;overflow-wrap:anywhere}"
            + "img{max-width:100%;height:auto}"
            + "main.doc{max-width:760px;margin:0 auto;background:"
            + cardBg
            + ";color:"
            + ink
            + ";min-height:100vh;box-sizing:border-box;padding:24px 22px 48px;font:16.5px/1.58 Georgia,serif}"
            + "main.doc p{margin:0 0 11px}"
            + "main.doc h1,main.doc h2,main.doc h3,main.doc h4{font-family:system-ui,sans-serif;color:"
            + accent
            + ";margin:1.1em 0 .45em;line-height:1.25}"
            + "main.doc ul{margin:6px 0 14px;padding-left:22px}"
            + "main.doc li{margin:4px 0}"
            + "main.doc hr.page-break{border:0;border-top:1px dashed "
            + gridBorder
            + ";margin:24px 0}"
            + ".table-wrap{overflow-x:auto;margin:12px 0}"
            + "main.doc table{border-collapse:collapse;width:100%;font:14.5px/1.4 system-ui,sans-serif}"
            + "main.doc td,main.doc th{border:1px solid "
            + gridBorder
            + ";padding:7px 9px;vertical-align:top}"
            + ".slide-stage{min-height:100vh;width:100%;display:flex;align-items:center;justify-content:center;padding:20px;box-sizing:border-box;background:"
            + stageBg
            + "}"
            + "main.slide-card{position:relative;overflow:hidden;border-radius:10px;box-shadow:0 10px 30px rgba(0,0,0,.28);flex:0 0 auto;font-family:system-ui,-apple-system,sans-serif}"
            + "main.legacy-slide{position:relative;box-sizing:border-box;padding:52px 64px;background:"
            + cardBg
            + ";color:"
            + ink
            + ";border-radius:14px;box-shadow:0 10px 30px rgba(0,0,0,.28);flex:0 0 auto;display:flex;flex-direction:column;justify-content:center}"
            + "main.legacy-slide h1{font-size:40px;line-height:1.2;margin:0 0 24px;color:"
            + accent
            + "}"
            + "main.legacy-slide ul{margin:0;padding-left:32px;font-size:25px;line-height:1.45}"
            + "main.legacy-slide li{margin:10px 0}"
            + "main.legacy-slide img.slide-img{max-height:360px;object-fit:contain;margin:12px auto}"
            + ".sheet-canvas{position:relative;display:inline-block;min-width:100%;background:"
            + sheetPaper
            + "}"
            + "table.sheet{border-collapse:separate;border-spacing:0;table-layout:fixed;width:max-content;font:11pt/1.28 Calibri,system-ui,-apple-system,sans-serif;background:"
            + sheetPaper
            + ";color:"
            + sheetInk
            + "}"
            + "table.sheet td,table.sheet th{border-right:1px solid "
            + sheetGrid
            + ";border-bottom:1px solid "
            + sheetGrid
            + ";padding:3px 6px;box-sizing:border-box;overflow:hidden;text-overflow:ellipsis;vertical-align:bottom}"
            + "table.sheet thead th{position:sticky;top:0;z-index:4;background:"
            + hdrBg
            + ";color:"
            + hdrFg
            + ";font:600 12px/1.2 system-ui,sans-serif;text-align:center;height:26px;vertical-align:middle;border-right:1px solid "
            + gridBorder
            + ";border-bottom:1px solid "
            + gridBorder
            + "}"
            + "table.sheet tbody th{position:sticky;left:0;z-index:3;background:"
            + hdrBg
            + ";color:"
            + hdrFg
            + ";font:500 11.5px/1.2 system-ui,sans-serif;text-align:center;width:48px;min-width:48px;vertical-align:middle;border-right:1px solid "
            + gridBorder
            + ";border-bottom:1px solid "
            + gridBorder
            + "}"
            + "table.sheet thead th:first-child{left:0;z-index:5}"
            + "table.sheet td.num{text-align:right;font-variant-numeric:tabular-nums}"
            + ".sheet-note{padding:10px 14px;font-size:12.5px;color:"
            + muted
            + ";background:"
            + hdrBg
            + "}"
            + "</style></head><body>");

    if (!legacyPages.isEmpty()) {
      out(legacyPages.get(index).bodyHtml);
      out("</body></html>");
      return html.toString();
    }

    if (isOdf) {
      Node target = odfNodes.get(index);
      if (k == LegacyOffice.KIND_SHEET) renderOdfSheet(target);
      else if (k == LegacyOffice.KIND_SLIDE) renderOdfSlide(target);
      else renderOdfDoc(target);
      out("</body></html>");
      return html.toString();
    }

    String path = parts.get(index);
    Node page = xml(path);
    Map<String, String> refs = links(path);
    if (page.tag.equals("sld")) {
      slide(page, refs);
    } else if (page.tag.equals("document")) {
      out("<main class='doc'>");
      blocks(page.child("body"), refs, dark);
      out("</main>");
    } else {
      sheet(page, refs);
    }
    out("</body></html>");
    return html.toString();
  }

  private void image(String path, String style) throws IOException {
    imageWithCrop(path, style, Node.NONE);
  }

  private void imageWithCrop(String path, String style, Node blipFill) throws IOException {
    if (zip == null || path == null || path.isEmpty()) return;
    ZipEntry entry = zip.getEntry(path);
    if (entry == null && path.startsWith("/")) entry = zip.getEntry(path.substring(1));
    if (entry == null
        || entry.getSize() < 0
        || entry.getSize() > 16 * 1024 * 1024
        || imageBytes >= 10 * 1024 * 1024) return;

    // Native inline base64 support for vector .svg media blips (Office 2016+ icons & illustrations!)
    if (path.toLowerCase(Locale.ROOT).endsWith(".svg") && entry.getSize() <= 2 * 1024 * 1024) {
      byte[] svgBytes;
      try (InputStream in = zip.getInputStream(entry)) {
        svgBytes = in.readAllBytes();
      }
      String svgStr =
          new String(svgBytes, StandardCharsets.UTF_8)
              .replaceAll("(?is)<script\\b[^>]*>.*?</script>", "");
      byte[] cleanBytes = svgStr.getBytes(StandardCharsets.UTF_8);
      imageBytes += cleanBytes.length;
      out(
          "<img style='"
              + style
              + "' src='data:image/svg+xml;base64,"
              + Base64.encodeToString(cleanBytes, Base64.NO_WRAP)
              + "'>");
      return;
    }

    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inJustDecodeBounds = true;
    try (InputStream in = zip.getInputStream(entry)) {
      BitmapFactory.decodeStream(in, null, options);
    }
    if (options.outWidth <= 0
        || options.outHeight <= 0
        || options.outWidth > 40000
        || options.outHeight > 40000) return;
    options.inJustDecodeBounds = false;
    options.inSampleSize = 1;
    while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 1800)
      options.inSampleSize *= 2;
    try (InputStream in = zip.getInputStream(entry)) {
      Bitmap bitmap = BitmapFactory.decodeStream(in, null, options);
      if (bitmap == null) return;

      // Apply OOXML <a:srcRect l="..." t="..." r="..." b="..."/> percentage cropping if present
      Node srcRect = blipFill == Node.NONE ? Node.NONE : blipFill.child("srcRect");
      if (srcRect != Node.NONE) {
        double cl = Math.max(0, srcRect.num("l", 0)) / 100000.0;
        double ct = Math.max(0, srcRect.num("t", 0)) / 100000.0;
        double cr = Math.max(0, srcRect.num("r", 0)) / 100000.0;
        double cb = Math.max(0, srcRect.num("b", 0)) / 100000.0;
        if ((cl > 0.005 || ct > 0.005 || cr > 0.005 || cb > 0.005)
            && cl + cr < 0.95
            && ct + cb < 0.95) {
          int bw = bitmap.getWidth(), bh = bitmap.getHeight();
          int x = Math.max(0, Math.round((float) (cl * bw)));
          int y = Math.max(0, Math.round((float) (ct * bh)));
          int w = Math.max(1, Math.min(bw - x, Math.round((float) ((1.0 - cl - cr) * bw))));
          int h = Math.max(1, Math.min(bh - y, Math.round((float) ((1.0 - ct - cb) * bh))));
          Bitmap cropped = Bitmap.createBitmap(bitmap, x, y, w, h);
          if (cropped != bitmap) {
            bitmap.recycle();
            bitmap = cropped;
          }
        }
      }

      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      boolean alpha = bitmap.hasAlpha();
      try {
        bitmap.compress(alpha ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 88, bytes);
      } finally {
        bitmap.recycle();
      }
      imageBytes += bytes.size();
      out(
          "<img style='"
              + style
              + "' src='data:image/"
              + (alpha ? "png" : "jpeg")
              + ";base64,"
              + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
              + "'>");
    }
  }

  private static boolean enabled(Node n) {
    return n != Node.NONE && !n.val().matches("false|0|none");
  }

  private static String align(String v) {
    switch (v) {
      case "ctr":
      case "center":
      case "centerContinuous":
        return "center";
      case "r":
      case "right":
      case "end":
        return "right";
      case "both":
      case "justify":
      case "distributed":
        return "justify";
      default:
        return "left";
    }
  }

  // ==================== OOXML Word (.docx / .docm / .dotx) ====================

  private void blocks(Node parent, Map<String, String> refs, boolean dark) throws IOException {
    for (Node n : parent.children) {
      if (n.tag.equals("AlternateContent")) {
        Node fb = n.child("Fallback");
        blocks(fb != Node.NONE ? fb : n.child("Choice"), refs, dark);
        continue;
      }
      if (n.tag.equals("tbl")) {
        out("<div class='table-wrap'><table>");
        for (Node row : n.all("tr")) {
          out("<tr>");
          for (Node cell : row.all("tc")) {
            Node props = cell.child("tcPr");
            String fill = hex(props.child("shd").attr("fill"), "");
            String cellCss =
                fill.isEmpty()
                    ? ""
                    : "background:" + fill + ";" + (isLightHex(fill) ? "color:#18181b;" : "");
            out(
                "<td colspan='"
                    + Math.min(128, Math.max(1, props.child("gridSpan").num("val", 1)))
                    + "' style='"
                    + cellCss
                    + "'>");
            blocks(cell, refs, dark);
            out("</td>");
          }
          out("</tr>");
        }
        out("</table></div>");
      } else if (n.tag.equals("p")) {
        Node p = n.child("pPr");
        String id = p.child("pStyle").val();
        Node defaults = wordStyles.getOrDefault(id, Node.NONE).child("rPr");
        boolean heading = id.matches("(?i)title|subtitle|heading.*");
        int size = defaults.child("sz").num("val", heading ? 34 : 23);
        String col = hex(defaults.child("color").val(), "inherit");
        if (dark && "#000000".equalsIgnoreCase(col)) col = "inherit";
        out(
            "<p style='text-align:"
                + align(p.child("jc").val())
                + ";font-size:"
                + size / 2.0
                + "pt;color:"
                + col
                + ";font-weight:"
                + (heading || enabled(defaults.child("b")) ? "bold" : "normal")
                + "'>");
        if (p.child("numPr") != Node.NONE) out("• ");
        for (Node run : n.children) wordRun(run, refs, dark);
        out("</p>");
      }
    }
  }

  private void wordRun(Node run, Map<String, String> refs, boolean dark) throws IOException {
    if (run.tag.equals("hyperlink") || run.tag.equals("sdt") || run.tag.equals("sdtContent")) {
      for (Node r : run.children) wordRun(r, refs, dark);
      return;
    }
    if (!run.tag.equals("r")) return;
    Node props = run.child("rPr");
    int size = props.child("sz").num("val", 0);
    String col = hex(props.child("color").val(), "inherit");
    if (dark && "#000000".equalsIgnoreCase(col)) col = "inherit";
    out(
        "<span style='color:"
            + col
            + ";"
            + (size > 0 ? "font-size:" + Math.min(144, size / 2.0) + "pt;" : "")
            + (enabled(props.child("b")) ? "font-weight:bold;" : "")
            + (enabled(props.child("i")) ? "font-style:italic;" : "")
            + (enabled(props.child("u")) ? "text-decoration:underline;" : "")
            + "'>");
    for (Node n : run.children) {
      switch (n.tag) {
        case "t":
          out(escape(n.text));
          break;
        case "br":
        case "cr":
          out("<br>");
          break;
        case "tab":
          out("&#9;");
          break;
        case "drawing":
        case "pict": {
          Node chartRef = n.find("chart");
          if (chartRef != Node.NONE && !chartRef.attr("r:id").isEmpty()) {
            try {
              Node chartDoc = xml(refs.get(chartRef.attr("r:id")));
              int cw = Math.max(280, n.find("extent").num("cx", 5000000) / 9525);
              int ch = Math.max(190, n.find("extent").num("cy", 3200000) / 9525);
              out(
                  "<div style='max-width:100%;width:"
                      + cw
                      + "px;height:"
                      + ch
                      + "px;margin:8px 0'>"
                      + OfficeVisuals.renderChartSvg(chartDoc, colors, cw, ch)
                      + "</div>");
            } catch (Exception ignored) {
            }
          } else {
            String embed = selectBlipEmbed(n);
            image(
                refs.get(embed),
                "max-width:100%;width:" + n.find("extent").num("cx", 4000000) / 9525 + "px");
          }
          break;
        }
      }
    }
    out("</span>");
  }

  private String selectBlipEmbed(Node parent) {
    // Prefer vector SVG blip if present in Office 365 documents/slides, else standard raster blip
    Node svgBlip = parent.find("svgBlip");
    if (svgBlip != Node.NONE && !svgBlip.attr("embed").isEmpty()) return svgBlip.attr("embed");
    Node blip = parent.find("blip");
    if (blip != Node.NONE && !blip.attr("embed").isEmpty()) return blip.attr("embed");
    return parent.find("imagedata").attr("r:id");
  }

  // ==================== OOXML PowerPoint (.pptx / .ppsx / .pptm) ====================

  private void slide(Node page, Map<String, String> refs) throws Exception {
    String layoutPath = refs.get("@slideLayout");
    Node layout = layoutPath == null ? Node.NONE : xml(layoutPath);
    Map<String, String> layoutRefs =
        layoutPath == null ? Collections.emptyMap() : links(layoutPath);
    String masterPath = layoutRefs.get("@slideMaster");
    Node master = masterPath == null ? Node.NONE : xml(masterPath);
    Map<String, String> masterRefs =
        masterPath == null ? Collections.emptyMap() : links(masterPath);

    String themePath = masterRefs.get("@theme");
    if (themePath == null) themePath = layoutRefs.getOrDefault("@theme", "ppt/theme/theme1.xml");
    OfficeVisuals.parseTheme(xml(themePath), colors, themeFonts);

    // Apply master clrMap overrides (e.g. bg1="dk1" tx1="lt1" on dark-themed presentations!)
    Node clrMap = master.child("clrMap");
    Node ovr = page.child("clrMapOvr").child("overrideClrMapping");
    if (ovr == Node.NONE) ovr = layout.child("clrMapOvr").child("overrideClrMapping");
    for (Node cm : new Node[] {clrMap, ovr}) {
      if (cm == Node.NONE) continue;
      for (Map.Entry<String, String> e : cm.attrs.entrySet()) {
        String mapped = colors.get(e.getValue());
        if (mapped != null) colors.put(e.getKey(), mapped);
      }
    }

    double scale = 960d / width;
    String bgCss = "background:" + colors.getOrDefault("bg1", "#ffffff") + ";";
    Node bgBlipLayer = Node.NONE;
    Map<String, String> bgBlipRefs = Collections.emptyMap();

    for (int li = 0; li < 3; li++) {
      Node layer = li == 0 ? master : li == 1 ? layout : page;
      Map<String, String> lRefs = li == 0 ? masterRefs : li == 1 ? layoutRefs : refs;
      Node bg = layer.child("cSld").child("bg");
      if (bg == Node.NONE) continue;
      Node bgPr = bg.child("bgPr");
      Node bgRef = bg.child("bgRef");
      if (bgPr != Node.NONE) {
        if (bgPr.child("solidFill") != Node.NONE) {
          bgCss = "background:" + color(bgPr.child("solidFill"), "#ffffff") + ";";
          bgBlipLayer = Node.NONE;
        } else if (bgPr.child("gradFill") != Node.NONE) {
          String grad = OfficeVisuals.resolveGradientCss(bgPr.child("gradFill"), colors, null);
          if (!grad.isEmpty()) {
            bgCss = "background:" + grad + ";";
            bgBlipLayer = Node.NONE;
          }
        } else if (bgPr.find("blip") != Node.NONE) {
          bgBlipLayer = bgPr;
          bgBlipRefs = lRefs;
        }
      } else if (bgRef != Node.NONE) {
        String refClr = color(bgRef, "");
        if (!refClr.isEmpty()) bgCss = "background:" + refClr + ";";
      }
    }

    String fontStack =
        "'"
            + themeFonts.getOrDefault("minor", "Calibri")
            + "',system-ui,-apple-system,sans-serif";
    out(
        "<div class='slide-stage'><main class='slide-card' style='width:960px;height:"
            + height * scale
            + "px;"
            + bgCss
            + "color:"
            + colors.getOrDefault("tx1", "#161616")
            + ";font-family:"
            + escape(fontStack)
            + "'>");

    if (bgBlipLayer != Node.NONE) {
      String embed = selectBlipEmbed(bgBlipLayer);
      imageWithCrop(
          bgBlipRefs.get(embed),
          "position:absolute;left:0;top:0;width:100%;height:100%;object-fit:cover",
          bgBlipLayer.child("blipFill"));
    }

    Node masterTxStyles = master.child("txStyles");
    GroupTransform rootXf = new GroupTransform(0, 0, scale, scale);
    boolean showMaster = !page.attr("showMasterSp").equals("0");
    if (showMaster && !layout.attr("showMasterSp").equals("0")) {
      shapes(
          master.child("cSld"),
          masterRefs,
          Node.NONE,
          Node.NONE,
          masterTxStyles,
          rootXf,
          scale,
          true,
          0);
    }
    if (showMaster) {
      shapes(
          layout.child("cSld"),
          layoutRefs,
          Node.NONE,
          master,
          masterTxStyles,
          rootXf,
          scale,
          true,
          0);
    }
    shapes(
        page.child("cSld"),
        refs,
        layout,
        master,
        masterTxStyles,
        rootXf,
        scale,
        false,
        0);
    out("</main></div>");
  }

  private Node placeholder(Node layer, Node ph) {
    if (ph == Node.NONE || layer == Node.NONE) return Node.NONE;
    String wantIdx = ph.attr("idx");
    String wantType = ph.attr("type");
    Node tree = layer.child("cSld").child("spTree");
    // 1. Exact idx match
    if (!wantIdx.isEmpty()) {
      for (Node sp : unwrapChildren(tree)) {
        Node other = sp.find("ph");
        if (other != Node.NONE && wantIdx.equals(other.attr("idx"))) return sp;
      }
    }
    // 2. Exact type match
    if (!wantType.isEmpty()) {
      for (Node sp : unwrapChildren(tree)) {
        Node other = sp.find("ph");
        if (other != Node.NONE && wantType.equals(other.attr("type"))) return sp;
      }
      // Cross-match ctrTitle <-> title and obj/subTitle <-> body on master
      String alt =
          wantType.equals("ctrTitle")
              ? "title"
              : (wantType.equals("obj") || wantType.equals("subTitle")) ? "body" : "";
      if (!alt.isEmpty()) {
        for (Node sp : unwrapChildren(tree)) {
          Node other = sp.find("ph");
          if (other != Node.NONE && alt.equals(other.attr("type"))) return sp;
        }
      }
    }
    // 3. Default body/object placeholder when both type and idx are omitted on a content box
    if (wantIdx.isEmpty() && wantType.isEmpty()) {
      for (Node sp : unwrapChildren(tree)) {
        Node other = sp.find("ph");
        if (other != Node.NONE && other.attr("type").matches("body|obj")) return sp;
      }
    }
    return Node.NONE;
  }

  /** Unwraps <mc:AlternateContent> wrappers so modern PowerPoint objects are never dropped. */
  private static List<Node> unwrapChildren(Node tree) {
    if (tree == Node.NONE) return Collections.emptyList();
    List<Node> out = new ArrayList<>(tree.children.size());
    for (Node child : tree.children) {
      if (child.tag.equals("AlternateContent")) {
        Node fb = child.child("Fallback");
        Node ch = child.child("Choice");
        Node pick = fb != Node.NONE && !fb.children.isEmpty() ? fb : ch;
        out.addAll(unwrapChildren(pick));
      } else {
        out.add(child);
      }
    }
    return out;
  }

  private void shapes(
      Node container,
      Map<String, String> refs,
      Node layout,
      Node master,
      Node masterTxStyles,
      GroupTransform xf,
      double fontScale,
      boolean decoration,
      int depth)
      throws Exception {
    if (container == Node.NONE || depth > 8) return;
    Node tree =
        container.tag.matches("grpSp|spTree")
            ? container
            : (container.child("spTree") != Node.NONE ? container.child("spTree") : container);

    int fallback = 0;
    for (Node sp : unwrapChildren(tree)) {
      if (sp.tag.equals("grpSp")) {
        if (sp.find("nvPr").attr("hidden").equals("1")) continue;
        Node gxfrm = sp.child("grpSpPr").child("xfrm");
        Node off = gxfrm.child("off"), ext = gxfrm.child("ext");
        Node chOff = gxfrm.child("chOff"), chExt = gxfrm.child("chExt");
        double gw = ext.num("cx", 0), gh = ext.num("cy", 0);
        double cw = chExt.num("cx", 0), ch = chExt.num("cy", 0);
        GroupTransform childXf =
            (gw > 0 && gh > 0 && cw > 0 && ch > 0)
                ? new GroupTransform(
                    xf.x(off.num("x", 0)) - chOff.num("x", 0) * xf.sx * (gw / cw),
                    xf.y(off.num("y", 0)) - chOff.num("y", 0) * xf.sy * (gh / ch),
                    xf.sx * (gw / cw),
                    xf.sy * (gh / ch))
                : xf;
        shapes(
            sp,
            refs,
            layout,
            master,
            masterTxStyles,
            childXf,
            fontScale,
            decoration,
            depth + 1);
        continue;
      }

      if (!sp.tag.matches("sp|pic|graphicFrame|cxnSp")) continue;
      if (sp.find("cNvPr").attr("hidden").equals("1")) continue;

      Node ph = sp.find("ph");
      if (decoration && ph != Node.NONE) continue;

      Node layoutPh = placeholder(layout, ph);
      Node masterPh = placeholder(master, layoutPh != Node.NONE ? layoutPh.find("ph") : ph);

      Node transform = sp.child("spPr").child("xfrm");
      if (transform == Node.NONE) transform = sp.child("xfrm");
      if (transform == Node.NONE && layoutPh != Node.NONE)
        transform = layoutPh.child("spPr").child("xfrm");
      if (transform == Node.NONE && masterPh != Node.NONE)
        transform = masterPh.child("spPr").child("xfrm");

      Node off = transform.child("off"), ext = transform.child("ext");
      if (off == Node.NONE && layoutPh != Node.NONE)
        off = layoutPh.child("spPr").child("xfrm").child("off");
      if (off == Node.NONE && masterPh != Node.NONE)
        off = masterPh.child("spPr").child("xfrm").child("off");
      if (ext == Node.NONE && layoutPh != Node.NONE)
        ext = layoutPh.child("spPr").child("xfrm").child("ext");
      if (ext == Node.NONE && masterPh != Node.NONE)
        ext = masterPh.child("spPr").child("xfrm").child("ext");

      double x = xf.x(off.num("x", width / 20));
      double y = xf.y(off.num("y", height / 12));
      if (transform == Node.NONE && off == Node.NONE) y += fallback++ * 84;
      double w = xf.w(ext.num("cx", sp.tag.equals("cxnSp") ? 0 : width * 9 / 10));
      double h = xf.h(ext.num("cy", sp.tag.equals("cxnSp") ? 0 : height / 5));

      boolean flipH = "1".equals(transform.attr("flipH")) || "true".equals(transform.attr("flipH"));
      boolean flipV = "1".equals(transform.attr("flipV")) || "true".equals(transform.attr("flipV"));
      double rotDeg = transform.num("rot", 0) / 60000d;

      Node props = sp.child("spPr");
      Node styleNode = sp.child("style");
      String styleFillRef =
          styleNode.child("fillRef").num("idx", 0) > 0
              ? color(styleNode.child("fillRef"), "")
              : "";
      String styleLnRef =
          styleNode.child("lnRef").num("idx", 0) > 0
              ? color(styleNode.child("lnRef"), "")
              : "";

      String fill = "transparent";
      String bgGradient = "";
      if (props.child("noFill") == Node.NONE) {
        if (props.child("solidFill") != Node.NONE) {
          fill = OfficeVisuals.resolveDrawingColor(props.child("solidFill"), colors, styleFillRef, "transparent");
        } else if (props.child("gradFill") != Node.NONE) {
          bgGradient = OfficeVisuals.resolveGradientCss(props.child("gradFill"), colors, styleFillRef);
          fill = OfficeVisuals.resolveDrawingColor(props.child("gradFill").find("gs"), colors, styleFillRef, "transparent");
        } else if (!styleFillRef.isEmpty()) {
          fill = styleFillRef;
        } else if (layoutPh != Node.NONE && layoutPh.child("spPr").child("solidFill") != Node.NONE) {
          fill = color(layoutPh.child("spPr").child("solidFill"), "transparent");
        }
      }

      Node ln = props.child("ln");
      String strokeColor = "";
      double strokeW = Math.max(1, ln.num("w", 12700) * fontScale);
      if (ln != Node.NONE && ln.child("noFill") == Node.NONE) {
        strokeColor = OfficeVisuals.resolveDrawingColor(ln.child("solidFill"), colors, styleLnRef, "");
        if (strokeColor.isEmpty() && !styleLnRef.isEmpty()) strokeColor = styleLnRef;
      } else if (ln == Node.NONE && !styleLnRef.isEmpty()) {
        strokeColor = styleLnRef;
      }

      String vectorSvg =
          sp.tag.matches("sp|cxnSp")
              ? OfficeVisuals.renderShapeBackdropSvg(
                  sp, props, w, h, fill, strokeColor, strokeW, flipH, flipV)
              : null;

      String geometry = props.child("prstGeom").attr("prst");
      String radius =
          geometry.equals("ellipse") || geometry.equals("flowChartConnector")
              ? "50%"
              : geometry.equals("flowChartTerminator") || geometry.equals("pill")
                  ? "999px"
                  : geometry.startsWith("round") ? "12px" : "0";

      String boxBg =
          vectorSvg != null
              ? "background:transparent;"
              : (!bgGradient.isEmpty()
                  ? "background:" + bgGradient + ";"
                  : "background:" + fill + ";");
      String borderCss =
          vectorSvg == null && !strokeColor.isEmpty()
              ? "border:" + String.format(Locale.US, "%.1f", strokeW) + "px solid " + strokeColor + ";"
              : "";
      String shadowCss =
          vectorSvg == null && props.find("outerShdw") != Node.NONE
              ? "box-shadow:0 4px 12px rgba(0,0,0,.18);"
              : "";

      StringBuilder tfCss = new StringBuilder();
      if (Math.abs(rotDeg) > 0.01) tfCss.append("rotate(").append(rotDeg).append("deg) ");
      if (sp.tag.equals("pic") && (flipH || flipV)) {
        tfCss
            .append("scale(")
            .append(flipH ? -1 : 1)
            .append(',')
            .append(flipV ? -1 : 1)
            .append(')');
      }

      double boxW = Math.max(sp.tag.equals("cxnSp") ? 4 : 1, w);
      double boxH = Math.max(sp.tag.equals("cxnSp") ? 4 : 1, h);
      String overflow =
          sp.tag.equals("cxnSp") || vectorSvg != null || sp.tag.equals("sp")
              ? "overflow:visible;"
              : "overflow:hidden;";

      out(
          "<div style='position:absolute;box-sizing:border-box;"
              + overflow
              + "left:"
              + x
              + "px;top:"
              + y
              + "px;width:"
              + boxW
              + "px;height:"
              + boxH
              + "px;"
              + boxBg
              + borderCss
              + shadowCss
              + "border-radius:"
              + radius
              + (tfCss.length() > 0 ? ";transform:" + tfCss.toString().trim() : "")
              + "'>");

      if (vectorSvg != null) out(vectorSvg);

      // Picture fill on a regular shape (<p:sp><p:spPr><a:blipFill>)
      if (sp.tag.equals("sp") && props.child("blipFill") != Node.NONE) {
        String emb = selectBlipEmbed(props.child("blipFill"));
        imageWithCrop(
            refs.get(emb),
            "position:absolute;left:0;top:0;width:100%;height:100%;object-fit:cover;border-radius:" + radius,
            props.child("blipFill"));
      }

      if (sp.tag.equals("pic")) {
        Node bf = sp.child("blipFill");
        String fitMode = bf.child("stretch") != Node.NONE && bf.child("srcRect") != Node.NONE ? "cover" : "contain";
        imageWithCrop(
            refs.get(selectBlipEmbed(sp)),
            "width:100%;height:100%;object-fit:" + fitMode,
            bf);
      } else if (sp.tag.equals("graphicFrame")) {
        renderGraphicFrame(sp, refs, masterTxStyles, fontScale, (int) Math.round(boxW), (int) Math.round(boxH));
      } else if (sp.child("txBody") != Node.NONE) {
        String phType = ph.attr("type");
        if (phType.isEmpty() && layoutPh != Node.NONE) phType = layoutPh.find("ph").attr("type");
        if (phType.isEmpty() && masterPh != Node.NONE) phType = masterPh.find("ph").attr("type");
        String defaultInk =
            OfficeVisuals.resolveDrawingColor(
                styleNode.child("fontRef"),
                colors,
                null,
                colors.getOrDefault("tx1", "#161616"));
        if (!fill.equals("transparent") && !isLightHex(fill) && isDarkHex(defaultInk)) {
          defaultInk = "#ffffff";
        }
        slideText(
            sp.child("txBody"),
            layoutPh == Node.NONE ? Node.NONE : layoutPh.child("txBody").child("lstStyle"),
            masterPh == Node.NONE ? Node.NONE : masterPh.child("txBody").child("lstStyle"),
            masterStyleForType(masterTxStyles, phType, ph != Node.NONE),
            phType,
            fontScale,
            defaultInk);
      }
      out("</div>");
    }
  }

  private void renderGraphicFrame(
      Node sp,
      Map<String, String> refs,
      Node masterTxStyles,
      double fontScale,
      int boxW,
      int boxH)
      throws Exception {
    // 1. Table (<a:tbl>)
    Node tbl = sp.find("tbl");
    if (tbl != Node.NONE) {
      Node tblGrid = tbl.child("tblGrid");
      List<Node> gridCols = tblGrid.all("gridCol");
      out("<table style='width:100%;height:100%;border-collapse:collapse;table-layout:fixed'>");
      if (!gridCols.isEmpty()) {
        out("<colgroup>");
        for (Node gc : gridCols) {
          out("<col style='width:" + Math.max(16, gc.num("w", 914400) * fontScale) + "px'>");
        }
        out("</colgroup>");
      }
      List<Node> trs = tbl.all("tr");
      boolean firstRowBand = enabled(tbl.child("tblPr").child("firstRow")) || "1".equals(tbl.child("tblPr").attr("firstRow"));
      for (int rIdx = 0; rIdx < trs.size(); rIdx++) {
        Node row = trs.get(rIdx);
        double rh = row.num("h", 370840) * fontScale;
        out("<tr style='height:" + Math.max(18, rh) + "px'>");
        for (Node cell : row.all("tc")) {
          if ("1".equals(cell.attr("hMerge")) || "1".equals(cell.attr("vMerge"))) continue;
          int gs = Math.max(1, cell.num("gridSpan", 1));
          int rs = Math.max(1, cell.num("rowSpan", 1));
          Node tcPr = cell.child("tcPr");
          String cFill = color(tcPr.child("solidFill"), "");
          if (cFill.isEmpty() && rIdx == 0 && firstRowBand) {
            cFill = colors.getOrDefault("accent1", "#4F81BD");
          } else if (cFill.isEmpty() && rIdx > 0 && rIdx % 2 == 1 && "1".equals(tbl.child("tblPr").attr("bandRow"))) {
            cFill = "rgba(0,0,0,0.04)";
          }
          String cellInk =
              !cFill.isEmpty() && cFill.startsWith("#") && !isLightHex(cFill)
                  ? "#ffffff"
                  : colors.getOrDefault("tx1", "#161616");
          String bdr = "border:1px solid " + colors.getOrDefault("lt2", "#d4d4d8") + ";";
          Node lnB = tcPr.child("lnB");
          if (lnB != Node.NONE && lnB.child("solidFill") != Node.NONE) {
            bdr += "border-bottom:1.5px solid " + color(lnB.child("solidFill"), "#999") + ";";
          }
          out(
              "<td"
                  + (gs > 1 ? " colspan=" + gs : "")
                  + (rs > 1 ? " rowspan=" + rs : "")
                  + " style='"
                  + bdr
                  + "padding:4px 7px;vertical-align:middle;"
                  + (cFill.isEmpty() ? "" : "background:" + cFill + ";")
                  + "'>");
          slideText(
              cell.child("txBody"),
              Node.NONE,
              Node.NONE,
              masterTxStyles == Node.NONE ? Node.NONE : masterTxStyles.child("otherStyle"),
              "",
              fontScale,
              cellInk);
          out("</td>");
        }
        out("</tr>");
      }
      out("</table>");
      return;
    }

    // 2. Chart (<c:chart r:id="..."/>)
    Node chartRef = sp.find("chart");
    if (chartRef != Node.NONE && !chartRef.attr("r:id").isEmpty()) {
      String chartPath = refs.get(chartRef.attr("r:id"));
      Node chartDoc = xml(chartPath);
      out(OfficeVisuals.renderChartSvg(chartDoc, colors, boxW, boxH));
      return;
    }

    // 3. SmartArt Diagram (<dgm:relIds r:dm="..." .../>)
    Node relIds = sp.find("relIds");
    if (relIds != Node.NONE) {
      String dmPath = refs.get(relIds.attr("dm"));
      if (dmPath == null) dmPath = refs.get(relIds.attr("r:dm"));
      // PowerPoint stores pre-positioned SmartArt shapes in ppt/diagrams/drawingN.xml (linked from slide or matching dataN.xml)
      String drawingPath = refs.get("@diagramDrawing");
      if (drawingPath == null && dmPath != null && dmPath.contains("data")) {
        String candidate = dmPath.replace("data", "drawing");
        if (zip.getEntry(candidate) != null) drawingPath = candidate;
      }
      if (drawingPath != null && zip.getEntry(drawingPath) != null) {
        Node dgmDrawing = xml(drawingPath);
        Map<String, String> dgmRefs = links(drawingPath);
        Node spTree = dgmDrawing.child("spTree");
        if (spTree != Node.NONE) {
          // Diagram drawing coordinates may start at slide origin or local frame origin; check bounding box
          GroupTransform dgmXf = computeDiagramTransform(spTree, boxW, boxH, fontScale);
          shapes(
              spTree,
              dgmRefs,
              Node.NONE,
              Node.NONE,
              masterTxStyles,
              dgmXf,
              fontScale,
              false,
              1);
          return;
        }
      }
      // Fallback: render SmartArt text nodes from dataN.xml cleanly as structured cards
      if (dmPath != null && zip.getEntry(dmPath) != null) {
        Node dgmData = xml(dmPath);
        List<String> items = new ArrayList<>();
        for (Node pt : dgmData.find("ptLst").all("pt")) {
          String t = pt.find("t").flatText().trim();
          if (!t.isEmpty()) items.add(t);
        }
        if (!items.isEmpty()) {
          out("<div style='display:flex;flex-wrap:wrap;gap:10px;align-items:center;justify-content:center;height:100%;padding:8px;box-sizing:border-box'>");
          for (int i = 0; i < items.size(); i++) {
            String ac = colors.getOrDefault("accent" + ((i % 6) + 1), "#4F81BD");
            out(
                "<div style='background:"
                    + ac
                    + ";color:#fff;padding:10px 14px;border-radius:8px;font-size:14px;font-weight:600;max-width:45%'>"
                    + escape(items.get(i))
                    + "</div>");
          }
          out("</div>");
        }
      }
    }
  }

  private GroupTransform computeDiagramTransform(
      Node spTree, int boxW, int boxH, double slideScale) {
    double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
    double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
    for (Node s : unwrapChildren(spTree)) {
      Node xfrm = s.child("spPr").child("xfrm");
      if (xfrm == Node.NONE) continue;
      double x = xfrm.child("off").num("x", 0) * slideScale;
      double y = xfrm.child("off").num("y", 0) * slideScale;
      double w = xfrm.child("ext").num("cx", 0) * slideScale;
      double h = xfrm.child("ext").num("cy", 0) * slideScale;
      minX = Math.min(minX, x);
      minY = Math.min(minY, y);
      maxX = Math.max(maxX, x + w);
      maxY = Math.max(maxY, y + h);
    }
    if (minX == Double.MAX_VALUE || maxX <= minX || maxY <= minY) {
      return new GroupTransform(0, 0, slideScale, slideScale);
    }
    // If coordinates already fit inside [0..boxW, 0..boxH], use local origin; otherwise translate from slide origin
    if (minX >= -5 && maxX <= boxW * 1.1 && minY >= -5 && maxY <= boxH * 1.1) {
      return new GroupTransform(0, 0, slideScale, slideScale);
    }
    double fit = Math.min(1.0, Math.min(boxW / (maxX - minX), boxH / (maxY - minY)));
    return new GroupTransform(-minX * fit, -minY * fit, slideScale * fit, slideScale * fit);
  }

  private static Node masterStyleForType(Node txStyles, String phType, boolean isPlaceholder) {
    if (txStyles == Node.NONE) return Node.NONE;
    if (phType.equals("title") || phType.equals("ctrTitle")) return txStyles.child("titleStyle");
    if (isPlaceholder) return txStyles.child("bodyStyle");
    return txStyles.child("otherStyle");
  }

  private static Node cascadePPr(Node styleList, int level) {
    if (styleList == Node.NONE) return Node.NONE;
    Node hit = styleList.child("lvl" + (level + 1) + "pPr");
    return hit != Node.NONE ? hit : styleList.child("defPPr");
  }

  private void slideText(
      Node body,
      Node layoutLstStyle,
      Node masterPhLstStyle,
      Node masterTxStyle,
      String type,
      double scale,
      String fallbackInk)
      throws IOException {
    if (body == Node.NONE) return;
    boolean title = type.equals("title") || type.equals("ctrTitle");
    boolean centered = type.equals("ctrTitle") || type.equals("subTitle");
    Node props = body.child("bodyPr");
    Node shapeLstStyle = body.child("lstStyle");

    // PowerPoint normAutofit fontScale (e.g. 75000 = 75%) prevents overflowing text from clipping!
    double autoFit = props.child("normAutofit").num("fontScale", 100000) / 100000.0;
    autoFit = Math.max(0.45, Math.min(1.0, autoFit));

    String anchor = props.attr("anchor");
    String vertical =
        anchor.equals("ctr") || (anchor.isEmpty() && title)
            ? "center"
            : anchor.equals("b") ? "flex-end" : "flex-start";
    double padTop = props.num("tIns", 45720) * scale;
    double padBot = props.num("bIns", 45720) * scale;
    double padLeft = props.num("lIns", 91440) * scale;
    double padRight = props.num("rIns", 91440) * scale;

    out(
        "<div style='position:relative;z-index:1;display:flex;flex-direction:column;justify-content:"
            + vertical
            + ";box-sizing:border-box;height:100%;padding:"
            + padTop
            + "px "
            + padRight
            + "px "
            + padBot
            + "px "
            + padLeft
            + "px;color:"
            + fallbackInk
            + "'>");

    int autoNum = 0;
    for (Node p : body.all("p")) {
      Node pp = p.child("pPr");
      int lvl = Math.max(0, Math.min(8, pp.num("lvl", 0)));

      // 5-tier OOXML paragraph property cascade (from lowest to highest precedence)
      Node[] pCascade = {
        cascadePPr(masterTxStyle, lvl),
        cascadePPr(masterPhLstStyle, lvl),
        cascadePPr(layoutLstStyle, lvl),
        cascadePPr(shapeLstStyle, lvl),
        pp
      };

      int defSz = title ? 3600 : centered ? 2200 : (1800 - lvl * 200);
      int defBold = title ? 1 : 0;
      int defItalic = 0;
      String defAlign = centered ? "ctr" : "";
      String defColor = "";
      String defFont = title ? themeFonts.getOrDefault("major", "") : themeFonts.getOrDefault("minor", "");
      String bulletChar = "";
      boolean numberedBullet = false;
      int marL = 0;

      for (Node layerP : pCascade) {
        if (layerP == Node.NONE) continue;
        if (!layerP.attr("algn").isEmpty()) defAlign = layerP.attr("algn");
        if (!layerP.attr("marL").isEmpty()) marL = layerP.num("marL", marL);
        if (layerP.child("buNone") != Node.NONE) {
          bulletChar = "";
          numberedBullet = false;
        } else if (layerP.child("buChar") != Node.NONE) {
          bulletChar = layerP.child("buChar").attr("char");
          numberedBullet = false;
        } else if (layerP.child("buAutoNum") != Node.NONE) {
          numberedBullet = true;
          bulletChar = "";
        }
        Node dr = layerP.child("defRPr");
        if (dr != Node.NONE) {
          defSz = dr.num("sz", defSz);
          if (!dr.attr("b").isEmpty()) defBold = dr.num("b", defBold);
          if (!dr.attr("i").isEmpty()) defItalic = dr.num("i", defItalic);
          if (dr.child("solidFill") != Node.NONE)
            defColor = color(dr.child("solidFill"), defColor);
          String tf = dr.child("latin").attr("typeface");
          if (!tf.isEmpty()) defFont = OfficeVisuals.resolveFontFamily(tf, themeFonts);
        }
      }

      double lineHeight = 1.18;
      int lnPct = pp.child("lnSpc").child("spcPct").num("val", 0);
      if (lnPct > 40000 && lnPct < 300000) lineHeight = (lnPct / 100000.0) * 1.12;
      double spcBef = pp.child("spcBef").child("spcPts").num("val", 0) / 100.0 * 12700 * scale;
      double spcAft = pp.child("spcAft").child("spcPts").num("val", 250) / 100.0 * 12700 * scale;
      double leftMarginPx = Math.max(0, marL * scale);

      String paraText = p.content().trim();
      out(
          "<p style='text-align:"
              + align(defAlign)
              + ";line-height:"
              + String.format(Locale.US, "%.2f", lineHeight)
              + ";margin:"
              + spcBef
              + "px 0 "
              + spcAft
              + "px "
              + leftMarginPx
              + "px;font-size:"
              + (defSz * 127d * scale * autoFit)
              + "px"
              + (defColor.isEmpty() ? "" : ";color:" + defColor)
              + (defFont.isEmpty() ? "" : ";font-family:\"" + escape(defFont) + "\",sans-serif")
              + "'>");

      if (!paraText.isEmpty()) {
        if (numberedBullet) {
          autoNum++;
          out(autoNum + ". ");
        } else if (!bulletChar.isEmpty()) {
          out(escape(bulletChar) + " ");
        } else {
          autoNum = 0;
        }
      } else {
        out("&nbsp;");
      }

      for (Node r : p.children) {
        if (r.tag.equals("br")) {
          out("<br>");
          continue;
        }
        if (!r.tag.equals("r") && !r.tag.equals("fld")) continue;
        Node s = r.child("rPr");
        String runClr = s.child("solidFill") != Node.NONE ? color(s.child("solidFill"), "") : "";
        String runFont =
            OfficeVisuals.resolveFontFamily(s.child("latin").attr("typeface"), themeFonts);
        int runSz = s.num("sz", defSz);
        boolean b = s.num("b", defBold) == 1;
        boolean it = s.num("i", defItalic) == 1;
        boolean u = !s.attr("u").isEmpty() && !"none".equals(s.attr("u"));
        boolean strike = !s.attr("strike").isEmpty() && !"noStrike".equals(s.attr("strike"));
        out(
            "<span style='"
                + (runClr.isEmpty() ? "" : "color:" + runClr + ";")
                + (runFont.isEmpty() ? "" : "font-family:\"" + escape(runFont) + "\",sans-serif;")
                + "font-size:"
                + (runSz * 127d * scale * autoFit)
                + "px;font-weight:"
                + (b ? "bold" : "normal")
                + ";font-style:"
                + (it ? "italic" : "normal")
                + (u && strike
                    ? ";text-decoration:underline line-through"
                    : u ? ";text-decoration:underline" : strike ? ";text-decoration:line-through" : "")
                + "'>"
                + escape(r.child("t").text)
                + "</span>");
      }
      out("</p>");
    }
    out("</div>");
  }

  // ==================== OOXML Excel (.xlsx / .xlsm / .xltx) ====================

  static int column(String ref) {
    int col = 0;
    for (int i = 0; i < ref.length(); i++) {
      char c = ref.charAt(i);
      if (c < 'A' || c > 'Z') break;
      col = col * 26 + c - 'A' + 1;
      if (col > 16384) return 16385;
    }
    return col;
  }

  private static boolean isLightHex(String hex) {
    if (hex == null || !hex.startsWith("#") || hex.length() < 7) return true;
    try {
      int rgb = Integer.parseInt(hex.substring(1, 7), 16);
      int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
      return (0.299 * r + 0.587 * g + 0.114 * b) > 145;
    } catch (NumberFormatException e) {
      return true;
    }
  }

  private static boolean isDarkHex(String hex) {
    if (hex == null || !hex.startsWith("#") || hex.length() < 7) return false;
    try {
      int rgb = Integer.parseInt(hex.substring(1, 7), 16);
      int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
      return (0.299 * r + 0.587 * g + 0.114 * b) < 95;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  private String cellStyle(Node style) {
    Node font = styles.child("fonts").at(style.num("fontId", 0));
    Node fillNode = styles.child("fills").at(style.num("fillId", 0)).child("patternFill");
    String pattern = fillNode.attr("patternType");
    String bg = "";
    if (!pattern.isEmpty() && !"none".equals(pattern)) {
      // gray125 is Excel's built-in stipple slot (fillId=1); only render solid/tinted patterns
      if (!"gray125".equals(pattern)) {
        bg =
            OfficeVisuals.resolveExcelColor(
                fillNode.child("fgColor"), colors, excelIndexedColors, "");
        if (bg.isEmpty()) {
          bg =
              OfficeVisuals.resolveExcelColor(
                  fillNode.child("bgColor"), colors, excelIndexedColors, "");
        }
      }
    }

    String fg =
        OfficeVisuals.resolveExcelColor(font.child("color"), colors, excelIndexedColors, "");
    if (!bg.isEmpty() && !isLightHex(bg) && fg.isEmpty()) {
      fg = "#ffffff";
    }

    StringBuilder css = new StringBuilder();
    if (!bg.isEmpty()) css.append("background:").append(bg).append(';');
    if (!fg.isEmpty()) css.append("color:").append(fg).append(';');

    String fontName = font.child("name").val();
    if (!fontName.isEmpty()) {
      css.append("font-family:\"").append(escape(fontName.replace("\"", ""))).append("\",sans-serif;");
    }
    double fontSz = font.child("sz").dbl("val", 0);
    if (fontSz >= 6 && fontSz <= 96) {
      css.append("font-size:").append(fontSz).append("pt;");
    }
    if (enabled(font.child("b"))) css.append("font-weight:bold;");
    if (enabled(font.child("i"))) css.append("font-style:italic;");
    boolean u = enabled(font.child("u"));
    boolean strike = enabled(font.child("strike"));
    if (u && strike) css.append("text-decoration:underline line-through;");
    else if (u) css.append("text-decoration:underline;");
    else if (strike) css.append("text-decoration:line-through;");

    Node border = styles.child("borders").at(style.num("borderId", 0));
    if (border != Node.NONE) {
      String bt = OfficeVisuals.excelBorderCss(border.child("top"), colors, excelIndexedColors);
      String br = OfficeVisuals.excelBorderCss(border.child("right"), colors, excelIndexedColors);
      String bb = OfficeVisuals.excelBorderCss(border.child("bottom"), colors, excelIndexedColors);
      String bl = OfficeVisuals.excelBorderCss(border.child("left"), colors, excelIndexedColors);
      if (!bt.isEmpty()) css.append("border-top:").append(bt).append(';');
      if (!br.isEmpty()) css.append("border-right:").append(br).append(';');
      if (!bb.isEmpty()) css.append("border-bottom:").append(bb).append(';');
      if (!bl.isEmpty()) css.append("border-left:").append(bl).append(';');
    }

    Node al = style.child("alignment");
    String horizontal = al.attr("horizontal");
    if (!horizontal.isEmpty() && !"general".equals(horizontal)) {
      css.append("text-align:").append(align(horizontal)).append(';');
    }
    String vertical = al.attr("vertical");
    if ("top".equals(vertical)) css.append("vertical-align:top;");
    else if ("center".equals(vertical)) css.append("vertical-align:middle;");

    if ("1".equals(al.attr("wrapText")) || "true".equals(al.attr("wrapText"))) {
      css.append("white-space:pre-wrap;overflow-wrap:anywhere;");
    } else {
      css.append("white-space:pre;");
    }
    int indent = al.num("indent", 0);
    if (indent > 0 && indent <= 20) {
      css.append("padding-left:").append(6 + indent * 10).append("px;");
    }
    return css.toString();
  }

  private String cellValue(Node cell, Node style) {
    String value = cell.child("v").text;
    switch (cell.attr("t")) {
      case "inlineStr":
        return cell.child("is").content();
      case "s":
        try {
          int idx = Integer.parseInt(value.trim());
          return idx >= 0 && idx < shared.size() ? shared.get(idx) : value;
        } catch (NumberFormatException e) {
          return value;
        }
      case "b":
        return "1".equals(value) ? "TRUE" : "FALSE";
      case "str":
      case "e":
        return value;
    }
    if (value.isEmpty() && cell.child("f") != Node.NONE) return "=" + cell.child("f").text;
    int fmtId = style.num("numFmtId", 0);
    return OfficeVisuals.formatExcelNumber(value, fmtId, excelNumFmts.get(fmtId));
  }

  private void sheet(Node page, Map<String, String> sheetRefs) throws Exception {
    Node fmtPr = page.child("sheetFormatPr");
    double defColChars = fmtPr.dbl("defaultColWidth", 10.5);
    double defRowPt = fmtPr.dbl("defaultRowHeight", 15.75);
    int defRowPx = Math.max(18, (int) Math.round(defRowPt * 1.333));

    Map<Integer, Node> rows = new TreeMap<>();
    int lastNonEmpty = 0, totalRows = 0, columns = 1;
    for (Node row : page.child("sheetData").all("row")) {
      int rNum = row.num("r", totalRows + 1);
      totalRows = Math.max(totalRows, rNum);
      boolean hasContent = !row.attr("ht").isEmpty();
      int c = 0;
      for (Node cell : row.all("c")) {
        c = Math.max(c + 1, column(cell.attr("r")));
        if (!cell.child("v").text.isEmpty()
            || cell.child("is") != Node.NONE
            || cell.child("f") != Node.NONE
            || cell.num("s", 0) > 0) {
          hasContent = true;
          if (c <= 160) columns = Math.max(columns, c);
        }
      }
      if (hasContent && rNum <= 2500) {
        rows.put(rNum, row);
        lastNonEmpty = Math.max(lastNonEmpty, rNum);
      }
    }

    // Check drawing anchors so rows/columns covered by charts or floating images are always included!
    String drawingPath = null;
    Node drawingTag = page.child("drawing");
    if (drawingTag != Node.NONE) drawingPath = sheetRefs.get(drawingTag.attr("r:id"));
    if (drawingPath == null) drawingPath = sheetRefs.get("@drawing");
    Node drawingDoc = drawingPath == null ? Node.NONE : xml(drawingPath);
    Map<String, String> drawingRefs =
        drawingPath == null ? Collections.emptyMap() : links(drawingPath);
    if (drawingDoc != Node.NONE) {
      for (Node anchor : drawingDoc.children) {
        Node to = anchor.child("to");
        if (to != Node.NONE) {
          columns = Math.max(columns, Math.min(160, to.child("col").num("", 0) + parseTextInt(to.child("col").text, 0) + 2));
          lastNonEmpty = Math.max(lastNonEmpty, Math.min(2500, parseTextInt(to.child("row").text, 0) + 2));
        }
      }
    }

    int last = Math.min(2500, Math.max(1, lastNonEmpty));
    columns = Math.min(160, Math.max(1, columns));

    Map<String, String> spans = new HashMap<>();
    int covered = 0;
    for (Node range : page.child("mergeCells").children) {
      String[] pair = range.attr("ref").split(":");
      if (pair.length != 2) continue;
      int x = column(pair[0]), end = Math.min(160, column(pair[1]));
      int y, bottom;
      try {
        y = Integer.parseInt(pair[0].replaceAll("[A-Z]", ""));
        bottom = Math.min(2500, Integer.parseInt(pair[1].replaceAll("[A-Z]", "")));
      } catch (NumberFormatException e) {
        continue;
      }
      if (x <= 0 || end < x || y <= 0 || bottom < y) continue;
      if ((long) (end - x + 1) * (bottom - y + 1) > 4000) continue;
      columns = Math.max(columns, end);
      last = Math.max(last, bottom);
      for (int r = y; r <= bottom; r++)
        for (int c = x; c <= end; c++) {
          if (++covered > 50000) break;
          spans.put(LegacyOffice.colLabel(c) + r, "");
        }
      spans.put(pair[0], " colspan=" + (end - x + 1) + " rowspan=" + (bottom - y + 1));
    }

    int[] widths = new int[columns + 1];
    boolean[] hiddenCol = new boolean[columns + 1];
    int defColPx = (int) Math.min(400, Math.max(36, Math.round(defColChars * 7.5 + 6)));
    Arrays.fill(widths, defColPx);
    for (Node col : page.child("cols").all("col")) {
      boolean hid = "1".equals(col.attr("hidden")) || "true".equals(col.attr("hidden"));
      double rawW = col.dbl("width", defColChars);
      int size = hid ? 0 : (int) Math.min(560, Math.max(20, Math.round(rawW * 7.5 + 6)));
      for (int i = Math.max(1, col.num("min", 1));
          i <= Math.min(columns, col.num("max", columns));
          i++) {
        widths[i] = size;
        hiddenCol[i] = hid;
      }
    }

    // Cumulative pixel coordinates for floating images & charts (48px row header, 26px col header)
    int[] colLeftPx = new int[columns + 2];
    colLeftPx[1] = 48;
    for (int i = 1; i <= columns; i++) {
      colLeftPx[i + 1] = colLeftPx[i] + widths[i];
    }

    int[] rowTopPx = new int[last + 2];
    rowTopPx[1] = 26;

    out("<div class='sheet-canvas'><table class='sheet'><colgroup><col style='width:48px'>");
    for (int i = 1; i <= columns; i++) {
      if (!hiddenCol[i]) out("<col style='width:" + widths[i] + "px'>");
    }
    out("</colgroup><thead><tr><th></th>");
    for (int i = 1; i <= columns; i++) {
      if (!hiddenCol[i]) out("<th>" + LegacyOffice.colLabel(i) + "</th>");
    }
    out("</tr></thead><tbody>");

    int cellBudget = 140000;
    int renderedRows = last;
    for (int r = 1; r <= last; r++) {
      if ((cellBudget -= columns) < 0) {
        renderedRows = r - 1;
        break;
      }
      Node row = rows.getOrDefault(r, Node.NONE);
      boolean hidRow = "1".equals(row.attr("hidden")) || "true".equals(row.attr("hidden"));
      double htPt = row.dbl("ht", defRowPt);
      int rowPx = hidRow ? 0 : Math.max(16, (int) Math.round(htPt * 1.333));
      rowTopPx[r + 1] = rowTopPx[r] + rowPx;
      if (hidRow) continue;

      Map<Integer, Node> cells = new HashMap<>();
      int previous = 0;
      for (Node cell : row.all("c")) {
        previous = Math.max(previous + 1, column(cell.attr("r")));
        cells.put(previous, cell);
      }
      out("<tr style='height:" + rowPx + "px'><th>" + r + "</th>");
      for (int c = 1; c <= columns; c++) {
        if (hiddenCol[c]) continue;
        String key = LegacyOffice.colLabel(c) + r;
        String span = spans.get(key);
        if ("".equals(span)) continue;
        Node cell = cells.get(c);
        String tag = "<td" + (span == null ? "" : span);
        if (cell == null) {
          out(tag + "></td>");
          continue;
        }
        Node style = styles.child("cellXfs").at(cell.num("s", 0));
        boolean numeric = cell.attr("t").isEmpty() || cell.attr("t").equals("n");
        String css = cellStyle(style);
        out(
            tag
                + (numeric && !css.contains("text-align:") ? " class='num'" : "")
                + (css.isEmpty() ? ">" : " style='" + css + "'>")
                + escape(cellValue(cell, style))
                + "</td>");
      }
      out("</tr>");
    }
    for (int r = renderedRows + 1; r <= last; r++) {
      rowTopPx[r + 1] = rowTopPx[r] + defRowPx;
    }
    out("</tbody></table>");

    // Overlay Excel worksheet drawings (images, charts, callout shapes)
    if (drawingDoc != Node.NONE) {
      renderSheetDrawings(drawingDoc, drawingRefs, colLeftPx, rowTopPx, columns, last);
    }
    out("</div>");

    if (totalRows > renderedRows) {
      out(
          "<div class='sheet-note'>Showing first "
              + renderedRows
              + " of "
              + totalRows
              + " rows</div>");
    }
  }

  private void renderSheetDrawings(
      Node drawingDoc,
      Map<String, String> drawingRefs,
      int[] colLeftPx,
      int[] rowTopPx,
      int maxCol,
      int maxRow)
      throws Exception {
    for (Node anchor : unwrapChildren(drawingDoc)) {
      int x1, y1, wPx, hPx;
      if (anchor.tag.equals("twoCellAnchor") || anchor.tag.equals("oneCellAnchor")) {
        Node from = anchor.child("from");
        int fc = Math.max(0, Math.min(maxCol, parseTextInt(from.child("col").text, 0))) + 1;
        int fr = Math.max(0, Math.min(maxRow, parseTextInt(from.child("row").text, 0))) + 1;
        int fcOff = parseTextInt(from.child("colOff").text, 0) / 9525;
        int frOff = parseTextInt(from.child("rowOff").text, 0) / 9525;
        x1 = colLeftPx[Math.min(fc, colLeftPx.length - 1)] + fcOff;
        y1 = rowTopPx[Math.min(fr, rowTopPx.length - 1)] + frOff;

        if (anchor.tag.equals("twoCellAnchor") && anchor.child("to") != Node.NONE) {
          Node to = anchor.child("to");
          int tc = Math.max(0, Math.min(maxCol, parseTextInt(to.child("col").text, fc))) + 1;
          int tr = Math.max(0, Math.min(maxRow, parseTextInt(to.child("row").text, fr))) + 1;
          int tcOff = parseTextInt(to.child("colOff").text, 0) / 9525;
          int trOff = parseTextInt(to.child("rowOff").text, 0) / 9525;
          int x2 = colLeftPx[Math.min(tc, colLeftPx.length - 1)] + tcOff;
          int y2 = rowTopPx[Math.min(tr, rowTopPx.length - 1)] + trOff;
          wPx = Math.max(32, x2 - x1);
          hPx = Math.max(24, y2 - y1);
        } else {
          Node ext = anchor.child("ext");
          wPx = Math.max(48, ext.num("cx", 3000000) / 9525);
          hPx = Math.max(32, ext.num("cy", 2000000) / 9525);
        }
      } else if (anchor.tag.equals("absoluteAnchor")) {
        x1 = 48 + anchor.child("pos").num("x", 0) / 9525;
        y1 = 26 + anchor.child("pos").num("y", 0) / 9525;
        wPx = Math.max(48, anchor.child("ext").num("cx", 3000000) / 9525);
        hPx = Math.max(32, anchor.child("ext").num("cy", 2000000) / 9525);
      } else {
        continue;
      }

      out(
          "<div style='position:absolute;z-index:2;left:"
              + x1
              + "px;top:"
              + y1
              + "px;width:"
              + wPx
              + "px;height:"
              + hPx
              + "px;box-sizing:border-box'>");
      Node pic = anchor.child("pic");
      Node gf = anchor.child("graphicFrame");
      Node sp = anchor.child("sp");
      if (pic != Node.NONE) {
        imageWithCrop(
            drawingRefs.get(selectBlipEmbed(pic)),
            "width:100%;height:100%;object-fit:contain",
            pic.child("blipFill"));
      } else if (gf != Node.NONE) {
        Node chartRef = gf.find("chart");
        if (chartRef != Node.NONE) {
          Node chartDoc = xml(drawingRefs.get(chartRef.attr("r:id")));
          out(OfficeVisuals.renderChartSvg(chartDoc, colors, wPx, hPx));
        }
      } else if (sp != Node.NONE) {
        String fill = color(sp.child("spPr").child("solidFill"), "#ffffff");
        String txt = sp.child("txBody").flatText().trim();
        if (!txt.isEmpty()) {
          out(
              "<div style='width:100%;height:100%;background:"
                  + fill
                  + ";border:1px solid #cbc8d6;border-radius:6px;padding:6px 8px;box-sizing:border-box;font-size:12px;overflow:hidden'>"
                  + escape(txt)
                  + "</div>");
        }
      }
      out("</div>");
    }
  }

  private static int parseTextInt(String s, int fallback) {
    if (s == null || s.trim().isEmpty()) return fallback;
    try {
      return Integer.parseInt(s.trim());
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  @Override
  public void close() throws IOException {
    if (zip != null) zip.close();
  }
}
