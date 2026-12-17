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
  int kind = -1, days, preset;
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

  String filterText() {
    return (preset > 0 ? SearchIndex.labels[preset] + "  ·  " : "")
        + (days > 0 ? "Last " + days + " days  ·  " : "")
        + (recursive ? "" : "This folder  ·  ")
        + (kind < 0 ? "All types" : m.kinds[kind])
        + (minBytes > 0 ? "  ·  At least " + m.size(minBytes) : "");
  }

  void filters() {
    LinearLayout b = m.sheet("Search filters");
    m.option(
        b,
        recursive ? ic_folder_copy : ic_folder_open,
        recursive ? "Include subfolders" : "Only this folder",
        () -> {
          recursive = !recursive;
          m.prefs.edit().putBoolean("recursive", recursive).apply();
          m.render();
        });
    m.option(
        b,
        ic_refresh,
        "Reset filters",
        () -> {
          days = preset = 0;
          kind = -1;
          minBytes = 0;
          recursive = true;
          m.prefs.edit().putBoolean("recursive", true).apply();
          m.render();
        });
    m.hint(b, "Modified");
    for (int d : new int[] {0, 1, 7, 30, 365})
      m.option(
          b,
          days == d ? ic_check_circle_fill : ic_radio_button_unchecked,
          d == 0 ? "Any date" : d == 1 ? "Last 24 hours" : "Last " + d + " days",
          () -> {
            days = d;
            m.render();
          });
    m.hint(b, "File type");
    for (int i = -1; i < m.kinds.length; i++) {
      int n = i;
      m.option(
          b,
          n == kind ? ic_check_circle_fill : ic_radio_button_unchecked,
          i < 0 ? "All types" : m.kinds[i],
          () -> {
            kind = n;
            m.render();
          });
    }
    m.hint(b, "Minimum size");
    for (long n : new long[] {0, 1000000, 10000000, 100000000, 1000000000}) {
      m.option(
          b,
          minBytes == n ? ic_check_circle_fill : ic_radio_button_unchecked,
          n == 0 ? "Any size" : m.size(n),
          () -> {
            minBytes = n;
            m.render();
          });
    }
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
    LinearLayout l = m.sheet("Selection");
    if (m.page == 1) {
      m.option(l, ic_content_copy, "Copy", () -> m.chooseDestination(files, false));
      m.option(l, ic_delete, "Move to bin", () -> m.remove(files, false));
    }
    m.option(l, ic_folder_zip_fill, "Compress to ZIP", () -> m.compress(files));
    m.option(
        l,
        ic_edit,
        "Rename in sequence",
        () -> m.ask("Base name", "File", prefix -> rename(files, prefix)));
    m.option(l, ic_share, "Share files", () -> share(files));
    if (m.selectionScope() != null) m.option(l, ic_select_all, "Invert selection", this::invert);
  }

  void invert() {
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
    try {
      Disk.check(m.top(files).size() == files.size(), "Deselect nested files first.");
      ArrayList<File> targets = new ArrayList<>();
      int i = 0;
      for (File f : files) {
        int dot = f.getName().lastIndexOf('.');
        String ext = f.isFile() && dot > 0 ? f.getName().substring(dot) : "";
        File target =
            Disk.child(f.getParentFile(), prefix + String.format(Locale.ROOT, " %03d", ++i) + ext);
        Disk.check(!target.exists(), "Name already exists: " + target.getName());
        targets.add(target);
      }
      m.confirm(
          "Rename " + files.size() + " items?",
          files.get(0).getName()
              + " → "
              + targets.get(0).getName()
              + "\n…\n"
              + files.get(files.size() - 1).getName()
              + " → "
              + targets.get(targets.size() - 1).getName(),
          "Rename",
          () ->
              m.job(
                  () -> {
                    ArrayList<Undo.Change> changes = new ArrayList<>();
                    for (int n = 0; n < files.size(); n++) {
                      Disk.transfer(files.get(n), targets.get(n), true);
                      m.relink(files.get(n), targets.get(n));
                      changes.add(new Undo.Change(files.get(n), targets.get(n)));
                    }
                    m.undo.record("rename", changes);
                    return "Renamed " + files.size() + " items";
                  },
                  null));
    } catch (Exception e) {
      m.toast(m.error(e));
    }
  }

  void insights() {
    if (!m.all) {
      m.accessInfo();
      return;
    }
    m.homeIndex.request(m);
    LinearLayout b = m.sheet("Storage cleaner");
    m.hint(b, "Review files before moving them to the Bin. Categories can overlap.");
    m.option(b, ic_difference, "Exact duplicates", () -> new Duplicates(m, false, m.root).open());
    m.option(b, ic_image_fill, "Similar photos", () -> new Duplicates(m, true, m.root).open());
    m.hint(b, "Internal storage");
    for (int n = 1; n < SearchIndex.labels.length; n++) {
      int filter = n;
      LinearLayout row = m.add(b, m.row());
      m.pad(row, 14, 12);
      m.put(
          row,
          m.icon(new int[] {0, ic_storage, ic_download, lilac_badge, ic_article_fill}[n], m.accent),
          26,
          26,
          0);
      m.gap(row, 14);
      LinearLayout text = m.put(row, m.col(), 0, Main.WRAP, 1);
      m.add(text, m.one(SearchIndex.labels[n], 16, m.fg, true));
      m.add(text, m.label(SearchIndex.descriptions[n], 13, m.sub, false));
      TextView amount = m.put(row, m.label("…", 13, m.accent, true), Main.WRAP, Main.WRAP, 0);
      Dialog owner = m.dialog;
      amount.post(
          new Runnable() {
            public void run() {
              if (m.dialog != owner || m.isDestroyed()) return;
              HomeIndex.Result data = m.homeIndex.searchable;
              if (data == null) {
                amount.postDelayed(this, 250);
                return;
              }
              amount.setText(
                  data.index.counts[filter]
                      + " files"
                      + (filter == 4 ? "" : "\n" + m.size(data.index.totals[filter]))
                      + (data.limited ? "*" : ""));
            }
          });
      row.setContentDescription(SearchIndex.labels[n]);
      m.touch(
          row,
          m.panel,
          20,
          () -> {
            m.close();
            preset = filter;
            days = 0;
            kind = -1;
            minBytes = 0;
            recursive = true;
            m.prev = m.page;
            m.query = "";
            m.go(5);
          });
      m.gap(b, 5);
    }
    m.hint(b, "Long press to select files. * Partial results on very large storage volumes.");
  }

  void duplicates() {
    new Duplicates(m).open();
  }
}
