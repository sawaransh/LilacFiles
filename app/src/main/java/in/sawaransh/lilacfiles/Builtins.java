package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.pm.PackageInfo;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.Future;
import java.util.zip.*;

final class Builtins {
  final Main m;

  Builtins(Main m) {
    this.m = m;
  }

  boolean open(File f, ImageView source) {
    return openAs(f, Disk.ext(f), source);
  }

  boolean canOpenExtension(String ext, File f) {
    if (ext == null || ext.isEmpty()) return false;
    String x = ext.toLowerCase(Locale.ROOT);
    if (x.matches(
        "pdf|lzip|epub|cbz|md|markdown|mdx|svg|svgz|vcf|ics|pem|crt|cer|der|obj|stl"
            + "|zip|jar|tar|ttf|otf|db|sqlite|sqlite3|db3|gz|tgz|apk|apks|apkm|xapk")) return true;
    if (x.matches(OfficeLayout.EXT_REGEX)) return true;
    File probe = new File("sample." + x);
    int k = Disk.fileKind(probe);
    if (k >= 0 && k <= 2) return true;
    return DocumentActivity.textFile(probe) && (f == null || f.length() <= DocumentActivity.LIMIT);
  }

  boolean openAs(File f, String ext, ImageView source) {
    try {
      Disk.safe(f);
      Disk.check(m.valid(f) && f.isFile(), "File unavailable");
      String x = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
      if (x.equals("pdf")) preview(f, 0);
      else if (x.equals("lzip") || EncryptedArchive.isEncrypted(f)) extractEncrypted(f);
      else if (x.equals("epub")) ExtraViewers.showEpub(m, f);
      else if (x.equals("cbz")) ExtraViewers.showComic(m, f);
      else if (x.matches("md|markdown|mdx")) ExtraViewers.showMarkdown(m, f);
      else if (x.matches("svg|svgz")) ExtraViewers.showSvg(m, f);
      else if (x.equals("vcf")) ExtraViewers.showVcard(m, f);
      else if (x.equals("ics")) ExtraViewers.showCalendar(m, f);
      else if (x.matches("pem|crt|cer|der")) ExtraViewers.showCertificate(m, f);
      else if (x.matches("obj|stl")) ExtraViewers.show3dModel(m, f);
      else if (x.matches("apks|apkm|xapk")) SplitApkInstaller.show(m, f);
      else if (x.matches("zip|jar")) archive(f, "");
      else if (x.equals("tar") || TarArchive.isTar(f)) tarArchive(f);
      else if (x.matches("ttf|otf")) font(f);
      else if (x.matches("db|sqlite|sqlite3|db3")) new Tables(m).browse(f, null, 0);
      else if (x.matches("gz|tgz"))
        m.confirm(
            "Decompress GZIP?",
            f.getName() + " will be expanded next to the original file.",
            "Decompress",
            () -> gzip(f, true));
      else if (x.equals("apk")) m.installApk(f);
      else if (x.matches(OfficeLayout.EXT_REGEX)) Documents.text(m, f);
      else {
        int kind = Disk.fileKind(new File("sample." + x));
        if (kind == 0 || kind == 1) {
          if (kind == 1 && MusicService.current != null) MusicService.current.pause();
          new MediaStage(m, f, source).launch();
        } else if (kind == 2) {
          m.music.open(f);
        } else if (DocumentActivity.textFile(new File("sample." + x))
            && f.length() <= DocumentActivity.LIMIT) {
          m.edit(f, false);
        } else {
          return false;
        }
      }
    } catch (Exception e) {
      m.toast(m.error(e));
    }
    return true;
  }

  void gzip(File f, boolean decode) {
    m.transfer(
        "GZIP",
        () -> "Created " + Disk.gzip(f, decode).getName(),
        () -> m.openDir(f.getParentFile()));
  }

  void external(LinearLayout b, File f) {
    m.option(b, ic_open_in_new, "Open with another app", () -> m.external(f, false));
  }

  void font(File f) {
    LinearLayout box = m.sheet(f.getName());
    external(box, f);
    try {
      Typeface face = Typeface.createFromFile(f);
      for (int i : new int[] {46, 27, 18, 14}) {
        TextView sample =
            m.add(
                box,
                m.label(
                    i == 46 ? "Aa 09" : "The quick brown fox jumps over the lazy dog.\n1234567890",
                    i,
                    m.fg,
                    false));
        sample.setTypeface(face);
        m.pad(sample, 10, 14);
      }
    } catch (Exception e) {
      m.hint(box, "Unable to load font");
    }
  }

