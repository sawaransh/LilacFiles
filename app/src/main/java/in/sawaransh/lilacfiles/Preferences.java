package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.*;

final class Preferences {
  final Main m;
  LinearLayout box;
  ScrollView sc;
  Dialog owner;
  int screen;

  Preferences(Main m) {
    this.m = m;
  }

  private String appTitle() {
    try {
      return "Lilac Files " + m.getPackageManager().getPackageInfo(m.getPackageName(), 0).versionName;
    } catch (android.content.pm.PackageManager.NameNotFoundException e) {
      return "Lilac Files";
    }
  }

  void open() {
    box = m.sheet("Settings");
    owner = m.dialog;
    sc = (ScrollView) box.getParent();
    owner.setOnDismissListener(
        d -> {
          if (m.dialog == d) m.dialog = null;
          if (owner == d) {
            box = null;
            sc = null;
            owner = null;
          }
        });
    show(0);
  }

  void group(String title) {
    m.gap(box, 16);
    TextView text = m.add(box, m.label(title, 16, m.accent, true));
    m.pad(text, 10, 5);
    m.gap(box, 7);
  }

  void item(int symbol, String name, int position, Runnable run) {
    LinearLayout row = m.put(box, m.row(), MATCH, 54, 0);
    m.pad(row, 15, 0);
    m.put(row, m.icon(symbol, m.fg), 22, 22, 0);
    m.gap(row, 13);
    m.put(row, m.one(name, 15, m.fg, false), 0, WRAP, 1);
    float t = m.dp((position & 1) > 0 ? 27 : 8), b = m.dp((position & 2) > 0 ? 27 : 8);
    GradientDrawable bg = m.shape(m.blend(m.bg, m.fg, m.dark ? .105f : .067f), 0);
    bg.setCornerRadii(new float[] {t, t, t, t, b, b, b, b});
    row.setBackground(
        new RippleDrawable(android.content.res.ColorStateList.valueOf(0x307e79bd), bg, null));
    row.setOnClickListener(v -> run.run());
    m.gap(box, 4);
  }

  void link(int icon, String label, int pos, int page) {
    item(icon, label, pos, () -> show(page));
  }

  void done(Runnable r) {
    m.close();
    r.run();
  }

