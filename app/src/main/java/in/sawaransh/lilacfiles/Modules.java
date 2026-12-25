package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.widget.*;
import java.io.File;
import java.util.*;

/**
 * Registry of optional built-in features shared between the navigation-bar Toolbox
 * and Settings → Advanced, keeping both surfaces 100% in sync.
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
    final String id, title, shortDesc, summary, openLabel, footprint, audit;
    final int icon;

    Module(
        String id,
        String title,
        String shortDesc,
        String summary,
        int icon,
        String openLabel,
        String footprint,
        String audit) {
      this.id = id;
      this.title = title;
      this.shortDesc = shortDesc;
      this.summary = summary;
      this.icon = icon;
      this.openLabel = openLabel;
      this.footprint = footprint;
      this.audit = audit;
    }
  }

  static final List<Module> ALL =
      Arrays.asList(
          new Module(
              CONNECT,
              "Network & sharing",
              "Wi-Fi QR share, local FTP server, and FTP/WebDAV client",
              "Share folders to any browser with QR codes, run a local FTP server, or connect to remote FTP and WebDAV drives.",
              ic_wifi,
              "Open Network & sharing",
              "Built-in · LAN only",
              "Uses local network sockets only while a share or remote connection is open; stops automatically when disabled."),
          new Module(
              ARCHIVES,
              "Extended archives",
              "TAR, TGZ, TAR.GZ, and encrypted AES-256 (.lzip) archives",
              "Create and extract TAR, TGZ, TAR.GZ, and password-protected AES-256 (.lzip) archives.",
              ic_folder_zip,
              "Browse archives",
              "Built-in · Offline",
              "Runs 100% offline using Java NIO & AES-256-GCM; adds archive options to file menus."),
          new Module(
              COMPARE,
              "Folder comparison",
              "Compare two folders by size, SHA-256, and text diff",
              "Compare two folders by size and SHA-256, copy missing files, and view text diffs.",
              ic_compare_arrows,
              "Open Compare folders",
              "Built-in · Offline",
              "Reads local folders on demand; adds Compare folder to folder menus and Toolbox."),
          new Module(
              SEARCH,
              "Content & date search",
              "Search text inside documents, code, and custom date ranges",
              "Search words inside text, code, and Office documents, filter by custom dates, and check file headers in Details.",
              ic_find_in_page,
              "Open Content search",
              "Built-in · Offline",
              "Scans files on-device without persistent background indexing; adds inline Smart Search button."),
          new Module(
              PDF,
              "PDF Toolbox",
              "Merge, split, sign, watermark, and convert images/PDFs",
              "Convert images to PDF, export pages as PNG, merge, split, reorder, watermark, and sign PDFs.",
              ic_picture_as_pdf,
              "Open PDF tools",
              "Built-in · Offline",
              "Uses Android's native PdfRenderer & PdfDocument offline; adds PDF Toolbox to PDF and multi-image menus."),
          new Module(
              MEDIA,
              "Media Studio",
              "Image conversion/resize/rotate, equalizer, and sleep timer",
              "Music sleep timer, audio equalizer, and image format conversion, rotation, flip, and resize.",
              ic_image_fill,
              "Open Media tools",
              "Built-in · Offline",
              "Uses Android Bitmap & AudioEffect APIs offline; adds Image tools on images and audio controls in Music Player."),
          new Module(
              APPS,
              "App Manager",
              "Explore installed apps, inspect permissions, and extract APKs",
              "Browse installed apps with search and sorting, inspect permissions, and extract APK bundles.",
              ic_android,
              "Open App Manager",
              "Built-in · Offline",
              "Reads installed package metadata via PackageManager on demand; saves extracted APKs to Downloads/Lilac APKs."));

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
    p.item(
        ic_toolbox,
        "Open Toolbox",
        3,
        () -> p.done(() -> m.go(7)));

    p.group(
        "Optional modules",
        "Turn off modules you don’t use to keep menus uncluttered. You can also launch, audit,"
            + " and toggle modules directly from Toolbox in the navigation bar.");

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
      int[][] states = {{android.R.attr.state_checked}, {}};
      sw.setTrackTintList(new ColorStateList(states, new int[] {m.accent, m.line}));
      sw.setThumbTintList(new ColorStateList(states, new int[] {m.onAccent, m.sub}));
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
                () -> p.done(() -> launchTool(m, mod.id))),
            WRAP,
            WRAP,
            0);
      }
      m.gap(p.box, 4);
    }

    p.group(
        "Deletion",
        "You can always switch between Move to bin and Delete permanently inside the delete"
            + " confirmation dialog.");
    m.navx.toggle(
        p.box,
        "permanentDeleteDefault",
        "Default to permanent delete (skip Bin)",
        false);
  }

  static void launchTool(Main m, String id) {
    if (!m.all && !APPS.equals(id)) {
      m.accessInfo();
      return;
    }
    File folder = m.page == 1 && m.valid(m.dir) ? m.dir : m.root;
    switch (id) {
      case CONNECT:
        LinearLayout net = m.sheet("Network & sharing");
        m.option(
            net,
            ic_wifi,
            "Wi-Fi & FTP local server",
            () -> new WifiShare(m).open(folder));
        m.option(
            net,
            ic_cloud,
            "Connect to remote FTP / WebDAV",
            () -> new RemoteBrowser(m).open());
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
      case PDF:
        LinearLayout pdf = m.sheet("PDF Toolbox");
        m.hint(
            pdf,
            "Select a PDF to merge, split, sign, watermark, or export pages — or select multiple"
                + " images in Images to create a PDF.");
        m.option(
            pdf,
            ic_picture_as_pdf,
            "Browse Documents & PDFs",
            () -> {
              m.category = 3;
              m.go(4);
            });
        m.option(
            pdf,
            ic_image_fill,
            "Browse Images (select images → More → Images to PDF)",
            () -> {
              m.category = 0;
              m.go(4);
            });
        break;
      case MEDIA:
        LinearLayout media = m.sheet("Media Studio");
        m.hint(
            media,
            "Open any image's ••• menu → Image tools to convert (PNG/JPEG/WebP), rotate, flip, or"
                + " resize. Open any audio track for Equalizer and Sleep timer.");
        m.option(
            media,
            ic_image_fill,
            "Browse Images",
            () -> {
              m.category = 0;
              m.go(4);
            });
        m.option(
            media,
            ic_music_note_fill,
            "Browse Audio",
            () -> {
              m.category = 2;
              m.go(4);
            });
        break;
      case ARCHIVES:
        LinearLayout arch = m.sheet("Extended archives");
        m.hint(
            arch,
            "Create or extract TAR, TGZ, TAR.GZ, and password-protected AES-256 (.lzip) archives.");
        m.option(
            arch,
            ic_folder_zip,
            "Browse Archives",
            () -> {
              m.category = 4;
              m.go(4);
            });
        m.option(
            arch,
            ic_folder_zip_fill,
            "Compress a folder…",
            () ->
                Folders.choose(
                    m,
                    "Choose folder to archive",
                    "Continue",
                    picked -> m.compress(Collections.singletonList(picked))));
        break;
      default:
        break;
    }
  }
}
