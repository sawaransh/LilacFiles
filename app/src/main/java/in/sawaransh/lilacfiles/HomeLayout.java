package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;

final class HomeLayout {
  static final int STORAGE = 0,
      TOOLS = 1,
      CONNECTED = 2,
      CATEGORIES = 3,
      QUICK = 4,
      RECENT = 5,
      STARS = 6;
  static final String[] names = {
    "Internal storage",
    "Storage tools",
    "Connected folders",
    "Categories",
    "Quick access",
    "Recent files",
    "Starred"
  };
  static final String[] actions = {"Clean up", "Storage"};
  static final int[] actionIcons = {ic_storage, ic_hard_drive};
  static final String ORDER = "homeOrder",
      VISIBLE = "homeVisible",
      TILES = "homeCategories",
      ACTIONS = "homeTools",
      LIMIT = "homeRecentLimit";
  final Main m;
  final List<Integer> order = new ArrayList<>();
  int visible, tools, categories, limit;

  HomeLayout(Main m) {
    this.m = m;
    for (String item : m.prefs.getString(ORDER, "").split(",")) {
      if (item.matches("[0-6]")) {
        int id = Integer.parseInt(item);
        if (!order.contains(id)) order.add(id);
      }
    }
    for (int i = 0; i < names.length; i++) if (!order.contains(i)) order.add(i);
    visible = m.prefs.getInt(VISIBLE, 63);
    tools = m.prefs.getInt(ACTIONS, 3);
    categories = m.prefs.getInt(TILES, 63);
    limit = Math.max(1, Math.min(6, m.prefs.getInt(LIMIT, 6)));
  }

  boolean shows(int id) {
    return (visible & (1 << id)) != 0;
  }

  int key() {
    return Objects.hash(order, visible, tools, categories, limit, QuickAccess.mask(m), QuickAccess.iconKey(m));
  }

  void mount(LinearLayout body, LinearLayout[] sections) {
    int count = 0;
    for (int id : order) {
      LinearLayout part = sections[id];
      if (!shows(id) || part.getChildCount() == 0) continue;
      if (count++ > 0) m.gap(body, 12);
      m.add(body, part);
    }
    if (count == 0) {
      m.gap(body, 18);
      m.add(
          body,
          m.pill(
              ic_tune,
              "Edit Home layout",
              m.chip,
              m.onChip,
              () -> {
                m.settings();
                m.settingsUi.show(14);
              }));
    }
  }

  void storageTools(LinearLayout box) {
    if ((tools & 3) == 0) return;
    LinearLayout row = m.add(box, m.row());
    if ((tools & 1) != 0)
      m.put(
          row,
          m.pill(ic_storage, m.getString(R.string.clean_up), m.panel, m.fg, m.tools::insights),
          0,
          WRAP,
          1);
    if ((tools & 3) == 3) m.gap(row, 8);
    if ((tools & 2) != 0)
      m.put(
          row,
          m.pill(
              ic_hard_drive, m.getString(R.string.storage), m.panel, m.fg, m.providers::locations),
          0,
          WRAP,
          1);
  }

