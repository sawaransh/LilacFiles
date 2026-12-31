package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.view.*;
import android.widget.*;
import java.io.File;

final class QuickAccess {
  static final String[] labels = {
    "Import",
    "Downloads",
    "Documents",
    "Camera",
    "Pictures",
    "Music",
    "Videos",
    "Recent files",
    "Starred",
    "Bin"
  };
  static final String[] paths = {
    null, "Download", "Documents", "DCIM/Camera", "Pictures", "Music", "Movies"
  };
  static final int[] icons = {
    ic_upload_file,
    ic_download,
    ic_description_fill,
    ic_photo,
    ic_image_fill,
    ic_music_note_fill,
    ic_movie_fill,
    ic_history,
    ic_star,
    ic_delete
  };

  static int icon(Main m, int id) {
    return id > 0 && id < paths.length ? Shortcut.quick(m, id).icon() : icons[id];
  }

  static int iconKey(Main m) {
    int hash = 1;
    for (int i = 1; i < paths.length; i++) hash = 31 * hash + icon(m, i);
    return hash;
  }

  static int mask(Main m) {
    return m.prefs.getInt("quickAccessMask", 3);
  }

  static void open(Main m, int i) {
    if (i == 0) m.pick(m.root);
    else if (i < paths.length) {
      File dir = new File(m.root, paths[i]);
      if (dir.isDirectory()) m.openDir(dir);
      else m.toast(labels[i] + " folder is unavailable");
    } else if (i == 7) {
      m.category = -1;
      m.go(4);
    } else m.go(i == 8 ? 2 : 3);
  }

  static void tiles(
      Main m, LinearLayout box, String key, String[] labels, int[] icons, int defaults) {
    boolean customize = key != null;
    int enabled = customize ? m.prefs.getInt(key, defaults) : mask(m), count = 0;
    if (!customize) {
      if (enabled == 0) return;
      m.add(box, m.label("Quick access", 17, m.fg, true));
      m.gap(box, 10);
    }
    LinearLayout row = null;
    java.util.List<Integer> order = SidebarLayout.QUICK_MASK.equals(key)
        ? new SidebarLayout(m).quickOrder()
        : SidebarLayout.CAT_MASK.equals(key) ? new SidebarLayout(m).categoryOrder() : null;
    for (int i = 0; i < labels.length; i++) {
      final int id = order == null ? i : order.get(i), bit = 1 << id;
      boolean on = (enabled & bit) != 0;
      if (!on && !customize) continue;
      if (count++ % 2 == 0) {
        if (count > 1) m.gap(box, 8);
        row = m.add(box, m.row());
      } else m.gap(row, 8);
      LinearLayout tile = m.put(row, m.row(), 0, customize ? 72 : 52, 1);
      m.pad(tile, customize ? 10 : 12, 0);
      boolean folder =
          (!customize || "quickAccessMask".equals(key) || SidebarLayout.QUICK_MASK.equals(key))
              && id > 0
              && id < paths.length;
      ImageView glyph = m.put(tile, m.icon(folder ? icon(m, id) : icons[id], m.accent), 21, 21, 0);
      if (folder) {
        tile.setOnLongClickListener(v -> {
          Shortcut.quick(m, id).editIcon(() -> {
            glyph.setImageResource(icon(m, id));
            Motion.fade(glyph);
            if (customize) {
              m.settingsUi.refreshOnClose = true;
              m.side.bind();
              if (m.settingsUi.panel != null) m.settingsUi.panel.bind();
            } else {
              // The visible tile now differs from the cached Home layout.
              m.homeOptions = 0;
              m.side.bind();
            }
          });
          return true;
        });
        tile.setTooltipText("Hold to change icon");
      }
      m.gap(tile, 7);
      TextView title = m.put(tile, m.one(labels[i], 14, m.fg, true), 0, 44, 1);
      title.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, 2);
      if (customize) {
        ImageView check = m.put(tile, m.icon(ic_check_circle_fill, m.accent), 18, 18, 0);
        check.setAlpha(on ? 1f : 0f);
        String shown = order == null ? "Shown on Home" : "Shown in sidebar";
        String hidden = order == null ? "Hidden from Home" : "Hidden from sidebar";
        tile.setStateDescription(on ? shown : hidden);
        m.touch(
            tile,
            on ? m.chip : m.panel,
            20,
            () -> {
              int next = m.prefs.getInt(key, defaults) ^ bit;
              boolean selected = (next & bit) != 0;
              m.prefs.edit().putInt(key, next).apply();
              m.settingsUi.refreshOnClose = true;
              m.side.bind();
              if (m.settingsUi.panel != null) m.settingsUi.panel.bind();
              tile.setStateDescription(selected ? shown : hidden);
              android.graphics.drawable.RippleDrawable ripple =
                  (android.graphics.drawable.RippleDrawable) tile.getBackground();
              ((android.graphics.drawable.GradientDrawable) ripple.getDrawable(0))
                  .setColor(selected ? m.chip : m.panel);
              check.animate().cancel();
              if (Motion.enabled())
                check.animate().alpha(selected ? 1f : 0f).setDuration(155).start();
              else check.setAlpha(selected ? 1f : 0f);
            });
      } else m.touch(tile, m.raised, 26, () -> open(m, id));
      Motion.press(tile, .96f);
    }
  }
}
