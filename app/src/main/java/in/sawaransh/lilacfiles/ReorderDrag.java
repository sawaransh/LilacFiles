package in.sawaransh.lilacfiles;

import android.view.*;
import android.widget.*;
import java.util.List;

final class ReorderDrag implements View.OnTouchListener {
  final View line;
  final int id;
  int from, to, scroll;
  float start;
  boolean moved;

  final Preferences screen;
  final Main m;
  final LinearLayout list;
  final List<Integer> enabled;
  final Runnable save;

  ReorderDrag(
      Preferences screen,
      LinearLayout list,
      List<Integer> enabled,
      View line,
      int id,
      Runnable save) {
    this.screen = screen;
    this.m = screen.m;
    this.enabled = enabled;
    this.list = list;
    this.save = save;
    this.line = line;
    this.id = id;
  }

  public boolean onTouch(View handle, MotionEvent e) {
    if (screen.sc == null) return false;
    int action = e.getActionMasked(),
        step =
            Math.max(
                1,
                line.getHeight()
                    + ((LinearLayout.LayoutParams) line.getLayoutParams()).bottomMargin);
    if (action == MotionEvent.ACTION_DOWN) {
      handle.getParent().requestDisallowInterceptTouchEvent(true);
      start = e.getRawY();
      scroll = screen.sc.getScrollY();
      from = to = enabled.indexOf(id);
      moved = false;
      line.setElevation(m.dp(7));

    } else if (action == MotionEvent.ACTION_MOVE) {
      int[] xy = new int[2];
      screen.sc.getLocationOnScreen(xy);
      float y = e.getRawY() - xy[1];
      if (y < m.dp(60)) screen.sc.scrollBy(0, -m.dp(8));
      if (y > screen.sc.getHeight() - m.dp(60)) screen.sc.scrollBy(0, m.dp(8));
      float delta = e.getRawY() - start + screen.sc.getScrollY() - scroll;
      moved |= Math.abs(delta) > m.dp(5);
      line.setTranslationY(
          Math.max(-from * step, Math.min((enabled.size() - 1 - from) * step, delta)));
      int next = Math.max(0, Math.min(enabled.size() - 1, from + Math.round(delta / step)));
      if (next != to) {
        to = next;
        handle.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        for (int i = 0; i < enabled.size(); i++)
          if (i != from) {
            float offset = i > from && i <= to ? -step : i < from && i >= to ? step : 0;
            list.getChildAt(i)
                .animate()
                .translationY(offset)
                .setDuration(135)
                .setInterpolator(Motion.EASE)
                .start();
          }
      }
    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
      handle.getParent().requestDisallowInterceptTouchEvent(false);
      if (action == MotionEvent.ACTION_UP && moved && from != to) {
        enabled.remove(from);
        enabled.add(to, id);
        save.run();
      } else {
        line.setElevation(0);

        for (int i = 0; i < list.getChildCount(); i++)
          list.getChildAt(i).animate().translationY(0).setDuration(130).start();
      }
    }
    return true;
  }
}
