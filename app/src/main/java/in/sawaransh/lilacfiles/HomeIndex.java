package in.sawaransh.lilacfiles;

import android.os.SystemClock;
import android.util.AtomicFile;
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

    void acceptLazy(File base, String relPath, long time, long size, int kind) {
      if (kind < 0 || kind >= counts.length) return;
      counts[kind]++;
      bytes[kind] += size;
      if (recent.size() == 6 && recent.get(5).time >= time) return;
      int pos = 0;
      while (pos < recent.size() && recent.get(pos).time >= time) pos++;
      if (recent.size() == 6) recent.remove(5);
      recent.add(pos, new Entry(new File(base, relPath), time, size, kind));
    }
  }

  private static final int SUMMARY_MAGIC = 0x4C484D31; // "LHM1"

  /**
   * Persist a tiny (<1 KB) Home summary in filesDir so cold starts hydrate Home on frame 1
   * without waiting for a 60,000-entry SearchIndex read or Android FUSE directory traversal.
   */
  static void saveSummary(File file, File base, boolean hidden, Result data) {
    if (file == null || base == null || data == null) return;
    AtomicFile atomic = new AtomicFile(file);
    FileOutputStream stream = null;
    try {
      stream = atomic.startWrite();
      DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stream, 1024));
      out.writeInt(SUMMARY_MAGIC);
      out.writeUTF(base.getPath());
      out.writeBoolean(hidden);
      out.writeBoolean(data.limited);
      out.writeLong(data.free);
      out.writeLong(data.total);
      for (int i = 0; i < data.counts.length; i++) {
        out.writeInt(data.counts[i]);
        out.writeLong(data.bytes[i]);
      }
      int n = Math.min(6, data.recent.size());
      out.writeInt(n);
      for (int i = 0; i < n; i++) {
        Entry e = data.recent.get(i);
        out.writeUTF(e.file.getPath());
        out.writeLong(e.time);
        out.writeLong(e.size);
        out.writeByte(e.kind);
      }
      out.flush();
      atomic.finishWrite(stream);
    } catch (IOException e) {
      if (stream != null) atomic.failWrite(stream);
    }
  }

  static Result readSummary(File file, File base, boolean hidden) {
    if (file == null
        || !file.isFile()
        || System.currentTimeMillis() - file.lastModified() > 30 * SearchIndex.DAY) return null;
    try (DataInputStream in =
        new DataInputStream(new BufferedInputStream(new AtomicFile(file).openRead(), 1024))) {
      if (in.readInt() != SUMMARY_MAGIC) return null;
      String basePath = base.getPath();
      if (!basePath.equals(in.readUTF()) || hidden != in.readBoolean()) return null;
      Result res = new Result();
      res.limited = in.readBoolean();
      res.free = in.readLong();
      res.total = Math.max(1, in.readLong());
      for (int i = 0; i < res.counts.length; i++) {
        int c = in.readInt();
        long b = in.readLong();
        if (c < 0 || b < 0) return null;
        res.counts[i] = c;
        res.bytes[i] = b;
      }
      int n = in.readInt();
      if (n < 0 || n > 6) return null;
      String prefix = basePath.endsWith("/") ? basePath : basePath + "/";
      for (int i = 0; i < n; i++) {
        String p = in.readUTF();
        if (!p.startsWith(prefix) || p.contains("/../") || p.endsWith("/..")) return null;
        long time = in.readLong();
        long size = in.readLong();
        int kind = in.readByte();
        if (kind < 0 || kind >= res.counts.length) return null;
        res.recent.add(new Entry(new File(p), time, size, kind));
      }
      return res;
    } catch (IOException e) {
      return null;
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

  // Bounded NIO shallow preview for brand-new installs before any summary or index cache exists.
  // Uses DirectoryStream + single BasicFileAttributes read instead of File.listFiles() + 4x FUSE stats.
  static Result quickPreview(File base, boolean hidden) {
    String[] common = {
      "Download",
      "Downloads",
      "DCIM/Camera",
      "Pictures/Screenshots",
      "Pictures",
      "Documents",
      "Music",
      "Movies"
    };
    Result preview = new Result();
    int checked = 0;
    ArrayList<Path> subdirs = new ArrayList<>(16);
    for (String sub : common) {
      if (checked >= 320 || Thread.currentThread().isInterrupted()) break;
      Path folder = new File(base, sub).toPath();
      int perDir = 0;
      try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
        for (Path entry : stream) {
          if (++perDir > 48 || ++checked > 320 || Thread.currentThread().isInterrupted()) break;
          File f = entry.toFile();
          if (f.getName().equalsIgnoreCase(Disk.BIN) || (!hidden && f.getName().startsWith(".")))
            continue;
          try {
            BasicFileAttributes attrs =
                Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attrs.isRegularFile()) {
              preview.accept(f, attrs);
            } else if (attrs.isDirectory() && subdirs.size() < 12) {
              subdirs.add(entry);
            }
          } catch (IOException | SecurityException ignored) {
          }
        }
      } catch (IOException | DirectoryIteratorException | SecurityException ignored) {
      }
    }
    for (Path sub : subdirs) {
      if (checked >= 320 || Thread.currentThread().isInterrupted()) break;
      int perSub = 0;
      try (DirectoryStream<Path> stream = Files.newDirectoryStream(sub)) {
        for (Path entry : stream) {
          if (++perSub > 24 || ++checked > 320 || Thread.currentThread().isInterrupted()) break;
          File f = entry.toFile();
          if (!hidden && f.getName().startsWith(".")) continue;
          try {
            BasicFileAttributes attrs =
                Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attrs.isRegularFile()) preview.accept(f, attrs);
          } catch (IOException | SecurityException ignored) {
          }
        }
      } catch (IOException | DirectoryIteratorException | SecurityException ignored) {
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

  boolean isInitialScanInFlight(File base, boolean show) {
    return pending != null && searchable == null && base.equals(root) && show == hidden;
  }

  boolean isRecentlyVerified(File base, boolean show, long maxAgeMs) {
    return result != null
        && searchable != null
        && pending == null
        && checked != 0
        && base.equals(root)
        && show == hidden
        && SystemClock.elapsedRealtime() - checked < maxAgeMs
        && base.lastModified() == modified;
  }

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
    File summary = new File(m.getFilesDir(), show ? "home-v1-h" : "home-v1");
    File cache = new File(m.getCacheDir(), show ? "search-v1-h" : "search-v1");
    File legacyCache = show ? new File(m.getCacheDir(), "search-v1") : null;
    boolean restore = first;
    first = false;
    if (restore && result == null) {
      // Read <1 KB persistent Home summary synchronously (~0.1 ms) so frame 1 renders hydrated.
      Result instant = readSummary(summary, base, show);
      if (instant != null) {
        result = instant;
      }
    }
    final boolean hadInstantHome = result != null;
    pending =
        worker.submit(
            () -> {
              if (restore) {
                Result saved = SearchIndex.read(cache, base, show);
                if (saved == null && legacyCache != null) {
                  saved = SearchIndex.read(legacyCache, base, show);
                }
                if (saved != null && !hadInstantHome) {
                  saveSummary(summary, base, show, saved);
                }
                if (saved == null && !hadInstantHome) {
                  saved = quickPreview(base, show);
                }
                if (saved != null) {
                  Result warm = saved;
                  m.ui.post(
                      () -> {
                        if (id != generation || m.isDestroyed()) return;
                        if (result == null) result = warm;
                        if (searchable == null && !warm.index.items.isEmpty()) searchable = warm;
                        if (m.page == 5 && !m.selecting && searchable != null) m.load();
                        if (m.page == 0 && !hadInstantHome) m.bindHome(warm);
                      });
                }
              }
              Result data = collect(base, show);
              if (data != null && !Thread.currentThread().isInterrupted()) {
                saveSummary(summary, base, show, data);
              }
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
