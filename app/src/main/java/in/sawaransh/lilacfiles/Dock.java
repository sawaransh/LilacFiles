package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;

final class Dock extends LinearLayout {
  static final int[] pages = {0, 1, 6, 2, 3};
  static final int[] icons = {
    ic_home_fill,
    ic_folder_open,
    ic_lock_fill,
    ic_star_fill,
    ic_delete,
    ic_arrow_upward,
    ic_add,
    ic_select_all,
    ic_content_paste,
    ic_history,
    ic_search,
    ic_tab,
    ic_vertical_split
  };
  static final String[] labels = {
    "Home",
    "Browse",
    "Secure",
    "Starred",
    "Bin",
    "Up",
    "New",
    "Select all",
    "Tasks",
    "History",
    "Search",
    "Tabs",
    "Split"
  };

  static int[] order(Main m, boolean tools) {
    int[] ids = tools ? new int[] {0, 5, 6, 7, 8} : new int[] {0, 1, 2, 3, 4};
    for (int i = 0; i < 5; i++) ids[i] = m.prefs.getInt((tools ? "tool" : "dest") + i, ids[i]);
    return ids;
  }

  static int position(Main m) {
    int[] order = order(m, false);
    for (int i = 0; i < 5; i++) if (pages[order[i]] == m.page) return i;
    return 0;
  }

  static void navigate(Main m, int index) {
    if (index < 0 || index >= 5) return;
    int page = pages[order(m, false)[index]];
    if (page == m.page) return;
    int direction = Integer.compare(index, position(m));
    m.navx.remember();
    m.go(page);
    Motion.enter(m.frame.getChildAt(0), m.dp(24 * direction), 0);
  }

  final Main m;
  final boolean tools;
  final int[] ids;
  int active;
  float start, slide;
  boolean dragging;
  final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

  Dock(Main m) {
    super(m);
    this.m = m;
    tools = m.page == 1;
    ids = order(m, tools);
    active = tools ? 2 : position(m);
    slide = active;
    setBackground(m.shape(m.raised, 38));
    setElevation(m.dp(3));
    setGravity(Gravity.CENTER);
    boolean show = m.navx.pref("dockLabels", true);
    for (int i = 0; i < 5; i++) {
      int n = i, id = ids[i], color = i == active ? m.onAccent : m.sub;
      LinearLayout item = m.put(this, m.row(), 0, 56, show && i == active ? 1.42f : 1);
      item.setGravity(Gravity.CENTER);
      if (!show || i == active) {
        m.put(item, m.icon(icons[id], color), show ? 20 : 24, show ? 20 : 24, 0);
        if (show) m.gap(item, 4);
      }
      if (show) {
        TextView caption = m.put(item, m.one(labels[id], 13, color, true), WRAP, 24, 0);
        caption.setGravity(Gravity.CENTER);
        caption.setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, 2);
      }
      item.setContentDescription(labels[id]);
      item.setSelected(!tools && i == active);
      m.touch(item, 0, 32, () -> choose(n));
    }
  }

  void choose(int i) {
    if (!tools) {
      navigate(m, i);
      return;
    }
    switch (ids[i]) {
      case 0:
        m.go(0);
        break;
      case 5:
        if (!m.root.equals(m.dir)) m.openDir(m.dir.getParentFile());
        else m.toast("At storage root");
        break;
      case 6:
        m.createMenu();
        break;
      case 7:
        if (m.listView == null) m.toast("No items to select");
        else m.selectAll();
        break;
      case 8:
        m.navx.tasks();
        break;
      case 9:
        m.tools.history();
        break;
      case 10:
        m.search();
        break;
      case 11:
        m.tabsSheet();
        break;
      case 12:
        m.navx.dualToggle();
        break;
    }
  }

  @Override
  protected void dispatchDraw(Canvas c) {
    int i = (int) slide;
    View a = getChildAt(i), b = getChildAt(Math.min(4, i + 1));
    float k = slide - i;
    float left = a.getLeft() * (1 - k) + b.getLeft() * k,
        right = a.getRight() * (1 - k) + b.getRight() * k;
    paint.setColor(m.accent);
    c.drawRoundRect(
        left + m.dp(3), m.dp(5), right - m.dp(3), getHeight() - m.dp(5), m.dp(25), m.dp(25), paint);
    super.dispatchDraw(c);
  }

  @Override
  public boolean onInterceptTouchEvent(MotionEvent e) {
    if (e.getActionMasked() == 0) {
      start = e.getX();
      dragging = false;
    }
    if (e.getActionMasked() == 2
        && Math.abs(e.getX() - start) > m.dp(9)
        && m.navx.pref("dockSwipe", true)) dragging = true;
    return dragging;
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (!dragging) return true;
    float dx = (e.getX() - start) * (getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -1 : 1);
    if (tools) slide = Math.max(0, Math.min(4, active + dx * 5 / getWidth()));
    else {
      float x = e.getX();
      if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) x = getWidth() - x;
      slide = Math.max(0, Math.min(4, x * 5 / getWidth() - .5f));
    }
    invalidate();
    if (e.getActionMasked() == 1 || e.getActionMasked() == 3) {
      int target = Math.round(slide);
      slide = active;
      dragging = false;
      invalidate();
      if (e.getActionMasked() == 1 && target != active) navigate(m, position(m) + target - active);
    }
    return true;
  }
}