  void show(int page) {
    screen = page;
    box.removeViews(1, box.getChildCount() - 1);
    GradientDrawable bg = m.shape(m.bg, 0);
    float r = m.dp(30);
    bg.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
    sc.setBackground(bg);
    if (page == 0) {
      LinearLayout brand = m.add(box, m.col());
      brand.setGravity(Gravity.CENTER);
      m.gap(brand, 7);
      ImageView badge = m.put(brand, m.icon(ic_folder_fill, m.onChip), 72, 72, 0);
      badge.setBackground(m.shape(m.chip, 36));
      m.pad(badge, 17, 17);
      m.gap(brand, 14);
      m.put(brand, m.label("Lilac Files", 21, m.fg, true), WRAP, WRAP, 0);
      group("Management");
      item(ic_lock_fill, "Secure Folder", 3, () -> done(() -> m.go(6)));
      group("Data & Backup");
      link(ic_folder_data, "Data & Backup", 3, 1);
      group("Settings");
      link(ic_settings, "General", 1, 2);
      link(ic_fingerprint, "Privacy & Security", 0, 3);
      link(ic_palette, "Look & Feel", 0, 4);
      link(ic_swipe, "Navigation bars", 0, 5);
      item(ic_tune, "Behaviour", 0, m.navx::preferences);
      link(ic_storage, "Memory & Storage", 2, 6);
      group("About & Updates");
      link(ic_info, "About", 3, 7);
    } else {
      LinearLayout h = m.add(box, m.row());
      m.button(h, ic_arrow_back, "Settings", () -> show(page >= 8 ? 5 : 0));
      m.put(
          h,
          m.one(
              new String[] {
                    "",
                    "Data & Backup",
                    "General",
                    "Privacy & Security",
                    "Look & Feel",
                    "Navigation bars",
                    "Memory & Storage",
                    "About",
                    "Main navigation",
                    "Browse tools"
                  }
                  [page],
              20,
              m.fg,
              true),
          0,
          WRAP,
          1);
      m.button(h, ic_close, "Close", owner::cancel);
      m.gap(box, 12);
      switch (page) {
        case 1:
          item(ic_upload_file, "Import to Workspace", 1, () -> done(() -> m.pick(m.vault)));
          item(ic_cloud, "Other storage & cloud", 2, m.providers::locations);
          m.hint(
              box,
              "To back up a file, choose Save a copy to… from its menu. Export important files"
                  + " before uninstalling Lilac.");
          break;
        case 2:
          m.navx.toggle(box, "start", "Start in last folder", false);
          m.navx.toggle(box, "extension", "Show file extensions", true);
          m.navx.toggle(box, "fullName", "Wrap long names", false);
          m.navx.toggle(box, "haptic", "Vibrate on selection", true);
          break;
        case 3:
          item(ic_lock_fill, "Secure Folder", 1, () -> done(() -> m.go(6)));
          item(
              ic_visibility,
              "Hidden files · " + (m.hidden ? "On" : "Off"),
              2,
              () -> {
                m.navx.hidden();
                show(3);
              });
          m.hint(
              box,
              "Secure stores separate copies in app-private storage and locks when you leave."
                  + " Originals remain where they are.");
          break;
        case 4:
          group("Theme");
          String[] modes = {"System", "Light", "Dark"};
          for (int i = 0; i < 3; i++) {
            int n = i;
            item(
                m.prefs.getInt("mode", 0) == i ? ic_check_circle_fill : ic_radio_button_unchecked,
                modes[i],
                i == 0 ? 1 : i == 2 ? 2 : 0,
                () -> {
                  m.prefs.edit().putInt("mode", n).apply();
                  recolor();
                });
          }
          group("Colours");
          boolean dyn = m.navx.pref("dyn", true);
          item(
              ic_palette,
              "Phone colours · " + (dyn ? "On" : "Off"),
              3,
              () -> {
                m.prefs.edit().putBoolean("dyn", !dyn).apply();
                recolor();
              });
          m.navx.toggle(box, "wideMedia", "Black media background", true);
          break;
        case 5:
          link(ic_home, "Main navigation", 1, 8);
          link(ic_folder_open, "Browse tools", 2, 9);
          flag("dockLabels", "Show labels");
          flag("dockSwipe", "Slide between sections");
          break;
        case 6:
          item(
              ic_folder_open,
              m.root.equals(m.vault) ? "Workspace · Active" : "Switch to Workspace",
              1,
              () -> done(() -> m.switchRoot(m.vault)));
          item(
              ic_storage,
              !m.all
                  ? "Connect phone storage"
                  : m.root.equals(m.phone) ? "Phone storage · Active" : "Switch to phone storage",
              0,
              () ->
                  done(
                      () -> {
                        if (m.all) m.switchRoot(m.phone);
                        else m.accessInfo();
                      }));
          item(ic_tune, "Manage storage permission", 2, () -> done(m::permission));
          group("Thumbnails");
          item(
              ic_delete,
              "Clear memory cache · " + m.size(m.cache.size()),
              3,
              () -> {
                m.cache.evictAll();
                show(6);
              });
          m.navx.toggle(box, "thumb", "Show thumbnails", true);
          break;
        case 7:
          m.hint(
              box,
              appTitle() + "\n"
                  + "Offline file manager for Android\n\n"
                  + "Material Symbols Rounded · Apache 2.0");
          break;
        default:
          configure(page == 9);
      }
    }
    sc.scrollTo(0, 0);
  }

  void flag(String key, String name) {
    boolean value = m.navx.pref(key, true);
    item(
        value ? ic_check_circle_fill : ic_radio_button_unchecked,
        name,
        3,
        () -> {
          m.prefs.edit().putBoolean(key, !value).apply();
          m.updateFooter(false);
          show(5);
        });
  }

