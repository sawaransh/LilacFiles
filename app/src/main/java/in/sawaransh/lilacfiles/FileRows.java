package in.sawaransh.lilacfiles;

import android.view.*;
import android.widget.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Both panels keep their existing GridView and thumbnail cache across deletions. */
final class FileRows extends BaseAdapter {
  final Main m;
  List<File> data;
  int revision;
  final boolean secondary;

  long folderStamp;
  long loadedAt = android.os.SystemClock.elapsedRealtime();
  private final android.util.LruCache<File, HomeIndex.Entry> metadata =
      new android.util.LruCache<>(8192);

  FileRows(Main m, List<File> data, boolean secondary, long folderStamp) {
    this.folderStamp = folderStamp;
    this.m = m;
    this.data = data;
    this.secondary = secondary;
  }

  static long stamp(File directory) {
    try {
      return Files.getLastModifiedTime(directory.toPath()).to(TimeUnit.NANOSECONDS);
    } catch (IOException | SecurityException unavailable) {
      return 0;
    }
  }

  static void addChecks(List<BooleanSupplier> checks, GridView grid, File directory) {
    if (grid == null || !(grid.getAdapter() instanceof FileRows)) {
      checks.add(() -> true);
      return;
    }
    long before = ((FileRows) grid.getAdapter()).folderStamp;
    checks.add(() -> before == 0 || stamp(directory) != before);
    visibleChecks(checks, grid);
  }

  static void visibleChecks(List<BooleanSupplier> checks, GridView grid) {
    // Overwriting an existing file need not change its parent directory's timestamp.
    for (int i = 0; i < grid.getChildCount(); i++) {
      View child = grid.getChildAt(i);
      if (child instanceof FileCell) checks.add(((FileCell) child).changeCheck());
    }
  }

  public int getCount() {
    return data.size();
  }

  public File getItem(int pos) {
    return data.get(pos);
  }

  public long getItemId(int pos) {
    return pos;
  }

  public View getView(int pos, View old, ViewGroup parent) {
    boolean tile = !secondary && m.grid;
    FileCell cell =
        old instanceof FileCell && ((FileCell) old).tile == tile
            ? (FileCell) old
            : new FileCell(m, tile, secondary);
    if (cell.listRevision != revision) {
      cell.file = null;
      cell.listRevision = revision;
    }
    File f = getItem(pos);
    if (tile) {
      if (m.page == 4 && m.albumDir != null) {
        int cols = parent instanceof GridView ? Math.max(1, ((GridView) parent).getNumColumns()) : 3;
        int total = getCount();
        boolean tl = pos == 0;
        boolean tr = pos == cols - 1 || (total < cols && pos == total - 1);
        boolean bl = pos == ((total - 1) / cols) * cols;
        boolean br = pos == total - 1;
        cell.setGalleryCorners(true, tl, tr, br, bl);
      } else {
        cell.setGalleryCorners(false, false, false, false, false);
      }
    }
    HomeIndex.Entry entry = metadata.get(f);
    if (entry == null) {
      try {
        java.nio.file.attribute.BasicFileAttributes attrs =
            Files.readAttributes(f.toPath(), java.nio.file.attribute.BasicFileAttributes.class);
        entry = new HomeIndex.Entry(f, attrs, attrs.isDirectory() ? -1 : Disk.fileKind(f));
        metadata.put(f, entry);
      } catch (IOException | SecurityException unavailable) {
        return cell.bind(f);
      }
    }
    return cell.bind(f, entry);
  }

  private volatile int window;
  private int lastStart = -1, lastDirection;

