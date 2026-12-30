package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.Configuration;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.File;

/** Navigation belongs to the window, outside the scrolling page and its dock. */
final class SidePanel {
  final Main m;
  FrameLayout host;
  View content;
  LinearLayout rail, links;
  ScrollView scroll;
  Uri connected, editing;
  boolean settings, tracking;
  int startInset;

  SidePanel(Main m) {
    this.m = m;
  }

  boolean wide() {
    Configuration c = m.getResources().getConfiguration();
    return m.all && c.screenWidthDp >= 600;
  }

  boolean expanded() {
    return m.prefs.getBoolean(
        "sideExpanded", m.getResources().getConfiguration().screenWidthDp >= 720);
  }

  boolean shortWindow() {
    return wide() && m.getResources().getConfiguration().screenHeightDp < 500;
  }

  float centerOffset() {
    return wide()
        ? (m.dp(width()) + startInset)
            * (m.frame.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -.5f : .5f)
        : 0;
  }

  int width() {
    if (!wide()) return 0;
    return expanded() ? Math.min(224, m.getResources().getConfiguration().screenWidthDp - 416) : 68;
  }

  int contentWidth() {
    return m.getResources().getConfiguration().screenWidthDp - width();
  }

  void attach(FrameLayout parent, View body, Uri tree) {
    host = parent;
    content = body;
    connected = tree;
    rail = m.col();
    rail.setAccessibilityPaneTitle("Home panel");
    host.addView(rail, new FrameLayout.LayoutParams(0, MATCH, Gravity.START));
    host.setOnApplyWindowInsetsListener(
        (v, i) -> {
          Insets a =
              i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          int nextInset = v.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? a.right : a.left;
          boolean changed = nextInset != startInset;
          startInset = nextInset;
          rail.setPaddingRelative(startInset, a.top, 0, a.bottom);
          size();
          if (changed) {
            v.post(
                () -> {
                  if (host == null || m.isDestroyed()) return;
                  size();
                  if (wide() && rail.getChildCount() == 0) bind();
                  if (connected == null) {
                    m.positionFeedback();
                    if (m.listView != null) m.configureGrid(m.listView);
                  }
                });
          }
          return i;
        });
  }

