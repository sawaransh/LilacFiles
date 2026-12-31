package in.sawaransh.lilacfiles;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/**
 * Magic-byte and container-structure file type sniffer that identifies formats even when
 * extensions are wrong, generic (.bin/.tmp), or missing. Zero external dependencies.
 */
final class FileTypeDetector {
  static final class Result {
    final String label;
    final String mime;
    final String extension;
    final boolean extensionMatches;

    Result(String label, String mime, String extension, boolean extensionMatches) {
      this.label = label;
      this.mime = mime;
      this.extension = extension;
      this.extensionMatches = extensionMatches;
    }
  }

  static boolean isLikelyText(File f) {
    try (InputStream in = new FileInputStream(f)) {
      byte[] head = new byte[1024];
      int n = in.read(head);
      return n >= 0 && looksLikeText(head, Math.max(0, n));
    } catch (IOException e) {
      return false;
    }
  }

  static String hexHeader(File f, int maxBytes) {
    byte[] head = new byte[maxBytes];
    int n = 0;
    try (InputStream in = new FileInputStream(f)) {
      while (n < head.length) {
        int r = in.read(head, n, head.length - n);
        if (r == -1) break;
        n += r;
      }
    } catch (IOException e) {
      return "";
    }
    if (n <= 0) return "(empty)";
    StringBuilder hex = new StringBuilder();
    StringBuilder asc = new StringBuilder();
    for (int i = 0; i < n; i++) {
      if (i > 0) hex.append(' ');
      int b = head[i] & 0xFF;
      hex.append(String.format(Locale.ROOT, "%02X", b));
      asc.append(b >= 32 && b < 127 ? (char) b : '·');
    }
    return hex + "   |" + asc + "|";
  }

