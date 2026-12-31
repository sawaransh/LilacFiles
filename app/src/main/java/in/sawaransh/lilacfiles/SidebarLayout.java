package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;

/**
 * Full modular layout engine and Settings customizer for both the wide/desktop SidePanel
 * and the portrait Locations sidebar drawer.
 */
final class SidebarLayout {
  static final int STORAGE = 0,
      BOOKMARKS = 1,
      QUICK = 2,
      CATEGORIES = 3,
      LIBRARY = 4,
      TOOLS = 5,
      HISTORY = 6;

  static final String[] NAMES = {
    "Storage",
    "Starred folders",
    "Quick access",
    "Categories",
    "Library",
    "Tools",
    "Visited folders"
  };

  static final String ORDER = "sideOrder",
      VISIBLE = "sideVisible",
      STORAGE_MASK = "sideStorageMask",
      BOOKMARK_HEADER = "sideBookmarkHeader",
      QUICK_ORDER = "sideQuickOrder",
      CAT_ORDER = "sideCategoryOrder",
      HISTORY_ORDER = "sideHistoryOrder",
      QUICK_MASK = "sideQuickMask",
      CAT_MASK = "sideCategories",
      LIB_ORDER = "sideLibraryOrder",
      LIB_MASK = "sideLibraryMask",
      TOOLS_ORDER = "sideToolsOrder",
      TOOLS_MASK = "sideToolsMask",
      HISTORY_LIMIT = "sideHistoryLimit";

  // Storage items
  static final String[] STORAGE_LABELS = {
    "Internal storage", "Drives & connected folders", "Manage storage"
  };
  static final int[] STORAGE_ICONS = {ic_storage, ic_folder_shared, ic_cloud};

  // Library items
  static final String[] LIBRARY_LABELS = {"Recent files", "Starred", "Secure", "Bin"};
  static final int[] LIBRARY_ICONS = {ic_history, ic_star_fill, ic_lock_fill, ic_delete};

  // Tools items (Settings is intentionally decoupled from Tools!)
  static final String[] TOOLS_LABELS = {
    "Toolbox",
    "Storage cleaner",
    "Network & sharing",
    "Compare folders",
    "App Manager",
    "File tags"
  };
  static final int[] TOOLS_ICONS = {
    ic_toolbox, ic_storage, ic_wifi, ic_compare_arrows, ic_android, ic_tag_outline
  };

  static final int DEFAULT_VISIBLE = (1 << STORAGE) | (1 << BOOKMARKS) | (1 << QUICK) | (1 << LIBRARY) | (1 << TOOLS);

  final Main m;
  final List<Integer> order = new ArrayList<>();
  int visible;

  SidebarLayout(Main m) {
    this.m = m;
    for (String item : m.prefs.getString(ORDER, "").split(",")) {
      if (item.matches("[0-6]")) {
        int id = Integer.parseInt(item);
        if (!order.contains(id)) order.add(id);
      }
    }
    for (int i = 0; i < NAMES.length; i++) if (!order.contains(i)) order.add(i);
    visible = m.prefs.getInt(VISIBLE, DEFAULT_VISIBLE);
  }

  boolean shows(int id) {
    return (visible & (1 << id)) != 0;
  }

  boolean bookmarkHeader() {
    return m.prefs.getBoolean(BOOKMARK_HEADER, true);
  }

  int storageMask() {
    return m.prefs.getInt(STORAGE_MASK, 7);
  }

  List<Integer> quickOrder() {
    return parseItemOrder(m.prefs.getString(QUICK_ORDER, ""), 7);
  }

  List<Integer> categoryOrder() {
    return parseItemOrder(m.prefs.getString(CAT_ORDER, ""), m.kinds.length);
  }

  // Replace only visible slots. Hidden items retain their rank when re-enabled.
  static <T> void merge(List<T> full, List<T> visible) {
    Set<T> shown = new HashSet<>(visible);
    int next = 0;
    for (int i = 0; i < full.size(); i++)
      if (shown.contains(full.get(i))) full.set(i, visible.get(next++));
  }

  FolderOrder drag(SidePanel panel, String key, List<Integer> full) {
    FolderOrder drag = new FolderOrder(m, panel);
    drag.sections = ORDER.equals(key);
    drag.save = keys -> {
      List<Integer> visible = new ArrayList<>();
      for (String id : keys) visible.add(Integer.parseInt(id));
      merge(full, visible);
      m.prefs.edit().putString(key, TextUtils.join(",", full)).apply();
    };
    return drag;
  }

