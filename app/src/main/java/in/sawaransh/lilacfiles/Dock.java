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
  static final int[] mainDestinations = {0, 1, 21, 2, 3, 4};

  static int destinationPage(int id) {
    if (id == 21) return 7;
    return id >= 0 && id < pages.length ? pages[id] : -1;
  }

  static boolean isDestination(int id) {
    return destinationPage(id) >= 0;
  }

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
    ic_delete_forever,
    ic_check_box,
    ic_toolbox,
    ic_share,
    ic_folder_zip_fill,
    ic_star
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
    "Delete permanently",
    "Select files",
    "Toolbox",
    "Share",
    "Create archive",
    "Star"
  };
  static final int STAR = 24;
  static final int[] fileActions = {13, 15, 22, STAR, 4, 14};
  static final int[] allFileActions = {13, 15, 22, STAR, 4, 23, 7, 17, 16, 14};
  static final int[] binActions = {16, 7, 17, 18, 19};
  static final int[] browse = {0, 13, 6, 14, 4};
  static final int MAX_TOOLS = 7;
  static final String TOOL_KEY = "browseSlot";

  static final int[] allTools = {0, 13, 20, 6, 21, 14, 4, 23, 7, 5, 9, 11, 12};

  static int[] selectionOrder(Main m) {
    String saved = m.prefs.getString("selectionLayout", null);
    if (saved == null) return fileActions.clone();
    try {
      int[] result =
          Arrays.stream(saved.split(","))
              .mapToInt(Integer::parseInt)
              .distinct()
              .toArray();
      if (result.length < 1 || result.length > MAX_TOOLS) return fileActions.clone();
      for (int id : result) if (!contains(allFileActions, id)) return fileActions.clone();
      return result;
    } catch (NumberFormatException e) {
      return fileActions.clone();
    }
  }

  static int[] selectionActions(Main m) {
    return m.page == 3 ? binActions : selectionOrder(m);
  }

  static String key(boolean tools) {
    return tools ? "browseLayout" : "mainLayout";
  }

  static int[] order(Main m, boolean tools) {
    int[] defaults = tools ? browse : mainDestinations;
    String saved = m.prefs.getString(key(tools), null);
    if (tools
        && ("0,13,6,7,4,14".equals(saved) || "0,13,10,6,7,14,4".equals(saved)))
      return browse.clone();
    if (!tools && "0,1,2,3,4".equals(saved)) return mainDestinations.clone();
    if (saved == null) {
      if (tools && !m.prefs.contains(TOOL_KEY + 0)) return browse.clone();
      if (!tools && !m.prefs.contains("dest0")) return mainDestinations.clone();
      int[] previous = tools ? new int[] {0, 13, 6, 7, 4, 14} : new int[] {0, 1, 2, 3, 4};
      for (int i = 0; i < previous.length; i++)
        previous[i] = m.prefs.getInt((tools ? TOOL_KEY : "dest") + i, previous[i]);
      if (tools
          && (Arrays.equals(previous, new int[] {0, 13, 6, 7, 4, 14})
              || Arrays.equals(previous, new int[] {0, 13, 10, 6, 7, 14, 4})))
        return browse.clone();
      if (!tools && Arrays.equals(previous, new int[] {0, 1, 2, 3, 4}))
        return mainDestinations.clone();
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
      if (result.length < (tools ? 1 : 2)
          || result.length > (tools ? MAX_TOOLS : mainDestinations.length))
        return defaults.clone();
      for (int id : result)
        if (tools ? !contains(allTools, id) : !isDestination(id)) return defaults.clone();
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
    for (int i = 0; i < order.length; i++) if (destinationPage(order[i]) == m.page) return i;
    return 0;
  }

  static void navigate(Main m, int index) {
    int[] visible = order(m, false);
    if (index < 0 || index >= visible.length) return;
    int page = destinationPage(visible[index]);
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
  final DockPose current = new DockPose(), nav = new DockPose(), target = new DockPose();
  DockPose origin;
  float crossing = 1;
  // During a page swipe blend directly between the two endpoint layouts.
  int swipePage = -1;
  int outlineInset;

  Dock(Main m, Dock previous) {
    super(m);
    this.m = m;
    tools = false;
    actions = selectionActions(m);
    picking = m.selecting;
    actionMix = picking ? 1 : 0;
    destinations = order(m, false);
    toolIds = order(m, true);
    ids = tools ? toolIds : destinations;
    active = position(m);
    captions = m.navx.pref("dockLabels", true);
    setOutlineProvider(
        new ViewOutlineProvider() {
          @Override
          public void getOutline(View view, Outline outline) {
            outline.setRoundRect(
                outlineInset, 0, getWidth() - outlineInset, getHeight(), getHeight() / 2f);
          }
        });
    setElevation(m.dp(3));
    setPadding(m.dp(5), m.dp(5), m.dp(5), m.dp(5));
    setClipChildren(false);
    text.setTypeface(Typeface.create(Typeface.SANS_SERIF, 600, false));
    text.setTextSize(m.dp(13));
    buildTargets();
    slide = active;
    toolMix = tools ? 1 : 0;
    if (previous != null && previous.current.width > 0 && Motion.enabled()) {
      slide = previous.slide;
      toolMix = previous.toolMix;
      actionMix = previous.actionMix;
      if (previous.tools != tools
          || previous.picking != picking
          || previous.crossing < 1
          || previous.captions != captions
          || !Arrays.equals(previous.ids, ids)
          || previous.toolMix > 0 && previous.toolMix < 1) {
        origin = previous.current;
        crossing = 0;
      }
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

  // A fixed canvas keeps layout, elevation and the touch regions stable as the capsule changes
  // width.
  @Override
  protected void onMeasure(int w, int h) {
    int cap = m.dp(destinations.length >= 6 ? 376 : 360);
    super.onMeasure(
        MeasureSpec.makeMeasureSpec(
            expand(Math.min(cap, MeasureSpec.getSize(w)), MeasureSpec.getSize(w)),
            MeasureSpec.EXACTLY),
        h);
  }

  int expand(int compact, int available) {
    return compact + Math.round((available - compact) * m.dockMotion.fixed);
  }

  float navWidth() {
    int perItem = destinations.length >= 6 ? 45 : 50;
    return expand(
        Math.min(
            getWidth(),
            m.dp(Math.max(260, 10 + perItem * destinations.length + (captions ? 58 : 0)))),
        Math.min(getWidth(), m.dp(640)));
  }

  float selectionWidth() {
    return Math.max(navWidth(), Math.min(getWidth(), m.dp(10 + 48 * actions.length)));
  }

  float toolsWidth() {
    return expand(
        Math.min(
            getWidth(), m.dp(Math.max(10 + 50 * toolIds.length, 10 + 32 * destinations.length))),
        Math.min(getWidth(), m.dp(640)));
  }

  float extra() {
    int perItem = destinations.length >= 6 ? 43 : 48;
    return captions
        ? Math.min(m.dp(58), Math.max(0, navWidth() - m.dp(10 + perItem * destinations.length)))
        : 0;
  }

  float step() {
    return (navWidth() - 2 * getPaddingLeft() - extra()) / destinations.length;
  }

  boolean rtl() {
    return getLayoutDirection() == LAYOUT_DIRECTION_RTL;
  }

  @Override
  protected void onLayout(boolean changed, int l, int t, int r, int b) {
    float width = picking ? selectionWidth() : tools ? toolsWidth() : navWidth();
    float edge = (getWidth() - width) / 2 + getPaddingLeft();
    int x = Math.round(edge);
    for (int i = 0; i < getChildCount(); i++) {
      int next =
          Math.round(
              edge
                  + (tools || picking
                      ? (width - 2 * getPaddingLeft()) * (i + 1) / getChildCount()
                      : step() * (i + 1) + (i >= active ? extra() : 0)));
      getChildAt(i)
          .layout(
              rtl() ? getWidth() - next : x,
              getPaddingTop(),
              rtl() ? getWidth() - x : next,
              getHeight() - getPaddingBottom());
      x = next;
    }
    outlineInset = Math.round((getWidth() - (crossing < 1 ? origin.width : width)) / 2);
    invalidateOutline();
  }

  void navigation(DockPose pose, float page) {
    pose.reset(navWidth());
    float left = -pose.width / 2 + getPaddingLeft(), step = step(), extra = extra();
    pose.focus = left + step * (page + .5f) + extra / 2;
    pose.radius = (step + extra) / 2;
    for (int i = 0; i < destinations.length; i++) {
      int id = destinations[i];
      float k = Math.max(0, 1 - Math.abs(page - i)), w = step + extra * k, cx = left + w / 2;
      left += w;
      if (captions && extra >= m.dp(30) && k > 0) {
        text.setTextSize(m.dp(13));
        float size =
            m.dp(13)
                * Math.min(
                    1, (step + extra - m.dp(36)) / Math.max(1, text.measureText(labels[id])));
        text.setTextSize(size);
        cx -= (text.measureText(labels[id]) + m.dp(6)) * k * k / 2;
        pose.size[id] = size;
        pose.label[id] = Math.max(0, 2 * k - 1);
      }
      pose.icon(id, cx, m.blend(m.sub, m.dockMotion.onHighlight, k), 1);
    }
  }

  void toolbar(DockPose pose, boolean selection) {
    int[] slots = selection ? actions : toolIds;
    pose.reset(selection ? selectionWidth() : toolsWidth());
    float spacing = (pose.width - 2 * getPaddingLeft()) / slots.length;
    pose.radius = Math.min(m.dp(23), spacing / 2 - m.dp(1));
    pose.opacity = 0;
    pose.focus = 0;
    for (int i = 0; i < slots.length; i++) {
      float x = spacing * (i - (slots.length - 1) / 2f);
      boolean accent = !selection && slots[i] == 6;
      if (accent) {
        pose.centerAction = slots[i];
        pose.focus = x;
        pose.opacity = 1;
      }
      pose.icon(
          slots[i],
          x,
          accent ? m.dockMotion.onHighlight : m.fg,
          tools && !selection && !getChildAt(i).isEnabled() ? .38f : 1);
    }
  }

  void compose() {
    if (crossing < 1) {
      if (tools || picking) toolbar(target, picking);
      else navigation(target, active);
      current.blend(m, origin, target, crossing);
    } else if (actionMix == 1 || toolMix == 1) toolbar(current, actionMix == 1);
    else if (toolMix > 0 || actionMix > 0) {
      navigation(nav, swipePage >= 0 ? swipePage : slide);
      toolbar(target, actionMix > 0);
      current.blend(m, nav, target, Math.max(actionMix, toolMix));
    } else navigation(current, slide);
  }

  @Override
  protected void dispatchDraw(Canvas c) {
    compose();
    float mid = getHeight() / 2f,
        center = getWidth() / 2f,
        pad = getPaddingLeft(),
        sign = rtl() ? -1 : 1;
    int inset = Math.round((getWidth() - current.width) / 2);
    if (inset != outlineInset) {
      outlineInset = inset;
      invalidateOutline();
    }
    paint.setColor(m.dockMotion.surface());
    float corner = mid * (1 - m.dockMotion.fixed);
    c.drawRoundRect(
        center - current.width / 2,
        0,
        center + current.width / 2,
        getHeight(),
        corner,
        corner,
        paint);
    float x = center + sign * current.focus;
    paint.setColor(m.dockMotion.highlight);
    paint.setAlpha(Math.round(255 * current.opacity));
    c.drawRoundRect(
        x - current.radius, pad, x + current.radius, getHeight() - pad, mid, mid, paint);
    int radius = m.dp(11.5f);
    for (int id = 0; id < icons.length; id++) {
      float alpha = current.alpha[id];
      if (alpha <= 0) continue;
      float cx = center + sign * current.x[id];
      if (isDestination(id) && current.label[id] > 0) {
        text.setTextSize(current.size[id]);
        text.setColor(m.dockMotion.onHighlight);
        text.setAlpha(Math.round(255 * current.label[id]));
        c.drawText(
            labels[id],
            cx + (rtl() ? -m.dp(17) - text.measureText(labels[id]) : m.dp(17)),
            mid - (text.ascent() + text.descent()) / 2,
            text);
      }
      if (glyphs[id] == null) {
        glyphs[id] = m.getDrawable(icons[id]).mutate();
        glyphs[id].setBounds(-radius, -radius, radius, radius);
      }
      Drawable d = glyphs[id];
      d.setTint(current.color[id]);
      d.setAlpha(Math.round(255 * alpha));
      c.save();
      c.translate(cx, mid + current.y[id]);
      float scale = .72f + .28f * alpha;
      c.scale(scale, scale);
      if (id == 6 && alpha < 1) c.rotate(-30 * (1 - alpha));
      d.draw(c);
      c.restore();
    }
    super.dispatchDraw(c);
  }

  void preview(float distance) {
    if (animator != null) animator.cancel();
    crossing = 1;
    slide =
        Math.max(
            0, Math.min(destinations.length - 1, active + Math.max(-1, Math.min(1, distance))));
    swipePage = -1;
    toolMix = 0;
    invalidate();
  }

  void settle() {
    if (animator != null) animator.cancel();
    float from = slide, mix = toolMix, target = tools ? 1 : 0;
    float oldActions = actionMix, newActions = picking ? 1 : 0;
    float initial = crossing;
    if (!Motion.enabled()
        || (initial == 1 && from == active && mix == target && oldActions == newActions)) {
      crossing = 1;
      actionMix = newActions;
      slide = active;
      toolMix = target;
      invalidate();
      return;
    }
    animator = ValueAnimator.ofFloat(0, 1);
    animator.setDuration(initial < 1 ? 310 : 245);
    animator.setInterpolator(
        initial < 1 ? new android.view.animation.PathInterpolator(.32f, 0, .15f, 1) : Motion.EASE);
    animator.addUpdateListener(
        a -> {
          float f = (float) a.getAnimatedValue();
          crossing = initial + (1 - initial) * f;
          if (f == 1) origin = null;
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
    boolean bookmark = !picking && id == 3 && m.page == 1 && !m.volumes.atRoot(m.dir);
    item.setOnLongClickListener(bookmark ? v -> {
      m.star(java.util.Collections.singletonList(m.dir));
      return true;
    } : null);
    item.setLongClickable(bookmark);
    item.setTooltipText(bookmark ? "Hold to toggle folder bookmark" : title);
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
      boolean enabled = !(m.selecting && empty && ids[i] == 13) && !(m.selecting && ids[i] == 20);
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
      case STAR:
        if (!m.selected.isEmpty()) m.star(new ArrayList<>(m.selected));
        break;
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
        if (!m.volumes.atRoot(m.dir)) m.openDir(m.dir.getParentFile());
        else m.toast("At storage root");
        break;
      case 6:
        m.createMenu();
        break;
      case 7:
        if (m.page != 0 && m.listView == null) m.toast("No items to select");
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
      case 22:
        if (m.selected.size() == 1) m.external(m.selected.iterator().next(), true);
        else if (!m.selected.isEmpty()) m.tools.share(new ArrayList<>(m.selected));
        break;
      case 23:
        if (!m.selected.isEmpty()) m.compress(new ArrayList<>(m.selected));
        break;
      case 20:
        if (m.selecting) m.clearSelection();
        else m.beginSelect();
        break;
      case 21:
        m.go(7);
        break;
      case 14:
        if (!m.selected.isEmpty()) m.selectionOptions(getChildAt(i));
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
    swipePage = -1;
    crossing = 1;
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
