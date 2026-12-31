package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.Intent;
import android.graphics.*;
import android.media.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

final class Movie {
  final MediaStage s;
  final Main m;
  final PipVideo video;
  final SeekBar timeline;
  final TextView time, end, speed, captions;
  final LinearLayout transport;
  ImageView mute, repeat;
  float lastVolume = 1;
  final ImageView play;
  final Runnable hide;
  MediaPlayer player;
  int duration, track = -1;
  boolean scrubbing, dead;
  float volume = 1, rate = 1;
  final List<Integer> tracks = new ArrayList<>();

  int savedPosition;
  boolean savedPlaying;

  // VideoView may already have lost its surface by onSaveInstanceState.
  void capturePlayback() {
    if (player == null) return; // Keep the previous snapshot across rapid rotations.
    savedPlaying = video.isPlaying();
    if (pendingSeek >= 0) savedPosition = pendingSeek;
    else if (scrubbing || seekingUntil > android.os.SystemClock.uptimeMillis())
      savedPosition = timeline.getProgress();
    else savedPosition = Math.max(0, video.getCurrentPosition());
  }

  Movie(MediaStage stage) {
    s = stage;
    m = s.m;
    savedPosition = m.resumeAt;
    rate = m.resumeRate;
    savedPlaying = m.autoplay;
    MusicService audio = MusicService.current;
    if (audio != null) {
      if (audio.hasVideo() && s.file.equals(audio.song.file)) {
        savedPosition = audio.videoPosition();
        rate = audio.rate;
        savedPlaying = audio.playing || audio.want || audio.resume;
        // Release the old decoder and media session before opening this file again.
        audio.end();
      } else audio.pause();
    }
    video = new PipVideo(m);
    video.onBackgroundAudio = this::playAsBackgroundAudio;
    video.onNextVideo = this::playNextVideo;
    video.hasNextVideo = findAdjacentVideo(1) != null;
    s.root.addView(video, 0, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
    hide =
        () -> {
          if (!dead && video.isPlaying() && !scrubbing && s.visible) s.controls(false);
        };
    LinearLayout clock = m.add(s.bottom, m.row());
    clock.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    captions = chip(clock, "CC", this::captions);
    captions.setVisibility(View.GONE);
    repeat =
        control(
            clock,
            ic_repeat,
            "Repeat",
            () -> {
              if (player == null) return;
              boolean enabled = !player.isLooping();
              setRepeat(enabled);
              m.prefs.edit().putBoolean("videoRepeat", enabled).apply();
              s.notifyUser(enabled ? "Repeat on" : "Repeat off");
              scheduleHide();
            });
    mute =
        control(
            clock,
            ic_sound,
            "Mute",
            () -> {
              if (player == null) return;
              if (volume > 0) {
                lastVolume = volume;
                volume = 0;
              } else volume = lastVolume;
              player.setVolume(volume, volume);
              soundIcon();
              scheduleHide();
            });
    speed = chip(clock, rate + "×", this::speed);
    control(clock, ic_headphones, "Play as background audio", this::playAsBackgroundAudio);
    if (video.supported)
      chip(
          clock,
          "PiP",
          () -> {
            if (!video.enter()) s.notifyUser("Picture-in-picture unavailable");
          });
    LinearLayout track = m.add(s.bottom, m.row());
    m.pad(track, 3, 0);
    time = chip(track, "00:00", () -> seek(0));
    timeline =
        m.put(
            track,
            new SeekBar(m) {
              final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

              @Override
              protected synchronized void onDraw(Canvas c) {
                float left = getPaddingLeft(),
                    right = getWidth() - getPaddingRight(),
                    cy = getHeight() / 2f;
                float fraction = getProgress() / (float) Math.max(1, getMax());
                if (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) {
                  c.translate(getWidth(), 0);
                  c.scale(-1, 1);
                }
                float x = left + (right - left) * fraction, r = m.dp(8), gap = m.dp(5);
                paint.setColor(s.tone(0xff3d475c, 0xff303030));
                if (right > x + gap) c.drawRoundRect(x + gap, cy - r, right, cy + r, r, r, paint);
                paint.setColor(s.tone(0xffabc7ff, 0xffdedede));
                if (x > left + gap) c.drawRoundRect(left, cy - r, x - gap, cy + r, r, r, paint);
                c.drawRoundRect(
                    x - m.dp(2.5f), cy - r - 3, x + m.dp(2.5f), cy + r + 3, 6, 6, paint);
                if (fraction < .91f) c.drawCircle(right - r, cy, m.dp(1.6f), paint);
              }
            },
            0,
            42,
            1);
    end = chip(track, "00:00", () -> s.controls(false));
    time.setContentDescription("Restart");
    end.setContentDescription("Immersive playback");
    timeline.setContentDescription("Seek");
    timeline.setThumb(null);
    timeline.setBackground(null);
    m.pad(timeline, 7, 0);
    timeline.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar b) {
            scrubbing = true;
            s.root.removeCallbacks(commitSeek);
            pendingSeek = -1;
            s.root.removeCallbacks(hide);
          }

          public void onProgressChanged(SeekBar b, int value, boolean user) {
            if (user) {
              clock(value);
              if (scrubbing) s.notifyUser(stamp(value));
            }
          }

          public void onStopTrackingTouch(SeekBar b) {
            scrubbing = false;
            scrubTo(b.getProgress());
            scheduleHide();
          }
        });
    s.actions();
    transport = m.row();
    transport.setGravity(Gravity.CENTER);
    s.root.addView(transport, 1, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));
    control(transport, ic_fast, "Back 10 seconds", () -> jump(-10000)).setRotation(180);
    m.gap(transport, 42);
    play = control(transport, ic_play_arrow, "Play", this::toggle);
    m.gap(transport, 42);
    control(transport, ic_fast, "Forward 10 seconds", () -> jump(10000));
    gestures();
    video.setOnErrorListener(
        (p, a, b) -> {
          if (!dead) s.failed(s.file);
          return true;
        });
    video.setOnCompletionListener(
        p -> {
          if (dead) return;
          video.refresh();
          if (!m.isInPictureInPictureMode() && s.info.getVisibility() != View.VISIBLE)
            s.controls(true);
          sync();
        });
    video.setOnPreparedListener(
        p -> {
          if (dead) return;
          player = p;
          video.hasNextVideo = findAdjacentVideo(1) != null;
          video.preparedFromFile(s.file, p.getVideoWidth(), p.getVideoHeight());
          p.setOnVideoSizeChangedListener(
              (mp, vw, vh) -> {
                if (!dead && player == mp && vw > 0 && vh > 0) {
                  video.preparedFromFile(s.file, vw, vh);
                }
              });
          setRepeat(m.prefs.getBoolean("videoRepeat", false));
          p.setOnSeekCompleteListener(
              mp -> {
                if (!dead && player == mp) {
                  seekingUntil = 0;
                  sync();
                }
              });
          duration = video.getDuration();
          timeline.setMax(Math.max(1, duration));
          String dims = p.getVideoWidth() + " × " + p.getVideoHeight();
          s.update(
              s.file,
              dims + "   ·   " + m.size(s.file.length()),
              Disk.ext(s.file).toUpperCase(Locale.ROOT)
                  + "  ·  "
                  + dims
                  + "  ·  "
                  + stamp(duration));
          MediaPlayer.TrackInfo[] info = p.getTrackInfo();
          for (int i = 0; i < info.length; i++)
            if (info[i].getTrackType() == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_SUBTITLE
                || info[i].getTrackType() == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT)
              tracks.add(i);
          if (!tracks.isEmpty()) captions.setVisibility(View.VISIBLE);
          if (savedPosition > 0 || !savedPlaying) seek(Math.max(1, savedPosition), false);
          if (savedPlaying && s.isShowing() && !m.paused) video.start();
          if (rate != 1f) {
            float requested = rate;
            rate = 1f;
            applySpeed(requested);
          }
          scheduleHide();
          tick.run();
        });
    video.setVideoPath(s.file.getPath());
    video.setOnInfoListener(
        (mp, what, extra) -> {
          if (!dead && what == MediaPlayer.MEDIA_INFO_BUFFERING_START) s.notifyUser("Buffering…");
          return false;
        });
  }

  void setRepeat(boolean enabled) {
    player.setLooping(enabled);
    repeat.setSelected(enabled);
    repeat.setStateDescription(enabled ? "On" : "Off");
    repeat.setBackground(
        m.shape(s.oled && enabled ? 0xff595959 : s.tone(0xff3d475c, 0xff303030), 26));
    repeat.setColorFilter(
        enabled ? s.tone(0xffa8c7ff, 0xffffffff) : s.tone(0xffdce5fa, 0xffe5e5e5));
  }

  void soundIcon() {
    mute.setImageResource(volume > 0 ? ic_sound : ic_silent);
    mute.setContentDescription(volume > 0 ? "Mute" : "Unmute");
    mute.setTooltipText(mute.getContentDescription());
  }

  void rotate() {
    m.setRequestedOrientation(
        m.getResources().getConfiguration().orientation == 2
            ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
  }

  ImageView control(LinearLayout row, int id, String label, Runnable run) {
    ImageView v = s.icon(row, id, label, run);
    v.setColorFilter(s.tone(0xffdce5fa, 0xffe5e5e5));
    v.setBackground(m.shape(s.tone(0xff3d475c, 0xff303030), 26));
    if (row != transport) {
      v.getLayoutParams().width = m.dp(36);
      v.getLayoutParams().height = m.dp(36);
      m.pad(v, 7, 7);
      m.gap(row, 7);
    }
    return v;
  }

  TextView chip(LinearLayout parent, String label, Runnable r) {
    TextView v = m.put(parent, m.one(label, 12, s.tone(0xffe1e7f6, 0xffeeeeee), true), 54, 35, 0);
    v.setGravity(Gravity.CENTER);
    m.touch(v, s.tone(0xff3d475c, 0xff303030), 20, r);
    m.gap(parent, 6);
    return v;
  }

  void gestures() {
    GestureDetector g =
        new GestureDetector(
            m,
            new GestureDetector.SimpleOnGestureListener() {
              int axis, position;
              float start;

              public boolean onDown(MotionEvent e) {
                axis = 0;
                position = video.getCurrentPosition();
                return true;
              }

              public boolean onSingleTapConfirmed(MotionEvent e) {
                if (!dead && s.menu == null) s.toggle();
                return true;
              }

              public boolean onDoubleTap(MotionEvent e) {
                if (dead || s.menu != null || !VideoSettings.enabled(m, "videoDouble"))
                  return false;
                jump(VideoSettings.skip(m, e.getX() < s.root.getWidth() / 2));
                return true;
              }

              public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (dead || a == null || player == null || !m.navx.pref("videoGestures", true))
                  return false;
                float tx = b.getX() - a.getX(), ty = a.getY() - b.getY();
                WindowManager.LayoutParams lp = s.getWindow().getAttributes();
                if (axis == 0) {
                  axis =
                      Math.abs(tx) > Math.abs(ty)
                          ? 1
                          : VideoSettings.brightness(m, a.getX() < s.root.getWidth() / 2) ? 2 : 3;
                  start =
                      axis == 2 ? (lp.screenBrightness < 0 ? .5f : lp.screenBrightness) : volume;
                }
                if (!VideoSettings.enabled(
                    m, axis == 1 ? "videoSeek" : axis == 2 ? "videoLight" : "videoVolume"))
                  return false;
                float level = Math.max(0, Math.min(1, start + ty * 1.45f / s.root.getHeight()));
                if (axis == 1) {
                  scrubbing = true;
                  timeline.setProgress(
                      position
                          + (int)
                              (tx
                                  / s.root.getWidth()
                                  * Math.min(1000 * m.prefs.getInt("videoRange", 120), duration)));
                  s.notifyUser(stamp(timeline.getProgress()));
                } else {
                  if (axis == 2) {
                    lp.screenBrightness = Math.max(.02f, level);
                    s.getWindow().setAttributes(lp);
                  } else {
                    volume = level;
                    player.setVolume(level, level);
                    soundIcon();
                  }
                  s.notifyUser(
                      (axis == 2 ? "Brightness  " : "Volume  ") + Math.round(level * 100) + "%");
                }
                return true;
              }
            });
    View touch = new View(m);
    s.root.addView(touch, 1, new FrameLayout.LayoutParams(MATCH, MATCH));
    touch.setOnTouchListener(
        (v, e) -> {
          if (s.info.getVisibility() == View.VISIBLE) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) s.back();
            return true;
          }
          g.onTouchEvent(e);
          if (e.getActionMasked() == MotionEvent.ACTION_UP
              || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            if (scrubbing && e.getActionMasked() == MotionEvent.ACTION_UP)
              scrubTo(timeline.getProgress());
            scrubbing = false;
            scheduleHide();
          }
          return true;
        });
  }

  void captions() {
    if (player == null) return;
    try {
      if (track >= 0) player.deselectTrack(tracks.get(track));
      track = track + 1 == tracks.size() ? -1 : track + 1;
      if (track >= 0) player.selectTrack(tracks.get(track));
      captions.setText(track < 0 ? "CC" : "CC " + (track + 1));
      s.notifyUser(
          track < 0 ? "Captions off" : player.getTrackInfo()[tracks.get(track)].getLanguage());
    } catch (RuntimeException e) {
      track = -1;
      s.notifyUser("Captions unavailable");
    }
  }

  void speed() {
    if (player == null) return;
    applySpeed(rate == 2 ? .5f : rate + .25f);
  }

  private void applySpeed(float next) {
    try {
      boolean playing = video.isPlaying();
      player.setPlaybackParams(player.getPlaybackParams().setSpeed(next));
      if (!playing) player.pause();
      rate = next;
      speed.setText((rate == 1 ? "1" : rate == 2 ? "2" : Float.toString(rate)) + "×");
      scheduleHide();
    } catch (RuntimeException e) {
      speed.setText(rate + "×");
      s.notifyUser("Speed unavailable");
    }
  }

  void toggle() {
    if (player == null) return;
    if (video.isPlaying()) video.pause();
    else video.start();
    sync();
    scheduleHide();
  }

  void jump(int by) {
    if (player == null) return;
    scrubTo(
        (pendingSeek >= 0 || seekingUntil > android.os.SystemClock.uptimeMillis()
                ? timeline.getProgress()
                : video.getCurrentPosition())
            + by);
    s.notifyUser((by > 0 ? "+" : "−") + Math.abs(by / 1000) + " s");
    scheduleHide();
  }

  long seekingUntil;
  int pendingSeek = -1;
  final Runnable commitSeek =
      () -> {
        int target = pendingSeek;
        pendingSeek = -1;
        if (!dead && target >= 0) seek(target);
      };

  // Keep feedback immediate, but avoid queueing obsolete decoder seeks during rapid skips.
  void scrubTo(int ms) {
    if (dead || player == null) return;
    pendingSeek = Math.max(0, Math.min(duration, ms));
    timeline.setProgress(pendingSeek);
    clock(pendingSeek);
    s.root.removeCallbacks(commitSeek);
    s.root.postDelayed(commitSeek, 65);
  }

  void seek(int ms) {
    seek(ms, m.navx.pref("videoFast", true));
  }

  private void seek(int ms, boolean fast) {
    if (!dead && player != null) {
      s.root.removeCallbacks(commitSeek);
      pendingSeek = -1;
      int to = Math.max(0, Math.min(duration, ms));
      boolean sync = fast && Math.abs(video.getCurrentPosition() - to) > 3000;
      try {
        player.seekTo(to, sync ? MediaPlayer.SEEK_CLOSEST_SYNC : MediaPlayer.SEEK_CLOSEST);
      } catch (IllegalStateException stopped) {
        // The playback surface may have gone away during the scrub delay.
        seekingUntil = 0;
        return;
      }
      seekingUntil = android.os.SystemClock.uptimeMillis() + 750;
      timeline.setProgress(to);
      clock(to);
    }
  }

  String stamp(int ms) {
    return android.text.format.DateUtils.formatElapsedTime(Math.max(0, ms) / 1000);
  }

  void clock(int t) {
    time.setText(stamp(t));
    end.setText(stamp(duration));
  }

  void sync() {
    boolean running = video.isPlaying();
    if (play.isActivated() != running) {
      play.setActivated(running);
      play.setImageResource(running ? ic_pause : ic_play_arrow);
      play.setContentDescription(running ? "Pause" : "Play");
      play.setTooltipText(play.getContentDescription());
    }
    if (!scrubbing && pendingSeek < 0 && android.os.SystemClock.uptimeMillis() >= seekingUntil) {
      int t = video.getCurrentPosition();
      timeline.setProgress(t);
      clock(t);
    }
  }

  final Runnable tick =
      new Runnable() {
        public void run() {
          if (dead) return;
          if (s.visible) sync();
          s.root.postDelayed(this, s.visible ? 100 : 500);
        }
      };

  void scheduleHide() {
    s.root.removeCallbacks(hide);
    int delay = m.prefs.getInt("videoHide", 3500);
    if (!dead && s.visible && s.menu == null && delay > 0) s.root.postDelayed(hide, delay);
  }

  private List<File> collectVideoQueue() {
    List<File> ordered = new ArrayList<>();
    if (m.listView != null) {
      for (int i = 0; i < m.listView.getCount(); i++) {
        Object item = m.listView.getItemAtPosition(i);
        if (item instanceof File) {
          File f = (File) item;
          if (f.isFile() && Disk.fileKind(f) == 1) ordered.add(f);
        }
      }
      if (ordered.contains(s.file)) return ordered;
      ordered.clear();
    }
    File parent = s.file == null ? null : s.file.getParentFile();
    if (parent != null) {
      try {
        for (File f : Disk.list(parent)) {
          if ((m.hidden || !f.isHidden()) && f.isFile() && Disk.fileKind(f) == 1) {
            ordered.add(f);
          }
        }
        ordered.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
      } catch (Exception ignored) {
      }
    }
    return ordered;
  }

  private File findAdjacentVideo(int step) {
    List<File> queue = collectVideoQueue();
    if (queue.size() <= 1) return null;
    int idx = queue.indexOf(s.file);
    if (idx < 0) return null;
    int nextIdx = (idx + step + queue.size()) % queue.size();
    return queue.get(nextIdx);
  }

  void playNextVideo() {
    if (dead) return;
    File next = findAdjacentVideo(1);
    if (next == null || next.equals(s.file)) return;
    s.file = next;
    s.title.setText(next.getName());
    s.updateHeart();
    savedPosition = 0;
    savedPlaying = true;
    pendingSeek = -1;
    seekingUntil = 0;
    tracks.clear();
    track = -1;
    captions.setVisibility(View.GONE);
    player = null;
    video.hasNextVideo = findAdjacentVideo(1) != null;
    video.setVideoPath(next.getPath());
    video.start();
    if (!m.isInPictureInPictureMode()) {
      s.notifyUser(next.getName());
    }
  }

  void playAsBackgroundAudio() {
    if (dead || s.file == null) return;
    boolean wasInPip = m.isInPictureInPictureMode();
    capturePlayback();
    int pos = savedPosition;
    File target = s.file;
    try {
      Intent playIntent =
          new Intent(m, MusicService.class)
              .putExtra("path", target.getPath())
              .putExtra("startAt", pos)
              .putExtra("videoRate", rate);
      m.startForegroundService(playIntent);
      m.close();
      if (wasInPip) {
        m.moveTaskToBack(true);
      } else {
        m.toast("Playing audio in background");
      }
    } catch (RuntimeException e) {
      m.toast("Couldn’t start background audio");
    }
  }

  void release() {
    dead = true;
    s.root.removeCallbacks(tick);
    s.root.removeCallbacks(commitSeek);
    s.root.removeCallbacks(hide);
    // A delete can dismiss the viewer before playback has finished preparing.
    video.setOnPreparedListener(null);
    video.setOnCompletionListener(null);
    video.setOnInfoListener(null);
    video.clearPip();
    video.suspend();
    player = null;
    if (!m.isChangingConfigurations() && !m.isFinishing())
      m.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
  }
}