  FolderOrder bookmarks(SidePanel panel) {
    FolderOrder drag = new FolderOrder(m, panel);
    drag.save = keys -> {
      List<String> full = m.orderedStars();
      merge(full, keys);
      m.persistStarOrder(full);
    };
    return drag;
  }

  FolderOrder history(SidePanel panel, List<File> visited) {
    Map<String, Integer> rank = new HashMap<>();
    try {
      org.json.JSONArray saved = new org.json.JSONArray(m.prefs.getString(HISTORY_ORDER, "[]"));
      for (int i = 0; i < saved.length(); i++) rank.put(saved.getString(i), i);
    } catch (org.json.JSONException ignored) {}
    visited.sort(Comparator.comparingInt(f -> rank.getOrDefault(f.getPath(), -1)));
    FolderOrder drag = new FolderOrder(m, panel);
    drag.save = keys -> m.prefs.edit().putString(HISTORY_ORDER, new org.json.JSONArray(keys).toString()).apply();
    return drag;
  }

  int quickMask() {
    return m.prefs.contains(QUICK_MASK)
        ? (m.prefs.getInt(QUICK_MASK, 3) & 127)
        : (QuickAccess.mask(m) & 127);
  }

  int categoriesMask() {
    return m.prefs.contains(CAT_MASK)
        ? (m.prefs.getInt(CAT_MASK, 63) & 127)
        : (m.prefs.getInt(HomeLayout.TILES, 63) & 127);
  }

  int libraryMask() {
    return m.prefs.getInt(LIB_MASK, 15);
  }

  List<Integer> libraryOrder() {
    return parseItemOrder(m.prefs.getString(LIB_ORDER, ""), LIBRARY_LABELS.length);
  }

  int toolsMask() {
    return m.prefs.getInt(TOOLS_MASK, 63);
  }

  List<Integer> toolsOrder() {
    return parseItemOrder(m.prefs.getString(TOOLS_ORDER, ""), TOOLS_LABELS.length);
  }

  int historyLimit() {
    return Math.max(1, Math.min(8, m.prefs.getInt(HISTORY_LIMIT, 5)));
  }

  boolean toolAvailable(int toolId) {
    if (toolId == 2) return Modules.installed(m, Modules.CONNECT);
    if (toolId == 3) return Modules.installed(m, Modules.COMPARE);
    if (toolId == 4) return Modules.installed(m, Modules.APPS);
    return true;
  }

  void openLibrary(int id) {
    if (id == 0) {
      m.category = -1;
      m.go(4);
    } else if (id == 1) m.go(2);
    else if (id == 2) m.go(6);
    else if (id == 3) m.go(3);
  }

  boolean isLibraryActive(boolean local, int id) {
    if (!local) return false;
    if (id == 0) return m.page == 4 && m.category < 0;
    if (id == 1) return m.page == 2;
    if (id == 2) return m.page == 6;
    return id == 3 && m.page == 3;
  }

  void openTool(int id) {
    if (id == 0) m.go(7);
    else if (id == 1) m.tools.insights();
    else if (id == 2) new WifiShare(m).open(m.page == 1 ? m.dir : m.root);
    else if (id == 3) FolderCompare.open(m, m.page == 1 ? m.dir : m.root);
    else if (id == 4) new AppManager(m).open(false);
    else if (id == 5) m.organize.library();
  }

  boolean isToolActive(boolean local, int id) {
    return local && id == 0 && m.page == 7;
  }

  List<File> starredFolders() {
    List<File> result = new ArrayList<>();
    for (String path : m.orderedStars()) {
      File f = new File(path);
      if (m.valid(f) && f.isDirectory()) result.add(f);
    }
    return result;
  }

  private static List<Integer> parseItemOrder(String raw, int count) {
    List<Integer> list = new ArrayList<>(count);
    for (String part : raw.split(",")) {
      if (part.isEmpty()) continue;
      try {
        int id = Integer.parseInt(part.trim());
        if (id >= 0 && id < count && !list.contains(id)) list.add(id);
      } catch (NumberFormatException ignored) {
      }
    }
    for (int i = 0; i < count; i++) if (!list.contains(i)) list.add(i);
    return list;
  }

