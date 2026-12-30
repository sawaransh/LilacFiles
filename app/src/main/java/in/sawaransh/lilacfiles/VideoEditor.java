package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

/**
 * Zero-dependency Video Editor styled with a dark Material 3 Expressive UI:
 * - Top bar: close circle on left, "Save Copy" pill + dropdown menu on right
 * - Stage: VideoView with rounded white crop frame & optional freehand draw overlay
 * - Transport bar: play/pause circle, M3 thick scrub slider, mute circle, speed pill
 * - Bottom tabs: Crop / Trim / Video / Draw / Adjust / Filters / More
 * - Exports trim, mute, and rotation losslessly via MediaExtractor + MediaMuxer.
 */
final class VideoEditor {
  private static final int BG = 0xff090a0e;
  private static final int PANEL_BG = 0xff0d0f14;
  private static final int BTN_DARK = 0xff23262f;
  private static final int DIALOG_BG = 0xff1e222b;
  private static final int PILL_ACCENT = 0xffb3c5ff;
  private static final int ON_ACCENT = 0xff162756;
  private static final int TEXT_PRI = 0xfff0f2f8;
  private static final int TEXT_MUTED = 0xff9aa0ae;
  private static final int TRACK_BG = 0xff2a2e38;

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
  VideoView video;
  MediaPlayer activePlayer;
  OverlayCanvas overlayView;
  LinearLayout tray;
  FrameLayout sliderHost;
  LinearLayout subToolHost;
  final TextView[] tabViews = new TextView[MODE_TABS.length];
  ImageView playBtn, muteBtn;
  TextView speedPill;
  M3Slider scrubSlider;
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

    circleButton(top, ic_close, "Close video editor", BTN_DARK, TEXT_PRI, 44, owner::cancel);
    m.put(top, new Space(m), 0, 1, 1);

    TextView saveCopy = m.one("Save Copy", 14, ON_ACCENT, true);
    saveCopy.setGravity(Gravity.CENTER);
    m.pad(saveCopy, 20, 0);
    saveCopy.setBackground(m.shape(PILL_ACCENT, 22));
    saveCopy.setOnClickListener(v -> save(false));
    m.put(top, saveCopy, WRAP, 44, 0);

    m.gap(top, 6);
    circleButton(
        top,
        ic_arrow_drop_down,
        "Save options",
        PILL_ACCENT,
        ON_ACCENT,
        44,
        () -> showSaveMenu(saveCopy));

    // Center video stage + crop/draw overlay
    FrameLayout stage = m.put(root, new FrameLayout(m), MATCH, 0, 1);
    video = new VideoView(m);
    stage.addView(video, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
    overlayView = new OverlayCanvas(m);
    stage.addView(overlayView, new FrameLayout.LayoutParams(MATCH, MATCH));
    video.setVideoPath(file.getPath());

    // Bottom tray
    tray = m.add(root, m.col());
    tray.setBackgroundColor(PANEL_BG);
    m.pad(tray, 12, 8);

    // Optional contextual slider (Draw width / Adjust intensity)
    sliderHost = m.add(tray, new FrameLayout(m));
    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(MATCH, WRAP);
    slp.bottomMargin = m.dp(4);
    sliderHost.setLayoutParams(slp);

    // Persistent playback transport row (Play, thick M3 scrub bar, Mute, Speed pill)
    LinearLayout transport = m.add(tray, m.row());
    transport.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(transport, 2, 2);

    playBtn =
        circleButton(
            transport,
            ic_play_arrow,
            "Play",
            BTN_DARK,
            TEXT_PRI,
            40,
            this::togglePlay);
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
            muteAudio ? PILL_ACCENT : BTN_DARK,
            muteAudio ? ON_ACCENT : TEXT_PRI,
            40,
            this::toggleMute);
    m.gap(transport, 6);

    speedPill = m.one(formatSpeed(playbackSpeed), 12, TEXT_PRI, true);
    speedPill.setGravity(Gravity.CENTER);
    m.pad(speedPill, 12, 0);
    speedPill.setBackground(m.shape(BTN_DARK, 20));
    speedPill.setOnClickListener(v -> showSpeedDialog());
    m.put(transport, speedPill, WRAP, 40, 0);

    m.gap(tray, 8);

