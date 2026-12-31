package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.graphics.ImageDecoder;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.webkit.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.Future;

/** No external intents, media history, public URIs or shared thumbnail cache. */
final class SecurePreview extends Dialog {
  private final Main m;
  private File file;
  private final TextView name;
  private final LinearLayout page;
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private PdfStrip strip;
  private PdfRenderer renderer;
  private OfficeLayout office;
  private WebView document;
  private int section;
  private boolean loading;
  private final FrameLayout stage;
  private VideoView video;
  private ImageView photo;
  private Future<?> decode;

  SecurePreview(Main m, File file) {
    super(m, android.R.style.Theme_Material_NoActionBar);
    this.m = m;
    this.file = file;
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    page = m.col();
    page.setBackgroundColor(m.bg);
    page.setOnApplyWindowInsetsListener((v, insets) -> {
      android.graphics.Insets bars = insets.getInsets(
          WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
      v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
      return insets;
    });
    LinearLayout header = m.add(page, m.row());
    m.pad(header, 8, 4);
    m.button(header, ic_arrow_back, "Back", this::dismiss);
    name = m.put(header, m.one(file.getName(), 16, m.fg, true), 0, WRAP, 1);
    m.button(header, ic_more_vert, "File options", () -> {
      m.close();
      m.secure.actions(this.file);
    });
    m.button(header, ic_lock_fill, "Lock now", m.secure::lock);
    stage = m.put(page, new FrameLayout(m), MATCH, 0, 1);
    setContentView(page);
    getWindow().setDecorFitsSystemWindows(false);
    setOnDismissListener(d -> {
      if (m.dialog == this) m.dialog = null;
    });
  }

  void open() {
    if (!m.secure.unlocked || m.page != 6 || !m.secure.privateEntry(file)) return;
    m.dialog = this;
    show();
    Motion.enter(stage, 0, m.dp(12));
    int kind = Disk.fileKind(file);
    if (Disk.ext(file).equals("pdf")) {
      pdf();
    } else if (OfficeLayout.supports(file)) {
      office();
    } else if (kind == 1 || kind == 2) {
      video = new VideoView(m);
      video.setSecure(true);
      stage.addView(video, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
      MediaController controls = new MediaController(m);
      video.setMediaController(controls);
      if (kind == 2) {
        TextView title = m.label(file.getName(), 18, m.fg, true);
        title.setGravity(Gravity.CENTER);
        stage.addView(title, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER));
        video.setOnPreparedListener(player -> {
          if (isShowing() && m.dialog == this && m.secure.unlocked && video.isAttachedToWindow()) controls.show(0);
        });
      }
      video.setOnErrorListener((player, what, extra) -> {
        failed();
        return true;
      });
      video.setVideoPath(file.getAbsolutePath());
      video.start();
    } else if (kind != 0) {
      ScrollView scroll = new ScrollView(m);
      TextView text = m.label("", 16, m.fg, false);
      m.pad(text, 18, 14);
      scroll.addView(text);
      stage.addView(scroll);
      decode = m.images.submit(() -> {
        try {
          String body = textContent();
          m.ui.post(() -> {
            if (isShowing() && m.dialog == this && m.secure.unlocked) text.setText(body);
          });
        } catch (IOException | RuntimeException error) {
          m.ui.post(this::failed);
        }
      });
    } else {
      Builtins.Zoom zoom = m.viewers.new Zoom();
      photo = zoom;
      zoom.next = () -> adjacent(1);
      zoom.prev = () -> adjacent(-1);
      stage.addView(photo, new FrameLayout.LayoutParams(MATCH, MATCH));
      showPhoto(file);
    }
  }

  private boolean active() {
    return isShowing() && m.dialog == this && m.secure.unlocked && m.page == 6;
  }

  private void adjacent(int direction) {
    GridView grid = m.secure.grid;
    if (!active() || grid == null) return;
    int i = 0;
    while (i < grid.getCount() && !file.equals(grid.getItemAtPosition(i))) i++;
    if (i == grid.getCount()) return;
    for (i += direction; i >= 0 && i < grid.getCount(); i += direction) {
      File next = (File) grid.getItemAtPosition(i);
      if (Disk.fileKind(next) == 0 && next.isFile() && m.secure.privateEntry(next)) {
        showPhoto(next);
        return;
      }
    }
  }

  private void showPhoto(File next) {
    if (decode != null) decode.cancel(true);
    file = next;
    name.setText(next.getName());
    ((Builtins.Zoom) photo).reset();
    if (photo.getDrawable() instanceof Animatable) ((Animatable) photo.getDrawable()).stop();
    photo.setImageDrawable(null);
    decode = m.images.submit(() -> {
      try {
        Drawable image = readPhoto(next);
        m.ui.post(() -> {
          if (!active() || file != next) return;
          photo.setImageDrawable(image);
          if (image instanceof Animatable) ((Animatable) image).start();
          Motion.fade(photo);
        });
      } catch (IOException | RuntimeException | OutOfMemoryError unavailable) {
        m.ui.post(() -> { if (file == next) failed(); });
      }
    });
  }

  private Drawable readPhoto(File next) throws IOException {
    try {
      return ImageDecoder.decodeDrawable(ImageDecoder.createSource(next),
          (decoder, info, src) -> {
            int edge = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
            decoder.setTargetSampleSize(Math.max(1, (edge + 2559) / 2560));
          });
    } catch (IOException unsupported) {
      ImageFormats.Decoded decoded = ImageFormats.decode(next, 2560);
      if (decoded == null) throw unsupported;
      return new android.graphics.drawable.BitmapDrawable(m.getResources(), decoded.bitmap);
    }
  }

  private String textContent() throws IOException {
    if (DocumentActivity.textFile(file))
      return new String(DocumentActivity.readLocal(file), java.nio.charset.StandardCharsets.UTF_8);
    StringBuilder names = new StringBuilder();
    try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
      java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
      while (entries.hasMoreElements()) {
        names.append(entries.nextElement().getName()).append("\n");
        if (names.length() >= 100000) { names.append("…"); break; }
      }
    }
    return names.toString();
  }