  void syncLive(Preferences ui) {
    m.side.bind();
    if (ui != null) {
      ui.refreshOnClose = true;
      if (ui.panel != null) ui.panel.bind();
    }
  }

  void save(Preferences ui) {
    m.prefs.edit().putString(ORDER, TextUtils.join(",", order)).putInt(VISIBLE, visible).apply();
    syncLive(ui);
  }

  static int subPageForSection(int sectionId) {
    return 28 + sectionId; // 28..34
  }

  static String subPageTitle(int page) {
    int idx = page - 28;
    return idx >= 0 && idx < NAMES.length ? NAMES[idx] : "Sidebar";
  }

  void editor(Preferences ui) {
    m.hint(
        ui.box,
        "Hold and drag headings or items in the sidebar to reorder them. Tap the eye to show or hide a section, or tap a card to"
            + " customize its items and folder icons.");
    LinearLayout list = m.add(ui.box, m.col());
    for (int id : order) {
      boolean on = shows(id);
      LinearLayout card = m.put(list, m.row(), MATCH, 82, 0);
      ((LinearLayout.LayoutParams) card.getLayoutParams()).bottomMargin = m.dp(7);
      card.setBackground(m.shape(m.panel, 22));
      ImageView handle = m.put(card, m.icon(ic_drag_indicator, m.sub), 44, 64, 0);
      m.pad(handle, 10, 18);
      handle.setContentDescription("Reorder " + NAMES[id]);
      handle.setOnTouchListener(
          new ReorderDrag(
              ui,
              list,
              order,
              card,
              id,
              () -> {
                save(ui);
                ui.show(27);
              }));
      handle.setOnClickListener(
          v -> {
            int i = order.indexOf(id);
            order.remove(i);
            order.add(i == 0 ? order.size() : i - 1, id);
            save(ui);
            ui.show(27);
          });

      LinearLayout content = m.put(card, m.col(), 0, WRAP, 1);
      content.setContentDescription(NAMES[id]);
      LinearLayout title = m.add(content, m.row());
      m.put(title, m.one(NAMES[id], 15, m.fg, true), 0, 24, 1);
      m.put(title, m.icon(ic_chevron_right, m.sub), 18, 18, 0);
      m.gap(content, 4);
      sectionPreview(content, id);
      content.setAlpha(on ? 1f : .5f);

      ImageView eye =
          m.button(
              card, on ? ic_visibility : ic_visibility_off, NAMES[id] + " visibility", () -> {});
      eye.setColorFilter(on ? m.accent : m.sub);
      eye.setStateDescription(on ? "Visible" : "Hidden");
      eye.setOnClickListener(
          v -> {
            visible ^= 1 << id;
            save(ui);
            boolean active = shows(id);
            eye.setImageResource(active ? ic_visibility : ic_visibility_off);
            eye.setColorFilter(active ? m.accent : m.sub);
            eye.setStateDescription(active ? "Visible" : "Hidden");
            content
                .animate()
                .alpha(active ? 1f : .5f)
                .setDuration(Motion.enabled() ? 160 : 0)
                .start();
          });
      m.touch(content, 0, 12, () -> ui.show(subPageForSection(id)));
    }

    ui.group("Display");
    boolean defaultExpanded = m.getResources().getConfiguration().screenWidthDp >= 720;
    sidebarSwitch(
        ui,
        "sideExpanded",
        "Expand sidebar labels on wide screens",
        defaultExpanded,
        next -> {
          m.side.animateWidth();
          m.side.bind();
          if (ui.panel != null) {
            ui.panel.animateWidth();
            ui.panel.bind();
          }
          if (m.listView != null) m.configureGrid(m.listView);
        });

    m.gap(ui.box, 6);
    ui.item(
        ic_reset_settings,
        "Restore default sidebar",
        3,
        () -> {
          android.content.SharedPreferences.Editor reset = m.prefs.edit();
          FolderOrder.resetStorageActions(m, reset);
          reset.remove(ORDER)
              .remove(VISIBLE)
              .remove(STORAGE_MASK)
              .remove(BOOKMARK_HEADER)
              .remove(QUICK_ORDER)
              .remove(CAT_ORDER)
              .remove(HISTORY_ORDER)
              .remove(QUICK_MASK)
              .remove(CAT_MASK)
              .remove(LIB_ORDER)
              .remove(LIB_MASK)
              .remove(TOOLS_ORDER)
              .remove(TOOLS_MASK)
              .remove(HISTORY_LIMIT)
              .apply();
          syncLive(ui);
          ui.show(27);
        });
  }

