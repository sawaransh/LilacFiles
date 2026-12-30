package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/** Only user-started work is promoted. No scheduled scans and no file names on the lock screen. */
public final class Background extends Service {
  static final int NOTICE = 212;
  static final String CHANNEL = "file_operations";
  static final Handler ui = new Handler(Looper.getMainLooper());
  static final Set<Task> tasks = new LinkedHashSet<>();
  static Background service;
  static int sequence;

  static void settings(Preferences p) {
    Main m = p.m;
    p.group("When you leave Lilac");
    m.navx.toggle(p.box, "bgFiles", "Continue file transfers", false);
    m.hint(
        p.box,
        "Copy, move, compress and extract local files. Otherwise work pauses when Lilac goes off"
            + " screen.");
    m.navx.toggle(p.box, "bgPhotos", "Continue photo scans", false);
    m.hint(
        p.box,
        "Switch apps while scanning or moving approved copies to the Bin. Closing the comparison"
            + " stops the scan.");
    m.navx.toggle(p.box, "bgMusic", "Keep music playing", true);
    p.group("Notifications");
    m.navx.toggle(p.box, "bgDone", "Notify when finished", true);
    m.hint(
        p.box,
        "Background work shows progress while running. Changes apply to the next operation.");
    p.item(
        ic_settings,
        "Notification settings",
        3,
        () -> {
          try {
            m.startActivity(
                new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, m.getPackageName()));
          } catch (ActivityNotFoundException e) {
            m.toast("Notification settings unavailable");
          }
        });
  }

  static void permission(Main m) {
    if (Build.VERSION.SDK_INT >= 33
        && m.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED)
      m.requestPermissions(new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, 212);
  }

  static class Task implements Disk.Monitor {
    final int id = ++sequence;
    final String title;
    final boolean photo, notifyDone;
    boolean background;
    volatile int total, completed;
    final Context context;
    volatile boolean paused, away, cancelled, done;
    volatile String detail = "Starting…";
    long bytes, last;
    TextView label;
    ImageView toggle;
    Runnable cancelScan;
    Main owner;

    Task(Main m, String title, boolean photo) {
      owner = m;
      this.title = title;
      this.photo = photo;
      context = m.getApplicationContext();
      notifyDone = m.navx.pref("bgDone", true);
      background = m.navx.pref(photo ? "bgPhotos" : "bgFiles", false);
      tasks.add(this);
      if (background)
        try {
          context.startForegroundService(new Intent(context, Background.class));
        } catch (RuntimeException denied) {
          background = false;
          m.toast("Keep Lilac open to finish this operation");
        }
    }

    synchronized void signal() {
      notifyAll();
      render();
    }

    void visibility(boolean off) {
      away = off && !background;
      signal();
    }

    void pause() {
      paused = !paused;
      signal();
    }

    void cancel() {
      cancelled = true;
      signal();
      if (cancelScan != null) cancelScan.run();
    }

    public void step(int n) throws IOException {
      if (paused || away)
        synchronized (this) {
          while (!cancelled && (paused || away))
            try {
              wait();
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
              throw new InterruptedIOException();
            }
        }
      if (cancelled || Thread.currentThread().isInterrupted())
        throw new InterruptedIOException("Operation cancelled");
      bytes += n;
      if (n > 0 && SystemClock.elapsedRealtime() - last >= 500)
        update(android.text.format.Formatter.formatShortFileSize(context, bytes) + " processed");
    }

    @Override
    public void progress(int count, int max) {
      total = max;
      completed = count;
      detail = count + " / " + max + " items";
      long now = SystemClock.elapsedRealtime();
      if (count != 1 && count != max && now - last < 80) return;
      last = now;
      ui.post(
          () -> {
            if (!done) render();
          });
    }

    void update(String text) {
      detail = text;
      long now = SystemClock.elapsedRealtime();
      if (now - last < 500) return;
      last = now;
      ui.post(
          () -> {
            if (!done) render();
          });
    }

    void render() {
      if (label != null) {
        label.setText(paused ? "Paused" : detail);
        toggle.setImageResource(paused ? ic_play_arrow : ic_pause);
        toggle.setContentDescription(paused ? "Resume transfer" : "Pause transfer");
      }
      if (!photo && owner != null && !done && owner.banner != null && owner.deletion == null) {
        owner.banner.transferProgress(this, title.startsWith("Moving"));
      }
      if (background && service != null) service.refresh();
    }

    void controls(Main m, LinearLayout box) {
      LinearLayout row = m.add(box, m.row());
      row.setBackground(m.shape(m.raised, 22));
      m.pad(row, 12, 0);
      m.put(row, m.one(title, 14, m.fg, true), 0, 48, 1);
      label = m.put(row, m.one(detail, 12, m.sub, false), 0, 48, 1);
      toggle = m.button(row, ic_pause, "Pause transfer", this::pause);
      m.button(row, ic_close, "Cancel transfer", this::cancel);
      render();
    }

    void finish(boolean success) {
      if (done) return;
      done = true;
      tasks.remove(this);
      label = null;
      toggle = null;
      cancelScan = null;
      owner = null;
      if (background && service != null) {
        if (notifyDone && !cancelled) service.completed(this, success);
        service.refresh();
      }
    }
  }

  static Task transfer() {
    for (Task t : tasks) if (!t.photo && !t.done) return t;
    return null;
  }

  public IBinder onBind(Intent i) {
    return null;
  }

  public void onCreate() {
    super.onCreate();
    service = this;
    getSystemService(NotificationManager.class)
        .createNotificationChannel(
            new NotificationChannel(CHANNEL, "File progress", NotificationManager.IMPORTANCE_LOW));
  }

  Notification.Builder base(String title) {
    PendingIntent open =
        PendingIntent.getActivity(
            this,
            0,
            new Intent(this, Main.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE);
    return new Notification.Builder(this, CHANNEL)
        .setSmallIcon(ic_folder_open)
        .setContentTitle(title)
        .setOnlyAlertOnce(true)
        .setContentIntent(open)
        .setVisibility(Notification.VISIBILITY_PRIVATE);
  }

  Notification.Action action(Task t, String text, String operation) {
    Intent i = new Intent(this, Background.class).setAction(operation).putExtra("task", t.id);
    return new Notification.Action.Builder(
            null, text, PendingIntent.getService(this, t.id, i, PendingIntent.FLAG_IMMUTABLE))
        .build();
  }

  void completed(Task task, boolean success) {
    getSystemService(NotificationManager.class)
        .notify(
            NOTICE + 1,
            base(task.title)
                .setAutoCancel(true)
                .setContentText(success ? "Finished" : "Operation stopped")
                .build());
  }

  void refresh() {
    Task t = null;
    for (Task a : tasks)
      if (a.background && !a.done) {
        t = a;
        if (!a.photo || a.cancelScan == null) break;
      }
    Notification.Builder n =
        base(t == null ? "Lilac Files" : t.title)
            .setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
    if (t != null) {
      n.setContentText(t.paused ? "Paused" : t.detail)
          .setProgress(t.total, t.completed, !t.paused && t.total == 0);
      if (!t.photo) n.addAction(action(t, t.paused ? "Resume" : "Pause", "pause"));
      n.addAction(action(t, "Cancel", "cancel"));
    }
    try {
      startForeground(NOTICE, n.build());
    } catch (RuntimeException denied) {
      for (Task a : tasks) {
        a.background = false;
        if (a.owner != null && a.owner.paused) a.away = true;
      }
      stopSelf();
      return;
    }
    if (t == null) {
      stopForeground(STOP_FOREGROUND_REMOVE);
      stopSelf();
    }
  }

  public int onStartCommand(Intent intent, int flags, int id) {
    if (intent != null)
      for (Task t : new ArrayList<>(tasks))
        if (t.id == intent.getIntExtra("task", -1)) {
          if ("pause".equals(intent.getAction())) t.pause();
          if ("cancel".equals(intent.getAction())) t.cancel();
        }
    refresh();
    return START_NOT_STICKY;
  }

  public void onTimeout(int startId, int type) {
    for (Task t : new ArrayList<>(tasks))
      if (t.background) {
        t.background = false;
        t.cancel();
      }
    stopForeground(STOP_FOREGROUND_REMOVE);
    stopSelf();
  }

  public void onDestroy() {
    if (service == this) service = null;
    super.onDestroy();
  }
}