  void size() {
    int pixels = wide() ? m.dp(width()) + startInset : 0;
    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) content.getLayoutParams();
    ViewGroup.LayoutParams railLp = rail.getLayoutParams();
    if (lp.getMarginStart() != pixels || railLp.width != pixels) {
      lp.setMarginStart(pixels);
      content.setLayoutParams(lp);
      railLp.width = pixels;
      rail.setLayoutParams(railLp);
    }
    rail.setVisibility(pixels == 0 ? View.GONE : View.VISIBLE);
  }

  boolean intercept(MotionEvent e) {
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
      Rect area = new Rect();
      tracking =
          rail != null
              && rail.getGlobalVisibleRect(area)
              && area.contains((int) e.getX(), (int) e.getY());
    }
    return tracking;
  }

  boolean expanding;

  // Keep the touched row attached until ACTION_UP, even as the rail opens.
  void expandForDrag() {
    expanding = true;
    m.prefs.edit().putBoolean("sideExpanded", true).apply();
    animateWidth();
    size();
    for (int i = 0; i < links.getChildCount(); i++) {
      View child = links.getChildAt(i);
      if (child instanceof LinearLayout && child.getContentDescription() != null) {
        LinearLayout row = (LinearLayout) child;
        m.gap(row, 12);
        m.put(row, m.one(row.getContentDescription().toString(), 14, m.fg, false), 0, WRAP, 1);
        m.gap(row, 10);
      }
    }
  }

  void toggle() {
    if (!wide()) return;
    m.prefs.edit().putBoolean("sideExpanded", !expanded()).apply();
    animateWidth();
    bind();
    if (this != m.side) m.side.bind();
    if (connected == null) {
      m.positionFeedback();
      if (m.listView != null) m.configureGrid(m.listView);
      if (m.tree.list != null) m.tree.notifyDataSetChanged();

    } else {
      if (m.providers.current != null) m.providers.current.configure();
    }
  }

  void animateWidth() {
    if (Motion.enabled()) {
      android.transition.ChangeBounds move = new android.transition.ChangeBounds();
      move.addTarget(rail).addTarget(content);
      move.setDuration(215).setInterpolator(Motion.EASE);
      android.transition.TransitionManager.beginDelayedTransition(host, move);
    }
  }

  void bind() {
    if (host == null) return;
    size();
    if (!wide()) {
      rail.removeAllViews();
      return;
    }
    int y = scroll == null ? 0 : scroll.getScrollY();
    rail.removeAllViews();
    rail.setBackgroundColor(m.panel);
    LinearLayout bar = m.add(rail, m.row());
    m.pad(bar, 10, 4);
    String action = expanded() ? "Collapse side panel" : "Expand side panel";
    if (expanded()) {
      m.gap(bar, 6);
      m.put(
          bar,
          m.icon(m.page == 0 && connected == null && !settings ? ic_folder_open : mark, m.accent),
          28,
          28,
          0);
      m.gap(bar, 9);
      TextView name =
          m.put(
              bar,
              m.one(
                  m.page == 0 && connected == null && !settings ? "Locations" : "Lilac Files",
                  17,
                  m.fg,
                  true),
              0,
              WRAP,
              1);
      name.setAutoSizeTextTypeUniformWithConfiguration(12, 17, 1, 2);
    }
    m.button(bar, expanded() ? ic_right_panel_open : ic_left_panel_open, action, this::toggle);
    scroll = m.put(rail, new ScrollView(m), MATCH, 0, 1);
    links = m.col();
    m.pad(links, 10, 2);
    scroll.addView(links);
    boolean local = !settings && connected == null && editing == null;
    item(ic_home_fill, "Home", local && m.page == 0, () -> m.go(0));
    section("Storage");
    File current = local && m.page == 1 ? m.volumes.rootFor(m.dir) : null;
    item(ic_storage, "Internal storage", m.root.equals(current), () -> m.openDir(m.root));
    FolderOrder order = new FolderOrder(m, this);
    for (FolderOrder.Source source : FolderOrder.sources(m)) {
      if (source.drive != null) {
        Volumes.Drive drive = source.drive;
        Shortcut shortcut = Shortcut.drive(m, drive);
        LinearLayout row =
            item(
                shortcut.icon(),
                shortcut.name() + (drive.root == null ? " · Offline" : ""),
                drive.root != null && drive.root.equals(current),
                () -> m.volumes.open(drive));
        order.add(row, source, () -> shortcut.edit(false));
        continue;
      }
      Uri tree = source.grant.getUri();
      Shortcut shortcut = Shortcut.connected(m, tree);
      LinearLayout row =
          item(
              shortcut.icon(),
              shortcut.name(),
              tree.equals(editing != null ? editing : connected),
              () -> m.providers.browse(tree));
      row.setTag(tree);
      order.add(row, source, () -> editFolder(tree, shortcut));
    }
    item(ic_add, "Manage storage", false, m.providers::locations);
    HomeLayout layout = new HomeLayout(m);
    int mask = QuickAccess.mask(m);
    if (layout.shows(HomeLayout.QUICK) && (mask & 127) != 0) {
      section("Quick access");
      for (int i = 0; i < 7; i++) {
        int n = i;
        if ((mask & (1 << n)) != 0)
          item(QuickAccess.icon(m, n), QuickAccess.labels[n], false, () -> QuickAccess.open(m, n));
      }
    }
    if (layout.shows(HomeLayout.CATEGORIES) && layout.categories != 0) {
      section("Categories");
      for (int i = 0; i < 6; i++) {
        int n = i;
        if ((layout.categories & (1 << n)) != 0)
          item(
              m.symbols[n],
              m.kinds[n],
              local && m.page == 4 && m.category == n,
              () -> {
                m.category = n;
                m.go(4);
              });
      }
    }
    section("Library");
    item(
        ic_history,
        "Recent files",
        local && m.page == 4 && m.category < 0,
        () -> {
          m.category = -1;
          m.go(4);
        });
    item(ic_star_fill, "Starred", local && m.page == 2, () -> m.go(2));
    item(ic_lock_fill, "Secure", local && m.page == 6, () -> m.go(6));
    item(ic_delete, "Bin", local && m.page == 3, () -> m.go(3));
    section("Tools");
    item(ic_toolbox, "Toolbox", local && m.page == 7, () -> m.go(7));
    item(ic_storage, "Storage cleaner", false, m.tools::insights);
    if (Modules.installed(m, Modules.CONNECT))
      item(
          ic_wifi,
          "Network & sharing",
          false,
          () -> new WifiShare(m).open(m.page == 1 ? m.dir : m.root));
    if (Modules.installed(m, Modules.COMPARE))
      item(
          ic_compare_arrows,
          "Compare folders",
          false,
          () -> FolderCompare.open(m, m.page == 1 ? m.dir : m.root));
    if (Modules.installed(m, Modules.APPS))
      item(ic_android, "App Manager", false, () -> new AppManager(m).open(false));
    item(ic_tag_outline, "File tags", false, m.organize::library);
    item(ic_settings, "Settings", settings, settings ? m.settingsUi::back : m::settings);
    ScrollView currentScroll = scroll;
    currentScroll.post(() -> currentScroll.scrollTo(0, y));
  }

  void updateShortcut(Shortcut shortcut) {
    if (links == null) return;
    for (int i = 0; i < links.getChildCount(); i++) {
      View child = links.getChildAt(i);
      if (!(child.getTag() instanceof Uri) || !shortcut.key.equals("tree:" + child.getTag()))
        continue;
      LinearLayout row = (LinearLayout) child;
      row.setContentDescription(shortcut.name());
      row.setTooltipText(shortcut.name());
      ((ImageView) row.getChildAt(1)).setImageResource(shortcut.icon());
      if (row.getChildCount() > 3) ((TextView) row.getChildAt(3)).setText(shortcut.name());
    }
  }

  void highlight(Uri tree) {
    for (int i = 0; i < links.getChildCount(); i++) {
      View child = links.getChildAt(i);
      if (!(child.getTag() instanceof Uri)) continue;
      LinearLayout row = (LinearLayout) child;
      boolean on = tree.equals(row.getTag());
      row.setSelected(on);
      if (!(row.getBackground() instanceof android.graphics.drawable.RippleDrawable)) continue;
      android.graphics.drawable.RippleDrawable ripple =
          (android.graphics.drawable.RippleDrawable) row.getBackground();
      ((android.graphics.drawable.GradientDrawable) ripple.getDrawable(0))
          .setColor(on ? m.chip : 0);
      ((ImageView) row.getChildAt(1)).setColorFilter(on ? m.accent : m.sub);
      if (row.getChildCount() > 3) {
        TextView label = (TextView) row.getChildAt(3);
        label.setTextColor(on ? m.onChip : m.fg);
        label.setTypeface(Typeface.create(Typeface.SANS_SERIF, on ? 550 : 400, false));
      }
    }
  }

  void editFolder(Uri tree, Shortcut shortcut) {
    CloudFolder folder = m.providers.current;
    if (folder != null && folder.panel == this) {
      highlight(tree);
      Shortcut.connected(m, tree).edit(false, folder);
      return;
    }
    shortcut.edit(false);
    SidePanel rail = m.side;
    rail.editing = tree;
    rail.bind();
    m.dialog
        .getWindow()
        .getDecorView()
        .addOnAttachStateChangeListener(
            new View.OnAttachStateChangeListener() {
              public void onViewAttachedToWindow(View v) {}

              public void onViewDetachedFromWindow(View v) {
                rail.editing = null;
                if (!m.isDestroyed()) rail.bind();
              }
            });
  }

  void section(String label) {
    if (expanded()) {
      TextView t = m.add(links, m.one(label, 13, m.accent, true));
      t.setPadding(m.dp(14), m.dp(14), m.dp(14), m.dp(6));
    } else {
      m.gap(links, 6);
      m.put(links, new View(m), MATCH, 1, 0).setBackgroundColor(m.line);
      m.gap(links, 6);
    }
  }

  LinearLayout item(int icon, String name, boolean active, Runnable run) {
    LinearLayout row = m.put(links, m.row(), MATCH, 48, 0);
    row.setContentDescription(name);
    row.setTooltipText(name);
    row.setSelected(active);
    int ink = active ? m.onChip : m.fg;
    m.gap(row, 13);
    m.put(row, m.icon(icon, active ? m.accent : m.sub), 22, 22, 0);
    if (expanded()) {
      m.gap(row, 12);
      m.put(row, m.one(name, 14, ink, active), 0, WRAP, 1);
      m.gap(row, 10);
    }
    m.touch(
        row,
        active ? m.chip : 0,
        24,
        () -> {
          if (connected != null && row.getTag() instanceof Uri && m.providers.current != null) {
            m.providers.current.switchTo((Uri) row.getTag());
            return;
          }
          if (connected != null || (settings && !active)) m.close();
          run.run();
        });
    Motion.press(row, .97f);
    return row;
  }
}
