package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.media.*;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

/**
 * Zero-dependency lossless Video Editor using Android's native MediaExtractor + MediaMuxer.
 * Supports trim (start/end), mute audio, and orientation rotation, saving to a new copy.
 */
final class VideoEditor {
  final Main m;
  final File file;
  Dialog owner;
  VideoView video;
  int durationMs, startMs, endMs, rotateDeg;
  boolean muteAudio;
  final Handler ui = new Handler(Looper.getMainLooper());
  TextView timeLabel, rangeLabel;
  ImageView playBtn;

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
    root.setBackgroundColor(Color.BLACK);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          Insets a =
              insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          v.setPadding(a.left, a.top, a.right, a.bottom);
          return insets;
        });

    LinearLayout top = m.add(root, m.row());
    m.pad(top, 10, 8);
    ImageView close = m.button(top, ic_close, "Close video editor", owner::cancel);
    close.setColorFilter(Color.WHITE);
    m.put(top, m.one(file.getName(), 16, Color.WHITE, true), 0, WRAP, 1);
    LinearLayout saveBtn = m.pill(ic_check, "Save", m.accent, m.onAccent, this::save);
    m.put(top, saveBtn, WRAP, WRAP, 0);

    FrameLayout stage = m.put(root, new FrameLayout(m), MATCH, 0, 1);
    video = new VideoView(m);
    stage.addView(video, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
    video.setVideoPath(file.getPath());

    LinearLayout tray = m.add(root, m.col());
    tray.setBackgroundColor(0xff141218);
    m.pad(tray, 16, 12);

    LinearLayout transport = m.add(tray, m.row());
    transport.setGravity(Gravity.CENTER_VERTICAL);
    playBtn = m.button(transport, ic_play_arrow, "Play", () -> {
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
    });
    playBtn.setColorFilter(Color.WHITE);
    m.gap(transport, 8);
    timeLabel = m.put(transport, m.one("0:00", 13, Color.WHITE, true), 0, WRAP, 1);
    rangeLabel = m.put(transport, m.one("0:00 – 0:00", 12, 0xffaaa4b4, false), WRAP, WRAP, 0);

    m.gap(tray, 10);
    m.add(tray, m.one("Start trim", 12, 0xffd0cbd9, true));
    SeekBar startSeek = m.add(tray, new SeekBar(m));
    m.gap(tray, 6);
    m.add(tray, m.one("End trim", 12, 0xffd0cbd9, true));
    SeekBar endSeek = m.add(tray, new SeekBar(m));

    m.gap(tray, 12);
    LinearLayout toggles = m.add(tray, m.row());
    LinearLayout muteChip =
        m.pill(ic_silent, "Mute audio", 0xff26232d, Color.WHITE, () -> {});
    muteChip.setOnClickListener(
        v -> {
          muteAudio = !muteAudio;
          muteChip.setBackground(m.shape(muteAudio ? m.accent : 0xff26232d, 22));
          ((TextView) muteChip.getChildAt(muteChip.getChildCount() - 1))
              .setTextColor(muteAudio ? m.onAccent : Color.WHITE);
          ((ImageView) muteChip.getChildAt(0))
              .setColorFilter(muteAudio ? m.onAccent : Color.WHITE);
        });
    m.put(toggles, muteChip, 0, 42, 1);
    m.gap(toggles, 8);
    LinearLayout rotateChip =
        m.pill(ic_rotate_right, "Rotate: 0°", 0xff26232d, Color.WHITE, () -> {});
    rotateChip.setOnClickListener(
        v -> {
          rotateDeg = (rotateDeg + 90) % 360;
          ((TextView) rotateChip.getChildAt(rotateChip.getChildCount() - 1))
              .setText("Rotate: " + rotateDeg + "°");
          video.setRotation(rotateDeg);
        });
    m.put(toggles, rotateChip, 0, 42, 1);

    Runnable tick =
        new Runnable() {
          public void run() {
            if (owner == null || !owner.isShowing()) return;
            int pos = video.getCurrentPosition();
            if (video.isPlaying() && endMs > 0 && pos >= endMs) {
              video.pause();
              video.seekTo(startMs);
              playBtn.setImageResource(ic_play_arrow);
            }
            timeLabel.setText(DateUtils.formatElapsedTime(pos / 1000));
            ui.postDelayed(this, 120);
          }
        };

    video.setOnPreparedListener(
        mp -> {
          durationMs = Math.max(1000, mp.getDuration());
          startMs = 0;
          endMs = durationMs;
          startSeek.setMax(durationMs);
          endSeek.setMax(durationMs);
          startSeek.setProgress(0);
          endSeek.setProgress(durationMs);
          updateRangeLabel();
          ui.post(tick);
        });

    startSeek.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int p, boolean user) {
            if (!user) return;
            startMs = Math.min(p, Math.max(0, endMs - 500));
            if (p != startMs) s.setProgress(startMs);
            video.seekTo(startMs);
            updateRangeLabel();
          }

          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}
        });

    endSeek.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int p, boolean user) {
            if (!user) return;
            endMs = Math.max(p, Math.min(durationMs, startMs + 500));
            if (p != endMs) s.setProgress(endMs);
            video.seekTo(endMs);
            updateRangeLabel();
          }

          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}
        });

    Window w = owner.getWindow();
    w.setDecorFitsSystemWindows(false);
    w.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
    w.setLayout(MATCH, MATCH);
    owner.setContentView(root);
    owner.setOnDismissListener(
        d -> {
          ui.removeCallbacksAndMessages(null);
          try {
            video.stopPlayback();
          } catch (Exception ignored) {
          }
        });
    owner.show();
    Motion.enter(root, 0, m.dp(18));
  }

  private void updateRangeLabel() {
    rangeLabel.setText(
        DateUtils.formatElapsedTime(startMs / 1000)
            + " – "
            + DateUtils.formatElapsedTime(endMs / 1000));
  }

  private void save() {
    if (owner != null) owner.dismiss();
    final long startUs = startMs * 1000L;
    final long endUs = endMs * 1000L;
    final boolean dropAudio = muteAudio;
    final int rot = rotateDeg;
    final File folder = file.getParentFile();

    m.transfer(
        "Exporting video",
        () -> {
          String baseName = file.getName();
          int dot = baseName.lastIndexOf('.');
          if (dot > 0) baseName = baseName.substring(0, dot);
          File dest = Disk.unique(folder, baseName + " edited.mp4");

          MediaExtractor extractor = new MediaExtractor();
          MediaMuxer muxer = null;
          boolean ok = false;
          try {
            extractor.setDataSource(file.getPath());
            muxer = new MediaMuxer(dest.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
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
            if (!ok && dest.exists()) dest.delete();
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
}
