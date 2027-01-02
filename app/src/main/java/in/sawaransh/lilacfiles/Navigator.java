package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;

final class Navigator {
  final Main m;
  final LinkedList<File> past = new LinkedList<>(), forward = new LinkedList<>();
  final LinkedHashMap<File, Integer> positions =
      new LinkedHashMap<File, Integer>() {
        protected boolean removeEldestEntry(Map.Entry<File, Integer> e) {
          return size() > 100;
        }
      };
  File other;
  boolean split, secondActive;
  GridView second;
  long emptyFolderStamp;
  LinearLayout activeActions, otherActions, secondaryBody;

  Navigator(Main m) {
    this.m = m;
  }

  boolean pref(String name, boolean def) {
    return m.prefs.getBoolean(name, def);
  }

  void remember() {
    if (m.page == 1 && m.listView != null)
      positions.put(m.dir, m.listView.getFirstVisiblePosition());
  }

  void visit(File f, boolean record) {
    if (f == null || !m.valid(f) || !f.isDirectory()) {
      m.toast("Folder is unavailable");
      return;
    }
    remember();
    if (record && !m.dir.equals(f)) {
      past.remove(m.dir);
      past.addFirst(m.dir);
      if (past.size() > 50) past.removeLast();
      forward.clear();
    }
    if (m.slideDirection == 0 && m.page == 1 && !m.dir.equals(f))
      m.slideDirection = f.equals(m.dir.getParentFile()) ? -1 : 1;
    m.scrollY = 0;
    m.dir = f;
    m.tabs.set(m.tab, f);
    m.saveTabs();
    m.selected.clear();
    m.hideKeyboard();
    m.page = 1;
    m.scrollAt = positions.getOrDefault(f, 0);
    m.render();
  }

  void history(boolean back) {
    LinkedList<File> from = back ? past : forward, to = back ? forward : past;
    while (!from.isEmpty()) {
      File f = from.removeFirst();
      if (m.valid(f) && f.isDirectory()) {
        to.addFirst(m.dir);
        visit(f, false);
        return;
      }
    }
    m.toast(back ? "No earlier folder" : "No later folder");
  }

  void reset() {
    other = null;
    secondActive = false;
    past.clear();
    forward.clear();
    positions.clear();
  }

  void switchTab(int n) {
    if (n < 0 || n >= m.tabs.size()) return;
    if (m.page == 1) m.slideDirection = Integer.compare(n, m.tab);
    m.tab = n;
    File f = m.tabs.get(n);
    visit(m.valid(f) && f.isDirectory() ? f : m.root, true);
  }

  void newTab(File folder) {
    m.tabs.add(folder);
    switchTab(m.tabs.size() - 1);
  }

  void closeTab(int n) {
    if (m.tabs.size() < 2) return;
    m.tabs.remove(n);
    if (m.tab > n || m.tab == m.tabs.size()) m.tab--;
    switchTab(m.tab);
  }

  float sx, sy;
  boolean tracking, atTop, pulling, pullArmed;
  ImageView pullIcon;

  void releaseGesture() {
    releaseGesture(false);
  }

  void releaseGesture(boolean triggered) {
    tracking = pulling = false;
    boolean wasArmed = pullArmed;
    pullArmed = false;
    ImageView icon = pullIcon;
    pullIcon = null;
    if (icon == null) return;
    if (!Motion.enabled()) {
      m.body.getOverlay().remove(icon);
      return;
    }
    icon.animate().cancel();
    if (triggered && wasArmed) {
      icon.animate()
          .scaleX(1.28f)
          .scaleY(1.28f)
          .alpha(0f)
          .setDuration(220)
          .setInterpolator(new android.view.animation.OvershootInterpolator(2f))
          .withEndAction(() -> m.body.getOverlay().remove(icon))
          .start();
    } else {
      icon.animate()
          .translationY(-m.dp(48))
          .scaleX(0.55f)
          .scaleY(0.55f)
          .alpha(0f)
          .setDuration(200)
          .setInterpolator(Motion.EASE)
          .withEndAction(() -> m.body.getOverlay().remove(icon))
          .start();
    }
  }

