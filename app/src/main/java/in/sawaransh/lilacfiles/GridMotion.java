package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Keep the file under the pinch in view. Only animate cells that are on screen. */
final class GridMotion {
  final Main m;
  GridView target;
  float initial;
  int columns, pending, anchor, offset;
  boolean captured;

  final CloudFolder connected;

  GridMotion(Main m) {
    this(m, null);
  }

  GridMotion(Main m, CloudFolder connected) {
    this.m = m;
    this.connected = connected;
  }

  GridView grid() {
    if (connected != null) return connected.grid;
    return m.page == 6 ? m.secure.grid : m.listView;
  }

  boolean gallery() {
    return connected == null && m.gallery();
  }

  boolean albumGrid() {
    return gallery() && m.categoryFolders() && m.albumDir == null;
  }

  /**
   * Uses the window's live dimensions rather than physical display orientation:
   * - Fullscreen or wide windows on external displays / DeX (width >= 520dp and wider than tall)
   *   use the landscape column preference.
   * - Portrait screens and narrow or tall floating windows automatically use the portrait
   *   column preference.
   */
  static boolean isLandscapeWindow(android.content.res.Configuration c) {
    return c != null && c.screenWidthDp >= 520 && c.screenWidthDp > c.screenHeightDp;
  }

  boolean landscapeWindow() {
    return isLandscapeWindow(m.getResources().getConfiguration());
  }

  static String keyFor(String base, boolean landscape) {
    return landscape ? base + "Land" : base;
  }

  String baseKey() {
    if (albumGrid()) return "albumColumns";
    return gallery() ? "photoColumns" : "fileColumns";
  }

  String key() {
    return keyFor(baseKey(), landscapeWindow());
  }

  int maximum() {
    return maximum(connected == null ? m.tree.fileWidth() : m.side.contentWidth());
  }

  int maximum(int width) {
    return Math.max(2, Math.min(9, width / (gallery() ? 76 : 94)));
  }

