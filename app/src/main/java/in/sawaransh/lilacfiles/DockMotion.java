package in.sawaransh.lilacfiles;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.*;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Scroll the content behind the dock. Only translate the dock, never resize the viewport. */
final class DockMotion {
  private final Main m;
  private boolean hidden;
  private int travel;
  private View source;

  DockMotion(Main m) {
    this.m = m;
  }

  float fixed;
  int highlight, onHighlight;
  private final Path corner = new Path();
  private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);

  int surface() {
    return fixed > 0 && m.side.wide() ? m.blend(m.raised, m.panel, fixed) : m.raised;
  }

  // Round only the inside join with the rail. Mirroring keeps the radius on the start edge.
  void drawJoin(Canvas canvas, int edge, int width, boolean rtl) {
    if (fixed <= 0 || !m.side.wide()) return;
    float r = m.dp(20) * fixed;
    int save = canvas.save();
    canvas.translate(rtl ? width : 0, edge);
    if (rtl) canvas.scale(-1, 1);
    corner.rewind();
    corner.moveTo(0, -r);
    corner.cubicTo(0, -.448f * r, .448f * r, 0, r, 0);
    corner.lineTo(0, 0);
    corner.close();
    fill.setColor(surface());
    canvas.drawPath(corner, fill);
    canvas.restoreToCount(save);
  }

  private ValueAnimator transition;
  private final Set<View> scrollables = Collections.newSetFromMap(new WeakHashMap<>());

  void changeStyle(boolean floating) {
    if (transition != null) transition.cancel();
    show();
    float end = floating ? 0 : 1;
    if (!Motion.enabled() || m.dock == null || !m.dock.isLaidOut()) {
      fixed = end;
      layout();
      return;
    }
    transition = ValueAnimator.ofFloat(fixed, end);
    transition.setDuration(260);
    transition.setInterpolator(Motion.EASE);
    transition.addUpdateListener(
        a -> {
          fixed = (float) a.getAnimatedValue();
          layout();
        });
    transition.start();
  }

  private void inset(View view) {
    // Keep the last row reachable, including when the bar slides back into view.
    int quickActions = m.page == 1 && view instanceof FastScroll.Grid ? m.dp(80) : 0;
    view.setPadding(0, 0, 0, quickActions + Math.round(m.dp(82) * (1 - fixed)));
  }

  void layout() {
    float floating = 1 - fixed;
    int top = Math.round(m.dp(7) * floating), bottom = Math.round(m.dp(14) * floating);
    int side = Math.round(m.dp(10) * floating);
    if (m.dock != null) {
      View holder = (View) m.dock.getParent();
      holder.setPadding(side, top, side, bottom);
      m.dock.setElevation(m.dp(3) * floating);
      m.dock.requestLayout();
      m.dock.invalidate();
      // Crossfade the scrolling scrim into the full-width fixed surface.
      m.footer.getBackground().setAlpha(Math.round(255 * floating));
      holder.setBackgroundColor((surface() & 0xffffff) | (Math.round(255 * fixed) << 24));
    }
    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) m.footer.getLayoutParams();
    lp.topMargin =
        m.dock == null || m.page == 0 && !m.all
            ? 0
            : -top - bottom - Math.round((m.dp(48) + 2 * m.dp(5)) * floating);
    m.footer.setLayoutParams(lp);
    for (View view : scrollables) inset(view);
    m.frame.invalidate();
  }

  void reset() {
    if (transition != null) transition.cancel();
    fixed = m.navx.pref("floatingDock", true) ? 0 : 1;
    if (m.footer != null) m.footer.animate().cancel();
    hidden = false;
    source = null;
    travel = 0;
  }

  void watch(AbsListView grid) {
    grid.setClipToPadding(false);
    scrollables.add(grid);
    inset(grid);
    grid.setOnScrollListener(
        new AbsListView.OnScrollListener() {
          int first = -1, top;
          boolean scrolling;

          public void onScrollStateChanged(AbsListView view, int state) {
            scrolling = state != SCROLL_STATE_IDLE;
            if (state == SCROLL_STATE_TOUCH_SCROLL) {
              travel = 0;
              if (view == m.tree.list) m.tree.reveal = null;
            }
          }

          public void onScroll(AbsListView view, int position, int visible, int count) {
            if (view.getChildCount() == 0) {
              first = -1;
              return;
            }
            View row = view.getChildAt(0);
            int y = row.getTop();
            if (scrolling && first >= 0) {
              GridView tiles = grid instanceof GridView ? (GridView) grid : null;
              int columns = tiles == null ? 1 : Math.max(1, tiles.getNumColumns());
              int spacing = tiles == null ? 0 : tiles.getVerticalSpacing();
              int rows = (position - first) / columns;
              scroll(grid, top - y + rows * (row.getHeight() + spacing));
            }
            if (position != first && view.getAdapter() instanceof FileRows)
              ((FileRows) view.getAdapter()).prefetch(view, position, visible, position > first ? 1 : -1);
            first = position;
            top = y;
          }
        });
  }

  void watch(ScrollView scroll) {
    scrollables.add(scroll);
    inset(scroll);
    scroll.setClipToPadding(false);
    scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> scroll(v, y - oldY));
  }

  void scroll(View view, int delta) {
    if (m.fastDragging != null
        || fixed > 0
        || m.footer == null
        || m.dock == null
        || m.selecting
        || m.busy
        || m.dialog != null
        || !view.isShown()) return;
    if (!view.canScrollVertically(-1) || !view.canScrollVertically(1)) {
      show();
      return;
    }
    if (delta == 0) return;
    if (source != view || Integer.signum(travel) != Integer.signum(delta)) travel = 0;
    source = view;
    travel += delta;
    if (Math.abs(travel) >= m.dp(9)) {
      setHidden(travel > 0);
      travel = 0;
    }
  }

  void show() {
    travel = 0;
    setHidden(false);
  }

  private void setHidden(boolean hide) {
    if (hidden == hide || m.footer == null) return;
    if (hide && m.getSystemService(AccessibilityManager.class).isTouchExplorationEnabled()) return;
    hidden = hide;
    View bar = m.footer;
    bar.animate().cancel();
    float target = hide ? bar.getHeight() + m.frame.getPaddingBottom() + m.dp(4) : 0;
    if (Motion.enabled() && bar.isLaidOut())
      bar.animate()
          .translationY(target)
          .setDuration(hide ? 165 : 210)
          .setInterpolator(Motion.EASE)
          .start();
    else bar.setTranslationY(target);
    m.browseFab.onDockHidden(hide);
  }
}
