package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.text.TextUtils;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/**
 * Offline, zero-dependency Photo Editor styled with a dark Material 3 Expressive UI:
 * - Top bar: close circle on left, "Save Copy" pill + dropdown menu on right
 * - Center canvas: rounded white crop frame with L-handles, freehand drawing, live adjustments
 * - Bottom 3-tier controls: M3 thick slider, mode tabs (Crop / Draw / Adjust / Filters / More),
 *   and contextual sub-tool row.
 */
final class PhotoEditor {
  private static final int BG = 0xff090a0e;
  private static final int PANEL_BG = 0xff0d0f14;
  private static final int BTN_DARK = 0xff23262f;
  private static final int PILL_ACCENT = 0xffb3c5ff;
  private static final int ON_ACCENT = 0xff162756;
  private static final int TEXT_PRI = 0xfff0f2f8;
  private static final int TEXT_MUTED = 0xff9aa0ae;
  private static final int TRACK_BG = 0xff2a2e38;

  private static final int[] DRAW_COLORS = {
    0xffff5b35,
    0xffffffff,
    0xff111111,
    0xffff5252,
    0xffffd740,
    0xff69f0ae,
    0xff40c4ff,
    0xffb388ff,
    0xffff80ab
  };

  private static final String[] MODE_TABS = {"Crop", "Draw", "Adjust", "Filters", "More"};

  private static final String[] ASPECT_LABELS = {"Free", "1:1", "4:3", "3:4", "16:9", "9:16"};
  private static final float[] ASPECT_VALUES = {0f, 1f, 4f / 3f, 3f / 4f, 16f / 9f, 9f / 16f};

  private static final String[] ADJUST_NAMES = {
    "Contrast",
    "Brightness",
    "Saturation",
    "Black Point",
    "White Point",
    "Warmth",
    "Color Tint",
    "Highlights"
  };
  private static final int[] ADJUST_ICONS = {
    ic_contrast,
    ic_light_mode,
    ic_palette,
    ic_dark_mode,
    ic_visibility,
    ic_tune,
    ic_brush,
    ic_image_fill
  };

  private static final String[] FILTER_NAMES = {
    "None", "Vivid", "Warm", "Cool", "B&W", "Noir", "Fade", "Vintage"
  };

  final Main m;
  final File file;
  Dialog owner;
  Bitmap source;
  EditorCanvas canvasView;
  LinearLayout tray;
  FrameLayout sliderHost;
  LinearLayout subToolHost;
  final TextView[] tabViews = new TextView[MODE_TABS.length];

  int tab = 0; // 0=Crop, 1=Draw, 2=Adjust, 3=Filters, 4=More
  int rotation; // 0, 90, 180, 270
  boolean flipX, flipY;
  float cropScale = 1f;
  boolean showCropScaleSlider;
  boolean showCropRatioBar;
  RectF cropNorm = new RectF(0f, 0f, 1f, 1f);
  float cropAspect;

  boolean drawEnabled = true;
  int drawColor = DRAW_COLORS[0];
  float drawStroke = 14f;
  final List<Stroke> strokes = new ArrayList<>();

  // 0=Contrast, 1=Brightness, 2=Saturation, 3=Black Point, 4=White Point, 5=Warmth, 6=Tint, 7=Highlights
  int adjustIndex = 0;
  final float[] adjustValues = new float[ADJUST_NAMES.length]; // -1f..1f