  void pull(float dy) {
    boolean useHidden = pref("pullHidden", true);
    if (pullIcon == null) {
      pullIcon = m.icon(useHidden ? (m.hidden ? ic_visibility_off : ic_visibility) : ic_refresh, m.onChip);
      pullIcon.setBackground(m.shape(m.chip, 24));
      m.pad(pullIcon, 11, 11);
      int size = m.dp(48);
      int x = (m.body.getWidth() - size) / 2;
      pullIcon.layout(x, 0, x + size, size);
      pullIcon.setPivotX(size / 2f);
      pullIcon.setPivotY(size / 2f);
      m.body.getOverlay().add(pullIcon);
    }
    float threshold = m.dp(88);
    float progress = (float) Math.tanh(dy / m.dp(105));
    boolean armed = dy >= threshold;
    if (armed != pullArmed) {
      pullArmed = armed;
      if (armed) m.body.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
      pullIcon.setBackground(m.shape(armed ? m.accent : m.chip, 24));
      pullIcon.setColorFilter(armed ? m.onAccent : m.onChip);
      if (useHidden) {
        pullIcon.setImageResource(
            armed
                ? (m.hidden ? ic_visibility_off : ic_visibility)
                : (m.hidden ? ic_visibility : ic_visibility_off));
      }
      if (Motion.enabled()) {
        pullIcon
            .animate()
            .scaleX(armed ? 1.14f : 0.96f)
            .scaleY(armed ? 1.14f : 0.96f)
            .setDuration(170)
            .setInterpolator(new android.view.animation.OvershootInterpolator(2.4f))
            .start();
      }
    }
    pullIcon.setTranslationY(m.dp(66 * progress - 40));
    pullIcon.setAlpha(Math.min(1f, 0.25f + progress * 0.95f));
    if (!armed) {
      float s = 0.62f + 0.36f * progress;
      pullIcon.setScaleX(s);
      pullIcon.setScaleY(s);
    }
    if (!useHidden) pullIcon.setRotation((progress - 1f) * 180f);
    else pullIcon.setRotation(0f);
  }

  private boolean isListAtTop() {
    if (m.listView == null || m.listView.getChildCount() == 0) return true;
    if (m.listView.getFirstVisiblePosition() > 0) return false;
    return m.listView.getChildAt(0).getTop() >= m.listView.getPaddingTop() - 2;
  }

  boolean gesture(MotionEvent e) {
    int action = e.getActionMasked();
    if (m.page != 1
        || m.dialog != null
        || m.selecting
        || m.body == null
        || e.getPointerCount() > 1
        || action == MotionEvent.ACTION_CANCEL) {
      if (tracking || pullIcon != null) releaseGesture(false);
      return false;
    }
    if (action == MotionEvent.ACTION_DOWN) {
      sx = e.getRawX();
      sy = e.getRawY();
      int[] a = new int[2];
      m.body.getLocationOnScreen(a);
      tracking = sy >= a[1] && sy < a[1] + m.body.getHeight() && !dual();
      atTop = isListAtTop();
      return false;
    }
    if (!tracking) return false;
    float dx = e.getRawX() - sx, dy = e.getRawY() - sy;
    if (!pulling && Math.max(Math.abs(dx), Math.abs(dy)) > m.dp(10)) {
      pulling = atTop && dy > Math.abs(dx) * 1.35f;
      if (!pulling) tracking = false;
    }
    boolean consumed = pulling;
    if (action == MotionEvent.ACTION_MOVE && pulling) pull(dy);
    if (action == MotionEvent.ACTION_UP) {
      boolean trigger = pulling && dy >= m.dp(88);
      if (trigger)
        m.frame.post(
            () -> {
              if (pref("pullHidden", true)) hidden();
              else m.refreshFiles();
            });
      releaseGesture(trigger);
    }
    return consumed;
  }

  void hidden() {
    m.hidden = !m.hidden;
    m.prefs.edit().putBoolean("hidden", m.hidden).apply();
    m.refresh();
    m.toast(m.hidden ? "Showing hidden files" : "Hidden files off");
  }

  void toggle(LinearLayout b, String key, String label, boolean def) {
    toggle(b, key, label, def, null);
  }

