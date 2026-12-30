package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.media.MediaScannerConnection;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/**
 * Minimal, zero-dependency offline Photo Editor (crop, rotate/flip, color adjustments, draw)
 * styled natively for Lilac Files. Always saves cleanly to a sibling copy.
 */
final class PhotoEditor {
  private static final int[] DRAW_COLORS = {
    0xffffffff, 0xffff5252, 0xffffd740, 0xff69f0ae, 0xff40c4ff
  };
  private static final String[] ASPECT_LABELS = {"Free", "1:1", "4:3", "3:4", "16:9", "9:16"};
  private static final float[] ASPECT_VALUES = {0f, 1f, 4f / 3f, 3f / 4f, 16f / 9f, 9f / 16f};

  final Main m;
  final File file;
  Dialog owner;
  Bitmap source;
  EditorCanvas canvasView;
  LinearLayout toolPanel;
  int tab; // 0 = Crop, 1 = Transform, 2 = Adjust, 3 = Draw
  int rotation; // 0, 90, 180, 270
  boolean flipX, flipY;
  float brightness, contrast = 1f, saturation = 1f, warmth;
  int drawColor = DRAW_COLORS[1];
  float drawStroke = 10f;
  final List<Stroke> strokes = new ArrayList<>();
  RectF cropNorm = new RectF(0f, 0f, 1f, 1f);
  float cropAspect;
  final TextView[] tabViews = new TextView[4];

  static final class Stroke {
    final Path path;
    final int color;
    final float width;

    Stroke(Path path, int color, float width) {
      this.path = path;
      this.color = color;
      this.width = width;
    }
  }

  static void open(Main m, File image) {
    if (image == null || !image.isFile()) {
      m.toast("Image unavailable");
      return;
    }
    m.images.submit(
        () -> {
          Bitmap bmp = decodeEditable(image, 2048);
          m.ui.post(
              () -> {
                if (m.isDestroyed()) {
                  if (bmp != null) bmp.recycle();
                  return;
                }
                if (bmp == null) {
                  m.toast("Unable to open image for editing");
                  return;
                }
                new PhotoEditor(m, image, bmp).show();
              });
        });
  }

  private static Bitmap decodeEditable(File f, int maxEdge) {
    try {
      BitmapFactory.Options bounds = new BitmapFactory.Options();
      bounds.inJustDecodeBounds = true;
      BitmapFactory.decodeFile(f.getPath(), bounds);
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
      int sample = 1;
      int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
      while (maxDim / sample > maxEdge) sample *= 2;
      BitmapFactory.Options opts = new BitmapFactory.Options();
      opts.inSampleSize = sample;
      return BitmapFactory.decodeFile(f.getPath(), opts);
    } catch (Throwable e) {
      return null;
    }
  }

  private PhotoEditor(Main m, File file, Bitmap source) {
    this.m = m;
    this.file = file;
    this.source = source;
  }

