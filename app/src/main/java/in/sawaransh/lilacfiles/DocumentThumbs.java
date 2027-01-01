package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.text.TextPaint;
import android.util.Size;
import android.util.Xml;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.xmlpull.v1.XmlPullParser;

/**
 * Fast, bounded, zero-dependency thumbnail generator for PDFs, Office documents,
 * OpenDocument files, EPUB/CBZ covers, SVG/SVGZ vectors, CSV/TSV sheets, and text/code files.
 */
final class DocumentThumbs {
  private static final Set<String> CODE_EXTS =
      new HashSet<>(
          Arrays.asList(
              "json", "jsonc", "xml", "html", "htm", "xhtml", "css", "scss", "sass", "less",
              "js", "jsx", "mjs", "cjs", "ts", "tsx", "kt", "kts", "java", "py", "pyw",
              "c", "h", "cpp", "cc", "cxx", "hpp", "cs", "rs", "go", "rb", "php", "swift",
              "dart", "lua", "sql", "sh", "bash", "zsh", "yaml", "yml", "toml", "ini",
              "gradle", "properties", "conf", "cfg"));

  static boolean supports(File f) {
    if (f == null) return false;
    String ext = Disk.ext(f);
    if (ext.matches("pdf|epub|cbz|svg|svgz")) return true;
    if (ext.matches(OfficeLayout.EXT_REGEX)) return true;
    return DocumentActivity.textFile(f);
  }

  static Bitmap render(File file, Size target) {
    if (file == null || !file.isFile() || file.length() <= 0) return null;
    int tw = Math.max(96, Math.min(512, target.getWidth()));
    int th = Math.max(96, Math.min(512, target.getHeight()));
    String ext = Disk.ext(file);
    try {
      if (ext.equals("pdf")) return renderPdfFirstPage(file, tw, th);
      if (ext.matches("svg|svgz")) return renderSvgThumb(file, ext.equals("svgz"), tw, th);
      if (ext.matches("epub|cbz")) return renderZipCover(file, ext.equals("cbz"), tw, th);
      if (ext.matches("csv|tsv")) return renderDelimitedThumb(file, ext.equals("tsv") ? '\t' : ',', tw, th);
      if (ext.matches("xlsx|xlsm|xltx|xltm|ods|ots|xls|xlt")) return renderSpreadsheetThumb(file, ext, tw, th);
      if (ext.matches("pptx|pptm|ppsx|ppsm|potx|potm|odp|otp|ppt|pps|pot"))
        return renderPresentationThumb(file, ext, tw, th);
      if (ext.matches("docx|docm|dotx|dotm|odt|ott|doc|dot|rtf"))
        return renderWordOrRtfThumb(file, ext, tw, th);
      if (DocumentActivity.textFile(file)) return renderTextOrCodeThumb(file, ext, tw, th);
    } catch (Throwable ignored) {
      // Unreadable, encrypted, or malformed documents cleanly fall back to their type icon.
    }
    return null;
  }

  // ==================== 1. PDF First-Page Top-Cropped Thumbnail ====================

