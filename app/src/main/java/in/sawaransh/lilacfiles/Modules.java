package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.widget.*;
import java.util.*;

/**
 * Registry of optional, modular features managed under Settings → Advanced.
 * Zero-dependency modules activate immediately; heavy external-library modules
 * (SFTP, SMB, NTFS) are listed honestly as companion add-on slots.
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
    final String id, title, summary, sizeLabel;
    final int icon;
    final boolean ready;

    Module(String id, String title, String summary, String sizeLabel, int icon, boolean ready) {
      this.id = id;
      this.title = title;
      this.summary = summary;
      this.sizeLabel = sizeLabel;
      this.icon = icon;
      this.ready = ready;
    }
  }

  static final List<Module> ALL =
      Arrays.asList(
          new Module(
              CONNECT,
              "Lilac Connect",
              "HTTP browser sharing, QR transfers, FTP server, FTP & WebDAV clients, Quick Settings tiles, and local device discovery.",
              "Built-in · ~35 KB",
              ic_wifi,
              true),
          new Module(
              ARCHIVES,
              "Extended Archives",
              "Browse, extract, and create TAR, TGZ, and TAR.GZ archives with GNU LongLink support.",
              "Built-in · ~10 KB",
              ic_folder_zip,
              true),
          new Module(
              COMPARE,
              "Folder Comparison",
              "Compare two folders by size and SHA-256, sync missing files, and view text diffs.",
              "Built-in · ~10 KB",
              ic_compare_arrows,
              true),
          new Module(
              SEARCH,
              "Smart Search",
              "Custom date ranges, magic-byte file type detection, and document content search.",
              "Built-in · ~15 KB",
              ic_search,
              true),
          new Module(
              PDF,
              "PDF Toolbox",
              "Merge, split, reorder, images to PDF, PDF to images, watermarks, and signatures.",
              "Built-in · ~20 KB",
              ic_article_fill,
              true),
          new Module(
              MEDIA,
              "Media Studio",
              "Sleep timer, audio equalizer, and image format conversion, rotation, flip, and resize.",
              "Built-in · ~15 KB",
              ic_image_fill,
              true),
          new Module(
              APPS,
              "App Manager",
              "Explore installed applications, inspect permissions, and extract APKs (including splits).",
              "Built-in · ~10 KB",
              ic_android,
              true));

  static boolean installed(Main m, String id) {
    return m.prefs.getBoolean(
        "mod_" + id,
        id.equals(CONNECT)
            || id.equals(ARCHIVES)
            || id.equals(COMPARE)
            || id.equals(SEARCH)
            || id.equals(PDF)
            || id.equals(MEDIA)
            || id.equals(APPS));
  }

  static void setInstalled(Main m, String id, boolean enable) {
    m.prefs.edit().putBoolean("mod_" + id, enable).apply();
    if (!enable && CONNECT.equals(id) && ShareService.anyRunning()) {
      ShareService.stopAll(m);
    }
  }

  static void settings(Preferences p) {
    Main m = p.m;
    p.group("Optional modules");
    m.hint(
        p.box,
        "Install only the capabilities you need so Lilac Files stays fast and lightweight."
            + " Built-in modules work offline with zero extra libraries.");
    for (int i = 0; i < ALL.size(); i++) {
      Module mod = ALL.get(i);
      boolean on = mod.ready && installed(m, mod.id);
      LinearLayout card = m.add(p.box, m.col());
      float t = m.dp(i == 0 ? 24 : 8);
      float b = m.dp(i == ALL.size() - 1 ? 24 : 8);
      android.graphics.drawable.GradientDrawable bg =
          m.shape(m.blend(m.bg, m.fg, m.dark ? .105f : .067f), 0);
      bg.setCornerRadii(new float[] {t, t, t, t, b, b, b, b});
      card.setBackground(bg);
      m.pad(card, 16, 14);
      LinearLayout head = m.add(card, m.row());
      m.put(head, m.icon(mod.icon, on ? m.accent : m.sub), 24, 24, 0);
      m.gap(head, 12);
      LinearLayout text = m.put(head, m.col(), 0, Main.WRAP, 1);
      m.add(text, m.one(mod.title, 16, m.fg, true));
      m.add(
          text,
          m.label(
              (mod.ready ? (on ? "Installed" : "Not installed") : "Planned")
                  + "  ·  "
                  + mod.sizeLabel,
              12,
              on ? m.accent : m.sub,
              false));
      if (mod.ready) {
        m.put(
            head,
            m.pill(
                0,
                on ? "Uninstall" : "Install",
                on ? m.chip : m.accent,
                on ? m.onChip : m.onAccent,
                () -> {
                  setInstalled(m, mod.id, !on);
                  m.toast(on ? "Removed " + mod.title : "Installed " + mod.title);
                  p.show(24);
                }),
            Main.WRAP,
            Main.WRAP,
            0);
      }
      m.gap(card, 6);
      m.add(card, m.label(mod.summary, 13, m.sub, false));
      if (on && SEARCH.equals(mod.id)) {
        m.gap(card, 6);
        m.add(
            card,
            m.pill(
                ic_search,
                "Open Smart Search",
                m.chip,
                m.onChip,
                () -> new SmartSearch(m).open(m.page == 1 ? m.dir : m.root)));
      }
      if (on && COMPARE.equals(mod.id)) {
        m.gap(card, 8);
        m.add(
            card,
            m.pill(
                ic_compare_arrows,
                "Compare folders",
                m.chip,
                m.onChip,
                () -> FolderCompare.open(m, m.page == 1 ? m.dir : m.root)));
      }
      if (on && APPS.equals(mod.id)) {
        m.gap(card, 8);
        m.add(
            card,
            m.pill(
                ic_android,
                "Open App Manager",
                m.chip,
                m.onChip,
                () -> new AppManager(m).open(false)));
      }
      if (on && CONNECT.equals(mod.id)) {
        m.gap(card, 6);
        LinearLayout actions = m.add(card, m.row());
        m.put(
            actions,
            m.pill(
                ic_wifi,
                "Wireless sharing",
                m.chip,
                m.onChip,
                () -> new WifiShare(m).open(m.page == 1 ? m.dir : m.root)),
            Main.WRAP,
            Main.WRAP,
            0);
        m.gap(actions, 8);
        m.put(
            actions,
            m.pill(
                ic_cloud,
                "Remote servers",
                m.chip,
                m.onChip,
                () -> new RemoteBrowser(m).open()),
            Main.WRAP,
            Main.WRAP,
            0);
      }
      m.gap(p.box, 4);
    }

    p.group("External add-on protocols");
    m.hint(
        p.box,
        "SFTP (SSH), SMB / Windows network drives, and NTFS USB support require heavy third-party"
            + " or native libraries. Keeping them out of the core APK preserves Lilac's ~550 KB"
            + " footprint and F-Droid compatibility until packaged as optional companion plugins.");
  }
}
