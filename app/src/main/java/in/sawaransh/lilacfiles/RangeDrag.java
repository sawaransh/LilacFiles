package in.sawaransh.lilacfiles;

import android.view.*;
import android.widget.GridView;
import java.io.File;
import java.util.*;

/** Long press, then scrub a contiguous interval. Reversing restores earlier selections. */
final class RangeDrag {
  final Main m;
  final int[] origin = new int[2];
  final Set<File> prior = new HashSet<>();
  GridView grid;
  boolean down, dragging, add;
  int anchor, last, step;
  float startX, startY, liveRawX, liveRawY, x, y;

  RangeDrag(Main m) {
    this.m = m;
  }

  boolean begin(FileCell cell) {
    if (!down || !(cell.getParent() instanceof GridView)) return false;
    GridView parent = (GridView) cell.getParent();
    int position = parent.getPositionForView(cell);
    if (position < 0
        || position >= parent.getCount()
        || !cell.file.equals(parent.getItemAtPosition(position))) return false;
    grid = parent;
    parent.requestDisallowInterceptTouchEvent(true);
    startX = liveRawX;
    startY = liveRawY;
    anchor = last = position;
    prior.clear();
    prior.addAll(m.selected);
    add = !prior.contains(cell.file);
    m.sectionSwipe = false;
    if (m.navx.tracking) m.navx.releaseGesture();
    if (add) m.selected.add(cell.file);
    else m.selected.remove(cell.file);
    m.selectionChanged(true);
    return true;
  }

  boolean handle(MotionEvent e) {
    int action = e.getActionMasked();
    liveRawX = e.getRawX();
    liveRawY = e.getRawY();
    if (action == MotionEvent.ACTION_DOWN) {
      stop();
      down = true;
      startX = liveRawX;
      startY = liveRawY;
      return false;
    }
    if (action == MotionEvent.ACTION_CANCEL || e.getPointerCount() > 1) {
      boolean consumed = dragging;
      stop();
      return consumed;
    }
    if (action == MotionEvent.ACTION_UP) down = false;
    if (grid == null) return false;
    if (action == MotionEvent.ACTION_MOVE) {
      if (!dragging && Math.hypot(liveRawX - startX, liveRawY - startY) < m.dp(3)) return false;
      dragging = true;
      grid.getLocationOnScreen(origin);
      x = liveRawX - origin[0];
      y = liveRawY - origin[1];
      update();

      // In a vertical split only the lower panel sits behind the dock.
      int bottom = Math.min(grid.getHeight(), m.footer.getTop() - origin[1]);
      int edge = Math.min(m.dp(50), bottom / 4);
      float depth = y < edge ? y - edge : y > bottom - edge ? y - (bottom - edge) : 0;
      step = (int) (Math.max(-1, Math.min(1, depth / Math.max(1, edge))) * m.dp(15));
      grid.removeCallbacks(autoscroll);
      if (step != 0) grid.postOnAnimation(autoscroll);
    }
    boolean consumed = dragging;
    if (action == MotionEvent.ACTION_UP) {
      if (!dragging && add && !prior.isEmpty() && anchor < grid.getCount())
        m.tools.range((File) grid.getItemAtPosition(anchor));
      stop();
    }
    return consumed;
  }

  void update() {
    if (grid.getCount() == 0 || anchor >= grid.getCount()) {
      step = 0;
      return;
    }
    int target =
        grid.pointToPosition((int) x, Math.max(0, Math.min(grid.getHeight() - 1, (int) y)));
    if (target < 0) {
      // Gaps between tiles and the space below the last row follow the nearest visible tile.
      float best = Float.MAX_VALUE;
      for (int i = 0; i < grid.getChildCount(); i++) {
        View child = grid.getChildAt(i);
        float dx = child.getLeft() + child.getWidth() / 2f - x,
            dy = child.getTop() + child.getHeight() / 2f - y;
        float distance = dx * dx + dy * dy;
        if (distance < best) {
          best = distance;
          target = grid.getFirstVisiblePosition() + i;
        }
      }
    }
    if (target < 0 || target == last || target >= grid.getCount() || last >= grid.getCount())
      return;
    for (int i = Math.min(last, target); i <= Math.max(last, target); i++) {
      File f = (File) grid.getItemAtPosition(i);
      boolean inside = i >= Math.min(anchor, target) && i <= Math.max(anchor, target);
      if (inside ? add : prior.contains(f)) m.selected.add(f);
      else m.selected.remove(f);
    }
    last = target;
    m.selectionChanged(true);
  }

  final Runnable autoscroll =
      new Runnable() {
        public void run() {
          if (grid == null || step == 0 || !grid.canScrollVertically(Integer.signum(step))) return;
          grid.scrollListBy(step);
          update();
          grid.postOnAnimation(this);
        }
      };

  void stop() {
    down = false;
    dragging = false;
    prior.clear();
    if (grid == null) return;
    grid.removeCallbacks(autoscroll);
    grid = null;
    if (m.selected.isEmpty() && m.selecting) m.clearSelection();
  }
}
