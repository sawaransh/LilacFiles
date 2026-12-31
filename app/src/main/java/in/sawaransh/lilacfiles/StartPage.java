package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.UriPermission;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.File;

/** Resolve a launch choice only on a fresh launcher start. */
final class StartPage {
  static String key(Main m) {
    return m.prefs.getString("startPage", m.prefs.getBoolean("start", false) ? "last" : "home");
  }

  static boolean readable(Main m, File f) {
    return m.all && f.isAbsolute() && m.valid(f) && f.isDirectory() && f.canRead();
  }

  static File saved(Main m) {
    File folder = new File(m.prefs.getString("startPath", ""));
    if (!readable(m, folder)) return null;
    Volumes.Drive drive = m.volumes.mounted.get(m.volumes.rootFor(folder));
    String id = drive == null ? "" : drive.id;
    return m.prefs.getString("startVolume", "").equals(id) ? folder : null;
  }

  static boolean connected(UriPermission grant) {
    return grant.isReadPermission() && DocumentsContract.isTreeUri(grant.getUri());
  }

  static Uri apply(Main m) {
    String key = key(m);
    if (key.startsWith("tree:")) {
      for (UriPermission grant : m.getContentResolver().getPersistedUriPermissions())
        if (connected(grant) && key.equals("tree:" + grant.getUri())) return grant.getUri();
      return null;
    }
    if (!m.all) return null;
    switch (key) {
      case "last":
        m.page = 1;
        break;
      case "folder":
        File folder = saved(m);
        if (folder == null) break;
        int existing = m.tabs.indexOf(folder);
        if (existing >= 0) m.tab = existing;
        else m.tabs.set(m.tab, folder);
        m.dir = folder;
        m.saveTabs();
        m.page = 1;
        break;
      case "starred":
        m.page = 2;
        break;
      case "bin":
        m.page = 3;
        break;
      case "secure":
        m.page = 6;
        break;
      case "recent":
        m.page = 4;
        m.category = -1;
        break;
      default:
        for (int i = 0; i < 6; i++)
          if (key.equals("category:" + i)) {
            m.page = 4;
            m.category = i;
            break;
          }
    }
    return null;
  }

  static String description(Main m) {
    String key = key(m);
    switch (key) {
      case "last":
        return "Last folder";
      case "folder":
        return m.prefs.getString("startPath", "");
      case "recent":
        return "Recent files";
      case "starred":
        return "Starred";
      case "secure":
        return "Secure";
      case "bin":
        return "Bin";
      default:
        if (key.startsWith("tree:"))
          return Shortcut.connected(m, Uri.parse(key.substring(5))).name();
        for (int i = 0; i < 6; i++) if (key.equals("category:" + i)) return m.kinds[i];
        return "Home";
    }
  }

  static void option(Preferences ui, int icon, String label, String key, int pos) {
    Main m = ui.m;
    boolean selected = key.equals(key(m));
    LinearLayout row =
        ui.item(
            icon,
            label,
            pos,
            () -> {
              if (key.equals("folder")) {
                ui.scrollPositions[23] = 0;
                ui.show(23);
              } else {
                m.prefs.edit().putString("startPage", key).remove("start").apply();
                ui.show(22);
              }
            });
    row.setSelected(selected);
    if (selected) m.put(row, m.icon(ic_check, m.accent), 22, 22, 0);
    if (key.equals("folder")) m.put(row, m.icon(ic_chevron_right, m.sub), 18, 18, 0);
  }

  static void choices(Preferences ui) {
    Main m = ui.m;
    m.hint(ui.box, "Choose where Lilac opens on a fresh start.");
    option(ui, ic_home, "Home", "home", 1);
    option(ui, ic_history, "Last folder", "last", 0);
    option(ui, ic_folder_open, "Choose folder", "folder", 2);
    if (key(m).equals("folder")) m.hint(ui.box, description(m));
    boolean first = true;
    for (UriPermission grant : m.getContentResolver().getPersistedUriPermissions()) {
      if (!connected(grant)) continue;
      if (first) ui.group("Connected folders");
      first = false;
      Shortcut shortcut = Shortcut.connected(m, grant.getUri());
      option(ui, shortcut.icon(), shortcut.name(), "tree:" + grant.getUri(), 3);
    }
    ui.group("Library");
    option(ui, ic_history, "Recent files", "recent", 1);
    option(ui, ic_star_fill, "Starred", "starred", 0);
    option(ui, ic_lock_fill, "Secure", "secure", 0);
    option(ui, ic_delete, "Bin", "bin", 2);
    ui.group("Categories");
    for (int i = 0; i < 6; i++)
      option(ui, m.symbols[i], m.kinds[i], "category:" + i, i == 0 ? 1 : i == 5 ? 2 : 0);
  }

  static void select(Preferences ui, File folder) {
    Main m = ui.m;
    if (!readable(m, folder)) {
      m.toast("Choose a readable folder");
      return;
    }
    Volumes.Drive drive = m.volumes.mounted.get(m.volumes.rootFor(folder));
    m.prefs
        .edit()
        .putString("startPage", "folder")
        .putString("startPath", folder.getPath())
        .putString("startVolume", drive == null ? "" : drive.id)
        .remove("start")
        .apply();
    ui.show(22);
  }

  static void picker(Preferences ui) {
    Main m = ui.m;
    if (!m.all) {
      m.hint(ui.box, "Allow file access to choose a start folder.");
      ui.item(ic_storage, "Manage access", 3, () -> ui.done(m::permission));
      return;
    }
    m.hint(
        ui.box,
        "Browse or enter an absolute path. If the folder is unavailable, Lilac opens Home.");
    File prior = saved(m);
    File from = prior != null ? prior : readable(m, m.dir) ? m.dir : m.root;
    new Folders(ui, (sheet, folder) -> pathField(ui, sheet, folder)).show(from);
  }

  static void pathField(Preferences ui, LinearLayout sheet, File folder) {
    Main m = ui.m;
    EditText input = m.add(sheet, new EditText(m));
    input.setText(folder.getPath());
    input.setSelectAllOnFocus(true);
    input.setSingleLine();
    input.setHint("Folder path");
    input.setContentDescription("Folder path");
    input.setTextColor(m.fg);
    input.setHintTextColor(m.sub);
    input.setTextSize(15);
    input.setBackground(m.shape(m.raised, 18));
    m.pad(input, 16, 14);
    input.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    Runnable save =
        () -> {
          String path = input.getText().toString().trim();
          if (path.equals("/sdcard") || path.startsWith("/sdcard/"))
            path = m.root + path.substring(7);
          File f = new File(path);
          if (!readable(m, f)) input.setError("Enter a readable folder path");
          else select(ui, f);
        };
    m.gap(sheet, 8);
    m.add(sheet, m.pill(ic_check, "Use this folder", m.chip, m.onChip, save));
    m.gap(sheet, 8);
    input.setOnEditorActionListener(
        (v, a, e) -> {
          save.run();
          return true;
        });
  }
}