  void apk(File f) {
    LinearLayout box = m.sheet(f.getName());
    Dialog owner = m.dialog;
    m.option(box, ic_android, "Install app", () -> m.installApk(f));
    external(box, f);
    m.option(box, ic_folder_zip, "Browse package contents", () -> archive(f, ""));
    m.option(box, ic_fingerprint, "Checksums", () -> m.tools.hash(f));
    m.images.submit(
        () -> {
          try {
            PackageInfo p =
                m.getPackageManager()
                    .getPackageArchiveInfo(
                        f.getPath(), android.content.pm.PackageManager.GET_PERMISSIONS);
            Disk.check(p != null, "Unable to read this package");
            m.ui.post(
                () -> {
                  if (owner != m.dialog) return;
                  m.hint(
                      box,
                      p.packageName
                          + "\nVersion "
                          + p.versionName
                          + "  ·  "
                          + p.getLongVersionCode());
                  if (p.applicationInfo != null)
                    m.hint(
                        box,
                        "Minimum SDK "
                            + p.applicationInfo.minSdkVersion
                            + "  ·  Target SDK "
                            + p.applicationInfo.targetSdkVersion);
                  if (p.requestedPermissions != null)
                    m.hint(
                        box,
                        "Declared permissions\n\n" + String.join("\n", p.requestedPermissions));
                });
          } catch (Exception e) {
            error(owner, box, e);
          }
        });
  }

  void error(Dialog owner, LinearLayout b, Throwable e) {
    m.ui.post(
        () -> {
          if (m.dialog == owner)
            m.hint(b, e.getMessage() == null ? "Unable to open this file" : e.getMessage());
        });
  }

  void hex(File f, long offset) {
    LinearLayout b = m.sheet(f.getName());
    try (RandomAccessFile io = new RandomAccessFile(f, "r")) {
      io.seek(offset);
      byte[] chunk = new byte[512];
      int n = io.read(chunk);
      LinearLayout nav = m.add(b, m.row());
      if (offset > 0) m.button(nav, ic_chevron_left, "Previous bytes", () -> hex(f, offset - 512));
      m.put(nav, m.label("Byte " + offset + " of " + io.length(), 14, m.sub, false), 0, WRAP, 1);
      if (offset + 512 < io.length())
        m.button(nav, ic_chevron_right, "Next bytes", () -> hex(f, offset + 512));
      StringBuilder text = new StringBuilder();
      for (int i = 0; i < n; i += 8) {
        text.append(String.format(Locale.ROOT, "%08X  ", offset + i));
        for (int j = i; j < i + 8; j++)
          text.append(j < n ? String.format(Locale.ROOT, "%02X ", chunk[j]) : "   ");
        text.append(" ");
        for (int j = i; j < Math.min(i + 8, n); j++)
          text.append(chunk[j] >= 32 && chunk[j] < 127 ? (char) chunk[j] : '.');
        text.append('\n');
      }
      HorizontalScrollView sc = m.add(b, new HorizontalScrollView(m));
      TextView v = m.label(text.toString(), 12, m.fg, false);
      v.setTypeface(Typeface.MONOSPACE);
      v.setTextIsSelectable(true);
      sc.addView(v);
    } catch (Exception e) {
      m.hint(b, m.error(e));
    }
  }

  void tarArchive(File f) {
    LinearLayout b = m.sheet(f.getName());
    Dialog owner = m.dialog;
    m.option(b, ic_unarchive, "Extract all", () -> m.extract(f));
    m.option(
        b,
        ic_folder_open,
        "Extract to…",
        () -> Folders.choose(m, "Extract to", "Extract here", dest -> m.extractTo(f, dest)));
    external(b, f);
    TextView status = m.add(b, m.label("Reading archive…", 14, m.sub, false));
    m.pad(status, 10, 10);
    m.images.submit(
        () -> {
          try {
            TreeMap<String, Long> entries = TarArchive.list(f);
            m.ui.post(
                () -> {
                  if (m.dialog != owner) return;
                  b.removeView(status);
                  if (entries.isEmpty()) {
                    m.hint(b, "Empty archive");
                    return;
                  }
                  int shown = 0;
                  for (Map.Entry<String, Long> e : entries.entrySet()) {
                    if (++shown > 120) {
                      m.hint(b, "Showing first 120 of " + entries.size() + " entries.");
                      break;
                    }
                    String name = e.getKey();
                    boolean isDir = name.endsWith("/");
                    m.hint(b, (isDir ? "[DIR] " : "") + name + (isDir ? "" : "  ·  " + m.size(e.getValue())));
                  }
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (m.dialog == owner) status.setText(m.error(e));
                });
          }
        });
  }

