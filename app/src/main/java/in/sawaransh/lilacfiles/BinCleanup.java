package in.sawaransh.lilacfiles;

import android.app.job.*;
import android.content.*;
import android.os.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** All Bin mutations, including the background job, run on Main.writes. */
public final class BinCleanup extends JobService {
  static final String ENABLED = "expireBin", COUNT = "binExpiredCount";
  static final long AGE = TimeUnit.DAYS.toMillis(30);
  private static final int JOB = 301;
  private volatile JobParameters running;

  static String timeKey(File box) {
    return "binTime:" + box;
  }

  static void forget(SharedPreferences.Editor edit, File box) {
    edit.remove("bin:" + box).remove(timeKey(box));
  }

  static void sync(Main m) {
    boolean active = m.all && m.prefs.getBoolean(ENABLED, true);
    Context app = m.getApplicationContext();
    SharedPreferences prefs = m.prefs;
    List<File> roots = m.volumes.roots();
    Main.writes.execute(
        () -> {
          try {
            JobScheduler scheduler = app.getSystemService(JobScheduler.class);
            if (scheduler != null) {
              if (!active) scheduler.cancel(JOB);
              else if (scheduler.getPendingJob(JOB) == null) {
                scheduler.schedule(
                    new JobInfo.Builder(JOB, new ComponentName(app, BinCleanup.class))
                        .setPeriodic(TimeUnit.DAYS.toMillis(1))
                        .setPersisted(true)
                        .build());
              }
            }
          } catch (RuntimeException ignored) {
            // Foreground checks still work on devices that restrict scheduling.
          }
          if (active) {
            for (File root : roots) expire(prefs, root, System.currentTimeMillis(), () -> true);
          }
        });
  }

  static void check(Main m) {
    SharedPreferences prefs = m.prefs;
    List<File> roots = m.volumes.roots();
    Main.writes.execute(
        () -> {
          for (File root : roots) expire(prefs, root, System.currentTimeMillis(), () -> true);
        });
  }

  public boolean onStartJob(JobParameters params) {
    running = params;
    Main.writes.execute(
        () -> {
          boolean retry = false;
          try {
            if (Environment.isExternalStorageManager()) {
              File root = Environment.getExternalStorageDirectory().getCanonicalFile();
              expire(
                  getSharedPreferences("lilac", 0),
                  root,
                  System.currentTimeMillis(),
                  () -> running == params);
              for (File drive : Volumes.discover(this).keySet())
                expire(
                    getSharedPreferences("lilac", 0),
                    drive,
                    System.currentTimeMillis(),
                    () -> running == params);
            }
          } catch (IOException | RuntimeException e) {
            retry = true;
          }
          boolean reschedule = retry;
          getMainExecutor()
              .execute(
                  () -> {
                    if (running == params) {
                      running = null;
                      jobFinished(params, reschedule);
                    }
                  });
        });
    return true;
  }

  public boolean onStopJob(JobParameters params) {
    if (running == params) running = null;
    return true;
  }

  // Only the recorded item in a managed box may be removed. Never sweep a
  // directory by name alone, even if another app adds files to .LilacBin.
  static String validate(SharedPreferences prefs, File bin, File file) throws IOException {
    File box = file.getParentFile();
    Disk.check(box != null && bin.equals(box.getParentFile()), "Invalid bin entry");
    String original = prefs.getString("bin:" + box, null);
    Disk.check(
        original != null && file.getName().equals(new File(original).getName()),
        "Unknown bin item");
    Disk.safe(box);
    Disk.safe(file);
    return original;
  }

  static List<File> items(SharedPreferences prefs, File bin) throws IOException {
    List<File> files = new ArrayList<>();
    if (Files.notExists(bin.toPath(), LinkOption.NOFOLLOW_LINKS)) return files;
    for (File box : Disk.list(bin)) {
      String original = prefs.getString("bin:" + box, null);
      if (original == null || !Files.isDirectory(box.toPath(), LinkOption.NOFOLLOW_LINKS)) continue;
      File file = new File(box, new File(original).getName());
      if (Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)
          && !Files.isSymbolicLink(file.toPath())) files.add(file);
    }
    return files;
  }

  static int expire(SharedPreferences prefs, File root, long now, BooleanSupplier active) {
    if (!prefs.getBoolean(ENABLED, true)) return 0;
    File bin = new File(root, Disk.BIN);
    if (!bin.isDirectory()) return 0;
    Map<File, File> removed = new HashMap<>();
    SharedPreferences.Editor edit = prefs.edit();
    for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
      if (!entry.getKey().startsWith("bin:") || !(entry.getValue() instanceof String)) continue;
      if (!active.getAsBoolean() || !prefs.getBoolean(ENABLED, true)) break;
      File box = new File(entry.getKey().substring(4));
      if (!bin.equals(box.getParentFile())) continue;
      try {
        long moved = prefs.getLong(timeKey(box), 0);
        if (moved <= 0) {
          // Legacy releases created a new wrapper directory for each move.
          // The file inside may have been modified years earlier.
          Disk.safe(box);
          if (!box.isDirectory()) continue;
          moved = box.lastModified();
          if (moved <= 0 || moved > now) moved = now;
          edit.putLong(timeKey(box), moved);
        }
        if (moved > now - AGE) continue;
        File file = new File(box, new File((String) entry.getValue()).getName());
        validate(prefs, bin, file);
        if (!active.getAsBoolean() || !prefs.getBoolean(ENABLED, true)) break;
        Disk.erase(file);
        removed.put(file, null);
        box.delete();
        forget(edit, box);
      } catch (IOException | RuntimeException ignored) {
        // Keep both records for the next attempt or a manual restore.
      }
    }
    if (!removed.isEmpty()) {
      Organize.relocate(prefs, removed);
      edit.putInt(COUNT, prefs.getInt(COUNT, 0) + removed.size());
    }
    edit.apply();
    return removed.size();
  }
}
