package in.sawaransh.lilacfiles;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.media.MediaMetadataRetriever;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.util.Rational;
import android.widget.VideoView;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Keeps Android's Picture-in-Picture aspect ratio (landscape vs. vertical) and transport
 * controls (Background audio, Play/Pause, Next video) synchronized with live playback.
 */
public final class PipVideo extends VideoView {
  private static final String CMD_AUDIO = "audio";
  private static final String CMD_PLAY = "play";
  private static final String CMD_PAUSE = "pause";
  private static final String CMD_NEXT = "next";

  private final Activity host;
  final boolean supported;
  private Rational ratio;
  private MediaSession session;
  private boolean released;
  boolean hasNextVideo;
  Runnable onBackgroundAudio;
  Runnable onNextVideo;
  private final String id = UUID.randomUUID().toString();
  private static WeakReference<PipVideo> pinnedVideo = new WeakReference<>(null);

  public static final class Transport extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
      PipVideo video = pinnedVideo.get();
      if (video == null
          || !video.id.equals(intent.getAction())
          || !video.host.isInPictureInPictureMode()) return;
      String cmd = intent.getStringExtra("cmd");
      if (CMD_PLAY.equals(cmd)) {
        video.start();
      } else if (CMD_PAUSE.equals(cmd)) {
        video.pause();
      } else if (CMD_AUDIO.equals(cmd)) {
        if (video.onBackgroundAudio != null) video.onBackgroundAudio.run();
      } else if (CMD_NEXT.equals(cmd)) {
        if (video.onNextVideo != null) video.onNextVideo.run();
      }
    }
  }

  private RemoteAction buildAction(
      int requestCode, int iconRes, String title, String cmd, boolean enabled) {
    Intent intent = new Intent(host, Transport.class).setAction(id).putExtra("cmd", cmd);
    PendingIntent pending =
        PendingIntent.getBroadcast(
            host,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    RemoteAction action =
        new RemoteAction(Icon.createWithResource(host, iconRes), title, title, pending);
    action.setEnabled(enabled);
    return action;
  }

  PipVideo(Activity host) {
    super(host);
    this.host = host;
    supported =
        host.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
  }

  void preparedFromFile(File file, int mpWidth, int mpHeight) {
    int[] dims = resolveDisplayDimensions(file, null, mpWidth, mpHeight);
    prepared(dims[0], dims[1]);
  }

  void preparedFromUri( Uri uri, int mpWidth, int mpHeight) {
    int[] dims = resolveDisplayDimensions(null, uri, mpWidth, mpHeight);
    prepared(dims[0], dims[1]);
  }

  private int[] resolveDisplayDimensions(File file, Uri uri, int fallbackW, int fallbackH) {
    try (MediaMetadataRetriever retriever = new MediaMetadataRetriever()) {
      if (file != null) retriever.setDataSource(file.getPath());
      else if (uri != null) retriever.setDataSource(host, uri);
      else return new int[] {fallbackW, fallbackH};

      String wStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
      String hStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
      String rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
      if (wStr != null && hStr != null) {
        int w = Integer.parseInt(wStr.trim());
        int h = Integer.parseInt(hStr.trim());
        if ("90".equals(rot) || "270".equals(rot)) {
          int tmp = w;
          w = h;
          h = tmp;
        }
        if (w > 0 && h > 0) return new int[] {w, h};
      }
    } catch (Exception ignored) {
    }
    return new int[] {fallbackW, fallbackH};
  }

  void prepared(int width, int height) {
    if (width <= 0 || height <= 0) {
      if (ratio == null) ratio = new Rational(16, 9);
    } else {
      float aspect = (float) width / height;
      // Android PiP permits aspect ratios strictly within [1/2.39, 2.39] (~0.4184 .. 2.39).
      // Values < 1 render a vertical portrait PiP window; values > 1 render a landscape PiP window.
      float clamped = Math.max(0.42f, Math.min(2.38f, aspect));
      ratio = new Rational(Math.round(clamped * 1000f), 1000);
    }
    refresh();
  }

  private PictureInPictureParams params() {
    PictureInPictureParams.Builder b = new PictureInPictureParams.Builder();
    if (ratio != null) b.setAspectRatio(ratio);
    if (!released && ratio != null) {
      List<RemoteAction> actions = new ArrayList<>(3);
      if (onBackgroundAudio != null) {
        actions.add(
            buildAction(10, R.drawable.ic_headphones, "Background audio", CMD_AUDIO, true));
      }
      boolean playing = isPlaying();
      actions.add(
          buildAction(
              playing ? 11 : 12,
              playing ? R.drawable.ic_pause : R.drawable.ic_play_arrow,
              playing ? "Pause" : "Play",
              playing ? CMD_PAUSE : CMD_PLAY,
              true));
      if (onNextVideo != null) {
        actions.add(
            buildAction(13, R.drawable.ic_skip_next, "Next video", CMD_NEXT, hasNextVideo));
      }
      b.setActions(actions);
    } else {
      b.setActions(Collections.emptyList());
    }
    if (Build.VERSION.SDK_INT >= 31) {
      b.setSeamlessResizeEnabled(true);
      b.setAutoEnterEnabled(!released && ratio != null && isPlaying());
    }
    return b.build();
  }

  boolean enter() {
    if (!supported || ratio == null || released || host.isFinishing()) return false;
    try {
      // Clear any manual fullscreen orientation lock so PiP respects the video's true aspect ratio
      host.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
      pinnedVideo = new WeakReference<>(this);
      return host.enterPictureInPictureMode(params());
    } catch (IllegalStateException | IllegalArgumentException unavailable) {
      return false;
    }
  }

  void refresh() {
    if (!supported || released || host.isDestroyed()) return;
    try {
      host.setPictureInPictureParams(params());
    } catch (IllegalStateException | IllegalArgumentException ignored) {
    }
    if (session != null) {
      boolean playing = isPlaying();
      long sessionActions =
          PlaybackState.ACTION_PLAY
              | PlaybackState.ACTION_PAUSE
              | PlaybackState.ACTION_PLAY_PAUSE
              | (hasNextVideo && onNextVideo != null ? PlaybackState.ACTION_SKIP_TO_NEXT : 0L);
      session.setPlaybackState(
          new PlaybackState.Builder()
              .setActions(sessionActions)
              .setState(
                  playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                  getCurrentPosition(),
                  playing ? 1f : 0f)
              .build());
    }
  }

  @Override
  public void start() {
    super.start();
    refresh();
  }

  @Override
  public void pause() {
    super.pause();
    refresh();
  }

  void mode(boolean pinned) {
    if (pinned && !released) {
      pinnedVideo = new WeakReference<>(this);
      if (session == null) {
        session = new MediaSession(host, "Lilac video");
        session.setCallback(
            new MediaSession.Callback() {
              @Override
              public void onPlay() {
                start();
              }

              @Override
              public void onPause() {
                pause();
              }

              @Override
              public void onSkipToNext() {
                if (hasNextVideo && onNextVideo != null) onNextVideo.run();
              }
            });
        session.setActive(true);
      }
      refresh();
    } else if (!pinned && session != null) {
      if (pinnedVideo.get() == this) pinnedVideo.clear();
      session.release();
      session = null;
    }
  }

  void clearPip() {
    released = true;
    mode(false);
    if (supported && !host.isDestroyed()) {
      try {
        host.setPictureInPictureParams(params());
      } catch (IllegalStateException | IllegalArgumentException ignored) {
      }
    }
  }
}