  int filterIndex = 0;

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
    root.setBackgroundColor(BG);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          Insets a =
              insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          v.setPadding(a.left, a.top, a.right, a.bottom);
          return insets;
        });

    // Top bar: close circle on left, "Save Copy" pill + dropdown circle on right
    LinearLayout top = m.add(root, m.row());
    top.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(top, 14, 10);

    ImageView close = circleButton(top, ic_close, "Close editor", BTN_DARK, TEXT_PRI, 44, owner::cancel);
    close.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    m.put(top, new Space(m), 0, 1, 1);

    TextView saveCopy = m.one("Save Copy", 14, ON_ACCENT, true);
    saveCopy.setGravity(Gravity.CENTER);
    m.pad(saveCopy, 20, 0);
    saveCopy.setBackground(m.shape(PILL_ACCENT, 22));
    saveCopy.setOnClickListener(v -> save(false));
    m.put(top, saveCopy, WRAP, 44, 0);

    m.gap(top, 6);
    ImageView moreSave =
        circleButton(
            top,
            ic_arrow_drop_down,
            "Save options",
            PILL_ACCENT,
            ON_ACCENT,
            44,
            () -> showSaveMenu(saveCopy));
    moreSave.setScaleType(ImageView.ScaleType.CENTER_INSIDE);

    // Interactive preview canvas
    canvasView = new EditorCanvas(m);
    m.put(root, canvasView, MATCH, 0, 1);

    // Bottom 3-tier controls tray
    tray = m.add(root, m.col());
    tray.setBackgroundColor(PANEL_BG);
    m.pad(tray, 12, 8);

    // Tier 1: contextual slider host (Draw thickness, Adjust intensity, Crop scale/ratio)
    sliderHost = m.add(tray, new FrameLayout(m));
    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(MATCH, WRAP);
    slp.bottomMargin = m.dp(8);
    sliderHost.setLayoutParams(slp);

    // Tier 2: primary mode tabs (Crop / Draw / Adjust / Filters / More)
    HorizontalScrollView tabScroll = m.add(tray, new HorizontalScrollView(m));
    tabScroll.setHorizontalScrollBarEnabled(false);
    tabScroll.setFillViewport(true);
    LinearLayout tabRow = m.row();
    tabRow.setGravity(Gravity.CENTER);
    tabScroll.addView(
        tabRow, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_HORIZONTAL));
    for (int i = 0; i < MODE_TABS.length; i++) {
      final int idx = i;
      TextView tv = m.put(tabRow, m.one(MODE_TABS[i], 14, TEXT_PRI, true), WRAP, 38, 0);
      tv.setGravity(Gravity.CENTER);
      m.pad(tv, 16, 0);
      tv.setOnClickListener(
          v -> {
            if (tab == idx) return;
            tab = idx;
            showCropScaleSlider = false;
            showCropRatioBar = false;
            animateTray();
            updateTabs();
            renderControls();
            canvasView.invalidate();
          });
      tabViews[i] = tv;
      if (i < MODE_TABS.length - 1) m.gap(tabRow, 4);
    }

    m.gap(tray, 10);

    // Tier 3: contextual sub-tool row
    subToolHost = m.add(tray, m.col());
    subToolHost.setMinimumHeight(m.dp(72));
    subToolHost.setGravity(Gravity.CENTER_VERTICAL);
    m.gap(tray, 6);

    updateTabs();
    renderControls();

    Window w = owner.getWindow();
    w.setDecorFitsSystemWindows(false);
    w.setBackgroundDrawable(new ColorDrawable(BG));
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

  private void animateTray() {
    AutoTransition t = new AutoTransition();
    t.setDuration(180);
    t.setInterpolator(Motion.EASE);
    TransitionManager.beginDelayedTransition(tray, t);
  }

  private ImageView circleButton(
      LinearLayout parent, int iconRes, String desc, int bg, int tint, int sizeDp, Runnable click) {
    ImageView iv = new ImageView(m);
    iv.setImageResource(iconRes);
    iv.setColorFilter(tint);
    iv.setContentDescription(desc);
    iv.setBackground(m.shape(bg, sizeDp / 2));
    int p = Math.max(m.dp(9), m.dp(sizeDp) / 4);
    iv.setPadding(p, p, p, p);
    iv.setOnClickListener(v -> click.run());
    return m.put(parent, iv, sizeDp, sizeDp, 0);
  }

  private void showSaveMenu(View anchor) {
    PopupMenu pm = new PopupMenu(m, anchor);
    pm.getMenu().add(0, 1, 0, "Save Copy");
    pm.getMenu().add(0, 2, 1, "Overwrite Original");
    pm.getMenu().add(0, 3, 2, "Reset All Edits");
    pm.setOnMenuItemClickListener(
        item -> {
          if (item.getItemId() == 1) {
            save(false);
            return true;
          }
          if (item.getItemId() == 2) {
            confirmOverwrite();
            return true;
          }
          if (item.getItemId() == 3) {
            resetAll();
            return true;
          }
          return false;
        });
    pm.show();
  }

  private void confirmOverwrite() {
    new AlertDialog.Builder(m)
        .setTitle("Overwrite original?")
        .setMessage("This replaces " + file.getName() + " with your edited version.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Overwrite", (d, w) -> save(true))
        .show();
  }

  private void resetAll() {
    rotation = 0;
    flipX = flipY = false;
    cropScale = 1f;
    cropNorm.set(0f, 0f, 1f, 1f);
    cropAspect = 0f;
    strokes.clear();
    Arrays.fill(adjustValues, 0f);
    filterIndex = 0;
    animateTray();
    renderControls();
    canvasView.invalidate();
  }

  private void updateTabs() {
    for (int i = 0; i < tabViews.length; i++) {
      boolean active = i == tab;
      tabViews[i].setBackground(active ? m.shape(PILL_ACCENT, 19) : null);
      tabViews[i].setTextColor(active ? ON_ACCENT : 0xffcfd4e2);
    }
  }

  private void renderControls() {
    sliderHost.removeAllViews();
    subToolHost.removeAllViews();

    if (tab == 0) renderCropTools();
    else if (tab == 1) renderDrawTools();
    else if (tab == 2) renderAdjustTools();
    else if (tab == 3) renderFilterTools();
    else renderMoreTools();
  }

  private void renderCropTools() {
    if (showCropScaleSlider) {
      sliderHost.setVisibility(View.VISIBLE);
      M3Slider scaleSlider =
          new M3Slider(
              m,
              false,
              (cropScale - 1f) / 2f,
              v -> {
                cropScale = 1f + v * 2f;
                canvasView.invalidate();
              });
      sliderHost.addView(scaleSlider, new FrameLayout.LayoutParams(MATCH, m.dp(40)));
    } else if (showCropRatioBar) {
      sliderHost.setVisibility(View.VISIBLE);
      HorizontalScrollView hs = new HorizontalScrollView(m);
      hs.setHorizontalScrollBarEnabled(false);
      LinearLayout row = m.row();
      row.setGravity(Gravity.CENTER_VERTICAL);
      hs.addView(row);
      for (int i = 0; i < ASPECT_LABELS.length; i++) {
        final float aspect = ASPECT_VALUES[i];
        boolean active = Math.abs(cropAspect - aspect) < 0.01f;
        TextView chip = m.one(ASPECT_LABELS[i], 13, active ? ON_ACCENT : TEXT_PRI, true);
        chip.setGravity(Gravity.CENTER);
        m.pad(chip, 14, 0);
        chip.setBackground(m.shape(active ? PILL_ACCENT : BTN_DARK, 18));
        chip.setOnClickListener(
            v -> {
              cropAspect = aspect;
              applyAspectPreset(aspect);
              renderControls();
              canvasView.invalidate();
            });
        m.put(row, chip, WRAP, 34, 0);
        if (i < ASPECT_LABELS.length - 1) m.gap(row, 6);
      }
      sliderHost.addView(hs, new FrameLayout.LayoutParams(MATCH, m.dp(40)));
    } else {
      sliderHost.setVisibility(View.GONE);
    }

    LinearLayout row = m.add(subToolHost, m.row());
    row.setGravity(Gravity.CENTER);
    subAction(row, ic_rotate_right, "Rotate", false, () -> {
      rotation = (rotation + 90) % 360;
      canvasView.invalidate();
    });
    subAction(row, ic_crop_free, "Ratio", showCropRatioBar, () -> {
      showCropRatioBar = !showCropRatioBar;
      showCropScaleSlider = false;
      animateTray();
      renderControls();
    });
    subAction(row, ic_zoom_in, "Scale", showCropScaleSlider, () -> {
      showCropScaleSlider = !showCropScaleSlider;
      showCropRatioBar = false;
      animateTray();
      renderControls();
    });
    subAction(row, ic_reset_settings, "Reset", false, () -> {
      rotation = 0;
      flipX = flipY = false;
      cropScale = 1f;
      cropNorm.set(0f, 0f, 1f, 1f);
      cropAspect = 0f;
      showCropScaleSlider = false;
      showCropRatioBar = false;
      animateTray();
      renderControls();
      canvasView.invalidate();
    });
  }

  private void renderDrawTools() {
    sliderHost.setVisibility(View.VISIBLE);
    M3Slider sizeSlider =
        new M3Slider(
            m,
            false,
            (drawStroke - 3f) / 45f,
            v -> drawStroke = 3f + v * 45f);
    sliderHost.addView(sizeSlider, new FrameLayout.LayoutParams(MATCH, m.dp(40)));

    LinearLayout row = m.add(subToolHost, m.row());
    row.setGravity(Gravity.CENTER);

    circleButton(
        row,
        ic_edit,
        "Draw mode",
        drawEnabled ? PILL_ACCENT : BTN_DARK,
        drawEnabled ? ON_ACCENT : TEXT_PRI,
        48,
        () -> {
          drawEnabled = !drawEnabled;
          renderControls();
        });
    m.gap(row, 14);

    ImageView undo =
        circleButton(
            row,
            ic_undo,
            "Undo",
            BTN_DARK,
            strokes.isEmpty() ? 0x559aa0ae : TEXT_PRI,
            48,
            () -> {
              if (!strokes.isEmpty()) {
                strokes.remove(strokes.size() - 1);
                canvasView.invalidate();
                renderControls();
              }
            });
    undo.setEnabled(!strokes.isEmpty());
    m.gap(row, 14);

    // Wide color swatch pill matching the video
    View swatch = m.put(row, new View(m), 76, 48, 0);
    GradientDrawable sg = m.shape(drawColor, 24);
    sg.setStroke(m.dp(2), 0x33ffffff);
    swatch.setBackground(sg);
    swatch.setContentDescription("Brush color");
    swatch.setOnClickListener(v -> showColorPicker());
    m.gap(row, 14);

    ImageView clear =
        circleButton(
            row,
            ic_delete,
            "Clear drawing",
            BTN_DARK,
            strokes.isEmpty() ? 0x559aa0ae : TEXT_PRI,
            48,
            () -> {
              strokes.clear();
              canvasView.invalidate();
              renderControls();
            });
    clear.setEnabled(!strokes.isEmpty());
  }

  private void showColorPicker() {
    LinearLayout panel = m.col();
    panel.setBackground(m.shape(0xff181b22, 24));
    m.pad(panel, 18, 16);
    m.add(panel, m.one("Brush color", 16, TEXT_PRI, true));
    m.gap(panel, 12);
    LinearLayout row = m.add(panel, m.row());
    row.setGravity(Gravity.CENTER);
    Dialog d = new Dialog(m);
    for (int c : DRAW_COLORS) {
      View dot = m.put(row, new View(m), 34, 34, 0);
      GradientDrawable g = m.shape(c, 17);
      if (c == drawColor) g.setStroke(m.dp(3), PILL_ACCENT);
      else g.setStroke(m.dp(1), 0x44ffffff);
      dot.setBackground(g);
      dot.setOnClickListener(
          v -> {
            drawColor = c;
            drawEnabled = true;
            d.dismiss();
            renderControls();
          });
      m.gap(row, 8);
    }
    d.setContentView(panel);
    if (d.getWindow() != null) d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    d.show();
  }

  private void renderAdjustTools() {
    sliderHost.setVisibility(View.VISIBLE);
    float norm = (adjustValues[adjustIndex] + 1f) / 2f;
    M3Slider slider =
        new M3Slider(
            m,
            true,
            norm,
            v -> {
              adjustValues[adjustIndex] = (v - 0.5f) * 2f;
              canvasView.invalidate();
            });
    sliderHost.addView(slider, new FrameLayout.LayoutParams(MATCH, m.dp(40)));

    HorizontalScrollView hs = m.add(subToolHost, new HorizontalScrollView(m));
    hs.setHorizontalScrollBarEnabled(false);
    LinearLayout row = m.row();
    row.setGravity(Gravity.CENTER_VERTICAL);
    hs.addView(row);

    for (int i = 0; i < ADJUST_NAMES.length; i++) {
      final int idx = i;
      boolean active = i == adjustIndex;
      LinearLayout item = m.col();
      item.setGravity(Gravity.CENTER_HORIZONTAL);
      m.pad(item, 8, 2);

      FrameLayout iconWrap = m.put(item, new FrameLayout(m), 48, 36, 0);
      if (active) iconWrap.setBackground(m.shape(PILL_ACCENT, 18));
      ImageView iv = new ImageView(m);
      iv.setImageResource(ADJUST_ICONS[i]);
      iv.setColorFilter(active ? ON_ACCENT : TEXT_PRI);
      iconWrap.addView(iv, new FrameLayout.LayoutParams(m.dp(22), m.dp(22), Gravity.CENTER));

      m.gap(item, 4);
      TextView lbl = m.one(ADJUST_NAMES[i], 11, active ? TEXT_PRI : TEXT_MUTED, active);
      lbl.setGravity(Gravity.CENTER);
      lbl.setSingleLine(true);
      m.add(item, lbl);

      item.setOnClickListener(
          v -> {
            adjustIndex = idx;
            renderControls();
          });
      m.put(row, item, WRAP, WRAP, 0);
      if (i < ADJUST_NAMES.length - 1) m.gap(row, 4);
    }
  }

  private void renderFilterTools() {
    sliderHost.setVisibility(View.VISIBLE);
    HorizontalScrollView hs = new HorizontalScrollView(m);
    hs.setHorizontalScrollBarEnabled(false);
    LinearLayout row = m.row();
    row.setGravity(Gravity.CENTER_VERTICAL);
    hs.addView(row);
    for (int i = 0; i < FILTER_NAMES.length; i++) {
      final int idx = i;
      boolean active = i == filterIndex;
      TextView chip = m.one(FILTER_NAMES[i], 13, active ? ON_ACCENT : TEXT_PRI, true);
      chip.setGravity(Gravity.CENTER);
      m.pad(chip, 16, 0);
      chip.setBackground(m.shape(active ? PILL_ACCENT : BTN_DARK, 19));
      chip.setOnClickListener(
          v -> {
            filterIndex = idx;
            renderControls();
            canvasView.invalidate();
          });
      m.put(row, chip, WRAP, 38, 0);
      if (i < FILTER_NAMES.length - 1) m.gap(row, 6);
    }
    sliderHost.addView(hs, new FrameLayout.LayoutParams(MATCH, m.dp(40)));

    LinearLayout bar = m.add(subToolHost, m.row());
    bar.setGravity(Gravity.CENTER);
    circleButton(
        bar,
        ic_reset_settings,
        "Clear filter",
        BTN_DARK,
        TEXT_PRI,
        44,
        () -> {
          filterIndex = 0;
          renderControls();
          canvasView.invalidate();
        });
    m.gap(bar, 10);
    TextView selected =
        m.one(
            filterIndex == 0 ? "Original" : FILTER_NAMES[filterIndex] + " · Selected",
            13,
            TEXT_PRI,
            true);
    selected.setGravity(Gravity.CENTER);
    m.pad(selected, 18, 0);
    selected.setBackground(m.shape(BTN_DARK, 22));
    m.put(bar, selected, WRAP, 44, 0);
  }

  private void renderMoreTools() {
    sliderHost.setVisibility(View.GONE);
    LinearLayout row = m.add(subToolHost, m.row());
    row.setGravity(Gravity.CENTER);
    subAction(row, ic_swap_horiz, "Flip H", flipX, () -> {
      flipX = !flipX;
      renderControls();
      canvasView.invalidate();
    });
    subAction(row, ic_swap_vert, "Flip V", flipY, () -> {
      flipY = !flipY;
      renderControls();
      canvasView.invalidate();
    });
    subAction(row, ic_reset_settings, "Reset All", false, this::resetAll);
    subAction(row, ic_file_save, "Overwrite", false, this::confirmOverwrite);
  }

  private void subAction(
      LinearLayout parent, int iconRes, String label, boolean active, Runnable click) {
    LinearLayout item = m.col();
    item.setGravity(Gravity.CENTER_HORIZONTAL);
    m.pad(item, 6, 4);
    FrameLayout iconWrap = m.put(item, new FrameLayout(m), 48, 36, 0);
    if (active) iconWrap.setBackground(m.shape(PILL_ACCENT, 18));
    ImageView iv = new ImageView(m);
    iv.setImageResource(iconRes);
    iv.setColorFilter(active ? ON_ACCENT : TEXT_PRI);
    iconWrap.addView(iv, new FrameLayout.LayoutParams(m.dp(22), m.dp(22), Gravity.CENTER));
    m.gap(item, 4);
    TextView lbl = m.one(label, 12, active ? TEXT_PRI : TEXT_MUTED, active);
    lbl.setGravity(Gravity.CENTER);
    lbl.setEllipsize(TextUtils.TruncateAt.END);
    m.add(item, lbl);
    item.setOnClickListener(v -> click.run());
    m.put(parent, item, 0, WRAP, 1);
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
    float contrast = 1f + adjustValues[0] * 0.7f;
    float brightness = adjustValues[1] * 110f;
    float saturation = Math.max(0f, 1f + adjustValues[2]);
    float blackPoint = adjustValues[3] * 45f;
    float whitePoint = 1f + adjustValues[4] * 0.45f;
    float warmth = adjustValues[5] * 28f;
    float tint = adjustValues[6] * 24f;
    float highlights = adjustValues[7] * 0.3f;

    ColorMatrix cm = new ColorMatrix();
    cm.setSaturation(saturation);

    float c = Math.max(0.15f, contrast * whitePoint + highlights);
    float t = (-0.5f * c + 0.5f) * 255f + brightness - blackPoint;
    cm.postConcat(
        new ColorMatrix(
            new float[] {
              c, 0, 0, 0, t + warmth + tint * 0.4f,
              0, c, 0, 0, t - tint * 0.5f,
              0, 0, c, 0, t - warmth + tint * 0.4f,
              0, 0, 0, 1, 0
            }));

    if (filterIndex == 1) { // Vivid
      ColorMatrix v = new ColorMatrix();
      v.setSaturation(1.38f);
      cm.postConcat(v);
    } else if (filterIndex == 2) { // Warm
      cm.postConcat(
          new ColorMatrix(
              new float[] {
                1.08f, 0, 0, 0, 14,
                0, 1.02f, 0, 0, 4,
                0, 0, 0.90f, 0, -10,
                0, 0, 0, 1, 0
              }));
    } else if (filterIndex == 3) { // Cool
      cm.postConcat(
          new ColorMatrix(
              new float[] {
                0.92f, 0, 0, 0, -8,
                0, 1.01f, 0, 0, 2,
                0, 0, 1.12f, 0, 14,
                0, 0, 0, 1, 0
              }));
    } else if (filterIndex == 4) { // B&W
      ColorMatrix bw = new ColorMatrix();
      bw.setSaturation(0f);
      cm.postConcat(bw);
    } else if (filterIndex == 5) { // Noir
      ColorMatrix bw = new ColorMatrix();
      bw.setSaturation(0f);
      cm.postConcat(bw);
      cm.postConcat(
          new ColorMatrix(
              new float[] {
                1.35f, 0, 0, 0, -40,
                0, 1.35f, 0, 0, -40,
                0, 0, 1.35f, 0, -40,
                0, 0, 0, 1, 0
              }));
    } else if (filterIndex == 6) { // Fade
      cm.postConcat(
          new ColorMatrix(
              new float[] {
                0.88f, 0, 0, 0, 22,
                0, 0.88f, 0, 0, 22,
                0, 0, 0.92f, 0, 26,
                0, 0, 0, 1, 0
              }));
    } else if (filterIndex == 7) { // Vintage
      cm.postConcat(
          new ColorMatrix(
              new float[] {
                0.393f, 0.769f, 0.189f, 0, 0,
                0.349f, 0.686f, 0.168f, 0, 0,
                0.272f, 0.534f, 0.131f, 0, 0,
                0, 0, 0, 1, 0
              }));
    }
    return cm;
  }

  private void save(boolean overwrite) {
    if (owner != null) owner.dismiss();
    final int rot = rotation;
    final boolean fx = flipX, fy = flipY;
    final float zoom = cropScale;
    final RectF crop = new RectF(cropNorm);
    final ColorMatrix cm = buildColorMatrix();
    final List<Stroke> drawn = new ArrayList<>(strokes);
    final RectF shownRect = new RectF(canvasView.imageRect);
    final File folder = file.getParentFile();

    m.transfer(
        overwrite ? "Saving photo" : "Saving copy",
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

            Bitmap styled =
                Bitmap.createBitmap(
                    transformed.getWidth(), transformed.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(styled);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            p.setColorFilter(new ColorMatrixColorFilter(cm));
            if (zoom > 1.01f) {
              c.save();
              c.scale(zoom, zoom, styled.getWidth() / 2f, styled.getHeight() / 2f);
              c.drawBitmap(transformed, 0, 0, p);
              c.restore();
            } else {
              c.drawBitmap(transformed, 0, 0, p);
            }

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

            int cx = Math.max(0, Math.round(crop.left * styled.getWidth()));
            int cy = Math.max(0, Math.round(crop.top * styled.getHeight()));
            int cw =
                Math.max(
                    1,
                    Math.min(styled.getWidth() - cx, Math.round(crop.width() * styled.getWidth())));
            int ch =
                Math.max(
                    1,
                    Math.min(
                        styled.getHeight() - cy, Math.round(crop.height() * styled.getHeight())));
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
            File dest;
            if (overwrite) {
              dest = file;
            } else {
              String baseName = file.getName();
              int dot = baseName.lastIndexOf('.');
              if (dot > 0) baseName = baseName.substring(0, dot);
              dest = Disk.unique(folder, baseName + " edited." + outExt);
            }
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

  /** Thick Material 3 Expressive pill slider with a crisp vertical bar thumb. */
  private final class M3Slider extends View {
    final boolean centered;
    final java.util.function.Consumer<Float> onChange;
    final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint gapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    float value; // 0..1

    M3Slider(
        Context c, boolean centered, float initial, java.util.function.Consumer<Float> onChange) {
      super(c);
      this.centered = centered;
      this.value = Math.max(0f, Math.min(1f, initial));
      this.onChange = onChange;
      trackPaint.setColor(TRACK_BG);
      activePaint.setColor(PILL_ACCENT);
      gapPaint.setColor(PANEL_BG);
      thumbPaint.setColor(PILL_ACCENT);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      float w = getWidth(), h = getHeight();
      float padX = m.dp(12);
      float trackH = m.dp(14);
      float cy = h / 2f;
      float left = padX, right = w - padX;
      float span = Math.max(1f, right - left);
      float tx = left + value * span;
      float radius = trackH / 2f;

      canvas.drawRoundRect(left, cy - radius, right, cy + radius, radius, radius, trackPaint);

      if (centered) {
        float mid = (left + right) / 2f;
        float al = Math.min(mid, tx), ar = Math.max(mid, tx);
        if (ar - al > 1f) {
          canvas.drawRoundRect(al, cy - radius, ar, cy + radius, radius, radius, activePaint);
        }
        // Subtle center origin dot
        canvas.drawCircle(mid, cy, m.dp(2.5f), gapPaint);
      } else {
        canvas.drawRoundRect(left, cy - radius, tx, cy + radius, radius, radius, activePaint);
      }

      // Vertical bar thumb with dark separation gap matching the M3 video style
      float thumbW = m.dp(5);
      float thumbH = m.dp(32);
      float gap = m.dp(3);
      canvas.drawRoundRect(
          tx - thumbW / 2f - gap,
          cy - thumbH / 2f,
          tx + thumbW / 2f + gap,
          cy + thumbH / 2f,
          thumbW,
          thumbW,
          gapPaint);
      canvas.drawRoundRect(
          tx - thumbW / 2f,
          cy - thumbH / 2f,
          tx + thumbW / 2f,
          cy + thumbH / 2f,
          thumbW / 2f,
          thumbW / 2f,
          thumbPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      float padX = m.dp(12);
      float span = Math.max(1f, getWidth() - padX * 2f);
      float v = Math.max(0f, Math.min(1f, (e.getX() - padX) / span));
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN
          || e.getActionMasked() == MotionEvent.ACTION_MOVE) {
        getParent().requestDisallowInterceptTouchEvent(true);
        value = v;
        if (onChange != null) onChange.accept(value);
        invalidate();
        return true;
      }
      if (e.getActionMasked() == MotionEvent.ACTION_UP
          || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
        getParent().requestDisallowInterceptTouchEvent(false);
        return true;
      }
      return super.onTouchEvent(e);
    }
  }

  private final class EditorCanvas extends View {
    final RectF imageRect = new RectF();
    final Paint imgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    final Paint drawPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint dimPaint = new Paint();
    final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    Path activePath;
    int dragMode = -1; // 0=TL, 1=TR, 2=BL, 3=BR, 4=MOVE
    float lastX, lastY;

    EditorCanvas(Context c) {
      super(c);
      drawPaint.setStyle(Paint.Style.STROKE);
      drawPaint.setStrokeCap(Paint.Cap.ROUND);
      drawPaint.setStrokeJoin(Paint.Join.ROUND);
      dimPaint.setColor(0x99000000);
      boxPaint.setStyle(Paint.Style.STROKE);
      boxPaint.setStrokeWidth(m.dp(2.5f));
      boxPaint.setColor(Color.WHITE);
      handlePaint.setStyle(Paint.Style.STROKE);
      handlePaint.setStrokeCap(Paint.Cap.ROUND);
      handlePaint.setStrokeWidth(m.dp(5));
      handlePaint.setColor(Color.WHITE);
      gridPaint.setStyle(Paint.Style.STROKE);
      gridPaint.setStrokeWidth(m.dp(1));
      gridPaint.setColor(0x44ffffff);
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
      canvas.clipRect(imageRect);
      canvas.translate(vw / 2f, vh / 2f);
      canvas.scale((flipX ? -1f : 1f) * cropScale, (flipY ? -1f : 1f) * cropScale);
      canvas.rotate(rotation);
      float rawW = source.getWidth() * scale;
      float rawH = source.getHeight() * scale;
      imgPaint.setColorFilter(new ColorMatrixColorFilter(buildColorMatrix()));
      canvas.drawBitmap(
          source, null, new RectF(-rawW / 2f, -rawH / 2f, rawW / 2f, rawH / 2f), imgPaint);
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
        float crRadius = m.dp(14);

        canvas.drawRect(imageRect.left, imageRect.top, imageRect.right, ct, dimPaint);
        canvas.drawRect(imageRect.left, cb, imageRect.right, imageRect.bottom, dimPaint);
        canvas.drawRect(imageRect.left, ct, cl, cb, dimPaint);
        canvas.drawRect(cr, ct, imageRect.right, cb, dimPaint);

        if (showCropScaleSlider || dragMode >= 0) {
          float gw = (cr - cl) / 3f, gh = (cb - ct) / 3f;
          canvas.drawLine(cl + gw, ct, cl + gw, cb, gridPaint);
          canvas.drawLine(cl + gw * 2, ct, cl + gw * 2, cb, gridPaint);
          canvas.drawLine(cl, ct + gh, cr, ct + gh, gridPaint);
          canvas.drawLine(cl, ct + gh * 2, cr, ct + gh * 2, gridPaint);
        }

        canvas.drawRoundRect(cl, ct, cr, cb, crRadius, crRadius, boxPaint);

        // Bold white corner L-handles & short edge pill handles matching video
        float arm = m.dp(20);
        // TL
        canvas.drawLine(cl, ct + crRadius, cl, Math.min(cb, ct + crRadius + arm), handlePaint);
        canvas.drawLine(cl + crRadius, ct, Math.min(cr, cl + crRadius + arm), ct, handlePaint);
        // TR
        canvas.drawLine(cr, ct + crRadius, cr, Math.min(cb, ct + crRadius + arm), handlePaint);
        canvas.drawLine(cr - crRadius, ct, Math.max(cl, cr - crRadius - arm), ct, handlePaint);
        // BL
        canvas.drawLine(cl, cb - crRadius, cl, Math.max(ct, cb - crRadius - arm), handlePaint);
        canvas.drawLine(cl + crRadius, cb, Math.min(cr, cl + crRadius + arm), cb, handlePaint);
        // BR
        canvas.drawLine(cr, cb - crRadius, cr, Math.max(ct, cb - crRadius - arm), handlePaint);
        canvas.drawLine(cr - crRadius, cb, Math.max(cl, cr - crRadius - arm), cb, handlePaint);

        // Edge midpoints
        float mx = (cl + cr) / 2f, my = (ct + cb) / 2f, em = m.dp(12);
        canvas.drawLine(mx - em, ct, mx + em, ct, handlePaint);
        canvas.drawLine(mx - em, cb, mx + em, cb, handlePaint);
        canvas.drawLine(cl, my - em, cl, my + em, handlePaint);
        canvas.drawLine(cr, my - em, cr, my + em, handlePaint);
      }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      if (tab == 1 && drawEnabled) {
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
        if (e.getActionMasked() == MotionEvent.ACTION_UP
            || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
          activePath = null;
          renderControls();
          return true;
        }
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
          float best = m.dp(44);
          dragMode = -1;
          float[] xs = {cl, cr, cl, cr};
          float[] ys = {ct, ct, cb, cb};
          for (int i = 0; i < 4; i++) {
            float d = (float) Math.hypot(e.getX() - xs[i], e.getY() - ys[i]);
            if (d < best) {
              best = d;
              dragMode = i;
            }
          }
          if (dragMode == -1 && e.getX() > cl && e.getX() < cr && e.getY() > ct && e.getY() < cb) {
            dragMode = 4;
            lastX = nx;
            lastY = ny;
          }
          invalidate();
          return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE && dragMode >= 0) {
          float minSize = 0.12f;
          if (dragMode == 0) {
            cropNorm.left = Math.min(cropNorm.right - minSize, nx);
            cropNorm.top = Math.min(cropNorm.bottom - minSize, ny);
          } else if (dragMode == 1) {
            cropNorm.right = Math.max(cropNorm.left + minSize, nx);
            cropNorm.top = Math.min(cropNorm.bottom - minSize, ny);
          } else if (dragMode == 2) {
            cropNorm.left = Math.min(cropNorm.right - minSize, nx);
            cropNorm.bottom = Math.max(cropNorm.top + minSize, ny);
          } else if (dragMode == 3) {
            cropNorm.right = Math.max(cropNorm.left + minSize, nx);
            cropNorm.bottom = Math.max(cropNorm.top + minSize, ny);
          } else {
            float dx = nx - lastX;
            float dy = ny - lastY;
            float w = cropNorm.width();
            float h = cropNorm.height();
            float nl = Math.max(0f, Math.min(1f - w, cropNorm.left + dx));
            float nt = Math.max(0f, Math.min(1f - h, cropNorm.top + dy));
            cropNorm.set(nl, nt, nl + w, nt + h);
            lastX = nx;
            lastY = ny;
          }
          invalidate();
          return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP
            || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
          dragMode = -1;
          invalidate();
          return true;
        }
      }
      return super.onTouchEvent(e);
    }
  }
}
