package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.util.Base64;
import android.util.Xml;
import java.io.*;
import java.nio.file.Paths;
import java.util.*;
import java.util.zip.*;
import org.xmlpull.v1.XmlPullParser;

/** Read-only OOXML layout. Only generated markup and decoded local raster images reach WebView. */
final class OfficeLayout implements Closeable {
  static boolean supports(File file) {
    return Disk.ext(file).matches("docx|xlsx|pptx");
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
      return attrs.getOrDefault(key, "");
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
  }

  final List<String> titles = new ArrayList<>();
  private final List<String> parts = new ArrayList<>();
  private final Map<String, String> colors = new HashMap<>();
  private final List<String> shared = new ArrayList<>();
  private final Map<String, Node> wordStyles = new HashMap<>();
  private final File copy;
  private final ZipFile zip;
  private Node styles = Node.NONE;
  private int width = 9144000, height = 6858000;
  private int nodes, imageBytes;

  float slideAspect() {
    return parts.get(0).startsWith("ppt/") ? (float) width / height : 0;
  }

  private final StringBuilder html = new StringBuilder();

  OfficeLayout(File cache, InputStream input) throws Exception {
    copy = File.createTempFile("office-", ".zip", cache);
    try {
      try (OutputStream out = new FileOutputStream(copy)) {
        Disk.pump(input, out, 128L << 20);
      }
      zip = new ZipFile(copy);
    } finally {
      copy.delete();
    }
    try {
      if (zip.getEntry("word/document.xml") != null) {
        add("Document", "word/document.xml");
        for (Node n : xml("word/styles.xml").all("style")) wordStyles.put(n.attr("styleId"), n);
      } else {
        boolean slides = zip.getEntry("ppt/presentation.xml") != null;
        String root = slides ? "ppt/presentation.xml" : "xl/workbook.xml";
        Node book = xml(root);
        Map<String, String> links = links(root);
        if (slides) {
          width = Math.max(1, book.child("sldSz").num("cx", width));
          height = Math.max(1, book.child("sldSz").num("cy", height));
          for (Node n : book.child("sldIdLst").all("sldId"))
            add("Slide " + (parts.size() + 1), links.get(n.attr("r:id")));
        } else {
          styles = xml("xl/styles.xml");
          for (Node n : xml("xl/sharedStrings.xml").all("si")) shared.add(n.content());
          for (Node n : book.child("sheets").all("sheet"))
            if (!n.attr("state").endsWith("idden")) add(n.attr("name"), links.get(n.attr("r:id")));
        }
      }
      Disk.check(!parts.isEmpty(), "No readable pages");
    } catch (Exception | OutOfMemoryError e) {
      zip.close();
      throw e;
    }
  }

  private void add(String title, String part) throws IOException {
    Disk.check(
        part != null && zip.getEntry(part) != null && parts.size() < 1000,
        "Unsupported document structure");
    titles.add(title);
    parts.add(part);
  }

