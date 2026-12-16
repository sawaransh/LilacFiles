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
  VideoView playing;

  Builtins(Main m) {
    this.m = m;
  }

  boolean open(File f, ImageView source) {
    try {
      Disk.safe(f);
      Disk.check(m.valid(f) && f.isFile(), "File unavailable");
      String x = Disk.ext(f);
      if (x.equals("pdf")) preview(f, 0);
      else if (x.matches("zip|jar|cbz|epub")) archive(f, "");
      else if (x.matches("ttf|otf")) font(f);
      else if (x.matches("db|sqlite|sqlite3|db3")) new Tables(m).browse(f, null, 0);
      else if (x.matches("gz|tgz"))
        m.confirm(
            "Decompress GZIP?",
            f.getName() + " will be expanded next to the original file.",
            "Decompress",
            () -> gzip(f, true));
      else if (x.equals("apk")) apk(f);
      else if (Disk.kind(f) == 0 || Disk.kind(f) == 1) new MediaStage(m, f, source).launch();
      else if (Disk.kind(f) == 2) media(f);
      else return false;
    } catch (Exception e) {
      m.toast(m.error(e));
    }
    return true;
  }

  void gzip(File f, boolean decode) {
    m.job(() -> "Created " + Disk.gzip(f, decode).getName(), () -> m.openDir(f.getParentFile()));
  }

  void stop() {
    if (playing != null) playing.stopPlayback();
    playing = null;
  }

  void pause() {
    if (playing != null && playing.isPlaying()) playing.pause();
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
      external(b, f);
      m.option(b, ic_unarchive, "Extract all", () -> m.extract(f));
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
                    else
                      m.option(
                          b,
                          ic_description_fill,
                          name,
                          () ->
                              m.confirm(
                                  "Extract file?",
                                  name
                                      + "\n"
                                      + m.size(names.get(name))
                                      + "  ·  To "
                                      + m.title(f.getParentFile()),
                                  "Extract",
                                  () ->
                                      m.job(
                                          () -> {
                                            try (ZipFile zip = new ZipFile(f)) {
                                              ZipEntry entry = zip.getEntry(prefix + name);
                                              Disk.check(entry != null, "Entry is unavailable");
                                              File out = Disk.unique(f.getParentFile(), name);
                                              try (CheckedInputStream in =
                                                  new CheckedInputStream(
                                                      zip.getInputStream(entry), new CRC32())) {
                                                Disk.write(in, out, 2147483648L);
                                                if (out.length() != entry.getSize()
                                                    || in.getChecksum().getValue()
                                                        != entry.getCrc()) {
                                                  out.delete();
                                                  throw new IOException("Corrupt ZIP entry");
                                                }
                                              }
                                              return "Extracted " + out.getName();
                                            }
                                          },
                                          () -> m.openDir(f.getParentFile()))));
                  }
                });
          } catch (Exception e) {
            error(owner, b, e);
          }
        });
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

  void media(File f) throws Exception {
    android.net.Uri uri = Reader.grant(m, f);
    stop();
    LinearLayout box = fullscreen(f);
    Dialog owner = m.dialog;
    FrameLayout stage = m.put(box, new FrameLayout(m), MATCH, 0, 1);
    stage.setBackgroundColor(m.navx.pref("wideMedia", true) ? Color.BLACK : m.bg);
    VideoView player = playing = new VideoView(m);
    stage.addView(player, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
    if (Disk.kind(f) == 2) {
      ImageView art = m.icon(ic_music_note_fill, m.accent);
      art.setBackground(m.shape(m.chip, 40));
      m.pad(art, 32, 32);
      stage.addView(art, new FrameLayout.LayoutParams(m.dp(146), m.dp(146), Gravity.CENTER));
    }
    SeekBar seek = m.put(box, new SeekBar(m), MATCH, 46, 0);
    LinearLayout bar = m.add(box, m.row());
    bar.setGravity(Gravity.CENTER);
    TextView clock = m.put(bar, m.one("Loading…", 14, m.sub, false), WRAP, WRAP, 0);
    m.button(
        bar,
        ic_replay_10,
        "Back 10 seconds",
        () -> player.seekTo(Math.max(0, player.getCurrentPosition() - 10000)));
    ImageView play =
        m.button(
            bar,
            ic_play_arrow,
            "Play",
            () -> {
              if (player.isPlaying()) player.pause();
              else player.start();
            });
    play.setBackground(m.shape(m.chip, 24));
    play.setColorFilter(m.onChip);
    play.setEnabled(false);
    m.button(
        bar,
        ic_forward_10,
        "Forward 10 seconds",
        () -> player.seekTo(Math.min(player.getDuration(), player.getCurrentPosition() + 10000)));
    seek.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int value, boolean user) {
            if (user && !s.isPressed()) player.seekTo(value);
          }

          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {
            player.seekTo(s.getProgress());
          }
        });
    owner.setOnDismissListener(
        x -> {
          player.stopPlayback();
          if (playing == player) playing = null;
          if (owner == m.dialog) m.dialog = null;
        });
    player.setOnErrorListener(
        (mp, what, extra) -> {
          if (m.dialog == owner) {
            LinearLayout b = m.sheet("Playback unavailable");
            m.hint(b, "The device couldn't decode this file.");
            external(b, f);
          }
          return true;
        });
    player.setOnPreparedListener(
        mp -> {
          if (m.dialog != owner) return;
          seek.setMax(Math.max(0, player.getDuration()));
          play.setEnabled(true);
          player.start();
          m.ui.post(
              new Runnable() {
                public void run() {
                  if (m.dialog != owner) return;
                  boolean running = player.isPlaying();
                  if (play.isActivated() != running) {
                    play.setActivated(running);
                    play.setImageResource(running ? ic_pause : ic_play_arrow);
                    play.setContentDescription(running ? "Pause" : "Play");
                    play.setTooltipText(play.getContentDescription());
                  }
                  int time = player.getCurrentPosition();
                  if (!seek.isPressed()) seek.setProgress(time);
                  clock.setText(
                      android.text.format.DateUtils.formatElapsedTime(seek.getProgress() / 1000)
                          + " / "
                          + android.text.format.DateUtils.formatElapsedTime(seek.getMax() / 1000));
                  m.ui.postDelayed(this, 200);
                }
              });
        });
    player.setVideoURI(uri);
  }

  void preview(File f, int page) {
    LinearLayout box = fullscreen(f);
    Dialog owner = m.dialog;
    Zoom canvas = m.put(box, new Zoom(), MATCH, 0, 1);
    canvas.setBackgroundColor(m.navx.pref("wideMedia", true) ? Color.BLACK : m.bg);
    LinearLayout bar = m.add(box, m.row());
    bar.setGravity(Gravity.CENTER);
    bar.setMinimumHeight(m.dp(52));
    m.pad(bar, 8, 0);
    TextView status = m.put(bar, m.one("Loading…", 14, m.sub, false), 0, WRAP, 1);
    status.setGravity(Gravity.CENTER);
    owner.setOnDismissListener(
        d -> {
          if (canvas.task != null) canvas.task.cancel(true);
          if (m.dialog == owner) m.dialog = null;
        });
    showPage(f, page, owner, canvas, bar, status, 0);
  }

  void showPage(
      File f,
      int page,
      Dialog owner,
      Zoom canvas,
      LinearLayout bar,
      TextView status,
      int direction) {
    if (canvas.task != null) canvas.task.cancel(true);
    int ticket = ++canvas.request;
    status.setText("Loading…");
    canvas.task =
        m.images.submit(
            () -> {
              try {
                Bitmap image;

                int index, count;
                {
                  try (ParcelFileDescriptor fd =
                          ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                      PdfRenderer renderer = new PdfRenderer(fd);
                      PdfRenderer.Page p = renderer.openPage(page)) {
                    index = page;
                    count = renderer.getPageCount();
                    float scale = 2500f / Math.max(p.getWidth(), p.getHeight());
                    image =
                        Bitmap.createBitmap(
                            Math.max(1, Math.round(p.getWidth() * scale)),
                            Math.max(1, Math.round(p.getHeight() * scale)),
                            Bitmap.Config.ARGB_8888);
                    image.eraseColor(Color.WHITE);
                    p.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                  }
                }
                m.ui.post(
                    () -> {
                      if (m.dialog != owner || ticket != canvas.request) return;
                      LinearLayout box = (LinearLayout) canvas.getParent();
                      previewHeader((LinearLayout) box.getChildAt(0), f);
                      bar.removeViews(1, bar.getChildCount() - 1);
                      canvas.reset();
                      canvas.setImageBitmap(image);
                      Motion.enter(canvas, m.dp(28 * direction), 0);
                      status.setText((index + 1) + " / " + count + "   ");
                      canvas.prev =
                          () -> {
                            if (index > 0) showPage(f, index - 1, owner, canvas, bar, status, -1);
                          };
                      canvas.next =
                          () -> {
                            if (index + 1 < count)
                              showPage(f, index + 1, owner, canvas, bar, status, +1);
                          };
                      pageButton(bar, ic_chevron_left, "Previous", canvas.prev, index > 0);
                      m.button(bar, ic_zoom_out, "Zoom out", () -> canvas.smoothZoom(.66f));
                      m.button(bar, ic_zoom_in, "Zoom in", () -> canvas.smoothZoom(1.5f));
                      m.button(bar, ic_rotate_right, "Rotate", canvas::rotate);
                      pageButton(bar, ic_chevron_right, "Next", canvas.next, index + 1 < count);
                    });
              } catch (Exception | LinkageError | OutOfMemoryError e) {
                m.ui.post(
                    () -> {
                      if (owner == m.dialog && ticket == canvas.request) {
                        LinearLayout b = m.sheet("Preview unavailable");
                        m.hint(b, "Try opening this file with another app.");
                        external(b, f);
                      }
                    });
              }
            });
  }

  void pageButton(LinearLayout bar, int icon, String label, Runnable run, boolean enabled) {
    ImageView button = m.button(bar, icon, label, run);
    button.setEnabled(enabled);
    button.setAlpha(enabled ? 1f : .32f);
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
