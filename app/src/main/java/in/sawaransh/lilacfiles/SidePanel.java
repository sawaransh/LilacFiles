package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.Configuration;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.List;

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
    return expanded() ? Math.min(200, m.getResources().getConfiguration().screenWidthDp - 416) : 64;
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
    SidebarLayout layout = new SidebarLayout(m);
    FolderOrder headings = layout.drag(this, SidebarLayout.ORDER, layout.order);
    for (int sec : layout.order) {
      if (!layout.shows(sec)) continue;
      int start = links.getChildCount();
      if (sec == SidebarLayout.STORAGE) {
        int sMask = layout.storageMask();
        List<FolderOrder.Source> sources =
            (sMask & 2) != 0 ? FolderOrder.sources(m) : java.util.Collections.emptyList();
        if ((sMask & 1) == 0 && sources.isEmpty() && (sMask & 4) == 0) continue;
        section("Storage");
        FolderOrder order = new FolderOrder(m, this);
        File current = local && m.page == 1 ? m.volumes.rootFor(m.dir) : null;
        if ((sMask & 1) != 0) {
          LinearLayout internalRow =
              item(ic_storage, "Internal storage", m.root.equals(current), () -> m.openDir(m.root));
          m.navx.drop(internalRow, m.root);
          order.add(internalRow, FolderOrder.INTERNAL, null);
        }
        if ((sMask & 2) != 0) {
          for (FolderOrder.Source source : sources) {
            if (source.drive != null) {
              Volumes.Drive drive = source.drive;
              Shortcut shortcut = Shortcut.drive(m, drive);
              LinearLayout row =
                  item(
                      shortcut.icon(),
                      shortcut.name() + (drive.root == null ? " · Offline" : ""),
                      drive.root != null && drive.root.equals(current),
                      () -> m.volumes.open(drive));
              if (drive.root != null) m.navx.drop(row, drive.root);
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
        }
        if ((sMask & 4) != 0) {
          order.add(item(ic_add, "Manage storage", false, m.providers::locations), FolderOrder.MANAGE, null);
        }
        order.storage(links);
      } else if (sec == SidebarLayout.BOOKMARKS) {
        java.util.List<File> bookmarks = layout.starredFolders();
        if (bookmarks.isEmpty()) continue;
        if (layout.bookmarkHeader()) section("Starred folders");
        else if (!expanded()) {
          m.gap(links, 6);
          m.put(links, new View(m), MATCH, 1, 0).setBackgroundColor(m.line);
          m.gap(links, 6);
        } else m.gap(links, 6);
        FolderOrder drag = layout.bookmarks(this);
        for (File f : bookmarks) {
          Shortcut bookmark = Shortcut.bookmark(m, f);
          LinearLayout row =
              item(
                  bookmark.icon(),
                  bookmark.name(),
                  local && m.page == 1 && f.equals(m.dir),
                  () -> m.openDir(f));
          m.navx.drop(row, f);
          drag.add(row, f.getPath(), () -> bookmark.edit(false));
        }
      } else if (sec == SidebarLayout.QUICK) {
        int qMask = layout.quickMask();
        if ((qMask & 127) == 0) continue;
        section("Quick access");
        List<Integer> ids = layout.quickOrder();
        FolderOrder drag = layout.drag(this, SidebarLayout.QUICK_ORDER, ids);
        for (int n : ids) {
          if ((qMask & (1 << n)) != 0) {
            LinearLayout row =
                item(
                    QuickAccess.icon(m, n),
                    QuickAccess.labels[n],
                    false,
                    () -> QuickAccess.open(m, n));
            if (n > 0 && n < QuickAccess.paths.length) {
              File qDir = new File(m.root, QuickAccess.paths[n]);
              if (qDir.isDirectory()) m.navx.drop(row, qDir);
              drag.add(row, Integer.toString(n), () -> Shortcut.quick(m, n).editIcon(() -> {
                m.homeOptions = 0;
                m.side.bind();
                if (this != m.side) bind();
              }));
            } else drag.last(links, n);
          }
        }
      } else if (sec == SidebarLayout.CATEGORIES) {
        int cMask = layout.categoriesMask();
        if (cMask == 0) continue;
        section("Categories");
        List<Integer> ids = layout.categoryOrder();
        FolderOrder drag = layout.drag(this, SidebarLayout.CAT_ORDER, ids);
        for (int n : ids) {
          if ((cMask & (1 << n)) == 0) continue;
          item(
              m.symbols[n],
              m.kinds[n],
              local && m.page == 4 && m.category == n,
              () -> {
                m.category = n;
                m.go(4);
              });
          drag.last(links, n);
        }
      } else if (sec == SidebarLayout.LIBRARY) {
        int lMask = layout.libraryMask();
        java.util.List<Integer> lOrder = layout.libraryOrder();
        boolean any = false;
        for (int id : lOrder) if ((lMask & (1 << id)) != 0) any = true;
        if (!any) continue;
        section("Library");
        FolderOrder drag = layout.drag(this, SidebarLayout.LIB_ORDER, lOrder);
        for (int id : lOrder) {
          if ((lMask & (1 << id)) == 0) continue;
          int entryId = id;
          item(
              SidebarLayout.LIBRARY_ICONS[entryId],
              SidebarLayout.LIBRARY_LABELS[entryId],
              layout.isLibraryActive(local, entryId),
              () -> layout.openLibrary(entryId));
          drag.last(links, id);
        }
      } else if (sec == SidebarLayout.TOOLS) {
        int tMask = layout.toolsMask();
        java.util.List<Integer> tOrder = layout.toolsOrder();
        boolean any = false;
        for (int id : tOrder)
          if (layout.toolAvailable(id) && (tMask & (1 << id)) != 0) any = true;
        if (!any) continue;
        section("Tools");
        FolderOrder drag = layout.drag(this, SidebarLayout.TOOLS_ORDER, tOrder);
        for (int id : tOrder) {
          if (!layout.toolAvailable(id) || (tMask & (1 << id)) == 0) continue;
          int toolId = id;
          item(
              SidebarLayout.TOOLS_ICONS[toolId],
              SidebarLayout.TOOLS_LABELS[toolId],
              layout.isToolActive(local, toolId),
              () -> layout.openTool(toolId));
          drag.last(links, id);
        }
      } else if (sec == SidebarLayout.HISTORY) {
        int lim = layout.historyLimit();
        java.util.List<File> visited = new java.util.ArrayList<>();
        for (File f : m.navx.past) {
          if (m.valid(f) && f.exists()) {
            visited.add(f);
            if (visited.size() >= lim) break;
          }
        }
        if (visited.isEmpty()) continue;
        section("Visited folders");
        FolderOrder drag = layout.history(this, visited);
        for (File f : visited) {
          LinearLayout row = item(ic_schedule, m.title(f), false, () -> m.openDir(f));
          m.navx.drop(row, f);
          drag.add(row, f.getPath(), null);
        }
      }
      if (expanded()) headings.heading(links, start, sec);
    }
    ScrollView currentScroll = scroll;
    currentScroll.post(() -> currentScroll.scrollTo(0, y));
    m.put(rail, new View(m), MATCH, 1, 0).setBackgroundColor(m.line);
    LinearLayout bottomBar = m.add(rail, m.row());
    m.pad(bottomBar, 10, 8);
    Runnable openSettings = settings ? m.settingsUi::back : m::settings;
    if (expanded()) {
      LinearLayout settingsBtn = m.pill(ic_settings, "Settings", m.chip, m.onChip, openSettings);
      settingsBtn.setContentDescription("Settings");
      settingsBtn.setTooltipText("Settings");
      bottomBar.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
      bottomBar.addView(settingsBtn, new LinearLayout.LayoutParams(WRAP, WRAP));
    } else {
      bottomBar.setGravity(Gravity.CENTER);
      ImageView settingsBtn = m.put(bottomBar, m.icon(ic_settings, m.accent), 48, 48, 0);
      m.pad(settingsBtn, 12, 12);
      settingsBtn.setContentDescription("Settings");
      settingsBtn.setTooltipText("Settings");
      m.touch(settingsBtn, m.chip, 24, openSettings);
      Motion.press(settingsBtn, .95f);
    }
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
