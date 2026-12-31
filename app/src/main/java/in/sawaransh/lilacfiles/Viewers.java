package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.widget.*;
import java.io.File;
import java.util.*;

/** Local file preferences. Incoming Android intents never redirect back to the sender. */
final class Viewers {
  static final String[] names = {
    "Images", "Videos", "Audio", "PDFs", "Text files", "Office documents"
  };
  static final String[] built = {
    "Lilac Gallery", "Lilac Video", "Lilac Music", "Lilac PDF", "Lilac Editor", "Lilac Office"
  };
  static final int[] icons = {
    ic_image_fill,
    ic_movie_fill,
    ic_music_note_fill,
    ic_picture_as_pdf,
    ic_edit,
    ic_description_fill
  };
  static final String[][] samples = {
    {"jpg", "png", "webp"},
    {"mp4", "mkv"},
    {"mp3", "flac"},
    {"pdf"},
    {"txt", "md", "json"},
    {"docx", "xlsx", "pptx", "doc", "xls", "ppt", "odt", "ods", "odp", "rtf"}
  };

  static int type(File f) {
    String ext = Disk.ext(f);
    if (ext.matches("svg|svgz|vcf|ics|pem|crt|cer|der")) return -1;
    int k = Disk.fileKind(f);
    if (k >= 0 && k <= 2) return k;
    if (ext.equals("pdf")) return 3;
    if (Documents.office.containsKey(ext)) return 5;
    if (DocumentActivity.textFile(f)) return 4;
    return -1;
  }

  static String key(int type) {
    return "viewer." + type;
  }

  static String current(Main m, int type) {
    return m.prefs.getString(key(type), type == 5 ? "auto" : "internal");
  }

  static String display(Main m, int type) {
    String value = current(m, type);
    switch (value) {
      case "auto":
        return "Automatic";
      case "internal":
        return built[type];
      case "ask":
        return "Always ask";
      case "external":
        return "External";
      default:
        return m.prefs.getString(key(type) + ".name", "External");
    }
  }

  static void settings(Preferences ui) {
    Main m = ui.m;
    m.hint(
        ui.box,
        "Choose how files open inside Lilac. You can still use Open with for a single file.");
    for (int i = 0; i < names.length; i++) {
      int id = i;
      LinearLayout row =
          ui.item(
              icons[i],
              names[i],
              i == 0 ? 1 : i == names.length - 1 ? 2 : 0,
              () -> {
                ui.viewerType = id;
                ui.scrollPositions[21] = 0;
                ui.show(21);
              });
      TextView label = m.one(display(m, i), 13, m.accent, true);
      label.setMaxWidth(m.dp(110));
      m.put(row, label, Main.WRAP, Main.WRAP, 0);
      m.put(row, m.icon(ic_chevron_right, m.sub), 18, 18, 0);
    }
  }

  static void option(Preferences ui, String value, String name, int pos) {
    Main m = ui.m;
    int id = ui.viewerType;
    boolean selected = current(m, id).equals(value);
    LinearLayout row =
        ui.item(
            selected ? ic_check_circle_fill : ic_radio_button_unchecked,
            name,
            pos,
            () -> {
              m.prefs.edit().putString(key(id), value).putString(key(id) + ".name", name).apply();
              ui.show(19);
            });
    row.setSelected(selected);
    if (selected) ((ImageView) row.getChildAt(0)).setColorFilter(m.accent);
  }