  private void sidebarSwitch(Preferences ui, String key, String label, boolean def) {
    sidebarSwitch(ui, key, label, def, null);
  }

  private void sidebarSwitch(
      Preferences ui,
      String key,
      String label,
      boolean def,
      java.util.function.Consumer<Boolean> extra) {
    boolean value = m.prefs.getBoolean(key, def);
    LinearLayout item = m.add(ui.box, m.row());
    m.pad(item, 13, 14);
    m.put(item, m.label(label, 15, m.fg, false), 0, WRAP, 1);
    Switch sw = m.put(item, new Switch(m), WRAP, WRAP, 0);
    sw.setChecked(value);
    sw.setClickable(false);
    sw.setFocusable(false);
    sw.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    sw.setThumbTintList(ColorStateList.valueOf(value ? m.accent : m.sub));
    sw.setTrackTintList(ColorStateList.valueOf(m.chip));
    m.gap(ui.box, 4);
    item.setStateDescription(value ? "On" : "Off");
    m.touch(
        item,
        m.panel,
        18,
        () -> {
          boolean next = !m.prefs.getBoolean(key, def);
          sw.setChecked(next);
          sw.setThumbTintList(ColorStateList.valueOf(next ? m.accent : m.sub));
          item.setStateDescription(next ? "On" : "Off");
          m.prefs.edit().putBoolean(key, next).apply();
          syncLive(ui);
          if (extra != null) extra.accept(next);
        });
  }

  private void sectionPreview(LinearLayout parent, int id) {
    if (id == BOOKMARKS) {
      List<File> dirs = starredFolders();
      if (dirs.isEmpty()) {
        LinearLayout row = m.add(parent, m.row());
        m.put(row, m.icon(ic_folder_special_fill, m.accent), 16, 16, 0);
        m.gap(row, 6);
        m.put(row, m.one("Bookmark folders with custom icons", 13, m.sub, false), 0, 23, 1);
        return;
      }
      LinearLayout strip = m.add(parent, m.row());
      int shown = 0;
      for (File f : dirs) {
        if (shown++ >= 5) break;
        Shortcut bm = Shortcut.bookmark(m, f);
        ImageView tile = m.put(strip, m.icon(bm.icon(), m.onChip), 27, 25, 0);
        tile.setBackground(m.shape(m.chip, 9));
        m.pad(tile, 5, 4);
        m.gap(strip, 4);
      }
      if (dirs.size() > 5)
        m.put(strip, m.one("+" + (dirs.size() - 5), 12, m.sub, true), 0, 24, 1);
      else if (dirs.size() <= 2) {
        m.put(
            strip,
            m.one(
                dirs.size() == 1
                    ? Shortcut.bookmark(m, dirs.get(0)).name()
                    : dirs.size() + " folders",
                12,
                m.sub,
                false),
            0,
            24,
            1);
      }
      return;
    }
    if (id == HISTORY) {
      int lim = historyLimit();
      LinearLayout row = m.add(parent, m.row());
      m.put(row, m.icon(ic_schedule, m.accent), 16, 16, 0);
      m.gap(row, 6);
      m.put(
          row,
          m.one("Up to " + lim + " recent " + (lim == 1 ? "folder" : "folders"), 13, m.sub, false),
          0,
          23,
          1);
      return;
    }
    List<Integer> icons = new ArrayList<>();
    boolean pastel = id == CATEGORIES;
    List<Integer> catIndices = new ArrayList<>();
    if (id == STORAGE) {
      int mask = storageMask();
      for (int i = 0; i < STORAGE_ICONS.length; i++)
        if ((mask & (1 << i)) != 0) icons.add(STORAGE_ICONS[i]);
    } else if (id == QUICK) {
      int mask = quickMask();
      for (int i : quickOrder())
        if ((mask & (1 << i)) != 0) icons.add(QuickAccess.icon(m, i));
    } else if (id == CATEGORIES) {
      int mask = categoriesMask();
      for (int i : categoryOrder())
        if ((mask & (1 << i)) != 0) {
          icons.add(m.symbols[i]);
          catIndices.add(i);
        }
    } else if (id == LIBRARY) {
      int mask = libraryMask();
      for (int idx : libraryOrder())
        if ((mask & (1 << idx)) != 0) icons.add(LIBRARY_ICONS[idx]);
    } else if (id == TOOLS) {
      int mask = toolsMask();
      for (int idx : toolsOrder())
        if (toolAvailable(idx) && (mask & (1 << idx)) != 0) icons.add(TOOLS_ICONS[idx]);
    }
    LinearLayout strip = m.add(parent, m.row());
    if (icons.isEmpty()) {
      m.add(strip, m.one("No items selected", 13, m.sub, false));
      return;
    }
    for (int i = 0; i < Math.min(5, icons.size()); i++) {
      int ci = pastel ? catIndices.get(i) : 0;
      ImageView tile =
          m.put(
              strip,
              m.icon(icons.get(i), pastel ? m.tints[ci] : m.onChip),
              27,
              25,
              0);
      tile.setBackground(m.shape(pastel ? m.pastels[ci] : m.chip, 9));
      m.pad(tile, 5, 4);
      m.gap(strip, 4);
    }
    if (icons.size() > 5)
      m.put(strip, m.one("+" + (icons.size() - 5), 12, m.sub, true), 0, 24, 1);
  }