  void starred(LinearLayout box) {
    if (!shows(STARS)) return;
    LinearLayout header = m.add(box, m.row());
    m.pad(header, 4, 2);
    m.put(header, m.label(m.getString(R.string.starred), 17, m.fg, true), 0, WRAP, 1);
    List<String> paths = m.orderedStars();
    if (paths.size() > 1)
      m.button(header, ic_swap_vert, "Reorder starred", this::reorderSheet);
    m.button(header, ic_arrow_forward, "All starred files", () -> m.go(2));
    if (paths.isEmpty()) {
      m.hint(box, "Star a file or folder to see it here.");
      return;
    }
    int maxShown = Math.max(4, Math.min(8, m.prefs.getInt("homeStarLimit", 4)));
    for (int i = 0; i < Math.min(paths.size(), maxShown); i++) {
      File f = new File(paths.get(i));
      LinearLayout line = m.add(box, m.row());
      m.pad(line, 14, 0);
      Shortcut bookmark = Shortcut.bookmark(m, f);
      m.put(
          line,
          m.icon(bookmark.choice() == 0 ? ic_star_fill : bookmark.icon(), m.accent),
          21,
          21,
          0);
      m.gap(line, 12);
      m.put(line, m.one(bookmark.name(), 15, m.fg, true), 0, 52, 1);
      line.setOnLongClickListener(
          v -> {
            if (!m.valid(f) || !f.isDirectory()) return false;
            bookmark.edit(false);
            return true;
          });
      m.touch(
          line,
          m.panel,
          18,
          () -> {
            if (!m.valid(f) || !f.exists()) {
              m.toast("Item unavailable");
              return;
            }
            if (f.isDirectory()) m.openDir(f);
            else m.open(f);
          });
      m.gap(box, 4);
    }
  }

  void reorderSheet() {
    LinearLayout b = m.sheet("Order starred items");
    m.hint(b, "Tap arrows to arrange the order shown on Home and in Starred.");
    LinearLayout list = m.add(b, m.col());
    Runnable renderList =
        new Runnable() {
          public void run() {
            list.removeAllViews();
            List<String> paths = m.orderedStars();
            for (int i = 0; i < paths.size(); i++) {
              int idx = i;
              File f = new File(paths.get(i));
              Shortcut bm = Shortcut.bookmark(m, f);
              LinearLayout row = m.add(list, m.row());
              row.setBackground(m.shape(m.raised, 18));
              m.pad(row, 14, 6);
              m.put(row, m.icon(bm.choice() == 0 ? ic_star_fill : bm.icon(), m.accent), 20, 20, 0);
              m.gap(row, 12);
              m.put(row, m.one(bm.name(), 15, m.fg, true), 0, 44, 1);
              if (idx > 0)
                m.button(
                    row,
                    ic_arrow_upward,
                    "Move up",
                    () -> {
                      Collections.swap(paths, idx, idx - 1);
                      m.saveStarOrder(paths);
                      run();
                    });
              if (idx + 1 < paths.size())
                m.button(
                    row,
                    ic_arrow_downward,
                    "Move down",
                    () -> {
                      Collections.swap(paths, idx, idx + 1);
                      m.saveStarOrder(paths);
                      run();
                    });
              m.gap(list, 5);
            }
          }
        };
    renderList.run();
  }

  void save() {
    m.prefs.edit().putString(ORDER, TextUtils.join(",", order)).putInt(VISIBLE, visible).apply();
    m.settingsUi.refreshOnClose = true;
  }

