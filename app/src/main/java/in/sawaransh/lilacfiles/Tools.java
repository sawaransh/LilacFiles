package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.content.*;
import android.widget.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.CRC32;

final class Tools {
  final Main m;
  boolean recursive = true;
  int types, days, preset;
  long minBytes = 0;

  Tools(Main activity) {
    m = activity;
  }

  void history() {
    LinearLayout box = m.sheet("Folder history");
    if (!m.navx.forward.isEmpty())
      m.option(box, ic_arrow_forward, "Forward", () -> m.navx.history(false));
    if (m.navx.past.isEmpty()) m.hint(box, "Visited folders will appear here.");
    for (File f : m.navx.past)
      if (f.isDirectory()) m.option(box, ic_folder_open, m.title(f), () -> m.openDir(f));
  }

  void clip(String s) {
    m.getSystemService(ClipboardManager.class)
        .setPrimaryClip(ClipData.newPlainText("Lilac Files", s));
    m.toast("Copied");
  }

  void copyPath(File f) {
    clip(f.getPath());
  }

  void copyPaths(List<File> files) {
    StringJoiner line = new StringJoiner(" ");
    for (File file : files) {
      String path = file.getPath();
      if (path.contains("\n") || path.contains("\r")) {
        m.toast("A path contains a line break");
        return;
      }
      line.add("'" + path.replace("'", "'\\''") + "'");
      if (line.length() > 200000) {
        m.toast("Too many paths to copy at once");
        return;
      }
    }
    clip(line.toString());
  }

  static String hex(byte[] data) {
    StringBuilder s = new StringBuilder();
    String digits = "0123456789abcdef";
    for (byte b : data) s.append(digits.charAt((b & 255) >>> 4)).append(digits.charAt(b & 15));
    return s.toString();
  }

  static String[] hashes(File f, boolean all) throws Exception {
    Disk.safe(f);
    MessageDigest sha = MessageDigest.getInstance("SHA-256"),
        md5 = all ? MessageDigest.getInstance("MD5") : null;
    CRC32 crc = new CRC32();
    byte[] buf = new byte[131072];
    try (InputStream in = new FileInputStream(f)) {
      for (int n; (n = in.read(buf)) != -1; ) {
        if (Thread.interrupted()) throw new InterruptedIOException();
        Disk.checkpoint(0);
        sha.update(buf, 0, n);
        if (all) {
          md5.update(buf, 0, n);
          crc.update(buf, 0, n);
        }
      }
    }
    return new String[] {
      hex(sha.digest()),
      all ? hex(md5.digest()) : "",
      String.format(Locale.ROOT, "%08x", crc.getValue())
    };
  }

  void hash(File f) {
    LinearLayout b = m.sheet("Checksums");
    m.hint(b, "Reading " + f.getName() + "…");
    Dialog owner = m.dialog;
    m.images.submit(
        () -> {
          try {
            String[] values = hashes(f, true);
            m.ui.post(
                () -> {
                  if (m.dialog != owner) return;
                  b.removeViewAt(b.getChildCount() - 1);
                  for (int i = 0; i < 3; i++) {
                    String value = values[i];
                    m.option(
                        b,
                        ic_content_copy,
                        new String[] {"SHA-256", "MD5", "CRC32"}[i],
                        () -> clip(value));
                    m.hint(b, value);
                  }
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (m.dialog == owner) m.hint(b, m.error(e));
                });
          }
        });
  }

  boolean range(File end) {
    if (m.selected.isEmpty()) return false;
    File anchor = m.selected.iterator().next();
    if (anchor.equals(end)) return false;
    for (GridView grid : new GridView[] {m.listView, m.page == 1 ? m.navx.second : null}) {
      if (grid == null) continue;
      int a = -1, b = -1;
      for (int i = 0; i < grid.getCount(); i++) {
        Object item = grid.getItemAtPosition(i);
        if (anchor.equals(item)) a = i;
        if (end.equals(item)) b = i;
      }
      if (a < 0 || b < 0) continue;
      for (int i = Math.min(a, b); i <= Math.max(a, b); i++)
        m.selected.add((File) grid.getItemAtPosition(i));
      m.selectionChanged();
      return true;
    }
    return false;
  }

  void batch(List<File> files) {
    populateBatch(m.sheet("Selection"), files, false);
  }

  void populateBatch(LinearLayout l, List<File> files, boolean compact) {
    if (!compact) m.hint(l, "Organize");
    m.selectionFallbacks(l, files);
    m.option(l, ic_edit, "Batch rename", () -> rename(files, "File"));
    if (!Dock.contains(Dock.selectionOrder(m), 23)) {
      m.option(
          l,
          ic_folder_zip_fill,
          Modules.installed(m, Modules.ARCHIVES) ? "Create archive…" : "Compress to ZIP",
          () -> m.compress(files));
    }
    m.option(l, ic_tag_outline, "Tags", () -> m.organize.edit(files));
    if (m.page != 3)
      m.option(
          l,
          ic_add_to_home,
          m.getString(R.string.add_to_home_screen),
          () -> HomeShortcuts.pin(m, files));
    m.option(l, ic_copy_path, "Copy path", () -> copyPaths(files));
    if (Modules.installed(m, Modules.PDF)) {
      boolean allImages = true, allPdfs = true;
      for (File f : files) {
        if (!f.isFile() || Disk.kind(f) != 0) allImages = false;
        if (!f.isFile() || !Disk.ext(f).equals("pdf")) allPdfs = false;
      }
      if (!compact && (allImages || (allPdfs && files.size() >= 2))) m.hint(l, "PDF tools");
      if (allImages) m.option(l, ic_article_fill, "Images to PDF", () -> PdfTools.imagesToPdf(m, files));
      if (allPdfs && files.size() >= 2)
        m.option(l, ic_article_fill, "Merge PDFs", () -> PdfTools.mergePdfs(m, files));
    }
    if (!compact) m.hint(l, "Selection");
    if (m.page == 0 || m.selectionScope() != null)
      m.option(l, ic_select_all, "Invert selection", this::invert);
    m.option(l, ic_info, "Details", () -> SelectionDetails.show(m, files));
  }

  void invert() {
    if (m.page == 0) {
      m.selectRecent(true);
      return;
    }
    GridView scope = m.selectionScope();
    if (scope == null) return;
    for (int i = 0; i < scope.getCount(); i++) {
      File f = (File) scope.getItemAtPosition(i);
      if (!m.selected.remove(f)) m.selected.add(f);
    }
    m.selectionChanged();
  }

  void share(List<File> files) {
    try {
      if (files.size() > 100) {
        m.toast("Share up to 100 files at once");
        return;
      }
      ArrayList<android.net.Uri> list = new ArrayList<>();
      for (File f : files) {
        Disk.check(f.isFile(), "Select files only");
        list.add(Reader.grant(m, f));
      }
      Intent intent =
          new Intent(Intent.ACTION_SEND_MULTIPLE)
              .setType("*/*")
              .putParcelableArrayListExtra(Intent.EXTRA_STREAM, list);
      ClipData data = ClipData.newRawUri("Files", list.get(0));
      for (int i = 1; i < list.size(); i++) data.addItem(new ClipData.Item(list.get(i)));
      intent.setClipData(data);
      intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      m.startActivity(Intent.createChooser(intent, "Share files"));
    } catch (Exception e) {
      m.toast(m.error(e));
    }
  }

  void rename(List<File> files, String prefix) {
    new BatchRename(m, files).open(prefix);
  }

  void insights() {
    new StorageAnalyzer(m).open();
  }

  void duplicates() {
    new Duplicates(m).open();
  }
}
