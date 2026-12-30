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
import android.media.*;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

/**
 * Zero-dependency Video Editor styled dynamically with the user's active Lilac Files theme
 * (`m.bg`, `m.panel`, `m.raised`, `m.accent`, `m.onAccent`, `m.fg`, `m.sub`).
 * Uses fixed-height control tiers, a smooth sliding tab pill indicator, custom themed save
 * popover, in-place tool updates, and lossless MediaExtractor + MediaMuxer export.
 */
final class VideoEditor {
  private static final String[] MODE_TABS = {
    "Crop", "Trim", "Video", "Draw", "Adjust", "Filters", "More"
  };

  private static final String[] RATIO_LABELS = {
    "Freeform",
    "Image Ratio",
    "Square",
    "16:9 (horizontal)",
    "9:16 (vertical)",
    "9:21",
    "5:4",
    "4:3",
    "3:2"
  };
  private static final float[] RATIO_VALUES = {
    0f, -1f, 1f, 16f / 9f, 9f / 16f, 9f / 21f, 5f / 4f, 4f / 3f, 3f / 2f
  };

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
  FrameLayout overlayRoot;
  View activePopover;
  VideoView video;
  MediaPlayer activePlayer;
  OverlayCanvas overlayView;
  LinearLayout tray;
  FrameLayout sliderHost;
  LinearLayout subToolHost;
  HorizontalScrollView tabScroll;
  SlidingTabRow tabRow;
  final TextView[] tabViews = new TextView[MODE_TABS.length];
  ImageView playBtn, muteBtn;
  TextView speedPill, trimRangeLabel;
  M3Slider scrubSlider, activeAdjustSlider;
  TrimTimeline trimView;
  final Handler ui = new Handler(Looper.getMainLooper());

  int tab = 1; // Default to Trim tab for quick video editing
  int durationMs = 1000, startMs, endMs = 1000, rotateDeg;
  boolean muteAudio;
  float volume = 1f;
  float playbackSpeed = 1.0f;
  int targetFps = 30;
  long targetBitrate = 8_000_000L;
  int videoW = 16, videoH = 9;

  int ratioIndex = 0;
  RectF cropNorm = new RectF(0f, 0f, 1f, 1f);
  boolean drawEnabled = true;
  int drawColor = DRAW_COLORS[0];
  float drawStroke = 14f;
  final List<Stroke> strokes = new ArrayList<>();
  int adjustIndex = 0;
  final float[] adjustValues = new float[ADJUST_NAMES.length];
  int filterIndex = 0;
  final List<Bitmap> thumbs = new ArrayList<>();
  boolean scrubbing;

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

  static void open(Main m, File videoFile) {
    if (videoFile == null || !videoFile.isFile()) {
      m.toast("Video unavailable");
      return;
    }
    new VideoEditor(m, videoFile).show();
  }

  private VideoEditor(Main m, File file) {
    this.m = m;
    this.file = file;
  }

  private RippleDrawable ripple(int fill, int radiusDp) {
    int maskRip = m.dark ? 0x2affffff : 0x1c000000;
    return new RippleDrawable(
        ColorStateList.valueOf(maskRip), m.shape(fill, radiusDp), m.shape(Color.WHITE, radiusDp));
  }