  void toggle(
      LinearLayout b,
      String key,
      String label,
      boolean def,
      java.util.function.Consumer<Boolean> changed) {
    boolean value = pref(key, def);
    LinearLayout item = m.add(b, m.row());
    m.pad(item, 13, 14);
    m.put(item, m.label(label, 15, m.fg, false), 0, WRAP, 1);
    Switch icon = m.put(item, new Switch(m), WRAP, WRAP, 0);
    icon.setChecked(value);
    icon.setClickable(false);
    icon.setFocusable(false);
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    icon.setThumbTintList(android.content.res.ColorStateList.valueOf(value ? m.accent : m.sub));
    icon.setTrackTintList(android.content.res.ColorStateList.valueOf(m.chip));
    m.gap(b, 4);
    item.setStateDescription(value ? "On" : "Off");
    m.touch(
        item,
        m.panel,
        18,
        () -> {
          boolean next = !pref(key, def);
          icon.setChecked(next);
          icon.setThumbTintList(
              android.content.res.ColorStateList.valueOf(next ? m.accent : m.sub));
          item.setStateDescription(next ? "On" : "Off");

          m.prefs.edit().putBoolean(key, next).apply();
          if (changed != null) changed.accept(next);
          if (key.equals(BinCleanup.ENABLED)) {
            BinCleanup.sync(m);
            m.settingsUi.refreshOnClose = true;
          }
          if (next && (key.equals("bgFiles") || key.equals("bgPhotos"))) Background.permission(m);
          if (key.equals("floatingDock")) m.dockMotion.changeStyle(next);
          if (key.equals("dockLabels")) m.updateFooter(false);
          if (key.equals("autoDual")) {
            m.prefs.edit().remove("split").apply();
            split = false;
            denyAuto = false;
          }
          if (key.equals("folderView")) {
            m.grid = pref("grid", false);
            m.sort = m.prefs.getInt("sort", 0);
          }
          if (Arrays.asList(
                  "autoDual",
                  "splitTree",
                  "tabs",
                  "closeTab",
                  "crumbs",
                  "iconSelect",
                  "fullName",
                  "extension",
                  "pullHidden")
              .contains(key)) m.settingsUi.refreshOnClose = true;
        });
  }

  void preferences(LinearLayout b) {
    m.settingsUi.group("Folders");
    toggle(b, "lastFolder", "Back visits previous folder", false);
    m.settingsUi.group(
        "Landscape",
        "Split folder tree shows a folder tree beside your files when browsing one folder in"
            + " landscape.");
    toggle(b, "splitTree", "Split folder tree", true);
    toggle(b, "autoDual", "Dual panel in wide landscape windows", true);
    m.settingsUi.group("Drag and drop",
        "Keep holding after selection to start dragging. Slide sooner to select a range.");
    LinearLayout timing = m.row();
    toggle(b, RangeDrag.ENABLED, "Drag files and folders", true,
        on -> timing.setVisibility(on ? View.VISIBLE : View.GONE));
    m.add(b, timing);
    timing.setVisibility(pref(RangeDrag.ENABLED, true) ? View.VISIBLE : View.GONE);
    timing.setBackground(m.shape(m.panel,18));
    m.pad(timing,13,8);
    m.put(timing,m.label("Extra hold time",15,m.fg,false),0,WRAP,1);
    ImageView less = m.button(timing,ic_chevron_left,"Shorter hold",() -> {});
    TextView delay = m.put(timing,m.one("",14,m.accent,true),WRAP,WRAP,0);
    delay.setGravity(Gravity.CENTER);
    delay.setMinimumWidth(m.dp(62));
    ImageView more = m.button(timing,ic_chevron_right,"Longer hold",() -> {});
    java.util.function.IntConsumer adjust = delta -> {
      int ms = Math.max(500, Math.min(2000, m.rangeDrag.delay() + delta));
      if (delta != 0) m.prefs.edit().putInt(RangeDrag.DELAY, ms).apply();
      delay.setText(ms + " ms");
      less.setEnabled(ms > 500);
      more.setEnabled(ms < 2000);
      less.setAlpha(ms > 500 ? 1f : .35f);
      more.setAlpha(ms < 2000 ? 1f : .35f);
      if (delta != 0) Motion.fade(delay);
    };
    less.setOnClickListener(v -> adjust.accept(-250));
    more.setOnClickListener(v -> adjust.accept(250));
    adjust.accept(0);
    m.settingsUi.group("File names");
    toggle(b, "extension", "Show file extensions", true);
    toggle(b, "fullName", "Wrap long names", false);
    m.settingsUi.group(
        "Grid columns",
        "Portrait and landscape remember separate grid column counts. On external displays and"
            + " DeX, fullscreen and wide windows use Landscape while tall or narrow floating"
            + " windows automatically use Portrait.");
    columnStepper(b, "fileColumns", "Portrait grid columns", 2, 6);
    columnStepper(b, "fileColumnsLand", "Landscape grid columns", 2, 9);
    m.settingsUi.group(
        "Gestures",
        "When pull down to toggle hidden files is enabled, the duplicate eye button is hidden from"
            + " the top toolbar.");
    toggle(b, "pinchGrid", "Pinch to resize grids", true);
    toggle(b, "pullHidden", "Pull down to toggle hidden files", true);
  }

