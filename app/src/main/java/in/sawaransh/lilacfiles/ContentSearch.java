package in.sawaransh.lilacfiles;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * On-device document content search and custom date-range scanner.
 * Searches plain-text files directly and Office Open XML (.docx/.xlsx/.pptx) via OfficePreview.
 * Zero external dependencies.
 */
final class ContentSearch {
  static final long MAX_TEXT_FILE = 4L * 1024 * 1024; // 4 MiB per text file
  static final int MAX_FILES_SCANNED = 2000;
  static final int MAX_MATCHES = 100;

  static final Set<String> TEXT_EXTS =
      new HashSet<>(
          Arrays.asList(
              "txt", "md", "markdown", "csv", "tsv", "log", "json", "xml", "html", "htm", "css",
              "js", "ts", "java", "kt", "py", "c", "h", "cpp", "rs", "go", "sh", "yaml", "yml",
              "toml", "ini", "cfg", "conf", "properties", "sql", "gradle", "rtf"));

  static final class Hit {
    final File file;
    final String snippet;

    Hit(File file, String snippet) {
      this.file = file;
      this.snippet = snippet;
    }
  }

  static List<Hit> search(
      File scope, String query, long fromMillis, long toMillis, boolean recursive) {
    List<Hit> hits = new ArrayList<>();
    if (scope == null || !scope.isDirectory()) return hits;
    String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    int[] scanned = {0};
    walk(scope, needle, fromMillis, toMillis, recursive, hits, scanned);
    return hits;
  }

  private static void walk(
      File dir,
      String needle,
      long fromMillis,
      long toMillis,
      boolean recursive,
      List<Hit> hits,
      int[] scanned) {
    if (Thread.currentThread().isInterrupted()
        || hits.size() >= MAX_MATCHES
        || scanned[0] >= MAX_FILES_SCANNED) return;
    File[] children = dir.listFiles();
    if (children == null) return;
    for (File f : children) {
      if (Thread.currentThread().isInterrupted()
          || hits.size() >= MAX_MATCHES
          || scanned[0] >= MAX_FILES_SCANNED) return;
      String name = f.getName();
      if (name.equalsIgnoreCase(Disk.BIN) || Files.isSymbolicLink(f.toPath())) continue;
      if (f.isDirectory()) {
        if (recursive) walk(f, needle, fromMillis, toMillis, true, hits, scanned);
        continue;
      }
      long mtime = f.lastModified();
      if (fromMillis > 0 && mtime < fromMillis) continue;
      if (toMillis > 0 && mtime > toMillis) continue;

      if (needle.isEmpty()) {
        hits.add(new Hit(f, "Modified " + new Date(mtime)));
        continue;
      }

      scanned[0]++;
      String ext = Disk.ext(f);
      if (TEXT_EXTS.contains(ext) && f.length() <= MAX_TEXT_FILE) {
        String snippet = findInTextFile(f, needle);
        if (snippet != null) hits.add(new Hit(f, snippet));
      } else if (Documents.preview(f)) {
        String snippet = findInOfficeFile(f, needle);
        if (snippet != null) hits.add(new Hit(f, snippet));
      }
    }
  }

  private static String findInTextFile(File f, String needle) {
    try (BufferedReader r =
        new BufferedReader(
            new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8), 16384)) {
      String line;
      int lineNo = 0;
      while ((line = r.readLine()) != null) {
        lineNo++;
        if (Thread.currentThread().isInterrupted()) return null;
        int idx = line.toLowerCase(Locale.ROOT).indexOf(needle);
        if (idx >= 0) {
          return "Line " + lineNo + ": " + clipSnippet(line, idx, needle.length());
        }
      }
    } catch (IOException ignored) {
    }
    return null;
  }

  private static String findInOfficeFile(File f, String needle) {
    try (InputStream in = new FileInputStream(f)) {
      String text = OfficePreview.read(in);
      int idx = text.toLowerCase(Locale.ROOT).indexOf(needle);
      if (idx >= 0) return clipSnippet(text.replace('\n', ' '), idx, needle.length());
    } catch (Exception ignored) {
    }
    return null;
  }

  private static String clipSnippet(String text, int index, int matchLen) {
    int start = Math.max(0, index - 32);
    int end = Math.min(text.length(), index + matchLen + 48);
    String s = text.substring(start, end).trim();
    return (start > 0 ? "…" : "") + s + (end < text.length() ? "…" : "");
  }
}