  static Map<String, String> apps(Main m, Intent intent) {
    Map<String, String> choices = new LinkedHashMap<>();
    PackageManager pm = m.getPackageManager();
    for (ResolveInfo info : pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)) {
      ActivityInfo a = info.activityInfo;
      if (a == null || !a.exported || m.getPackageName().equals(a.packageName)) continue;
      try {
        choices.putIfAbsent(a.packageName, a.applicationInfo.loadLabel(pm).toString());
      } catch (RuntimeException ignored) {
        // A package may have been uninstalled during the query.
      }
    }
    return choices;
  }

  static void options(Preferences ui) {
    Main m = ui.m;
    int id = ui.viewerType;
    if (id == 5) option(ui, "auto", "Automatic", 1);
    option(ui, "internal", built[id], id == 5 ? 0 : 1);
    option(ui, "ask", "Always ask", 0);
    option(ui, "external", "External apps only", 2);
    if (id == 5)
      m.hint(
          ui.box,
          "Automatic opens Word, Excel, PowerPoint, OpenDocument, RTF and CSV/TSV in Lilac Office.");
    ui.group("Open directly with");
    Map<String, String> packages = new LinkedHashMap<>();
    for (String ext : samples[id]) {
      String mime = Reader.mime(new File("sample." + ext));
      if (!mime.equals("application/octet-stream"))
        packages.putAll(
            apps(
                m,
                new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(
                        Uri.parse("content://" + m.getPackageName() + ".read/sample"), mime)));
    }
    int i = 0;
    for (Map.Entry<String, String> app : packages.entrySet()) {
      option(ui, app.getKey(), app.getValue(), (i == 0 ? 1 : 0) | (++i == packages.size() ? 2 : 0));
    }
    m.hint(
        ui.box,
        packages.isEmpty()
            ? "No compatible external app found."
            : "If the selected app cannot open a format, Lilac will ask you to choose another.");
  }

  static boolean supports(File file, int id) {
    if (id == 5) return Documents.preview(file);
    return id != 4 || file.length() <= DocumentActivity.LIMIT;
  }

  static boolean route(Main m, File f) {
    int id = type(f);
    if (id < 0) return false;
    String choice = current(m, id);
    boolean builtin = supports(f, id);
    if (choice.equals("internal") && builtin) return false;
    if (choice.equals("auto") && OfficeLayout.supports(f)) return false;
    if (!m.valid(f) || !f.isFile()) {
      m.toast("File unavailable");
      return true;
    }
    if (choice.equals("ask")) ask(m, f, id, builtin);
    else if (id == 5)
      Documents.open(
          m,
          f,
          choice.equals("auto") || choice.equals("internal") || choice.equals("external")
              ? null
              : choice);
    else if (choice.equals("external") || choice.equals("internal")) external(m, f, builtin, id);
    else {
      try {
        Uri u = Reader.view(m, f);
        Intent intent =
            new Intent(Intent.ACTION_VIEW).setDataAndType(u, Reader.mime(f)).setPackage(choice);
        intent.setClipData(ClipData.newRawUri("File", u));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (!choice.equals(m.getPackageName())
            && intent.resolveActivity(m.getPackageManager()) != null) {
          m.startActivity(intent);
          return true;
        }
      } catch (Exception ignored) {
        /* The preferred app may have been removed. */
      }
      ask(m, f, id, builtin);
    }
    return true;
  }

  static void external(Main m, File f, boolean builtin, int id) {
    if (id == 5) {
      Documents.open(m, f, null);
      return;
    }
    Intent intent =
        new Intent(Intent.ACTION_VIEW)
            .setDataAndType(
                Uri.parse("content://" + m.getPackageName() + ".read/sample"), Reader.mime(f));
    if (!apps(m, intent).isEmpty()) {
      m.external(f, false);
      return;
    }
    unavailable(m, f, builtin, id);
  }

  static void unavailable(Main m, File f, boolean builtin, int id) {
    LinearLayout b = m.sheet("No compatible app");
    m.hint(b, "No other installed app can open " + f.getName() + ".");
    if (builtin) m.option(b, icons[id], built[id], () -> m.openBuiltIn(f, null));
    m.option(
        b,
        ic_settings,
        "Change default",
        () -> {
          m.settings();
          m.settingsUi.viewerType = id;
          m.settingsUi.show(21);
        });
  }

  static void ask(Main m, File f, int id, boolean builtin) {
    LinearLayout b = m.sheet("Open with");
    m.hint(b, f.getName());
    if (builtin) m.option(b, icons[id], built[id], () -> m.openBuiltIn(f, null));
    m.option(b, ic_open_in_new, "Choose another app", () -> external(m, f, builtin, id));
    m.option(
        b,
        ic_settings,
        "Change default",
        () -> {
          m.settings();
          m.settingsUi.viewerType = id;
          m.settingsUi.show(21);
        });
  }
}