  private void columnStepper(LinearLayout b, String key, String title, int min, int max) {
    LinearLayout row = m.add(b, m.row());
    row.setBackground(m.shape(m.panel, 18));
    m.pad(row, 13, 8);
    m.put(row, m.label(title, 15, m.fg, false), 0, WRAP, 1);
    ImageView minus = m.button(row, ic_chevron_left, "Fewer " + title, () -> {});
    TextView valueView = m.put(row, m.one("", 14, m.accent, true), WRAP, WRAP, 0);
    valueView.setMinimumWidth(m.dp(46));
    valueView.setGravity(Gravity.CENTER);
    ImageView plus = m.button(row, ic_chevron_right, "More " + title, () -> {});
    m.gap(b, 4);

    Runnable sync =
        () -> {
          int saved = m.prefs.getInt(key, -1);
          valueView.setText(saved < min ? "Auto" : String.valueOf(saved));
          minus.setAlpha(saved < min ? .4f : 1f);
          plus.setAlpha(saved >= max ? .4f : 1f);
        };
    sync.run();

    minus.setOnClickListener(
        v -> {
          int saved = m.prefs.getInt(key, -1);
          if (saved < min) return;
          if (saved == min) m.prefs.edit().remove(key).apply();
          else m.prefs.edit().putInt(key, saved - 1).apply();
          m.settingsUi.refreshOnClose = true;
          sync.run();
        });
    plus.setOnClickListener(
        v -> {
          int saved = m.prefs.getInt(key, -1);
          int next = saved < min ? min : Math.min(max, saved + 1);
          m.prefs.edit().putInt(key, next).apply();
          m.settingsUi.refreshOnClose = true;
          sync.run();
        });
    m.touch(
        valueView,
        0,
        12,
        () -> {
          m.prefs.edit().remove(key).apply();
          m.settingsUi.refreshOnClose = true;
          sync.run();
        });
  }