  private TextView navigation(Runnable previous, Runnable next) {
    LinearLayout bar = m.add(page, m.row());
    m.button(bar, ic_chevron_left, "Previous", previous);
    TextView label = m.put(bar, m.one("Opening…", 14, m.fg, true), 0, WRAP, 1);
    label.setGravity(Gravity.CENTER);
    m.button(bar, ic_chevron_right, "Next", next);
    return label;
  }

  private void pdf() {
    TextView label = navigation(() -> strip.jump(section - 1), () -> strip.jump(section + 1));
    strip = new PdfStrip(m, worker, index -> {
      section = index;
      label.setText((index + 1) + " / " + renderer.getPageCount());
    }, this::failed);
    stage.addView(strip, new FrameLayout.LayoutParams(MATCH, MATCH));
    worker.execute(() -> {
      try {
        ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        try {
          renderer = new PdfRenderer(fd);
        } finally {
          if (renderer == null) fd.close();
        }
        m.ui.post(() -> { if (active()) strip.open(renderer, 0); });
      } catch (Exception | LinkageError | OutOfMemoryError error) {
        m.ui.post(this::failed);
      }
    });
  }

  private void office() {
    try {
      document = new WebView(m);
      WebSettings settings = document.getSettings();
      settings.setAllowContentAccess(false);
      settings.setAllowFileAccess(false);
      settings.setJavaScriptEnabled(false);
      settings.setBlockNetworkLoads(true);
      settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
      settings.setBuiltInZoomControls(true);
      settings.setDisplayZoomControls(false);
      settings.setUseWideViewPort(true);
      settings.setLoadWithOverviewMode(true);
      document.setWebViewClient(new WebViewClient() {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
          return true;
        }
      });
      stage.addView(document, new FrameLayout.LayoutParams(MATCH, MATCH));
      TextView label = navigation(() -> renderSection(section - 1), () -> renderSection(section + 1));
      document.setTag(label);
      stage.post(() -> renderSection(0));
    } catch (RuntimeException unavailable) {
      failed();
    }
  }

  private void renderSection(int index) {
    if (!active() || loading || index < 0 || (office != null && index >= office.titles.size())) return;
    loading = true;
    float aspect = stage.getWidth() / (float) Math.max(1, stage.getHeight());
    worker.execute(() -> {
      try {
        if (office == null) {
          try (InputStream in = new FileInputStream(file)) {
            office = new OfficeLayout(m.getCacheDir(), in, Disk.ext(file), m.dark);
          }
        }
        String html = office.render(index, aspect, m.dark);
        m.ui.post(() -> {
          if (!active()) return;
          loading = false;
          section = index;
          ((TextView) document.getTag()).setText(office.titles.get(index));
          document.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
          Motion.fade(document);
        });
      } catch (Exception | OutOfMemoryError error) {
        m.ui.post(this::failed);
      }
    });
  }

  private void failed() {
    if (!isShowing() || m.dialog != this) return;
    m.close();
    m.secure.actions(file);
    m.toast("Unable to preview this file");
  }

  @Override protected void onStop() {
    if (strip != null) strip.close();
    if (document != null) {
      stage.removeView(document);
      document.destroy();
    }
    if (!worker.isShutdown()) {
      worker.execute(() -> {
        if (renderer != null) renderer.close();
        if (office != null) try { office.close(); } catch (IOException ignored) {}
      });
      worker.shutdown();
    }
    if (decode != null) decode.cancel(true);
    if (photo != null) {
      if (photo.getDrawable() instanceof Animatable) ((Animatable) photo.getDrawable()).stop();
      photo.setImageDrawable(null);
    }
    if (video != null) video.stopPlayback();
    super.onStop();
  }
}