  void subPage(Preferences ui, int page) {
    int id = page - 28;
    if (id < 0 || id >= NAMES.length) return;
    if (!shows(id)) {
      ui.item(
          ic_visibility_off,
          "Hidden in Sidebar · Tap to show",
          3,
          () -> {
            visible |= 1 << id;
            save(ui);
            ui.show(page);
          });
      m.gap(ui.box, 6);
    }

    if (id == STORAGE) {
      m.hint(ui.box, "Choose which storage entries appear in the sidebar.");
      for (int i = 0; i < STORAGE_LABELS.length; i++) {
        final int bit = 1 << i;
        boolean on = (storageMask() & bit) != 0;
        toggleRow(
            ui,
            STORAGE_ICONS[i],
            STORAGE_LABELS[i],
            on,
            next -> {
              int cur = storageMask();
              m.prefs.edit().putInt(STORAGE_MASK, next ? (cur | bit) : (cur & ~bit)).apply();
              syncLive(ui);
            });
      }
      m.gap(ui.box, 8);
      ui.item(
          ic_folder_shared,
          "Manage & reorder connected folders",
          3,
          m.providers::locations);
      return;
    }

    if (id == BOOKMARKS) {
      bookmarksEditor(ui, page);
      return;
    }

    if (id == QUICK) {
      m.hint(
          ui.box,
          "Tap a tile to show or hide it in the sidebar. Hold a folder tile to change its icon.");
      if (!m.prefs.contains(QUICK_MASK)) {
        m.prefs.edit().putInt(QUICK_MASK, quickMask()).apply();
      }
      QuickAccess.tiles(
          m,
          m.add(ui.box, m.col()),
          QUICK_MASK,
          Arrays.copyOf(QuickAccess.labels, 7),
          Arrays.copyOf(QuickAccess.icons, 7),
          QuickAccess.mask(m) & 127);
      return;
    }

    if (id == CATEGORIES) {
      m.hint(ui.box, "Tap a file category to show or hide it in the sidebar.");
      if (!m.prefs.contains(CAT_MASK)) {
        m.prefs.edit().putInt(CAT_MASK, categoriesMask()).apply();
      }
      QuickAccess.tiles(
          m,
          m.add(ui.box, m.col()),
          CAT_MASK,
          m.kinds,
          m.symbols,
          63);
      return;
    }

    if (id == LIBRARY) {
      m.hint(ui.box, "Drag handles to reorder Library items, or toggle individual entries.");
      reorderableItemList(
          ui,
          page,
          LIBRARY_LABELS,
          LIBRARY_ICONS,
          libraryOrder(),
          libraryMask(),
          LIB_ORDER,
          LIB_MASK,
          null);
      return;
    }

    if (id == TOOLS) {
      m.hint(
          ui.box,
          "Drag handles to reorder Tools, or hide individual tools.");
      reorderableItemList(
          ui,
          page,
          TOOLS_LABELS,
          TOOLS_ICONS,
          toolsOrder(),
          toolsMask(),
          TOOLS_ORDER,
          TOOLS_MASK,
          this::toolAvailable);
      return;
    }

    if (id == HISTORY) {
      int lim = historyLimit();
      ui.group("Maximum visited folders");
      for (int i = 1; i <= 8; i++) {
        int n = i;
        ui.item(
            i == lim ? ic_check_circle_fill : ic_radio_button_unchecked,
            i + (i == 1 ? " folder" : " folders"),
            i == 1 ? 1 : i == 8 ? 2 : 0,
            () -> {
              m.prefs.edit().putInt(HISTORY_LIMIT, n).apply();
              syncLive(ui);
              ui.show(page);
            });
      }
      if (!m.navx.past.isEmpty()) {
        m.gap(ui.box, 8);
        ui.item(
            ic_delete,
            "Clear visited folder history",
            3,
            () -> {
              m.navx.past.clear();
              m.navx.forward.clear();
              syncLive(ui);
              m.toast("Folder history cleared");
              ui.show(page);
            });
      }
    }
  }

