package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;

/**
 * Zero-dependency Folder Comparison and text file diff engine.
 * Compares two folders by relative path, size, and SHA-256, with one-tap sync for missing files.
 */
final class FolderCompare {
  static final int MAX_FILES = 10000;

  static final class Result {
    final List<String> onlyLeft = new ArrayList<>();
    final List<String> onlyRight = new ArrayList<>();
    final List<String> different = new ArrayList<>();
    final List<String> identical = new ArrayList<>();
  }

  static Result compare(File left, File right) throws Exception {
    Result r = new Result();
    Map<String, File> leftMap = new TreeMap<>();
    Map<String, File> rightMap = new TreeMap<>();
    index(left, left, leftMap);
    index(right, right, rightMap);

    Set<String> all = new TreeSet<>(leftMap.keySet());
    all.addAll(rightMap.keySet());
    for (String rel : all) {
      if (Thread.currentThread().isInterrupted()) break;
      File a = leftMap.get(rel);
      File b = rightMap.get(rel);
      if (a != null && b == null) r.onlyLeft.add(rel);
      else if (a == null && b != null) r.onlyRight.add(rel);
      else if (a.length() != b.length()) r.different.add(rel);
      else if (Arrays.equals(sha256(a), sha256(b))) r.identical.add(rel);
      else r.different.add(rel);
    }
    return r;
  }

  static List<String> diffLines(File a, File b) throws IOException {
    List<String> la = Files.readAllLines(a.toPath(), StandardCharsets.UTF_8);
    List<String> lb = Files.readAllLines(b.toPath(), StandardCharsets.UTF_8);
    List<String> out = new ArrayList<>();
    int max = Math.max(la.size(), lb.size());
    int shown = 0;
    for (int i = 0; i < max && shown < 200; i++) {
      String sa = i < la.size() ? la.get(i) : null;
      String sb = i < lb.size() ? lb.get(i) : null;
      if (Objects.equals(sa, sb)) continue;
      if (sa != null) {
        out.add("- " + (i + 1) + ": " + sa);
        shown++;
      }
      if (sb != null && shown < 200) {
        out.add("+ " + (i + 1) + ": " + sb);
        shown++;
      }
    }
    return out;
  }

  private static void index(File root, File dir, Map<String, File> out) {
    if (out.size() >= MAX_FILES || Thread.currentThread().isInterrupted()) return;
    File[] list = dir.listFiles();
    if (list == null) return;
    String base = root.getPath();
    for (File f : list) {
      if (out.size() >= MAX_FILES || Thread.currentThread().isInterrupted()) return;
      if (f.getName().equalsIgnoreCase(Disk.BIN) || Files.isSymbolicLink(f.toPath())) continue;
      if (f.isDirectory()) {
        index(root, f, out);
      } else if (f.isFile()) {
        String rel = f.getPath().substring(base.length());
        if (rel.startsWith("/")) rel = rel.substring(1);
        out.put(rel, f);
      }
    }
  }

  private static byte[] sha256(File f) throws Exception {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    byte[] buf = new byte[65536];
    try (InputStream in = new FileInputStream(f)) {
      int n;
      while ((n = in.read(buf)) != -1) {
        Disk.checkpoint(n);
        md.update(buf, 0, n);
      }
    }
    return md.digest();
  }

  private static void copyRelative(File srcRoot, File dstRoot, List<String> relPaths) throws IOException {
    byte[] buf = new byte[65536];
    for (String rel : relPaths) {
      File src = new File(srcRoot, rel);
      File dst = new File(dstRoot, rel);
      File parent = dst.getParentFile();
      if (parent != null && !parent.exists()) Disk.check(parent.mkdirs(), "Cannot create folder");
      try (InputStream in = new FileInputStream(src);
          OutputStream out = new FileOutputStream(dst)) {
        int n;
        while ((n = in.read(buf)) != -1) {
          Disk.checkpoint(n);
          out.write(buf, 0, n);
        }
      }
    }
  }