  static Result detect(File f) throws IOException {
    byte[] head = new byte[1024];
    int n = 0;
    try (InputStream in = new FileInputStream(f)) {
      while (n < head.length) {
        int r = in.read(head, n, head.length - n);
        if (r == -1) break;
        n += r;
      }
    }
    String ext = Disk.ext(f);
    if (n == 0) return new Result("Empty file", "application/octet-stream", "", true);

    // Lilac encrypted archive
    if (starts(head, n, "LILACENC1"))
      return res("Lilac encrypted archive", "application/x-lilac-encrypted", "lzip", ext);

    // PDF
    if (starts(head, n, "%PDF-")) return res("PDF document", "application/pdf", "pdf", ext);

    // Raster & modern images
    if (match(head, n, 0, new int[] {0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A}))
      return res("PNG image", "image/png", "png", ext);
    if (match(head, n, 0, new int[] {0xFF, 0xD8, 0xFF}))
      return res("JPEG image", "image/jpeg", "jpg", ext, "jpeg", "jpe", "jfif");
    if (starts(head, n, "GIF87a") || starts(head, n, "GIF89a"))
      return res("GIF image", "image/gif", "gif", ext);
    if (starts(head, n, "RIFF") && n >= 12) {
      String form = ascii(head, 8, 4);
      if ("WEBP".equals(form)) return res("WebP image", "image/webp", "webp", ext);
      if ("WAVE".equals(form)) return res("WAV audio", "audio/wav", "wav", ext);
      if ("AVI ".equals(form)) return res("AVI video", "video/x-msvideo", "avi", ext);
    }
    if (match(head, n, 0, new int[] {0x42, 0x4D}))
      return res("BMP image", "image/bmp", "bmp", ext);
    if (starts(head, n, "8BPS"))
      return res("Adobe Photoshop image (PSD)", "image/vnd.adobe.photoshop", "psd", ext);
    if (starts(head, n, "FUJIFILMCCD-RAW"))
      return res("Fujifilm RAW image", "image/x-fuji-raf", "raf", ext);
    if (match(head, n, 0, new int[] {0x49, 0x49, 0x2A, 0x00})
        || match(head, n, 0, new int[] {0x4D, 0x4D, 0x00, 0x2A})
        || match(head, n, 0, new int[] {0x49, 0x49, 0x52, 0x4F})
        || match(head, n, 0, new int[] {0x49, 0x49, 0x55, 0x00})) {
      if (ext.matches("dng|cr2|nef|arw|orf|rw2|pef|srw"))
        return new Result("Camera RAW image (" + ext.toUpperCase(Locale.ROOT) + ")", "image/x-dcraw", ext, true);
      return res("TIFF / RAW image", "image/tiff", "tiff", ext, "tif", "dng", "cr2", "nef", "arw", "orf", "rw2");
    }
    if (n >= 22
        && head[0] == 0
        && head[1] == 0
        && (head[2] == 1 || head[2] == 2)
        && head[3] == 0
        && ((head[4] & 0xFF) | ((head[5] & 0xFF) << 8)) > 0
        && ((head[4] & 0xFF) | ((head[5] & 0xFF) << 8)) <= 64) {
      boolean cur = head[2] == 2;
      return res(
          cur ? "Windows cursor (CUR)" : "Windows icon (ICO)",
          "image/x-icon",
          cur ? "cur" : "ico",
          ext,
          "ico",
          "cur");
    }
    if (match(head, n, 0, new int[] {0xFF, 0x0A})
        || match(head, n, 0, new int[] {0x00, 0x00, 0x00, 0x0C, 0x4A, 0x58, 0x4C, 0x20}))
      return res("JPEG XL image", "image/jxl", "jxl", ext);

    // OLE2 Compound File Binary (.doc / .xls / .ppt / .msg)
    if (LegacyOffice.isOle2(head, n)) {
      String kind = LegacyOffice.sniffOle2(f);
      if ("doc".equals(kind))
        return res("Word 97–2003 document (DOC)", "application/msword", "doc", ext, "dot");
      if ("xls".equals(kind))
        return res("Excel 97–2003 workbook (XLS)", "application/vnd.ms-excel", "xls", ext, "xlt");
      if ("ppt".equals(kind))
        return res(
            "PowerPoint 97–2003 presentation (PPT)",
            "application/vnd.ms-powerpoint",
            "ppt",
            ext,
            "pps",
            "pot");
      if ("msg".equals(kind))
        return res("Outlook message (MSG)", "application/vnd.ms-outlook", "msg", ext);
      return res("OLE2 Compound Document", "application/x-ole-storage", "doc", ext, "xls", "ppt", "msi", "msg");
    }

    // RTF
    if (starts(head, n, "{\\rtf"))
      return res("Rich Text document (RTF)", "application/rtf", "rtf", ext);

    // ZIP-based containers (inspect internal entries!)
    if (match(head, n, 0, new int[] {0x50, 0x4B, 0x03, 0x04})
        || match(head, n, 0, new int[] {0x50, 0x4B, 0x05, 0x06})
        || match(head, n, 0, new int[] {0x50, 0x4B, 0x07, 0x08})) {
      Result deep = sniffZipContainer(f, ext);
      if (deep != null) return deep;
      return res("ZIP archive", "application/zip", "zip", ext, "jar", "cbz");
    }

    // Compressed & archive formats
    if (match(head, n, 0, new int[] {0x1F, 0x8B})) {
      if (ext.equals("svgz")) return new Result("Compressed SVG vector (SVGZ)", "image/svg+xml", "svgz", true);
      return res("GZIP compressed archive", "application/gzip", "gz", ext, "tgz");
    }
    if (starts(head, n, "Rar!\u001A\u0007"))
      return res("RAR archive", "application/vnd.rar", "rar", ext, "cbr");
    if (match(head, n, 0, new int[] {0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C}))
      return res("7-Zip archive", "application/x-7z-compressed", "7z", ext, "cb7");
    if (match(head, n, 0, new int[] {0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00}))
      return res("XZ compressed archive", "application/x-xz", "xz", ext, "txz");
    if (starts(head, n, "BZh"))
      return res("BZip2 compressed archive", "application/x-bzip2", "bz2", ext, "tbz2");
    if (match(head, n, 0, new int[] {0x28, 0xB5, 0x2F, 0xFD}))
      return res("Zstandard archive (ZST)", "application/zstd", "zst", ext);
    if (n >= 262 && "ustar".equals(ascii(head, 257, 5)))
      return res("TAR archive", "application/x-tar", "tar", ext);

    // Databases, e-books, fonts, binaries
    if (starts(head, n, "SQLite format 3"))
      return res("SQLite database", "application/vnd.sqlite3", "db", ext, "sqlite", "sqlite3", "db3");
    if (starts(head, n, "AT&TFORM") && n >= 16 && ascii(head, 12, 4).startsWith("DJV"))
      return res("DjVu document", "image/vnd.djvu", "djvu", ext, "djv");
    if (n >= 68 && ("BOOKMOBI".equals(ascii(head, 60, 8)) || "TEXtREAd".equals(ascii(head, 60, 8))))
      return res("MOBI / Kindle e-book", "application/x-mobipocket-ebook", "mobi", ext, "azw", "azw3", "prc");
    if (starts(head, n, "OTTO"))
      return res("OpenType font (OTF)", "font/otf", "otf", ext);
    if (match(head, n, 0, new int[] {0x00, 0x01, 0x00, 0x00}))
      return res("TrueType font (TTF)", "font/ttf", "ttf", ext);
    if (starts(head, n, "wOFF"))
      return res("Web Open Font (WOFF)", "font/woff", "woff", ext);
    if (starts(head, n, "wOF2"))
      return res("Web Open Font 2 (WOFF2)", "font/woff2", "woff2", ext);
    if (match(head, n, 0, new int[] {0x7F, 0x45, 0x4C, 0x46}))
      return res("ELF executable / shared library", "application/x-elf", "so", ext, "bin", "elf", "");
    if (starts(head, n, "MZ"))
      return res("Windows executable / DLL (PE)", "application/x-msdownload", "exe", ext, "dll");
    if (match(head, n, 0, new int[] {0xCA, 0xFE, 0xBA, 0xBE}))
      return res("Java class / Mach-O binary", "application/java-vm", "class", ext);

    // Audio & Video
    if (starts(head, n, "ID3") || (n >= 2 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0))
      return res("MP3 audio", "audio/mpeg", "mp3", ext);
    if (starts(head, n, "fLaC")) return res("FLAC audio", "audio/flac", "flac", ext);
    if (starts(head, n, "OggS")) return res("OGG / Opus media", "audio/ogg", "ogg", ext, "opus", "oga", "ogv");
    if (starts(head, n, "MThd")) return res("MIDI audio", "audio/midi", "mid", ext, "midi");
    if (n >= 12 && "ftyp".equals(ascii(head, 4, 4))) {
      String brand = ascii(head, 8, 4).toLowerCase(Locale.ROOT);
      if (brand.startsWith("heic") || brand.startsWith("mif1") || brand.startsWith("heix"))
        return res("HEIC/HEIF image", "image/heif", "heic", ext, "heif");
      if (brand.startsWith("avif")) return res("AVIF image", "image/avif", "avif", ext);
      if (brand.startsWith("crx")) return res("Canon CR3 RAW image", "image/x-canon-cr3", "cr3", ext);
      if (brand.startsWith("m4a") || brand.startsWith("M4A"))
        return res("M4A audio", "audio/mp4", "m4a", ext);
      return res("MP4/MOV video", "video/mp4", "mp4", ext, "mov", "m4v", "3gp");
    }
    if (match(head, n, 0, new int[] {0x1A, 0x45, 0xDF, 0xA3}))
      return res("MKV/WebM video", "video/x-matroska", "mkv", ext, "webm");

    // Netpbm
    if (n >= 4 && head[0] == 'P' && head[1] >= '1' && head[1] <= '6' && Character.isWhitespace(head[2]))
      return res("Netpbm image", "image/x-portable-anymap", "ppm", ext, "pgm", "pbm");

    // Structured & plain text formats
    if (looksLikeText(head, n)) {
      String rawSample = new String(head, 0, n, StandardCharsets.UTF_8).trim();
      if (rawSample.startsWith("\uFEFF")) rawSample = rawSample.substring(1).trim();
      String sample = rawSample.toLowerCase(Locale.ROOT);
      if (sample.startsWith("<svg") || (sample.startsWith("<?xml") && sample.contains("<svg")))
        return res("SVG vector image", "image/svg+xml", "svg", ext);
      if (sample.startsWith("begin:vcard"))
        return res("vCard contact (VCF)", "text/x-vcard", "vcf", ext);
      if (sample.startsWith("begin:vcalendar"))
        return res("iCalendar event (ICS)", "text/calendar", "ics", ext);
      if (rawSample.startsWith("-----BEGIN ") && rawSample.contains("CERTIFICATE"))
        return res("X.509 certificate (PEM)", "application/x-x509-ca-cert", "crt", ext, "pem", "cer");
      if (rawSample.startsWith("-----BEGIN "))
        return res("PEM encoded key/data", "application/x-pem-file", "pem", ext, "key", "pub");
      if (sample.startsWith("<!doctype html") || sample.startsWith("<html"))
        return res("HTML document", "text/html", "html", ext, "htm", "xhtml");
      if (sample.startsWith("<?xml"))
        return res("XML document", "application/xml", "xml", ext, "plist");
      if (sample.startsWith("{") || sample.startsWith("["))
        return res("JSON data", "application/json", "json", ext, "jsonc", "txt");
      if (ext.matches("csv|tsv"))
        return new Result(ext.toUpperCase(Locale.ROOT) + " table", "text/csv", ext, true);
      if (ext.matches("md|markdown|mdx"))
        return new Result("Markdown document", "text/markdown", "md", true);
      return new Result("Plain text (UTF-8)", "text/plain", ext.isEmpty() ? "txt" : ext, true);
    }

    return new Result("Binary data (unrecognized signature)", "application/octet-stream", ext, true);
  }