  private void show() {
    owner = new Dialog(m, android.R.style.Theme_Material_NoActionBar);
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

    // Top bar: close circle on left, themed "Save Copy" pill + dropdown circle on right
    LinearLayout top = m.add(root, m.row());
    top.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(top, 14, 10);

    circleButton(top, ic_close, "Close video editor", m.raised, m.fg, 44, owner::cancel);
    m.put(top, new Space(m), 0, 1, 1);

    TextView saveCopy = m.one("Save Copy", 14, m.onAccent, true);
    saveCopy.setGravity(Gravity.CENTER);
    m.pad(saveCopy, 20, 0);
    saveCopy.setBackground(ripple(m.accent, 22));
    saveCopy.setOnClickListener(v -> save(false));
    Motion.press(saveCopy, .96f);
    m.put(top, saveCopy, WRAP, 44, 0);

    m.gap(top, 6);
    ImageView moreSave =
        circleButton(
            top,
            ic_arrow_drop_down,
            "Save options",
            m.accent,
            m.onAccent,
            44,
            () -> {});
    moreSave.setOnClickListener(v -> showSavePopover(moreSave));

    // Center video stage + crop/draw overlay
    FrameLayout stage = m.put(root, new FrameLayout(m), MATCH, 0, 1);
    video = new VideoView(m);
    stage.addView(video, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
    overlayView = new OverlayCanvas(m);
    stage.addView(overlayView, new FrameLayout.LayoutParams(MATCH, MATCH));
    video.setVideoPath(file.getPath());

    // Bottom tray in active user theme
    tray = m.add(root, m.col());
    GradientDrawable trayBg = new GradientDrawable();
    trayBg.setColor(m.panel);
    float tr = m.dp(26);
    trayBg.setCornerRadii(new float[] {tr, tr, tr, tr, 0, 0, 0, 0});
    tray.setBackground(trayBg);
    m.pad(tray, 12, 8);

    // Fixed-height contextual slot (42dp) so video stage never jumps across tabs
    sliderHost = new FrameLayout(m);
    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(MATCH, m.dp(42));
    slp.bottomMargin = m.dp(4);
    tray.addView(sliderHost, slp);

    // Persistent playback transport row (Play, thick M3 scrub bar, Mute, Speed pill)
    LinearLayout transport = m.add(tray, m.row());
    transport.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(transport, 2, 2);

    playBtn = circleButton(transport, ic_play_arrow, "Play", m.raised, m.fg, 40, this::togglePlay);
    m.gap(transport, 8);

    scrubSlider =
        new M3Slider(
            m,
            false,
            0f,
            v -> {
              scrubbing = true;
              int target = Math.round(v * durationMs);
              video.seekTo(target);
              if (trimView != null) trimView.invalidate();
            },
            () -> scrubbing = false);
    m.put(transport, scrubSlider, 0, 38, 1);
    m.gap(transport, 8);

    muteBtn =
        circleButton(
            transport,
            muteAudio ? ic_silent : ic_sound,
            "Mute audio",
            muteAudio ? m.accent : m.raised,
            muteAudio ? m.onAccent : m.fg,
            40,
            this::toggleMute);
    m.gap(transport, 6);

    speedPill = m.one(formatSpeed(playbackSpeed), 12, m.fg, true);
    speedPill.setGravity(Gravity.CENTER);
    m.pad(speedPill, 12, 0);
    speedPill.setBackground(ripple(m.raised, 20));
    speedPill.setOnClickListener(v -> showSpeedDialog());
    Motion.press(speedPill, .95f);
    m.put(transport, speedPill, WRAP, 40, 0);

    m.gap(tray, 8);

    // Scrollable primary mode tabs with smooth sliding pill indicator
    tabScroll = m.add(tray, new HorizontalScrollView(m));
    tabScroll.setHorizontalScrollBarEnabled(false);
    tabScroll.setFillViewport(true);
    tabRow = new SlidingTabRow(m);
    tabRow.setGravity(Gravity.CENTER);
    tabScroll.addView(tabRow, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_HORIZONTAL));
    for (int i = 0; i < MODE_TABS.length; i++) {
      final int idx = i;
      TextView tv = m.put(tabRow, m.one(MODE_TABS[i], 14, m.sub, true), WRAP, 38, 0);
      tv.setGravity(Gravity.CENTER);
      m.pad(tv, 16, 0);
      tv.setOnClickListener(v -> switchTab(idx));
      tabViews[i] = tv;
      if (i < MODE_TABS.length - 1) m.gap(tabRow, 4);
    }

    m.gap(tray, 8);

    // Fixed-height contextual sub-tools row (70dp)
    subToolHost = new LinearLayout(m);
    subToolHost.setOrientation(LinearLayout.VERTICAL);
    subToolHost.setGravity(Gravity.CENTER_VERTICAL);
    tray.addView(subToolHost, new LinearLayout.LayoutParams(MATCH, m.dp(70)));

    updateTabColors();
    tabRow.post(() -> tabRow.snapTo(tab));
    renderControls(0);

    Runnable tick =
        new Runnable() {
          public void run() {
            if (owner == null || !owner.isShowing()) return;
            if (!scrubbing && durationMs > 0) {
              int pos = video.getCurrentPosition();
              if (video.isPlaying() && endMs > 0 && pos >= endMs) {
                video.pause();
                video.seekTo(startMs);
                playBtn.setImageResource(ic_play_arrow);
                pos = startMs;
              }
              scrubSlider.setValue(Math.max(0f, Math.min(1f, pos / (float) durationMs)));
              if (trimView != null) trimView.invalidate();
            }
            ui.postDelayed(this, 80);
          }
        };

    video.setOnPreparedListener(
        mp -> {
          activePlayer = mp;
          videoW = Math.max(1, mp.getVideoWidth());
          videoH = Math.max(1, mp.getVideoHeight());
          durationMs = Math.max(1000, mp.getDuration());
          startMs = 0;
          endMs = durationMs;
          applyPlayerSettings();
          updateTrimRangeText();
          if (trimView != null) trimView.invalidate();
          ui.post(tick);
        });

    loadMetadataAndThumbs();

    Window w = owner.getWindow();
    if (w != null) {
      w.setDecorFitsSystemWindows(false);
      w.setBackgroundDrawable(new ColorDrawable(m.bg));
      w.setLayout(MATCH, MATCH);
    }
    owner.setContentView(overlayRoot);
    owner.setOnDismissListener(
        d -> {
          ui.removeCallbacksAndMessages(null);
          try {
            video.stopPlayback();
          } catch (Exception ignored) {
          }
          synchronized (thumbs) {
            for (Bitmap b : thumbs) {
              if (b != null && !b.isRecycled()) b.recycle();
            }
            thumbs.clear();
          }
        });
    owner.show();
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

  private void switchTab(int next) {
    if (tab == next) return;
    int dir = next > tab ? 1 : -1;
    tab = next;
    updateTabColors();
    tabRow.animateTo(tab);
    centerTab(tab);
    renderControls(dir);
    overlayView.invalidate();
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

  private void loadMetadataAndThumbs() {
    m.images.submit(
        () -> {
          MediaMetadataRetriever mmr = new MediaMetadataRetriever();
          List<Bitmap> extracted = new ArrayList<>();
          int fps = 30;
          long bitrate = 8_000_000L;
          try {
            mmr.setDataSource(file.getPath());
            String durStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long durMs = durStr != null ? Math.max(1000L, Long.parseLong(durStr)) : 1000L;
            String brStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            if (brStr != null) bitrate = Math.max(100_000L, Long.parseLong(brStr));
            String frStr =
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE);
            if (frStr != null) {
              fps = Math.max(10, Math.min(120, Math.round(Float.parseFloat(frStr))));
            }
            int frames = 8;
            for (int i = 0; i < frames; i++) {
              long us = (durMs * 1000L * i) / Math.max(1, frames - 1);
              Bitmap raw = mmr.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
              if (raw != null) {
                Bitmap scaled = Bitmap.createScaledBitmap(raw, 96, 128, true);
                if (scaled != raw) raw.recycle();
                extracted.add(scaled);
              }
            }
          } catch (Throwable ignored) {
          } finally {
            try {
              mmr.release();
            } catch (Exception ignored) {
            }
          }
          final int finalFps = fps;
          final long finalBitrate = bitrate;
          ui.post(
              () -> {
                if (owner == null || !owner.isShowing()) {
                  for (Bitmap b : extracted) {
                    if (!b.isRecycled()) b.recycle();
                  }
                  return;
                }
                targetFps = finalFps;
                targetBitrate = finalBitrate;
                synchronized (thumbs) {
                  thumbs.clear();
                  thumbs.addAll(extracted);
                }
                if (trimView != null) trimView.invalidate();
              });
        });
  }

  private void togglePlay() {
    if (video.isPlaying()) {
      video.pause();
      playBtn.setImageResource(ic_play_arrow);
    } else {
      if (video.getCurrentPosition() < startMs || video.getCurrentPosition() >= endMs) {
        video.seekTo(startMs);
      }
      video.start();
      playBtn.setImageResource(ic_pause);
    }
  }

  private void toggleMute() {
    muteAudio = !muteAudio;
    syncMuteButton();
    applyPlayerSettings();
    if (tab == 2) renderVideoSubRow();
  }

  private void syncMuteButton() {
    muteBtn.setImageResource(muteAudio ? ic_silent : ic_sound);
    muteBtn.setBackground(ripple(muteAudio ? m.accent : m.raised, 20));
    muteBtn.setColorFilter(muteAudio ? m.onAccent : m.fg);
  }

  private void applyPlayerSettings() {
    if (activePlayer == null) return;
    try {
      float v = muteAudio ? 0f : volume;
      activePlayer.setVolume(v, v);
      PlaybackParams params = activePlayer.getPlaybackParams();
      params.setSpeed(playbackSpeed);
      if (video.isPlaying()) activePlayer.setPlaybackParams(params);
    } catch (Throwable ignored) {
    }
  }

  private String formatSpeed(float s) {
    return (s == Math.floor(s)
        ? String.format(Locale.ROOT, "%.1fX", s)
        : String.format(Locale.ROOT, "%.2fX", s));
  }

  private ImageView circleButton(
      LinearLayout parent, int iconRes, String desc, int bg, int tint, int sizeDp, Runnable click) {
    ImageView iv = new ImageView(m);
    iv.setImageResource(iconRes);
    iv.setColorFilter(tint);
    iv.setContentDescription(desc);
    iv.setBackground(ripple(bg, sizeDp / 2));
    int p = Math.max(m.dp(8), m.dp(sizeDp) / 4);
    iv.setPadding(p, p, p, p);
    iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    iv.setOnClickListener(v -> click.run());
    Motion.press(iv, .93f);
    return m.put(parent, iv, sizeDp, sizeDp, 0);
  }

  private void dismissPopover() {
    if (activePopover == null) return;
    final View v = activePopover;
    activePopover = null;
    v.animate()
        .alpha(0f)
        .setDuration(Motion.enabled() ? 130 : 0)
        .withEndAction(() -> overlayRoot.removeView(v))
        .start();
  }

  /** Custom Material 3 themed dropdown menu anchored beneath the Save Copy button. */
  private void showSavePopover(View anchor) {
    dismissPopover();
    FrameLayout scrim = new FrameLayout(m);
    scrim.setBackgroundColor(m.dark ? 0x38000000 : 0x1e000000);
    scrim.setOnClickListener(v -> dismissPopover());

    LinearLayout card = m.col();
    GradientDrawable bg = m.shape(m.panel, 22);
    bg.setStroke(Math.max(1, m.dp(1)), m.line);
    card.setBackground(bg);
    card.setElevation(m.dp(10));
    card.setClipToOutline(true);
    m.pad(card, 6, 6);

    addPopoverOption(
        card, ic_content_copy, "Save as copy", "Export trimmed clip", m.fg, () -> save(false));
    addPopoverOption(
        card,
        ic_file_save,
        "Overwrite original",
        "Replace " + file.getName(),
        m.fg,
        this::confirmOverwrite);
    View div = new View(m);
    div.setBackgroundColor(m.line);
    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(MATCH, 1);
    dlp.setMargins(m.dp(12), m.dp(4), m.dp(12), m.dp(4));
    card.addView(div, dlp);
    addPopoverOption(
        card, ic_reset_settings, "Reset all edits", "Revert every adjustment", m.fg, this::resetAll);

    int[] loc = new int[2];
    int[] rootLoc = new int[2];
    anchor.getLocationInWindow(loc);
    overlayRoot.getLocationInWindow(rootLoc);

    FrameLayout.LayoutParams lp =
        new FrameLayout.LayoutParams(m.dp(236), WRAP, Gravity.TOP | Gravity.END);
    lp.topMargin = Math.max(m.dp(56), loc[1] - rootLoc[1] + anchor.getHeight() + m.dp(8));
    lp.rightMargin = m.dp(14);
    scrim.addView(card, lp);

    overlayRoot.addView(scrim, new FrameLayout.LayoutParams(MATCH, MATCH));
    activePopover = scrim;

    if (Motion.enabled()) {
      scrim.setAlpha(0f);
      scrim.animate().alpha(1f).setDuration(150).setInterpolator(Motion.EASE).start();
      card.setPivotX(m.dp(220));
      card.setPivotY(0f);
      card.setScaleX(.88f);
      card.setScaleY(.88f);
      card.setTranslationY(-m.dp(6));
      card.animate()
          .scaleX(1f)
          .scaleY(1f)
          .translationY(0f)
          .setDuration(180)
          .setInterpolator(Motion.EASE)
          .start();
    }
  }

  private void addPopoverOption(
      LinearLayout card,
      int iconRes,
      String title,
      String subtitle,
      int tint,
      Runnable action) {
    LinearLayout row = m.row();
    row.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(row, 12, 10);
    row.setBackground(ripple(Color.TRANSPARENT, 16));

    FrameLayout badge = m.put(row, new FrameLayout(m), 34, 34, 0);
    badge.setBackground(m.shape(m.raised, 12));
    ImageView iv = m.icon(iconRes, m.accent);
    badge.addView(iv, new FrameLayout.LayoutParams(m.dp(18), m.dp(18), Gravity.CENTER));

    m.gap(row, 12);
    LinearLayout col = m.put(row, m.col(), 0, WRAP, 1);
    m.add(col, m.one(title, 14, tint, true));
    if (subtitle != null) {
      TextView sub = m.add(col, m.one(subtitle, 11, m.sub, false));
      sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    }

    row.setOnClickListener(
        v -> {
          dismissPopover();
          action.run();
        });
    card.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
  }

  private void confirmOverwrite() {
    LinearLayout body = m.col();
    m.add(body, m.one("Overwrite original?", 18, m.fg, true));
    m.gap(body, 8);
    m.add(
        body,
        m.label(
            "This replaces " + file.getName() + " directly with the exported video.",
            14,
            m.sub,
            false));
    showM3Dialog(body, true, "Overwrite", () -> save(true));
  }

  private void resetAll() {
    rotateDeg = 0;
    video.setRotation(0);
    startMs = 0;
    endMs = durationMs;
    muteAudio = false;
    volume = 1f;
    playbackSpeed = 1f;
    speedPill.setText(formatSpeed(playbackSpeed));
    cropNorm.set(0f, 0f, 1f, 1f);
    ratioIndex = 0;
    strokes.clear();
    Arrays.fill(adjustValues, 0f);
    filterIndex = 0;
    syncMuteButton();
    applyPlayerSettings();
    renderControls(0);
    overlayView.invalidate();
  }

  private TextView setSliderHint(String text) {
    sliderHost.removeAllViews();
    TextView hint = m.one(text, 12, m.sub, false);
    hint.setGravity(Gravity.CENTER);
    sliderHost.addView(hint, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
    return hint;
  }

  private void renderControls(int dir) {
    sliderHost.removeAllViews();
    subToolHost.removeAllViews();
    trimView = null;
    trimRangeLabel = null;
    activeAdjustSlider = null;

    if (tab == 0) renderCropTools();
    else if (tab == 1) renderTrimTools();
    else if (tab == 2) renderVideoTools();
    else if (tab == 3) renderDrawTools();
    else if (tab == 4) renderAdjustTools();
    else if (tab == 5) renderFilterTools();
    else renderMoreTools();

    if (dir != 0) {
      animateSectionSwap(sliderHost, dir);
      animateSectionSwap(subToolHost, dir);
    }
  }

  private void renderCropTools() {
    setSliderHint("Rotate: " + rotateDeg + "° · " + RATIO_LABELS[ratioIndex]);
    rebuildCropSubRow();
  }

  private void rebuildCropSubRow() {
    subToolHost.removeAllViews();
    setSliderHint("Rotate: " + rotateDeg + "° · " + RATIO_LABELS[ratioIndex]);
    LinearLayout row = m.add(subToolHost, m.row());
    row.setGravity(Gravity.CENTER);
    subAction(
        row,
        ic_rotate_right,
        "Rotate",
        rotateDeg != 0,
        () -> {
          rotateDeg = (rotateDeg + 90) % 360;
          video.setRotation(rotateDeg);
          rebuildCropSubRow();
          overlayView.invalidate();
        });
    subAction(row, ic_crop_free, "Ratio", ratioIndex != 0, this::showRatioSheet);
    subAction(
        row,
        ic_reset_settings,
        "Reset",
        false,
        () -> {
          rotateDeg = 0;
          video.setRotation(0);
          ratioIndex = 0;
          cropNorm.set(0f, 0f, 1f, 1f);
          rebuildCropSubRow();
          overlayView.invalidate();
        });
  }

  private void showRatioSheet() {
    Dialog sheet = new Dialog(m);
    LinearLayout panel = m.col();
    GradientDrawable bg = m.shape(m.panel, 26);
    bg.setStroke(Math.max(1, m.dp(1)), m.line);
    panel.setBackground(bg);
    m.pad(panel, 0, 10);

    View handle = new View(m);
    handle.setBackground(m.shape(m.sub, 3));
    handle.setAlpha(.5f);
    LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(m.dp(40), m.dp(4));
    hlp.gravity = Gravity.CENTER_HORIZONTAL;
    hlp.bottomMargin = m.dp(10);
    panel.addView(handle, hlp);

    ScrollView sv = m.add(panel, new ScrollView(m));
    LinearLayout list = m.col();
    sv.addView(list);
    for (int i = 0; i < RATIO_LABELS.length; i++) {
      final int idx = i;
      LinearLayout item = m.row();
      item.setGravity(Gravity.CENTER_VERTICAL);
      m.pad(item, 22, 15);
      item.setBackground(ripple(Color.TRANSPARENT, 0));
      m.put(item, m.one(RATIO_LABELS[i], 15, m.fg, i == ratioIndex), 0, WRAP, 1);
      if (i == ratioIndex) {
        ImageView check = m.put(item, new ImageView(m), 20, 20, 0);
        check.setImageResource(ic_check);
        check.setColorFilter(m.accent);
      }
      item.setOnClickListener(
          v -> {
            ratioIndex = idx;
            applyRatioPreset(RATIO_VALUES[idx]);
            sheet.dismiss();
            rebuildCropSubRow();
            overlayView.invalidate();
          });
      m.add(list, item);
      if (i < RATIO_LABELS.length - 1) {
        View div = new View(m);
        div.setBackgroundColor(m.line);
        list.addView(div, new LinearLayout.LayoutParams(MATCH, 1));
      }
    }

    sheet.setContentView(panel);
    Window w = sheet.getWindow();
    if (w != null) {
      w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      w.setGravity(Gravity.BOTTOM);
      w.setLayout(MATCH, WRAP);
    }
    sheet.show();
    Motion.enter(panel, 0, m.dp(18));
  }

  private void applyRatioPreset(float aspect) {
    if (aspect == 0f) {
      cropNorm.set(0f, 0f, 1f, 1f);
      return;
    }
    float target = aspect < 0f ? videoW / Math.max(1f, (float) videoH) : aspect;
    float vr = videoW / Math.max(1f, (float) videoH);
    if (vr > target) {
      float wn = target / vr;
      float left = (1f - wn) / 2f;
      cropNorm.set(left, 0f, left + wn, 1f);
    } else {
      float hn = vr / target;
      float top = (1f - hn) / 2f;
      cropNorm.set(0f, top, 1f, top + hn);
    }
  }

  private void updateTrimRangeText() {
    if (trimRangeLabel != null) {
      trimRangeLabel.setText(
          "Trim range · "
              + DateUtils.formatElapsedTime(startMs / 1000)
              + " – "
              + DateUtils.formatElapsedTime(endMs / 1000));
    }
  }

  private void renderTrimTools() {
    trimRangeLabel = setSliderHint("");
    updateTrimRangeText();
    trimView = new TrimTimeline(m);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, m.dp(60));
    lp.leftMargin = m.dp(4);
    lp.rightMargin = m.dp(4);
    subToolHost.addView(trimView, lp);
  }

  private void renderVideoTools() {
    setSliderHint("Audio, playback speed & stream properties");
    renderVideoSubRow();
  }

  private void renderVideoSubRow() {
    subToolHost.removeAllViews();
    LinearLayout row = m.add(subToolHost, m.row());
    row.setGravity(Gravity.CENTER);
    subAction(row, muteAudio ? ic_silent : ic_sound, "Volume", muteAudio, this::showVolumeDialog);
    subAction(row, ic_fast, "Speed", Math.abs(playbackSpeed - 1f) > 0.01f, this::showSpeedDialog);
    subAction(row, ic_movie_fill, "FPS", false, this::showFpsDialog);
    subAction(row, ic_tune, "Bitrate", false, this::showBitrateDialog);
  }

  private void showVolumeDialog() {
    final float[] draft = {muteAudio ? 0f : volume};
    LinearLayout body = m.col();
    TextView heading =
        m.add(body, m.one("Volume: " + Math.round(draft[0] * 100) + "%", 18, m.fg, true));
    m.gap(body, 16);
    M3Slider slider =
        new M3Slider(
            m,
            false,
            draft[0],
            v -> {
              draft[0] = v;
              heading.setText("Volume: " + Math.round(v * 100) + "%");
            },
            null);
    body.addView(slider, new LinearLayout.LayoutParams(MATCH, m.dp(40)));
    showM3Dialog(
        body,
        true,
        "Confirm",
        () -> {
          volume = draft[0];
          muteAudio = volume <= 0.01f;
          syncMuteButton();
          applyPlayerSettings();
          if (tab == 2) renderVideoSubRow();
        });
  }

  private void showSpeedDialog() {
    final float[] draft = {playbackSpeed};
    LinearLayout body = m.col();
    TextView heading =
        m.add(body, m.one("Playback Speed: " + formatSpeed(draft[0]), 18, m.fg, true));
    m.gap(body, 16);
    float init = Math.max(0f, Math.min(1f, (draft[0] - 0.25f) / 3.75f));
    M3Slider slider =
        new M3Slider(
            m,
            false,
            init,
            v -> {
              draft[0] = 0.25f + Math.round(v * 15f) * 0.25f;
              heading.setText("Playback Speed: " + formatSpeed(draft[0]));
            },
            null);
    body.addView(slider, new LinearLayout.LayoutParams(MATCH, m.dp(40)));
    showM3Dialog(
        body,
        true,
        "Confirm",
        () -> {
          playbackSpeed = draft[0];
          speedPill.setText(formatSpeed(playbackSpeed));
          applyPlayerSettings();
          if (tab == 2) renderVideoSubRow();
        });
  }

  private void showFpsDialog() {
    final int[] draft = {targetFps};
    LinearLayout body = m.col();
    TextView heading = m.add(body, m.one("Frame rate: " + draft[0], 18, m.fg, true));
    m.gap(body, 16);
    float init = Math.max(0f, Math.min(1f, (draft[0] - 10f) / 110f));
    M3Slider slider =
        new M3Slider(
            m,
            false,
            init,
            v -> {
              draft[0] = 10 + Math.round(v * 110f);
              heading.setText("Frame rate: " + draft[0]);
            },
            null);
    body.addView(slider, new LinearLayout.LayoutParams(MATCH, m.dp(40)));
    showM3Dialog(
        body,
        true,
        "Confirm",
        () -> {
          targetFps = draft[0];
          m.toast("Target FPS set to " + targetFps);
        });
  }

  private void showBitrateDialog() {
    LinearLayout body = m.col();
    m.add(body, m.one("Bitrate", 18, m.fg, true));
    m.gap(body, 14);
    EditText input = new EditText(m);
    input.setInputType(InputType.TYPE_CLASS_NUMBER);
    input.setText(String.valueOf(targetBitrate));
    input.setTextColor(m.fg);
    input.setHint("Bits per second");
    input.setHintTextColor(m.sub);
    input.setBackground(m.shape(m.raised, 14));
    m.pad(input, 14, 12);
    body.addView(input, new LinearLayout.LayoutParams(MATCH, WRAP));
    m.gap(body, 6);
    m.add(body, m.one("Bits per second", 11, m.sub, false));
    showM3Dialog(
        body,
        false,
        "Confirm",
        () -> {
          try {
            long val = Long.parseLong(input.getText().toString().trim());
            if (val >= 100_000L) {
              targetBitrate = val;
              m.toast("Target bitrate updated");
            }
          } catch (NumberFormatException ignored) {
          }
        });
  }

  private void showM3Dialog(
      LinearLayout body, boolean showCancel, String confirmLabel, Runnable onConfirm) {
    Dialog d = new Dialog(m);
    LinearLayout card = m.col();
    GradientDrawable bg = m.shape(m.panel, 24);
    bg.setStroke(Math.max(1, m.dp(1)), m.line);
    card.setBackground(bg);
    m.pad(card, 20, 18);
    card.addView(body);
    m.gap(card, 18);
    LinearLayout actions = m.add(card, m.row());
    actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    if (showCancel) {
      TextView cancel = m.one("Cancel", 14, m.fg, true);
      cancel.setGravity(Gravity.CENTER);
      m.pad(cancel, 18, 0);
      cancel.setBackground(ripple(m.raised, 20));
      cancel.setOnClickListener(v -> d.dismiss());
      m.put(actions, cancel, WRAP, 40, 0);
      m.gap(actions, 8);
    }
    TextView confirm = m.one(confirmLabel, 14, m.onAccent, true);
    confirm.setGravity(Gravity.CENTER);
    m.pad(confirm, 22, 0);
    confirm.setBackground(ripple(m.accent, 20));
    confirm.setOnClickListener(
        v -> {
          onConfirm.run();
          d.dismiss();
        });
    m.put(actions, confirm, WRAP, 40, 0);
    d.setContentView(card);
    if (d.getWindow() != null) {
      d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      d.getWindow().setLayout(m.dp(324), WRAP);
    }
    d.show();
    Motion.enter(card, 0, m.dp(10));
  }

  private void renderDrawTools() {
    M3Slider sizeSlider =
        new M3Slider(m, false, (drawStroke - 3f) / 45f, v -> drawStroke = 3f + v * 45f, null);
    sliderHost.addView(sizeSlider, new FrameLayout.LayoutParams(MATCH, m.dp(40), Gravity.CENTER));
    rebuildDrawSubRow();
  }

  private void rebuildDrawSubRow() {
    subToolHost.removeAllViews();
    LinearLayout row = m.add(subToolHost, m.row());
    row.setGravity(Gravity.CENTER);

    circleButton(
        row,
        ic_edit,
        "Draw mode",
        drawEnabled ? m.accent : m.raised,
        drawEnabled ? m.onAccent : m.fg,
        48,
        () -> {
          drawEnabled = !drawEnabled;
          rebuildDrawSubRow();
        });
    m.gap(row, 14);

    ImageView undo =
        circleButton(
            row,
            ic_undo,
            "Undo",
            m.raised,
            strokes.isEmpty() ? m.sub : m.fg,
            48,
            () -> {
              if (!strokes.isEmpty()) {
                strokes.remove(strokes.size() - 1);
                overlayView.invalidate();
                rebuildDrawSubRow();
              }
            });
    undo.setAlpha(strokes.isEmpty() ? .45f : 1f);
    undo.setEnabled(!strokes.isEmpty());
    m.gap(row, 14);

    View swatch = m.put(row, new View(m), 76, 48, 0);
    GradientDrawable sg = m.shape(drawColor, 24);
    sg.setStroke(m.dp(2), m.line);
    swatch.setBackground(sg);
    swatch.setContentDescription("Brush color");
    swatch.setOnClickListener(v -> showColorPicker());
    Motion.press(swatch, .95f);
    m.gap(row, 14);

    ImageView clear =
        circleButton(
            row,
            ic_delete,
            "Clear drawing",
            m.raised,
            strokes.isEmpty() ? m.sub : m.fg,
            48,
            () -> {
              strokes.clear();
              overlayView.invalidate();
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
              overlayView.invalidate();
            },
            null);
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
            syncChips.run();
            overlayView.invalidate();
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
          syncChips.run();
          overlayView.invalidate();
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
    setSliderHint("Export & reset options");
    LinearLayout row = m.add(subToolHost, m.row());
    row.setGravity(Gravity.CENTER);
    subAction(row, ic_reset_settings, "Reset All", false, this::resetAll);
    subAction(row, ic_file_save, "Overwrite", false, this::confirmOverwrite);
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
    item.setOnClickListener(v -> click.run());
    Motion.press(item, .94f);
    m.put(parent, item, 0, WRAP, 1);
  }

  private void save(boolean overwrite) {
    if (owner != null) owner.dismiss();
    final long startUs = startMs * 1000L;
    final long endUs = endMs * 1000L;
    final boolean dropAudio = muteAudio;
    final int rot = rotateDeg;
    final File folder = file.getParentFile();

    m.transfer(
        overwrite ? "Saving video" : "Exporting video",
        () -> {
          String baseName = file.getName();
          int dot = baseName.lastIndexOf('.');
          if (dot > 0) baseName = baseName.substring(0, dot);
          File tempDest = Disk.unique(folder, baseName + " edited.mp4");

          MediaExtractor extractor = new MediaExtractor();
          MediaMuxer muxer = null;
          boolean ok = false;
          try {
            extractor.setDataSource(file.getPath());
            muxer = new MediaMuxer(tempDest.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int trackCount = extractor.getTrackCount();
            Map<Integer, Integer> indexMap = new HashMap<>();
            int maxBuf = 1024 * 1024;
            int sourceRotation = 0;

            for (int i = 0; i < trackCount; i++) {
              MediaFormat format = extractor.getTrackFormat(i);
              String mime = format.getString(MediaFormat.KEY_MIME);
              if (mime == null) continue;
              boolean isVideo = mime.startsWith("video/");
              boolean isAudio = mime.startsWith("audio/");
              if (!isVideo && (!isAudio || dropAudio)) continue;
              if (isVideo && format.containsKey(MediaFormat.KEY_ROTATION)) {
                sourceRotation = format.getInteger(MediaFormat.KEY_ROTATION);
              }
              if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                maxBuf = Math.max(maxBuf, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE));
              }
              extractor.selectTrack(i);
              indexMap.put(i, muxer.addTrack(format));
            }
            Disk.check(!indexMap.isEmpty(), "No supported video/audio tracks found");
            muxer.setOrientationHint((sourceRotation + rot) % 360);
            muxer.start();

            ByteBuffer buffer = ByteBuffer.allocate(maxBuf);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            while (true) {
              Disk.checkpoint(0);
              info.offset = 0;
              info.size = extractor.readSampleData(buffer, 0);
              if (info.size < 0) break;
              long sampleTimeUs = extractor.getSampleTime();
              if (endUs > 0 && sampleTimeUs > endUs) break;
              if (sampleTimeUs >= startUs) {
                info.presentationTimeUs = sampleTimeUs - startUs;
                info.flags = extractor.getSampleFlags();
                int trackIdx = extractor.getSampleTrackIndex();
                Integer dstTrack = indexMap.get(trackIdx);
                if (dstTrack != null) muxer.writeSampleData(dstTrack, buffer, info);
              }
              extractor.advance();
            }
            ok = true;
          } finally {
            try {
              extractor.release();
            } catch (Exception ignored) {
            }
            if (muxer != null) {
              try {
                muxer.stop();
              } catch (Exception ignored) {
              }
              try {
                muxer.release();
              } catch (Exception ignored) {
              }
            }
            if (!ok && tempDest.exists()) tempDest.delete();
          }

          File dest = tempDest;
          if (overwrite) {
            Disk.check(tempDest.renameTo(file), "Could not overwrite original video");
            dest = file;
          }

          try {
            MediaScannerConnection.scanFile(
                m.getApplicationContext(), new String[] {dest.getPath()}, null, null);
          } catch (RuntimeException ignored) {
          }
          return "Saved " + dest.getName();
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

  /** Thick Material 3 Expressive pill slider themed dynamically with `m.accent`. */
  private final class M3Slider extends View {
    final boolean centered;
    final java.util.function.Consumer<Float> onChange;
    final Runnable onRelease;
    final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint gapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    float value;
    ValueAnimator animator;

    M3Slider(
        Context c,
        boolean centered,
        float initial,
        java.util.function.Consumer<Float> onChange,
        Runnable onRelease) {
      super(c);
      this.centered = centered;
      this.value = Math.max(0f, Math.min(1f, initial));
      this.onChange = onChange;
      this.onRelease = onRelease;
      trackPaint.setColor(m.raised);
      activePaint.setColor(m.accent);
      gapPaint.setColor(m.panel);
      thumbPaint.setColor(m.accent);
    }

    void setValue(float v) {
      value = Math.max(0f, Math.min(1f, v));
      invalidate();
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
      float padX = m.dp(8);
      float trackH = m.dp(12);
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
      float thumbH = m.dp(28);
      float gap = m.dp(2.5f);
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
      float padX = m.dp(8);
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
        if (onRelease != null) onRelease.run();
        return true;
      }
      return super.onTouchEvent(e);
    }
  }

  /** Filmstrip trim timeline themed with `m.accent` handles and live non-flickering updates. */
  private final class TrimTimeline extends View {
    final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint dimPaint = new Paint();
    final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint headPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    int dragMode = -1; // 0=start, 1=end

    TrimTimeline(Context c) {
      super(c);
      bgPaint.setColor(m.raised);
      dimPaint.setColor(0x99000000);
      borderPaint.setStyle(Paint.Style.STROKE);
      borderPaint.setStrokeWidth(m.dp(2.5f));
      borderPaint.setColor(m.accent);
      handlePaint.setColor(m.accent);
      headPaint.setColor(Color.WHITE);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      float w = getWidth(), h = getHeight();
      float r = m.dp(10);
      float pad = m.dp(10);
      float innerL = pad, innerR = w - pad;
      float innerW = Math.max(1f, innerR - innerL);

      canvas.save();
      Path clip = new Path();
      clip.addRoundRect(innerL, 0, innerR, h, r, r, Path.Direction.CW);
      canvas.clipPath(clip);
      canvas.drawRect(innerL, 0, innerR, h, bgPaint);

      synchronized (thumbs) {
        if (!thumbs.isEmpty()) {
          float tw = innerW / thumbs.size();
          for (int i = 0; i < thumbs.size(); i++) {
            Bitmap b = thumbs.get(i);
            if (b != null && !b.isRecycled()) {
              canvas.drawBitmap(
                  b, null, new RectF(innerL + i * tw, 0, innerL + (i + 1) * tw, h), null);
            }
          }
        }
      }

      float sl = innerL + (startMs / (float) Math.max(1, durationMs)) * innerW;
      float el = innerL + (endMs / (float) Math.max(1, durationMs)) * innerW;
      canvas.drawRect(innerL, 0, sl, h, dimPaint);
      canvas.drawRect(el, 0, innerR, h, dimPaint);
      canvas.restore();

      canvas.drawRoundRect(sl, m.dp(1.5f), el, h - m.dp(1.5f), r, r, borderPaint);
      float hw = m.dp(8);
      canvas.drawRoundRect(sl - hw / 2f, 0, sl + hw / 2f, h, hw / 2f, hw / 2f, handlePaint);
      canvas.drawRoundRect(el - hw / 2f, 0, el + hw / 2f, h, hw / 2f, hw / 2f, handlePaint);

      int pos = video.getCurrentPosition();
      float px =
          innerL + Math.max(0f, Math.min(1f, pos / (float) Math.max(1, durationMs))) * innerW;
      canvas.drawRoundRect(
          px - m.dp(1.5f), m.dp(2), px + m.dp(1.5f), h - m.dp(2), m.dp(2), m.dp(2), headPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      float pad = m.dp(10);
      float innerW = Math.max(1f, getWidth() - pad * 2f);
      float sl = pad + (startMs / (float) Math.max(1, durationMs)) * innerW;
      float el = pad + (endMs / (float) Math.max(1, durationMs)) * innerW;
      int ms = Math.round(Math.max(0f, Math.min(1f, (e.getX() - pad) / innerW)) * durationMs);

      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
        getParent().requestDisallowInterceptTouchEvent(true);
        dragMode = Math.abs(e.getX() - sl) <= Math.abs(e.getX() - el) ? 0 : 1;
        return true;
      }
      if (e.getActionMasked() == MotionEvent.ACTION_MOVE && dragMode >= 0) {
        if (dragMode == 0) {
          startMs = Math.min(ms, Math.max(0, endMs - 500));
          video.seekTo(startMs);
        } else {
          endMs = Math.max(ms, Math.min(durationMs, startMs + 500));
          video.seekTo(endMs);
        }
        updateTrimRangeText();
        invalidate();
        return true;
      }
      if (e.getActionMasked() == MotionEvent.ACTION_UP
          || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
        dragMode = -1;
        getParent().requestDisallowInterceptTouchEvent(false);
        updateTrimRangeText();
        return true;
      }
      return super.onTouchEvent(e);
    }
  }

  /** Renders crop handles and freehand strokes over the VideoView. */
  private final class OverlayCanvas extends View {
    final Paint dimPaint = new Paint();
    final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint drawPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    Path activePath;
    int dragMode = -1;

    OverlayCanvas(Context c) {
      super(c);
      dimPaint.setColor(m.dark ? 0x88000000 : 0x66000000);
      boxPaint.setStyle(Paint.Style.STROKE);
      boxPaint.setStrokeWidth(m.dp(2.5f));
      boxPaint.setColor(Color.WHITE);
      handlePaint.setStyle(Paint.Style.STROKE);
      handlePaint.setStrokeCap(Paint.Cap.ROUND);
      handlePaint.setStrokeWidth(m.dp(5));
      handlePaint.setColor(m.accent);
      drawPaint.setStyle(Paint.Style.STROKE);
      drawPaint.setStrokeCap(Paint.Cap.ROUND);
      drawPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      float vw = getWidth(), vh = getHeight();
      for (Stroke st : strokes) {
        drawPaint.setColor(st.color);
        drawPaint.setStrokeWidth(st.width);
        canvas.drawPath(st.path, drawPaint);
      }

      if (tab == 0 && vw > 0 && vh > 0) {
        float cl = cropNorm.left * vw;
        float ct = cropNorm.top * vh;
        float cr = cropNorm.right * vw;
        float cb = cropNorm.bottom * vh;
        float r = m.dp(14);
        canvas.drawRect(0, 0, vw, ct, dimPaint);
        canvas.drawRect(0, cb, vw, vh, dimPaint);
        canvas.drawRect(0, ct, cl, cb, dimPaint);
        canvas.drawRect(cr, ct, vw, cb, dimPaint);
        canvas.drawRoundRect(cl, ct, cr, cb, r, r, boxPaint);
        float arm = m.dp(20);
        canvas.drawLine(cl, ct + r, cl, Math.min(cb, ct + r + arm), handlePaint);
        canvas.drawLine(cl + r, ct, Math.min(cr, cl + r + arm), ct, handlePaint);
        canvas.drawLine(cr, ct + r, cr, Math.min(cb, ct + r + arm), handlePaint);
        canvas.drawLine(cr - r, ct, Math.max(cl, cr - r - arm), ct, handlePaint);
        canvas.drawLine(cl, cb - r, cl, Math.max(ct, cb - r - arm), handlePaint);
        canvas.drawLine(cl + r, cb, Math.min(cr, cl + r + arm), cb, handlePaint);
        canvas.drawLine(cr, cb - r, cr, Math.max(ct, cb - r - arm), handlePaint);
        canvas.drawLine(cr - r, cb, Math.max(cl, cr - r - arm), cb, handlePaint);
      }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      if (tab == 3 && drawEnabled) {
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
          rebuildDrawSubRow();
          return true;
        }
        return true;
      }
      if (tab == 0 && getWidth() > 0 && getHeight() > 0) {
        float nx = Math.max(0f, Math.min(1f, e.getX() / getWidth()));
        float ny = Math.max(0f, Math.min(1f, e.getY() / getHeight()));
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
          float cl = cropNorm.left * getWidth();
          float ct = cropNorm.top * getHeight();
          float cr = cropNorm.right * getWidth();
          float cb = cropNorm.bottom * getHeight();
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
          return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE && dragMode >= 0) {
          float min = 0.12f;
          if (dragMode == 0) {
            cropNorm.left = Math.min(cropNorm.right - min, nx);
            cropNorm.top = Math.min(cropNorm.bottom - min, ny);
          } else if (dragMode == 1) {
            cropNorm.right = Math.max(cropNorm.left + min, nx);
            cropNorm.top = Math.min(cropNorm.bottom - min, ny);
          } else if (dragMode == 2) {
            cropNorm.left = Math.min(cropNorm.right - min, nx);
            cropNorm.bottom = Math.max(cropNorm.top + min, ny);
          } else {
            cropNorm.right = Math.max(cropNorm.left + min, nx);
            cropNorm.bottom = Math.max(cropNorm.top + min, ny);
          }
          invalidate();
          return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP
            || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
          dragMode = -1;
          return true;
        }
      }
      return false;
    }
  }
}
