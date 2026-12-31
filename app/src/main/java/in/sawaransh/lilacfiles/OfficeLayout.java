package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Xml;
import java.io.*;
import java.nio.file.Paths;
import java.util.*;
import java.util.zip.*;
import org.xmlpull.v1.XmlPullParser;

/**
 * Unified read-only visual layout engine for OOXML (.docx/.xlsx/.pptx + macro/template variants),
 * OpenDocument (.odt/.ods/.odp), Legacy Office OLE2 (.doc/.xls/.ppt), RTF, and CSV/TSV.
 * Only generated markup and decoded local raster images reach WebView.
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
        styles = xml("xl/styles.xml");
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
        width = 10080000; // 28cm 16:9 default when layout omitted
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
      double factor = 360000; // cm -> EMU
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
      // Trailing thousands of empty repeated rows in ODS should not inflate the sheet!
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
    ZipEntry entry = zip.getEntry(path);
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
              ++nodes <= 180000 && stack.size() < 96 && p.getAttributeCount() < 128,
              "Complex document");
          Node n = new Node(stripNs(p.getName()));
          for (int i = 0; i < p.getAttributeCount(); i++) {
            String key = stripNs(p.getAttributeName(i));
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
    Disk.check(html.length() + value.length() <= 14 * 1024 * 1024, "Layout too large");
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
    return value != null && value.matches("(?i)([0-9a-f]{2})?[0-9a-f]{6}")
        ? "#" + value.substring(value.length() - 6)
        : fallback;
  }

  private String color(Node fill, String fallback) {
    if (fill == Node.NONE) return fallback;
    String scheme = fill.child("schemeClr").val();
    return hex(fill.child("srgbClr").val(), colors.getOrDefault(scheme, fallback));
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
    String hdrBg = dark ? "#2a2536" : "#efedf6";
    String hdrFg = dark ? "#d8d1e6" : "#494553";
    String accent = dark ? "#d5bced" : "#70538f";

    String viewport;
    if (k == LegacyOffice.KIND_SLIDE) {
      float aspect = Math.max(0.35f, Math.min(3.5f, stageAspect <= 0 ? 0.55f : stageAspect));
      int slideH = Math.max(360, (int) Math.round(960d * height / Math.max(1, width)));
      int vpWidth = Math.max(1000, Math.round((slideH + 40) * aspect));
      viewport = "width=" + vpWidth + ", minimum-scale=0.35, maximum-scale=6.0, user-scalable=yes";
    } else if (k == LegacyOffice.KIND_SHEET) {
      viewport =
          "width=device-width, initial-scale=1.0, minimum-scale=0.2, maximum-scale=6.0, user-scalable=yes";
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
            + (k == LegacyOffice.KIND_SHEET ? cardBg : stageBg)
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
            + "main.slide-card{position:relative;overflow:hidden;border-radius:10px;box-shadow:0 10px 30px rgba(0,0,0,.28);flex:0 0 auto;font-family:system-ui,sans-serif}"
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
            + "table.sheet{border-collapse:separate;border-spacing:0;width:max-content;min-width:100%;font:13.5px/1.35 system-ui,-apple-system,sans-serif;background:"
            + cardBg
            + ";color:"
            + ink
            + "}"
            + "table.sheet td,table.sheet th{border-right:1px solid "
            + gridBorder
            + ";border-bottom:1px solid "
            + gridBorder
            + ";padding:6px 10px;box-sizing:border-box;white-space:pre-wrap;max-width:420px;overflow-wrap:anywhere}"
            + "table.sheet thead th{position:sticky;top:0;z-index:2;background:"
            + hdrBg
            + ";color:"
            + hdrFg
            + ";font-weight:600;text-align:center;padding:7px 10px}"
            + "table.sheet tbody th{position:sticky;left:0;z-index:1;background:"
            + hdrBg
            + ";color:"
            + hdrFg
            + ";font-weight:500;text-align:center;min-width:44px}"
            + "table.sheet thead th:first-child{left:0;z-index:3}"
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
      sheet(page, dark);
    }
    out("</body></html>");
    return html.toString();
  }

  private void image(String path, String style) throws IOException {
    if (zip == null || path == null || path.isEmpty()) return;
    ZipEntry entry = zip.getEntry(path);
    if (entry == null && path.startsWith("/")) entry = zip.getEntry(path.substring(1));
    if (entry == null
        || entry.getSize() < 0
        || entry.getSize() > 14 * 1024 * 1024
        || imageBytes >= 8 * 1024 * 1024) return;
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
    while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 1600)
      options.inSampleSize *= 2;
    try (InputStream in = zip.getInputStream(entry)) {
      Bitmap bitmap = BitmapFactory.decodeStream(in, null, options);
      if (bitmap == null) return;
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
        return "center";
      case "r":
      case "right":
      case "end":
        return "right";
      case "both":
      case "justify":
        return "justify";
      default:
        return "left";
    }
  }

  // ==================== OOXML Word (.docx / .docm / .dotx) ====================

  private void blocks(Node parent, Map<String, String> refs, boolean dark) throws IOException {
    for (Node n : parent.children) {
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
    if (run.tag.equals("hyperlink")) {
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
          String embed = n.find("blip").attr("embed");
          if (embed.isEmpty()) embed = n.find("imagedata").attr("r:id");
          image(
              refs.get(embed),
              "max-width:100%;width:" + n.find("extent").num("cx", 4000000) / 9525 + "px");
          break;
        }
      }
    }
    out("</span>");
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
    colors.clear();
    for (Node n :
        xml(masterRefs.getOrDefault("@theme", "ppt/theme/theme1.xml")).find("clrScheme").children)
      colors.put(n.tag, hex(n.at(0).val(), hex(n.at(0).attr("lastClr"), "#222222")));
    colors.put("tx1", colors.getOrDefault("dk1", "#161616"));
    colors.put("tx2", colors.getOrDefault("dk2", "#333333"));
    colors.put("bg1", colors.getOrDefault("lt1", "#ffffff"));
    colors.put("bg2", colors.getOrDefault("lt2", "#f4f4f6"));

    double scale = 960d / width;
    String background = colors.getOrDefault("bg1", "#ffffff");
    for (Node layer : new Node[] {master, layout, page}) {
      Node bg = layer.child("cSld").child("bg");
      background = color(bg.find("solidFill"), background);
      Node gradStop = bg.find("gradFill").find("gs");
      if (gradStop != Node.NONE) background = color(gradStop, background);
    }

    out(
        "<div class='slide-stage'><main class='slide-card' style='width:960px;height:"
            + height * scale
            + "px;background:"
            + background
            + ";color:"
            + colors.getOrDefault("tx1", "#161616")
            + "'>");
    GroupTransform rootXf = new GroupTransform(0, 0, scale, scale);
    if (!page.attr("showMasterSp").equals("0"))
      shapes(master.child("cSld"), masterRefs, Node.NONE, Node.NONE, rootXf, scale, true, 0);
    if (!page.attr("showMasterSp").equals("0"))
      shapes(layout.child("cSld"), layoutRefs, Node.NONE, Node.NONE, rootXf, scale, true, 0);
    shapes(page.child("cSld"), refs, layout, master, rootXf, scale, false, 0);
    out("</main></div>");
  }

  private Node placeholder(Node layer, Node ph) {
    if (ph == Node.NONE || layer == Node.NONE) return Node.NONE;
    for (Node sp : layer.child("cSld").child("spTree").all("sp")) {
      Node other = sp.find("ph");
      if (other != Node.NONE
          && (ph.num("idx", -1) >= 0 && ph.num("idx", -1) == other.num("idx", -2)
              || !ph.attr("type").isEmpty() && ph.attr("type").equals(other.attr("type"))))
        return sp;
    }
    return Node.NONE;
  }

  private void shapes(
      Node container,
      Map<String, String> refs,
      Node layout,
      Node master,
      GroupTransform xf,
      double fontScale,
      boolean decoration,
      int depth)
      throws IOException {
    if (container == Node.NONE || depth > 8) return;
    if (depth == 0) {
      Node bg = container.child("bg").find("blip");
      if (bg != Node.NONE)
        image(
            refs.get(bg.attr("embed")),
            "position:absolute;left:0;top:0;width:100%;height:100%;object-fit:cover");
    }
    Node tree = container.tag.equals("grpSp") ? container : container.child("spTree");
    int fallback = 0;
    for (Node sp : tree.children) {
      if (sp.tag.equals("grpSp")) {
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
        shapes(sp, refs, layout, master, childXf, fontScale, decoration, depth + 1);
        continue;
      }
      if (!sp.tag.matches("sp|pic|graphicFrame|cxnSp")) continue;
      Node ph = sp.find("ph");
      if (decoration && ph != Node.NONE) continue;
      Node template = placeholder(layout, ph);
      Node masterTemplate =
          placeholder(master, template != Node.NONE ? template.find("ph") : ph);
      Node transform = sp.child("spPr").child("xfrm");
      if (transform == Node.NONE) transform = sp.child("xfrm");
      if (transform == Node.NONE) transform = template.find("xfrm");
      if (transform == Node.NONE) transform = masterTemplate.find("xfrm");

      Node off = transform.child("off"), ext = transform.child("ext");
      double x = xf.x(off.num("x", width / 20));
      double y = xf.y(off.num("y", height / 12));
      if (transform == Node.NONE) y += fallback++ * 84;
      double w = xf.w(ext.num("cx", width * 9 / 10));
      double h = xf.h(ext.num("cy", height / 5));

      Node props = sp.child("spPr");
      String fill = color(props.child("solidFill"), "transparent");
      if (fill.equals("transparent") && props.child("gradFill") != Node.NONE)
        fill = color(props.child("gradFill").find("gs"), fill);
      if (props.child("noFill") == Node.NONE && fill.equals("transparent"))
        fill = color(sp.child("style").child("fillRef"), fill);

      Node ln = props.child("ln");
      String border = "";
      if (ln != Node.NONE && ln.child("noFill") == Node.NONE) {
        String stroke = color(ln.child("solidFill"), "");
        if (!stroke.isEmpty()) {
          double bw = Math.max(1, ln.num("w", 12700) * fontScale);
          border = "border:" + bw + "px solid " + stroke + ";";
        }
      }

      String geometry = props.child("prstGeom").attr("prst");
      String radius =
          geometry.equals("ellipse")
              ? "50%"
              : geometry.startsWith("round") ? "12px" : "0";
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
              + ";"
              + border
              + "border-radius:"
              + radius
              + ";transform:rotate("
              + transform.num("rot", 0) / 60000d
              + "deg)'>");
      if (sp.tag.equals("pic")) {
        image(
            refs.get(sp.find("blip").attr("embed")),
            "width:100%;height:100%;object-fit:contain");
      } else if (sp.tag.equals("graphicFrame")) {
        Node tbl = sp.find("tbl");
        if (tbl != Node.NONE) {
          out("<table style='width:100%;height:100%;border-collapse:collapse'>");
          for (Node row : tbl.all("tr")) {
            out("<tr>");
            for (Node cell : row.all("tc")) {
              String cFill = color(cell.child("tcPr").child("solidFill"), "transparent");
              out("<td style='border:1px solid #d4d4d8;padding:4px 6px;background:" + cFill + "'>");
              slideText(
                  cell.child("txBody"),
                  "",
                  fontScale,
                  colors.getOrDefault("tx1", "#161616"));
              out("</td>");
            }
            out("</tr>");
          }
          out("</table>");
        }
      } else {
        String type = ph.attr("type");
        if (type.isEmpty()) type = template.find("ph").attr("type");
        String defaultInk =
            color(sp.child("style").child("fontRef"), colors.getOrDefault("tx1", "#161616"));
        if (!fill.equals("transparent") && !isLightHex(fill) && isDarkHex(defaultInk)) {
          defaultInk = "#ffffff";
        }
        slideText(sp.child("txBody"), type, fontScale, defaultInk);
      }
      out("</div>");
    }
  }

  private void slideText(Node body, String type, double scale, String ink) throws IOException {
    if (body == Node.NONE) return;
    boolean title = type.equals("title") || type.equals("ctrTitle");
    boolean centered = type.equals("ctrTitle") || type.equals("subTitle");
    Node props = body.child("bodyPr");
    String anchor = props.attr("anchor");
    String vertical =
        anchor.equals("ctr") || title ? "center" : anchor.equals("b") ? "flex-end" : "flex-start";
    out(
        "<div style='display:flex;flex-direction:column;justify-content:"
            + vertical
            + ";box-sizing:border-box;height:100%;padding:"
            + props.num("tIns", 45720) * scale
            + "px "
            + props.num("lIns", 91440) * scale
            + "px;color:"
            + ink
            + "'>");
    for (Node p : body.all("p")) {
      Node pp = p.child("pPr"), def = pp.child("defRPr");
      int size = def.num("sz", title ? 3600 : centered ? 2200 : 1800);
      out(
          "<p style='text-align:"
              + (centered && pp.attr("algn").isEmpty() ? "center" : align(pp.attr("algn")))
              + ";line-height:1.18;margin:0 0 4px;font-size:"
              + size * 127d * scale
              + "px'>");
      String bullet = pp.child("buChar").attr("char");
      if (!bullet.isEmpty()) out(escape(bullet) + " ");
      for (Node r : p.children) {
        if (r.tag.equals("br")) out("<br>");
        if (!r.tag.equals("r") && !r.tag.equals("fld")) continue;
        Node s = r.child("rPr");
        out(
            "<span style='color:"
                + color(s.child("solidFill"), color(def.child("solidFill"), "inherit"))
                + ";font-size:"
                + s.num("sz", size) * 127d * scale
                + "px;font-weight:"
                + (s.num("b", def.num("b", title ? 1 : 0)) == 1 ? "bold" : "normal")
                + ";font-style:"
                + (s.num("i", 0) == 1 ? "italic" : "normal")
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
    if (hex == null || !hex.startsWith("#") || hex.length() != 7) return false;
    try {
      int rgb = Integer.parseInt(hex.substring(1), 16);
      int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
      return (0.299 * r + 0.587 * g + 0.114 * b) > 150;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  private static boolean isDarkHex(String hex) {
    if (hex == null || !hex.startsWith("#") || hex.length() != 7) return false;
    try {
      int rgb = Integer.parseInt(hex.substring(1), 16);
      int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
      return (0.299 * r + 0.587 * g + 0.114 * b) < 90;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  private String cellStyle(Node style, boolean dark) {
    Node font = styles.child("fonts").at(style.num("fontId", 0));
    Node fillNode = styles.child("fills").at(style.num("fillId", 0));
    String pattern = fillNode.child("patternFill").attr("patternType");
    String bg =
        "none".equals(pattern) || pattern.isEmpty()
            ? ""
            : hex(fillNode.find("fgColor").attr("rgb"), "");
    String fg = hex(font.child("color").attr("rgb"), "");
    if (dark && bg.isEmpty() && isDarkHex(fg)) fg = "";
    if (!bg.isEmpty() && isLightHex(bg) && fg.isEmpty()) fg = "#18181b";
    String horizontal = style.child("alignment").attr("horizontal");
    StringBuilder css = new StringBuilder();
    if (!bg.isEmpty()) css.append("background:").append(bg).append(';');
    if (!fg.isEmpty()) css.append("color:").append(fg).append(';');
    if (enabled(font.child("b"))) css.append("font-weight:bold;");
    if (enabled(font.child("i"))) css.append("font-style:italic;");
    if (!horizontal.isEmpty()) css.append("text-align:").append(align(horizontal)).append(';');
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
    try {
      int format = style.num("numFmtId", 0);
      if (format == 9 || format == 10)
        return String.format(
            Locale.US, format == 9 ? "%.0f%%" : "%.2f%%", Double.parseDouble(value) * 100);
      if (format >= 14 && format <= 17)
        return java.time.LocalDate.of(1899, 12, 30)
            .plusDays((long) Double.parseDouble(value))
            .toString();
      if (format == 2 || format == 4)
        return String.format(Locale.US, format == 2 ? "%.2f" : "%,.2f", Double.parseDouble(value));
    } catch (RuntimeException ignored) {
    }
    return value;
  }

  private void sheet(Node page, boolean dark) throws IOException {
    Map<Integer, Node> rows = new TreeMap<>();
    int lastNonEmpty = 0, totalRows = 0, columns = 1;
    for (Node row : page.child("sheetData").all("row")) {
      int rNum = row.num("r", totalRows + 1);
      totalRows = Math.max(totalRows, rNum);
      boolean hasData = false;
      int c = 0;
      for (Node cell : row.all("c")) {
        c = Math.max(c + 1, column(cell.attr("r")));
        if (!cell.child("v").text.isEmpty()
            || cell.child("is") != Node.NONE
            || cell.child("f") != Node.NONE) {
          hasData = true;
          if (c <= 128) columns = Math.max(columns, c);
        }
      }
      if (hasData && rNum <= 2500) {
        rows.put(rNum, row);
        lastNonEmpty = Math.max(lastNonEmpty, rNum);
      }
    }
    int last = Math.min(2500, Math.max(1, lastNonEmpty));
    columns = Math.min(128, Math.max(1, columns));

    Map<String, String> spans = new HashMap<>();
    int covered = 0;
    for (Node range : page.child("mergeCells").children) {
      String[] pair = range.attr("ref").split(":");
      if (pair.length != 2) continue;
      int x = column(pair[0]), end = Math.min(128, column(pair[1]));
      int y, bottom;
      try {
        y = Integer.parseInt(pair[0].replaceAll("[A-Z]", ""));
        bottom = Math.min(2500, Integer.parseInt(pair[1].replaceAll("[A-Z]", "")));
      } catch (NumberFormatException e) {
        continue;
      }
      if (x <= 0 || end < x || y <= 0 || bottom < y) continue;
      if ((long) (end - x + 1) * (bottom - y + 1) > 2500) continue;
      columns = Math.max(columns, end);
      last = Math.max(last, bottom);
      for (int r = y; r <= bottom; r++)
        for (int c = x; c <= end; c++) {
          if (++covered > 40000) break;
          spans.put(LegacyOffice.colLabel(c) + r, "");
        }
      spans.put(pair[0], " colspan=" + (end - x + 1) + " rowspan=" + (bottom - y + 1));
    }

    int[] widths = new int[columns + 1];
    Arrays.fill(widths, 112);
    for (Node col : page.child("cols").all("col")) {
      double rawW = 14;
      try {
        if (!col.attr("width").isEmpty()) rawW = Double.parseDouble(col.attr("width"));
      } catch (NumberFormatException ignored) {
      }
      int size = (int) Math.min(440, Math.max(40, rawW * 8));
      for (int i = Math.max(1, col.num("min", 1));
          i <= Math.min(columns, col.num("max", columns));
          i++) widths[i] = size;
    }

    out("<table class='sheet'><colgroup><col style='width:48px'>");
    for (int i = 1; i <= columns; i++) out("<col style='width:" + widths[i] + "px'>");
    out("</colgroup><thead><tr><th></th>");
    for (int i = 1; i <= columns; i++) out("<th>" + LegacyOffice.colLabel(i) + "</th>");
    out("</tr></thead><tbody>");

    int cellBudget = 120000;
    int renderedRows = last;
    for (int r = 1; r <= last; r++) {
      if ((cellBudget -= columns) < 0) {
        renderedRows = r - 1;
        break;
      }
      Node row = rows.getOrDefault(r, Node.NONE);
      Map<Integer, Node> cells = new HashMap<>();
      int previous = 0;
      for (Node cell : row.all("c")) {
        previous = Math.max(previous + 1, column(cell.attr("r")));
        cells.put(previous, cell);
      }
      out("<tr><th>" + r + "</th>");
      for (int c = 1; c <= columns; c++) {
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
        String css = cellStyle(style, dark);
        out(
            tag
                + (numeric && !css.contains("text-align:") ? " class='num'" : "")
                + (css.isEmpty() ? ">" : " style='" + css + "'>")
                + escape(cellValue(cell, style))
                + "</td>");
      }
      out("</tr>");
    }
    out("</tbody></table>");
    if (totalRows > renderedRows) {
      out(
          "<div class='sheet-note'>Showing first "
              + renderedRows
              + " of "
              + totalRows
              + " rows</div>");
    }
  }

  @Override
  public void close() throws IOException {
    if (zip != null) zip.close();
  }
}