  void promptPdfPassword(File file, int initial, boolean wrong) {
    if (android.os.Build.VERSION.SDK_INT < 35) {
      m.toast("Password-protected PDFs require Android 15 or newer in the built-in reader.");
      return;
    }
    LinearLayout b = m.sheet("Password-protected PDF");
    m.hint(b, wrong ? "Incorrect password. Try again." : "Enter the password to open " + file.getName());
    EditText pw = m.put(b, new EditText(m), MATCH, 48, 0);
    pw.setHint("PDF password");
    pw.setTextColor(m.fg);
    pw.setHintTextColor(m.sub);
    pw.setTextSize(15);
    pw.setBackground(m.shape(m.raised, 18));
    m.pad(pw, 14, 0);
    pw.setSingleLine(true);
    pw.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
    m.gap(b, 12);
    m.add(
        b,
        m.pill(
            ic_lock_fill,
            "Unlock PDF",
            m.accent,
            m.onAccent,
            () -> {
              String p = pw.getText().toString();
              if (p.isEmpty()) {
                pw.setError("Enter password");
                return;
              }
              preview(file, initial, p);
            }));
  }

  void archive(File f, String prefix) {
    archive(f, prefix, 0);
  }

  void archive(File f, String prefix, int page) {
    LinearLayout b = m.sheet(prefix.isEmpty() ? f.getName() : prefix);
    Dialog owner = m.dialog;
    if (!prefix.isEmpty())
      m.option(
          b,
          ic_arrow_upward,
          "Parent folder",
          () -> archive(f, prefix.substring(0, prefix.lastIndexOf('/', prefix.length() - 2) + 1)));
    else {
      m.option(b, ic_unarchive, "Extract all", () -> m.extract(f));
      m.option(
          b,
          ic_folder_open,
          "Extract to…",
          () -> Folders.choose(m, "Extract to", "Extract here", dest -> m.extractTo(f, dest)));
      external(b, f);
    }
    TextView status = m.add(b, m.label("Reading archive…", 14, m.sub, false));
    m.pad(status, 10, 10);
    m.images.submit(
        () -> {
          try (ZipFile z = new ZipFile(f)) {
            TreeMap<String, Long> names = new TreeMap<>();
            Enumeration<? extends ZipEntry> en = z.entries();
            int count = 0;
            while (en.hasMoreElements()) {
              Disk.check(++count <= 100000, "Too many entries to display");
              ZipEntry entry = en.nextElement();
              String name = entry.getName();
              if (!name.startsWith(prefix) || name.equals(prefix)) continue;
              String sub = name.substring(prefix.length());
              int slash = sub.indexOf('/');
              if (slash < 0) names.put(sub, entry.getSize());
              else names.put(sub.substring(0, slash + 1), -1L);
            }
            m.ui.post(
                () -> {
                  if (owner != m.dialog) return;
                  status.setText(names.size() + " items  ·  Page " + (page + 1));
                  if (page > 0)
                    m.option(
                        b, ic_chevron_left, "Previous page", () -> archive(f, prefix, page - 1));
                  int i = 0;
                  for (String name : names.keySet()) {
                    if (i++ < 100 * page) continue;
                    if (i > 100 * (page + 1)) {
                      m.option(
                          b, ic_chevron_right, "Next page", () -> archive(f, prefix, page + 1));
                      break;
                    }
                    if (name.endsWith("/"))
                      m.option(b, ic_folder_fill, name, () -> archive(f, prefix + name));
                    else {
                      long bytes = names.get(name);
                      boolean pdf = name.toLowerCase(Locale.ROOT).endsWith(".pdf");
                      m.option(
                          b,
                          pdf ? ic_picture_as_pdf_fill : ic_description_fill,
                          name,
                          () -> entry(f, prefix, name, bytes, pdf));
                    }
                  }
                });
          } catch (Exception e) {
            error(owner, b, e);
          }
        });
  }

