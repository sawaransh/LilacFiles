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
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
 * Supports aligned scrollable mode tabs, strict video-bounds drawing & cropping, mosaic pixelation,
 * pinch-to-zoom inspection, unsaved-changes discard confirmation, and SDR transform/remux exports.
 */
final class VideoEditor {
  private static final String[] MODE_TABS = {
    "Crop", "Trim", "Size", "Video", "Draw", "Adjust", "Filters", "More"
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
  FrameLayout overlayRoot;
  FrameLayout stage;
  EditorPreview video;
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
  int initialFps = 30, targetFps = 30;
  long initialBitrate = 8_000_000L, targetBitrate = 8_000_000L;
  long audioBitrate = 128_000L;
  int videoW = 16, videoH = 9;

  // Reduce size / compression options (Save as copy by default)
  int sizePreset = 0; // 0=Original, 1=High, 2=Medium, 3=Small, 4=Target MB, 5=Custom
  float resScale = 1f;
  int maxLongEdge = 0; // 0=original, 1920=1080p, 1280=720p, 854=480p, 640=360p
  float targetSizeMb = 0f;
  boolean saveAsCopy = true;
  final long originalBytes;
  TextView topSizePill, topSaveBtn, inlineSizeHint;

  // Viewport pinch-to-zoom & pan for fine cropping and drawing
  float viewZoom = 1f;
  float viewPanX, viewPanY;

  int ratioIndex = 0;
  RectF cropNorm = new RectF(0f, 0f, 1f, 1f);
  boolean drawEnabled = true;
  boolean mosaicMode = false;
  int drawColor = BrushPalette.DEFAULT;
  float drawStroke = 14f;
  final List<Stroke> strokes = new ArrayList<>();
  boolean flipX, flipY;
  int adjustIndex = 0;
  final float[] adjustValues = new float[ADJUST_NAMES.length];
  int filterIndex = 0;
  final List<Bitmap> thumbs = new ArrayList<>();
  boolean scrubbing;

  private Bitmap cachedMosaic;
  private long lastMosaicSampleMs;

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

  static void open(Main m, File videoFile) {
    open(m, videoFile, false);
  }

  static void open(Main m, File videoFile, boolean startInReduceSize) {
    if (videoFile == null || !videoFile.isFile()) {
      m.toast("Video unavailable");
      return;
    }
    VideoEditor ed = new VideoEditor(m, videoFile);
    if (startInReduceSize) ed.tab = 2;
    ed.show();
  }

  private VideoEditor(Main m, File file) {
    this.m = m;
    this.file = file;
    this.originalBytes = file.length();
  }

  private RippleDrawable ripple(int fill, int radiusDp) {
    int maskRip = m.dark ? 0x2affffff : 0x1c000000;
    return new RippleDrawable(
        ColorStateList.valueOf(maskRip), m.shape(fill, radiusDp), m.shape(Color.WHITE, radiusDp));
  }

  boolean hasUnsavedChanges() {
    if (rotateDeg != 0 || flipX || flipY) return true;
    if (startMs > 50 || (durationMs > 0 && endMs < durationMs - 50)) return true;
    if (muteAudio || Math.abs(volume - 1f) > 0.01f) return true;
    if (Math.abs(playbackSpeed - 1f) > 0.01f) return true;
    if (targetFps != initialFps || targetBitrate != initialBitrate) return true;
    if (sizePreset != 0 || Math.abs(resScale - 1f) > 0.005f || maxLongEdge > 0) return true;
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
    if (video != null && video.isPlaying()) togglePlay();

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
            "Leaving now will erase your edits to this video.",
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
    discard.setBackground(ripple(PhotoEditor.DISCARD_RED, 20));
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

    circleButton(top, ic_close, "Close video editor", m.raised, m.fg, 44, this::requestClose);
    m.put(top, new Space(m), 0, 1, 1);

    topSizePill = m.one("Reduce size", 13, m.fg, true);
    topSizePill.setGravity(Gravity.CENTER);
    m.pad(topSizePill, 14, 0);
    topSizePill.setBackground(ripple(m.raised, 22));
    topSizePill.setOnClickListener(v -> showReduceSizeSheet());
    Motion.press(topSizePill, .96f);
    m.put(top, topSizePill, WRAP, 40, 0);
    m.gap(top, 8);

    TextView saveCopy = m.one("Save Copy", 14, m.onAccent, true);
    topSaveBtn = saveCopy;
    saveCopy.setContentDescription("Save Copy");
    saveCopy.setGravity(Gravity.CENTER);
    m.pad(saveCopy, 20, 0);
    saveCopy.setBackground(ripple(m.accent, 22));
    saveCopy.setOnClickListener(v -> saveCopy());
    Motion.press(saveCopy, .96f);
    m.put(top, saveCopy, WRAP, 44, 0);

    // Center video stage + crop/draw overlay
    stage = m.put(root, new FrameLayout(m), MATCH, 0, 1);
    stage.setClipChildren(true);
    overlayView = new OverlayCanvas(m);
    stage.addView(overlayView, new FrameLayout.LayoutParams(MATCH, MATCH));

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
              refreshMosaicSample(true);
              overlayView.invalidate();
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

    // Scrollable primary mode tabs: no CENTER_HORIZONTAL on FrameLayout.LayoutParams so Crop never clips!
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
              if (video.isPlaying() && hasMosaicStroke()) {
                refreshMosaicSample(false);
                overlayView.invalidate();
              }
              if (trimView != null) trimView.invalidate();
            }
            ui.postDelayed(this, 80);
          }
        };

    video =
        new EditorPreview(
            m,
            file.getPath(),
            mp -> {
              boolean firstLoad = activePlayer == null;
              activePlayer = mp;
              videoW = Math.max(1, mp.getVideoWidth());
              videoH = Math.max(1, mp.getVideoHeight());
              durationMs = Math.max(1000, mp.getDuration());
              if (firstLoad) endMs = durationMs;
              playBtn.setImageResource(ic_play_arrow);
              applyPlayerSettings();
              applyTransform();
              updateTrimRangeText();
              overlayView.invalidate();
              if (trimView != null) trimView.invalidate();
              ui.removeCallbacks(tick);
              ui.post(tick);
            });

    stage.addView(video, 0, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
    stage.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> applyTransform());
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
          if (discardDialog != null && discardDialog.isShowing()) discardDialog.dismiss();
          ui.removeCallbacksAndMessages(null);
          try {
            video.stopPlayback();
          } catch (Exception ignored) {
          }
          if (cachedMosaic != null && !cachedMosaic.isRecycled()) cachedMosaic.recycle();
          cachedMosaic = null;
          synchronized (thumbs) {
            for (Bitmap b : thumbs) {
              if (b != null && !b.isRecycled()) b.recycle();
            }
            thumbs.clear();
          }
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

  private boolean hasMosaicStroke() {
    for (Stroke st : strokes) {
      if (st.mosaic) return true;
    }
    return false;
  }

  private void refreshMosaicSample(boolean force) {
    long now = SystemClock.uptimeMillis();
    if (!force && now - lastMosaicSampleMs < 95 && cachedMosaic != null) return;
    lastMosaicSampleMs = now;
    Bitmap raw = null;
    if (video != null && video.ready() && video.getWidth() > 0 && video.getHeight() > 0) {
      try {
        int sw = Math.max(32, Math.min(240, video.getWidth() / 3));
        int sh = Math.max(32, Math.min(240, video.getHeight() / 3));
        raw = video.getBitmap(sw, sh);
      } catch (Throwable ignored) {
      }
    }
    if (raw != null) {
      Bitmap next = PhotoEditor.createMosaicBitmap(raw, 20);
      raw.recycle();
      if (cachedMosaic != null && !cachedMosaic.isRecycled()) cachedMosaic.recycle();
      cachedMosaic = next;
    } else if (cachedMosaic == null || cachedMosaic.isRecycled()) {
      // Fallback block mosaic pattern when video surface hasn't rendered a frame yet
      int s = 96, blk = 12;
      Bitmap fb = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
      Canvas c = new Canvas(fb);
      Paint p = new Paint();
      int[] tones = {0xff505664, 0xff707788, 0xff3b404c, 0xff8c94a6};
      for (int y = 0; y < s; y += blk) {
        for (int x = 0; x < s; x += blk) {
          p.setColor(tones[((x / blk) * 3 + (y / blk) * 5) & 3]);
          c.drawRect(x, y, x + blk, y + blk, p);
        }
      }
      cachedMosaic = fb;
    }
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
          int mw = 0, mh = 0;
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
            String wStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String hStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            String rotStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (wStr != null && hStr != null) {
              mw = Integer.parseInt(wStr);
              mh = Integer.parseInt(hStr);
              if ("90".equals(rotStr) || "270".equals(rotStr)) {
                int tmp = mw;
                mw = mh;
                mh = tmp;
              }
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
          final int finalW = mw, finalH = mh;
          ui.post(
              () -> {
                if (owner == null || !owner.isShowing()) {
                  for (Bitmap b : extracted) {
                    if (!b.isRecycled()) b.recycle();
                  }
                  return;
                }
                initialFps = finalFps;
                initialBitrate = finalBitrate;
                if (sizePreset == 0) {
                  targetFps = finalFps;
                  targetBitrate = finalBitrate;
                } else {
                  applyVideoSizePreset(sizePreset);
                }
                if (finalW > 0 && finalH > 0 && activePlayer == null) {
                  videoW = finalW;
                  videoH = finalH;
                }
                refreshSizeUi();
                synchronized (thumbs) {
                  thumbs.clear();
                  thumbs.addAll(extracted);
                }
                if (!extracted.isEmpty() && cachedMosaic == null) {
                  cachedMosaic = PhotoEditor.createMosaicBitmap(extracted.get(0), 20);
                }
                overlayView.invalidate();
                if (trimView != null) trimView.invalidate();
              });
        });
  }

  private void togglePlay() {
    if (!video.ready()) return;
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
    refreshSizeUi();
    if (tab == 3) renderVideoSubRow();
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

  private void resetAll() {
    flipX = flipY = false;
    rotateDeg = 0;
    viewZoom = 1f;
    viewPanX = viewPanY = 0f;
    startMs = 0;
    endMs = durationMs;
    muteAudio = false;
    volume = 1f;
    playbackSpeed = 1f;
    applyVideoSizePreset(0);
    saveAsCopy = true;
    syncSaveButtonLabel();
    speedPill.setText(formatSpeed(playbackSpeed));
    cropNorm.set(0f, 0f, 1f, 1f);
    ratioIndex = 0;
    strokes.clear();
    Arrays.fill(adjustValues, 0f);
    filterIndex = 0;
    applyTransform();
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
    else if (tab == 2) renderSizeTools();
    else if (tab == 3) renderVideoTools();
    else if (tab == 4) renderDrawTools();
    else if (tab == 5) renderAdjustTools();
    else if (tab == 6) renderFilterTools();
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
    setSliderHint("Rotate: " + rotateDeg + "° · " + RATIO_LABELS[ratioIndex]);
    LinearLayout row = MediaEditors.strip(m, subToolHost);
    subAction(
        row,
        ic_rotate_right,
        "Rotate",
        rotateDeg != 0,
        () -> {
          rotateDeg = (rotateDeg + 90) % 360;
          applyTransform();
          rebuildCropSubRow();
          overlayView.invalidate();
        });
    subAction(row, ic_crop_free, "Ratio", ratioIndex != 0, this::showRatioSheet);
    subAction(
        row,
        ic_swap_horiz,
        "Flip H",
        flipX,
        () -> {
          flipX = !flipX;
          applyTransform();
          rebuildCropSubRow();
        });
    subAction(
        row,
        ic_swap_vert,
        "Flip V",
        flipY,
        () -> {
          flipY = !flipY;
          applyTransform();
          rebuildCropSubRow();
        });
    subAction(row, ic_reset_settings, "Reset all", false, this::resetAll);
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
    boolean swapped = rotateDeg == 90 || rotateDeg == 270;
    float vw = swapped ? videoH : videoW;
    float vh = swapped ? videoW : videoH;
    float vr = vw / Math.max(1f, vh);
    float target = aspect < 0f ? vr : aspect;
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
    if (sizePreset == 4 && targetSizeMb > 0f) {
      recomputeBitrateForTargetMb(targetSizeMb);
    }
    refreshSizeUi();
  }

  private boolean willReencodeVideo() {
    boolean cropped =
        cropNorm.left > 0.002f
            || cropNorm.top > 0.002f
            || cropNorm.right < 0.998f
            || cropNorm.bottom < 0.998f;
    return flipX
        || flipY
        || Math.abs(adjustValues[8]) > 0.005f
        || !strokes.isEmpty()
        || cropped
        || resScale < 0.995f
        || maxLongEdge > 0
        || targetBitrate != initialBitrate
        || targetFps != initialFps;
  }

  private long estimateOutputBytes() {
    double fullSec = Math.max(0.5, durationMs / 1000.0);
    double clipSec = Math.max(0.25, Math.max(250, endMs - startMs) / 1000.0);
    if (!willReencodeVideo()) {
      double ratio = Math.min(1.0, clipSec / fullSec);
      long raw = Math.round(originalBytes * ratio);
      if (muteAudio) raw = Math.round(raw * 0.92);
      return Math.max(16384L, raw);
    }
    long aBits = muteAudio ? 0L : audioBitrate;
    double totalBitsPerSec = (targetBitrate + aBits) * 1.025; // MP4 container overhead ~2.5%
    return Math.max(16384L, Math.round((totalBitsPerSec * clipSec) / 8.0));
  }

  private int[] currentOutputDims() {
    boolean swapped = rotateDeg == 90 || rotateDeg == 270;
    int dw = swapped ? videoH : videoW;
    int dh = swapped ? videoW : videoH;
    return VideoTransform.computeOutputDimensions(dw, dh, cropNorm, resScale, maxLongEdge);
  }

  private static String formatMbps(long bps) {
    if (bps >= 1_000_000L) {
      return String.format(Locale.US, "%.1f Mbps", bps / 1_000_000.0);
    }
    return (bps / 1000L) + " kbps";
  }

  private void syncSaveButtonLabel() {
    if (topSaveBtn != null) {
      String lbl = saveAsCopy ? "Save Copy" : "Replace";
      topSaveBtn.setText(lbl);
      topSaveBtn.setContentDescription(lbl);
    }
  }

  private void refreshSizeUi() {
    long est = estimateOutputBytes();
    boolean active = willReencodeVideo() || startMs > 50 || endMs < durationMs - 50;
    if (topSizePill != null) {
      topSizePill.setText(
          active ? (m.size(originalBytes) + " → ~" + m.size(est)) : "Reduce size");
      topSizePill.setBackground(ripple(sizePreset != 0 ? m.chip : m.raised, 22));
      topSizePill.setTextColor(sizePreset != 0 ? m.accent : m.fg);
    }
    if (inlineSizeHint != null && tab == 2) {
      int[] dims = currentOutputDims();
      long pct =
          originalBytes > 0
              ? Math.round((1.0 - (est / (double) originalBytes)) * 100.0)
              : 0;
      String delta = pct > 0 ? " (−" + pct + "%)" : pct < 0 ? " (+" + Math.abs(pct) + "%)" : "";
      inlineSizeHint.setText(
          m.size(originalBytes)
              + " → ~"
              + m.size(est)
              + delta
              + "  ·  "
              + dims[0]
              + "×"
              + dims[1]
              + " · "
              + formatMbps(targetBitrate)
              + " · "
              + targetFps
              + " fps");
    }
  }

  private void applyVideoSizePreset(int preset) {
    sizePreset = preset;
    if (preset == 0) { // Original
      resScale = 1f;
      maxLongEdge = 0;
      targetFps = initialFps;
      targetBitrate = initialBitrate;
      targetSizeMb = 0f;
    } else if (preset == 1) { // High (1080p)
      resScale = 1f;
      maxLongEdge = 1920;
      targetFps = Math.min(initialFps, 30);
      targetBitrate = Math.max(800_000L, Math.min(5_200_000L, Math.round(initialBitrate * 0.65)));
      targetSizeMb = 0f;
    } else if (preset == 2) { // Medium (720p)
      resScale = 1f;
      maxLongEdge = 1280;
      targetFps = Math.min(initialFps, 30);
      targetBitrate = Math.max(500_000L, Math.min(2_400_000L, Math.round(initialBitrate * 0.42)));
      targetSizeMb = 0f;
    } else if (preset == 3) { // Small (480p)
      resScale = 1f;
      maxLongEdge = 854;
      targetFps = Math.min(initialFps, 24);
      targetBitrate = Math.max(300_000L, Math.min(1_050_000L, Math.round(initialBitrate * 0.24)));
      targetSizeMb = 0f;
    } else if (preset == 4 && targetSizeMb > 0f) {
      recomputeBitrateForTargetMb(targetSizeMb);
    }
    refreshSizeUi();
  }

  private void recomputeBitrateForTargetMb(float mb) {
    targetSizeMb = Math.max(0.5f, mb);
    double clipSec = Math.max(0.5, Math.max(500, endMs - startMs) / 1000.0);
    double targetTotalBits = (targetSizeMb * 1024.0 * 1024.0 * 8.0) / 1.025;
    long totalBps = Math.round(targetTotalBits / clipSec);
    long aBps = muteAudio ? 0L : audioBitrate;
    long vBps = Math.max(150_000L, Math.min(50_000_000L, totalBps - aBps));
    targetBitrate = vBps;
    // Automatically pair low target bitrates with clean resolutions so frames stay sharp
    resScale = 1f;
    if (vBps < 750_000L) {
      maxLongEdge = 640;
      targetFps = Math.min(initialFps, 24);
    } else if (vBps < 1_500_000L) {
      maxLongEdge = 854;
      targetFps = Math.min(initialFps, 30);
    } else if (vBps < 3_500_000L) {
      maxLongEdge = 1280;
      targetFps = Math.min(initialFps, 30);
    } else if (vBps < 8_000_000L) {
      maxLongEdge = 1920;
    } else {
      maxLongEdge = 0;
    }
  }

  private void renderSizeTools() {
    inlineSizeHint = setSliderHint("");
    refreshSizeUi();
    LinearLayout row = MediaEditors.strip(m, subToolHost);
    String[] labels = {"Original", "High", "Medium", "Small", "Target MB"};
    for (int i = 0; i < labels.length; i++) {
      final int idx = i;
      boolean active = sizePreset == idx;
      TextView pill = m.one(labels[i], 13, active ? m.onAccent : m.fg, true);
      pill.setGravity(Gravity.CENTER);
      m.pad(pill, 15, 0);
      pill.setBackground(ripple(active ? m.accent : m.raised, 21));
      pill.setOnClickListener(
          v -> {
            if (idx == 4) {
              if (targetSizeMb <= 0f) {
                targetSizeMb = Math.max(1f, Math.round((originalBytes / (1024f * 1024f)) * 0.35f));
              }
              sizePreset = 4;
              recomputeBitrateForTargetMb(targetSizeMb);
              renderSizeTools();
              showReduceSizeSheet();
            } else {
              applyVideoSizePreset(idx);
              renderSizeTools();
            }
          });
      Motion.press(pill, .95f);
      m.put(row, pill, WRAP, 42, 0);
      m.gap(row, 8);
    }

    LinearLayout tunePill = m.row();
    tunePill.setGravity(Gravity.CENTER);
    m.pad(tunePill, 15, 0);
    boolean custom = sizePreset == 5;
    tunePill.setBackground(ripple(custom ? m.accent : m.chip, 21));
    ImageView ic = m.put(tunePill, new ImageView(m), 18, 18, 0);
    ic.setImageResource(ic_tune);
    ic.setColorFilter(custom ? m.onAccent : m.accent);
    m.gap(tunePill, 6);
    m.add(tunePill, m.one("Options…", 13, custom ? m.onAccent : m.accent, true));
    tunePill.setOnClickListener(v -> showReduceSizeSheet());
    Motion.press(tunePill, .95f);
    m.put(row, tunePill, WRAP, 42, 0);
  }

  private void showReduceSizeSheet() {
    if (video != null && video.isPlaying()) togglePlay();
    Dialog sheet = new Dialog(m);
    LinearLayout panel = m.col();
    GradientDrawable bg = m.shape(m.panel, 28);
    bg.setStroke(Math.max(1, m.dp(1)), m.line);
    panel.setBackground(bg);
    m.pad(panel, 18, 14);

    View handle = new View(m);
    handle.setBackground(m.shape(m.sub, 3));
    handle.setAlpha(.45f);
    LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(m.dp(40), m.dp(4));
    hlp.gravity = Gravity.CENTER_HORIZONTAL;
    hlp.bottomMargin = m.dp(12);
    panel.addView(handle, hlp);

    LinearLayout header = m.add(panel, m.row());
    header.setGravity(Gravity.CENTER_VERTICAL);
    m.put(header, m.one("Reduce video size", 19, m.fg, true), 0, WRAP, 1);
    circleButton(header, ic_close, "Close", m.raised, m.fg, 36, sheet::dismiss);

    ScrollView sv = m.put(panel, new ScrollView(m), MATCH, 0, 1);
    sv.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 0, 10);
    sv.addView(body);

    // 1. Live Comparison Card
    LinearLayout compareCard = m.add(body, m.row());
    compareCard.setGravity(Gravity.CENTER_VERTICAL);
    compareCard.setBackground(m.shape(m.raised, 22));
    m.pad(compareCard, 16, 14);

    boolean swapped = rotateDeg == 90 || rotateDeg == 270;
    int origW = swapped ? videoH : videoW;
    int origH = swapped ? videoW : videoH;

    LinearLayout leftCol = m.put(compareCard, m.col(), 0, WRAP, 1);
    m.add(leftCol, m.one("Original", 11, m.sub, true));
    m.gap(leftCol, 2);
    m.add(leftCol, m.one(m.size(originalBytes), 17, m.fg, true));
    m.gap(leftCol, 2);
    m.add(
        leftCol,
        m.one(
            origW + "×" + origH + " · " + formatMbps(initialBitrate) + " · " + initialFps + " fps",
            11,
            m.sub,
            false));

    TextView deltaBadge = m.one("0%", 12, m.onAccent, true);
    deltaBadge.setGravity(Gravity.CENTER);
    m.pad(deltaBadge, 11, 5);
    deltaBadge.setBackground(m.shape(m.accent, 16));
    m.put(compareCard, deltaBadge, WRAP, WRAP, 0);
    m.gap(compareCard, 10);

    LinearLayout rightCol = m.put(compareCard, m.col(), 0, WRAP, 1);
    rightCol.setGravity(Gravity.END);
    m.add(rightCol, m.one("Estimated new", 11, m.accent, true));
    m.gap(rightCol, 2);
    TextView estSizeTv = m.add(rightCol, m.one("", 17, m.accent, true));
    m.gap(rightCol, 2);
    TextView estMetaTv = m.add(rightCol, m.one("", 11, m.sub, false));

    // 2. Presets
    m.gap(body, 14);
    m.add(body, m.one("Preset", 12, m.sub, true));
    m.gap(body, 6);
    HorizontalScrollView presetScroll = m.add(body, new HorizontalScrollView(m));
    presetScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout presetRow = m.row();
    presetScroll.addView(presetRow);
    final String[] pNames = {"Original", "High", "Medium", "Small", "Target size"};
    final TextView[] presetChips = new TextView[pNames.length];

    // 3. Target Size (MB) quick chips + unconstrained MB input
    m.gap(body, 14);
    m.add(body, m.one("Target file size (MB)", 12, m.sub, true));
    m.gap(body, 6);
    LinearLayout targetRow = m.add(body, m.row());
    targetRow.setGravity(Gravity.CENTER_VERTICAL);
    final int[] quickMbs = {8, 16, 25, 50};
    final TextView[] mbChips = new TextView[quickMbs.length];
    for (int i = 0; i < quickMbs.length; i++) {
      TextView chip = m.one(quickMbs[i] + " MB", 12, m.fg, true);
      chip.setGravity(Gravity.CENTER);
      m.pad(chip, 11, 0);
      mbChips[i] = chip;
      m.put(targetRow, chip, WRAP, 36, 0);
      m.gap(targetRow, 6);
    }
    EditText targetInput = new EditText(m);
    targetInput.setInputType(
        InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
    targetInput.setSingleLine(true);
    targetInput.setHint("Custom MB");
    targetInput.setTextColor(m.fg);
    targetInput.setHintTextColor(m.sub);
    targetInput.setTextSize(13);
    targetInput.setGravity(Gravity.CENTER);
    targetInput.setBackground(m.shape(m.raised, 14));
    m.pad(targetInput, 10, 8);
    if (targetSizeMb > 0f) {
      targetInput.setText(String.format(Locale.US, "%.1f", targetSizeMb).replaceAll("\\.0$", ""));
    }
    m.put(targetRow, targetInput, 0, WRAP, 1);

    // 4. Resolution options
    m.gap(body, 14);
    m.add(body, m.one("Resolution", 12, m.sub, true));
    m.gap(body, 6);
    HorizontalScrollView resScroll = m.add(body, new HorizontalScrollView(m));
    resScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout resRow = m.row();
    resScroll.addView(resRow);
    final String[] resNames = {"Original", "1080p", "720p", "480p", "360p", "75%", "50%"};
    final int[] resEdges = {0, 1920, 1280, 854, 640, 0, 0};
    final float[] resScales = {1f, 1f, 1f, 1f, 1f, 0.75f, 0.5f};
    final TextView[] resChips = new TextView[resNames.length];

    // 5. Bitrate slider + direct Mbps input
    m.gap(body, 14);
    LinearLayout brHead = m.add(body, m.row());
    brHead.setGravity(Gravity.CENTER_VERTICAL);
    TextView brLabel = m.put(brHead, m.one("Video bitrate", 12, m.sub, true), 0, WRAP, 1);
    EditText brInput = new EditText(m);
    brInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
    brInput.setSingleLine(true);
    brInput.setHint("Mbps");
    brInput.setTextColor(m.fg);
    brInput.setHintTextColor(m.sub);
    brInput.setTextSize(13);
    brInput.setGravity(Gravity.CENTER);
    brInput.setBackground(m.shape(m.raised, 12));
    m.pad(brInput, 10, 5);
    m.put(brHead, brInput, 92, WRAP, 0);
    m.gap(body, 4);
    final M3Slider[] brSliderRef = new M3Slider[1];

    // 6. Frame rate (FPS) chips + slider
    m.gap(body, 12);
    TextView fpsLabel = m.add(body, m.one("Frame rate · " + targetFps + " fps", 12, m.sub, true));
    m.gap(body, 6);
    LinearLayout fpsRow = m.add(body, m.row());
    final int[] fpsPresets = {initialFps, 60, 30, 24};
    final String[] fpsNames = {"Original (" + initialFps + ")", "60 fps", "30 fps", "24 fps"};
    final TextView[] fpsChips = new TextView[fpsPresets.length];
    for (int i = 0; i < fpsPresets.length; i++) {
      TextView chip = m.one(fpsNames[i], 12, m.fg, true);
      chip.setGravity(Gravity.CENTER);
      fpsChips[i] = chip;
      m.put(fpsRow, chip, 0, 36, 1);
      if (i < fpsPresets.length - 1) m.gap(fpsRow, 6);
    }
    m.gap(body, 6);
    final M3Slider[] fpsSliderRef = new M3Slider[1];

    // 7. Save as copy toggle (default ON)
    m.gap(body, 12);
    LinearLayout copyRow = m.add(body, m.row());
    copyRow.setGravity(Gravity.CENTER_VERTICAL);
    copyRow.setBackground(m.shape(m.raised, 18));
    m.pad(copyRow, 14, 11);
    LinearLayout copyText = m.put(copyRow, m.col(), 0, WRAP, 1);
    m.add(copyText, m.one("Save as a copy", 14, m.fg, true));
    TextView copySub =
        m.add(
            copyText,
            m.one(
                saveAsCopy
                    ? "Keeps original video untouched"
                    : "Overwrites original video on save",
                12,
                m.sub,
                false));
    Switch copySwitch = new Switch(m);
    copySwitch.setChecked(saveAsCopy);
    copySwitch.setThumbTintList(ColorStateList.valueOf(m.accent));
    copySwitch.setTrackTintList(ColorStateList.valueOf(m.chip));

    final boolean[] programmatic = {false};

    Runnable syncSheet =
        () -> {
          refreshSizeUi();
          long est = estimateOutputBytes();
          int[] dims = currentOutputDims();
          estSizeTv.setText("~" + m.size(est));
          estMetaTv.setText(
              dims[0] + "×" + dims[1] + " · " + formatMbps(targetBitrate) + " · " + targetFps + " fps");
          long pct =
              originalBytes > 0
                  ? Math.round((1.0 - (est / (double) originalBytes)) * 100.0)
                  : 0;
          deltaBadge.setText(
              pct > 0 ? "−" + pct + "%" : pct < 0 ? "+" + Math.abs(pct) + "%" : "0%");

          for (int i = 0; i < presetChips.length; i++) {
            boolean on = sizePreset == i;
            presetChips[i].setBackground(ripple(on ? m.accent : m.raised, 18));
            presetChips[i].setTextColor(on ? m.onAccent : m.fg);
          }
          for (int i = 0; i < quickMbs.length; i++) {
            boolean on = sizePreset == 4 && Math.abs(targetSizeMb - quickMbs[i]) < 0.05f;
            mbChips[i].setBackground(ripple(on ? m.accent : m.raised, 18));
            mbChips[i].setTextColor(on ? m.onAccent : m.fg);
          }
          for (int i = 0; i < resChips.length; i++) {
            boolean on =
                maxLongEdge == resEdges[i] && Math.abs(resScale - resScales[i]) < 0.01f;
            resChips[i].setBackground(ripple(on ? m.accent : m.raised, 18));
            resChips[i].setTextColor(on ? m.onAccent : m.fg);
          }
          brLabel.setText("Video bitrate · " + formatMbps(targetBitrate));
          fpsLabel.setText("Frame rate · " + targetFps + " fps");
          for (int i = 0; i < fpsChips.length; i++) {
            boolean on = targetFps == fpsPresets[i];
            fpsChips[i].setBackground(ripple(on ? m.accent : m.raised, 18));
            fpsChips[i].setTextColor(on ? m.onAccent : m.fg);
          }
          programmatic[0] = true;
          if (!brInput.hasFocus()) {
            brInput.setText(String.format(Locale.US, "%.2f", targetBitrate / 1_000_000.0));
          }
          if (!targetInput.hasFocus()) {
            targetInput.setText(
                sizePreset == 4 && targetSizeMb > 0f
                    ? String.format(Locale.US, "%.1f", targetSizeMb).replaceAll("\\.0$", "")
                    : "");
          }
          programmatic[0] = false;
        };

    // Logarithmic bitrate slider mapping [0..1] <-> [200 kbps .. 40 Mbps]
    final double minLog = Math.log(200_000.0), maxLog = Math.log(40_000_000.0);
    java.util.function.LongToDoubleFunction brToNorm =
        bps -> Math.max(0.0, Math.min(1.0, (Math.log(Math.max(200_000.0, bps)) - minLog) / (maxLog - minLog)));

    M3Slider brSlider =
        new M3Slider(
            m,
            false,
            (float) brToNorm.applyAsDouble(targetBitrate),
            v -> {
              targetBitrate = Math.round(Math.exp(minLog + v * (maxLog - minLog)) / 10_000.0) * 10_000L;
              sizePreset = 5;
              targetSizeMb = 0f;
              syncSheet.run();
              if (tab == 2) renderSizeTools();
            },
            null);
    brSliderRef[0] = brSlider;
    body.addView(brSlider, body.indexOfChild(brHead) + 2, new LinearLayout.LayoutParams(MATCH, m.dp(40)));

    M3Slider fpsSlider =
        new M3Slider(
            m,
            false,
            Math.max(0f, Math.min(1f, (targetFps - 10f) / 110f)),
            v -> {
              targetFps = 10 + Math.round(v * 110f);
              if (sizePreset == 0) sizePreset = 5;
              syncSheet.run();
              if (tab == 2) renderSizeTools();
            },
            null);
    fpsSliderRef[0] = fpsSlider;
    body.addView(fpsSlider, body.indexOfChild(fpsRow) + 2, new LinearLayout.LayoutParams(MATCH, m.dp(40)));

    for (int i = 0; i < pNames.length; i++) {
      final int idx = i;
      TextView chip = m.one(pNames[i], 13, m.fg, true);
      chip.setGravity(Gravity.CENTER);
      m.pad(chip, 15, 0);
      presetChips[i] = chip;
      chip.setOnClickListener(
          v -> {
            if (idx == 4) {
              if (targetSizeMb <= 0f) {
                targetSizeMb = Math.max(1f, Math.round((originalBytes / (1024f * 1024f)) * 0.35f));
              }
              sizePreset = 4;
              recomputeBitrateForTargetMb(targetSizeMb);
            } else {
              applyVideoSizePreset(idx);
            }
            brSlider.setValue((float) brToNorm.applyAsDouble(targetBitrate));
            fpsSlider.setValue(Math.max(0f, Math.min(1f, (targetFps - 10f) / 110f)));
            syncSheet.run();
            if (tab == 2) renderSizeTools();
          });
      m.put(presetRow, chip, WRAP, 38, 0);
      if (i < pNames.length - 1) m.gap(presetRow, 6);
    }

    for (int i = 0; i < quickMbs.length; i++) {
      final int mb = quickMbs[i];
      mbChips[i].setOnClickListener(
          v -> {
            sizePreset = 4;
            recomputeBitrateForTargetMb(mb);
            targetInput.clearFocus();
            brSlider.setValue((float) brToNorm.applyAsDouble(targetBitrate));
            fpsSlider.setValue(Math.max(0f, Math.min(1f, (targetFps - 10f) / 110f)));
            syncSheet.run();
            if (tab == 2) renderSizeTools();
          });
    }

    targetInput.addTextChangedListener(
        new android.text.TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(android.text.Editable e) {
            if (programmatic[0] || !targetInput.hasFocus()) return;
            try {
              float mb = Float.parseFloat(e.toString().trim());
              if (mb >= 0.2f && mb <= 10000f) {
                sizePreset = 4;
                recomputeBitrateForTargetMb(mb);
                brSlider.setValue((float) brToNorm.applyAsDouble(targetBitrate));
                fpsSlider.setValue(Math.max(0f, Math.min(1f, (targetFps - 10f) / 110f)));
                syncSheet.run();
                if (tab == 2) renderSizeTools();
              }
            } catch (NumberFormatException ignored) {
            }
          }
        });

    for (int i = 0; i < resChips.length; i++) {
      final int idx = i;
      TextView chip = m.one(resNames[i], 13, m.fg, true);
      chip.setGravity(Gravity.CENTER);
      m.pad(chip, 14, 0);
      resChips[i] = chip;
      chip.setOnClickListener(
          v -> {
            maxLongEdge = resEdges[idx];
            resScale = resScales[idx];
            if (sizePreset != 4) sizePreset = 5;
            syncSheet.run();
            if (tab == 2) renderSizeTools();
          });
      m.put(resRow, chip, WRAP, 36, 0);
      if (i < resChips.length - 1) m.gap(resRow, 6);
    }

    brInput.addTextChangedListener(
        new android.text.TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(android.text.Editable e) {
            if (programmatic[0] || !brInput.hasFocus()) return;
            try {
              double mbps = Double.parseDouble(e.toString().trim());
              if (mbps >= 0.1 && mbps <= 120.0) {
                targetBitrate = Math.round(mbps * 1_000_000.0);
                sizePreset = 5;
                targetSizeMb = 0f;
                brSlider.setValue((float) brToNorm.applyAsDouble(targetBitrate));
                syncSheet.run();
                if (tab == 2) renderSizeTools();
              }
            } catch (NumberFormatException ignored) {
            }
          }
        });

    for (int i = 0; i < fpsChips.length; i++) {
      final int fpsVal = fpsPresets[i];
      fpsChips[i].setOnClickListener(
          v -> {
            targetFps = fpsVal;
            if (sizePreset == 0 && fpsVal != initialFps) sizePreset = 5;
            fpsSlider.setValue(Math.max(0f, Math.min(1f, (targetFps - 10f) / 110f)));
            syncSheet.run();
            if (tab == 2) renderSizeTools();
          });
    }

    m.gap(panel, 10);
    LinearLayout footer = m.add(panel, m.row());
    footer.setGravity(Gravity.CENTER_VERTICAL);
    TextView doneBtn = m.one("Done", 14, m.fg, true);
    doneBtn.setGravity(Gravity.CENTER);
    doneBtn.setBackground(ripple(m.raised, 22));
    doneBtn.setOnClickListener(v -> sheet.dismiss());
    m.put(footer, doneBtn, 0, 44, 1);
    m.gap(footer, 10);
    TextView saveNow =
        m.one(saveAsCopy ? "Save Copy Now" : "Replace Original", 14, m.onAccent, true);
    saveNow.setGravity(Gravity.CENTER);
    saveNow.setBackground(ripple(m.accent, 22));
    saveNow.setOnClickListener(
        v -> {
          sheet.dismiss();
          saveCopy();
        });
    m.put(footer, saveNow, 0, 44, 1.35f);

    copySwitch.setOnCheckedChangeListener(
        (btn, checked) -> {
          saveAsCopy = checked;
          copySub.setText(
              checked
                  ? "Keeps original video untouched"
                  : "Overwrites original video on save");
          saveNow.setText(checked ? "Save Copy Now" : "Replace Original");
          syncSaveButtonLabel();
        });
    m.put(copyRow, copySwitch, WRAP, WRAP, 0);

    syncSheet.run();

    sheet.setContentView(panel);
    Window w = sheet.getWindow();
    if (w != null) {
      w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      w.setGravity(Gravity.BOTTOM);
      int maxH = (int) (m.getResources().getDisplayMetrics().heightPixels * 0.88f);
      w.setLayout(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT);
      sv.setLayoutParams(new LinearLayout.LayoutParams(MATCH, Math.min(maxH, m.dp(490)), 1));
    }
    sheet.show();
    Motion.enter(panel, 0, m.dp(18));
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
    subAction(row, ic_movie_fill, "FPS", targetFps != initialFps, this::showFpsDialog);
    subAction(row, ic_tune, "Bitrate", targetBitrate != initialBitrate, this::showBitrateDialog);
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
          refreshSizeUi();
          if (tab == 3) renderVideoSubRow();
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
          if (tab == 3) renderVideoSubRow();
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
          refreshSizeUi();
          if (tab == 3) renderVideoSubRow();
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
              refreshSizeUi();
              if (tab == 3) renderVideoSubRow();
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
    LinearLayout row = MediaEditors.strip(m, subToolHost);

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
            refreshMosaicSample(true);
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
                overlayView.invalidate();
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
    swatch.setStateDescription(BrushPalette.name(drawColor));
    swatch.setOnClickListener(v -> BrushPalette.show(m, drawColor, color -> {
      drawColor = color;
      mosaicMode = false;
      drawEnabled = true;
      rebuildDrawSubRow();
    }));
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
              overlayView.invalidate();
              rebuildDrawSubRow();
            });
    clear.setAlpha(strokes.isEmpty() ? .45f : 1f);
    clear.setEnabled(!strokes.isEmpty());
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
              applyTransform();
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
            applyTransform();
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
          applyTransform();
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

  private boolean hasColorChanges() {
    if (filterIndex != 0) return true;
    for (float v : adjustValues) {
      if (Math.abs(v) > 0.001f) return true;
    }
    return false;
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

  private void applyTransform() {
    if (video == null) return;
    float rotFit = 1f;
    if (stage != null && stage.getWidth() > 0 && stage.getHeight() > 0) {
      float sw = stage.getWidth(), sh = stage.getHeight();
      float fit0 = Math.min(sw / Math.max(1f, videoW), sh / Math.max(1f, videoH));
      boolean swapped = rotateDeg == 90 || rotateDeg == 270;
      float dw = swapped ? videoH : videoW;
      float dh = swapped ? videoW : videoH;
      float fitRot = Math.min(sw / Math.max(1f, dw), sh / Math.max(1f, dh));
      rotFit = fitRot / Math.max(0.001f, fit0);
    }
    video.setRotation(rotateDeg);
    video.setTranslationX(viewPanX);
    video.setTranslationY(viewPanY);
    video.setScaleX((flipX ? -1f : 1f) * rotFit * viewZoom);
    video.setScaleY((flipY ? -1f : 1f) * rotFit * viewZoom);
    Paint paint = new Paint();
    if (hasColorChanges()) {
      paint.setColorFilter(new ColorMatrixColorFilter(buildColorMatrix()));
    }
    video.setLayerPaint(paint);
  }

  private void renderMoreTools() {
    setSliderHint("Open original with");
    MediaEditors.editors(
        m,
        file,
        subToolHost,
        () -> {
          if (video.isPlaying()) togglePlay();
        });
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
    if (tab == 0) m.put(parent, item, 82, WRAP, 0);
    else m.put(parent, item, 0, WRAP, 1);
  }

  private void saveCopy() {
    if (!video.ready()) {
      m.toast("Wait for a playable video before saving");
      return;
    }
    if (owner != null) owner.dismiss();
    final long startUs = startMs * 1000L;
    final long endUs = endMs * 1000L;
    final boolean dropAudio = muteAudio;
    final int rot = rotateDeg;
    final boolean mirrorX = flipX, mirrorY = flipY;
    final float hue = adjustValues[8];
    final List<Stroke> drawn = new ArrayList<>(strokes);
    final RectF crop = new RectF(cropNorm);
    final float scaleChoice = resScale;
    final int edgeChoice = maxLongEdge;
    final int fpsChoice = targetFps;
    final long brChoice = targetBitrate;
    final boolean reencode = willReencodeVideo();
    final boolean copyMode = saveAsCopy;
    final File folder = file.getParentFile();

    m.transfer(
        copyMode ? "Exporting video" : "Compressing video",
        () -> {
          String baseName = file.getName();
          int dot = baseName.lastIndexOf('.');
          if (dot > 0) baseName = baseName.substring(0, dot);
          boolean replaceInPlace = !copyMode && file.canWrite();
          String suffix = sizePreset > 0 ? " compressed.mp4" : " edited.mp4";
          File tempDest =
              replaceInPlace
                  ? File.createTempFile(".lilac-video-", ".mp4", folder)
                  : Disk.unique(folder, baseName + suffix);
          if (!replaceInPlace) {
            Disk.check(tempDest.createNewFile(), "Choose another output name");
          }

          if (reencode) {
            VideoTransform.export(
                file,
                tempDest,
                startUs,
                endUs,
                dropAudio,
                rot,
                mirrorX,
                mirrorY,
                hue,
                fpsChoice,
                brChoice,
                drawn,
                crop,
                scaleChoice,
                edgeChoice);
          } else {
            remux(tempDest, startUs, endUs, dropAudio, rot);
          }
          File dest = tempDest;
          if (replaceInPlace) {
            File finalTarget =
                Disk.ext(file).equalsIgnoreCase("mp4")
                    ? file
                    : Disk.unique(folder, baseName + ".mp4");
            java.nio.file.Files.move(
                tempDest.toPath(),
                finalTarget.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            if (!finalTarget.equals(file)) file.delete();
            dest = finalTarget;
          }
          try {
            MediaScannerConnection.scanFile(
                m.getApplicationContext(), new String[] {dest.getPath()}, null, null);
          } catch (RuntimeException ignored) {
          }
          return "Saved " + dest.getName() + " (" + m.size(dest.length()) + ")";
        },
        () -> m.reveal(folder));
  }

  private void remux(File tempDest, long startUs, long endUs, boolean dropAudio, int rot)
      throws IOException {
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
        refreshMosaicSample(true);
        updateTrimRangeText();
        overlayView.invalidate();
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

  /**
   * Renders crop handles, pen strokes, and mosaic pixelation strictly within the video's media
   * bounds (`mediaRect`), supporting two-finger pinch-to-zoom and pan while cropping & drawing.
   */
  final class OverlayCanvas extends View {
    final RectF baseRect = new RectF();
    final RectF mediaRect = new RectF();
    final Paint dimPaint = new Paint();
    final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint drawPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint mosaicPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
      mosaicPaint.setFilterBitmap(false);
      mosaicPaint.setStyle(Paint.Style.STROKE);
      mosaicPaint.setStrokeCap(Paint.Cap.ROUND);
      mosaicPaint.setStrokeJoin(Paint.Join.ROUND);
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

    void updateBounds() {
      int vw = getWidth(), vh = getHeight();
      if (vw <= 0 || vh <= 0) return;
      boolean swapped = rotateDeg == 90 || rotateDeg == 270;
      float mw = Math.max(1f, swapped ? videoH : videoW);
      float mh = Math.max(1f, swapped ? videoW : videoH);
      float fit = Math.min(vw / mw, vh / mh);
      float bw = mw * fit, bh = mh * fit;
      baseRect.set((vw - bw) / 2f, (vh - bh) / 2f, (vw + bw) / 2f, (vh + bh) / 2f);

      float zw = bw * viewZoom, zh = bh * viewZoom;
      clampPan(vw, vh, zw, zh);
      zw = bw * viewZoom;
      zh = bh * viewZoom;
      float left = (vw - zw) / 2f + viewPanX;
      float top = (vh - zh) / 2f + viewPanY;
      mediaRect.set(left, top, left + zw, top + zh);
      applyTransform();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      updateBounds();
      if (mediaRect.width() <= 0 || mediaRect.height() <= 0) return;

      // Strictly clip all pen and mosaic strokes to the video's mediaRect
      if (!strokes.isEmpty()) {
        if (hasMosaicStroke()) {
          refreshMosaicSample(false);
          if (cachedMosaic != null && !cachedMosaic.isRecycled()) {
            BitmapShader shader =
                new BitmapShader(cachedMosaic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            shaderMatrix.reset();
            shaderMatrix.postScale(
                mediaRect.width() / Math.max(1f, cachedMosaic.getWidth()),
                mediaRect.height() / Math.max(1f, cachedMosaic.getHeight()));
            shaderMatrix.postTranslate(mediaRect.left, mediaRect.top);
            shader.setLocalMatrix(shaderMatrix);
            mosaicPaint.setShader(shader);
          }
        }

        pathMatrix.reset();
        pathMatrix.postScale(mediaRect.width(), mediaRect.height());
        pathMatrix.postTranslate(mediaRect.left, mediaRect.top);
        float minEdge = Math.min(mediaRect.width(), mediaRect.height());

        canvas.save();
        canvas.clipRect(mediaRect);
        for (Stroke st : strokes) {
          scratchPath.set(st.normPath);
          scratchPath.transform(pathMatrix);
          float pxWidth = Math.max(1f, st.normWidth * minEdge);
          if (st.mosaic && cachedMosaic != null && !cachedMosaic.isRecycled()) {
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
        float cl = mediaRect.left + cropNorm.left * mediaRect.width();
        float ct = mediaRect.top + cropNorm.top * mediaRect.height();
        float cr = mediaRect.left + cropNorm.right * mediaRect.width();
        float cb = mediaRect.top + cropNorm.bottom * mediaRect.height();
        float r = m.dp(14);

        canvas.save();
        canvas.clipRect(mediaRect);
        canvas.drawRect(mediaRect.left, mediaRect.top, mediaRect.right, ct, dimPaint);
        canvas.drawRect(mediaRect.left, cb, mediaRect.right, mediaRect.bottom, dimPaint);
        canvas.drawRect(mediaRect.left, ct, cl, cb, dimPaint);
        canvas.drawRect(cr, ct, mediaRect.right, cb, dimPaint);
        canvas.restore();

        if (dragMode >= 0 || pinching) {
          float gw = (cr - cl) / 3f, gh = (cb - ct) / 3f;
          canvas.drawLine(cl + gw, ct, cl + gw, cb, gridPaint);
          canvas.drawLine(cl + gw * 2, ct, cl + gw * 2, cb, gridPaint);
          canvas.drawLine(cl, ct + gh, cr, ct + gh, gridPaint);
          canvas.drawLine(cl, ct + gh * 2, cr, ct + gh * 2, gridPaint);
        }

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

    private float fingerSpan(MotionEvent e) {
      return (float) Math.hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      updateBounds();
      if (mediaRect.width() <= 0 || mediaRect.height() <= 0) return false;
      int action = e.getActionMasked();

      // Two-finger pinch-to-zoom & pan while cropping or drawing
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
          updateBounds();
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

      if (tab == 4) {
        if (drawEnabled) {
          if (action == MotionEvent.ACTION_DOWN) {
            // Strictly reject strokes outside the video frame
            if (!mediaRect.contains(e.getX(), e.getY())) return false;
            getParent().requestDisallowInterceptTouchEvent(true);
            if (mosaicMode) refreshMosaicSample(true);
            float nx = (e.getX() - mediaRect.left) / mediaRect.width();
            float ny = (e.getY() - mediaRect.top) / mediaRect.height();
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
            float cx = Math.max(mediaRect.left, Math.min(mediaRect.right, e.getX()));
            float cy = Math.max(mediaRect.top, Math.min(mediaRect.bottom, e.getY()));
            float nx = (cx - mediaRect.left) / mediaRect.width();
            float ny = (cy - mediaRect.top) / mediaRect.height();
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
            updateBounds();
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
        float x = Math.max(mediaRect.left, Math.min(mediaRect.right, e.getX()));
        float y = Math.max(mediaRect.top, Math.min(mediaRect.bottom, e.getY()));
        float nx = (x - mediaRect.left) / mediaRect.width();
        float ny = (y - mediaRect.top) / mediaRect.height();
        if (action == MotionEvent.ACTION_DOWN) {
          float cl = mediaRect.left + cropNorm.left * mediaRect.width();
          float ct = mediaRect.top + cropNorm.top * mediaRect.height();
          float cr = mediaRect.left + cropNorm.right * mediaRect.width();
          float cb = mediaRect.top + cropNorm.bottom * mediaRect.height();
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
          return dragMode >= 0 || e.getPointerCount() > 1;
        }
        if (action == MotionEvent.ACTION_MOVE && dragMode >= 0) {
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
          } else if (dragMode == 3) {
            cropNorm.right = Math.max(cropNorm.left + min, nx);
            cropNorm.bottom = Math.max(cropNorm.top + min, ny);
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
          return true;
        }
      }
      return false;
    }
  }
}