  int columns(int width) {
    int normal = Math.max(2, width / 126);
    if (connected == null && m.navx.dual()) return normal;
    if (albumGrid()) normal = Math.max(2, Math.min(landscapeWindow() ? 6 : 4, width / 160));
    return Math.max(2, Math.min(maximum(width), m.prefs.getInt(key(), normal)));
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
          && target == grid()
          && e.getPointerCount() == 2) {
        float ratio = Math.max(.2f, span(e) / initial);
        pending =
            Math.max(2, Math.min(maximum(), columns - Math.round((float) Math.log(ratio) / .31f)));
        // Preview continuously. Relayout and persist only once, even if the span
        // repeatedly crosses a column threshold.
        float scale = Math.max(.76f, Math.min(1.36f, ratio));
        target.setScaleX(scale);
        target.setScaleY(scale);
      }
      if (action == MotionEvent.ACTION_POINTER_UP
          || action == MotionEvent.ACTION_CANCEL
          || action == MotionEvent.ACTION_UP) {
        if (target != null) {
          if (action != MotionEvent.ACTION_CANCEL && target == grid() && pending != columns)
            resize(target, pending, anchor, offset);
          else
            target.animate().scaleX(1).scaleY(1).setDuration(160).setInterpolator(Motion.EASE).start();
        }
        target = null;
        if (action != MotionEvent.ACTION_POINTER_UP) captured = false;
      }
      return true;
    }
    GridView g = grid();
    if (action != MotionEvent.ACTION_POINTER_DOWN
        || e.getPointerCount() != 2
        || g == null
        || (connected == null
            ? !m.grid || m.selecting || m.navx.dual() || m.dialog != null
            : !connected.tiles || m.dialog != connected.dialog || m.fastDragging != null)
        || m.busy
        || !m.navx.pref("pinchGrid", true)) return false;
    Rect rect = new Rect();
    if (!g.getGlobalVisibleRect(rect)) return false;
    int[] location = new int[2];
    g.getLocationOnScreen(location);
    rect.offsetTo(location[0], location[1]);
    for (int i = 0; i < 2; i++)
      if (!rect.contains((int) e.getRawX(i), (int) e.getRawY(i))) return false;
    int x = (int) ((e.getRawX(0) + e.getRawX(1)) / 2) - rect.left;
    int y = (int) ((e.getRawY(0) + e.getRawY(1)) / 2) - rect.top;
    anchor = g.pointToPosition(x, y);
    initial = span(e);
    // A pinch often starts in the gutter or below the only populated row.
    if (initial < m.dp(24) || g.getChildCount() == 0) return false;
    if (anchor < 0) {
      float best = Float.MAX_VALUE;
      for (int i = 0; i < g.getChildCount(); i++) {
        View child = g.getChildAt(i);
        float dx = child.getLeft() + child.getWidth() / 2f - x;
        float dy = child.getTop() + child.getHeight() / 2f - y;
        if (dx * dx + dy * dy < best) {
          best = dx * dx + dy * dy;
          anchor = g.getFirstVisiblePosition() + i;
        }
      }
    }
    g.animate().cancel();
    g.setPivotX(x);
    g.setPivotY(y);
    pending = columns = g.getNumColumns();
    offset = g.getChildAt(anchor - g.getFirstVisiblePosition()).getTop();
    target = g;
    captured = true;
    if (connected != null) return true;
    if (m.sectionDragging) m.releasePage();
    m.sectionSwipe = false;
    if (m.dock != null) m.dock.settle();
    m.navx.releaseGesture();
    m.rangeDrag.stop();
    return true;
  }

  void resize(GridView g, int n, int focus, int y) {
    Map<Object, RectF> before = capture(g);
    for (RectF bounds : before.values()) g.getMatrix().mapRect(bounds);
    g.setScaleX(1);
    g.setScaleY(1);
    m.prefs.edit().putInt(key(), n).apply();
    g.setNumColumns(n);
    g.setSelectionFromTop(focus, y - g.getListPaddingTop());
    g.announceForAccessibility(n + " columns");
    reflow(g, before);
    g.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
  }

  static Map<Object, RectF> capture(GridView grid) {
    Map<Object, RectF> positions = new HashMap<>();
    if (!Motion.enabled()) return positions;
    for (int i = 0; i < grid.getChildCount(); i++) {
      View v = grid.getChildAt(i);
      Object key =
          v instanceof FileCell
              ? ((FileCell) v).file
              : (v.getTag() instanceof CloudFolder.Doc
                      || v.getTag() instanceof java.io.File
                      || v.getTag() instanceof String)
                  ? v.getTag()
                  : null;
      if (key != null) {
        float w = v.getWidth(), h = v.getHeight();
        RectF bounds = new RectF(0, 0, w, h);
        v.getMatrix().mapRect(bounds);
        bounds.offset(v.getLeft(), v.getTop());
        positions.put(key, bounds);
      }
    }
    return positions;
  }

  static void reflow(GridView grid, Map<Object, RectF> before) {
    if (before.isEmpty()) return;
    grid.getViewTreeObserver()
        .addOnPreDrawListener(
            new ViewTreeObserver.OnPreDrawListener() {
              public boolean onPreDraw() {
                grid.getViewTreeObserver().removeOnPreDrawListener(this);
                for (int i = 0; i < grid.getChildCount(); i++) {
                  View v = grid.getChildAt(i);
                  Object key =
                      v instanceof FileCell
                          ? ((FileCell) v).file
                          : (v.getTag() instanceof CloudFolder.Doc
                                  || v.getTag() instanceof java.io.File
                                  || v.getTag() instanceof String)
                              ? v.getTag()
                              : null;
                  RectF old = key == null ? null : before.get(key);
                  v.animate().cancel();
                  float dx = 0, dy = 0, scale = .88f;
                  if (old != null) {
                    dx = old.centerX() - v.getLeft() - v.getWidth() * .5f;
                    dy = old.centerY() - v.getTop() - v.getHeight() * .5f;
                    scale = Math.min(1.35f, Math.max(.72f, old.width() / Math.max(1, v.getWidth())));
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
                      .setDuration(240)
                      .setInterpolator(Motion.EASE)
                      .start();
                }
                return true;
              }
            });
  }
}
