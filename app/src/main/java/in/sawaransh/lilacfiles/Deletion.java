package in.sawaransh.lilacfiles;

import android.content.SharedPreferences;
import android.os.*;
import java.io.*;
import java.util.*;

/** Serialized with the other disk writes. Only the main thread touches the attached screen. */
final class Deletion implements Runnable {
  final File root, bin;
  final Set<File> drives;

  File storage(File file) {
    File base = Volumes.rootFor(root, drives, file);
    return base == null ? root : base;
  }

  final SharedPreferences prefs, origins;
  final List<File> items;
  final boolean permanent, privateCopy;
  Map<File, DuplicateScan.Guard> guards = Collections.emptyMap();
  final Set<File> missing = new HashSet<>();
  final Handler main = new Handler(Looper.getMainLooper());
  final Set<File> removed = new HashSet<>();
  final List<File> recoverable = new ArrayList<>();

  Background.Task background;
  Main owner;
  int completed, failures, cleaner;
  String reason;
  boolean finished;

  Deletion(Main m, List<File> selection, boolean permanent, boolean privateCopy) {
    this.privateCopy = privateCopy;
    root = m.root;
    drives = new HashSet<>(m.volumes.mounted.keySet());
    bin = privateCopy ? m.secure.folder() : m.bin(root);
    prefs = m.prefs;
    origins = privateCopy ? m.secure.origins() : null;
    items = new ArrayList<>(selection);
    this.permanent = permanent;
  }

  void attach(Main m) {
    owner = m;
    if (background != null && !finished) background.owner = m;
    m.deletion = this;
    m.busy = true;
    if (finished) m.finishDeletion(this);
    else m.showDeletionProgress(completed, items.size());
  }

  void progress(int count) {
    main.post(
        () -> {
          completed = count;
          if (owner != null) owner.showDeletionProgress(count, items.size());
        });
  }

  void failed(Exception ex) {
    failures++;
    if (reason == null) reason = ex.getMessage() == null ? "File unavailable" : ex.getMessage();
  }

  @Override
  public void run() {
    try {
      if (background != null) Disk.monitor.set(background);
      if (privateCopy) Disk.safe(bin);
      long last = SystemClock.uptimeMillis();
      for (int start = 0; start < items.size(); start += 128) {
        Disk.checkpoint(0);
        int end = Math.min(start + 128, items.size());
        List<File> chunk = items.subList(start, end);
        // Persist every restore path before moving any files in this batch.
        Map<File, File> metadata = new HashMap<>();
        Map<File, File> boxes = new LinkedHashMap<>();
        if (!permanent) {
          SharedPreferences.Editor records = prefs.edit();
          for (File file : chunk) {
            File box = new File(new File(storage(file), Disk.BIN), UUID.randomUUID().toString());
            boxes.put(file, box);
            records.putString("bin:" + box, file.getPath());
          }
          if (!records.commit()) {
            SharedPreferences.Editor rollback = prefs.edit();
            for (File box : boxes.values()) BinCleanup.forget(rollback, box);
            rollback.apply();
            throw new IOException("Cannot save original paths");
          }
        }
        SharedPreferences.Editor cleanup = prefs.edit();
        for (int i = start; i < end; i++) {
          if (background != null && background.cancelled) {
            for (int pending = i; pending < end; pending++)
              BinCleanup.forget(cleanup, boxes.get(items.get(pending)));
            failed(new IOException("Cancelled"));
            break;
          }
          File file = items.get(i);
          File root = storage(file);
          File bin = privateCopy ? this.bin : new File(root, Disk.BIN);
          try {
            Disk.safe(bin);
            if (privateCopy) {
              Disk.check(
                  !bin.equals(file) && Disk.inside(bin, file), "Private copy unavailable");
              Disk.safe(file);
              Disk.erase(file);
              if (bin.equals(file.getParentFile())) origins.edit().remove(file.getName()).apply();
              removed.add(file);
            } else if (permanent) {
              if (Disk.inside(bin, file)) {
                File box = file.getParentFile();
                BinCleanup.validate(prefs, bin, file);
                Disk.erase(file);
                metadata.put(file, null);
                removed.add(file);
                box.delete();
                BinCleanup.forget(cleanup, box);
              } else {
                if (cleaner != 0) {
                  SearchIndex.Item current =
                      new SearchIndex.Item(
                          root.toPath().relativize(file.toPath()).toString(),
                          file.length(),
                          file.lastModified(),
                          Disk.fileKind(file));
                  Disk.check(
                      file.isFile() && current.category(cleaner, System.currentTimeMillis()),
                      "Item changed. Review files again.");
                }
                Disk.safe(file);
                Disk.check(
                    !file.equals(root) && Volumes.allowed(root, file), "Outside storage location");
                Disk.erase(file);
                metadata.put(file, null);
                removed.add(file);
              }
            } else {
              File box = boxes.get(file);
              if (cleaner != 0) {
                SearchIndex.Item current =
                    new SearchIndex.Item(
                        root.toPath().relativize(file.toPath()).toString(),
                        file.length(),
                        file.lastModified(),
                        Disk.fileKind(file));
                Disk.check(
                    file.isFile() && current.category(cleaner, System.currentTimeMillis()),
                    "Item changed. Review files again.");
              }
              if (!guards.isEmpty()) {
                DuplicateScan.Guard guard = guards.get(file);
                Disk.check(
                    guard != null
                        && guard.remove.file.equals(file)
                        && !guards.containsKey(guard.keep.file),
                    "No protected copy");
                Disk.check(
                    !prefs.getStringSet("stars", Collections.emptySet()).contains(file.getPath()),
                    "Starred file protected");
                guard.verify();
              }
              Disk.safe(file);
              Disk.check(
                  !file.equals(root) && Volumes.allowed(root, file), "Outside storage location");
              Disk.check(box.mkdirs(), "Cannot create bin folder");
              File target = new File(box, file.getName());
              Disk.transfer(file, target, true);
              if (!guards.isEmpty()) recoverable.add(target);
              cleanup.putLong(BinCleanup.timeKey(box), System.currentTimeMillis());
              metadata.put(file, target);
              removed.add(file);
            }
          } catch (IOException | RuntimeException ex) {
            if (!permanent) {
              File box = boxes.get(file);
              box.delete();
              BinCleanup.forget(cleanup, box);
            }
            if (java.nio.file.Files.notExists(
                file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) missing.add(file);
            failed(ex);
          }
          long now = SystemClock.uptimeMillis();
          if (now - last >= 50
              || (items.size() > 1 && (i + 1) % Math.max(1, items.size() / 12) == 0)) {
            progress(i + 1);
            if (background != null) background.progress(i + 1, items.size());
            last = now;
          }
        }
        Organize.relocate(prefs, metadata);
        cleanup.apply();
        if (background != null && background.cancelled) break;
      }
    } catch (IOException | RuntimeException e) {
      failed(e);
    } finally {
      Disk.monitor.remove();
      main.post(
          () -> {
            if (background != null) background.finish(failures == 0);
            finished = true;
            if (owner != null) owner.finishDeletion(this);
          });
    }
  }

  static boolean contains(Set<File> removed, File f) {
    if (removed.isEmpty()) return false;
    for (File p = f; p != null; p = p.getParentFile()) if (removed.contains(p)) return true;
    return false;
  }
}
