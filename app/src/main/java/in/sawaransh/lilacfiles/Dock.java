package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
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
    0,
    ic_history,
    ic_search,
    ic_tab,
    ic_vertical_split,
    ic_content_copy,
    ic_more_horiz,
    ic_drive_file_move,
    ic_close,
    ic_sync,
    ic_history,
    ic_delete_forever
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
    "",
    "History",
    "Search",
    "Tabs",
    "Split",
    "Copy",
    "More",
    "Move",
    "Cancel selection",
    "Invert",
    "Restore",
    "Delete permanently"
  };
  static final int[] fileActions = {13, 15, 7, 4, 14};
  static final int[] binActions = {16, 7, 17, 18, 19};
  static final int[] browse = {0, 13, 10, 6, 7, 14, 4};
  static final String TOOL_KEY = "browseSlot";

  static final int[] allTools = {0, 13, 10, 6, 7, 14, 4, 5, 9, 11, 12};

  static String key(boolean tools) {
    return tools ? "browseLayout" : "mainLayout";
  }

  static int[] order(Main m, boolean tools) {
    int[] defaults = tools ? browse : new int[] {0, 1, 2, 3, 4};
    String saved = m.prefs.getString(key(tools), null);
    if (tools && "0,13,6,7,4,14".equals(saved)) return browse.clone();
    if (saved == null) {
      if (tools && !m.prefs.contains(TOOL_KEY + 0)) return browse.clone();
      int[] previous = tools ? new int[] {0, 13, 6, 7, 4, 14} : defaults.clone();
      for (int i = 0; i < previous.length; i++)
        previous[i] = m.prefs.getInt((tools ? TOOL_KEY : "dest") + i, previous[i]);
      if (tools && Arrays.equals(previous, new int[] {0, 13, 6, 7, 4, 14})) return browse.clone();
      if (!contains(previous, 8)) return previous;
      int[] kept = Arrays.stream(previous).filter(id -> id != 8).toArray();
      return kept.length == 0 ? defaults.clone() : kept;
    }
    try {
      int[] result =
          Arrays.stream(saved.split(","))
              .mapToInt(Integer::parseInt)
              .filter(id -> id != 8)
              .distinct()
              .toArray();
      if (result.length < (tools ? 1 : 2) || result.length > defaults.length)
        return defaults.clone();
      for (int id : result)
        if (tools ? !contains(allTools, id) : id < 0 || id >= pages.length) return defaults.clone();
      if (!tools && (!contains(result, 0) || !contains(result, 1))) return defaults.clone();
      return result;
    } catch (NumberFormatException e) {
      return defaults.clone();
    }
  }

  static boolean contains(int[] ids, int id) {
    for (int value : ids) if (value == id) return true;
    return false;
  }

  static int position(Main m) {
    int[] order = order(m, false);
    for (int i = 0; i < order.length; i++) if (pages[order[i]] == m.page) return i;
    return 0;
  }

  static void navigate(Main m, int index) {
    int[] visible = order(m, false);
    if (index < 0 || index >= visible.length) return;
    int page = pages[visible[index]];
    if (page == m.page) return;
    int direction = Integer.compare(index, position(m));
    m.navx.remember();
    m.go(page);
    if (m.page != page) return;
    if (m.frame.getLayoutDirection() == LAYOUT_DIRECTION_RTL) direction = -direction;
    for (int i = 0; i < m.frame.getChildCount(); i++) {
      View part = m.frame.getChildAt(i);
      if (part != m.footer && part.getVisibility() == VISIBLE)
        Motion.enter(part, m.dp(16 * direction), 0);
    }
  }

  final Main m;
  final boolean tools, captions;
  final int[] ids, destinations, toolIds;
  final int active;
  final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
  final Drawable[] glyphs = new Drawable[icons.length];
  float start, slide, toolMix, actionMix;
  final int[] actions;
  boolean picking;
  boolean fromActive;
  boolean dragging;
  ValueAnimator animator;

  Dock(Main m, Dock previous) {
    super(m);
    this.m = m;
    tools = m.page == 1;
    actions = m.page == 3 ? binActions : fileActions;
    picking = !tools && m.selecting;
    actionMix = picking ? 1 : 0;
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
    buildTargets();
    slide = active;
    toolMix = tools ? 1 : 0;
    if (!picking && previous != null && Arrays.equals(previous.destinations, destinations)) {
      slide = previous.slide;
      toolMix = previous.toolMix;
      settle();
    }
  }

  void buildTargets() {
    removeAllViews();
    for (int i = 0; i < (picking ? actions.length : ids.length); i++) {
      final int slot = i;
      View item = new View(m);
      addView(item, new LayoutParams(0, m.dp(48), 1));
      describe(i);
      m.touch(item, 0, 25, () -> choose(slot));
    }
  }

  @Override
  protected void onMeasure(int w, int h) {
    int preferred =
        m.dp(
            tools
                ? Math.max(10 + 50 * toolIds.length, 10 + 32 * destinations.length)
                : Math.max(260, 10 + 50 * ids.length + (captions ? 58 : 0)));
    super.onMeasure(
        MeasureSpec.makeMeasureSpec(
            Math.min(preferred, MeasureSpec.getSize(w)), MeasureSpec.EXACTLY),
        h);
  }

  float emphasis(int i) {
    return Math.max(0, 1 - Math.abs(slide - i));
  }

  float extra() {
    return captions
        ? Math.min(m.dp(58), Math.max(0, getWidth() - m.dp(10 + 48 * destinations.length)))
        : 0;
  }

  float step() {
    return (getWidth() - 2 * getPaddingLeft() - extra()) / destinations.length;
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
    for (int i = 0; i < getChildCount(); i++) {
      int next =
          tools || picking
              ? getPaddingLeft()
                  + Math.round(
                      (getWidth() - 2 * getPaddingLeft()) * (i + 1) / (float) getChildCount())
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
    float toolStep = (width - 2 * pad) / toolIds.length;
    int plus = -1;
    for (int i = 0; i < toolIds.length; i++) if (toolIds[i] == 6) plus = i;
    float end = pad + toolStep * (Math.max(0, plus) + .5f);
    float x = center(slide) * (1 - toolMix) + end * toolMix;
    x += (width / 2 - x) * actionMix;
    if (rtl()) x = width - x;
    float half =
        ((step() + extra()) * (1 - toolMix) + Math.min(m.dp(46), toolStep - m.dp(2)) * toolMix) / 2;
    half += (m.dp(23) - half) * actionMix;
    paint.setColor(m.accent);
    if (plus < 0) paint.setAlpha(Math.round(255 * (1 - toolMix)));
    c.drawRoundRect(x - half, pad, x + half, getHeight() - pad, mid, mid, paint);
    float navAlpha = (1 - toolMix) * (1 - actionMix);
    if (navAlpha > 0) {
      float left = pad;
      for (int i = 0; i < destinations.length; i++) {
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
          text.setAlpha(Math.round(255 * navAlpha * Math.max(0, 2 * k - 1)));
          c.drawText(
              labels[id],
              cx + (rtl() ? -m.dp(17) - labelWidth : m.dp(17)),
              mid - (text.ascent() + text.descent()) / 2,
              text);
          text.setTextSize(m.dp(13));
        }
        glyph(c, id, cx, m.blend(m.sub, m.onAccent, k), navAlpha);
      }
    }
    if (toolMix > 0)
      for (int i = 0; i < toolIds.length; i++) {
        float cx = pad + toolStep * (i + .5f);
        glyph(
            c,
            toolIds[i],
            rtl() ? width - cx : cx,
            i == plus ? m.onAccent : m.fg,
            toolMix * (tools && !getChildAt(i).isEnabled() ? .38f : 1f));
      }
    if (actionMix > 0) {
      float spacing = (width - 2 * pad) / 5;
      for (int i = 0; i < actions.length; i++) {
        float cx = pad + spacing * (i + .5f);
        cx += (width / 2 - cx) * .15f * (1 - actionMix);
        glyph(c, actions[i], rtl() ? width - cx : cx, i == 2 ? m.onAccent : m.fg, actionMix);
      }
    }
    super.dispatchDraw(c);
  }

  void preview(float distance) {
    if (animator != null) animator.cancel();
    slide =
        Math.max(
            0, Math.min(destinations.length - 1, active + Math.max(-1, Math.min(1, distance))));
    if (tools) toolMix = Math.max(0, 1 - Math.abs(distance) * 2);
    invalidate();
  }

  void settle() {
    if (animator != null) animator.cancel();
    float from = slide, mix = toolMix, target = tools ? 1 : 0;
    float oldActions = actionMix, newActions = picking ? 1 : 0;
    if (!Motion.enabled() || (from == active && mix == target && oldActions == newActions)) {
      actionMix = newActions;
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
          actionMix = oldActions + (newActions - oldActions) * f;
          invalidate();
        });
    animator.start();
  }

  @Override
  protected void onDetachedFromWindow() {
    if (animator != null) animator.cancel();
    super.onDetachedFromWindow();
  }

  void describe(int i) {
    View item = getChildAt(i);
    int id = picking ? actions[i] : ids[i];
    String title = picking && id == 4 ? "Move to bin" : labels[id];
    item.setContentDescription(title);
    item.setTooltipText(title);
    item.setSelected(!picking && !tools && i == active);
  }

  void selectionState() {
    if (!tools) {
      if (picking == m.selecting) return;
      picking = m.selecting;
      if (actions.length != ids.length) buildTargets();
      else for (int i = 0; i < ids.length; i++) describe(i);
      requestLayout();
      settle();
      return;
    }
    boolean empty = m.selected.isEmpty();
    for (int i = 0; i < ids.length; i++) {
      View item = getChildAt(i);
      boolean enabled = !(m.selecting && empty && ids[i] == 13);
      if (item.isEnabled() != enabled) {
        item.setEnabled(enabled);
        invalidate();
      }
      String hint =
          ids[i] == 4 && !empty
              ? "Move to bin"
              : ids[i] == 14 && !empty ? "Selection options" : labels[ids[i]];
      if (!hint.equals(item.getContentDescription())) {
        item.setContentDescription(hint);
        item.setTooltipText(hint);
      }
    }
  }

  void choose(int i) {
    if (!tools && !picking) {
      navigate(m, i);
      return;
    }
    switch (picking ? actions[i] : ids[i]) {
      case 15:
        m.chooseDestination(new ArrayList<>(m.selected), true);
        break;
      case 16:
        m.clearSelection();
        break;
      case 17:
        m.tools.invert();
        break;
      case 18:
        m.restore(new ArrayList<>(m.selected));
        break;
      case 19:
        m.remove(new ArrayList<>(m.selected), true);
        break;
      case 0:
        m.go(0);
        break;
      case 4:
        if (!m.selected.isEmpty()) m.remove(new ArrayList<>(m.selected), false);
        else m.go(3);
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
        if (!m.selected.isEmpty()) m.chooseDestination(new ArrayList<>(m.selected), false);
        else m.beginCopy();
        break;
      case 14:
        if (!m.selected.isEmpty()) m.selectionOptions();
        else m.options();
        break;
    }
  }

  @Override
  public boolean onInterceptTouchEvent(MotionEvent e) {
    if (m.selecting) return false;
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
      start = e.getX();
      dragging = false;
      View selected = tools ? null : getChildAt(active);
      fromActive = selected != null && start >= selected.getLeft() && start <= selected.getRight();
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
      slide = Math.max(0, Math.min(destinations.length - 1, active + dx / step()));
      toolMix = Math.max(0, 1 - Math.abs(dx) / m.dp(44));
    } else {
      float finger = rtl() ? getWidth() - x : x;
      int i = 0;
      while (i < destinations.length - 2 && finger > anchor(i + 1)) i++;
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
