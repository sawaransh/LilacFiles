package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/**
 * Offline, zero-dependency Photo Editor styled dynamically with the user's active Lilac Files
 * theme (`m.bg`, `m.panel`, `m.raised`, `m.accent`, `m.onAccent`, `m.fg`, `m.sub`).
 * Supports pinch-to-zoom while cropping & drawing, strict in-bounds drawing & mosaic pixelation,
 * unsaved-changes discard confirmation, and non-destructive exports.
 */
final class PhotoEditor {
  static final int DISCARD_RED = 0xffdc3545;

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
    "Highlights",
    "Hue"
  };
  private static final int[] ADJUST_ICONS = {
    ic_contrast,
    ic_light_mode,
    ic_palette,
    ic_dark_mode,
    ic_visibility,
    ic_tune,
    ic_brush,
    ic_image_fill,
    ic_sync
  };

  private static final String[] FILTER_NAMES = {
    "None", "Vivid", "Warm", "Cool", "B&W", "Noir", "Fade", "Vintage"
  };

  final Main m;
  final File file;
  Dialog owner;
  Dialog discardDialog;
  Bitmap source;
  FrameLayout overlayRoot;
  EditorCanvas canvasView;
  LinearLayout tray;
  FrameLayout sliderHost;
  LinearLayout subToolHost;
  HorizontalScrollView tabScroll;
  SlidingTabRow tabRow;
  final TextView[] tabViews = new TextView[MODE_TABS.length];

  int tab = 0; // 0=Crop, 1=Draw, 2=Adjust, 3=Filters, 4=More
  int rotation; // 0, 90, 180, 270
  boolean flipX, flipY;
  float cropScale = 1f;
  boolean showCropScaleSlider;
  boolean showCropRatioBar;
  RectF cropNorm = new RectF(0f, 0f, 1f, 1f);
  float cropAspect;

  // Viewport pinch-to-zoom & pan for fine inspection while cropping and drawing
  float viewZoom = 1f;
  float viewPanX, viewPanY;

  boolean drawEnabled = true;
  boolean mosaicMode = false;
  int drawColor = DRAW_COLORS[0];
  float drawStroke = 14f;
  final List<Stroke> strokes = new ArrayList<>();

  int adjustIndex = 0;
  final float[] adjustValues = new float[ADJUST_NAMES.length]; // -1f..1f
  M3Slider activeAdjustSlider;

  int filterIndex = 0;
  private int mosaicVersion, cachedMosaicKey = -1;
  private Bitmap cachedMosaic;

  /**
   * Stores stroke geometry in normalized [0..1] media coordinates and normalized stroke thickness
   * (relative to unzoomed media min-edge) so strokes stay locked to exact image pixels across
   * pinch-zoom, pan, and full-resolution export.
   */
  static final class Stroke {
    final Path normPath;
    final int color;
    final float normWidth;
    final boolean mosaic;

    Stroke(Path normPath, int color, float normWidth, boolean mosaic) {
      this.normPath = normPath;
      this.color = color;
      this.normWidth = normWidth;
      this.mosaic = mosaic;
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
      return PhotoRotation.decode(f, maxEdge);
    } catch (Throwable e) {
      return null;
    }
  }

  /** Builds a sharp block-averaged mosaic bitmap for censoring sensitive details. */
  static Bitmap createMosaicBitmap(Bitmap base, int blocksShortEdge) {
    int bw = Math.max(1, base.getWidth()), bh = Math.max(1, base.getHeight());
    int maxDim = 320;
    float fit = Math.min(1f, maxDim / (float) Math.max(bw, bh));
    int sw = Math.max(8, Math.round(bw * fit));
    int sh = Math.max(8, Math.round(bh * fit));
    Bitmap small = (sw == bw && sh == bh) ? base : Bitmap.createScaledBitmap(base, sw, sh, true);
    int[] pixels = new int[sw * sh];
    small.getPixels(pixels, 0, sw, 0, 0, sw, sh);
    if (small != base) small.recycle();

    int block = Math.max(4, Math.min(sw, sh) / Math.max(6, blocksShortEdge));
    for (int by = 0; by < sh; by += block) {
      int eh = Math.min(sh, by + block);
      for (int bx = 0; bx < sw; bx += block) {
        int ew = Math.min(sw, bx + block);
        long r = 0, g = 0, b = 0;
        int count = 0;
        for (int y = by; y < eh; y++) {
          int row = y * sw;
          for (int x = bx; x < ew; x++) {
            int c = pixels[row + x];
            r += (c >> 16) & 0xff;
            g += (c >> 8) & 0xff;
            b += c & 0xff;
            count++;
          }
        }
        int avg =
            0xff000000
                | ((int) (r / count) << 16)
                | ((int) (g / count) << 8)
                | (int) (b / count);
        for (int y = by; y < eh; y++) {
          int row = y * sw;
          for (int x = bx; x < ew; x++) {
            pixels[row + x] = avg;
          }
        }
      }
    }
    Bitmap out = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
    out.setPixels(pixels, 0, sw, 0, 0, sw, sh);
    return out;
  }

  private PhotoEditor(Main m, File file, Bitmap source) {
    this.m = m;
    this.file = file;
    this.source = source;
  }

  private RippleDrawable ripple(int fill, int radiusDp) {
    int maskRip = m.dark ? 0x2affffff : 0x1c000000;
    return new RippleDrawable(
        ColorStateList.valueOf(maskRip), m.shape(fill, radiusDp), m.shape(Color.WHITE, radiusDp));
  }

  boolean hasUnsavedChanges() {
    if (rotation != 0 || flipX || flipY) return true;
    if (Math.abs(cropScale - 1f) > 0.005f) return true;
    if (cropNorm.left > 0.002f
        || cropNorm.top > 0.002f
        || cropNorm.right < 0.998f
        || cropNorm.bottom < 0.998f) return true;
    if (!strokes.isEmpty() || filterIndex != 0) return true;
    for (float v : adjustValues) {
      if (Math.abs(v) > 0.005f) return true;
    }
    return false;
  }

  void requestClose() {
    if (owner == null || !owner.isShowing()) return;
    if (!hasUnsavedChanges()) {
      owner.dismiss();
      return;
    }
    if (discardDialog != null && discardDialog.isShowing()) return;

    Dialog d = new Dialog(m);
    discardDialog = d;
    LinearLayout card = m.col();
    GradientDrawable bg = m.shape(m.panel, 24);
    bg.setStroke(Math.max(1, m.dp(1)), m.line);
    card.setBackground(bg);
    m.pad(card, 22, 20);
    m.add(card, m.one("Unsaved changes", 18, m.fg, true));
    m.gap(card, 8);
    m.add(
        card,
        m.label(
            "Leaving now will erase your edits to this photo.",
            14,
            m.sub,
            false));
    m.gap(card, 18);

    LinearLayout actions = m.add(card, m.row());
    actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

    TextView cancel = m.one("Cancel", 14, m.fg, true);
    cancel.setGravity(Gravity.CENTER);
    cancel.setContentDescription("Cancel");
    m.pad(cancel, 16, 0);
    cancel.setBackground(ripple(m.raised, 20));
    cancel.setOnClickListener(v -> d.dismiss());
    m.put(actions, cancel, WRAP, 40, 0);

    m.gap(actions, 8);

    TextView discard = m.one("Discard changes", 14, Color.WHITE, true);
    discard.setGravity(Gravity.CENTER);
    discard.setContentDescription("Discard changes");
    m.pad(discard, 18, 0);
    discard.setBackground(ripple(DISCARD_RED, 20));
    discard.setOnClickListener(
        v -> {
          d.dismiss();
          if (owner != null) owner.dismiss();
        });
    m.put(actions, discard, WRAP, 40, 0);

    d.setContentView(card);
    if (d.getWindow() != null) {
      d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      d.getWindow().setLayout(m.dp(332), WRAP);
    }
    d.show();
    Motion.enter(card, 0, m.dp(10));
  }

  private void show() {
    owner =
        new Dialog(m, android.R.style.Theme_Material_NoActionBar) {
          @Override
          public void onBackPressed() {
            requestClose();
          }
        };
    overlayRoot = new FrameLayout(m);
    overlayRoot.setBackgroundColor(m.bg);

    LinearLayout root = m.col();
    overlayRoot.addView(root, new FrameLayout.LayoutParams(MATCH, MATCH));
    overlayRoot.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          Insets a =
              insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          root.setPadding(a.left, a.top, a.right, a.bottom);
          return insets;
        });

    // Top bar: close circle on left, themed "Save Copy" pill on right
    LinearLayout top = m.add(root, m.row());
    top.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(top, 14, 10);

    circleButton(top, ic_close, "Close editor", m.raised, m.fg, 44, this::requestClose);
    m.put(top, new Space(m), 0, 1, 1);

    TextView saveCopy = m.one("Save Copy", 14, m.onAccent, true);
    saveCopy.setContentDescription("Save Copy");
    saveCopy.setGravity(Gravity.CENTER);
    m.pad(saveCopy, 20, 0);
    saveCopy.setBackground(ripple(m.accent, 22));
    saveCopy.setOnClickListener(v -> saveCopy());
    Motion.press(saveCopy, .96f);
    m.put(top, saveCopy, WRAP, 44, 0);

    // Interactive preview canvas
    canvasView = new EditorCanvas(m);
    m.put(root, canvasView, MATCH, 0, 1);

    // Bottom 3-tier controls tray styled in user's active theme panel
    tray = m.add(root, m.col());
    GradientDrawable trayBg = new GradientDrawable();
    trayBg.setColor(m.panel);
    float tr = m.dp(26);
    trayBg.setCornerRadii(new float[] {tr, tr, tr, tr, 0, 0, 0, 0});
    tray.setBackground(trayBg);
    m.pad(tray, 12, 10);

    // Tier 1: fixed-height contextual slot (44dp) so canvas never shifts height across tabs
    sliderHost = new FrameLayout(m);
    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(MATCH, m.dp(44));
    slp.bottomMargin = m.dp(6);
    tray.addView(sliderHost, slp);

    // Tier 2: primary mode tabs (no CENTER_HORIZONTAL on FrameLayout.LayoutParams so left tabs never clip)
    tabScroll = m.add(tray, new HorizontalScrollView(m));
    tabScroll.setHorizontalScrollBarEnabled(false);
    tabScroll.setFillViewport(true);
    tabRow = new SlidingTabRow(m);
    tabRow.setGravity(Gravity.CENTER);
    m.pad(tabRow, 4, 0);
    tabScroll.addView(tabRow, new FrameLayout.LayoutParams(WRAP, WRAP));
    for (int i = 0; i < MODE_TABS.length; i++) {
      final int idx = i;
      TextView tv = m.put(tabRow, m.one(MODE_TABS[i], 14, m.sub, true), WRAP, m.side.shortWindow() ? 40 : 48, 0);
      tv.setGravity(Gravity.CENTER);
      m.pad(tv, 16, 0);
      tv.setContentDescription(MODE_TABS[i]);
      tv.setOnClickListener(v -> switchTab(idx));
      tabViews[i] = tv;
      if (i < MODE_TABS.length - 1) m.gap(tabRow, 8);
    }

    m.gap(tray, 10);

    // Tier 3: fixed-height contextual sub-tool row (70dp)
    subToolHost = new LinearLayout(m);
    subToolHost.setOrientation(LinearLayout.VERTICAL);
    subToolHost.setGravity(Gravity.CENTER_VERTICAL);
    tray.addView(subToolHost, new LinearLayout.LayoutParams(MATCH, m.dp(70)));

    updateTabColors();
    tabRow.post(() -> tabRow.snapTo(tab));
    renderControls(0);

    Window w = owner.getWindow();
    if (w != null) {
      w.setDecorFitsSystemWindows(false);
      w.setBackgroundDrawable(new ColorDrawable(m.bg));
      w.setLayout(MATCH, MATCH);
    }
    owner.setContentView(overlayRoot);
    owner.setOnDismissListener(
        d -> {
          if (discardDialog != null && discardDialog.isShowing()) discardDialog.dismiss();
          if (cachedMosaic != null && !cachedMosaic.isRecycled()) cachedMosaic.recycle();
          cachedMosaic = null;
          if (source != null && !source.isRecycled()) source.recycle();
          source = null;
        });
    owner.show();
    if (Build.VERSION.SDK_INT >= 33) {
      owner
          .getOnBackInvokedDispatcher()
          .registerOnBackInvokedCallback(0, this::requestClose);
    }
    if (w != null) {
      w.setLayout(MATCH, MATCH);
      WindowInsetsController ic = w.getInsetsController();
      if (ic != null) {
        int lightBars =
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        ic.setSystemBarsAppearance(m.dark ? 0 : lightBars, lightBars);
      }
      w.setNavigationBarContrastEnforced(false);
    }
    Motion.enter(root, 0, m.dp(18));
  }

  private void invalidateMosaic() {
    mosaicVersion++;
  }

  private Bitmap ensureMosaicBitmap() {
    if (source == null || source.isRecycled()) return null;
    if (cachedMosaic != null && !cachedMosaic.isRecycled() && cachedMosaicKey == mosaicVersion) {
      return cachedMosaic;
    }
    boolean swapped = rotation == 90 || rotation == 270;
    int tw = Math.max(16, Math.min(320, swapped ? source.getHeight() : source.getWidth()));
    int th = Math.max(16, Math.min(320, swapped ? source.getWidth() : source.getHeight()));
    float s = Math.min(320f / Math.max(1, tw), 320f / Math.max(1, th));
    int bw = Math.max(16, Math.round((swapped ? source.getHeight() : source.getWidth()) * s));
    int bh = Math.max(16, Math.round((swapped ? source.getWidth() : source.getHeight()) * s));

    Bitmap transformed = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(transformed);
    c.translate(bw / 2f, bh / 2f);
    c.scale((flipX ? -1f : 1f) * cropScale, (flipY ? -1f : 1f) * cropScale);
    c.rotate(rotation);
    float fit =
        Math.min(
            bw / (float) (swapped ? source.getHeight() : source.getWidth()),
            bh / (float) (swapped ? source.getWidth() : source.getHeight()));
    float rw = source.getWidth() * fit, rh = source.getHeight() * fit;
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    p.setColorFilter(new ColorMatrixColorFilter(buildColorMatrix()));
    c.drawBitmap(source, null, new RectF(-rw / 2f, -rh / 2f, rw / 2f, rh / 2f), p);

    if (cachedMosaic != null && !cachedMosaic.isRecycled()) cachedMosaic.recycle();
    cachedMosaic = createMosaicBitmap(transformed, 22);
    transformed.recycle();
    cachedMosaicKey = mosaicVersion;
    return cachedMosaic;
  }

  private void switchTab(int next) {
    if (tab == next) return;
    int dir = next > tab ? 1 : -1;
    tab = next;
    showCropScaleSlider = false;
    showCropRatioBar = false;
    updateTabColors();
    tabRow.animateTo(tab);
    centerTab(tab);
    renderControls(dir);
    canvasView.invalidate();
  }

  private void centerTab(int idx) {
    View v = tabViews[idx];
    if (v == null || tabScroll.getWidth() <= 0) return;
    int targetX = Math.max(0, v.getLeft() + v.getWidth() / 2 - tabScroll.getWidth() / 2);
    tabScroll.smoothScrollTo(targetX, 0);
  }

  private void updateTabColors() {
    for (int i = 0; i < tabViews.length; i++) {
      tabViews[i].setTextColor(i == tab ? m.onAccent : m.sub);
    }
  }

  private void animateSectionSwap(View target, int dir) {
    target.animate().cancel();
    if (!Motion.enabled() || dir == 0) {
      target.setAlpha(1f);
      target.setTranslationX(0f);
      target.setTranslationY(0f);
      return;
    }
    target.setAlpha(0f);
    target.setTranslationX(m.dp(10) * dir);
    target
        .animate()
        .alpha(1f)
        .translationX(0f)
        .setDuration(170)
        .setInterpolator(Motion.EASE)
        .start();
  }

  private ImageView circleButton(
      LinearLayout parent, int iconRes, String desc, int bg, int tint, int sizeDp, Runnable click) {
    ImageView iv = new ImageView(m);
    iv.setImageResource(iconRes);
    iv.setColorFilter(tint);
    iv.setContentDescription(desc);
    iv.setBackground(ripple(bg, sizeDp / 2));
    int p = Math.max(m.dp(9), m.dp(sizeDp) / 4);
    iv.setPadding(p, p, p, p);
    iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    iv.setOnClickListener(v -> click.run());
    Motion.press(iv, .93f);
    return m.put(parent, iv, sizeDp, sizeDp, 0);
  }

  private void resetAll() {
    rotation = 0;
    flipX = flipY = false;
    cropScale = 1f;
    viewZoom = 1f;
    viewPanX = viewPanY = 0f;
    cropNorm.set(0f, 0f, 1f, 1f);
    cropAspect = 0f;
    showCropRatioBar = showCropScaleSlider = false;
    strokes.clear();
    Arrays.fill(adjustValues, 0f);
    filterIndex = 0;
    invalidateMosaic();
    renderControls(0);
    canvasView.invalidate();
  }

  private void setSliderHint(String text) {
    sliderHost.removeAllViews();
    TextView hint = m.one(text, 12, m.sub, false);
    hint.setGravity(Gravity.CENTER);
    sliderHost.addView(hint, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
  }

  private void renderControls(int dir) {
    sliderHost.removeAllViews();
    subToolHost.removeAllViews();
    activeAdjustSlider = null;

    if (tab == 0) renderCropTools();
    else if (tab == 1) renderDrawTools();
    else if (tab == 2) renderAdjustTools();
    else if (tab == 3) renderFilterTools();
    else renderMoreTools();

    if (dir != 0) {
      animateSectionSwap(sliderHost, dir);
      animateSectionSwap(subToolHost, dir);
    }
  }

  private void renderCropTools() {
    renderCropTopSlot();
    renderCropToolsSubOnly();
  }

  private void renderCropToolsSubOnly() {
    LinearLayout row = MediaEditors.strip(m, subToolHost);
    subAction(
        row,
        ic_rotate_right,
        "Rotate",
        rotation != 0,
        () -> {
          canvasView.animateTurn();
          rotation = (rotation + 90) % 360;
          invalidateMosaic();
          renderCropToolsSubOnly();
          canvasView.invalidate();
        });
    subAction(
        row,
        ic_crop_free,
        "Ratio",
        showCropRatioBar || cropAspect > 0f,
        () -> {
          showCropRatioBar = !showCropRatioBar;
          showCropScaleSlider = false;
          renderCropTopSlot();
          animateSectionSwap(sliderHost, 1);
          renderCropToolsSubOnly();
        });
    subAction(
        row,
        ic_zoom_in,
        "Scale",
        showCropScaleSlider || cropScale > 1.01f,
        () -> {
          showCropScaleSlider = !showCropScaleSlider;
          showCropRatioBar = false;
          renderCropTopSlot();
          animateSectionSwap(sliderHost, 1);
          renderCropToolsSubOnly();
        });
    subAction(
        row,
        ic_swap_horiz,
        "Flip H",
        flipX,
        () -> {
          flipX = !flipX;
          invalidateMosaic();
          canvasView.invalidate();
          renderCropToolsSubOnly();
        });
    subAction(
        row,
        ic_swap_vert,
        "Flip V",
        flipY,
        () -> {
          flipY = !flipY;
          invalidateMosaic();
          canvasView.invalidate();
          renderCropToolsSubOnly();
        });
    subAction(row, ic_reset_settings, "Reset all", false, this::resetAll);
  }

  private void renderCropTopSlot() {
    sliderHost.removeAllViews();
    if (showCropScaleSlider) {
      M3Slider scaleSlider =
          new M3Slider(
              m,
              false,
              (cropScale - 1f) / 2f,
              v -> {
                cropScale = 1f + v * 2f;
                invalidateMosaic();
                canvasView.invalidate();
              });
      sliderHost.addView(scaleSlider, new FrameLayout.LayoutParams(MATCH, m.dp(40), Gravity.CENTER));
    } else if (showCropRatioBar) {
      HorizontalScrollView hs = new HorizontalScrollView(m);
      hs.setHorizontalScrollBarEnabled(false);
      LinearLayout row = m.row();
      row.setGravity(Gravity.CENTER_VERTICAL);
      hs.addView(row);
      final TextView[] chips = new TextView[ASPECT_LABELS.length];
      for (int i = 0; i < ASPECT_LABELS.length; i++) {
        final float aspect = ASPECT_VALUES[i];
        boolean active = Math.abs(cropAspect - aspect) < 0.01f;
        TextView chip = m.one(ASPECT_LABELS[i], 13, active ? m.onAccent : m.fg, true);
        chip.setGravity(Gravity.CENTER);
        m.pad(chip, 14, 0);
        chip.setBackground(ripple(active ? m.accent : m.raised, 18));
        chips[i] = chip;
        chip.setOnClickListener(
            v -> {
              cropAspect = aspect;
              applyAspectPreset(aspect);
              for (int k = 0; k < chips.length; k++) {
                boolean on = Math.abs(cropAspect - ASPECT_VALUES[k]) < 0.01f;
                chips[k].setBackground(ripple(on ? m.accent : m.raised, 18));
                chips[k].setTextColor(on ? m.onAccent : m.fg);
              }
              renderCropToolsSubOnly();
              canvasView.invalidate();
            });
        m.put(row, chip, WRAP, 36, 0);
        if (i < ASPECT_LABELS.length - 1) m.gap(row, 6);
      }
      sliderHost.addView(hs, new FrameLayout.LayoutParams(MATCH, m.dp(40), Gravity.CENTER));
    } else {
      setSliderHint("Drag corners to crop · Pinch with two fingers to zoom");
    }
  }

  private void renderDrawTools() {
    M3Slider sizeSlider =
        new M3Slider(m, false, (drawStroke - 3f) / 45f, v -> drawStroke = 3f + v * 45f);
    sliderHost.addView(sizeSlider, new FrameLayout.LayoutParams(MATCH, m.dp(40), Gravity.CENTER));
    rebuildDrawSubRow();
  }

  private void rebuildDrawSubRow() {
    subToolHost.removeAllViews();
    LinearLayout row = m.add(subToolHost, m.row());
    row.setGravity(Gravity.CENTER);

    boolean penActive = drawEnabled && !mosaicMode;
    boolean mosaicActive = drawEnabled && mosaicMode;

    circleButton(
        row,
        ic_edit,
        "Draw mode",
        penActive ? m.accent : m.raised,
        penActive ? m.onAccent : m.fg,
        46,
        () -> {
          if (penActive) drawEnabled = false;
          else {
            mosaicMode = false;
            drawEnabled = true;
          }
          rebuildDrawSubRow();
        });
    m.gap(row, 10);

    circleButton(
        row,
        ic_grid_on,
        "Mosaic brush",
        mosaicActive ? m.accent : m.raised,
        mosaicActive ? m.onAccent : m.fg,
        46,
        () -> {
          if (mosaicActive) drawEnabled = false;
          else {
            mosaicMode = true;
            drawEnabled = true;
          }
          rebuildDrawSubRow();
        });
    m.gap(row, 10);

    ImageView undo =
        circleButton(
            row,
            ic_undo,
            "Undo",
            m.raised,
            strokes.isEmpty() ? m.sub : m.fg,
            46,
            () -> {
              if (!strokes.isEmpty()) {
                strokes.remove(strokes.size() - 1);
                canvasView.invalidate();
                rebuildDrawSubRow();
              }
            });
    undo.setAlpha(strokes.isEmpty() ? .45f : 1f);
    undo.setEnabled(!strokes.isEmpty());
    m.gap(row, 10);

    View swatch = m.put(row, new View(m), 66, 46, 0);
    GradientDrawable sg = m.shape(drawColor, 23);
    sg.setStroke(m.dp(2), m.line);
    swatch.setBackground(sg);
    swatch.setAlpha(mosaicActive ? .48f : 1f);
    swatch.setContentDescription("Brush color");
    swatch.setOnClickListener(v -> showColorPicker());
    Motion.press(swatch, .95f);
    m.gap(row, 10);

    ImageView clear =
        circleButton(
            row,
            ic_delete,
            "Clear drawing",
            m.raised,
            strokes.isEmpty() ? m.sub : m.fg,
            46,
            () -> {
              strokes.clear();
              canvasView.invalidate();
              rebuildDrawSubRow();
            });
    clear.setAlpha(strokes.isEmpty() ? .45f : 1f);
    clear.setEnabled(!strokes.isEmpty());
  }

  private void showColorPicker() {
    LinearLayout panel = m.col();
    GradientDrawable bg = m.shape(m.panel, 24);
    bg.setStroke(Math.max(1, m.dp(1)), m.line);
    panel.setBackground(bg);
    m.pad(panel, 18, 16);
    m.add(panel, m.one("Brush color", 16, m.fg, true));
    m.gap(panel, 12);
    LinearLayout row = m.add(panel, m.row());
    row.setGravity(Gravity.CENTER);
    Dialog d = new Dialog(m);
    for (int c : DRAW_COLORS) {
      View dot = m.put(row, new View(m), 34, 34, 0);
      GradientDrawable g = m.shape(c, 17);
      if (c == drawColor) g.setStroke(m.dp(3), m.accent);
      else g.setStroke(m.dp(1), m.line);
      dot.setBackground(g);
      dot.setOnClickListener(
          v -> {
            drawColor = c;
            mosaicMode = false;
            drawEnabled = true;
            d.dismiss();
            rebuildDrawSubRow();
          });
      m.gap(row, 8);
    }
    d.setContentView(panel);
    if (d.getWindow() != null)
      d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    d.show();
    Motion.enter(panel, 0, m.dp(10));
  }

  private void renderAdjustTools() {
    float norm = (adjustValues[adjustIndex] + 1f) / 2f;
    activeAdjustSlider =
        new M3Slider(
            m,
            true,
            norm,
            v -> {
              adjustValues[adjustIndex] = (v - 0.5f) * 2f;
              invalidateMosaic();
              canvasView.invalidate();
            });
    sliderHost.addView(
        activeAdjustSlider, new FrameLayout.LayoutParams(MATCH, m.dp(40), Gravity.CENTER));

    HorizontalScrollView hs = m.add(subToolHost, new HorizontalScrollView(m));
    hs.setHorizontalScrollBarEnabled(false);
    LinearLayout row = m.row();
    row.setGravity(Gravity.CENTER_VERTICAL);
    hs.addView(row);

    final FrameLayout[] wraps = new FrameLayout[ADJUST_NAMES.length];
    final ImageView[] icons = new ImageView[ADJUST_NAMES.length];
    final TextView[] labels = new TextView[ADJUST_NAMES.length];

    for (int i = 0; i < ADJUST_NAMES.length; i++) {
      final int idx = i;
      boolean active = i == adjustIndex;
      LinearLayout item = m.col();
      item.setGravity(Gravity.CENTER_HORIZONTAL);
      m.pad(item, 8, 2);

      FrameLayout iconWrap = m.put(item, new FrameLayout(m), 48, 36, 0);
      iconWrap.setBackground(active ? m.shape(m.accent, 18) : null);
      ImageView iv = new ImageView(m);
      iv.setImageResource(ADJUST_ICONS[i]);
      iv.setColorFilter(active ? m.onAccent : m.fg);
      iconWrap.addView(iv, new FrameLayout.LayoutParams(m.dp(22), m.dp(22), Gravity.CENTER));

      m.gap(item, 4);
      TextView lbl = m.one(ADJUST_NAMES[i], 11, active ? m.fg : m.sub, active);
      lbl.setGravity(Gravity.CENTER);
      lbl.setSingleLine(true);
      m.add(item, lbl);

      wraps[i] = iconWrap;
      icons[i] = iv;
      labels[i] = lbl;

      item.setOnClickListener(
          v -> {
            if (adjustIndex == idx) return;
            adjustIndex = idx;
            for (int k = 0; k < ADJUST_NAMES.length; k++) {
              boolean on = k == adjustIndex;
              wraps[k].setBackground(on ? m.shape(m.accent, 18) : null);
              icons[k].setColorFilter(on ? m.onAccent : m.fg);
              labels[k].setTextColor(on ? m.fg : m.sub);
              labels[k].setTypeface(
                  Typeface.create(Typeface.SANS_SERIF, on ? 700 : 400, false));
            }
            if (activeAdjustSlider != null) {
              activeAdjustSlider.animateTo((adjustValues[adjustIndex] + 1f) / 2f);
            }
          });
      Motion.press(item, .95f);
      m.put(row, item, WRAP, WRAP, 0);
      if (i < ADJUST_NAMES.length - 1) m.gap(row, 4);
    }
  }

  private void renderFilterTools() {
    HorizontalScrollView hs = new HorizontalScrollView(m);
    hs.setHorizontalScrollBarEnabled(false);
    LinearLayout row = m.row();
    row.setGravity(Gravity.CENTER_VERTICAL);
    hs.addView(row);

    final TextView[] chips = new TextView[FILTER_NAMES.length];
    final TextView[] statusRef = new TextView[1];

    Runnable syncChips =
        () -> {
          for (int k = 0; k < chips.length; k++) {
            boolean on = k == filterIndex;
            chips[k].setBackground(ripple(on ? m.accent : m.raised, 19));
            chips[k].setTextColor(on ? m.onAccent : m.fg);
          }
          if (statusRef[0] != null) {
            statusRef[0].setText(
                filterIndex == 0 ? "Original" : FILTER_NAMES[filterIndex] + " · Selected");
          }
        };

    for (int i = 0; i < FILTER_NAMES.length; i++) {
      final int idx = i;
      boolean active = i == filterIndex;
      TextView chip = m.one(FILTER_NAMES[i], 13, active ? m.onAccent : m.fg, true);
      chip.setGravity(Gravity.CENTER);
      m.pad(chip, 16, 0);
      chip.setBackground(ripple(active ? m.accent : m.raised, 19));
      chips[i] = chip;
      chip.setOnClickListener(
          v -> {
            filterIndex = idx;
            invalidateMosaic();
            syncChips.run();
            canvasView.invalidate();
          });
      Motion.press(chip, .95f);
      m.put(row, chip, WRAP, 38, 0);
      if (i < FILTER_NAMES.length - 1) m.gap(row, 6);
    }
    sliderHost.addView(hs, new FrameLayout.LayoutParams(MATCH, m.dp(40), Gravity.CENTER));

    LinearLayout bar = m.add(subToolHost, m.row());
    bar.setGravity(Gravity.CENTER);
    circleButton(
        bar,
        ic_reset_settings,
        "Clear filter",
        m.raised,
        m.fg,
        44,
        () -> {
          filterIndex = 0;
          invalidateMosaic();
          syncChips.run();
          canvasView.invalidate();
        });
    m.gap(bar, 10);
    TextView selected =
        m.one(
            filterIndex == 0 ? "Original" : FILTER_NAMES[filterIndex] + " · Selected",
            13,
            m.fg,
            true);
    selected.setGravity(Gravity.CENTER);
    m.pad(selected, 18, 0);
    selected.setBackground(m.shape(m.raised, 22));
    statusRef[0] = selected;
    m.put(bar, selected, WRAP, 44, 0);
  }

  private void renderMoreTools() {
    setSliderHint("Open original with");
    MediaEditors.editors(m, file, subToolHost, () -> {});
  }

  private void subAction(
      LinearLayout parent, int iconRes, String label, boolean active, Runnable click) {
    LinearLayout item = m.col();
    item.setGravity(Gravity.CENTER_HORIZONTAL);
    m.pad(item, 6, 4);
    FrameLayout iconWrap = m.put(item, new FrameLayout(m), 48, 36, 0);
    if (active) iconWrap.setBackground(m.shape(m.accent, 18));
    ImageView iv = new ImageView(m);
    iv.setImageResource(iconRes);
    iv.setColorFilter(active ? m.onAccent : m.fg);
    iconWrap.addView(iv, new FrameLayout.LayoutParams(m.dp(22), m.dp(22), Gravity.CENTER));
    m.gap(item, 4);
    TextView lbl = m.one(label, 12, active ? m.fg : m.sub, active);
    lbl.setGravity(Gravity.CENTER);
    lbl.setEllipsize(TextUtils.TruncateAt.END);
    m.add(item, lbl);
    item.setContentDescription(label);
    item.setSelected(active);
    item.setOnClickListener(v -> click.run());
    Motion.press(item, .94f);
    m.put(parent, item, 82, WRAP, 0);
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
    if (adjustValues[8] != 0) cm.postConcat(MediaEditors.hue(adjustValues[8]));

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

    if (filterIndex == 1) {
      ColorMatrix v = new ColorMatrix();
      v.setSaturation(1.38f);
      cm.postConcat(v);
    } else if (filterIndex == 2) {
      cm.postConcat(
          new ColorMatrix(
              new float[] {
                1.08f, 0, 0, 0, 14,
                0, 1.02f, 0, 0, 4,
                0, 0, 0.90f, 0, -10,
                0, 0, 0, 1, 0
              }));
    } else if (filterIndex == 3) {
      cm.postConcat(
          new ColorMatrix(
              new float[] {
                0.92f, 0, 0, 0, -8,
                0, 1.01f, 0, 0, 2,
                0, 0, 1.12f, 0, 14,
                0, 0, 0, 1, 0
              }));
    } else if (filterIndex == 4) {
      ColorMatrix bw = new ColorMatrix();
      bw.setSaturation(0f);
      cm.postConcat(bw);
    } else if (filterIndex == 5) {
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
    } else if (filterIndex == 6) {
      cm.postConcat(
          new ColorMatrix(
              new float[] {
                0.88f, 0, 0, 0, 22,
                0, 0.88f, 0, 0, 22,
                0, 0, 0.92f, 0, 26,
                0, 0, 0, 1, 0
              }));
    } else if (filterIndex == 7) {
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

  private void saveCopy() {
    if (owner != null) owner.dismiss();
    final int rot = rotation;
    final boolean fx = flipX, fy = flipY;
    final float zoom = cropScale;
    final RectF crop = new RectF(cropNorm);
    final ColorMatrix cm = buildColorMatrix();
    final List<Stroke> drawn = new ArrayList<>(strokes);
    final File folder = file.getParentFile();

    m.transfer(
        "Saving copy",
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
            transformed.recycle();

            if (!drawn.isEmpty() && styled.getWidth() > 0 && styled.getHeight() > 0) {
              boolean needsMosaic = false;
              for (Stroke st : drawn) {
                if (st.mosaic) {
                  needsMosaic = true;
                  break;
                }
              }
              Bitmap mosaicBmp = needsMosaic ? createMosaicBitmap(styled, 22) : null;
              Paint mosaicPaint = null;
              if (mosaicBmp != null) {
                mosaicPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                mosaicPaint.setFilterBitmap(false);
                mosaicPaint.setStyle(Paint.Style.STROKE);
                mosaicPaint.setStrokeCap(Paint.Cap.ROUND);
                mosaicPaint.setStrokeJoin(Paint.Join.ROUND);
                BitmapShader shader =
                    new BitmapShader(mosaicBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                Matrix sm = new Matrix();
                sm.setScale(
                    styled.getWidth() / (float) mosaicBmp.getWidth(),
                    styled.getHeight() / (float) mosaicBmp.getHeight());
                shader.setLocalMatrix(sm);
                mosaicPaint.setShader(shader);
              }

              Matrix pm = new Matrix();
              pm.setScale(styled.getWidth(), styled.getHeight());
              float minEdge = Math.min(styled.getWidth(), styled.getHeight());
              Paint dp = new Paint(Paint.ANTI_ALIAS_FLAG);
              dp.setStyle(Paint.Style.STROKE);
              dp.setStrokeCap(Paint.Cap.ROUND);
              dp.setStrokeJoin(Paint.Join.ROUND);

              c.save();
              c.clipRect(0, 0, styled.getWidth(), styled.getHeight());
              try {
                for (Stroke st : drawn) {
                  Path scaled = new Path(st.normPath);
                  scaled.transform(pm);
                  float pxWidth = Math.max(1f, st.normWidth * minEdge);
                  if (st.mosaic && mosaicPaint != null) {
                    mosaicPaint.setStrokeWidth(pxWidth);
                    c.drawPath(scaled, mosaicPaint);
                  } else {
                    dp.setColor(st.color);
                    dp.setStrokeWidth(pxWidth);
                    c.drawPath(scaled, dp);
                  }
                }
              } finally {
                c.restore();
                if (mosaicBmp != null) mosaicBmp.recycle();
              }
            }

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
            String baseName = file.getName();
            int dot = baseName.lastIndexOf('.');
            if (dot > 0) baseName = baseName.substring(0, dot);
            File dest = Disk.unique(folder, baseName + " edited." + outExt);
            Disk.check(dest.createNewFile(), "Choose another output name");
            try (OutputStream out = new FileOutputStream(dest)) {
              Disk.check(output.compress(fmt, 92, out), "Failed to save edited photo");
            } catch (IOException | RuntimeException error) {
              dest.delete();
              throw error;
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

  /** Horizontal tab row that smoothly glides the active `m.accent` pill indicator between tabs. */
  private final class SlidingTabRow extends LinearLayout {
    final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    float pillLeft, pillRight;
    boolean initialized;
    ValueAnimator animator;

    SlidingTabRow(Context c) {
      super(c);
      setOrientation(HORIZONTAL);
      setWillNotDraw(false);
      pillPaint.setColor(m.accent);
    }

    void snapTo(int index) {
      if (index < 0 || index >= tabViews.length || tabViews[index] == null) return;
      View target = tabViews[index];
      if (target.getWidth() <= 0) return;
      pillLeft = target.getLeft();
      pillRight = target.getRight();
      initialized = true;
      invalidate();
    }

    void animateTo(int index) {
      if (index < 0 || index >= tabViews.length || tabViews[index] == null) return;
      View target = tabViews[index];
      if (target.getWidth() <= 0 || !initialized || !Motion.enabled()) {
        snapTo(index);
        return;
      }
      if (animator != null) animator.cancel();
      final float startL = pillLeft, startR = pillRight;
      final float endL = target.getLeft(), endR = target.getRight();
      animator = ValueAnimator.ofFloat(0f, 1f);
      animator.setDuration(210);
      animator.setInterpolator(Motion.EASE);
      animator.addUpdateListener(
          a -> {
            float f = (float) a.getAnimatedValue();
            pillLeft = startL + (endL - startL) * f;
            pillRight = startR + (endR - startR) * f;
            invalidate();
          });
      animator.start();
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
      super.onLayout(changed, l, t, r, b);
      if (!initialized || (changed && (animator == null || !animator.isRunning()))) {
        snapTo(tab);
      }
    }

    @Override
    protected void onDraw(Canvas canvas) {
      if (initialized && pillRight > pillLeft) {
        float h = getHeight();
        float r = h / 2f;
        canvas.drawRoundRect(pillLeft, 0, pillRight, h, r, r, pillPaint);
      }
      super.onDraw(canvas);
    }
  }

  /** Thick Material 3 Expressive pill slider themed with `m.accent` and smooth value transitions. */
  private final class M3Slider extends View {
    final boolean centered;
    final java.util.function.Consumer<Float> onChange;
    final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint gapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    float value; // 0..1
    ValueAnimator animator;

    M3Slider(
        Context c, boolean centered, float initial, java.util.function.Consumer<Float> onChange) {
      super(c);
      this.centered = centered;
      this.value = Math.max(0f, Math.min(1f, initial));
      this.onChange = onChange;
      trackPaint.setColor(m.raised);
      activePaint.setColor(m.accent);
      gapPaint.setColor(m.panel);
      thumbPaint.setColor(m.accent);
    }

    void animateTo(float next) {
      float clamped = Math.max(0f, Math.min(1f, next));
      if (animator != null) animator.cancel();
      if (!Motion.enabled()) {
        value = clamped;
        invalidate();
        return;
      }
      animator = ValueAnimator.ofFloat(value, clamped);
      animator.setDuration(180);
      animator.setInterpolator(Motion.EASE);
      animator.addUpdateListener(
          a -> {
            value = (float) a.getAnimatedValue();
            invalidate();
          });
      animator.start();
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
        canvas.drawCircle(mid, cy, m.dp(2.5f), gapPaint);
      } else {
        canvas.drawRoundRect(left, cy - radius, tx, cy + radius, radius, radius, activePaint);
      }

      float thumbW = m.dp(5);
      float thumbH = m.dp(30);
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
        if (animator != null) animator.cancel();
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

  final class EditorCanvas extends View {
    final RectF baseRect = new RectF();
    final RectF imageRect = new RectF();
    final Paint imgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    final Paint drawPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint mosaicPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint dimPaint = new Paint();
    final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Matrix pathMatrix = new Matrix();
    final Matrix shaderMatrix = new Matrix();
    final Path scratchPath = new Path();

    Stroke activeStroke;
    float strokeStartX, strokeStartY, strokeTravelPx;
    int dragMode = -1; // 0=TL, 1=TR, 2=BL, 3=BR, 4=MOVE, 5=PAN
    float lastX, lastY;
    boolean pinching;
    float prevSpan, prevFocusX, prevFocusY;

    EditorCanvas(Context c) {
      super(c);
      drawPaint.setStyle(Paint.Style.STROKE);
      drawPaint.setStrokeCap(Paint.Cap.ROUND);
      drawPaint.setStrokeJoin(Paint.Join.ROUND);
      mosaicPaint.setFilterBitmap(false);
      mosaicPaint.setStyle(Paint.Style.STROKE);
      mosaicPaint.setStrokeCap(Paint.Cap.ROUND);
      mosaicPaint.setStrokeJoin(Paint.Join.ROUND);
      dimPaint.setColor(m.dark ? 0x99000000 : 0x70000000);
      boxPaint.setStyle(Paint.Style.STROKE);
      boxPaint.setStrokeWidth(m.dp(2.5f));
      boxPaint.setColor(Color.WHITE);
      handlePaint.setStyle(Paint.Style.STROKE);
      handlePaint.setStrokeCap(Paint.Cap.ROUND);
      handlePaint.setStrokeWidth(m.dp(5));
      handlePaint.setColor(m.accent);
      gridPaint.setStyle(Paint.Style.STROKE);
      gridPaint.setStrokeWidth(m.dp(1));
      gridPaint.setColor(0x55ffffff);
    }

    private void clampPan(int vw, int vh, float zw, float zh) {
      if (viewZoom <= 1.005f) {
        viewZoom = 1f;
        viewPanX = 0f;
        viewPanY = 0f;
        return;
      }
      float maxPanX = Math.max((zw - baseRect.width()) / 2f, (zw - vw) / 2f + m.dp(24));
      float maxPanY = Math.max((zh - baseRect.height()) / 2f, (zh - vh) / 2f + m.dp(24));
      viewPanX = Math.max(-maxPanX, Math.min(maxPanX, viewPanX));
      viewPanY = Math.max(-maxPanY, Math.min(maxPanY, viewPanY));
    }

    private void updateBounds() {
      if (source == null || source.isRecycled()) return;
      int vw = getWidth(), vh = getHeight();
      if (vw <= 0 || vh <= 0) return;
      int pad = m.dp(18);
      boolean swapped = rotation == 90 || rotation == 270;
      float iw = swapped ? source.getHeight() : source.getWidth();
      float ih = swapped ? source.getWidth() : source.getHeight();
      float scale = Math.min((vw - pad * 2f) / iw, (vh - pad * 2f) / ih);
      float bw = iw * scale, bh = ih * scale;
      baseRect.set((vw - bw) / 2f, (vh - bh) / 2f, (vw + bw) / 2f, (vh + bh) / 2f);

      float zw = bw * viewZoom, zh = bh * viewZoom;
      clampPan(vw, vh, zw, zh);
      zw = bw * viewZoom;
      zh = bh * viewZoom;
      float left = (vw - zw) / 2f + viewPanX;
      float top = (vh - zh) / 2f + viewPanY;
      imageRect.set(left, top, left + zw, top + zh);
    }

    private float remainingTurn;
    private ValueAnimator turnAnimator;

    void animateTurn() {
      if (!Motion.enabled()) return;
      if (turnAnimator != null) turnAnimator.cancel();
      remainingTurn -= 90f;
      turnAnimator = ValueAnimator.ofFloat(remainingTurn, 0f);
      turnAnimator.setDuration(245);
      turnAnimator.setInterpolator(Motion.EASE);
      turnAnimator.addUpdateListener(a -> {
        remainingTurn = (float) a.getAnimatedValue();
        invalidate();
      });
      turnAnimator.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      if (source == null || source.isRecycled()) return;
      updateBounds();
      if (imageRect.width() <= 0 || imageRect.height() <= 0) return;

      boolean swapped = rotation == 90 || rotation == 270;
      float iw = swapped ? source.getHeight() : source.getWidth();
      float liveScale = imageRect.width() / Math.max(1f, iw);

      canvas.save();
      if (remainingTurn != 0) {
        double angle = Math.toRadians(remainingTurn);
        float cos = (float) Math.abs(Math.cos(angle)), sin = (float) Math.abs(Math.sin(angle));
        float width = imageRect.width(), height = imageRect.height();
        float fit = Math.min((getWidth() - 2 * m.dp(18)) / (width * cos + height * sin),
            (getHeight() - 2 * m.dp(18)) / (height * cos + width * sin));
        canvas.scale(fit * viewZoom, fit * viewZoom, imageRect.centerX(), imageRect.centerY());
        canvas.rotate(remainingTurn, imageRect.centerX(), imageRect.centerY());
      }
      canvas.clipRect(imageRect);
      canvas.translate(imageRect.centerX(), imageRect.centerY());
      canvas.scale((flipX ? -1f : 1f) * cropScale, (flipY ? -1f : 1f) * cropScale);
      canvas.rotate(rotation);
      float rawW = source.getWidth() * liveScale;
      float rawH = source.getHeight() * liveScale;
      imgPaint.setColorFilter(new ColorMatrixColorFilter(buildColorMatrix()));
      canvas.drawBitmap(
          source, null, new RectF(-rawW / 2f, -rawH / 2f, rawW / 2f, rawH / 2f), imgPaint);
      canvas.restore();

      if (remainingTurn != 0) return;
      // Strictly clip all pen and mosaic strokes to imageRect so nothing ever bleeds out of bounds.
      if (!strokes.isEmpty()) {
        boolean hasMosaic = false;
        for (Stroke st : strokes) {
          if (st.mosaic) {
            hasMosaic = true;
            break;
          }
        }
        Bitmap mosaicBmp = hasMosaic ? ensureMosaicBitmap() : null;
        if (mosaicBmp != null) {
          BitmapShader shader =
              new BitmapShader(mosaicBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
          shaderMatrix.reset();
          shaderMatrix.postScale(
              imageRect.width() / Math.max(1f, mosaicBmp.getWidth()),
              imageRect.height() / Math.max(1f, mosaicBmp.getHeight()));
          shaderMatrix.postTranslate(imageRect.left, imageRect.top);
          shader.setLocalMatrix(shaderMatrix);
          mosaicPaint.setShader(shader);
        }

        pathMatrix.reset();
        pathMatrix.postScale(imageRect.width(), imageRect.height());
        pathMatrix.postTranslate(imageRect.left, imageRect.top);
        float minEdge = Math.min(imageRect.width(), imageRect.height());

        canvas.save();
        canvas.clipRect(imageRect);
        for (Stroke st : strokes) {
          scratchPath.set(st.normPath);
          scratchPath.transform(pathMatrix);
          float pxWidth = Math.max(1f, st.normWidth * minEdge);
          if (st.mosaic && mosaicBmp != null) {
            mosaicPaint.setStrokeWidth(pxWidth);
            canvas.drawPath(scratchPath, mosaicPaint);
          } else {
            drawPaint.setColor(st.color);
            drawPaint.setStrokeWidth(pxWidth);
            canvas.drawPath(scratchPath, drawPaint);
          }
        }
        canvas.restore();
      }

      if (tab == 0) {
        float cl = imageRect.left + cropNorm.left * imageRect.width();
        float ct = imageRect.top + cropNorm.top * imageRect.height();
        float cr = imageRect.left + cropNorm.right * imageRect.width();
        float cb = imageRect.top + cropNorm.bottom * imageRect.height();
        float crRadius = m.dp(14);

        canvas.save();
        canvas.clipRect(imageRect);
        canvas.drawRect(imageRect.left, imageRect.top, imageRect.right, ct, dimPaint);
        canvas.drawRect(imageRect.left, cb, imageRect.right, imageRect.bottom, dimPaint);
        canvas.drawRect(imageRect.left, ct, cl, cb, dimPaint);
        canvas.drawRect(cr, ct, imageRect.right, cb, dimPaint);
        canvas.restore();

        if (showCropScaleSlider || dragMode >= 0 || pinching) {
          float gw = (cr - cl) / 3f, gh = (cb - ct) / 3f;
          canvas.drawLine(cl + gw, ct, cl + gw, cb, gridPaint);
          canvas.drawLine(cl + gw * 2, ct, cl + gw * 2, cb, gridPaint);
          canvas.drawLine(cl, ct + gh, cr, ct + gh, gridPaint);
          canvas.drawLine(cl, ct + gh * 2, cr, ct + gh * 2, gridPaint);
        }

        canvas.drawRoundRect(cl, ct, cr, cb, crRadius, crRadius, boxPaint);

        float arm = m.dp(20);
        canvas.drawLine(cl, ct + crRadius, cl, Math.min(cb, ct + crRadius + arm), handlePaint);
        canvas.drawLine(cl + crRadius, ct, Math.min(cr, cl + crRadius + arm), ct, handlePaint);
        canvas.drawLine(cr, ct + crRadius, cr, Math.min(cb, ct + crRadius + arm), handlePaint);
        canvas.drawLine(cr - crRadius, ct, Math.max(cl, cr - crRadius - arm), ct, handlePaint);
        canvas.drawLine(cl, cb - crRadius, cl, Math.max(ct, cb - crRadius - arm), handlePaint);
        canvas.drawLine(cl + crRadius, cb, Math.min(cr, cl + crRadius + arm), cb, handlePaint);
        canvas.drawLine(cr, cb - crRadius, cr, Math.max(ct, cb - crRadius - arm), handlePaint);
        canvas.drawLine(cr - crRadius, cb, Math.max(cl, cr - crRadius - arm), cb, handlePaint);

        float mx = (cl + cr) / 2f, my = (ct + cb) / 2f, em = m.dp(12);
        canvas.drawLine(mx - em, ct, mx + em, ct, handlePaint);
        canvas.drawLine(mx - em, cb, mx + em, cb, handlePaint);
        canvas.drawLine(cl, my - em, cl, my + em, handlePaint);
        canvas.drawLine(cr, my - em, cr, my + em, handlePaint);
      }
    }

    private float fingerSpan(MotionEvent e) {
      return (float) Math.hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      updateBounds();
      if (imageRect.width() <= 0 || imageRect.height() <= 0) return super.onTouchEvent(e);
      int action = e.getActionMasked();

      // Two-finger pinch-to-zoom & pan while cropping or drawing (or inspecting any tab)
      if (action == MotionEvent.ACTION_POINTER_DOWN && e.getPointerCount() >= 2) {
        if (activeStroke != null && strokeTravelPx < m.dp(12)) {
          strokes.remove(activeStroke);
          rebuildDrawSubRow();
        }
        activeStroke = null;
        dragMode = -1;
        pinching = true;
        prevSpan = Math.max(m.dp(16), fingerSpan(e));
        prevFocusX = (e.getX(0) + e.getX(1)) / 2f;
        prevFocusY = (e.getY(0) + e.getY(1)) / 2f;
        getParent().requestDisallowInterceptTouchEvent(true);
        invalidate();
        return true;
      }

      if (pinching) {
        if (action == MotionEvent.ACTION_MOVE && e.getPointerCount() >= 2) {
          float span = Math.max(m.dp(16), fingerSpan(e));
          float fx = (e.getX(0) + e.getX(1)) / 2f;
          float fy = (e.getY(0) + e.getY(1)) / 2f;
          float nextZoom = Math.max(1f, Math.min(6f, viewZoom * (span / prevSpan)));
          float ratio = nextZoom / Math.max(0.01f, viewZoom);
          float cx = getWidth() / 2f, cy = getHeight() / 2f;
          viewPanX = (fx - cx) - (prevFocusX - cx - viewPanX) * ratio;
          viewPanY = (fy - cy) - (prevFocusY - cy - viewPanY) * ratio;
          viewZoom = nextZoom;
          prevSpan = span;
          prevFocusX = fx;
          prevFocusY = fy;
          invalidate();
          return true;
        }
        if (action == MotionEvent.ACTION_POINTER_UP && e.getPointerCount() > 2) {
          prevSpan = Math.max(m.dp(16), fingerSpan(e));
          prevFocusX = (e.getX(0) + e.getX(1)) / 2f;
          prevFocusY = (e.getY(0) + e.getY(1)) / 2f;
          return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
          pinching = false;
          getParent().requestDisallowInterceptTouchEvent(false);
          invalidate();
        }
        return true;
      }

      if (tab == 1) {
        if (drawEnabled) {
          if (action == MotionEvent.ACTION_DOWN) {
            // Strictly reject strokes starting outside the media canvas
            if (!imageRect.contains(e.getX(), e.getY())) return false;
            getParent().requestDisallowInterceptTouchEvent(true);
            float nx = (e.getX() - imageRect.left) / imageRect.width();
            float ny = (e.getY() - imageRect.top) / imageRect.height();
            Path np = new Path();
            np.moveTo(nx, ny);
            float baseMin = Math.max(1f, Math.min(baseRect.width(), baseRect.height()));
            activeStroke = new Stroke(np, drawColor, drawStroke / baseMin, mosaicMode);
            strokeStartX = e.getX();
            strokeStartY = e.getY();
            strokeTravelPx = 0f;
            strokes.add(activeStroke);
            invalidate();
            return true;
          }
          if (action == MotionEvent.ACTION_MOVE && activeStroke != null) {
            float cx = Math.max(imageRect.left, Math.min(imageRect.right, e.getX()));
            float cy = Math.max(imageRect.top, Math.min(imageRect.bottom, e.getY()));
            float nx = (cx - imageRect.left) / imageRect.width();
            float ny = (cy - imageRect.top) / imageRect.height();
            activeStroke.normPath.lineTo(nx, ny);
            strokeTravelPx =
                Math.max(
                    strokeTravelPx,
                    (float) Math.hypot(e.getX() - strokeStartX, e.getY() - strokeStartY));
            invalidate();
            return true;
          }
          if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            activeStroke = null;
            getParent().requestDisallowInterceptTouchEvent(false);
            rebuildDrawSubRow();
            return true;
          }
          return activeStroke != null;
        } else if (viewZoom > 1.01f) {
          // Single-finger pan when drawing toggle is turned off while zoomed in
          if (action == MotionEvent.ACTION_DOWN) {
            dragMode = 5;
            lastX = e.getX();
            lastY = e.getY();
            return true;
          }
          if (action == MotionEvent.ACTION_MOVE && dragMode == 5) {
            viewPanX += e.getX() - lastX;
            viewPanY += e.getY() - lastY;
            lastX = e.getX();
            lastY = e.getY();
            invalidate();
            return true;
          }
          if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            dragMode = -1;
            return true;
          }
        }
      }

      if (tab == 0) {
        float x = Math.max(imageRect.left, Math.min(imageRect.right, e.getX()));
        float y = Math.max(imageRect.top, Math.min(imageRect.bottom, e.getY()));
        float nx = (x - imageRect.left) / imageRect.width();
        float ny = (y - imageRect.top) / imageRect.height();
        if (action == MotionEvent.ACTION_DOWN) {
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
        if (action == MotionEvent.ACTION_MOVE && dragMode >= 0) {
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
          } else if (dragMode == 4) {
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
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
          dragMode = -1;
          invalidate();
          return true;
        }
      }
      return super.onTouchEvent(e);
    }
  }
}
