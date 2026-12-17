package in.sawaransh.lilacfiles;

import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;

/** Both panels keep their existing GridView and thumbnail cache across deletions. */
final class FileRows extends BaseAdapter {
  final Main m;
  final List<File> data;
  final boolean secondary;

  FileRows(Main m, List<File> data, boolean secondary) {
    this.m = m;
    this.data = data;
    this.secondary = secondary;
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
    return cell.bind(getItem(pos));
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
    Map<File, android.graphics.RectF> before = GridMotion.capture(grid);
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