  void drawer() {
    if (!m.all) {
      m.accessInfo();
      return;
    }
    LinearLayout b = m.sheet("Lilac Files", true);
    FrameLayout.LayoutParams lp =
        (FrameLayout.LayoutParams) ((View) b.getParent().getParent()).getLayoutParams();
    lp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
    lp.width = Math.min(m.dp(276), (int) (m.getResources().getDisplayMetrics().widthPixels * .75));
    lp.height = MATCH;
    lp.topMargin = 0;

    ((View) b.getParent().getParent()).setLayoutParams(lp);
    SidebarLayout layout = new SidebarLayout(m);
    FolderOrder headings = layout.drag(null, SidebarLayout.ORDER, layout.order);
    for (int sec : layout.order) {
      if (!layout.shows(sec)) continue;
      int start = b.getChildCount();
      if (sec == SidebarLayout.STORAGE) {
        int sMask = layout.storageMask();
        boolean hasSources = (sMask & 2) != 0 && !FolderOrder.sources(m).isEmpty();
        if ((sMask & 1) == 0 && !hasSources && (sMask & 4) == 0) continue;
        m.hint(b, "Storage");
        FolderOrder storage = new FolderOrder(m, null);
        if ((sMask & 1) != 0) {
          m.option(b, ic_storage, m.title(m.root), () -> m.openDir(m.root));
          storage.add(b.getChildAt(b.getChildCount() - 1), FolderOrder.INTERNAL, null);
        }
        if ((sMask & 2) != 0) m.providers.shortcuts(b, Providers.Surface.DRAWER, storage);
        if ((sMask & 4) != 0) {
          m.option(b, ic_cloud, "Other storage & cloud", m.providers::locations);
          storage.add(b.getChildAt(b.getChildCount() - 1), FolderOrder.MANAGE, null);
        }
        storage.storage(b);
      } else if (sec == SidebarLayout.BOOKMARKS) {
        List<File> bookmarks = layout.starredFolders();
        if (bookmarks.isEmpty()) continue;
        if (layout.bookmarkHeader()) m.hint(b, "Starred folders");
        else m.gap(b, 1);
        FolderOrder drag = layout.bookmarks(null);
        for (File f : bookmarks) {
          Shortcut shortcut = Shortcut.bookmark(m, f);
          m.option(b, shortcut.icon(), shortcut.name(), () -> m.openDir(f));
          drag.add(b.getChildAt(b.getChildCount() - 1), f.getPath(), () -> shortcut.edit(false));
        }
      } else if (sec == SidebarLayout.QUICK) {
        int qMask = layout.quickMask();
        if ((qMask & 127) == 0) continue;
        m.hint(b, "Quick access");
        List<Integer> ids = layout.quickOrder();
        FolderOrder drag = layout.drag(null, SidebarLayout.QUICK_ORDER, ids);
        for (int n : ids) {
          if ((qMask & (1 << n)) == 0) continue;
          m.option(b, QuickAccess.icon(m, n), QuickAccess.labels[n], () -> QuickAccess.open(m, n));
          if (n > 0 && n < QuickAccess.paths.length) {
            View row = b.getChildAt(b.getChildCount() - 1);
            drag.add(row, Integer.toString(n), () -> Shortcut.quick(m, n).editIcon(() -> {
              m.homeOptions = 0;
              m.side.bind();
              if (m.dialog != null && m.dialog.isShowing()) {
                m.close();
                drawer();
              }
            }));
          } else drag.last(b, n);
        }
      } else if (sec == SidebarLayout.CATEGORIES) {
        int cMask = layout.categoriesMask();
        if (cMask == 0) continue;
        m.hint(b, "Categories");
        List<Integer> ids = layout.categoryOrder();
        FolderOrder drag = layout.drag(null, SidebarLayout.CAT_ORDER, ids);
        for (int n : ids) {
          if ((cMask & (1 << n)) == 0) continue;
          m.option(
              b,
              m.symbols[n],
              m.kinds[n],
              () -> {
                m.category = n;
                m.go(4);
              });
          drag.last(b, n);
        }
      } else if (sec == SidebarLayout.LIBRARY) {
        int lMask = layout.libraryMask();
        List<Integer> lOrder = layout.libraryOrder();
        boolean any = false;
        for (int id : lOrder) if ((lMask & (1 << id)) != 0) any = true;
        if (!any) continue;
        m.hint(b, "Library");
        FolderOrder drag = layout.drag(null, SidebarLayout.LIB_ORDER, lOrder);
        for (int id : lOrder) {
          if ((lMask & (1 << id)) == 0) continue;
          int entryId = id;
          m.option(
              b,
              entryId == 1 ? ic_star : SidebarLayout.LIBRARY_ICONS[entryId],
              SidebarLayout.LIBRARY_LABELS[entryId],
              () -> layout.openLibrary(entryId));
          drag.last(b, id);
        }
      } else if (sec == SidebarLayout.TOOLS) {
        int tMask = layout.toolsMask();
        List<Integer> tOrder = layout.toolsOrder();
        boolean any = false;
        for (int id : tOrder)
          if (layout.toolAvailable(id) && (tMask & (1 << id)) != 0) any = true;
        if (!any) continue;
        m.hint(b, "Tools");
        FolderOrder drag = layout.drag(null, SidebarLayout.TOOLS_ORDER, tOrder);
        for (int id : tOrder) {
          if (!layout.toolAvailable(id) || (tMask & (1 << id)) == 0) continue;
          int toolId = id;
          m.option(
              b,
              SidebarLayout.TOOLS_ICONS[toolId],
              SidebarLayout.TOOLS_LABELS[toolId],
              () -> layout.openTool(toolId));
          drag.last(b, id);
        }
      } else if (sec == SidebarLayout.HISTORY) {
        int lim = layout.historyLimit();
        List<File> visited = new ArrayList<>();
        for (File f : past) {
          if (m.valid(f) && f.exists()) {
            visited.add(f);
            if (visited.size() >= lim) break;
          }
        }
        if (visited.isEmpty()) continue;
        m.hint(b, "Visited folders");
        FolderOrder drag = layout.history(null, visited);
        for (File f : visited) {
          m.option(b, ic_schedule, m.title(f), () -> m.openDir(f));
          drag.add(b.getChildAt(b.getChildCount() - 1), f.getPath(), null);
        }
      }
      headings.heading(b, start, sec);
    }
  }

