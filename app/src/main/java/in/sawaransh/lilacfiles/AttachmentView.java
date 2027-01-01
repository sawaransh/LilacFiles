package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.DocumentActivity.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.zip.*;

final class AttachmentView {
  final DocumentActivity a;
  PipVideo video;
  MediaController controls;
  ImageView image;
  PdfRenderer pdf;
  TextView counter;
  int page;
  PdfStrip strip;

  AttachmentView(DocumentActivity a) {
    this.a = a;
  }

  void open() {
    if (a.type.startsWith("video/")) {
      if (MusicService.current != null) MusicService.current.pause();
      FrameLayout frame = a.add(a.root, new FrameLayout(a), MATCH, 0, 1);
      frame.setBackgroundColor(Color.BLACK);
      video = new PipVideo(a);
      video.onBackgroundAudio =
          () -> {
            int pos = Math.max(0, video.getCurrentPosition());
            video.clearPip();
            video.stopPlayback();
            try {
              Intent play =
                  new Intent(a, MusicService.class)
                      .setData(a.uri)
                      .putExtra("startAt", pos)
                      .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
              a.startForegroundService(play);
              a.finish();
            } catch (RuntimeException e) {
              Toast.makeText(a, "Couldn’t start background audio", Toast.LENGTH_SHORT).show();
            }
          };
      frame.addView(video, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
      controls = new MediaController(a);
      video.setMediaController(controls);
      video.setOnPreparedListener(
          p -> {
            video.preparedFromUri(a.uri, p.getVideoWidth(), p.getVideoHeight());
            p.setOnVideoSizeChangedListener(
                (mp, vw, vh) -> {
                  if (vw > 0 && vh > 0) video.preparedFromUri(a.uri, vw, vh);
                });
            video.post(video::refresh); // VideoView applies its pending start after this listener.
          });
      video.setOnCompletionListener(p -> video.refresh());
      video.setOnErrorListener(
          (v, x, y) -> {
            video.clearPip();
            error();
            return true;
          });
      try {
        video.setVideoURI(a.uri);
        video.start();
      } catch (RuntimeException e) {
        error();
      }
      return;
    }
    boolean encrypted =
        a.type.equals("application/x-lilac-encrypted")
            || a.name.toLowerCase(java.util.Locale.ROOT).endsWith(".lzip");
    if (encrypted) {
      openEncrypted();
      return;
    }
    String lowerExt = Disk.ext(new File(a.name));
    if (lowerExt.matches("svg|svgz")
        || "image/svg+xml".equals(a.type)
        || lowerExt.matches("md|markdown")) {
      openWebPreview(lowerExt);
      return;
    }
    boolean document = a.type.equals("application/pdf");
    if (!document && !a.type.startsWith("image/") && !ImageFormats.supportsExt(lowerExt)) {
      details();
      return;
    }
    FrameLayout viewport = a.add(a.root, new FrameLayout(a), MATCH, 0, 1);
    if (!document) {
      image = new ImageView(a);
      viewport.addView(image, new FrameLayout.LayoutParams(MATCH, MATCH));
      image.setContentDescription(a.name);
      image.setScaleType(ImageView.ScaleType.FIT_CENTER);
      viewport.setOnTouchListener(new Zoom(image));
    } else {
      strip = new PdfStrip(a, a.io, n -> {
        page = n;
        counter.setText((n + 1) + " / " + pdf.getPageCount());
      }, this::error);
      viewport.addView(strip, new FrameLayout.LayoutParams(MATCH, MATCH));
      LinearLayout bar = a.row();
      a.button(bar, ic_chevron_left, "Previous page", () -> strip.jump(page - 1));
      a.button(bar, ic_zoom_out, "Zoom out", () -> strip.smoothZoom(.67f));
      counter = a.text(bar, "Opening…", 15, a.fg);
      counter.setGravity(Gravity.CENTER);
      a.button(bar, ic_zoom_in, "Zoom in", () -> strip.smoothZoom(1.5f));
      a.button(bar, ic_rotate_right, "Rotate", strip::rotate);
      a.button(bar, ic_chevron_right, "Next page", () -> strip.jump(page + 1));
    }
    a.io.execute(
        () -> {
          try {
            if (document) {
              ParcelFileDescriptor fd = a.getContentResolver().openFileDescriptor(a.uri, "r");
              if (fd == null) throw new IOException("Missing PDF");
              if (fd.getStatSize() < 0) {
                // A streaming provider can return a pipe. PdfRenderer requires a seekable
                // descriptor.
                File spool = File.createTempFile("attachment-", ".pdf", a.getCacheDir());
                try {
                  try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd);
                      OutputStream out = new FileOutputStream(spool)) {
                    Disk.pump(in, out, 128L * 1024 * 1024);
                  }
                  fd = ParcelFileDescriptor.open(spool, ParcelFileDescriptor.MODE_READ_ONLY);
                } finally {
                  spool.delete();
                }
              }
              try {
                pdf = new PdfRenderer(fd);
              } catch (SecurityException locked) {
                fd.close();
                a.post(() -> promptPdfPassword(false));
                return;
              } catch (Exception e) {
                fd.close();
                throw e;
              }
              a.post(() -> strip.open(pdf, 0));
            } else {
              Drawable d = null;
              try {
                d =
                    ImageDecoder.decodeDrawable(
                        ImageDecoder.createSource(a.getContentResolver(), a.uri),
                        (decoder, info, src) -> {
                          int span = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                          decoder.setTargetSampleSize(Math.max(1, (int) Math.ceil(span / 3072d)));
                        });
              } catch (Exception | OutOfMemoryError primaryErr) {
                try (InputStream in = a.getContentResolver().openInputStream(a.uri)) {
                  if (in != null) {
                    ImageFormats.Decoded extDec = ImageFormats.decode(in, 2560);
                    if (extDec != null && extDec.bitmap != null) {
                      d = new BitmapDrawable(a.getResources(), extDec.bitmap);
                    }
                  }
                }
                if (d == null) throw primaryErr;
              }
              final Drawable result = d;
              a.post(
                  () -> {
                    image.setImageDrawable(result);
                    if (result instanceof Animatable) ((Animatable) result).start();
                  });
            }
          } catch (Exception | OutOfMemoryError e) {
            a.post(this::error);
          }
        });
  }

  void promptPdfPassword(boolean wrong) {
    if (android.os.Build.VERSION.SDK_INT < 35) {
      if (counter != null) counter.setText("Android 15+ required");
      a.note("Password-protected PDFs require Android 15 or newer.");
      return;
    }
    if (counter != null) counter.setText("Locked PDF");
    EditText pw = new EditText(a);
    pw.setHint("PDF password");
    pw.setSingleLine(true);
    pw.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
    new android.app.AlertDialog.Builder(a)
        .setTitle("Password-protected PDF")
        .setMessage(wrong ? "Incorrect password. Try again." : "Enter the password to open " + a.name)
        .setView(pw)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Unlock",
            (d, w) -> {
              String password = pw.getText().toString();
              if (password.isEmpty()) return;
              if (counter != null) counter.setText("Unlocking…");
              a.io.execute(
                  () -> {
                    try {
                      ParcelFileDescriptor fd = a.getContentResolver().openFileDescriptor(a.uri, "r");
                      if (fd == null) throw new IOException("Missing PDF");
                      if (fd.getStatSize() < 0) {
                        File spool = File.createTempFile("attachment-", ".pdf", a.getCacheDir());
                        try {
                          try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd);
                              OutputStream out = new FileOutputStream(spool)) {
                            Disk.pump(in, out, 128L * 1024 * 1024);
                          }
                          fd = ParcelFileDescriptor.open(spool, ParcelFileDescriptor.MODE_READ_ONLY);
                        } finally {
                          spool.delete();
                        }
                      }
                      android.graphics.pdf.LoadParams params =
                          new android.graphics.pdf.LoadParams.Builder()
                              .setPassword(password)
                              .build();
                      try {
                        pdf = new PdfRenderer(fd, params);
                      } catch (SecurityException bad) {
                        fd.close();
                        a.post(() -> promptPdfPassword(true));
                        return;
                      }
                      a.post(() -> strip.open(pdf, 0));
                    } catch (Exception e) {
                      a.post(this::error);
                    }
                  });
            })
        .show();
  }

  void openEncrypted() {
    ScrollView sc = a.add(a.root, new ScrollView(a), MATCH, 0, 1);
    LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(a.dp(24), a.dp(28), a.dp(24), a.dp(24));
    sc.addView(box);

    TextView heading = a.add(box, new TextView(a), MATCH, WRAP, 0);
    heading.setText("Encrypted archive (.lzip)");
    heading.setTextColor(a.fg);
    heading.setTextSize(19);
    heading.setTypeface(null, Typeface.BOLD);

    TextView info = a.add(box, new TextView(a), MATCH, WRAP, 0);
    info.setText(a.name + "\n\nEnter the password to decrypt and extract to Downloads.");
    info.setTextColor(a.sub);
    info.setTextSize(14);
    info.setPadding(0, a.dp(8), 0, a.dp(16));

    EditText pw = a.add(box, new EditText(a), MATCH, WRAP, 0);
    pw.setHint("Password");
    pw.setTextColor(a.fg);
    pw.setHintTextColor(a.sub);
    pw.setSingleLine(true);
    pw.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);

    Button unlock = a.add(box, new Button(a), MATCH, WRAP, 0);
    unlock.setText("Decrypt & extract");
    unlock.setTextColor(a.fg);
    TextView status = a.add(box, new TextView(a), MATCH, WRAP, 0);
    status.setTextColor(a.sub);
    status.setTextSize(14);
    status.setPadding(0, a.dp(14), 0, 0);

    unlock.setOnClickListener(
        v -> {
          char[] password = pw.getText().toString().toCharArray();
          if (password.length == 0) {
            pw.setError("Enter password");
            return;
          }
          unlock.setEnabled(false);
          status.setText("Decrypting…");
          a.io.execute(
              () -> {
                File spool = null;
                try {
                  spool = File.createTempFile("enc-att-", ".lzip", a.getCacheDir());
                  try (InputStream in = a.getContentResolver().openInputStream(a.uri);
                      OutputStream out = new FileOutputStream(spool)) {
                    Disk.check(in != null, "File unavailable");
                    Disk.pump(in, out, 512L * 1024 * 1024);
                  }
                  File dl =
                      android.os.Environment.getExternalStoragePublicDirectory(
                          android.os.Environment.DIRECTORY_DOWNLOADS);
                  String base = a.name.replaceAll("(?i)\\.lzip$", "");
                  if (base.isEmpty()) base = "Decrypted";
                  File dest = Disk.unique(dl, base);
                  EncryptedArchive.extractAll(spool, dest, password);
                  java.util.Arrays.fill(password, '\0');
                  a.post(
                      () -> {
                        status.setText("Extracted to Downloads/" + dest.getName());
                        a.note("Extracted to Downloads/" + dest.getName());
                        unlock.setEnabled(true);
                      });
                } catch (Exception e) {
                  java.util.Arrays.fill(password, '\0');
                  String msg =
                      e.getMessage() == null ? "Wrong password or corrupted archive" : e.getMessage();
                  a.post(
                      () -> {
                        status.setText("Error: " + msg);
                        unlock.setEnabled(true);
                      });
                } finally {
                  if (spool != null) spool.delete();
                }
              });
        });
  }

  private OfficeViewer office;
  private int sectionIndex;

  private void showSections(ScrollView scroll, TextView content, java.util.List<OfficePreview.Section> sections) {
    if (sections.isEmpty()) {
      content.setText("No readable content. Try Open with.");
      return;
    }
    LinearLayout bar = a.row();
    ImageButton previous = a.button(bar, ic_chevron_left, "Previous section", () -> {});
    TextView title = a.text(bar, "", 15, a.accent);
    title.setGravity(Gravity.CENTER);
    ImageButton next = a.button(bar, ic_chevron_right, "Next section", () -> {});
    java.util.function.IntConsumer change = index -> {
      if (index < 0 || index >= sections.size()) return;
      OfficePreview.Section part = sections.get(index);
      title.setText(part.title + "   ·   " + (index+1) + " / " + sections.size());
      previous.setEnabled(index>0);
      next.setEnabled(index+1<sections.size());
      previous.setAlpha(previous.isEnabled()?1f:.35f);
      next.setAlpha(next.isEnabled()?1f:.35f);
      content.setTypeface(part.csv == null ? Typeface.DEFAULT : Typeface.MONOSPACE);
      content.setText(part.text.trim().isEmpty() ? "No readable text here. Try Open with." : part.text);
      scroll.scrollTo(0,0);
      Motion.enter(content, a.dp(16)*Integer.compare(index,sectionIndex),0);
      Motion.fade(title);
      sectionIndex = index;
    };
    previous.setOnClickListener(v -> change.accept(sectionIndex-1));
    next.setOnClickListener(v -> change.accept(sectionIndex+1));
    if (sections.size()==1) bar.setVisibility(View.GONE);
    change.accept(0);
  }

  private android.webkit.WebView richWeb;

  private void openWebPreview(String ext) {
    if (a.uri != null && a.header.getChildCount() <= 4)
      a.button(a.header, ic_open_in_new, "Open with", a::openWith);
    richWeb = a.add(a.root, new android.webkit.WebView(a), MATCH, 0, 1);
    android.webkit.WebSettings s = richWeb.getSettings();
    s.setJavaScriptEnabled(false);
    s.setAllowFileAccess(false);
    s.setAllowContentAccess(false);
    s.setBlockNetworkLoads(true);
    s.setSupportZoom(true);
    s.setBuiltInZoomControls(true);
    s.setDisplayZoomControls(false);
    s.setUseWideViewPort(true);
    s.setLoadWithOverviewMode(ext.startsWith("svg"));
    richWeb.setBackgroundColor(a.bg);
    boolean dark = Color.luminance(a.bg) < 0.45f;
    a.io.execute(
        () -> {
          try (InputStream rawIn =
              a.uri == null
                  ? new FileInputStream(a.file)
                  : a.getContentResolver().openInputStream(a.uri)) {
            Disk.check(rawIn != null, "File unavailable");
            InputStream in = ext.equals("svgz") ? new GZIPInputStream(rawIn) : rawIn;
            byte[] bytes = DocumentActivity.read(in);
            String text = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            String html =
                ext.startsWith("svg")
                    ? ExtraViewers.svgToHtml(text, dark)
                    : ExtraViewers.markdownToHtml(text, dark);
            a.post(() -> richWeb.loadDataWithBaseURL(null, html, "text/html", "utf-8", null));
          } catch (Exception e) {
            a.post(this::error);
          }
        });
  }

  void details() {
    if (a.uri != null && a.header.getChildCount() == 3)
      a.button(a.header, ic_open_in_new, "Open with", a::openWith);
    if (OfficeLayout.supports(new File(a.name)) || OfficeLayout.supportsMime(a.type)) {
      office = new OfficeViewer(a);
      office.open();
      return;
    }
    ScrollView scroll = a.add(a.root, new ScrollView(a), MATCH, 0, 1);
    TextView content = new TextView(a);
    scroll.addView(content);
    content.setTextColor(a.fg);
    content.setTextSize(16);
    content.setPadding(a.dp(20), a.dp(20), a.dp(20), a.dp(20));
    content.setTextIsSelectable(true);
    content.setText(
        a.name
            + "\n"
            + a.type
            + "\n\nNo built-in preview for this format. Try Open with or save a copy.");
    if (a.type.contains("openxmlformats") || Documents.preview(new File(a.name))) {
      content.setText("Preparing text preview…");
      a.io.execute(
          () -> {
            try (InputStream in =
                a.uri == null
                    ? new FileInputStream(a.file)
                    : a.getContentResolver().openInputStream(a.uri)) {
              java.util.List<OfficePreview.Section> parts = OfficePreview.sections(in);
              a.post(() -> showSections(scroll, content, parts));
            } catch (Exception | OutOfMemoryError e) {
              a.post(
                  () ->
                      content.setText(
                          "Text preview unavailable for this document. Try Open with."));
            }
          });
      return;
    }
    if (a.type.contains("zip") && !a.type.contains("gzip") || a.name.endsWith(".cbz")) {
      a.io.execute(
          () -> {
            try (InputStream stream = a.getContentResolver().openInputStream(a.uri);
                ZipInputStream zip = new ZipInputStream(stream)) {
              StringBuilder list = new StringBuilder();
              ZipEntry entry;
              long total = 0;
              byte[] buf = new byte[16384];
              while ((entry = zip.getNextEntry()) != null) {
                list.append(entry.getName()).append("\n\n");
                int count;
                while (list.length() < 40000
                    && total < 32 * 1024 * 1024
                    && (count = zip.read(buf)) != -1) {
                  if (Thread.interrupted()) return;
                  total += count;
                }
                if (list.length() >= 40000 || total >= 32 * 1024 * 1024) {
                  list.append("Preview limited");
                  break;
                }
              }
              if (list.length() > 0) a.post(() -> content.setText(list));
            } catch (Exception ignored) {
            }
          });
    }
  }

  void error() {
    if (a.root.getChildCount() > 1) a.root.removeViews(1, a.root.getChildCount() - 1);
    details();
  }

  void pause() {
    if (video != null) video.pause();
  }

  void close() {
    if (strip != null) strip.close();
    if (office != null) office.close();
    if (richWeb != null) {
      a.root.removeView(richWeb);
      richWeb.destroy();
      richWeb = null;
    }
    if (video != null) {
      video.clearPip();
      video.stopPlayback();
    }
    if (image != null && image.getDrawable() instanceof Animatable)
      ((Animatable) image.getDrawable()).stop();
    a.io.execute(
        () -> {
          if (pdf != null) pdf.close();
        });
  }

  static final class Zoom extends GestureDetector.SimpleOnGestureListener
      implements View.OnTouchListener {
    final ImageView image;
    final GestureDetector taps;
    boolean pinching;
    int activeId = MotionEvent.INVALID_POINTER_ID;
    float lastX, lastY, prevFx, prevFy, prevSpan;

    Zoom(ImageView v) {
      image = v;
      taps = new GestureDetector(v.getContext(), this);
    }

    void clamp() {
      float s = image.getScaleX();
      float maxX = (s - 1f) * image.getWidth() / 2f;
      float maxY = (s - 1f) * image.getHeight() / 2f;
      image.setTranslationX(Math.max(-maxX, Math.min(maxX, image.getTranslationX())));
      image.setTranslationY(Math.max(-maxY, Math.min(maxY, image.getTranslationY())));
    }

    void animateZoom(float target, float fx, float fy) {
      float startS = image.getScaleX();
      float endS = Math.max(1f, Math.min(6f, target));
      float startTx = image.getTranslationX(), startTy = image.getTranslationY();
      float cx = image.getWidth() / 2f, cy = image.getHeight() / 2f;
      float ratio = endS / Math.max(0.01f, startS);
      float endTx = endS <= 1.01f ? 0f : (fx - cx) - (fx - cx - startTx) * ratio;
      float endTy = endS <= 1.01f ? 0f : (fy - cy) - (fy - cy - startTy) * ratio;
      android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
      anim.setDuration(200);
      anim.setInterpolator(Motion.EASE);
      anim.addUpdateListener(
          va -> {
            float t = (float) va.getAnimatedValue();
            float s = startS + (endS - startS) * t;
            image.setScaleX(s);
            image.setScaleY(s);
            image.setTranslationX(startTx + (endTx - startTx) * t);
            image.setTranslationY(startTy + (endTy - startTy) * t);
            clamp();
          });
      anim.start();
    }

    @Override
    public boolean onDown(MotionEvent e) {
      return true;
    }

    @Override
    public boolean onDoubleTap(MotionEvent e) {
      animateZoom(image.getScaleX() > 1.05f ? 1f : 2.5f, e.getX(), e.getY());
      return true;
    }

    @Override
    public boolean onTouch(View v, MotionEvent e) {
      taps.onTouchEvent(e);
      int act = e.getActionMasked();
      if (act == MotionEvent.ACTION_DOWN) {
        pinching = false;
        activeId = e.getPointerId(0);
        lastX = e.getX(0);
        lastY = e.getY(0);
      } else if (act == MotionEvent.ACTION_POINTER_DOWN && e.getPointerCount() >= 2) {
        pinching = true;
        prevSpan =
            Math.max(16f, (float) Math.hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0)));
        prevFx = (e.getX(0) + e.getX(1)) / 2f;
        prevFy = (e.getY(0) + e.getY(1)) / 2f;
      } else if (act == MotionEvent.ACTION_MOVE) {
        if (pinching && e.getPointerCount() >= 2) {
          float span =
              Math.max(16f, (float) Math.hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0)));
          float fx = (e.getX(0) + e.getX(1)) / 2f;
          float fy = (e.getY(0) + e.getY(1)) / 2f;
          float curS = image.getScaleX();
          float nextS = Math.max(1f, Math.min(6f, curS * (span / prevSpan)));
          float ratio = nextS / Math.max(0.01f, curS);
          float cx = image.getWidth() / 2f, cy = image.getHeight() / 2f;
          image.setScaleX(nextS);
          image.setScaleY(nextS);
          image.setTranslationX((fx - cx) - (prevFx - cx - image.getTranslationX()) * ratio);
          image.setTranslationY((fy - cy) - (prevFy - cy - image.getTranslationY()) * ratio);
          clamp();
          prevSpan = span;
          prevFx = fx;
          prevFy = fy;
        } else if (!pinching && image.getScaleX() > 1.01f) {
          int idx = e.findPointerIndex(activeId);
          if (idx >= 0) {
            image.setTranslationX(image.getTranslationX() + (e.getX(idx) - lastX));
            image.setTranslationY(image.getTranslationY() + (e.getY(idx) - lastY));
            clamp();
            lastX = e.getX(idx);
            lastY = e.getY(idx);
          }
        }
      } else if (act == MotionEvent.ACTION_POINTER_UP) {
        int up = e.getActionIndex();
        if (e.getPointerCount() - 1 >= 2) {
          int i0 = up == 0 ? 1 : 0, i1 = up <= 1 ? 2 : 1;
          prevSpan =
              Math.max(16f, (float) Math.hypot(e.getX(i1) - e.getX(i0), e.getY(i1) - e.getY(i0)));
          prevFx = (e.getX(i0) + e.getX(i1)) / 2f;
          prevFy = (e.getY(i0) + e.getY(i1)) / 2f;
        } else {
          pinching = false;
          int rem = up == 0 ? 1 : 0;
          activeId = e.getPointerId(rem);
          lastX = e.getX(rem);
          lastY = e.getY(rem);
        }
      } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
        pinching = false;
        activeId = MotionEvent.INVALID_POINTER_ID;
      }
      return true;
    }
  }
}