  private void bookmarksEditor(Preferences ui, int page) {
    m.hint(
        ui.box,
        "Starred folders appear directly in your sidebar like desktop bookmarks. Tap any folder"
            + " to customize its label and category icon (Photos, Videos, Music, Code, and more).");
    sidebarSwitch(ui, BOOKMARK_HEADER, "Show “Starred folders” section header", true);
    m.gap(ui.box, 8);
    m.add(
        ui.box,
        m.pill(
            ic_add,
            "Add folder bookmark",
            m.accent,
            m.onAccent,
            () ->
                Folders.choose(
                    m,
                    "Bookmark folder",
                    "Add to sidebar",
                    true,
                    dir -> {
                      if (dir == null || !m.valid(dir) || !dir.isDirectory()) return;
                      if (!m.stars().contains(dir.getPath())) {
                        m.star(Collections.singletonList(dir));
                      }
                      m.settings();
                      m.settingsUi.show(page);
                      Shortcut.bookmark(m, dir)
                          .editInline(
                              () -> {
                                syncLive(m.settingsUi);
                                if (m.settingsUi.owner != null && m.settingsUi.screen == page)
                                  m.settingsUi.show(page);
                              });
                    })));
    m.gap(ui.box, 12);

    List<File> dirs = starredFolders();
    if (dirs.isEmpty()) {
      m.hint(ui.box, "No starred folders yet. Tap “Add folder bookmark” above or star any folder.");
      return;
    }

    for (int i = 0; i < dirs.size(); i++) {
      final int idx = i;
      File f = dirs.get(i);
      Shortcut bm = Shortcut.bookmark(m, f);
      LinearLayout row = m.add(ui.box, m.row());
      row.setBackground(m.shape(m.panel, 20));
      m.pad(row, 12, 8);

      ImageView iconView = m.put(row, m.icon(bm.icon(), m.onChip), 38, 38, 0);
      iconView.setBackground(m.shape(m.chip, 13));
      m.pad(iconView, 8, 8);
      iconView.setContentDescription("Change icon for " + bm.name());

      m.gap(row, 12);
      LinearLayout labels = m.put(row, m.col(), 0, WRAP, 1);
      m.add(labels, m.one(bm.name(), 15, m.fg, true));
      m.add(labels, m.one(m.volumes.relative(f), 12, m.sub, false));

      Runnable openCustomizer =
          () ->
              bm.editInline(
                  () -> {
                    syncLive(ui);
                    if (ui.owner != null && ui.screen == page) ui.show(page);
                  });
      m.touch(labels, 0, 10, openCustomizer);
      iconView.setOnClickListener(v -> openCustomizer.run());

      m.button(row, ic_edit, "Customize " + bm.name(), openCustomizer);
      if (idx > 0) {
        m.button(
            row,
            ic_arrow_upward,
            "Move " + bm.name() + " up",
            () -> {
              reorderStarFolder(dirs.get(idx), dirs.get(idx - 1));
              syncLive(ui);
              ui.show(page);
            });
      }
      if (idx + 1 < dirs.size()) {
        m.button(
            row,
            ic_arrow_downward,
            "Move " + bm.name() + " down",
            () -> {
              reorderStarFolder(dirs.get(idx), dirs.get(idx + 1));
              syncLive(ui);
              ui.show(page);
            });
      }
      m.button(
          row,
          ic_close,
          "Remove " + bm.name(),
          () -> {
            m.star(Collections.singletonList(f));
            syncLive(ui);
            ui.show(page);
          });
      m.gap(ui.box, 6);
    }
  }