  // Snapshot only the next screen of paths on the UI thread. Stat and decode on a separate
  // worker so speculative work never sits ahead of a visible cell or runs on Home.
  void prefetch(AbsListView grid, int first, int visible, int direction) {
    if (m.page == 0 || m.page == 3 || visible <= 0 || grid.getChildCount() == 0) return;
    int start = direction > 0 ? first + visible : first - 1;
    if (start == lastStart && direction == lastDirection) return;
    lastStart = start;
    lastDirection = direction;
    int ticket = ++window;
    int count = Math.min(16, visible);
    List<File> next = new ArrayList<>(count);
    for (int i = start; i >= 0 && i < data.size() && next.size() < count; i += direction)
      next.add(data.get(i));
    if (next.isEmpty()) return;
    int width = m.dp(64), height = m.dp(48);
    if (!secondary && m.grid) {
      width = grid.getChildAt(0).getWidth();
      if (width <= 0) return;
      height =
          Math.max(m.dp(64), Math.round(width * (m.gallery() && m.category == 1 ? 9f / 16 : .75f)));
    }
    android.util.Size box = PreviewFrame.target(width, height);
    m.lookAhead.execute(
        () -> {
          android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
          for (File f : next) {
            if (ticket != window || Thread.currentThread().isInterrupted() || m.isDestroyed())
              return;
            int kind = Disk.fileKind(f);
            if (kind < 0 || (kind > 2 && !DocumentThumbs.supports(f))) continue;
            try {
              HomeIndex.Entry entry = metadata.get(f);
              if (entry == null) {
                java.nio.file.attribute.BasicFileAttributes attrs =
                    Files.readAttributes(
                        f.toPath(),
                        java.nio.file.attribute.BasicFileAttributes.class,
                        java.nio.file.LinkOption.NOFOLLOW_LINKS);
                if (!attrs.isRegularFile()) continue;
                entry = new HomeIndex.Entry(f, attrs, kind);
              }
              if (entry.kind != kind || ticket != window) continue;
              android.util.Size targetBox =
                  (!secondary && m.grid) || kind <= 1
                      ? box
                      : PreviewFrame.target(m.dp(48), m.dp(48));
              String key = Main.previewKey(f, kind, entry.time, entry.size, targetBox);
              if (m.cache.get(key) == null && !m.previews.missing(key))
                m.loadThumbnail(key, f, kind, targetBox, true);
            } catch (IOException | SecurityException ignored) {
              // The file may have disappeared since the directory was read.
            }
          }
        });
  }

  void stopPrefetch() {
    window++;
    lastStart = -1;
  }

  // Capture at commit time: the user may have kept scrolling during the directory scan.
  static void replace(GridView grid, List<File> files, long folderStamp) {
    FileRows old = (FileRows) grid.getAdapter();
    int first = grid.getFirstVisiblePosition();
    int top = grid.getChildCount() == 0 ? 0 : grid.getChildAt(0).getTop();
    int pos = first < old.getCount() ? files.indexOf(old.getItem(first)) : -1;
    old.stopPrefetch();
    old.folderStamp = folderStamp;
    old.loadedAt = android.os.SystemClock.elapsedRealtime();
    old.metadata.evictAll();
    old.data = files;
    old.revision++;
    old.notifyDataSetChanged();
    grid.setSelectionFromTop(pos >= 0 ? pos : Math.min(first, files.size() - 1), top);
  }

  static void prune(GridView grid, Set<File> removed) {
    if (grid == null || !(grid.getAdapter() instanceof FileRows)) return;
    FileRows rows = (FileRows) grid.getAdapter();
    int first = grid.getFirstVisiblePosition();
    int top = grid.getChildCount() == 0 ? 0 : grid.getChildAt(0).getTop();
    int anchor = 0;
    for (int i = 0; i < Math.min(first, rows.data.size()); i++)
      if (!Deletion.contains(removed, rows.data.get(i))) anchor++;
    if (!rows.data.removeIf(f -> Deletion.contains(removed, f))) return;
    Map<Object, android.graphics.RectF> before = GridMotion.capture(grid);
    rows.notifyDataSetChanged();
    if (!rows.data.isEmpty()) {
      grid.setSelectionFromTop(Math.min(anchor, rows.data.size() - 1), top);
      GridMotion.reflow(grid, before);
    } else if (rows.secondary) {
      LinearLayout parent = (LinearLayout) grid.getParent();
      parent.removeView(grid);
      rows.m.navx.second = null;
      rows.m.hint(parent, "Empty folder · Drop files here");
    } else {
      rows.m.listView = null;
      rows.m.emptyList(rows.m.page, false);
    }
  }
}