  private Node xml(String path) throws Exception {
    ZipEntry entry = zip.getEntry(path);
    if (entry == null) return Node.NONE;
    Disk.check(entry.getSize() >= 0 && entry.getSize() <= 8 * 1024 * 1024, "Part too large");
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
              ++nodes <= 120000 && stack.size() < 80 && p.getAttributeCount() < 128,
              "Complex document");
          Node n = new Node(p.getName());
          for (int i = 0; i < p.getAttributeCount(); i++) {
            String key = p.getAttributeName(i);
            if (key.equals("id") && p.getAttributeNamespace(i).endsWith("/relationships"))
              key = "r:id";
            n.attrs.put(key, p.getAttributeValue(i));
          }
          stack.peek().children.add(n);
          stack.push(n);
        } else if (p.getEventType() == XmlPullParser.END_TAG) stack.pop();
        else if (p.getEventType() == XmlPullParser.TEXT) stack.peek().text = p.getText();
      }
      return root.at(0);
    }
  }

  private Map<String, String> links(String part) throws Exception {
    int i = part.lastIndexOf('/') + 1;
    String dir = part.substring(0, i);
    Map<String, String> links = new HashMap<>();
    for (Node n : xml(dir + "_rels/" + part.substring(i) + ".rels").children) {
      if (n.attr("TargetMode").equals("External")) continue;
      String target = n.attr("Target");
      String path =
          Paths.get(target.startsWith("/") ? target.substring(1) : dir + target)
              .normalize()
              .toString();
      links.put(n.attr("Id"), path);
      links.put("@" + n.attr("Type").substring(n.attr("Type").lastIndexOf('/') + 1), path);
    }
    return links;
  }

  private void out(String value) throws IOException {
    Disk.check(html.length() + value.length() <= 12 * 1024 * 1024, "Layout too large");
    html.append(value);
  }

  private static String escape(String value) {
    return android.text.TextUtils.htmlEncode(value);
  }

  private static String hex(String value, String fallback) {
    return value.matches("(?i)([0-9a-f]{2})?[0-9a-f]{6}")
        ? "#" + value.substring(value.length() - 6)
        : fallback;
  }

  private String color(Node fill, String fallback) {
    String scheme = fill.child("schemeClr").val();
    return hex(fill.child("srgbClr").val(), colors.getOrDefault(scheme, fallback));
  }

  String render(int index) throws Exception {
    nodes = 0;
    imageBytes = 0;
    html.setLength(0);
    String path = parts.get(index);
    Node page = xml(path);
    Map<String, String> refs = links(path);
    boolean slide = page.tag.equals("sld"), word = page.tag.equals("document");
    out(
        "<!doctype html><meta charset=utf-8><meta http-equiv='Content-Security-Policy'"
            + " content=\"default-src 'none'; style-src 'unsafe-inline'; img-src data:\"><meta"
            + " name=viewport content='width="
            + (slide ? 960 : word ? 680 : 450)
            + ",maximum-scale=6'><style>body{margin:0;font:16px"
            + " sans-serif;color:#18181b;background:white;overflow-wrap:anywhere}p{margin:0;white-space:pre-wrap}table{border-collapse:collapse;table-layout:fixed}td,th{border:1px"
            + " solid"
            + " #dddce4;padding:5px}th{background:#efedf6;color:#494553;font-weight:500}img{max-width:100%}</style>");
    if (slide) slide(page, refs);
    else if (word) {
      out("<main style='padding:48px 54px;font:19px/1.4 serif'>");
      blocks(page.child("body"), refs);
      out("</main>");
    } else sheet(page);
    return html.toString();
  }

  private void image(String path, String style) throws IOException {
    ZipEntry entry = path == null ? null : zip.getEntry(path);
    if (entry == null
        || entry.getSize() < 0
        || entry.getSize() > 12 * 1024 * 1024
        || imageBytes >= 6 * 1024 * 1024) return;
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
        bitmap.compress(alpha ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 90, bytes);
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
        return "right";
      case "both":
        return "justify";
      default:
        return "left";
    }
  }

  private void blocks(Node parent, Map<String, String> refs) throws IOException {
    for (Node n : parent.children) {
      if (n.tag.equals("tbl")) {
        out("<table style='width:100%'>");
        for (Node row : n.all("tr")) {
          out("<tr>");
          for (Node cell : row.all("tc")) {
            Node props = cell.child("tcPr");
            out(
                "<td colspan='"
                    + Math.min(128, Math.max(1, props.child("gridSpan").num("val", 1)))
                    + "' style='background:"
                    + hex(props.child("shd").attr("fill"), "transparent")
                    + "'>");
            blocks(cell, refs);
            out("</td>");
          }
          out("</tr>");
        }
        out("</table>");
      } else if (n.tag.equals("p")) {
        Node p = n.child("pPr");
        String id = p.child("pStyle").val();
        Node defaults = wordStyles.getOrDefault(id, Node.NONE).child("rPr");
        boolean heading = id.matches("(?i)title|heading.*");
        int size = defaults.child("sz").num("val", heading ? 36 : 24);
        out(
            "<p style='margin:0 0 10px;text-align:"
                + align(p.child("jc").val())
                + ";font-size:"
                + size / 2.0
                + "pt;color:"
                + hex(defaults.child("color").val(), "inherit")
                + ";font-weight:"
                + (heading || enabled(defaults.child("b")) ? "bold" : "normal")
                + "'>");
        if (p.child("numPr") != Node.NONE) out("• ");
        for (Node run : n.children) wordRun(run, refs);
        out("</p>");
      }
    }
  }

  private void wordRun(Node run, Map<String, String> refs) throws IOException {
    if (run.tag.equals("hyperlink")) {
      for (Node r : run.children) wordRun(r, refs);
      return;
    }
    if (!run.tag.equals("r")) return;
    Node props = run.child("rPr");
    int size = props.child("sz").num("val", 0);
    out(
        "<span style='color:"
            + hex(props.child("color").val(), "inherit")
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
          out("<br>");
          break;
        case "tab":
          out("&#9;");
          break;
        case "drawing":
          image(
              refs.get(n.find("blip").attr("embed")),
              "width:" + n.find("extent").num("cx", 4000000) / 9525 + "px");
          break;
      }
    }
    out("</span>");
  }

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
    colors.put("bg1", colors.getOrDefault("lt1", "#ffffff"));
    double scale = 960d / width;
    String background = "white";
    for (Node layer : new Node[] {master, layout, page})
      background = color(layer.child("cSld").child("bg").find("solidFill"), background);
    out(
        "<main style='position:relative;width:960px;height:"
            + height * scale
            + "px;background:"
            + background
            + ";overflow:hidden'>");
    if (!page.attr("showMasterSp").equals("0"))
      shapes(master, masterRefs, Node.NONE, Node.NONE, scale, true);
    shapes(layout, layoutRefs, Node.NONE, Node.NONE, scale, true);
    shapes(page, refs, layout, master, scale, false);
    out("</main>");
  }

  private Node placeholder(Node layer, Node ph) {
    if (ph == Node.NONE) return Node.NONE;
    for (Node sp : layer.child("cSld").child("spTree").all("sp")) {
      Node other = sp.find("ph");
      if (other != Node.NONE
          && (ph.num("idx", 0) == other.num("idx", 0)
              || !ph.attr("type").isEmpty() && ph.attr("type").equals(other.attr("type"))))
        return sp;
    }
    return Node.NONE;
  }

  private void shapes(
      Node layer,
      Map<String, String> refs,
      Node layout,
      Node master,
      double scale,
      boolean decoration)
      throws IOException {
    Node bg = layer.child("cSld").child("bg").find("blip");
    if (bg != Node.NONE)
      image(refs.get(bg.attr("embed")), "position:absolute;width:100%;height:100%");
    int fallback = 0;
    for (Node sp : layer.child("cSld").child("spTree").children) {
      if (!sp.tag.matches("sp|pic|graphicFrame|cxnSp")) continue;
      Node ph = sp.find("ph");
      if (decoration && ph != Node.NONE) continue;
      Node template = placeholder(layout, ph);
      Node transform = sp.find("xfrm");
      if (transform == Node.NONE) transform = template.find("xfrm");
      if (transform == Node.NONE) transform = placeholder(master, template.find("ph")).find("xfrm");
      Node off = transform.child("off"), ext = transform.child("ext");
      double x = off.num("x", width / 20) * scale, y = off.num("y", height / 12) * scale;
      if (transform == Node.NONE) y += fallback++ * 84;
      double w = ext.num("cx", width * 9 / 10) * scale, h = ext.num("cy", height / 5) * scale;
      Node props = sp.child("spPr");
      String fill = color(props.child("solidFill"), "transparent");
      if (props.child("noFill") == Node.NONE && fill.equals("transparent"))
        fill = color(sp.child("style").child("fillRef"), fill);
      String geometry = props.child("prstGeom").attr("prst");
      String radius =
          geometry.equals("ellipse") ? "50%" : geometry.equals("roundRect") ? "12px" : "0";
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
              + ";border-radius:"
              + radius
              + ";transform:rotate("
              + transform.num("rot", 0) / 60000d
              + "deg)'>");
      if (sp.tag.equals("pic"))
        image(refs.get(sp.find("blip").attr("embed")), "width:100%;height:100%");
      else if (sp.tag.equals("graphicFrame")) {
        out("<table style='width:100%;height:100%'>");
        for (Node row : sp.find("tbl").all("tr")) {
          out("<tr>");
          for (Node cell : row.all("tc")) {
            out(
                "<td style='background:"
                    + color(cell.child("tcPr").child("solidFill"), "transparent")
                    + "'>");
            slideText(cell.child("txBody"), "", scale, "black");
            out("</td>");
          }
          out("</tr>");
        }
        out("</table>");
      } else {
        String type = ph.attr("type");
        if (type.isEmpty()) type = template.find("ph").attr("type");
        slideText(
            sp.child("txBody"),
            type,
            scale,
            color(sp.child("style").child("fontRef"), colors.get("tx1")));
      }
      out("</div>");
    }
  }

  private void slideText(Node body, String type, double scale, String ink) throws IOException {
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
      int size = def.num("sz", title ? 4000 : centered ? 2400 : 1800);
      out(
          "<p style='text-align:"
              + (centered && pp.attr("algn").isEmpty() ? "center" : align(pp.attr("algn")))
              + ";line-height:1.12;font-size:"
              + size * 127d * scale
              + "px'>");
      out(escape(pp.child("buChar").attr("char")));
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
                + (s.num("b", def.num("b", 0)) == 1 ? "bold" : "normal")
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

  private String label(int col) {
    String result = "";
    while (col > 0) {
      col--;
      result = (char) ('A' + col % 26) + result;
      col /= 26;
    }
    return result;
  }

  private String cellStyle(Node style) {
    Node font = styles.child("fonts").at(style.num("fontId", 0));
    Node fill = styles.child("fills").at(style.num("fillId", 0)).find("fgColor");
    String horizontal = style.child("alignment").attr("horizontal");
    return "background:"
        + hex(fill.attr("rgb"), "white")
        + ";color:"
        + hex(font.child("color").attr("rgb"), "inherit")
        + ";font-weight:"
        + (enabled(font.child("b")) ? "bold" : "normal")
        + ";font-style:"
        + (enabled(font.child("i")) ? "italic" : "normal")
        + ";"
        + (horizontal.isEmpty() ? "" : "text-align:" + align(horizontal) + ";");
  }

  private String cellValue(Node cell, Node style) {
    String value = cell.child("v").text;
    switch (cell.attr("t")) {
      case "inlineStr":
        return cell.child("is").content();
      case "s":
        return shared.get(Integer.parseInt(value));
      case "b":
        return "1".equals(value) ? "TRUE" : "FALSE";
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

  private void sheet(Node page) throws IOException {
    Map<Integer, Node> rows = new TreeMap<>();
    int last = 0, columns = 1;
    for (Node row : page.child("sheetData").all("row")) {
      last = row.num("r", last + 1);
      rows.put(last, row);
      int c = 0;
      for (Node cell : row.all("c")) {
        c = Math.max(c + 1, column(cell.attr("r")));
        columns = Math.max(columns, c);
      }
    }
    Map<String, String> spans = new HashMap<>();
    int covered = 0;
    for (Node range : page.child("mergeCells").children) {
      String[] pair = range.attr("ref").split(":");
      if (pair.length != 2) continue;
      int x = column(pair[0]), end = column(pair[1]);
      int y = Integer.parseInt(pair[0].replaceAll("[A-Z]", "")),
          bottom = Integer.parseInt(pair[1].replaceAll("[A-Z]", ""));
      Disk.check(x > 0 && end <= 512 && y > 0 && bottom <= 50000, "Merge too large");
      columns = Math.max(columns, end);
      last = Math.max(last, bottom);
      for (int r = y; r <= bottom; r++)
        for (int c = x; c <= end; c++) {
          Disk.check(++covered <= 50000, "Too many merged cells");
          spans.put(label(c) + r, "");
        }
      spans.put(pair[0], " colspan=" + (end - x + 1) + " rowspan=" + (bottom - y + 1));
    }
    Disk.check(
        columns <= 512 && last <= 50000 && (long) columns * last <= 50000, "Sheet too large");
    int[] widths = new int[columns + 1];
    Arrays.fill(widths, 105);
    for (Node col : page.child("cols").all("col")) {
      int size =
          (int)
              Math.min(
                  600,
                  Math.max(
                      28,
                      Double.parseDouble(col.attr("width").isEmpty() ? "13" : col.attr("width"))
                          * 8));
      for (int i = Math.max(1, col.num("min", 1));
          i <= Math.min(columns, col.num("max", columns));
          i++) widths[i] = size;
    }
    int total = 50;
    for (int i = 1; i <= columns; i++) total += widths[i];
    out(
        "<style>table{font:15px sans-serif}th{position:sticky;left:0}thead"
            + " th{top:0;z-index:2}td{white-space:pre-wrap}</style><table style='width:"
            + total
            + "px'><col width=50>");
    for (int i = 1; i <= columns; i++) out("<col width=" + widths[i] + ">");
    out("<thead><tr><th></th>");
    for (int i = 1; i <= columns; i++) out("<th>" + label(i) + "</th>");
    out("</tr></thead>");
    for (int r = 1; r <= last; r++) {
      Node row = rows.getOrDefault(r, Node.NONE);
      Map<Integer, Node> cells = new HashMap<>();
      int previous = 0;
      for (Node cell : row.all("c")) {
        previous = Math.max(previous + 1, column(cell.attr("r")));
        cells.put(previous, cell);
      }
      out("<tr><th>" + r + "</th>");
      for (int c = 1; c <= columns; c++) {
        String span = spans.get(label(c) + r);
        if ("".equals(span)) continue;
        Node cell = cells.get(c);
        String tag = "<td" + (span == null ? "" : span);
        if (cell == null) {
          out(tag + "></td>");
          continue;
        }
        Node style = styles.child("cellXfs").at(cell.num("s", 0));
        String numeric = cell.attr("t").matches("n|") ? "text-align:right;" : "";
        out(
            tag
                + " style='"
                + numeric
                + cellStyle(style)
                + "'>"
                + escape(cellValue(cell, style))
                + "</td>");
      }
      out("</tr>");
    }
    out("</table>");
  }

  public void close() throws IOException {
    zip.close();
  }
}