  String sortKey() {
    return m.page == 1 ? "sort:" + m.dir : "sort";
  }

  boolean denyAuto;

  boolean horizontal() {
    return m.side.contentWidth() >= 600 || m.side.shortWindow();
  }

  boolean dual() {
    return m.page == 1
        && (split
            || (!denyAuto
                && pref("autoDual", true)
                && m.getResources().getConfiguration().screenWidthDp >= 840
                && m.getResources().getConfiguration().screenWidthDp
                    > m.getResources().getConfiguration().screenHeightDp));
  }

  void dualToggle() {
    split = !dual();
    denyAuto = !split;
    m.prefs.edit().putBoolean("split", split).apply();
    if (Motion.enabled() && m.frame != null && m.frame.isLaidOut()) {
      android.transition.TransitionSet set = new android.transition.TransitionSet();
      set.setOrdering(android.transition.TransitionSet.ORDERING_TOGETHER);
      set.addTransition(new android.transition.ChangeBounds());
      set.addTransition(new android.transition.Fade());
      set.setDuration(220);
      set.setInterpolator(Motion.EASE);
      android.transition.TransitionManager.beginDelayedTransition(m.frame, set);
    }
    m.go(1);
  }

  void activateOther() {
    File f = other;
    other = m.dir;
    secondActive = !secondActive;
    visit(f, true);
  }

  void bars() {
    HorizontalScrollView strip = m.put(m.frame, new HorizontalScrollView(m), MATCH, WRAP, 0);
    strip.setHorizontalScrollBarEnabled(false);
    LinearLayout bar = m.row();
    m.pad(bar, 12, 2);
    strip.addView(bar);
    for (int i = 0; i < m.tabs.size(); i++) {
      int n = i;
      File f = m.tabs.get(n);
      boolean active = i == m.tab;
      LinearLayout item = m.put(bar, m.row(), WRAP, 42, 0);
      m.gap(item, 12);
      m.put(
          item,
          m.icon(active ? ic_folder_open : ic_folder_fill, active ? m.onChip : m.sub),
          18,
          18,
          0);
      m.gap(item, 7);
      TextView v =
          m.put(item, m.one(m.title(f), 14, active ? m.onChip : m.sub, true), WRAP, WRAP, 0);
      v.setMaxWidth(m.dp(135));
      m.touch(
          item,
          active ? m.chip : m.panel,
          24,
          () -> {
            if (!active) switchTab(n);
            else m.tabsSheet();
          });
      item.setSelected(active);
      drop(item, f, () -> { if (!active) switchTab(n); });

      item.setOnLongClickListener(
          x -> {
            tabMenu(n);
            return true;
          });
      if (m.tabs.size() > 1 && pref("closeTab", true)) {
        ImageView close = m.button(item, ic_close, "Close " + m.title(f), () -> closeTab(n));
        close.getLayoutParams().width = m.dp(40);
        m.pad(close, 11, 11);
      } else m.gap(item, 15);
      if (active) strip.post(() -> strip.scrollTo(Math.max(0, item.getLeft() - m.dp(24)), 0));
      m.gap(bar, 5);
    }
    m.tonalButton(bar, ic_add, "New tab", () -> newTab(m.root), false);
  }

  void tabMenu(int n) {
    LinearLayout b = m.sheet(m.title(m.tabs.get(n)));
    m.option(b, ic_tab_duplicate, "Clone tab", () -> newTab(m.tabs.get(n)));
    m.option(
        b,
        ic_vertical_split,
        "Open in second panel",
        () -> {
          other = m.tabs.get(n);
          split = true;
          m.prefs.edit().putBoolean("split", true).apply();
          m.go(1);
        });
    if (n > 0)
      m.option(
          b,
          ic_arrow_back,
          "Move left",
          () -> {
            Collections.swap(m.tabs, n, n - 1);
            switchTab(n - 1);
          });
    if (n + 1 < m.tabs.size())
      m.option(
          b,
          ic_arrow_forward,
          "Move right",
          () -> {
            Collections.swap(m.tabs, n, n + 1);
            switchTab(n + 1);
          });
    if (m.tabs.size() > 1) {
      if (n > 0)
        m.option(
            b,
            ic_left_panel_open,
            "Close tabs to left",
            () -> {
              m.tabs.subList(0, n).clear();
              switchTab(0);
            });
      if (n < m.tabs.size() - 1)
        m.option(
            b,
            ic_right_panel_open,
            "Close tabs to right",
            () -> {
              m.tabs.subList(n + 1, m.tabs.size()).clear();
              switchTab(n);
            });
      m.option(b, ic_close, "Close tab", () -> closeTab(n));
      m.option(
          b,
          ic_tab,
          "Close other tabs",
          () -> {
            File f = m.tabs.get(n);
            m.tabs.clear();
            m.tabs.add(f);
            switchTab(0);
          });
    }
  }

