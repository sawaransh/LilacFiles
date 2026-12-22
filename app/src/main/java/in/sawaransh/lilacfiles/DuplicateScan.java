package in.sawaransh.lilacfiles;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.function.Consumer;

final class DuplicateScan {
  static final class Copy {
    final File file;
    final long size, time;
    String hash;
    long pixels;

    Copy(File f, BasicFileAttributes a) {
      file = f;
      size = a.size();
      time = a.lastModifiedTime().toMillis();
    }

    boolean unchanged() {
      return file.isFile() && file.length() == size && file.lastModified() == time;
    }

    void verify() throws Exception {
      Disk.check(
          unchanged() && hash.equals(Tools.hashes(file, false)[0]) && unchanged(),
          "File changed. Scan again.");
    }
  }

  static final class Guard {
    final Copy keep, remove;

    final boolean visual;

    Guard(Copy keep, Copy remove) {
      this(keep, remove, false);
    }

    Guard(Copy keep, Copy remove, boolean visual) {
      this.visual = visual;
      this.keep = keep;
      this.remove = remove;
    }

    void verify() throws IOException {
      try {
        Disk.check(
            !keep.file.equals(remove.file) && (visual || keep.hash.equals(remove.hash)),
            "Invalid duplicate pair");
        remove.verify();
        keep.verify();
      } catch (Exception ex) {
        throw new IOException("Could not verify both copies. Scan again.", ex);
      }
    }
  }

  static final class Group {
    final List<Copy> files;

    Group(List<Copy> files) {
      this.files = files;
      files.sort(Comparator.comparingLong((Copy c) -> c.time).thenComparing(c -> c.file.getPath()));
    }

    long savings() {
      return files.get(0).size * (files.size() - 1);
    }
  }

  // Publish only verified pairs. The worker never mutates lists owned by the UI.
  static final class Match {
    final Copy anchor, next;

    Match(Copy anchor, Copy next) {
      this.anchor = anchor;
      this.next = next;
    }
  }

  Consumer<List<Match>> publish;
  private List<Match> pending = new ArrayList<>();
  private long sentAt;
  private boolean sent;
  final Map<Copy, Group> clusters = new LinkedHashMap<>();

  void append(Match match) {
    Group group = clusters.get(match.anchor);
    if (group == null) {
      List<Copy> files = new ArrayList<>();
      files.add(match.anchor);
      group = new Group(files);
      clusters.put(match.anchor, group);
    }
    group.files.add(match.next);
    if (group.files.size() == 2) groups.add(group);
  }

  void flush() {
    if (pending.isEmpty()) return;
    publish.accept(pending);
    pending = new ArrayList<>();
    sentAt = android.os.SystemClock.elapsedRealtime();
    sent = true;
  }

  boolean similar, exactPhotos;
  PhotoFolders.Scope folders;
  final List<Group> groups = new ArrayList<>();
  int skipped, count;
  long last;

  void report(Consumer<String> status, String text) {
    long now = android.os.SystemClock.elapsedRealtime();
    if (now - last >= 150) {
      status.accept(text);
      last = now;
    }
  }

  void scan(File base, boolean hidden, Consumer<String> status) throws IOException {
    Disk.safe(base);
    SimilarPhotos photos = similar ? new SimilarPhotos() : null;
    Map<Long, List<Copy>> sizes = new HashMap<>();
    Files.walkFileTree(
        base.toPath(),
        new SimpleFileVisitor<Path>() {
          public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
              throws IOException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            File f = dir.toFile();
            if (folders != null && !folders.includes(f) && !folders.partial.contains(f))
              return FileVisitResult.SKIP_SUBTREE;
            return !dir.equals(base.toPath())
                    && (f.getName().equalsIgnoreCase(Disk.BIN) || !hidden && f.isHidden())
                ? FileVisitResult.SKIP_SUBTREE
                : FileVisitResult.CONTINUE;
          }

          public FileVisitResult visitFile(Path path, BasicFileAttributes a) throws IOException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            Disk.checkpoint(0);
            File f = path.toFile();
            if (folders != null && !folders.includes(f.getParentFile()))
              return FileVisitResult.CONTINUE;
            if (a.isRegularFile() && a.size() > 0 && (hidden || !f.isHidden())) {
              if (similar) {
                if (Disk.fileKind(f) != 0) return FileVisitResult.CONTINUE;
                report(
                    status,
                    (exactPhotos ? "Checking copies · " : "Comparing photos · ") + (++count));
                try {
                  Copy next = new Copy(f, a);
                  Copy anchor = exactPhotos ? photos.identical(next) : photos.add(next);
                  if (anchor != null) {
                    if (!SimilarPhotos.fingerprint(anchor) || !SimilarPhotos.fingerprint(next))
                      skipped++;
                    else {
                      Match match = new Match(anchor, next);
                      if (publish == null) append(match);
                      else pending.add(match);
                    }
                  }
                  if (!sent || android.os.SystemClock.elapsedRealtime() - sentAt >= 350) flush();
                } catch (InterruptedIOException e) {
                  throw e;
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                  skipped++;
                }
                return FileVisitResult.CONTINUE;
              }
              sizes.computeIfAbsent(a.size(), x -> new ArrayList<>()).add(new Copy(f, a));
              count++;
              report(status, "Finding candidates · " + count + " files");
            }
            return FileVisitResult.CONTINUE;
          }

          public FileVisitResult visitFileFailed(Path path, IOException e) {
            skipped++;
            return FileVisitResult.CONTINUE;
          }

          public FileVisitResult postVisitDirectory(Path dir, IOException e) {
            if (e != null) skipped++;
            return FileVisitResult.CONTINUE;
          }
        });
    if (similar) {
      flush();
      return;
    }
    sizes.values().removeIf(l -> l.size() < 2);
    int total = 0, done = 0;
    for (List<Copy> files : sizes.values()) total += files.size();
    for (List<Copy> files : sizes.values()) {
      Map<String, List<Copy>> matches = new HashMap<>();
      for (Copy c : files) {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        report(status, "Comparing contents · " + (++done) + " of " + total);
        try {
          c.hash = Tools.hashes(c.file, false)[0];
          if (c.unchanged()) matches.computeIfAbsent(c.hash, x -> new ArrayList<>()).add(c);
          else skipped++;
        } catch (InterruptedIOException stop) {
          throw stop;
        } catch (Exception ex) {
          skipped++;
        }
      }
      for (List<Copy> same : matches.values()) if (same.size() > 1) groups.add(new Group(same));
    }
    groups.sort(Comparator.comparingLong(Group::savings).reversed());
  }
}