  void entry(File archive, String prefix, String name, long bytes, boolean pdf) {
    LinearLayout b = m.sheet(name);
    m.hint(b, m.size(bytes) + "  ·  " + archive.getName());
    if (Documents.office.containsKey(Disk.ext(new File(name)))) {
      m.hint(b, "Extract and open saves a copy next to the archive.");
      m.option(
          b,
          ic_open_in_new,
          "Extract and open",
          () -> {
            File[] extracted = new File[1];
            m.transfer(
                "Extracting",
                () -> {
                  extracted[0] =
                      Disk.extractEntry(
                          archive, prefix, name, archive.getParentFile(), 2147483648L);
                  return "Extracted " + extracted[0].getName();
                },
                () -> {
                  if (extracted[0] != null) m.open(extracted[0]);
                });
          });
    }
    if (pdf)
      m.option(
          b,
          ic_picture_as_pdf_fill,
          "Read PDF",
          () -> {
            LinearLayout opening = m.sheet("Opening PDF…");
            Dialog owner = m.dialog;
            m.images.submit(
                () -> {
                  File temp = null;
                  try {
                    temp =
                        java.nio.file.Files.createTempDirectory(m.getCacheDir().toPath(), "reader-")
                            .toFile()
                            .getCanonicalFile();
                    File file = Disk.extractEntry(archive, prefix, name, temp, 268435456L);
                    File directory = temp;
                    Runnable clean =
                        () -> {
                          file.delete();
                          directory.delete();
                        };
                    m.ui.post(
                        () -> {
                          if (m.dialog != owner || m.isDestroyed()) {
                            clean.run();
                            return;
                          }
                          new Book(file, 0, clean);
                        });
                  } catch (Exception error) {
                    if (temp != null) temp.delete();
                    error(owner, opening, error);
                  }
                });
          });
    m.option(
        b,
        ic_unarchive,
        "Extract",
        () ->
            m.transfer(
                "Extracting",
                () ->
                    "Extracted "
                        + Disk.extractEntry(
                                archive, prefix, name, archive.getParentFile(), 2147483648L)
                            .getName(),
                () -> m.openDir(archive.getParentFile())));
    m.option(
        b,
        ic_folder_open,
        "Extract to…",
        () ->
            Folders.choose(
                m,
                "Extract to",
                "Extract here",
                dest ->
                    m.transfer(
                        "Extracting",
                        () ->
                            "Extracted "
                                + Disk.extractEntry(archive, prefix, name, dest, 2147483648L)
                                    .getName(),
                        () -> m.reveal(dest))));
    m.option(b, ic_arrow_back, "Back to archive", () -> archive(archive, prefix));
  }

  LinearLayout fullscreen(File f) {
    m.close();
    Dialog d = m.dialog = new Dialog(m, android.R.style.Theme_Material_Light_NoActionBar);
    Window w = d.getWindow();
    w.setDecorFitsSystemWindows(false);
    w.setBackgroundDrawable(new ColorDrawable(m.panel));
    LinearLayout box = m.col();
    box.setOnApplyWindowInsetsListener(
        (v, i) -> {
          Insets a =
              i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          v.setPadding(a.left, a.top, a.right, a.bottom);
          return i;
        });
    previewHeader(m.add(box, m.row()), f);
    d.setContentView(box);
    w.setLayout(MATCH, MATCH);
    d.show();
    m.systemBars(w);
    return box;
  }

  void previewHeader(LinearLayout bar, File f) {
    bar.removeAllViews();
    m.button(bar, ic_arrow_back, "Close", m::close);
    m.put(bar, m.one(f.getName(), 16, m.fg, true), 0, WRAP, 1);
    m.button(bar, ic_share, "Share", () -> m.external(f, true));
    m.button(bar, ic_open_in_new, "Open with", () -> m.external(f, false));
  }