  void path() {
    m.ask("Go to folder", m.dir.getPath(), m.volumes::path);
  }

  void setupBody() {
    second = null;
    activeActions = otherActions = null;
    if (m.tree.enabled()) {
      m.tree.attach();
      return;
    }
    if (!dual()) {
      m.body = m.put(m.frame, m.col(), MATCH, 0, 1);
      m.pad(m.body, 12, 3);
      drop(m.body, m.dir, null);
      m.load();
      return;
    }
    if (other == null || !m.valid(other) || !other.isDirectory()) other = m.root;
    boolean landscape = horizontal();
    LinearLayout pair = m.put(m.frame, landscape ? m.row() : m.col(), MATCH, 0, 1);
    m.pad(pair, 9, 3);
    LinearLayout a = m.col(), b = m.col();
    m.put(pair, secondActive ? b : a, landscape ? 0 : MATCH, landscape ? MATCH : 0, 1);
    m.gap(pair, 6);
    m.put(pair, secondActive ? a : b, landscape ? 0 : MATCH, landscape ? MATCH : 0, 1);
    header(a, m.dir, true);
    header(b, other, false);
    m.body = m.put(a, m.col(), MATCH, 0, 1);
    secondaryBody = m.put(b, m.col(), MATCH, 0, 1);
    drop(m.body, m.dir, null);
    drop(secondaryBody, other, null);
    m.load();
    loadOther();
  }

  void loadOther() {
    LinearLayout right = secondaryBody;
    File dest = other;
    int ticket = m.epoch;
    boolean hidden = m.hidden;
    m.scan.submit(
        () -> {
          List<File> data = new ArrayList<>();
          String err = null;
          long folderStamp = FileRows.stamp(dest);
          try {
            Set<File> folders = new HashSet<>();
            try (java.nio.file.DirectoryStream<java.nio.file.Path> paths =
                Files.newDirectoryStream(dest.toPath())) {
              for (java.nio.file.Path path : paths) {
                if (Thread.currentThread().isInterrupted() || ticket != m.epoch) return;
                File f = path.toFile();
                if (!f.getName().equalsIgnoreCase(Disk.BIN)
                    && (hidden || !f.isHidden())
                    && !Files.isSymbolicLink(path)) {
                  data.add(f);
                  if (f.isDirectory()) folders.add(f);
                }
              }
            }
            data.sort(
                Comparator.<File>comparingInt(f -> folders.contains(f) ? 0 : 1)
                    .thenComparing(File::getName, String.CASE_INSENSITIVE_ORDER));
          } catch (Exception e) {
            err = m.error(e);
          }
          String msg = err;
          m.ui.post(
              () -> {
                if (ticket != m.epoch || m.isDestroyed()) return;
                if (!m.omissions.isEmpty()) data.removeIf(f -> Deletion.contains(m.omissions, f));
                if (second != null && !data.isEmpty()) {
                  FileRows.replace(second, data, folderStamp);
                  return;
                }
                second = null;
                emptyFolderStamp = msg == null && data.isEmpty() ? folderStamp : 0;
                right.removeAllViews();
                if (data.isEmpty()) {
                  m.hint(right, msg == null ? "Empty folder · Drop files here" : msg);
                  return;
                }
                second = m.put(right, new FastScroll.Grid(m), MATCH, 0, 1);
                second.setNumColumns(1);
                m.dockMotion.watch(second);
                second.setVerticalSpacing(m.dp(2));
                second.setSelector(new ColorDrawable(0));
                second.setAdapter(new FileRows(m, data, true, folderStamp));
              });
        });
  }

