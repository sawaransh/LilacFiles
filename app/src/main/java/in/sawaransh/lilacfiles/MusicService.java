package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.*;
import android.media.session.*;
import android.os.*;
import android.widget.Toast;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class MusicService extends Service {
  static MusicService current;
  static final Set<Runnable> listeners = new HashSet<>();
  static final String SHOW = "in.sawaransh.lilacfiles.SHOW_PLAYER";
  static final int NOTICE = 171;
  final Handler ui = new Handler(Looper.getMainLooper());
  final ExecutorService local = Executors.newSingleThreadExecutor(),
      web = Executors.newFixedThreadPool(2);
  Future<?> reading, words, art;
  MediaPlayer player;
  MediaSession session;
  AudioManager audio;
  AudioFocusRequest focus;
  AudioAttributes attributes;
  Song song;
  List<File> queue = Collections.emptyList();
  int duration, repeat, pendingStartAt;
  float rate = 1f;
  private int pendingSeek = -1;
  boolean ready, playing, resume, want, closing;
  final Runnable timeout = this::end;
  final BroadcastReceiver unplug =
      new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
          pause();
        }
      };

  public IBinder onBind(Intent i) {
    return null;
  }

  public void onCreate() {
    super.onCreate();
    repeat = getSharedPreferences("lilac", 0).getInt("musicRepeat", 0);
    if (repeat < 0 || repeat > 2) repeat = 0;
    current = this;
    getSystemService(NotificationManager.class)
        .createNotificationChannel(
            new NotificationChannel("music", "Music playback", NotificationManager.IMPORTANCE_LOW));
    audio = getSystemService(AudioManager.class);
    attributes =
        new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build();
    focus =
        new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(
                change -> {
                  if (closing) return;
                  if (change == AudioManager.AUDIOFOCUS_GAIN) {
                    if (ready) player.setVolume(1, 1);
                    if (resume) play();
                  } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                    if (ready) player.setVolume(.2f, .2f);
                  } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT && playing) {
                    resume = true;
                    playing = false;
                    player.pause();
                    publish();
                  } else if (change == AudioManager.AUDIOFOCUS_LOSS) pause();
                })
            .build();
    session = new MediaSession(this, "Lilac Files");
    session.setCallback(
        new MediaSession.Callback() {
          public void onPlay() {
            play();
          }

          public void onPause() {
            pause();
          }

          public void onStop() {
            end();
          }

          public void onSeekTo(long time) {
            seek((int) Math.min(Integer.MAX_VALUE, time));
          }

          public void onSkipToNext() {
            skip(1);
          }

          public void onSkipToPrevious() {
            skip(-1);
          }
        });
    session.setSessionActivity(openIntent());
    session.setActive(true);
    IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
    if (Build.VERSION.SDK_INT >= 33) registerReceiver(unplug, filter, RECEIVER_NOT_EXPORTED);
    else registerReceiver(unplug, filter);
  }

  public int onStartCommand(Intent intent, int flags, int id) {
    String path = intent == null ? null : intent.getStringExtra("path");
    int startAt = intent == null ? 0 : Math.max(0, intent.getIntExtra("startAt", 0));
    if (intent != null
        && intent.getData() != null
        && "content".equals(intent.getData().getScheme())) {
      closing = false;
      current = this;
      pendingStartAt = startAt;
      queue = Collections.emptyList();
      load(new Song(intent.getData()));
    } else if (path != null) {
      closing = false;
      current = this;
      pendingStartAt = startAt;
      File file = new File(path);
      queue = Collections.singletonList(file);
      load(new Song(file), intent.getFloatExtra("videoRate", 1f));
    } else if (song == null || intent == null || intent.getAction() == null) end();
    else
      switch (intent.getAction()) {
        case "toggle":
          toggle();
          break;
        case "next":
          skip(1);
          break;
        case "previous":
          skip(-1);
          break;
        default:
          end();
      }
    return START_NOT_STICKY;
  }

  void load(File file) {
    load(new Song(file));
  }

  void load(Song track) {
    load(track, 1f);
  }

  private void load(Song track, float requestedRate) {
    rate = track.file != null && Disk.fileKind(track.file) == 1
        && requestedRate >= .5f && requestedRate <= 2f ? requestedRate : 1f;
    File file = track.file;
    cancelLookups();
    if (reading != null) reading.cancel(true);
    if (player != null) player.release();
    player = null;
    ready = playing = resume = false;
    pendingSeek = -1;
    want = true;
    duration = 0;
    song = track;
    publish();
    try {
      if (track.uri == null) {
        Disk.safe(file);
        File root = Environment.getExternalStorageDirectory().getCanonicalFile();
        int kind = Disk.fileKind(file);
        Disk.check(
            file.isFile()
                && Volumes.allowed(
                    Volumes.rootFor(root, Volumes.discover(this).keySet(), file), file)
                && (kind == 2 || kind == 1),
            "Audio unavailable");
      }
      MediaPlayer p = player = new MediaPlayer();
      p.setAudioAttributes(attributes);
      p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
      p.setOnSeekCompleteListener(mp -> {
        if (player == mp) pendingSeek = -1;
      });
      p.setOnPreparedListener(
          mp -> {
            if (player != mp || closing) return;
            duration = Math.max(0, p.getDuration());
            ready = true;
            if (pendingStartAt > 0 && pendingStartAt < duration) {
              seek(pendingStartAt);
            }
            pendingStartAt = 0;
            if (song.loaded) lookup();
            if (want) play();
            else publish();
          });
      p.setOnCompletionListener(
          mp -> {
            if (player != mp || closing) return;
            if (repeat == 2) {
              seek(0);
              play();
            } else if (queue.indexOf(file) + 1 < queue.size() || repeat == 1) skip(1);
            else {
              pause();
              seek(0);
            }
          });
      p.setOnErrorListener(
          (mp, w, e) -> {
            if (mp == player) fail();
            return true;
          });
      if (track.uri == null) p.setDataSource(file.getPath());
      else p.setDataSource(this, track.uri);
      p.prepareAsync();
      inspect();
    } catch (IOException | RuntimeException e) {
      fail();
    }
  }

  void inspect() {
    Song base = song;
    if (reading != null) reading.cancel(true);
    reading =
        local.submit(
            () -> {
              Song info = base.uri == null ? new Song(base.file) : new Song(base.uri);
              info.read(this);
              if (Thread.currentThread().isInterrupted()) return;
              ui.post(
                  () -> {
                    if (song != base || closing) return;
                    song = info;
                    publish();
                    lookup();
                  });
              if (info.uri != null) return;
              List<File> files = new ArrayList<>();
              File folder = info.file.getParentFile();
              boolean hidden = getSharedPreferences("lilac", 0).getBoolean("hidden", false);
              int targetKind = Disk.fileKind(info.file) == 1 ? 1 : 2;
              try {
                for (File f : Disk.list(folder)) {
                  if (Thread.currentThread().isInterrupted()) return;
                  if ((hidden || !f.isHidden())
                      && Disk.fileKind(f) == targetKind
                      && f.isFile()
                      && !java.nio.file.Files.isSymbolicLink(f.toPath())) files.add(f);
                }
              } catch (Exception ignored) {
              }
              if (!files.contains(base.file)) files.add(base.file);
              files.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
              ui.post(
                  () -> {
                    if (song != info || closing) return;
                    queue = files;
                  });
            });
  }

  boolean enabled() {
    return getSharedPreferences("lilac", 0).getBoolean(MusicLookup.PREF, false);
  }

  void cancelLookups() {
    if (words != null) words.cancel(true);
    if (art != null) art.cancel(true);
    if (song != null) song.searching = false;
  }

  void lookup() {
    Song track = song;
    if (!ready || !enabled() || !track.loaded || track.artist.isEmpty()) return;
    int seconds = duration / 1000;
    if (track.lyrics.lines.isEmpty()) {
      track.searching = true;
      words =
          web.submit(
              () -> {
                MusicLookup result = new MusicLookup();
                result.lyrics(track, seconds);
                ui.post(
                    () -> {
                      if (track != song || closing || !enabled()) return;
                      track.searching = false;
                      if (result.text != null && track.lyrics.lines.isEmpty()) {
                        track.lyrics = new Lyrics(result.text);
                        track.source = "LRCLIB";
                      }
                      notifyViews();
                    });
              });
    }
    if (track.cover == null && !track.album.isEmpty()) {
      art =
          web.submit(
              () -> {
                MusicLookup result = new MusicLookup();
                result.artwork(track);
                ui.post(
                    () -> {
                      if (track != song || closing || !enabled() || result.cover == null) return;
                      track.cover = result.cover;
                      track.online = true;
                      publish();
                    });
              });
    }
    notifyViews();
  }

  void fail() {
    Toast.makeText(this, "Couldn’t play this audio file", Toast.LENGTH_SHORT).show();
    end();
  }

  void skip(int step) {
    if (song == null || closing) return;
    if (queue.size() < 2) {
      seek(0);
      play();
      return;
    }
    load(queue.get(Math.floorMod(queue.indexOf(song.file) + step, queue.size())));
  }

  boolean hasVideo() {
    return !closing && song != null && song.file != null && Disk.fileKind(song.file) == 1;
  }

  int videoPosition() {
    if (!ready) return pendingStartAt;
    return pendingSeek >= 0 ? pendingSeek : position();
  }

  int position() {
    try {
      return ready ? Math.max(0, player.getCurrentPosition()) : 0;
    } catch (IllegalStateException e) {
      return 0;
    }
  }

  void seek(int ms) {
    if (!ready || closing) return;
    int target = Math.max(0, Math.min(duration, ms));
    pendingSeek = target;
    player.seekTo(target, MediaPlayer.SEEK_CLOSEST);
    state(target);
  }

  void toggle() {
    if (playing || (!ready && want)) pause();
    else play();
  }

  void play() {
    if (closing) return;
    want = true;
    resume = false;
    if (!ready) return;
    if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
      want = false;
      publish();
      return;
    }
    player.setVolume(1, 1);
    player.start();
    if (rate != 1f) {
      try {
        player.setPlaybackParams(player.getPlaybackParams().setSpeed(rate));
      } catch (RuntimeException unsupported) {
        rate = 1f;
        Toast.makeText(this, "Playback speed unavailable", Toast.LENGTH_SHORT).show();
      }
    }
    playing = true;
    publish();
  }

  void pause() {
    if (closing) return;
    want = resume = false;
    if (playing) player.pause();
    playing = false;
    audio.abandonAudioFocusRequest(focus);
    publish();
  }

  void state(int ms) {
    session.setPlaybackState(
        new PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY
                    | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE
                    | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    | PlaybackState.ACTION_SKIP_TO_NEXT
                    | PlaybackState.ACTION_STOP
                    | PlaybackState.ACTION_SEEK_TO)
            .setState(
                !ready
                    ? PlaybackState.STATE_BUFFERING
                    : playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                ms,
                playing ? rate : 0f)
            .build());
  }

  PendingIntent openIntent() {
    return PendingIntent.getActivity(
        this,
        0,
        new Intent(this, Main.class)
            .setAction(SHOW)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE);
  }

  PendingIntent action(String name) {
    return PendingIntent.getService(
        this,
        0,
        new Intent(this, MusicService.class).setAction(name),
        PendingIntent.FLAG_IMMUTABLE);
  }

  void publish() {
    if (song == null || closing) return;
    ui.removeCallbacks(timeout);
    if (ready && !playing) ui.postDelayed(timeout, 30 * 60_000L);
    Bitmap image = song.cover;
    if (image != null && Math.max(image.getWidth(), image.getHeight()) > 320) {
      float scale = 320f / Math.max(image.getWidth(), image.getHeight());
      image =
          Bitmap.createScaledBitmap(
              image,
              Math.max(1, Math.round(image.getWidth() * scale)),
              Math.max(1, Math.round(image.getHeight() * scale)),
              true);
    }
    session.setMetadata(
        new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, song.title)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, song.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, song.artist)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, song.subtitle())
            .putString(MediaMetadata.METADATA_KEY_ALBUM, song.album)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION, song.album)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, duration)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, image)
            .build());
    state(position());
    Notification.Builder builder =
        new Notification.Builder(this, "music")
            .setSmallIcon(ic_music_note_fill)
            .setContentTitle(song.title)
            .setContentText(song.subtitle())
            .setLargeIcon(image)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setColorized(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setContentIntent(openIntent())
            .setDeleteIntent(action("stop"))
            .setOngoing(playing)
            .addAction(ic_skip_previous, "Previous", action("previous"))
            .addAction(
                playing ? ic_pause : ic_play_arrow, playing ? "Pause" : "Play", action("toggle"))
            .addAction(ic_skip_next, "Next", action("next"))
            .addAction(ic_close, "Stop", action("stop"))
            .setStyle(
                new Notification.MediaStyle()
                    .setMediaSession(session.getSessionToken())
                    .setShowActionsInCompactView(0, 1, 2));
    if (song.album != null && !song.album.isEmpty()) builder.setSubText(song.album);
    Notification notification = builder.build();
    startForeground(NOTICE, notification);
    notifyViews();
  }

  static void notifyViews() {
    for (Runnable r : new ArrayList<>(listeners)) r.run();
  }

  void end() {
    if (closing) return;
    closing = true;
    if (current == this) current = null;
    if (player != null) player.release();
    player = null;
    playing = ready = false;
    audio.abandonAudioFocusRequest(focus);
    stopForeground(STOP_FOREGROUND_REMOVE);
    stopSelf();
    notifyViews();
  }

  public void onDestroy() {
    if (current == this) current = null;
    closing = true;
    MediaStudio.releaseEqualizer();
    MediaStudio.cancelSleep(this);
    if (player != null) player.release();
    player = null;
    ready = playing = false;
    audio.abandonAudioFocusRequest(focus);
    unregisterReceiver(unplug);
    session.release();
    local.shutdownNow();
    web.shutdownNow();
    ui.removeCallbacksAndMessages(null);
    notifyViews();
    super.onDestroy();
  }
}
