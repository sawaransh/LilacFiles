package in.sawaransh.lilacfiles;

import android.view.*;
import android.widget.GridView;
import java.io.File;
import java.util.*;

/**
 * Scrub a contiguous interval to select or deselect items.
 * Long press starts a range drag anywhere; once selection mode is enabled, a horizontal swipe
 * starts range drag immediately (and can seamlessly continue vertically) while direct vertical
 * swipes remain free for normal scrolling.
 */
final class RangeDrag {
  static final int TRANSFER_DELAY = 750;
  static final String ENABLED = "fileDragEnabled", DELAY = "fileDragDelayMs";

  int delay() {
    return Math.max(500, Math.min(2000, m.prefs.getInt(DELAY, TRANSFER_DELAY)));
  }
  final Main m;
  FileCell held;
  File heldFile;
  final Runnable transfer = this::lift;
  final int[] origin = new int[2];
  final Set<File> prior = new LinkedHashSet<>();
  GridView grid, pendingGrid;
  boolean down, dragging, add;
  int anchor, last, step, pendingAnchor = -1;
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
    pendingGrid = null;
    pendingAnchor = -1;
    startRange(parent, position, cell.file, false);
    if (m.page != 3 && m.page != 6 && m.all && !m.busy && m.prefs.getBoolean(ENABLED, true)) {
      held = cell;
      heldFile = cell.file;
      m.ui.postDelayed(transfer, delay());
    }
    return true;
  }

  private void lift() {
    if (!m.prefs.getBoolean(ENABLED, true) || !down || dragging || grid == null || held == null || !held.isShown()
        || held.getParent() != grid || !heldFile.equals(held.file)
        || m.dialog != null || m.busy || m.paused) return;
    FileCell cell = held;
    // The range gesture can update the live selection. Lift the original batch intact.
    List<File> batch = new ArrayList<>(prior);
    if (add) batch.add(heldFile);
    if (m.navx.drag(cell, batch)) {
      cell.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
      stop();
    }
  }

  private void cancelLift() {
    m.ui.removeCallbacks(transfer);
    held = null;
    heldFile = null;
  }

  private void startRange(GridView parent, int position, File anchorFile, boolean directDrag) {
    grid = parent;
    parent.requestDisallowInterceptTouchEvent(true);
    startX = liveRawX;
    startY = liveRawY;
    anchor = last = position;
    prior.clear();
    prior.addAll(m.selected);
    add = !prior.contains(anchorFile);
    m.sectionSwipe = false;
    if (m.navx.tracking) m.navx.releaseGesture();
    if (add) m.selected.add(anchorFile);
    else if (directDrag) m.selected.remove(anchorFile);
    if (directDrag) {
      dragging = true;
      m.frame.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }
    m.selectionChanged(true);
  }

  private void capturePendingGrid() {
    pendingGrid = null;
    pendingAnchor = -1;
    if (!m.selecting || m.dialog != null || m.page == 0 || m.fastDragging != null) return;
    if (m.footer != null) {
      m.footer.getLocationOnScreen(origin);
      if (liveRawY >= origin[1]) return;
    }
    GridView candidate = hitGrid(m.listView);
    if (candidate == null && m.navx.dual()) candidate = hitGrid(m.navx.second);
    if (candidate == null) return;
    candidate.getLocationOnScreen(origin);
    int lx = (int) (liveRawX - origin[0]);
    int ly = (int) (liveRawY - origin[1]);
    int pos = candidate.pointToPosition(lx, ly);
    if (pos < 0) {
      float best = Float.MAX_VALUE;
      for (int i = 0; i < candidate.getChildCount(); i++) {
        View child = candidate.getChildAt(i);
        float dx = child.getLeft() + child.getWidth() / 2f - lx;
        float dy = child.getTop() + child.getHeight() / 2f - ly;
        float dist = dx * dx + dy * dy;
        if (dist < best) {
          best = dist;
          pos = candidate.getFirstVisiblePosition() + i;
        }
      }
    }
    if (pos >= 0 && pos < candidate.getCount()) {
      pendingGrid = candidate;
      pendingAnchor = pos;
    }
  }

  private GridView hitGrid(GridView candidate) {
    if (candidate == null || !candidate.isShown() || candidate.getCount() == 0) return null;
    candidate.getLocationOnScreen(origin);
    if (liveRawX >= origin[0]
        && liveRawX < origin[0] + candidate.getWidth()
        && liveRawY >= origin[1]
        && liveRawY < origin[1] + candidate.getHeight()) {
      return candidate;
    }
    return null;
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
      capturePendingGrid();
      return false;
    }
    if (action == MotionEvent.ACTION_CANCEL || e.getPointerCount() > 1) {
      boolean consumed = dragging;
      stop();
      return consumed;
    }
    if (action == MotionEvent.ACTION_UP) {
      down = false;
      pendingGrid = null;
      pendingAnchor = -1;
    }
    if (grid == null && action == MotionEvent.ACTION_MOVE && pendingGrid != null) {
      if (!m.selecting || m.dialog != null || m.fastDragging != null) {
        pendingGrid = null;
        pendingAnchor = -1;
      } else {
        float dx = liveRawX - startX;
        float dy = liveRawY - startY;
        float slop = Math.max(ViewConfiguration.get(m).getScaledTouchSlop(), m.dp(8));
        if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) {
          // Direct vertical gesture: disarm swipe-select so normal scrolling proceeds cleanly.
          pendingGrid = null;
          pendingAnchor = -1;
        } else if (Math.abs(dx) > slop && Math.abs(dx) >= Math.abs(dy) * 1.15f) {
          // Horizontal swipe in select mode: enter swipe-select immediately without long-press.
          GridView target = pendingGrid;
          int pos = pendingAnchor;
          pendingGrid = null;
          pendingAnchor = -1;
          if (pos >= 0 && pos < target.getCount()) {
            startRange(target, pos, (File) target.getItemAtPosition(pos), true);
          }
        }
      }
    }
    if (grid == null) return false;
    if (action == MotionEvent.ACTION_MOVE) {
      if (!dragging && Math.hypot(liveRawX - startX, liveRawY - startY) < (add ? m.dp(3) : ViewConfiguration.get(m).getScaledTouchSlop())) return false;
      if (!dragging) {
        cancelLift();
        if (!add && anchor < grid.getCount()) {
          m.selected.remove(grid.getItemAtPosition(anchor));
          m.selectionChanged(true);
        }
      }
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
      if (!dragging && !add && anchor < grid.getCount()) {
        m.selected.remove(grid.getItemAtPosition(anchor));
        m.selectionChanged(true);
      }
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
    cancelLift();
    down = false;
    dragging = false;
    pendingGrid = null;
    pendingAnchor = -1;
    prior.clear();
    if (grid == null) return;
    grid.removeCallbacks(autoscroll);
    grid = null;
    if (m.selected.isEmpty() && m.selecting) m.clearSelection();
  }
}
