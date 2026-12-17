package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;

/** Keep the file under the pinch in view. Only animate cells that are on screen. */
final class GridMotion {
  final Main m;
  GridView target;
  float initial;
  int columns, anchor, offset;
  boolean captured;

  GridMotion(Main m) {
    this.m = m;
  }

  String key() {
    return m.gallery() ? "photoColumns" : "fileColumns";
  }

  int maximum() {
    return Math.max(
        2,
        Math.min(9, m.getResources().getConfiguration().screenWidthDp / (m.gallery() ? 76 : 94)));
  }

  int columns(int width) {
    int normal = Math.max(2, width / 126);
    if (m.navx.dual()) return normal;
    return Math.max(2, Math.min(maximum(), m.prefs.getInt(key(), normal)));
  }

  float span(MotionEvent e) {
    return (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
  }

  boolean handle(MotionEvent e) {
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      captured = false;
      target = null;
    }
    if (captured) {
      if (action == MotionEvent.ACTION_MOVE
          && target != null
          && target == m.listView
          && e.getPointerCount() == 2) {
        float ratio = Math.max(.2f, span(e) / initial);
        int n =
            Math.max(2, Math.min(maximum(), columns - Math.round((float) Math.log(ratio) / .31f)));
        if (n != target.getNumColumns() && n != m.prefs.getInt(key(), columns))
          resize(target, n, anchor, offset);
      }
      if (action == MotionEvent.ACTION_POINTER_UP
          || action == MotionEvent.ACTION_CANCEL
          || action == MotionEvent.ACTION_UP) {
        if (target != null && target == m.listView) settle(target);
        target = null;
        if (action != MotionEvent.ACTION_POINTER_UP) captured = false;
      }
      return true;
    }
    GridView g = m.listView;
    if (action != MotionEvent.ACTION_POINTER_DOWN
        || e.getPointerCount() != 2
        || g == null
        || !m.grid
        || m.selecting
        || m.navx.dual()
        || m.dialog != null
        || m.busy
        || !m.navx.pref("pinchGrid", true)) return false;
    Rect rect = new Rect();
    if (!g.getGlobalVisibleRect(rect)) return false;
    for (int i = 0; i < 2; i++)
      if (!rect.contains((int) e.getRawX(i), (int) e.getRawY(i))) return false;
    int x = (int) ((e.getRawX(0) + e.getRawX(1)) / 2) - rect.left;
    int y = (int) ((e.getRawY(0) + e.getRawY(1)) / 2) - rect.top;
    anchor = g.pointToPosition(x, y);
    initial = span(e);
    if (anchor < 0 || initial < m.dp(24)) return false;
    columns = g.getNumColumns();
    offset = g.getChildAt(anchor - g.getFirstVisiblePosition()).getTop();
    target = g;
    captured = true;
    if (m.sectionDragging) m.releasePage();
    m.sectionSwipe = false;
    if (m.dock != null) m.dock.settle();
    m.navx.releaseGesture();
    m.rangeDrag.stop();
    return true;
  }

  void settle(GridView g) {
    if (g.getNumColumns() != columns) g.announceForAccessibility(g.getNumColumns() + " columns");
  }

  void resize(GridView g, int n, int focus, int y) {
    Map<File, RectF> before = capture(g);
    m.prefs.edit().putInt(key(), n).apply();
    g.setNumColumns(n);
    g.setSelectionFromTop(focus, y);
    reflow(g, before);
    if (m.navx.pref("haptic", true)) g.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
  }

  static Map<File, RectF> capture(GridView grid) {
    Map<File, RectF> positions = new HashMap<>();
    if (!Motion.enabled()) return positions;
    for (int i = 0; i < grid.getChildCount(); i++) {
      View v = grid.getChildAt(i);
      if (v instanceof FileCell) {
        float w = v.getWidth(), h = v.getHeight();
        positions.put(
            ((FileCell) v).file, new RectF(v.getX(), v.getY(), v.getX() + w, v.getY() + h));
      }
    }
    return positions;
  }

  static void reflow(GridView grid, Map<File, RectF> before) {
    if (before.isEmpty()) return;
    grid.getViewTreeObserver()
        .addOnPreDrawListener(
            new ViewTreeObserver.OnPreDrawListener() {
              public boolean onPreDraw() {
                grid.getViewTreeObserver().removeOnPreDrawListener(this);
                for (int i = 0; i < grid.getChildCount(); i++) {
                  View v = grid.getChildAt(i);
                  if (!(v instanceof FileCell)) continue;
                  RectF old = before.get(((FileCell) v).file);
                  v.animate().cancel();
                  float dx = 0, dy = 0, scale = .94f;
                  if (old != null) {
                    dx = old.centerX() - v.getLeft() - v.getWidth() * .5f;
                    dy = old.centerY() - v.getTop() - v.getHeight() * .5f;
                    scale = Math.min(1.1f, Math.max(.9f, old.width() / Math.max(1, v.getWidth())));
                  }
                  v.setTranslationX(dx);
                  v.setTranslationY(dy);
                  v.setScaleX(scale);
                  v.setScaleY(scale);
                  v.setAlpha(old == null ? .35f : 1);
                  v.animate()
                      .translationX(0)
                      .translationY(0)
                      .scaleX(1)
                      .scaleY(1)
                      .alpha(1)
                      .setDuration(245)
                      .setInterpolator(Motion.EASE)
                      .start();
                }
                return true;
              }
            });
  }
}