  void extractEncrypted(File f) {
    LinearLayout b = m.sheet("Unlock encrypted archive");
    m.hint(b, f.getName());
    EditText pw = m.put(b, new EditText(m), MATCH, 48, 0);
    pw.setHint("Password");
    pw.setTextColor(m.fg);
    pw.setHintTextColor(m.sub);
    pw.setTextSize(15);
    pw.setBackground(m.shape(m.raised, 18));
    m.pad(pw, 14, 0);
    pw.setSingleLine(true);
    pw.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
    m.gap(b, 12);
    m.add(
        b,
        m.pill(
            ic_lock_fill,
            "Decrypt & extract",
            m.accent,
            m.onAccent,
            () -> {
              char[] password = pw.getText().toString().toCharArray();
              if (password.length == 0) {
                pw.setError("Enter password");
                return;
              }
              File parent = f.getParentFile();
              File[] out = new File[1];
              m.transfer(
                  "Decrypting archive",
                  () -> {
                    String base = f.getName().replaceAll("(?i)\\.lzip$", "");
                    File dest = out[0] = Disk.unique(parent, base);
                    EncryptedArchive.extractAll(f, dest, password);
                    Arrays.fill(password, '\0');
                    return "Extracted to " + dest.getName();
                  },
                  () -> m.reveal(out[0]));
            }));
  }

  void preview(File file, int initial) {
    preview(file, initial, null);
  }

  void preview(File file, int initial, String password) {
    new Book(file, initial, null, password);
  }

  final class Book {
    final File file;
    final Dialog owner;
    final Zoom canvas;
    final SeekBar seek;
    final TextView counter;
    final ImageView previous, next;
    final String key;
    final java.util.concurrent.ExecutorService worker =
        java.util.concurrent.Executors.newSingleThreadExecutor();
    final android.util.LruCache<Integer, Bitmap> cache =
        new android.util.LruCache<Integer, Bitmap>(32 * 1024 * 1024) {
          protected int sizeOf(Integer page, Bitmap image) {
            return image.getAllocationByteCount();
          }
        };
    PdfRenderer renderer;
    int index = -1, count, initial;
    String password;
    boolean closed;

    Book(File f, int initial, Runnable cleanup) {
      this(f, initial, cleanup, null);
    }

    Book(File f, int initial, Runnable cleanup, String password) {
      file = f;
      this.initial = initial;
      this.password = password;
      key =
          "pdf."
              + UUID.nameUUIDFromBytes(
                  (f.getPath() + ":" + f.lastModified() + ":" + f.length())
                      .getBytes(java.nio.charset.StandardCharsets.UTF_8));
      LinearLayout box = fullscreen(f);
      owner = m.dialog;
      canvas = m.put(box, new Zoom(), MATCH, 0, 1);
      canvas.setBackgroundColor(m.dark ? m.bg : m.raised);
      LinearLayout controls = m.add(box, m.col());
      m.pad(controls, 12, 6);
      LinearLayout track = m.add(controls, m.row());
      counter = m.put(track, m.one("Opening…", 13, m.onChip, true), 96, 42, 0);
      counter.setGravity(Gravity.CENTER);
      m.touch(counter, m.chip, 22, this::jump);
      counter.setContentDescription("Go to page");
      seek = m.put(track, new SeekBar(m), 0, 48, 1);
      seek.setContentDescription("Page");
      seek.setEnabled(false);
      seek.setProgressTintList(android.content.res.ColorStateList.valueOf(m.accent));
      seek.setThumbTintList(android.content.res.ColorStateList.valueOf(m.accent));
      seek.setOnSeekBarChangeListener(
          new SeekBar.OnSeekBarChangeListener() {
            boolean dragging;

            public void onStartTrackingTouch(SeekBar v) {
              dragging = true;
            }

            public void onProgressChanged(SeekBar v, int page, boolean user) {
              if (user) {
                if (dragging) counter.setText((page + 1) + " / " + count);
                else show(page);
              }
            }

            public void onStopTrackingTouch(SeekBar v) {
              dragging = false;
              show(v.getProgress());
            }
          });
      LinearLayout bar = m.put(controls, m.row(), MATCH, 52, 0);
      bar.setGravity(Gravity.CENTER);
      bar.setBackground(m.shape(m.raised, 28));
      canvas.prev = () -> show(index - 1);
      canvas.next = () -> show(index + 1);
      previous = m.button(bar, ic_chevron_left, "Previous", canvas.prev);
      m.button(bar, ic_zoom_out, "Zoom out", () -> canvas.smoothZoom(.67f));
      m.button(bar, ic_zoom_in, "Zoom in", () -> canvas.smoothZoom(1.5f));
      m.button(bar, ic_rotate_right, "Rotate", canvas::rotate);
      next = m.button(bar, ic_chevron_right, "Next", canvas.next);
      owner.setOnDismissListener(
          dialog -> {
            closed = true;
            if (canvas.task != null) canvas.task.cancel(false);
            worker.execute(
                () -> {
                  cache.evictAll();
                  if (renderer != null) renderer.close();
                  if (cleanup != null) cleanup.run();
                });
            worker.shutdown();
            if (m.dialog == owner) m.dialog = null;
          });
      show(cleanup == null ? m.prefs.getInt(key, initial) : initial);
    }