  private void show() {
    owner = new Dialog(m, android.R.style.Theme_Material_NoActionBar);
    LinearLayout root = m.col();
    root.setBackgroundColor(Color.BLACK);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          Insets a =
              insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          v.setPadding(a.left, a.top, a.right, a.bottom);
          return insets;
        });

    // Top bar
    LinearLayout top = m.add(root, m.row());
    m.pad(top, 10, 8);
    ImageView close = m.button(top, ic_close, "Close editor", owner::cancel);
    close.setColorFilter(Color.WHITE);
    m.put(top, m.one(file.getName(), 16, Color.WHITE, true), 0, WRAP, 1);
    LinearLayout saveBtn = m.pill(ic_check, "Save", m.accent, m.onAccent, this::save);
    m.put(top, saveBtn, WRAP, WRAP, 0);

    // Interactive preview canvas
    canvasView = new EditorCanvas(m);
    m.put(root, canvasView, MATCH, 0, 1);

    // Tool controls tray
    LinearLayout tray = m.add(root, m.col());
    tray.setBackgroundColor(0xff141218);
    m.pad(tray, 14, 10);

    toolPanel = m.add(tray, m.col());
    m.gap(tray, 10);

    // 4 mode tabs
    LinearLayout tabs = m.add(tray, m.row());
    tabs.setGravity(Gravity.CENTER);
    String[] names = {"Crop", "Transform", "Adjust", "Draw"};
    for (int i = 0; i < names.length; i++) {
      final int idx = i;
      TextView tv = m.put(tabs, m.one(names[i], 13, Color.WHITE, true), 0, 38, 1);
      tv.setGravity(Gravity.CENTER);
      tv.setOnClickListener(
          v -> {
            tab = idx;
            updateTabs();
            renderToolPanel();
            canvasView.invalidate();
          });
      tabViews[i] = tv;
      if (i < names.length - 1) m.gap(tabs, 6);
    }

    updateTabs();
    renderToolPanel();

    Window w = owner.getWindow();
    w.setDecorFitsSystemWindows(false);
    w.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
    w.setLayout(MATCH, MATCH);
    owner.setContentView(root);
    owner.setOnDismissListener(
        d -> {
          if (source != null && !source.isRecycled()) source.recycle();
          source = null;
        });
    owner.show();
    Motion.enter(root, 0, m.dp(18));
  }

  private void updateTabs() {
    for (int i = 0; i < tabViews.length; i++) {
      boolean active = i == tab;
      tabViews[i].setBackground(m.shape(active ? m.accent : 0xff26232d, 19));
      tabViews[i].setTextColor(active ? m.onAccent : 0xffd0cbd9);
    }
  }

  private void renderToolPanel() {
    toolPanel.removeAllViews();
    if (tab == 0) {
      HorizontalScrollView hs = m.add(toolPanel, new HorizontalScrollView(m));
      hs.setHorizontalScrollBarEnabled(false);
      LinearLayout row = m.row();
      hs.addView(row);
      for (int i = 0; i < ASPECT_LABELS.length; i++) {
        final float aspect = ASPECT_VALUES[i];
        boolean active = Math.abs(cropAspect - aspect) < 0.01f;
        LinearLayout chip =
            m.pill(
                0,
                ASPECT_LABELS[i],
                active ? m.chip : 0xff26232d,
                active ? m.onChip : Color.WHITE,
                () -> {
                  cropAspect = aspect;
                  applyAspectPreset(aspect);
                  renderToolPanel();
                  canvasView.invalidate();
                });
        m.put(row, chip, WRAP, WRAP, 0);
        m.gap(row, 6);
      }
      m.gap(toolPanel, 6);
      m.add(
          toolPanel,
          m.one("Drag corners to crop", 12, 0xffaaa4b4, false));
    } else if (tab == 1) {
      LinearLayout row = m.add(toolPanel, m.row());
      row.setGravity(Gravity.CENTER);
      toolChip(row, ic_rotate_right, "Rotate 90°", () -> {
        rotation = (rotation + 90) % 360;
        canvasView.invalidate();
      });
      m.gap(row, 6);
      toolChip(row, ic_swap_horiz, "Flip H", () -> {
        flipX = !flipX;
        canvasView.invalidate();
      });
      m.gap(row, 6);
      toolChip(row, ic_swap_vert, "Flip V", () -> {
        flipY = !flipY;
        canvasView.invalidate();
      });
      m.gap(row, 6);
      toolChip(row, ic_reset_settings, "Reset", () -> {
        rotation = 0;
        flipX = flipY = false;
        cropNorm.set(0f, 0f, 1f, 1f);
        cropAspect = 0f;
        canvasView.invalidate();
      });
    } else if (tab == 2) {
      sliderRow("Brightness", Math.round((brightness + 1f) * 50f), p -> {
        brightness = (p - 50) / 50f;
        canvasView.invalidate();
      });
      sliderRow("Contrast", Math.round(contrast * 50f), p -> {
        contrast = Math.max(0.2f, p / 50f);
        canvasView.invalidate();
      });
      sliderRow("Saturation", Math.round(saturation * 50f), p -> {
        saturation = p / 50f;
        canvasView.invalidate();
      });
      sliderRow("Warmth", Math.round((warmth + 1f) * 50f), p -> {
        warmth = (p - 50) / 50f;
        canvasView.invalidate();
      });
    } else {
      LinearLayout row = m.add(toolPanel, m.row());
      row.setGravity(Gravity.CENTER_VERTICAL);
      for (int c : DRAW_COLORS) {
        View dot = m.put(row, new View(m), 30, 30, 0);
        android.graphics.drawable.GradientDrawable g = m.shape(c, 15);
        if (c == drawColor) g.setStroke(m.dp(3), m.accent);
        dot.setBackground(g);
        dot.setOnClickListener(
            v -> {
              drawColor = c;
              renderToolPanel();
            });
        m.gap(row, 10);
      }
      m.put(row, new Space(m), 0, 1, 1);
      toolChip(row, ic_undo, "Undo", () -> {
        if (!strokes.isEmpty()) {
          strokes.remove(strokes.size() - 1);
          canvasView.invalidate();
        }
      });
      m.gap(row, 6);
      toolChip(row, ic_delete, "Clear", () -> {
        strokes.clear();
        canvasView.invalidate();
      });
    }
  }

  private void toolChip(LinearLayout parent, int iconRes, String label, Runnable click) {
    LinearLayout btn = m.put(parent, m.pill(iconRes, label, 0xff26232d, Color.WHITE, click), WRAP, 40, 0);
    m.pad(btn, 11, 0);
  }

  private void sliderRow(String label, int progress, java.util.function.IntConsumer onChange) {
    LinearLayout row = m.add(toolPanel, m.row());
    TextView tv = m.put(row, m.one(label, 12, 0xffd0cbd9, true), 76, WRAP, 0);
    tv.setGravity(Gravity.CENTER_VERTICAL);
    SeekBar sb = m.put(row, new SeekBar(m), 0, WRAP, 1);
    sb.setMax(100);
    sb.setProgress(Math.max(0, Math.min(100, progress)));
    sb.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int p, boolean user) {
            if (user) onChange.accept(p);
          }

          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}
        });
  }

  private void applyAspectPreset(float aspect) {
    if (aspect <= 0f || source == null) {
      cropNorm.set(0f, 0f, 1f, 1f);
      return;
    }
    boolean swapped = rotation == 90 || rotation == 270;
    float imgW = swapped ? source.getHeight() : source.getWidth();
    float imgH = swapped ? source.getWidth() : source.getHeight();
    float imgRatio = imgW / Math.max(1f, imgH);
    if (imgRatio > aspect) {
      float wNorm = aspect / imgRatio;
      float left = (1f - wNorm) / 2f;
      cropNorm.set(left, 0f, left + wNorm, 1f);
    } else {
      float hNorm = imgRatio / aspect;
      float top = (1f - hNorm) / 2f;
      cropNorm.set(0f, top, 1f, top + hNorm);
    }
  }

  private ColorMatrix buildColorMatrix() {
    ColorMatrix cm = new ColorMatrix();
    cm.setSaturation(saturation);
    float b = brightness * 100f;
    float c = contrast;
    float t = (-0.5f * c + 0.5f) * 255f + b;
    float w = warmth * 26f;
    ColorMatrix adjust =
        new ColorMatrix(
            new float[] {
              c, 0, 0, 0, t + w,
              0, c, 0, 0, t,
              0, 0, c, 0, t - w,
              0, 0, 0, 1, 0
            });
    cm.postConcat(adjust);
    return cm;
  }

  private void save() {
    if (owner != null) owner.dismiss();
    final int rot = rotation;
    final boolean fx = flipX, fy = flipY;
    final RectF crop = new RectF(cropNorm);
    final ColorMatrix cm = buildColorMatrix();
    final List<Stroke> drawn = new ArrayList<>(strokes);
    final RectF shownRect = new RectF(canvasView.imageRect);
    final File folder = file.getParentFile();

    m.transfer(
        "Saving photo",
        () -> {
          Bitmap full = decodeEditable(file, 4096);
          Disk.check(full != null, "Unable to decode original image");
          Bitmap transformed = full;
          try {
            if (rot != 0 || fx || fy) {
              Matrix mat = new Matrix();
              if (fx || fy) mat.postScale(fx ? -1f : 1f, fy ? -1f : 1f);
              if (rot != 0) mat.postRotate(rot);
              transformed =
                  Bitmap.createBitmap(full, 0, 0, full.getWidth(), full.getHeight(), mat, true);
              if (transformed != full) full.recycle();
            }

            // Apply color filter + draw strokes
            Bitmap styled =
                Bitmap.createBitmap(
                    transformed.getWidth(), transformed.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(styled);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            p.setColorFilter(new ColorMatrixColorFilter(cm));
            c.drawBitmap(transformed, 0, 0, p);

            if (!drawn.isEmpty() && shownRect.width() > 0 && shownRect.height() > 0) {
              float sx = styled.getWidth() / shownRect.width();
              float sy = styled.getHeight() / shownRect.height();
              Matrix pm = new Matrix();
              pm.postTranslate(-shownRect.left, -shownRect.top);
              pm.postScale(sx, sy);
              Paint dp = new Paint(Paint.ANTI_ALIAS_FLAG);
              dp.setStyle(Paint.Style.STROKE);
              dp.setStrokeCap(Paint.Cap.ROUND);
              dp.setStrokeJoin(Paint.Join.ROUND);
              for (Stroke st : drawn) {
                Path scaled = new Path(st.path);
                scaled.transform(pm);
                dp.setColor(st.color);
                dp.setStrokeWidth(st.width * ((sx + sy) / 2f));
                c.drawPath(scaled, dp);
              }
            }
            transformed.recycle();

            // Apply crop
            int cx = Math.max(0, Math.round(crop.left * styled.getWidth()));
            int cy = Math.max(0, Math.round(crop.top * styled.getHeight()));
            int cw = Math.max(1, Math.min(styled.getWidth() - cx, Math.round(crop.width() * styled.getWidth())));
            int ch = Math.max(1, Math.min(styled.getHeight() - cy, Math.round(crop.height() * styled.getHeight())));
            Bitmap output =
                (cx == 0 && cy == 0 && cw == styled.getWidth() && ch == styled.getHeight())
                    ? styled
                    : Bitmap.createBitmap(styled, cx, cy, cw, ch);
            if (output != styled) styled.recycle();

            String ext = Disk.ext(file).toLowerCase(Locale.ROOT);
            Bitmap.CompressFormat fmt =
                ext.equals("png")
                    ? Bitmap.CompressFormat.PNG
                    : ext.equals("webp")
                        ? Bitmap.CompressFormat.WEBP_LOSSY
                        : Bitmap.CompressFormat.JPEG;
            String outExt = ext.equals("png") ? "png" : ext.equals("webp") ? "webp" : "jpg";
            String baseName = file.getName();
            int dot = baseName.lastIndexOf('.');
            if (dot > 0) baseName = baseName.substring(0, dot);
            File dest = Disk.unique(folder, baseName + " edited." + outExt);
            try (OutputStream out = new FileOutputStream(dest)) {
              Disk.check(output.compress(fmt, 92, out), "Failed to save edited photo");
            } finally {
              output.recycle();
            }
            try {
              MediaScannerConnection.scanFile(
                  m.getApplicationContext(), new String[] {dest.getPath()}, null, null);
            } catch (RuntimeException ignored) {
            }
            return "Saved " + dest.getName();
          } catch (Throwable t) {
            if (!full.isRecycled()) full.recycle();
            if (transformed != full && !transformed.isRecycled()) transformed.recycle();
            throw t;
          }
        },
        () -> m.reveal(folder));
  }

  private final class EditorCanvas extends View {
    final RectF imageRect = new RectF();
    final Paint imgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    final Paint drawPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint dimPaint = new Paint();
    final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    Path activePath;
    int dragCorner = -1; // 0=TL, 1=TR, 2=BL, 3=BR

    EditorCanvas(Context c) {
      super(c);
      drawPaint.setStyle(Paint.Style.STROKE);
      drawPaint.setStrokeCap(Paint.Cap.ROUND);
      drawPaint.setStrokeJoin(Paint.Join.ROUND);
      dimPaint.setColor(0x99000000);
      boxPaint.setStyle(Paint.Style.STROKE);
      boxPaint.setStrokeWidth(m.dp(2));
      boxPaint.setColor(Color.WHITE);
      handlePaint.setColor(m.accent);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      if (source == null || source.isRecycled()) return;
      int vw = getWidth(), vh = getHeight();
      int pad = m.dp(18);
      boolean swapped = rotation == 90 || rotation == 270;
      float iw = swapped ? source.getHeight() : source.getWidth();
      float ih = swapped ? source.getWidth() : source.getHeight();
      float scale = Math.min((vw - pad * 2f) / iw, (vh - pad * 2f) / ih);
      float dw = iw * scale, dh = ih * scale;
      float left = (vw - dw) / 2f, top = (vh - dh) / 2f;
      imageRect.set(left, top, left + dw, top + dh);

      canvas.save();
      canvas.translate(vw / 2f, vh / 2f);
      canvas.scale(flipX ? -1f : 1f, flipY ? -1f : 1f);
      canvas.rotate(rotation);
      float rawW = source.getWidth() * scale;
      float rawH = source.getHeight() * scale;
      imgPaint.setColorFilter(new ColorMatrixColorFilter(buildColorMatrix()));
      canvas.drawBitmap(source, null, new RectF(-rawW / 2f, -rawH / 2f, rawW / 2f, rawH / 2f), imgPaint);
      canvas.restore();

      for (Stroke st : strokes) {
        drawPaint.setColor(st.color);
        drawPaint.setStrokeWidth(st.width);
        canvas.drawPath(st.path, drawPaint);
      }

      if (tab == 0) {
        float cl = imageRect.left + cropNorm.left * imageRect.width();
        float ct = imageRect.top + cropNorm.top * imageRect.height();
        float cr = imageRect.left + cropNorm.right * imageRect.width();
        float cb = imageRect.top + cropNorm.bottom * imageRect.height();
        canvas.drawRect(imageRect.left, imageRect.top, imageRect.right, ct, dimPaint);
        canvas.drawRect(imageRect.left, cb, imageRect.right, imageRect.bottom, dimPaint);
        canvas.drawRect(imageRect.left, ct, cl, cb, dimPaint);
        canvas.drawRect(cr, ct, imageRect.right, cb, dimPaint);
        canvas.drawRect(cl, ct, cr, cb, boxPaint);
        float hr = m.dp(8);
        canvas.drawCircle(cl, ct, hr, handlePaint);
        canvas.drawCircle(cr, ct, hr, handlePaint);
        canvas.drawCircle(cl, cb, hr, handlePaint);
        canvas.drawCircle(cr, cb, hr, handlePaint);
      }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      if (tab == 3) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
          activePath = new Path();
          activePath.moveTo(e.getX(), e.getY());
          strokes.add(new Stroke(activePath, drawColor, drawStroke));
          invalidate();
          return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE && activePath != null) {
          activePath.lineTo(e.getX(), e.getY());
          invalidate();
          return true;
        }
        activePath = null;
        return true;
      }
      if (tab == 0 && imageRect.width() > 0 && imageRect.height() > 0) {
        float x = Math.max(imageRect.left, Math.min(imageRect.right, e.getX()));
        float y = Math.max(imageRect.top, Math.min(imageRect.bottom, e.getY()));
        float nx = (x - imageRect.left) / imageRect.width();
        float ny = (y - imageRect.top) / imageRect.height();
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
          float cl = imageRect.left + cropNorm.left * imageRect.width();
          float ct = imageRect.top + cropNorm.top * imageRect.height();
          float cr = imageRect.left + cropNorm.right * imageRect.width();
          float cb = imageRect.top + cropNorm.bottom * imageRect.height();
          float best = m.dp(42);
          dragCorner = -1;
          float[] xs = {cl, cr, cl, cr};
          float[] ys = {ct, ct, cb, cb};
          for (int i = 0; i < 4; i++) {
            float d = (float) Math.hypot(e.getX() - xs[i], e.getY() - ys[i]);
            if (d < best) {
              best = d;
              dragCorner = i;
            }
          }
          return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE && dragCorner >= 0) {
          float minSize = 0.12f;
          if (dragCorner == 0) {
            cropNorm.left = Math.min(cropNorm.right - minSize, nx);
            cropNorm.top = Math.min(cropNorm.bottom - minSize, ny);
          } else if (dragCorner == 1) {
            cropNorm.right = Math.max(cropNorm.left + minSize, nx);
            cropNorm.top = Math.min(cropNorm.bottom - minSize, ny);
          } else if (dragCorner == 2) {
            cropNorm.left = Math.min(cropNorm.right - minSize, nx);
            cropNorm.bottom = Math.max(cropNorm.top + minSize, ny);
          } else {
            cropNorm.right = Math.max(cropNorm.left + minSize, nx);
            cropNorm.bottom = Math.max(cropNorm.top + minSize, ny);
          }
          invalidate();
          return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
          dragCorner = -1;
          return true;
        }
      }
      return super.onTouchEvent(e);
    }
  }
}