  static void open(Main m, File initialLeft) {
    File left = initialLeft != null && initialLeft.isDirectory() ? initialLeft : m.root;
    if (m.navx.dual() && m.navx.other != null && m.navx.other.isDirectory() && !m.navx.other.equals(left)) {
      run(m, left, m.navx.other);
      return;
    }
    LinearLayout box = m.sheet("Compare folders");
    m.hint(box, "First folder: " + m.title(left) + "\nChoose the second folder to compare against.");
    m.option(
        box,
        ic_folder_open,
        "Choose second folder…",
        () -> Folders.choose(m, "Compare with", "Compare", right -> run(m, left, right)));
  }

  static void run(Main m, File left, File right) {
    LinearLayout box = m.sheet("Compare: " + m.title(left) + " ↔ " + m.title(right));
    Dialog owner = m.dialog;
    TextView status = m.add(box, m.label("Comparing folders (size & SHA-256)…", 14, m.sub, false));

    m.images.submit(
        () -> {
          try {
            Result res = compare(left, right);
            m.ui.post(
                () -> {
                  if (m.dialog != owner) return;
                  box.removeView(status);
                  m.hint(
                      box,
                      "Only in " + m.title(left) + ": " + res.onlyLeft.size()
                          + "\nOnly in " + m.title(right) + ": " + res.onlyRight.size()
                          + "\nDifferent: " + res.different.size()
                          + "\nIdentical: " + res.identical.size());

                  if (!res.onlyLeft.isEmpty()) {
                    m.option(
                        box,
                        ic_content_copy,
                        "Copy " + res.onlyLeft.size() + " missing file(s) → " + m.title(right),
                        () ->
                            m.transfer(
                                "Copying missing files",
                                () -> {
                                  copyRelative(left, right, res.onlyLeft);
                                  return "Copied " + res.onlyLeft.size() + " file(s) to " + m.title(right);
                                },
                                () -> run(m, left, right)));
                  }
                  if (!res.onlyRight.isEmpty()) {
                    m.option(
                        box,
                        ic_content_copy,
                        "Copy " + res.onlyRight.size() + " missing file(s) → " + m.title(left),
                        () ->
                            m.transfer(
                                "Copying missing files",
                                () -> {
                                  copyRelative(right, left, res.onlyRight);
                                  return "Copied " + res.onlyRight.size() + " file(s) to " + m.title(left);
                                },
                                () -> run(m, left, right)));
                  }

                  showSection(m, box, "Different files", res.different, left, right, true);
                  showSection(m, box, "Only in " + m.title(left), res.onlyLeft, left, right, false);
                  showSection(m, box, "Only in " + m.title(right), res.onlyRight, left, right, false);
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (m.dialog == owner) status.setText("Error: " + m.error(e));
                });
          }
        });
  }

  private static void showSection(
      Main m, LinearLayout box, String title, List<String> paths, File left, File right, boolean diffable) {
    if (paths.isEmpty()) return;
    m.gap(box, 8);
    m.add(box, m.one(title + " (" + paths.size() + ")", 15, m.fg, true));
    int shown = 0;
    for (String rel : paths) {
      if (++shown > 40) {
        m.hint(box, "Showing first 40 of " + paths.size() + " files.");
        break;
      }
      if (diffable) {
        m.option(box, ic_difference, rel, () -> showDiff(m, new File(left, rel), new File(right, rel), rel));
      } else {
        m.hint(box, "• " + rel);
      }
    }
  }

  private static void showDiff(Main m, File a, File b, String rel) {
    LinearLayout box = m.sheet("Diff: " + rel);
    if (!DocumentActivity.textFile(a) || a.length() > 512 * 1024 || b.length() > 512 * 1024) {
      m.hint(
          box,
          "Binary or large file difference.\nLeft size: "
              + m.size(a.length())
              + "\nRight size: "
              + m.size(b.length()));
      return;
    }
    try {
      List<String> lines = diffLines(a, b);
      if (lines.isEmpty()) m.hint(box, "No line differences found.");
      else m.hint(box, String.join("\n", lines));
    } catch (Exception e) {
      m.hint(box, "Unable to diff: " + m.error(e));
    }
  }
}
