package in.sawaransh.lilacfiles;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.util.Rational;
import android.widget.VideoView;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.UUID;

/** Keeps Android's automatic PiP eligibility and native transport controls in sync with video. */
public final class PipVideo extends VideoView {
  private final Activity host;
  final boolean supported;
  private Rational ratio;
  private MediaSession session;
  private boolean released;
  private final String id = UUID.randomUUID().toString();
  private static WeakReference<PipVideo> pinnedVideo = new WeakReference<>(null);

  public static final class Transport extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
      PipVideo video = pinnedVideo.get();
      if (video == null
          || !video.id.equals(intent.getAction())
          || !video.host.isInPictureInPictureMode()) return;
      if (intent.getBooleanExtra("play", false)) video.start();
      else video.pause();
    }
  }

  private RemoteAction transport(boolean play) {
    String label = play ? "Play" : "Pause";
    Intent intent = new Intent(host, Transport.class).setAction(id).putExtra("play", play);
    PendingIntent command =
        PendingIntent.getBroadcast(host, play ? 1 : 0, intent, PendingIntent.FLAG_IMMUTABLE);
    return new RemoteAction(
        Icon.createWithResource(host, play ? R.drawable.ic_play_arrow : R.drawable.ic_pause),
        label,
        label,
        command);
  }

  PipVideo(Activity host) {
    super(host);
    this.host = host;
    supported =
        host.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
  }

  void prepared(int width, int height) {
    float aspect = height > 0 && width > 0 ? (float) width / height : 16f / 9;
    ratio = new Rational(Math.round(Math.max(.42f, Math.min(2.38f, aspect)) * 1000), 1000);
    refresh();
  }

  private PictureInPictureParams params() {
    PictureInPictureParams.Builder b = new PictureInPictureParams.Builder();
    if (ratio != null) b.setAspectRatio(ratio);
    b.setActions(
        !released && ratio != null
            ? Collections.singletonList(transport(!isPlaying()))
            : Collections.emptyList());
    return b.setAutoEnterEnabled(!released && ratio != null && isPlaying()).build();
  }

  boolean enter() {
    if (!supported || ratio == null || released || host.isFinishing()) return false;
    try {
      return host.enterPictureInPictureMode(params());
    } catch (IllegalStateException unavailable) {
      return false;
    }
  }

  void refresh() {
    if (!supported || released) return;
    host.setPictureInPictureParams(params());
    if (session != null) {
      boolean playing = isPlaying();
      session.setPlaybackState(
          new PlaybackState.Builder()
              .setActions(
                  PlaybackState.ACTION_PLAY
                      | PlaybackState.ACTION_PAUSE
                      | PlaybackState.ACTION_PLAY_PAUSE)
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
    if (pinned && session == null && !released) {
      pinnedVideo = new WeakReference<>(this);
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
          });
      session.setActive(true);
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
    if (supported && !host.isDestroyed()) host.setPictureInPictureParams(params());
  }
}