  void configure(boolean tools) {
    int[] ids = Dock.order(m, tools);
    String key = tools ? "tool" : "dest";
    m.hint(
        box,
        tools
            ? "Choose a tool for each slot. New stays in the centre."
            : "Tap a section to move it one position earlier.");
    for (int i = 0; i < 5; i++) {
      int pos = i;
      item(
          Dock.icons[ids[i]],
          (i + 1) + "   " + Dock.labels[ids[i]],
          i == 0 ? 1 : i == 4 ? 2 : 0,
          () -> {
            if (!tools) {
              int to = (pos + 4) % 5;
              m.prefs.edit().putInt(key + pos, ids[to]).putInt(key + to, ids[pos]).apply();
              changed(false);
            } else if (pos == 2) m.toast("New stays in the centre");
            else {
              box.removeViews(2, box.getChildCount() - 2);
              group("Choose tool " + (pos + 1));
              for (int j : new int[] {0, 5, 7, 8, 9, 10, 11, 12}) {
                item(
                    Dock.icons[j],
                    Dock.labels[j],
                    3,
                    () -> {
                      SharedPreferences.Editor edit = m.prefs.edit();
                      for (int k = 0; k < 5; k++) if (ids[k] == j) edit.putInt(key + k, ids[pos]);
                      edit.putInt(key + pos, j).apply();
                      changed(true);
                    });
              }
            }
          });
    }
    item(
        ic_reset_settings,
        "Reset to default",
        3,
        () -> {
          SharedPreferences.Editor edit = m.prefs.edit();
          for (int i = 0; i < 5; i++) edit.remove(key + i);
          edit.apply();
          changed(tools);
        });
  }

  void changed(boolean tools) {
    m.updateFooter(false);
    show(tools ? 9 : 8);
  }

  int[] palette() {
    return new int[] {
      m.bg, m.panel, m.raised, m.fg, m.sub, m.accent, m.chip, m.onChip, m.onAccent, m.line
    };
  }

  void recolor() {
    int[] old = palette(), past = m.pastels, tints = m.tints;
    m.colors();
    m.systemBars(owner.getWindow());
    Map<Integer, Integer> colors = new HashMap<>();
    int[] now = palette();
    for (int i = 0; i < old.length; i++) colors.put(old[i], now[i]);
    for (int i = 0; i < past.length; i++) {
      colors.put(past[i], m.pastels[i]);
      colors.put(tints[i], m.tints[i]);
    }
    colors.put(old[1], m.panel);
    tint(m.frame, colors);
    m.frame.setBackgroundColor(m.bg);
    m.updateFooter(false);
    show(4);
  }

  void tint(View v, Map<Integer, Integer> colors) {
    Drawable d = v.getBackground();
    if (d instanceof RippleDrawable) d = ((RippleDrawable) d).getDrawable(0);
    if (d instanceof GradientDrawable) {
      GradientDrawable g = (GradientDrawable) d;
      if (g.getColor() != null) {
        Integer next = colors.get(g.getColor().getDefaultColor());
        if (next != null) g.setColor(next);
      }
    }
    if (d instanceof ColorDrawable) {
      ColorDrawable g = (ColorDrawable) d;
      Integer next = colors.get(g.getColor());
      if (next != null) g.setColor(next);
    }
    if (v instanceof TextView) {
      TextView t = (TextView) v;
      Integer next = colors.get(t.getCurrentTextColor());
      if (next != null) t.setTextColor(next);
    }
    if (v instanceof ImageView) {
      ImageView image = (ImageView) v;
      ColorFilter f = image.getColorFilter();
      if (f instanceof PorterDuffColorFilter) {
        for (int old : colors.keySet())
          if (f.equals(new PorterDuffColorFilter(old, PorterDuff.Mode.SRC_ATOP))) {
            image.setColorFilter(colors.get(old));
            break;
          }
      }
    }
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) tint(g.getChildAt(i), colors);
    }
    v.invalidate();
  }
}
