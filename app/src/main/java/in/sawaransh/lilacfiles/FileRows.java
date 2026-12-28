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

  // Capture at commit time: the user may have kept scrolling during the directory scan.
  static void replace(GridView grid, List<File> files, long folderStamp) {
    FileRows old = (FileRows) grid.getAdapter();
    int first = grid.getFirstVisiblePosition();
    int top = grid.getChildCount() == 0 ? 0 : grid.getChildAt(0).getTop();
    int pos = first < old.getCount() ? files.indexOf(old.getItem(first)) : -1;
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
