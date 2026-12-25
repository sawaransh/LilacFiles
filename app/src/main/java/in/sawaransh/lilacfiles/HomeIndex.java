package in.sawaransh.lilacfiles;

import android.os.SystemClock;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.*;

/** Share a single traversal between Home, storage analysis and search. */
final class HomeIndex {
  static final class Entry {
    final File file;
    final long time, size;
    final int kind;

    Entry(File file, BasicFileAttributes attrs, int kind) {
      this(file, attrs.lastModifiedTime().toMillis(), attrs.size(), kind);
    }

    Entry(File file, long time, long size, int kind) {
      this.file = file;
      this.time = time;
      this.size = size;
      this.kind = kind;
    }

    boolean matches(Entry other) {
      return file.equals(other.file) && time == other.time && size == other.size;
    }
  }

  static final class Result {
    final SearchIndex index = new SearchIndex();
    final int[] counts = new int[7];
    final long[] bytes = new long[7];
    final List<Entry> recent = new ArrayList<>(6);
    boolean limited;
    long free, total;

    boolean sameRows(Result other) {
      if (other == null || limited != other.limited || recent.size() != other.recent.size())
        return false;
      for (int i = 0; i < recent.size(); i++)
        if (!recent.get(i).matches(other.recent.get(i))) return false;
      return true;
    }

    void accept(File file, BasicFileAttributes attrs) {
      accept(file, attrs.lastModifiedTime().toMillis(), attrs.size(), Disk.fileKind(file));
    }

    void accept(File file, long time, long size, int kind) {
      if (kind < 0 || kind >= counts.length) return;
      counts[kind]++;
      bytes[kind] += size;
      if (recent.size() == 6 && recent.get(5).time >= time) return;
      int pos = 0;
      while (pos < recent.size() && recent.get(pos).time >= time) pos++;
      if (recent.size() == 6) recent.remove(5);
      recent.add(pos, new Entry(file, time, size, kind));
    }
  }

  // One metadata read per entry covers directory, link, size and timestamp checks.
  static Result collect(File base, boolean hidden) {
    Result result = new Result();
    ArrayDeque<File> queue = new ArrayDeque<>();
    queue.add(base);
    int visited = 0;
    outer:
    while (!queue.isEmpty()) {
      if (Thread.currentThread().isInterrupted()) return null;
      try (DirectoryStream<Path> children = Files.newDirectoryStream(queue.remove().toPath())) {
        for (Path path : children) {
          File file = path.toFile();
          if (Thread.currentThread().isInterrupted()) return null;
          if (++visited > 60000) {
            result.limited = true;
            break outer;
          }
          if (file.getName().equalsIgnoreCase(Disk.BIN) || (!hidden && file.isHidden())) continue;
          try {
            BasicFileAttributes attrs =
                Files.readAttributes(
                    file.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attrs.isDirectory() || attrs.isRegularFile())
              result.index.add(
                  new SearchIndex.Item(
                      base.toPath().relativize(path).toString(),
                      attrs.isDirectory() ? 0 : attrs.size(),
                      attrs.lastModifiedTime().toMillis(),
                      attrs.isDirectory() ? -1 : Disk.fileKind(file)));
            if (attrs.isDirectory()) queue.add(file);
            else if (attrs.isRegularFile()) result.accept(file, attrs);
          } catch (IOException | SecurityException ignored) {
            // Files may disappear or become unreadable while scanning.
          }
        }
      } catch (IOException | DirectoryIteratorException | SecurityException ignored) {
        /* Skip unreadable folders. */
      }
    }
    result.free = base.getUsableSpace();
    result.total = Math.max(1, base.getTotalSpace());
    return result;
  }

  // Fast shallow preview for brand-new installs before search-v1 cache exists.
  static Result quickPreview(File base, boolean hidden) {
    String[] common = {
      "Download", "Downloads", "DCIM/Camera", "Pictures", "Pictures/Screenshots", "Documents", "Music", "Movies"
    };
    Result preview = new Result();
    int checked = 0;
    for (String sub : common) {
      File folder = new File(base, sub);
      File[] files = folder.listFiles();
      if (files == null) continue;
      for (File f : files) {
        if (++checked > 600 || Thread.currentThread().isInterrupted()) break;
        if (!hidden && f.isHidden()) continue;
        if (f.isFile()) preview.accept(f, f.lastModified(), f.length(), Disk.fileKind(f));
      }
    }
    preview.free = base.getUsableSpace();
    preview.total = Math.max(1, base.getTotalSpace());
    return preview.recent.isEmpty() ? null : preview;
  }

  final ExecutorService worker = Executors.newSingleThreadExecutor();
  File root;
  boolean hidden;
  Result result;
  Result searchable;
  private boolean first = true;
  private Future<?> pending;
  private long generation, checked, modified;

  void invalidate() {
    generation++;
    if (pending != null) pending.cancel(true);
    pending = null;
    checked = 0;
    searchable = null;
  }

  Result current(Main m) {
    return result != null
            && result == searchable
            && pending == null
            && checked != 0
            && m.root.equals(root)
            && hidden == m.hidden
            && modified == root.lastModified()
            && SystemClock.elapsedRealtime() - checked < 60000
            && !result.limited
        ? result
        : null;
  }

  void request(Main m) {
    File base = m.root;
    boolean show = m.hidden;
    if (!base.equals(root) || show != hidden) {
      invalidate();
      result = null;
      root = base;
      hidden = show;
    }
    if (pending != null) return;
    long stamp = base.lastModified();
    if (result != null
        && checked != 0
        && stamp == modified
        && SystemClock.elapsedRealtime() - checked < 60000) return;
    long id = ++generation;
    File cache = new File(m.getCacheDir(), "search-v1");
    boolean restore = first;
    first = false;
    pending =
        worker.submit(
            () -> {
              if (restore) {
                Result saved = SearchIndex.read(cache, base, show);
                if (saved == null) saved = quickPreview(base, show);
                if (saved != null) {
                  Result warm = saved;
                  m.ui.post(
                      () -> {
                        if (id != generation || m.isDestroyed()) return;
                        if (result == null) result = warm;
                        if (searchable == null && !warm.index.items.isEmpty()) searchable = warm;
                        if (m.page == 5 && !m.selecting && searchable != null) m.load();
                        if (m.page == 0) m.bindHome(warm);
                      });
                }
              }
              Result data = collect(base, show);
              m.ui.post(
                  () -> {
                    if (id != generation || m.isDestroyed()) return;
                    pending = null;
                    if (data == null || !m.root.equals(base) || m.hidden != show) return;
                    checked = SystemClock.elapsedRealtime();
                    modified = stamp;
                    result = searchable = data;
                    if (m.page == 5 && !m.selecting) m.load();
                    if (m.page == 0) m.bindHome(data);
                  });
              if (data != null && !Thread.currentThread().isInterrupted())
                data.index.save(cache, base, show, data.limited);
            });
  }
}