  void header(LinearLayout box, File f, boolean active) {
    LinearLayout h = m.add(box, m.row());
    m.touch(h, active ? m.chip : m.raised, 16, active ? this::path : this::activateOther);
    m.button(
        h,
        ic_arrow_upward,
        "Up in " + m.title(f),
        () -> {
          if (m.volumes.atRoot(f)) return;
          if (active) m.openDir(f.getParentFile());
          else {
            other = f.getParentFile();
            m.refresh();
          }
        });
    m.put(h, m.one(m.title(f), 15, m.onChip, true), 0, 42, 1);
    LinearLayout actions = m.put(h, m.row(), WRAP, 48, 0);
    if (active) activeActions = actions;
    else otherActions = actions;
    m.gap(box, 4);
    drop(h, f);
  }

  void updateHeaders() {
    if (!dual() || activeActions == null) return;
    updateHeader(activeActions, m.dir, true);
    updateHeader(otherActions, other, false);
  }

  void updateHeader(LinearLayout h, File f, boolean active) {
    h.removeAllViews();
    if (!m.selected.isEmpty())
      m.button(
          h, ic_move_to_inbox, "Send here", () -> chooseTransfer(new ArrayList<>(m.selected), f));
    else if (!active) m.button(h, ic_swap_horiz, "Activate panel", this::activateOther);
  }

  DragMenu menu;

  static final class Drag {
    final List<File> files;

    Drag(List<File> files) {
      this.files = List.copyOf(files);
    }
  }

  boolean drag(View view, List<File> selected) {
    if (selected.isEmpty()) return false;
    releaseGesture();
    List<File> files = m.top(selected);
    Drag local = new Drag(files);
    ClipData clip = null;
    // Large selections still work locally without exceeding Android's Binder limit.
    if (files.size() <= 250) {
      try {
        clip = Reader.dragClip(m, files);
      } catch (IOException | SecurityException ignored) {
        // Never expose a partial selection or a raw file path as a fallback.
      }
    }
    if (menu != null) menu.finish();
    menu = new DragMenu(m, local);
    TextView badge = m.one(files.size() == 1 ? files.get(0).getName() : files.size() + " items", 15, m.onAccent, true);
    badge.setMaxWidth(m.dp(200));
    badge.setBackground(m.shape(m.accent, 20));
    m.pad(badge, 18, 12);
    badge.measure(0, 0);
    badge.layout(0, 0, badge.getMeasuredWidth(), badge.getMeasuredHeight());
    try {
      boolean started = view.startDragAndDrop(
          clip == null ? ClipData.newPlainText("Lilac", files.size() + " items") : clip,
          new View.DragShadowBuilder(badge), local,
          clip == null ? 0 : View.DRAG_FLAG_GLOBAL | View.DRAG_FLAG_GLOBAL_URI_READ);
      if (!started) menu.finish();
      return started;
    } catch (RuntimeException error) {
      if (menu != null) menu.finish();
      m.toast("Unable to start drag");
      return false;
    }
  }

  void drop(View v, File dest) {
    drop(v, dest, null);
  }

  void drop(View v, File dest, Runnable navigate) {
    v.setTag(R.id.drag_destination, new DragMenu.Target(() -> dest, navigate));
  }

  void dropTransfer(List<File> files, File dest) {
    if (!m.valid(dest) || !dest.isDirectory()) {
      m.toast("Destination is unavailable");
      return;
    }
    for (File source : files) {
      if (dest.toPath().startsWith(source.toPath())) {
        m.toast("Choose a folder outside the selection");
        return;
      }
    }
    List<File> batch = new ArrayList<>(m.top(files));
    // A drop within the source folder is never a request to duplicate a file.
    batch.removeIf(f -> dest.equals(f.getParentFile()));
    if (batch.isEmpty()) {
      m.notice("Already in this folder", false);
      return;
    }
    m.confirmDrop(List.copyOf(batch), dest);
  }

  void chooseTransfer(List<File> files, File dest) {
    if (!m.valid(dest) || !dest.isDirectory()) return;
    for (File source : files) {
      if (dest.toPath().startsWith(source.toPath())) {
        m.toast("Choose a folder outside the selection");
        return;
      }
    }
    LinearLayout b = m.sheet("Transfer " + files.size() + " item" + (files.size() > 1 ? "s" : ""));
    m.hint(b, "Destination\n" + dest);
    m.option(b, ic_content_copy, "Copy here", () -> m.transferTo(files, false, dest));
    m.option(b, ic_drive_file_move, "Move here", () -> m.transferTo(files, true, dest));
  }
}