    void jump() {
      if (count < 2) return;
      EditText input = new EditText(m);
      input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
      input.setText(Integer.toString(index + 1));
      input.selectAll();
      android.app.AlertDialog popup =
          new android.app.AlertDialog.Builder(m)
              .setTitle("Page 1 – " + count)
              .setView(input)
              .setNegativeButton("Cancel", null)
              .setPositiveButton("Go", null)
              .show();
      popup
          .getButton(-1)
          .setOnClickListener(
              v -> {
                int page = 0;
                try {
                  page = Integer.parseInt(input.getText().toString());
                } catch (NumberFormatException ignored) {
                }
                if (page < 1 || page > count) {
                  input.setError("Choose a page from 1 to " + count);
                  return;
                }
                popup.dismiss();
                show(page - 1);
              });
    }

    void show(int requested) {
      if (closed || requested < 0 || (count > 0 && requested >= count)) return;
      if (canvas.task != null) canvas.task.cancel(false);
      int ticket = ++canvas.request;
      canvas.task =
          worker.submit(
              () -> {
                try {
                  if (renderer == null) {
                    ParcelFileDescriptor fd =
                        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
                    try {
                      if (password != null && android.os.Build.VERSION.SDK_INT >= 35) {
                        android.graphics.pdf.LoadParams params =
                            new android.graphics.pdf.LoadParams.Builder()
                                .setPassword(password)
                                .build();
                        renderer = new PdfRenderer(fd, params);
                      } else {
                        renderer = new PdfRenderer(fd);
                      }
                    } catch (SecurityException locked) {
                      fd.close();
                      m.ui.post(
                          () -> {
                            if (closed || owner != m.dialog) return;
                            promptPdfPassword(file, initial, password != null);
                          });
                      return;
                    } catch (Throwable failure) {
                      fd.close();
                      throw failure;
                    }
                  }
                  int pages = renderer.getPageCount();
                  Disk.check(pages > 0, "Empty PDF");
                  int page = Math.min(requested, pages - 1);
                  Bitmap found = cache.get(page);
                  if (found == null) {
                    try (PdfRenderer.Page p = renderer.openPage(page)) {
                      float scale = 2400f / Math.max(p.getWidth(), p.getHeight());
                      found =
                          Bitmap.createBitmap(
                              Math.max(1, Math.round(p.getWidth() * scale)),
                              Math.max(1, Math.round(p.getHeight() * scale)),
                              Bitmap.Config.ARGB_8888);
                      found.eraseColor(Color.WHITE);
                      p.render(found, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                      cache.put(page, found);
                    }
                  }
                  Bitmap image = found;
                  m.ui.post(
                      () -> {
                        if (closed || owner != m.dialog || ticket != canvas.request) return;
                        int direction = index < 0 ? 0 : Integer.compare(page, index);
                        index = page;
                        count = pages;
                        seek.setMax(count - 1);
                        seek.setEnabled(count > 1);
                        seek.setProgress(index);
                        counter.setText((index + 1) + " / " + count);
                        previous.setEnabled(index > 0);
                        previous.setAlpha(index > 0 ? 1f : .35f);
                        next.setEnabled(index + 1 < count);
                        next.setAlpha(index + 1 < count ? 1f : .35f);
                        canvas.reset();
                        canvas.setImageBitmap(image);
                        canvas.setContentDescription("Page " + (index + 1) + " of " + count);
                        if (direction != 0) Motion.enter(canvas, m.dp(24 * direction), 0);
                        if (!file.toPath().startsWith(m.getCacheDir().toPath()))
                          m.prefs.edit().putInt(key, index).apply();
                      });
                } catch (Exception | LinkageError | OutOfMemoryError error) {
                  m.ui.post(
                      () -> {
                        if (closed || owner != m.dialog || ticket != canvas.request) return;
                        LinearLayout b = m.sheet("Preview unavailable");
                        m.hint(b, "Check that the PDF is readable and not password protected.");
                        if (m.valid(file)) external(b, file);
                      });
                }
              });
    }
  }