  private void reorderStarFolder(File a, File b) {
    List<String> all = m.orderedStars();
    int ia = all.indexOf(a.getPath()), ib = all.indexOf(b.getPath());
    if (ia >= 0 && ib >= 0) {
      Collections.swap(all, ia, ib);
      m.saveStarOrder(all);
    }
  }

  private void toggleRow(
      Preferences ui,
      int icon,
      String title,
      boolean initial,
      java.util.function.Consumer<Boolean> changed) {
    LinearLayout line = m.put(ui.box, m.row(), MATCH, 58, 0);
    ((LinearLayout.LayoutParams) line.getLayoutParams()).bottomMargin = m.dp(5);
    line.setBackground(m.shape(m.panel, 20));
    m.pad(line, 14, 0);
    ImageView ic = m.put(line, m.icon(icon, initial ? m.accent : m.sub), 22, 22, 0);
    m.gap(line, 12);
    m.put(line, m.one(title, 15, m.fg, true), 0, WRAP, 1);
    Switch sw = m.put(line, new Switch(m), WRAP, WRAP, 0);
    sw.setChecked(initial);
    sw.setClickable(false);
    sw.setFocusable(false);
    sw.setThumbTintList(ColorStateList.valueOf(initial ? m.accent : m.sub));
    sw.setTrackTintList(ColorStateList.valueOf(m.chip));
    line.setStateDescription(initial ? "Shown" : "Hidden");
    final boolean[] state = {initial};
    m.touch(
        line,
        m.panel,
        20,
        () -> {
          state[0] = !state[0];
          sw.setChecked(state[0]);
          sw.setThumbTintList(ColorStateList.valueOf(state[0] ? m.accent : m.sub));
          ic.setColorFilter(state[0] ? m.accent : m.sub);
          line.setStateDescription(state[0] ? "Shown" : "Hidden");
          changed.accept(state[0]);
        });
  }

  private void reorderableItemList(
      Preferences ui,
      int page,
      String[] labels,
      int[] icons,
      List<Integer> itemOrder,
      int mask,
      String orderKey,
      String maskKey,
      java.util.function.IntPredicate filter) {
    LinearLayout list = m.add(ui.box, m.col());
    final int[] activeMask = {mask};
    Runnable persistOrder =
        () -> {
          m.prefs.edit().putString(orderKey, TextUtils.join(",", itemOrder)).apply();
          syncLive(ui);
          ui.show(page);
        };
    for (int id : itemOrder) {
      if (filter != null && !filter.test(id)) continue;
      final int bit = 1 << id;
      boolean on = (activeMask[0] & bit) != 0;
      LinearLayout line = m.put(list, m.row(), MATCH, 60, 0);
      ((LinearLayout.LayoutParams) line.getLayoutParams()).bottomMargin = m.dp(5);
      line.setBackground(m.shape(m.panel, 20));
      m.pad(line, 6, 0);

      ImageView grip = m.put(line, m.icon(ic_drag_indicator, m.sub), 44, 52, 0);
      m.pad(grip, 10, 12);
      grip.setContentDescription("Reorder " + labels[id]);
      grip.setOnTouchListener(new ReorderDrag(ui, list, itemOrder, line, id, persistOrder));
      grip.setOnClickListener(
          v -> {
            int i = itemOrder.indexOf(id);
            itemOrder.remove(i);
            itemOrder.add(i == 0 ? itemOrder.size() : i - 1, id);
            persistOrder.run();
          });

      ImageView ic = m.put(line, m.icon(icons[id], on ? m.accent : m.sub), 22, 22, 0);
      m.gap(line, 12);
      m.put(line, m.one(labels[id], 15, m.fg, true), 0, WRAP, 1);

      Switch sw = m.put(line, new Switch(m), 60, 48, 0);
      sw.setContentDescription(labels[id]);
      sw.setChecked(on);
      sw.setThumbTintList(ColorStateList.valueOf(on ? m.accent : m.sub));
      sw.setTrackTintList(ColorStateList.valueOf(m.chip));
      line.setOnClickListener(v -> sw.performClick());
      sw.setOnClickListener(
          v -> {
            boolean next = sw.isChecked();
            activeMask[0] = next ? (activeMask[0] | bit) : (activeMask[0] & ~bit);
            sw.setThumbTintList(ColorStateList.valueOf(next ? m.accent : m.sub));
            ic.setColorFilter(next ? m.accent : m.sub);
            m.prefs.edit().putInt(maskKey, activeMask[0]).apply();
            syncLive(ui);
          });
    }
  }
}