    // Scrollable primary mode tabs
    HorizontalScrollView tabScroll = m.add(tray, new HorizontalScrollView(m));
    tabScroll.setHorizontalScrollBarEnabled(false);
    tabScroll.setFillViewport(true);
    LinearLayout tabRow = m.row();
    tabRow.setGravity(Gravity.CENTER);
    tabScroll.addView(
        tabRow, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_HORIZONTAL));
    for (int i = 0; i < MODE_TABS.length; i++) {
      final int idx = i;
      TextView tv = m.put(tabRow, m.one(MODE_TABS[i], 14, TEXT_PRI, true), WRAP, 38, 0);
      tv.setGravity(Gravity.CENTER);
      m.pad(tv, 16, 0);
      tv.setOnClickListener(
          v -> {
            if (tab == idx) return;
            tab = idx;
            animateTray();
            updateTabs();
            renderControls();
            overlayView.invalidate();
          });
      tabViews[i] = tv;
      if (i < MODE_TABS.length - 1) m.gap(tabRow, 4);
    }

    m.gap(tray, 10);

    // Contextual sub-tools row
    subToolHost = m.add(tray, m.col());
    subToolHost.setMinimumHeight(m.dp(72));
    subToolHost.setGravity(Gravity.CENTER_VERTICAL);
    m.gap(tray, 6);

    updateTabs();
    renderControls();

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
          if (trimView != null) trimView.invalidate();
          ui.post(tick);
        });

    loadMetadataAndThumbs();

    Window w = owner.getWindow();
    w.setDecorFitsSystemWindows(false);
    w.setBackgroundDrawable(new ColorDrawable(BG));
    w.setLayout(MATCH, MATCH);
    owner.setContentView(root);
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
    Motion.enter(root, 0, m.dp(18));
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
              Bitmap raw =
                  mmr.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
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
    muteBtn.setImageResource(muteAudio ? ic_silent : ic_sound);
    muteBtn.setBackground(m.shape(muteAudio ? PILL_ACCENT : BTN_DARK, 20));
    muteBtn.setColorFilter(muteAudio ? ON_ACCENT : TEXT_PRI);
    applyPlayerSettings();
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
    return (s == Math.floor(s) ? String.format(Locale.ROOT, "%.1fX", s) : String.format(Locale.ROOT, "%.2fX", s));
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
    int p = Math.max(m.dp(8), m.dp(sizeDp) / 4);
    iv.setPadding(p, p, p, p);
    iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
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
        .setMessage("This replaces " + file.getName() + " with the exported video.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Overwrite", (d, w) -> save(true))
        .show();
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
    muteBtn.setImageResource(ic_sound);
    muteBtn.setBackground(m.shape(BTN_DARK, 20));
    muteBtn.setColorFilter(TEXT_PRI);
    applyPlayerSettings();
    animateTray();
    renderControls();
    overlayView.invalidate();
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
    trimView = null;

    if (tab == 0) renderCropTools();
    else if (tab == 1) renderTrimTools();
    else if (tab == 2) renderVideoTools();
    else if (tab == 3) renderDrawTools();
    else if (tab == 4) renderAdjustTools();
    else if (tab == 5) renderFilterTools();
    else renderMoreTools();
  }

  private void renderCropTools() {
    sliderHost.setVisibility(View.GONE);
    LinearLayout row = m.add(subToolHost, m.row());
    row.setGravity(Gravity.CENTER);
    subAction(row, ic_rotate_right, "Rotate", rotateDeg != 0, () -> {
      rotateDeg = (rotateDeg + 90) % 360;
      video.setRotation(rotateDeg);
      renderControls();
      overlayView.invalidate();
    });
    subAction(row, ic_crop_free, "Ratio", ratioIndex != 0, this::showRatioSheet);
    subAction(row, ic_reset_settings, "Reset", false, () -> {
      rotateDeg = 0;
      video.setRotation(0);
      ratioIndex = 0;
      cropNorm.set(0f, 0f, 1f, 1f);
      renderControls();
      overlayView.invalidate();
    });
  }

  private void showRatioSheet() {
    Dialog sheet = new Dialog(m);
    LinearLayout panel = m.col();
    panel.setBackground(m.shape(DIALOG_BG, 26));
    m.pad(panel, 0, 10);

    // Drag handle bar matching video frame 00:00
    View handle = new View(m);
    handle.setBackground(m.shape(0xff6b707d, 3));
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
      m.put(item, m.one(RATIO_LABELS[i], 15, TEXT_PRI, i == ratioIndex), 0, WRAP, 1);
      if (i == ratioIndex) {
        ImageView check = m.put(item, new ImageView(m), 20, 20, 0);
        check.setImageResource(ic_check);
        check.setColorFilter(TEXT_PRI);
      }
      item.setOnClickListener(
          v -> {
            ratioIndex = idx;
            applyRatioPreset(RATIO_VALUES[idx]);
            sheet.dismiss();
            renderControls();
            overlayView.invalidate();
          });
      m.add(list, item);
      if (i < RATIO_LABELS.length - 1) {
        View div = new View(m);
        div.setBackgroundColor(0x1fffffff);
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

  private void renderTrimTools() {
    sliderHost.setVisibility(View.GONE);
    trimView = new TrimTimeline(m);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, m.dp(62));
    lp.leftMargin = m.dp(4);
    lp.rightMargin = m.dp(4);
    subToolHost.addView(trimView, lp);
    TextView range =
        m.one(
            DateUtils.formatElapsedTime(startMs / 1000)
                + " – "
                + DateUtils.formatElapsedTime(endMs / 1000),
            11,
            TEXT_MUTED,
            false);
    range.setGravity(Gravity.CENTER);
    m.gap(subToolHost, 4);
    m.add(subToolHost, range);
  }

  private void renderVideoTools() {
    sliderHost.setVisibility(View.GONE);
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
    TextView heading = m.add(body, m.one("Volume: " + Math.round(draft[0] * 100) + "%", 18, TEXT_PRI, true));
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
        () -> {
          volume = draft[0];
          muteAudio = volume <= 0.01f;
          muteBtn.setImageResource(muteAudio ? ic_silent : ic_sound);
          muteBtn.setBackground(m.shape(muteAudio ? PILL_ACCENT : BTN_DARK, 20));
          muteBtn.setColorFilter(muteAudio ? ON_ACCENT : TEXT_PRI);
          applyPlayerSettings();
          renderControls();
        });
  }

  private void showSpeedDialog() {
    final float[] draft = {playbackSpeed};
    LinearLayout body = m.col();
    TextView heading =
        m.add(body, m.one("Playback Speed: " + formatSpeed(draft[0]), 18, TEXT_PRI, true));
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
        () -> {
          playbackSpeed = draft[0];
          speedPill.setText(formatSpeed(playbackSpeed));
          applyPlayerSettings();
          renderControls();
        });
  }

  private void showFpsDialog() {
    final int[] draft = {targetFps};
    LinearLayout body = m.col();
    TextView heading = m.add(body, m.one("Frame rate: " + draft[0], 18, TEXT_PRI, true));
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
        () -> {
          targetFps = draft[0];
          m.toast("Target FPS set to " + targetFps);
        });
  }

  private void showBitrateDialog() {
    LinearLayout body = m.col();
    m.add(body, m.one("Bitrate", 18, TEXT_PRI, true));
    m.gap(body, 14);
    EditText input = new EditText(m);
    input.setInputType(InputType.TYPE_CLASS_NUMBER);
    input.setText(String.valueOf(targetBitrate));
    input.setTextColor(TEXT_PRI);
    input.setHint("Bits per second");
    input.setHintTextColor(TEXT_MUTED);
    input.setBackground(m.shape(0xff2a2e38, 14));
    m.pad(input, 14, 12);
    body.addView(input, new LinearLayout.LayoutParams(MATCH, WRAP));
    m.gap(body, 6);
    m.add(body, m.one("Bits per second", 11, TEXT_MUTED, false));
    showM3Dialog(
        body,
        false,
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

  private void showM3Dialog(LinearLayout body, boolean showCancel, Runnable onConfirm) {
    Dialog d = new Dialog(m);
    LinearLayout card = m.col();
    card.setBackground(m.shape(DIALOG_BG, 24));
    m.pad(card, 20, 18);
    card.addView(body);
    m.gap(card, 18);
    LinearLayout actions = m.add(card, m.row());
    actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    if (showCancel) {
      TextView cancel = m.one("Cancel", 14, TEXT_PRI, true);
      m.pad(cancel, 16, 10);
      cancel.setOnClickListener(v -> d.dismiss());
      actions.addView(cancel);
      m.gap(actions, 6);
    }
    TextView confirm = m.one("Confirm", 14, ON_ACCENT, true);
    confirm.setGravity(Gravity.CENTER);
    m.pad(confirm, 22, 10);
    confirm.setBackground(m.shape(PILL_ACCENT, 22));
    confirm.setOnClickListener(
        v -> {
          onConfirm.run();
          d.dismiss();
        });
    actions.addView(confirm);
    d.setContentView(card);
    if (d.getWindow() != null) {
      d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      d.getWindow().setLayout(m.dp(320), WRAP);
    }
    d.show();
  }

  private void renderDrawTools() {
    sliderHost.setVisibility(View.VISIBLE);
    M3Slider sizeSlider =
        new M3Slider(m, false, (drawStroke - 3f) / 45f, v -> drawStroke = 3f + v * 45f, null);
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
                overlayView.invalidate();
                renderControls();
              }
            });
    undo.setEnabled(!strokes.isEmpty());
    m.gap(row, 14);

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
              overlayView.invalidate();
              renderControls();
            });
    clear.setEnabled(!strokes.isEmpty());
  }

  private void showColorPicker() {
    LinearLayout panel = m.col();
    panel.setBackground(m.shape(DIALOG_BG, 24));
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
    if (d.getWindow() != null)
      d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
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
              overlayView.invalidate();
            },
            null);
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
            overlayView.invalidate();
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
          overlayView.invalidate();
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

  /** Thick Material 3 Expressive pill slider with vertical bar thumb. */
  private final class M3Slider extends View {
    final boolean centered;
    final java.util.function.Consumer<Float> onChange;
    final Runnable onRelease;
    final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint gapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    float value;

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
      trackPaint.setColor(TRACK_BG);
      activePaint.setColor(PILL_ACCENT);
      gapPaint.setColor(PANEL_BG);
      thumbPaint.setColor(PILL_ACCENT);
    }

    void setValue(float v) {
      value = Math.max(0f, Math.min(1f, v));
      invalidate();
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

  /** Filmstrip trim timeline with draggable left/right trim handles matching the video UI. */
  private final class TrimTimeline extends View {
    final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint dimPaint = new Paint();
    final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint headPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    int dragMode = -1; // 0=start, 1=end

    TrimTimeline(Context c) {
      super(c);
      bgPaint.setColor(0xff1b1e26);
      dimPaint.setColor(0x99000000);
      borderPaint.setStyle(Paint.Style.STROKE);
      borderPaint.setStrokeWidth(m.dp(2.5f));
      borderPaint.setColor(PILL_ACCENT);
      handlePaint.setColor(PILL_ACCENT);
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
              canvas.drawBitmap(b, null, new RectF(innerL + i * tw, 0, innerL + (i + 1) * tw, h), null);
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
      float px = innerL + Math.max(0f, Math.min(1f, pos / (float) Math.max(1, durationMs))) * innerW;
      canvas.drawRoundRect(px - m.dp(1.5f), m.dp(2), px + m.dp(1.5f), h - m.dp(2), m.dp(2), m.dp(2), headPaint);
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
        invalidate();
        return true;
      }
      if (e.getActionMasked() == MotionEvent.ACTION_UP
          || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
        dragMode = -1;
        getParent().requestDisallowInterceptTouchEvent(false);
        renderControls();
        return true;
      }
      return super.onTouchEvent(e);
    }
  }

  /** Renders crop handles, freehand strokes, and preview tint over the VideoView. */
  private final class OverlayCanvas extends View {
    final Paint dimPaint = new Paint();
    final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint drawPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    Path activePath;
    int dragMode = -1;

    OverlayCanvas(Context c) {
      super(c);
      dimPaint.setColor(0x88000000);
      boxPaint.setStyle(Paint.Style.STROKE);
      boxPaint.setStrokeWidth(m.dp(2.5f));
      boxPaint.setColor(Color.WHITE);
      handlePaint.setStyle(Paint.Style.STROKE);
      handlePaint.setStrokeCap(Paint.Cap.ROUND);
      handlePaint.setStrokeWidth(m.dp(5));
      handlePaint.setColor(Color.WHITE);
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
          renderControls();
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
