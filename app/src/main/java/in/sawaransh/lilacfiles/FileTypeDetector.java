package in.sawaransh.lilacfiles;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Magic-byte file type sniffer that identifies formats even when extensions are wrong or missing.
 * Zero external dependencies.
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

  static Result detect(File f) throws IOException {
    byte[] head = new byte[512];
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

    if (starts(head, n, "%PDF-")) return res("PDF document", "application/pdf", "pdf", ext);
    if (match(head, n, 0, new int[] {0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A}))
      return res("PNG image", "image/png", "png", ext);
    if (match(head, n, 0, new int[] {0xFF, 0xD8, 0xFF}))
      return res("JPEG image", "image/jpeg", "jpg", ext, "jpeg");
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
    if (match(head, n, 0, new int[] {0x1F, 0x8B}))
      return res("GZIP archive", "application/gzip", "gz", ext, "tgz");
    if (match(head, n, 0, new int[] {0x50, 0x4B, 0x03, 0x04})
        || match(head, n, 0, new int[] {0x50, 0x4B, 0x05, 0x06})
        || match(head, n, 0, new int[] {0x50, 0x4B, 0x07, 0x08}))
      return res(
          "ZIP container (ZIP/APK/DOCX/EPUB)",
          "application/zip",
          "zip",
          ext,
          "jar",
          "apk",
          "docx",
          "xlsx",
          "pptx",
          "odt",
          "ods",
          "odp",
          "epub",
          "cbz");
    if (starts(head, n, "Rar!\u001A\u0007"))
      return res("RAR archive", "application/vnd.rar", "rar", ext);
    if (match(head, n, 0, new int[] {0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C}))
      return res("7-Zip archive", "application/x-7z-compressed", "7z", ext);
    if (n >= 262 && "ustar".equals(ascii(head, 257, 5)))
      return res("TAR archive", "application/x-tar", "tar", ext);
    if (starts(head, n, "SQLite format 3"))
      return res("SQLite database", "application/vnd.sqlite3", "db", ext, "sqlite", "sqlite3", "db3");
    if (match(head, n, 0, new int[] {0x7F, 0x45, 0x4C, 0x46}))
      return res("ELF executable/library", "application/x-elf", "so", ext, "bin", "");
    if (starts(head, n, "ID3") || (n >= 2 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0))
      return res("MP3 audio", "audio/mpeg", "mp3", ext);
    if (starts(head, n, "fLaC")) return res("FLAC audio", "audio/flac", "flac", ext);
    if (starts(head, n, "OggS")) return res("OGG media", "audio/ogg", "ogg", ext, "opus");
    if (n >= 12 && "ftyp".equals(ascii(head, 4, 4))) {
      String brand = ascii(head, 8, 4).toLowerCase(Locale.ROOT);
      if (brand.startsWith("heic") || brand.startsWith("mif1") || brand.startsWith("heix"))
        return res("HEIC/HEIF image", "image/heif", "heic", ext, "heif");
      if (brand.startsWith("avif")) return res("AVIF image", "image/avif", "avif", ext);
      if (brand.startsWith("m4a")) return res("M4A audio", "audio/mp4", "m4a", ext);
      return res("MP4/MOV video", "video/mp4", "mp4", ext, "mov", "m4v", "3gp");
    }
    if (match(head, n, 0, new int[] {0x1A, 0x45, 0xDF, 0xA3}))
      return res("MKV/WebM video", "video/x-matroska", "mkv", ext, "webm");

    // Heuristic check for UTF-8 plain text.
    if (looksLikeText(head, n)) {
      String sample = new String(head, 0, n, StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
      if (sample.startsWith("<!doctype html") || sample.startsWith("<html"))
        return res("HTML document", "text/html", "html", ext, "htm");
      if (sample.startsWith("<?xml")) return res("XML document", "application/xml", "xml", ext);
      if (sample.startsWith("{") || sample.startsWith("["))
        return res("JSON data", "application/json", "json", ext, "txt");
      return new Result("Plain text (UTF-8)", "text/plain", ext.isEmpty() ? "txt" : ext, true);
    }

    return new Result("Binary data (unknown format)", "application/octet-stream", ext, true);
  }

  private static Result res(String label, String mime, String primaryExt, String actualExt, String... alts) {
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
    for (int i = 0; i < pattern.length; i++) if ((buf[offset + i] & 0xFF) != pattern[i]) return false;
    return true;
  }

  private static String ascii(byte[] buf, int off, int len) {
    return new String(buf, off, len, StandardCharsets.ISO_8859_1);
  }

  private static boolean looksLikeText(byte[] buf, int len) {
    int control = 0;
    for (int i = 0; i < len; i++) {
      int b = buf[i] & 0xFF;
      if (b == 0) return false;
      if (b < 0x09 || (b > 0x0D && b < 0x20)) control++;
    }
    return control * 10 < len;
  }
}