  final class Zoom extends ImageView {
    Future<?> task;
    int request;
    ValueAnimator zoomAnimation, rotation;
    float factor = 1, x, y, angle;
    Runnable next = () -> {}, prev = () -> {};

    Zoom() {
      super(m);
      setScaleType(ScaleType.FIT_CENTER);
    }

    void reset() {
      if (zoomAnimation != null) zoomAnimation.cancel();
      if (rotation != null) rotation.cancel();
      x = y = angle = 0;
      factor = 1;
    }

    void smoothZoom(float scale) {
      if (zoomAnimation != null) zoomAnimation.cancel();
      float target = Math.min(8, Math.max(1, factor * scale));
      float start = factor, startX = x, startY = y;
      zoomAnimation = ValueAnimator.ofFloat(0, 1);
      zoomAnimation.setDuration(200);
      zoomAnimation.setInterpolator(Motion.EASE);
      zoomAnimation.addUpdateListener(
          a -> {
            float t = (float) a.getAnimatedValue();
            factor = start + t * (target - start);
            if (target == 1) {
              x = startX * (1 - t);
              y = startY * (1 - t);
            }
            invalidate();
          });
      zoomAnimation.start();
    }

    void rotate() {
      if (rotation != null) rotation.end();
      smoothZoom(.1f);
      rotation = ValueAnimator.ofFloat(angle, angle + 90);
      rotation.setInterpolator(Motion.EASE);
      rotation.setDuration(225);
      rotation.addUpdateListener(
          a -> {
            angle = (float) a.getAnimatedValue();
            invalidate();
          });
      rotation.start();
    }

    void zoom(float scale) {
      factor = Math.min(8, Math.max(1, factor * scale));
      if (factor == 1) x = y = 0;
      invalidate();
    }

    ScaleGestureDetector pinch =
        new ScaleGestureDetector(
            m,
            new ScaleGestureDetector.SimpleOnScaleGestureListener() {
              public boolean onScale(ScaleGestureDetector d) {
                zoom(d.getScaleFactor());
                return true;
              }
            });
    GestureDetector drag =
        new GestureDetector(
            m,
            new GestureDetector.SimpleOnGestureListener() {
              public boolean onDown(MotionEvent e) {
                return true;
              }

              public boolean onDoubleTap(MotionEvent e) {
                smoothZoom(factor > 1 ? .1f : 2.5f);
                return true;
              }

              public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (factor > 1 && !pinch.isInProgress()) {
                  float w = getWidth() * (factor - 1) / 2, h = getHeight() * (factor - 1) / 2;
                  x = Math.min(w, Math.max(-w, x - dx));
                  y = Math.min(h, Math.max(-h, y - dy));
                  invalidate();
                }
                return true;
              }

              public boolean onFling(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (factor == 1 && Math.abs(dx) > Math.max(m.dp(240), Math.abs(dy) * 1.5))
                  (dx < 0 ? next : prev).run();
                return true;
              }
            });

    public boolean onTouchEvent(MotionEvent e) {
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN && zoomAnimation != null)
        zoomAnimation.cancel();
      pinch.onTouchEvent(e);
      drag.onTouchEvent(e);
      return true;
    }

    protected void onDraw(Canvas c) {
      c.save();
      c.translate(x, y);
      float scale = factor;
      if (angle % 180 != 0 && getDrawable() != null) {
        float w = getDrawable().getIntrinsicWidth(), h = getDrawable().getIntrinsicHeight();
        float sin = (float) Math.abs(Math.sin(Math.toRadians(angle)));
        float cos = (float) Math.abs(Math.cos(Math.toRadians(angle)));
        scale *=
            Math.min(getWidth() / (cos * w + sin * h), getHeight() / (cos * h + sin * w))
                / Math.min(getWidth() / w, getHeight() / h);
      }
      c.scale(scale, scale, getWidth() / 2f, getHeight() / 2f);
      c.rotate(angle, getWidth() / 2f, getHeight() / 2f);
      super.onDraw(c);
      c.restore();
    }
  }
}