  private static Bitmap renderPdfFirstPage(File file, int tw, int th) throws IOException {
    try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer pdf = new PdfRenderer(fd)) {
      if (pdf.getPageCount() <= 0) return null;
      try (PdfRenderer.Page page = pdf.openPage(0)) {
        int pw = Math.max(1, page.getWidth());
        int ph = Math.max(1, page.getHeight());
        // Scale to cover target width (or height if wider), keeping top of page 1 visible!
        float scale = Math.max(tw / (float) pw, th / (float) ph);
        scale = Math.min(scale, 1024f / Math.max(pw, ph));
        int rw = Math.max(1, Math.round(pw * scale));
        int rh = Math.max(1, Math.round(ph * scale));
        Bitmap full = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888);
        full.eraseColor(Color.WHITE);
        page.render(full, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        int cw = Math.min(rw, tw);
        int ch = Math.min(rh, th);
        if (cw == rw && ch == rh) return full;
        int x = Math.max(0, (rw - cw) / 2);
        Bitmap cropped = Bitmap.createBitmap(full, x, 0, cw, ch);
        if (cropped != full) full.recycle();
        return cropped;
      }
    } catch (SecurityException locked) {
      return null;
    }
  }

  // ==================== 2. EPUB & CBZ Cover Thumbnail ====================

  private static Bitmap renderZipCover(File file, boolean cbz, int tw, int th) throws IOException {
    if (file.length() > 256L * 1024 * 1024) return null;
    try (ZipFile zip = new ZipFile(file)) {
      ZipEntry best = null;
      List<ZipEntry> images = new ArrayList<>();
      Enumeration<? extends ZipEntry> en = zip.entries();
      int scanned = 0;
      while (en.hasMoreElements() && scanned++ < 400) {
        ZipEntry e = en.nextElement();
        if (e.isDirectory() || e.getSize() > 16L * 1024 * 1024) continue;
        String lower = e.getName().toLowerCase(Locale.ROOT);
        if (!lower.matches(".*\\.(jpg|jpeg|png|webp)$")) continue;
        if (!cbz && (lower.contains("cover") || lower.contains("thumb"))) {
          best = e;
          break;
        }
        images.add(e);
      }
      if (best == null && !images.isEmpty()) {
        images.sort(Comparator.comparing(ZipEntry::getName, String.CASE_INSENSITIVE_ORDER));
        best = images.get(0);
      }
      if (best == null) return null;
      return decodeZipImage(zip, best, tw, th, true);
    }
  }

  private static Bitmap decodeZipImage(
      ZipFile zip, ZipEntry entry, int tw, int th, boolean topAlign) throws IOException {
    if (entry == null || entry.getSize() > 16L * 1024 * 1024) return null;
    byte[] bytes;
    try (InputStream in = zip.getInputStream(entry)) {
      bytes = readUpTo(in, 16 * 1024 * 1024);
    }
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
    if (o.outWidth <= 0 || o.outHeight <= 0) return null;
    o.inSampleSize = 1;
    while (o.outWidth / o.inSampleSize > tw * 2 && o.outHeight / o.inSampleSize > th * 2)
      o.inSampleSize *= 2;
    o.inJustDecodeBounds = false;
    Bitmap raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
    if (raw == null) return null;
    return cropCover(raw, tw, th, topAlign);
  }

  private static Bitmap cropCover(Bitmap src, int tw, int th, boolean topAlign) {
    int sw = src.getWidth(), sh = src.getHeight();
    float scale = Math.max(tw / (float) sw, th / (float) sh);
    Bitmap out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
    out.eraseColor(Color.WHITE);
    Canvas c = new Canvas(out);
    float dw = sw * scale, dh = sh * scale;
    float dx = (tw - dw) / 2f;
    float dy = topAlign ? 0f : (th - dh) / 2f;
    c.drawBitmap(src, null, new RectF(dx, dy, dx + dw, dy + dh), new Paint(Paint.FILTER_BITMAP_FLAG));
    src.recycle();
    return out;
  }

  // ==================== 3. Office / ODF / Text / Code Card Renderers ====================

  private static Bitmap checkPackageThumb(ZipFile zip, int tw, int th) throws IOException {
    for (String p :
        new String[] {
          "docProps/thumbnail.jpeg",
          "docProps/thumbnail.jpg",
          "docProps/thumbnail.png",
          "Thumbnails/thumbnail.png"
        }) {
      ZipEntry e = zip.getEntry(p);
      if (e != null) {
        Bitmap b = decodeZipImage(zip, e, tw, th, true);
        if (b != null) return b;
      }
    }
    return null;
  }

  private static Bitmap renderPresentationThumb(File file, String ext, int tw, int th) throws Exception {
    if (file.length() > 96L * 1024 * 1024) return null;
    List<String> lines = new ArrayList<>();
    if (ext.matches("ppt|pps|pot")) {
      try (InputStream in = new FileInputStream(file)) {
        List<LegacyOffice.Page> pages = LegacyOffice.parse(in, ext, false);
        if (!pages.isEmpty()) extractPlainLinesFromHtml(pages.get(0).bodyHtml, lines, 5);
      }
    } else {
      try (ZipFile zip = new ZipFile(file)) {
        Bitmap pkg = checkPackageThumb(zip, tw, th);
        if (pkg != null) return pkg;
        // Check first slide XML for text or image
        ZipEntry slide = zip.getEntry("ppt/slides/slide1.xml");
        if (slide == null) slide = zip.getEntry("content.xml");
        if (slide != null) extractXmlTextSnippets(zip.getInputStream(slide), lines, 5);
        // If slide has no text, check first media image
        if (lines.isEmpty()) {
          Enumeration<? extends ZipEntry> en = zip.entries();
          while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            String n = e.getName().toLowerCase(Locale.ROOT);
            if ((n.startsWith("ppt/media/") || n.startsWith("pictures/"))
                && n.matches(".*\\.(png|jpg|jpeg|webp)$")) {
              Bitmap media = decodeZipImage(zip, e, tw, th, false);
              if (media != null) return media;
            }
          }
        }
      }
    }
    if (lines.isEmpty()) return null;
    return drawSlideCard(lines, tw, th);
  }

  private static Bitmap renderSpreadsheetThumb(File file, String ext, int tw, int th) throws Exception {
    if (file.length() > 64L * 1024 * 1024) return null;
    String[][] cells = new String[6][4];
    if (ext.matches("xls|xlt")) {
      try (InputStream in = new FileInputStream(file)) {
        List<LegacyOffice.Page> pages = LegacyOffice.parse(in, ext, false);
        if (pages.isEmpty()) return null;
        extractTableCellsFromHtml(pages.get(0).bodyHtml, cells);
      }
    } else {
      try (ZipFile zip = new ZipFile(file)) {
        Bitmap pkg = checkPackageThumb(zip, tw, th);
        if (pkg != null) return pkg;
        if (zip.getEntry("xl/workbook.xml") != null) {
          List<String> sst = new ArrayList<>();
          ZipEntry se = zip.getEntry("xl/sharedStrings.xml");
          if (se != null) readFirstSharedStrings(zip.getInputStream(se), sst, 96);
          ZipEntry ws = zip.getEntry("xl/worksheets/sheet1.xml");
          if (ws == null) {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
              ZipEntry e = en.nextElement();
              if (e.getName().startsWith("xl/worksheets/sheet") && e.getName().endsWith(".xml")) {
                ws = e;
                break;
              }
            }
          }
          if (ws == null) return null;
          readFirstXlsxCells(zip.getInputStream(ws), sst, cells);
        } else if (zip.getEntry("content.xml") != null) {
          List<String> lines = new ArrayList<>();
          extractXmlTextSnippets(zip.getInputStream(zip.getEntry("content.xml")), lines, 20);
          int k = 0;
          for (int r = 0; r < 6 && k < lines.size(); r++)
            for (int c = 0; c < 3 && k < lines.size(); c++) cells[r][c] = lines.get(k++);
        }
      }
    }
    boolean any = false;
    for (String[] row : cells) for (String v : row) if (v != null && !v.isEmpty()) any = true;
    return any ? drawSheetCard(cells, tw, th) : null;
  }

  private static Bitmap renderDelimitedThumb(File file, char fallbackDelim, int tw, int th)
      throws IOException {
    byte[] head = readHead(file, 8192);
    if (head.length == 0 || hasNullByte(head)) return null;
    String text = new String(head, StandardCharsets.UTF_8);
    if (text.startsWith("\uFEFF")) text = text.substring(1);
    String[] lines = text.replace("\r\n", "\n").split("\n", 8);
    char delim = fallbackDelim;
    if (fallbackDelim == ',' && lines.length > 0) {
      if (countChar(lines[0], '\t') > countChar(lines[0], ',')) delim = '\t';
      else if (countChar(lines[0], ';') > countChar(lines[0], ',')) delim = ';';
    }
    String[][] cells = new String[6][4];
    boolean any = false;
    for (int r = 0; r < Math.min(6, lines.length); r++) {
      String line = lines[r].trim();
      if (line.isEmpty()) continue;
      List<String> row = splitCsvRow(line, delim, 4);
      for (int c = 0; c < Math.min(4, row.size()); c++) {
        String v = row.get(c).trim();
        if (!v.isEmpty()) {
          cells[r][c] = v;
          any = true;
        }
      }
    }
    return any ? drawSheetCard(cells, tw, th) : null;
  }

  private static Bitmap renderWordOrRtfThumb(File file, String ext, int tw, int th) throws Exception {
    if (file.length() > 64L * 1024 * 1024) return null;
    List<String> lines = new ArrayList<>();
    if (ext.matches("doc|dot|rtf")) {
      try (InputStream in = new FileInputStream(file)) {
        List<LegacyOffice.Page> pages = LegacyOffice.parse(in, ext, false);
        if (!pages.isEmpty()) extractPlainLinesFromHtml(pages.get(0).bodyHtml, lines, 10);
      }
    } else {
      try (ZipFile zip = new ZipFile(file)) {
        Bitmap pkg = checkPackageThumb(zip, tw, th);
        if (pkg != null) return pkg;
        ZipEntry doc = zip.getEntry("word/document.xml");
        if (doc == null) doc = zip.getEntry("content.xml");
        if (doc != null) extractXmlTextSnippets(zip.getInputStream(doc), lines, 10);
      }
    }
    if (lines.isEmpty()) return null;
    return drawDocCard(lines, false, 0xFF3E6AE1, tw, th);
  }

  private static Bitmap renderTextOrCodeThumb(File file, String ext, int tw, int th) throws IOException {
    byte[] head = readHead(file, 6144);
    if (head.length == 0 || hasNullByte(head)) return null;
    String raw = new String(head, StandardCharsets.UTF_8);
    if (raw.startsWith("\uFEFF")) raw = raw.substring(1);
    List<String> lines = new ArrayList<>();
    for (String line : raw.replace("\r\n", "\n").replace('\r', '\n').split("\n", 28)) {
      String cleaned = line.replace("\t", "  ");
      if (!cleaned.trim().isEmpty()) {
        lines.add(cleaned);
        if (lines.size() >= 12) break;
      }
    }
    if (lines.isEmpty()) return null;
    boolean code =
        CODE_EXTS.contains(ext)
            || file.getName().toLowerCase(Locale.ROOT).matches("makefile|dockerfile|gradlew|\\..*");
    return drawDocCard(lines, code, 0xFF7B5EA7, tw, th);
  }

  // ==================== 4. Lightweight Pure-Java SVG Thumbnail Renderer ====================

  private static Bitmap renderSvgThumb(File file, boolean gz, int tw, int th) throws Exception {
    if (file.length() > 8L * 1024 * 1024) return null;
    XmlPullParser p = Xml.newPullParser();
    p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
    try (InputStream raw = new FileInputStream(file);
        InputStream in = gz ? new GZIPInputStream(raw) : raw) {
      p.setInput(in, null);
      Bitmap bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
      Canvas canvas = new Canvas(bmp);
      canvas.drawColor(0xFFF6F4FB);
      Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
      float vbX = 0, vbY = 0, vbW = 0, vbH = 0;
      boolean scaled = false;
      int drawn = 0;
      int defaultFill = 0xFF2B2638;

      while (p.next() != XmlPullParser.END_DOCUMENT && drawn < 400) {
        if (p.getEventType() != XmlPullParser.START_TAG) continue;
        String tag = stripNs(p.getName());
        if (tag.equals("svg") && !scaled) {
          String vb = attr(p, "viewBox");
          if (vb != null) {
            String[] parts = vb.trim().split("[\\s,]+");
            if (parts.length == 4) {
              vbX = parseFloat(parts[0], 0);
              vbY = parseFloat(parts[1], 0);
              vbW = parseFloat(parts[2], 0);
              vbH = parseFloat(parts[3], 0);
            }
          }
          if (vbW <= 0 || vbH <= 0) {
            vbW = parseSvgLen(attr(p, "width"), 100);
            vbH = parseSvgLen(attr(p, "height"), 100);
          }
          float pad = Math.min(tw, th) * 0.1f;
          float s = Math.min((tw - pad * 2) / Math.max(1f, vbW), (th - pad * 2) / Math.max(1f, vbH));
          float dx = (tw - vbW * s) / 2f - vbX * s;
          float dy = (th - vbH * s) / 2f - vbY * s;
          canvas.translate(dx, dy);
          canvas.scale(s, s);
          String rootFill = attr(p, "fill");
          if (rootFill != null && !"none".equals(rootFill)) {
            Integer c = parseSvgColor(rootFill);
            if (c != null) defaultFill = c;
          }
          scaled = true;
          continue;
        }
        if (!scaled) continue;

        Path shape = null;
        switch (tag) {
          case "path": {
            String d = attr(p, "d");
            if (d != null && d.length() <= 65536) shape = parseSvgPath(d);
            break;
          }
          case "rect": {
            float x = parseSvgLen(attr(p, "x"), 0);
            float y = parseSvgLen(attr(p, "y"), 0);
            float w = parseSvgLen(attr(p, "width"), 0);
            float h = parseSvgLen(attr(p, "height"), 0);
            float rx = parseSvgLen(attr(p, "rx"), 0);
            if (w > 0 && h > 0) {
              shape = new Path();
              shape.addRoundRect(new RectF(x, y, x + w, y + h), rx, rx, Path.Direction.CW);
            }
            break;
          }
          case "circle": {
            float cx = parseSvgLen(attr(p, "cx"), 0);
            float cy = parseSvgLen(attr(p, "cy"), 0);
            float r = parseSvgLen(attr(p, "r"), 0);
            if (r > 0) {
              shape = new Path();
              shape.addCircle(cx, cy, r, Path.Direction.CW);
            }
            break;
          }
          case "ellipse": {
            float cx = parseSvgLen(attr(p, "cx"), 0);
            float cy = parseSvgLen(attr(p, "cy"), 0);
            float rx = parseSvgLen(attr(p, "rx"), 0);
            float ry = parseSvgLen(attr(p, "ry"), 0);
            if (rx > 0 && ry > 0) {
              shape = new Path();
              shape.addOval(new RectF(cx - rx, cy - ry, cx + rx, cy + ry), Path.Direction.CW);
            }
            break;
          }
          case "line": {
            shape = new Path();
            shape.moveTo(parseSvgLen(attr(p, "x1"), 0), parseSvgLen(attr(p, "y1"), 0));
            shape.lineTo(parseSvgLen(attr(p, "x2"), 0), parseSvgLen(attr(p, "y2"), 0));
            break;
          }
          case "polygon":
          case "polyline": {
            String pts = attr(p, "points");
            if (pts != null) shape = parseSvgPoints(pts, tag.equals("polygon"));
            break;
          }
        }
        if (shape == null) continue;

        String style = attr(p, "style");
        String fillStr = styleProp(style, "fill", attr(p, "fill"));
        String strokeStr = styleProp(style, "stroke", attr(p, "stroke"));
        float sw = parseSvgLen(styleProp(style, "stroke-width", attr(p, "stroke-width")), 1.5f);

        if (!"none".equalsIgnoreCase(fillStr) && !tag.equals("line")) {
          Integer fc = fillStr == null ? defaultFill : parseSvgColor(fillStr);
          if (fc != null) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fc);
            canvas.drawPath(shape, paint);
            drawn++;
          }
        }
        if (strokeStr != null && !"none".equalsIgnoreCase(strokeStr)) {
          Integer sc = parseSvgColor(strokeStr);
          if (sc != null) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(0.6f, sw));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(sc);
            canvas.drawPath(shape, paint);
            drawn++;
          }
        }
      }
      if (drawn == 0) {
        bmp.recycle();
        return null;
      }
      return bmp;
    }
  }

  // ==================== Miniature Canvas Card Painters ====================

  private static Bitmap drawDocCard(List<String> lines, boolean code, int accentColor, int tw, int th) {
    Bitmap bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(bmp);
    c.drawColor(code ? 0xFF1D1A27 : 0xFFFCFBFF);

    Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    bar.setColor(code ? 0xFF9F86C0 : accentColor);
    if (code) {
      c.drawRect(0, 0, Math.max(4, tw * 0.045f), th, bar);
    } else {
      c.drawRect(0, 0, tw, Math.max(5, th * 0.07f), bar);
    }

    TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    tp.setTypeface(code ? Typeface.MONOSPACE : Typeface.SANS_SERIF);
    float padX = tw * (code ? 0.09f : 0.08f);
    float y = th * (code ? 0.16f : 0.21f);
    float baseSize = Math.max(8.5f, Math.min(14f, tw * 0.072f));
    float lineStep = baseSize * 1.38f;
    int[] codePalette = {0xFFD5BCED, 0xFF9CDCFE, 0xFFCE9178, 0xFFB5CEA8, 0xFFDCDCAA};

    for (int i = 0; i < lines.size() && y < th - baseSize * 0.4f; i++) {
      String line = lines.get(i);
      if (line.length() > 44) line = line.substring(0, 44);
      if (code) {
        String trim = line.trim();
        tp.setTextSize(baseSize * 0.92f);
        tp.setColor(
            trim.startsWith("//") || trim.startsWith("#")
                ? 0xFF7C778E
                : codePalette[i % codePalette.length]);
      } else if (i == 0 && line.length() < 36) {
        tp.setTextSize(baseSize * 1.12f);
        tp.setFakeBoldText(true);
        tp.setColor(0xFF1E1B26);
      } else {
        tp.setTextSize(baseSize);
        tp.setFakeBoldText(false);
        tp.setColor(0xFF454052);
      }
      c.drawText(line, padX, y, tp);
      y += lineStep * (i == 0 && !code ? 1.15f : 1f);
    }
    return bmp;
  }

  private static Bitmap drawSheetCard(String[][] cells, int tw, int th) {
    Bitmap bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(bmp);
    c.drawColor(0xFFFFFFFF);

    int rows = 5, cols = 3;
    float topBar = Math.max(6f, th * 0.14f);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setColor(0xFF1F7A4C);
    c.drawRect(0, 0, tw, topBar, p);

    float cellW = tw / (float) cols;
    float cellH = (th - topBar) / rows;
    p.setColor(0xFFEAF4EE);
    c.drawRect(0, topBar, tw, topBar + cellH, p);

    p.setColor(0xFFD9DEE3);
    p.setStrokeWidth(Math.max(1f, tw * 0.008f));
    for (int r = 1; r <= rows; r++) {
      float y = topBar + r * cellH;
      c.drawLine(0, y, tw, y, p);
    }
    for (int col = 1; col < cols; col++) {
      float x = col * cellW;
      c.drawLine(x, topBar, x, th, p);
    }

    TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    tp.setTextSize(Math.max(7.5f, Math.min(12f, cellH * 0.52f)));
    for (int r = 0; r < rows && r < cells.length; r++) {
      tp.setFakeBoldText(r == 0);
      tp.setColor(r == 0 ? 0xFF174E32 : 0xFF282630);
      for (int col = 0; col < cols && col < cells[r].length; col++) {
        String val = cells[r][col];
        if (val == null || val.isEmpty()) continue;
        if (val.length() > 9) val = val.substring(0, 8) + "…";
        float x = col * cellW + 4f;
        float y = topBar + r * cellH + cellH * 0.68f;
        c.save();
        c.clipRect(col * cellW + 2f, topBar + r * cellH, (col + 1) * cellW - 2f, topBar + (r + 1) * cellH);
        c.drawText(val, x, y, tp);
        c.restore();
      }
    }
    return bmp;
  }

  private static Bitmap drawSlideCard(List<String> lines, int tw, int th) {
    Bitmap bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(bmp);
    c.drawColor(0xFFFFFBF8);

    Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
    accent.setColor(0xFFD95D39);
    c.drawRect(0, 0, tw, Math.max(6f, th * 0.09f), accent);

    accent.setColor(0x1AD95D39);
    c.drawCircle(tw * 0.88f, th * 0.82f, tw * 0.22f, accent);

    TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    float padX = tw * 0.09f;
    float titleSize = Math.max(10f, Math.min(16f, tw * 0.092f));
    tp.setTextSize(titleSize);
    tp.setFakeBoldText(true);
    tp.setColor(0xFF221D29);

    String title = lines.get(0);
    if (title.length() > 26) title = title.substring(0, 25) + "…";
    float y = th * 0.34f;
    c.drawText(title, padX, y, tp);

    tp.setFakeBoldText(false);
    tp.setTextSize(titleSize * 0.74f);
    tp.setColor(0xFF5A5466);
    y += titleSize * 1.35f;
    for (int i = 1; i < Math.min(4, lines.size()) && y < th - 6f; i++) {
      String b = "• " + lines.get(i);
      if (b.length() > 32) b = b.substring(0, 31) + "…";
      c.drawText(b, padX, y, tp);
      y += titleSize * 1.05f;
    }
    return bmp;
  }

  // ==================== Fast Streaming Parsers ====================

  private static void extractXmlTextSnippets(InputStream in, List<String> out, int maxLines) {
    try (InputStream stream = in) {
      XmlPullParser p = Xml.newPullParser();
      p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
      p.setInput(stream, null);
      StringBuilder cur = new StringBuilder();
      int events = 0;
      while (p.next() != XmlPullParser.END_DOCUMENT && out.size() < maxLines && events++ < 4000) {
        int ev = p.getEventType();
        if (ev == XmlPullParser.TEXT) {
          String t = p.getText();
          if (t != null && !t.trim().isEmpty()) {
            if (cur.length() > 0) cur.append(' ');
            cur.append(t.trim());
          }
        } else if (ev == XmlPullParser.END_TAG) {
          String tag = stripNs(p.getName());
          if ((tag.equals("p") || tag.equals("h") || tag.equals("tr")) && cur.length() > 0) {
            out.add(cur.toString());
            cur.setLength(0);
          }
        }
      }
      if (cur.length() > 0 && out.size() < maxLines) out.add(cur.toString());
    } catch (Exception ignored) {
    }
  }

  private static void readFirstSharedStrings(InputStream in, List<String> sst, int limit) {
    try (InputStream stream = in) {
      XmlPullParser p = Xml.newPullParser();
      p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
      p.setInput(stream, null);
      StringBuilder si = null;
      while (p.next() != XmlPullParser.END_DOCUMENT && sst.size() < limit) {
        if (p.getEventType() == XmlPullParser.START_TAG && "si".equals(stripNs(p.getName()))) {
          si = new StringBuilder();
        } else if (p.getEventType() == XmlPullParser.TEXT && si != null) {
          si.append(p.getText());
        } else if (p.getEventType() == XmlPullParser.END_TAG && "si".equals(stripNs(p.getName())) && si != null) {
          sst.add(si.toString());
          si = null;
        }
      }
    } catch (Exception ignored) {
    }
  }

  private static void readFirstXlsxCells(InputStream in, List<String> sst, String[][] cells) {
    try (InputStream stream = in) {
      XmlPullParser p = Xml.newPullParser();
      p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
      p.setInput(stream, null);
      int row = -1, col = -1;
      String type = "";
      int events = 0;
      while (p.next() != XmlPullParser.END_DOCUMENT && events++ < 5000) {
        if (p.getEventType() == XmlPullParser.START_TAG) {
          String tag = stripNs(p.getName());
          if (tag.equals("row")) {
            row++;
            col = -1;
            if (row >= cells.length) break;
          } else if (tag.equals("c") && row >= 0 && row < cells.length) {
            String ref = attr(p, "r");
            col = ref != null && !ref.isEmpty() ? OfficeLayout.column(ref) - 1 : (col + 1);
            type = attr(p, "t");
            if (type == null) type = "";
          } else if ((tag.equals("v") || tag.equals("t"))
              && row >= 0
              && row < cells.length
              && col >= 0
              && col < cells[row].length) {
            String val = p.nextText();
            if ("s".equals(type)) {
              try {
                int idx = Integer.parseInt(val.trim());
                if (idx >= 0 && idx < sst.size()) val = sst.get(idx);
              } catch (NumberFormatException ignored) {
              }
            }
            cells[row][col] = val;
          }
        }
      }
    } catch (Exception ignored) {
    }
  }

  private static void extractPlainLinesFromHtml(String html, List<String> out, int limit) {
    String stripped =
        html.replaceAll("(?i)<(p|h1|h2|h3|li|tr|br)[^>]*>", "\n")
            .replaceAll("<[^>]+>", " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"");
    for (String s : stripped.split("\n")) {
      String t = s.trim().replaceAll("\\s+", " ");
      if (!t.isEmpty()) {
        out.add(t);
        if (out.size() >= limit) break;
      }
    }
  }

  private static void extractTableCellsFromHtml(String html, String[][] cells) {
    int r = 0, pos = 0;
    while (r < cells.length) {
      int tr = html.indexOf("<tr", pos);
      if (tr < 0) break;
      int trEnd = html.indexOf("</tr>", tr);
      if (trEnd < 0) break;
      String rowHtml = html.substring(tr, trEnd);
      if (!rowHtml.contains("<thead>")) {
        int c = 0, tdPos = 0;
        while (c < cells[r].length) {
          int td = rowHtml.indexOf("<td", tdPos);
          if (td < 0) break;
          int gt = rowHtml.indexOf('>', td);
          int tdEnd = rowHtml.indexOf("</td>", gt);
          if (gt < 0 || tdEnd < 0) break;
          cells[r][c++] =
              rowHtml.substring(gt + 1, tdEnd).replaceAll("<[^>]+>", "").replace("&amp;", "&").trim();
          tdPos = tdEnd + 5;
        }
        r++;
      }
      pos = trEnd + 5;
    }
  }

  private static List<String> splitCsvRow(String line, char delim, int maxCols) {
    List<String> out = new ArrayList<>(maxCols);
    StringBuilder sb = new StringBuilder();
    boolean q = false;
    for (int i = 0; i < line.length() && out.size() < maxCols; i++) {
      char c = line.charAt(i);
      if (c == '"') q = !q;
      else if (c == delim && !q) {
        out.add(sb.toString());
        sb.setLength(0);
      } else sb.append(c);
    }
    if (out.size() < maxCols) out.add(sb.toString());
    return out;
  }

  // ==================== Minimal SVG Path & Style Helpers ====================

  private static Path parseSvgPoints(String pts, boolean close) {
    float[] nums = parseNumberList(pts);
    if (nums.length < 4) return null;
    Path path = new Path();
    path.moveTo(nums[0], nums[1]);
    for (int i = 2; i + 1 < nums.length; i += 2) path.lineTo(nums[i], nums[i + 1]);
    if (close) path.close();
    return path;
  }

  static Path parseSvgPath(String d) {
    Path p = new Path();
    int i = 0, n = d.length();
    char cmd = 0;
    float cx = 0, cy = 0, sx = 0, sy = 0, lastCtrlX = 0, lastCtrlY = 0;
    float[] v = new float[7];

    while (i < n) {
      while (i < n && (d.charAt(i) <= ' ' || d.charAt(i) == ',')) i++;
      if (i >= n) break;
      char ch = d.charAt(i);
      if (Character.isLetter(ch)) {
        cmd = ch;
        i++;
      } else if (cmd == 0) break;

      boolean rel = Character.isLowerCase(cmd);
      char u = Character.toUpperCase(cmd);
      if (u == 'Z') {
        p.close();
        cx = sx;
        cy = sy;
        continue;
      }
      int need =
          u == 'H' || u == 'V'
              ? 1
              : (u == 'M' || u == 'L' || u == 'T')
                  ? 2
                  : (u == 'S' || u == 'Q') ? 4 : u == 'C' ? 6 : u == 'A' ? 7 : 0;
      if (need == 0) break;
      int[] idx = {i};
      boolean ok = true;
      for (int k = 0; k < need; k++) {
        Float val = nextSvgFloat(d, idx, u == 'A' && (k == 3 || k == 4));
        if (val == null) {
          ok = false;
          break;
        }
        v[k] = val;
      }
      i = idx[0];
      if (!ok) break;

      switch (u) {
        case 'M':
          cx = (rel ? cx : 0) + v[0];
          cy = (rel ? cy : 0) + v[1];
          p.moveTo(cx, cy);
          sx = cx;
          sy = cy;
          cmd = rel ? 'l' : 'L';
          break;
        case 'L':
          cx = (rel ? cx : 0) + v[0];
          cy = (rel ? cy : 0) + v[1];
          p.lineTo(cx, cy);
          break;
        case 'H':
          cx = (rel ? cx : 0) + v[0];
          p.lineTo(cx, cy);
          break;
        case 'V':
          cy = (rel ? cy : 0) + v[0];
          p.lineTo(cx, cy);
          break;
        case 'C': {
          float x1 = (rel ? cx : 0) + v[0], y1 = (rel ? cy : 0) + v[1];
          float x2 = (rel ? cx : 0) + v[2], y2 = (rel ? cy : 0) + v[3];
          cx = (rel ? cx : 0) + v[4];
          cy = (rel ? cy : 0) + v[5];
          p.cubicTo(x1, y1, x2, y2, cx, cy);
          lastCtrlX = x2;
          lastCtrlY = y2;
          break;
        }
        case 'S': {
          float x1 = 2 * cx - lastCtrlX, y1 = 2 * cy - lastCtrlY;
          float x2 = (rel ? cx : 0) + v[0], y2 = (rel ? cy : 0) + v[1];
          cx = (rel ? cx : 0) + v[2];
          cy = (rel ? cy : 0) + v[3];
          p.cubicTo(x1, y1, x2, y2, cx, cy);
          lastCtrlX = x2;
          lastCtrlY = y2;
          break;
        }
        case 'Q': {
          float x1 = (rel ? cx : 0) + v[0], y1 = (rel ? cy : 0) + v[1];
          cx = (rel ? cx : 0) + v[2];
          cy = (rel ? cy : 0) + v[3];
          p.quadTo(x1, y1, cx, cy);
          lastCtrlX = x1;
          lastCtrlY = y1;
          break;
        }
        case 'T': {
          float x1 = 2 * cx - lastCtrlX, y1 = 2 * cy - lastCtrlY;
          cx = (rel ? cx : 0) + v[0];
          cy = (rel ? cy : 0) + v[1];
          p.quadTo(x1, y1, cx, cy);
          lastCtrlX = x1;
          lastCtrlY = y1;
          break;
        }
        case 'A':
          cx = (rel ? cx : 0) + v[5];
          cy = (rel ? cy : 0) + v[6];
          p.lineTo(cx, cy);
          break;
      }
      if (u != 'C' && u != 'S' && u != 'Q' && u != 'T') {
        lastCtrlX = cx;
        lastCtrlY = cy;
      }
    }
    return p;
  }

  private static Float nextSvgFloat(String s, int[] pos, boolean singleBitFlag) {
    int i = pos[0], n = s.length();
    while (i < n && (s.charAt(i) <= ' ' || s.charAt(i) == ',')) i++;
    if (i >= n) return null;
    if (singleBitFlag && (s.charAt(i) == '0' || s.charAt(i) == '1')) {
      pos[0] = i + 1;
      return s.charAt(i) == '1' ? 1f : 0f;
    }
    int start = i;
    if (s.charAt(i) == '+' || s.charAt(i) == '-') i++;
    boolean dot = false;
    while (i < n) {
      char c = s.charAt(i);
      if (c >= '0' && c <= '9') i++;
      else if (c == '.' && !dot) {
        dot = true;
        i++;
      } else if ((c == 'e' || c == 'E') && i > start) {
        i++;
        if (i < n && (s.charAt(i) == '+' || s.charAt(i) == '-')) i++;
      } else break;
    }
    if (i == start || (i == start + 1 && !Character.isDigit(s.charAt(start)))) return null;
    pos[0] = i;
    try {
      return Float.parseFloat(s.substring(start, i));
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static float[] parseNumberList(String s) {
    float[] tmp = new float[128];
    int count = 0;
    int[] pos = {0};
    while (pos[0] < s.length()) {
      Float f = nextSvgFloat(s, pos, false);
      if (f == null) break;
      if (count == tmp.length) tmp = Arrays.copyOf(tmp, tmp.length * 2);
      tmp[count++] = f;
    }
    return Arrays.copyOf(tmp, count);
  }

  private static Integer parseSvgColor(String raw) {
    if (raw == null) return null;
    String s = raw.trim().toLowerCase(Locale.ROOT);
    if (s.isEmpty() || s.equals("none") || s.equals("transparent")) return null;
    if (s.equals("currentcolor")) return 0xFF2B2638;
    if (s.startsWith("#")) {
      try {
        if (s.length() == 4) {
          int r = Integer.parseInt(s.substring(1, 2), 16);
          int g = Integer.parseInt(s.substring(2, 3), 16);
          int b = Integer.parseInt(s.substring(3, 4), 16);
          return 0xFF000000 | (r * 17 << 16) | (g * 17 << 8) | (b * 17);
        }
        return Color.parseColor(s);
      } catch (IllegalArgumentException e) {
        return 0xFF2B2638;
      }
    }
    if (s.startsWith("rgb(") && s.endsWith(")")) {
      float[] nums = parseNumberList(s.substring(4, s.length() - 1));
      if (nums.length >= 3) {
        return Color.rgb((int) nums[0] & 255, (int) nums[1] & 255, (int) nums[2] & 255);
      }
    }
    try {
      return Color.parseColor(s);
    } catch (IllegalArgumentException e) {
      return 0xFF2B2638;
    }
  }

  private static String styleProp(String style, String key, String fallback) {
    if (style != null && !style.isEmpty()) {
      for (String part : style.split(";")) {
        int c = part.indexOf(':');
        if (c > 0 && part.substring(0, c).trim().equalsIgnoreCase(key)) {
          return part.substring(c + 1).trim();
        }
      }
    }
    return fallback;
  }

  private static float parseSvgLen(String raw, float fallback) {
    if (raw == null || raw.isEmpty()) return fallback;
    String s = raw.trim().replaceAll("[a-zA-Z%]+$", "");
    return parseFloat(s, fallback);
  }

  private static float parseFloat(String s, float fallback) {
    try {
      return Float.parseFloat(s.trim());
    } catch (Exception e) {
      return fallback;
    }
  }

  private static String attr(XmlPullParser p, String name) {
    for (int i = 0; i < p.getAttributeCount(); i++) {
      if (stripNs(p.getAttributeName(i)).equals(name)) return p.getAttributeValue(i);
    }
    return null;
  }

  private static String stripNs(String n) {
    int c = n.indexOf(':');
    return c >= 0 ? n.substring(c + 1) : n;
  }

  private static byte[] readHead(File f, int max) throws IOException {
    int len = (int) Math.min(max, f.length());
    byte[] buf = new byte[len];
    int n = 0;
    try (InputStream in = new FileInputStream(f)) {
      while (n < len) {
        int r = in.read(buf, n, len - n);
        if (r < 0) break;
        n += r;
      }
    }
    return n == buf.length ? buf : Arrays.copyOf(buf, n);
  }

  private static byte[] readUpTo(InputStream in, int max) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[16384];
    int r;
    while ((r = in.read(buf)) != -1) {
      if (out.size() + r > max) throw new IOException("Entry too large");
      out.write(buf, 0, r);
    }
    return out.toByteArray();
  }

  private static boolean hasNullByte(byte[] b) {
    for (byte v : b) if (v == 0) return true;
    return false;
  }

  private static int countChar(String s, char ch) {
    int c = 0;
    for (int i = 0; i < s.length(); i++) if (s.charAt(i) == ch) c++;
    return c;
  }
}
