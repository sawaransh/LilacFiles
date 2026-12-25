package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.widget.*;
import java.io.File;
import java.util.*;

/**
 * Clean, honest registry of optional built-in features under Settings → Advanced.
 * Users can toggle tools on or off to keep menus minimal, or open active workspaces directly.
 */
final class Modules {
  static final String CONNECT = "connect";
  static final String ARCHIVES = "archives";
  static final String COMPARE = "compare";
  static final String SEARCH = "search";
  static final String PDF = "pdf";
  static final String MEDIA = "media";
  static final String APPS = "apps";

  static final class Module {
    final String id, title, summary, openLabel;
    final int icon;

    Module(String id, String title, String summary, int icon, String openLabel) {
      this.id = id;
      this.title = title;
      this.summary = summary;
      this.icon = icon;
      this.openLabel = openLabel;
    }
  }

  static final List<Module> ALL =
      Arrays.asList(
          new Module(
              CONNECT,
              "Network & sharing",
              "Share folders to any browser with QR codes, run a local FTP server, or connect to remote FTP and WebDAV drives.",
              ic_wifi,
              "Open Network & sharing"),
          new Module(
              ARCHIVES,
              "Extended archives",
              "Create and extract TAR, TGZ, TAR.GZ, and password-protected AES-256 (.lzip) archives.",
              ic_folder_zip,
              null),
          new Module(
              COMPARE,
              "Folder comparison",
              "Compare two folders by size and SHA-256, copy missing files, and view text diffs.",
              ic_compare_arrows,
              "Open Compare folders"),
          new Module(
              SEARCH,
              "Content & date search",
              "Search words inside text, code, and Office documents, filter by custom dates, and check file headers in Details.",
              ic_find_in_page,
              "Open Content search"),
          new Module(
              PDF,
              "PDF Toolbox",
              "Convert images to PDF, export pages as PNG, merge, split, reorder, watermark, and sign PDFs.",
              ic_picture_as_pdf,
              null),
          new Module(
              MEDIA,
              "Media Studio",
              "Music sleep timer, audio equalizer, and image format conversion, rotation, flip, and resize.",
              ic_image_fill,
              null),
          new Module(
              APPS,
              "App Manager",
              "Browse installed apps with search and sorting, inspect permissions, and extract APK bundles.",
              ic_android,
              "Open App Manager"));

  static boolean installed(Main m, String id) {
    return m.prefs.getBoolean("mod_" + id, true);
  }

  static void setInstalled(Main m, String id, boolean enable) {
    m.prefs.edit().putBoolean("mod_" + id, enable).apply();
    if (!enable && CONNECT.equals(id) && ShareService.anyRunning()) {
      ShareService.stopAll(m);
    }
  }

  static void settings(Preferences p) {
    Main m = p.m;
    p.group("Built-in tools");
    m.hint(
        p.box,
        "Turn off tools you don’t use to keep menus and sidebars uncluttered. All tools run"
            + " offline on your device.");

    for (int i = 0; i < ALL.size(); i++) {
      Module mod = ALL.get(i);
      boolean on = installed(m, mod.id);
      LinearLayout card = m.add(p.box, m.col());
      float t = m.dp(i == 0 ? 24 : 8);
      float b = m.dp(i == ALL.size() - 1 ? 24 : 8);
      GradientDrawable bg = m.shape(m.blend(m.bg, m.fg, m.dark ? .105f : .067f), 0);
      bg.setCornerRadii(new float[] {t, t, t, t, b, b, b, b});
      card.setBackground(bg);
      m.pad(card, 16, 14);

      LinearLayout head = m.add(card, m.row());
      m.put(head, m.icon(mod.icon, on ? m.accent : m.sub), 23, 23, 0);
      m.gap(head, 12);
      m.put(head, m.one(mod.title, 16, m.fg, true), 0, WRAP, 1);

      Switch sw = m.put(head, new Switch(m), WRAP, WRAP, 0);
      sw.setChecked(on);
      sw.setThumbTintList(ColorStateList.valueOf(on ? m.accent : m.sub));
      sw.setTrackTintList(ColorStateList.valueOf(m.chip));
      sw.setOnCheckedChangeListener(
          (v, enabled) -> {
            setInstalled(m, mod.id, enabled);
            p.refreshOnClose = true;
            if (p.panel != null) p.panel.bind();
            m.side.bind();
            p.show(24);
          });

      m.gap(card, 6);
      m.add(card, m.label(mod.summary, 13, m.sub, false));

      if (on && mod.openLabel != null) {
        m.gap(card, 10);
        LinearLayout actRow = m.add(card, m.row());
        m.put(
            actRow,
            m.pill(
                ic_open_in_new,
                mod.openLabel,
                m.chip,
                m.onChip,
                () -> launchTool(m, mod.id)),
            WRAP,
            WRAP,
            0);
      }
      m.gap(p.box, 4);
    }

    p.group("Deletion");
    m.navx.toggle(
        p.box,
        "permanentDeleteDefault",
        "Default to permanent delete (skip Bin)",
        false);
    m.hint(
        p.box,
        "You can always switch between Move to bin and Delete permanently inside the delete"
            + " confirmation dialog.");
  }

  private static void launchTool(Main m, String id) {
    File folder = m.page == 1 ? m.dir : m.root;
    switch (id) {
      case CONNECT:
        new WifiShare(m).open(folder);
        break;
      case COMPARE:
        FolderCompare.open(m, folder);
        break;
      case SEARCH:
        new SmartSearch(m).open(folder);
        break;
      case APPS:
        new AppManager(m).open(false);
        break;
      default:
        break;
    }
  }
}