  private static Result sniffZipContainer(File f, String ext) {
    try (ZipFile zip = new ZipFile(f)) {
      if (zip.getEntry("word/document.xml") != null)
        return res(
            "Word document (DOCX)",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "docx",
            ext,
            "docm",
            "dotx",
            "dotm");
      if (zip.getEntry("xl/workbook.xml") != null)
        return res(
            "Excel workbook (XLSX)",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "xlsx",
            ext,
            "xlsm",
            "xltx",
            "xltm");
      if (zip.getEntry("ppt/presentation.xml") != null)
        return res(
            "PowerPoint presentation (PPTX)",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "pptx",
            ext,
            "pptm",
            "ppsx",
            "ppsm",
            "potx",
            "potm");
      if (zip.getEntry("META-INF/container.xml") != null)
        return res("EPUB e-book", "application/epub+zip", "epub", ext);
      if (zip.getEntry("content.xml") != null) {
        String mt = "";
        ZipEntry mimeEntry = zip.getEntry("mimetype");
        if (mimeEntry != null && mimeEntry.getSize() > 0 && mimeEntry.getSize() < 256) {
          mt =
              new String(zip.getInputStream(mimeEntry).readAllBytes(), StandardCharsets.UTF_8)
                  .trim();
        }
        if (mt.contains("spreadsheet") || ext.matches("ods|ots"))
          return res("OpenDocument Spreadsheet (ODS)", "application/vnd.oasis.opendocument.spreadsheet", "ods", ext, "ots");
        if (mt.contains("presentation") || ext.matches("odp|otp"))
          return res("OpenDocument Presentation (ODP)", "application/vnd.oasis.opendocument.presentation", "odp", ext, "otp");
        return res("OpenDocument Text (ODT)", "application/vnd.oasis.opendocument.text", "odt", ext, "ott");
      }
      if (zip.getEntry("AndroidManifest.xml") != null
          && (zip.getEntry("classes.dex") != null || zip.getEntry("resources.arsc") != null))
        return res("Android package (APK)", Reader.APK_MIME, "apk", ext);

      // Scan up to 80 entries to recognize split-APK bundles (.apks/.xapk/.apkm) or comic archives (.cbz)
      int total = 0, apks = 0, images = 0;
      Enumeration<? extends ZipEntry> en = zip.entries();
      while (en.hasMoreElements() && total < 80) {
        ZipEntry e = en.nextElement();
        if (e.isDirectory()) continue;
        total++;
        String lower = e.getName().toLowerCase(Locale.ROOT);
        if (lower.endsWith(".apk")) apks++;
        else if (lower.matches(".*\\.(jpg|jpeg|png|webp|gif)$")) images++;
      }
      if (apks > 0 && (apks >= 2 || zip.getEntry("manifest.json") != null || zip.getEntry("info.json") != null || ext.matches("apks|apkm|xapk")))
        return res("Split APK bundle", "application/vnd.apks", "apks", ext, "xapk", "apkm");
      if (total > 0 && images == total && ext.equals("cbz"))
        return new Result("Comic book archive (CBZ)", "application/vnd.comicbook+zip", "cbz", true);
    } catch (Exception ignored) {
    }
    return null;
  }