  void editor(Preferences ui) {
    m.hint(
        ui.box,
        "Drag to reorder. Tap the eye to show or hide a section, or tap a preview to edit it.");
    LinearLayout list = m.add(ui.box, m.col());
    for (int id : order) {
      boolean on = shows(id);
      LinearLayout card = m.put(list, m.row(), MATCH, 82, 0);
      ((LinearLayout.LayoutParams) card.getLayoutParams()).bottomMargin = m.dp(7);
      card.setBackground(m.shape(m.panel, 22));
      ImageView handle = m.put(card, m.icon(ic_drag_indicator, m.sub), 44, 64, 0);
      m.pad(handle, 10, 18);
      handle.setContentDescription("Reorder " + names[id]);
      handle.setOnTouchListener(
          new ReorderDrag(
              ui,
              list,
              order,
              card,
              id,
              () -> {
                save();
                ui.show(14);
              }));
      handle.setOnClickListener(
          v -> {
            int i = order.indexOf(id);
            order.remove(i);
            order.add(i == 0 ? order.size() : i - 1, id);
            save();
            ui.show(14);
          });
      LinearLayout content = m.put(card, m.col(), 0, WRAP, 1);
      content.setContentDescription(names[id]);
      boolean editable = id == TOOLS || id == QUICK || id == CATEGORIES || id == RECENT;
      LinearLayout title = m.add(content, m.row());
      m.put(title, m.one(names[id], 15, m.fg, true), 0, 24, 1);
      if (editable) m.put(title, m.icon(ic_chevron_right, m.sub), 18, 18, 0);
      m.gap(content, 4);
      preview(content, id);
      content.setAlpha(on ? 1f : .5f);
      ImageView eye =
          m.button(
              card, on ? ic_visibility : ic_visibility_off, names[id] + " visibility", () -> {});
      eye.setColorFilter(on ? m.accent : m.sub);
      eye.setStateDescription(on ? "Visible" : "Hidden");
      eye.setOnClickListener(
          v -> {
            visible ^= 1 << id;
            save();
            boolean active = shows(id);
            eye.setImageResource(active ? ic_visibility : ic_visibility_off);
            eye.setColorFilter(active ? m.accent : m.sub);
            eye.setStateDescription(active ? "Visible" : "Hidden");
            content
                .animate()
                .alpha(active ? 1 : .5f)
                .setDuration(Motion.enabled() ? 160 : 0)
                .start();
          });
      m.touch(
          content,
          0,
          12,
          () -> {
            if (editable) ui.show(id == QUICK ? 15 : id == CATEGORIES ? 16 : id == TOOLS ? 17 : 18);
            else eye.performClick();
          });
    }
    if (m.stars().size() > 1) {
      ui.item(ic_swap_vert, "Order starred items", 3, this::reorderSheet);
    }
    ui.item(
        ic_reset_settings,
        "Restore default layout",
        3,
        () -> {
          android.content.SharedPreferences.Editor reset = m.prefs.edit();
          for (int i = 1; i < QuickAccess.paths.length; i++) Shortcut.quick(m, i).clear(reset);
          reset.remove(ORDER)
              .remove(VISIBLE)
              .remove(TILES)
              .remove(ACTIONS)
              .remove(LIMIT)
              .remove("quickAccessMask")
              .apply();
          ui.refreshOnClose = true;
          ui.show(14);
        });
  }

  void preview(LinearLayout parent, int id) {
    if (id == STORAGE) {
      ProgressBar bar =
          m.put(
              parent,
              new ProgressBar(m, null, android.R.attr.progressBarStyleHorizontal),
              MATCH,
              20,
              0);
      long total = m.root.getTotalSpace();
      bar.setProgress(
          total == 0 ? 0 : Math.round(100 * (1 - m.root.getUsableSpace() / (float) total)));
      bar.setProgressTintList(android.content.res.ColorStateList.valueOf(m.accent));
      return;
    }
    if (id == CONNECTED || id == STARS || id == RECENT) {
      String summary =
          id == CONNECTED
              ? "Pinned cloud folders"
              : id == STARS
                  ? "Up to 4 favourites"
                  : limit + " latest " + (limit == 1 ? "file" : "files");
      LinearLayout row = m.add(parent, m.row());
      m.put(
          row,
          m.icon(
              id == CONNECTED ? ic_folder_shared : id == STARS ? ic_star_fill : ic_schedule,
              m.accent),
          16,
          16,
          0);
      m.gap(row, 6);
      m.put(row, m.one(summary, 13, m.sub, false), 0, 23, 1);
      return;
    }
    int[] icons = id == TOOLS ? actionIcons : id == QUICK ? QuickAccess.icons : m.symbols;
    int mask = id == TOOLS ? tools : id == QUICK ? QuickAccess.mask(m) : categories;
    LinearLayout strip = m.add(parent, m.row());
    int count = 0;
    for (int i = 0; i < icons.length; i++)
      if ((mask & (1 << i)) != 0) {
        if (count++ >= 5) break;
        ImageView tile =
            m.put(strip, m.icon(id == QUICK ? QuickAccess.icon(m, i) : icons[i], id == CATEGORIES ? m.tints[i] : m.onChip), 27, 25, 0);
        tile.setBackground(m.shape(id == CATEGORIES ? m.pastels[i] : m.chip, 9));
        m.pad(tile, 5, 4);
        m.gap(strip, 4);
      }
    if (mask == 0) m.add(strip, m.one("Choose items", 13, m.sub, false));
    else if (Integer.bitCount(mask) > 5)
      m.put(strip, m.one("+" + (Integer.bitCount(mask) - 5), 12, m.sub, true), 0, 24, 1);
  }

