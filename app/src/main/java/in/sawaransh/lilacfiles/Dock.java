package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import java.util.Arrays;

/** A continuous page coordinate drives the indicator, label reveal and icon positions. */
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
    ic_vertical_split,
    ic_content_copy,
    ic_more_horiz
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
    "Split",
    "Copy",
    "More"
  };
  static final int[] browse = {0, 13, 6, 7, 4, 14};
  static final String TOOL_KEY = "browseSlot";

  static int[] order(Main m, boolean tools) {
    int[] ids = tools ? browse.clone() : new int[] {0, 1, 2, 3, 4};
    for (int i = 0; i < ids.length; i++)
      ids[i] = m.prefs.getInt((tools ? TOOL_KEY : "dest") + i, ids[i]);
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
  final boolean tools, captions;
  final int[] ids, destinations, toolIds;
  final int active;
  final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
  final Drawable[] glyphs = new Drawable[icons.length];
  float start, slide, toolMix;
  boolean fromActive;
  boolean dragging;
  ValueAnimator animator;

  Dock(Main m, Dock previous) {
    super(m);
    this.m = m;
    tools = m.page == 1;
    destinations = order(m, false);
    toolIds = order(m, true);
    ids = tools ? toolIds : destinations;
    active = position(m);
    captions = m.navx.pref("dockLabels", true);
    setBackground(m.shape(m.raised, 32));
    setElevation(m.dp(3));
    setPadding(m.dp(5), m.dp(5), m.dp(5), m.dp(5));
    setClipChildren(false);
    text.setTypeface(Typeface.create(Typeface.SANS_SERIF, 600, false));
    text.setTextSize(m.dp(13));
    for (int i = 0; i < ids.length; i++) {
      final int slot = i;
      View item = new View(m);
      addView(item, new LayoutParams(0, m.dp(48), 1));
      item.setContentDescription(labels[ids[i]]);
      item.setTooltipText(labels[ids[i]]);
      item.setSelected(!tools && i == active);
      m.touch(item, 0, 25, () -> choose(slot));
    }
    slide = active;
    toolMix = tools ? 1 : 0;
    if (previous != null && Arrays.equals(previous.destinations, destinations)) {
      slide = previous.slide;
      toolMix = previous.toolMix;
      settle();
    }
  }

  @Override
  protected void onMeasure(int w, int h) {
    int preferred = m.dp(tools ? 310 : captions ? 318 : 270);
    super.onMeasure(
        MeasureSpec.makeMeasureSpec(
            Math.min(preferred, MeasureSpec.getSize(w)), MeasureSpec.EXACTLY),
        h);
  }

  float emphasis(int i) {
    return Math.max(0, 1 - Math.abs(slide - i));
  }

  float extra() {
    return captions ? Math.min(m.dp(58), Math.max(0, getWidth() - m.dp(250))) : 0;
  }

  float step() {
    return (getWidth() - 2 * getPaddingLeft() - extra()) / 5;
  }

  float center(float page) {
    return getPaddingLeft() + step() * (page + .5f) + extra() / 2;
  }

  boolean rtl() {
    return getLayoutDirection() == LAYOUT_DIRECTION_RTL;
  }

  @Override
  protected void onLayout(boolean changed, int l, int t, int r, int b) {
    // Set hit regions to the settled geometry. Animation only invalidates this small view.
    int x = getPaddingLeft();
    for (int i = 0; i < ids.length; i++) {
      int next =
          tools
              ? getPaddingLeft() + Math.round((getWidth() - 2 * getPaddingLeft()) * (i + 1) / 6f)
              : getPaddingLeft() + Math.round(step() * (i + 1) + (i >= active ? extra() : 0));
      getChildAt(i)
          .layout(
              rtl() ? getWidth() - next : x,
              getPaddingTop(),
              rtl() ? getWidth() - x : next,
              getHeight() - getPaddingBottom());
      x = next;
    }
  }

  void glyph(Canvas c, int id, float x, int color, float alpha) {
    if (alpha <= 0) return;
    if (glyphs[id] == null) glyphs[id] = m.getDrawable(icons[id]).mutate();
    Drawable d = glyphs[id];
    int radius = m.dp(11.5f), cx = Math.round(x), cy = getHeight() / 2;
    d.setBounds(cx - radius, cy - radius, cx + radius, cy + radius);
    d.setTint(color);
    d.setAlpha(Math.round(255 * alpha));
    d.draw(c);
  }

  @Override
  protected void dispatchDraw(Canvas c) {
    float width = getWidth(), mid = getHeight() / 2f, pad = getPaddingLeft();
    float toolStep = (width - 2 * pad) / 6;
    float end = pad + toolStep * 2.5f;
    float x = center(slide) * (1 - toolMix) + end * toolMix;
    if (rtl()) x = width - x;
    float half = ((step() + extra()) * (1 - toolMix) + m.dp(46) * toolMix) / 2;
    paint.setColor(m.accent);
    c.drawRoundRect(x - half, pad, x + half, getHeight() - pad, mid, mid, paint);
    if (toolMix < 1) {
      float left = pad;
      for (int i = 0; i < 5; i++) {
        int id = destinations[i];
        float k = emphasis(i), w = step() + extra() * k;
        float cx = rtl() ? width - left - w / 2 : left + w / 2;
        left += w;
        float size =
            Math.min(
                m.dp(13),
                m.dp(13)
                    * (step() + extra() - m.dp(36))
                    / Math.max(1, text.measureText(labels[id])));
        boolean show = captions && extra() >= m.dp(30);
        if (show) {
          text.setTextSize(size);
          float labelWidth = text.measureText(labels[id]);
          float offset = (labelWidth + m.dp(6)) * k * k / 2 * (rtl() ? -1 : 1);
          cx -= offset;
          text.setColor(m.onAccent);
          text.setAlpha(Math.round(255 * (1 - toolMix) * Math.max(0, 2 * k - 1)));
          c.drawText(
              labels[id],
              cx + (rtl() ? -m.dp(17) - labelWidth : m.dp(17)),
              mid - (text.ascent() + text.descent()) / 2,
              text);
          text.setTextSize(m.dp(13));
        }
        glyph(c, id, cx, m.blend(m.sub, m.onAccent, k), 1 - toolMix);
      }
    }
    if (toolMix > 0)
      for (int i = 0; i < 6; i++) {
        float cx = pad + toolStep * (i + .5f);
        glyph(c, toolIds[i], rtl() ? width - cx : cx, i == 2 ? m.onAccent : m.fg, toolMix);
      }
    super.dispatchDraw(c);
  }

  void preview(float distance) {
    if (animator != null) animator.cancel();
    slide = Math.max(0, Math.min(4, active + Math.max(-1, Math.min(1, distance))));
    invalidate();
  }

  void settle() {
    if (animator != null) animator.cancel();
    float from = slide, mix = toolMix, target = tools ? 1 : 0;
    if (!Motion.enabled() || (from == active && mix == target)) {
      slide = active;
      toolMix = target;
      invalidate();
      return;
    }
    animator = ValueAnimator.ofFloat(0, 1);
    animator.setDuration(260);
    animator.setInterpolator(Motion.EASE);
    animator.addUpdateListener(
        a -> {
          float f = (float) a.getAnimatedValue();
          slide = from + (active - from) * f;
          toolMix = mix + (target - mix) * f;
          invalidate();
        });
    animator.start();
  }

  @Override
  protected void onDetachedFromWindow() {
    if (animator != null) animator.cancel();
    super.onDetachedFromWindow();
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
      case 4:
        m.go(3);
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
      case 13:
        m.beginCopy();
        break;
      case 14:
        m.options();
        break;
    }
  }

  @Override
  public boolean onInterceptTouchEvent(MotionEvent e) {
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
      start = e.getX();
      dragging = false;
      View selected = getChildAt(active);
      fromActive = start >= selected.getLeft() && start <= selected.getRight();
    }
    if (e.getActionMasked() == MotionEvent.ACTION_MOVE
        && Math.abs(e.getX() - start) > m.dp(7)
        && m.navx.pref("dockSwipe", true)) {
      dragging = true;
      if (animator != null) animator.cancel();
      track(e.getX());
    }
    return dragging;
  }

  // Interpolate between the original hit targets so expanding a label never moves
  // the drop target underneath a finger. Keep the initial grip point on the active slot.
  float anchor(int index) {
    if (index == active && fromActive) return rtl() ? getWidth() - start : start;
    View item = getChildAt(index);
    float mid = (item.getLeft() + item.getRight()) * .5f;
    return rtl() ? getWidth() - mid : mid;
  }

  void track(float x) {
    if (tools) {
      float dx = (x - start) * (rtl() ? -1 : 1);
      slide = Math.max(0, Math.min(4, active + dx / step()));
      toolMix = Math.max(0, 1 - Math.abs(dx) / m.dp(44));
    } else {
      float finger = rtl() ? getWidth() - x : x;
      int i = 0;
      while (i < 3 && finger > anchor(i + 1)) i++;
      float left = anchor(i);
      slide = i + Math.max(0, Math.min(1, (finger - left) / (anchor(i + 1) - left)));
      toolMix = 0;
    }
    invalidate();
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (!dragging) return true;
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_MOVE) track(e.getX());
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
      dragging = false;
      int target = Math.round(slide);
      if (action == MotionEvent.ACTION_UP && target != active) navigate(m, target);
      else settle();
    }
    return true;
  }
}