  private static Result res(
      String label, String mime, String primaryExt, String actualExt, String... alts) {
    boolean ok = actualExt.equalsIgnoreCase(primaryExt);
    if (!ok) {
      for (String a : alts) {
        if (actualExt.equalsIgnoreCase(a)) {
          ok = true;
          break;
        }
      }
    }
    return new Result(label, mime, primaryExt, ok);
  }

  private static boolean starts(byte[] buf, int len, String prefix) {
    byte[] p = prefix.getBytes(StandardCharsets.ISO_8859_1);
    if (len < p.length) return false;
    for (int i = 0; i < p.length; i++) if (buf[i] != p[i]) return false;
    return true;
  }

  private static boolean match(byte[] buf, int len, int offset, int[] pattern) {
    if (len < offset + pattern.length) return false;
    for (int i = 0; i < pattern.length; i++)
      if ((buf[offset + i] & 0xFF) != pattern[i]) return false;
    return true;
  }

  private static String ascii(byte[] buf, int off, int len) {
    return new String(buf, off, len, StandardCharsets.ISO_8859_1);
  }

  private static boolean looksLikeText(byte[] buf, int len) {
    if (len >= 2
        && (((buf[0] & 0xFF) == 0xFF && (buf[1] & 0xFF) == 0xFE)
            || ((buf[0] & 0xFF) == 0xFE && (buf[1] & 0xFF) == 0xFF))) return true;
    int control = 0;
    for (int i = 0; i < len; i++) {
      int b = buf[i] & 0xFF;
      if (b == 0) return false;
      if (b < 0x09 || (b > 0x0D && b < 0x20)) control++;
    }
    return control * 10 <= len;
  }
}