  void choices(Preferences ui, int page) {
    int id = page == 15 ? QUICK : page == 16 ? CATEGORIES : page == 17 ? TOOLS : RECENT;
    if (!shows(id)) {
      ui.item(
          ic_visibility_off,
          "Hidden · Show on Home",
          3,
          () -> {
            visible |= 1 << id;
            save();
            ui.show(page);
          });
    }
    if (id == RECENT) {
      boolean smart = m.history.isSmartDefault();
      ui.group("Recent files source");
      ui.item(
          smart ? ic_check_circle_fill : ic_radio_button_unchecked,
          "Smart recent · Downloads, screenshots & received media",
          1,
          () -> {
            m.history.setSmartDefault(true);
            m.recentOpenedTab = false;
            ui.refreshOnClose = true;
            ui.show(page);
          });
      ui.item(
          !smart ? ic_check_circle_fill : ic_radio_button_unchecked,
          "Opened in Lilac · Only files opened in this app",
          2,
          () -> {
            m.history.setSmartDefault(false);
            m.recentOpenedTab = true;
            ui.refreshOnClose = true;
            ui.show(page);
          });
      ui.group("Number of recent files");
      for (int i = 1; i <= 6; i++) {
        int n = i;
        ui.item(
            i == limit ? ic_check_circle_fill : ic_radio_button_unchecked,
            i + (i == 1 ? " file" : " files"),
            i == 1 ? 1 : i == 6 ? 2 : 0,
            () -> {
              m.prefs.edit().putInt(LIMIT, n).apply();
              ui.refreshOnClose = true;
              ui.show(page);
            });
      }
      List<String> excluded = m.history.excludedFolders();
      if (!excluded.isEmpty()) {
        ui.group("Hidden from Recent");
        m.hint(ui.box, "Tap a folder to show its files in Smart recent again.");
        int total = excluded.size() + (excluded.size() > 1 ? 1 : 0);
        for (int i = 0; i < excluded.size(); i++) {
          String path = excluded.get(i);
          File folder = new File(path);
          int pos = total == 1 ? 3 : i == 0 ? 1 : i == total - 1 ? 2 : 0;
          ui.item(
              ic_visibility,
              m.title(folder),
              pos,
              () -> {
                m.history.unexcludeFolder(path);
                ui.refreshOnClose = true;
                ui.show(page);
              });
        }
        if (excluded.size() > 1) {
          ui.item(
              ic_refresh,
              "Restore all hidden folders",
              2,
              () -> {
                m.history.clearExcluded();
                ui.refreshOnClose = true;
                ui.show(page);
              });
        }
      }
      return;
    }
    m.hint(ui.box, id == QUICK
        ? "Tap to show or hide a tile. Hold a folder to change its icon."
        : "Tap a tile to include or remove it. Highlighted tiles appear in this order.");
    QuickAccess.tiles(
        m,
        m.add(ui.box, m.col()),
        id == QUICK ? "quickAccessMask" : id == CATEGORIES ? TILES : ACTIONS,
        id == QUICK ? QuickAccess.labels : id == CATEGORIES ? Arrays.copyOf(m.kinds, 6) : actions,
        id == QUICK ? QuickAccess.icons : id == CATEGORIES ? m.symbols : actionIcons,
        id == CATEGORIES ? 63 : 3);
  }
}
