package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.widget.*;
import java.io.*;
import java.util.*;

final class Providers {
  final Main m;
  File exportFile;

  Providers(Main a) {
    m = a;
  }

  void export(File f) {
    exportFile = f;
    try {
      m.startActivityForResult(
          new Intent(Intent.ACTION_CREATE_DOCUMENT)
              .setType(Reader.mime(f))
              .addCategory(Intent.CATEGORY_OPENABLE)
              .putExtra(Intent.EXTRA_TITLE, f.getName()),
          72);
    } catch (Exception e) {
      m.toast(m.error(e));
    }
  }

  Dialog locationsDialog, termuxDialog;
  CloudFolder current;
  int revision;
  Uri pendingUpload;

  String title(Uri tree) {
    String name = m.prefs.getString("tree:" + tree, null);
    if (name != null) return name;
    android.content.pm.PackageManager pm = m.getPackageManager();
    android.content.pm.ProviderInfo info = pm.resolveContentProvider(tree.getAuthority(), 0);
    return info == null ? "Connected folder" : info.loadLabel(pm).toString();
  }

  void remember(Uri tree, String name) {
    if (name == null || name.isEmpty() || name.equals(m.prefs.getString("tree:" + tree, null)))
      return;
    m.prefs.edit().putString("tree:" + tree, name).apply();
    revision++;
    if (current != null && current.dialog == m.dialog && current.panel != null) {
      Shortcut updated = Shortcut.connected(m, tree);
      current.panel.updateShortcut(updated);
      m.side.updateShortcut(updated);
      m.refreshConnectedRows();
      return;
    }
    if (m.page == 0) m.render();
    else m.side.bind();
  }

  enum Surface {
    MANAGE,
    DRAWER,
    HOME,
    HOME_WITH_METERS,
    FOLDERS_ONLY
  }

  void shortcuts(LinearLayout b, Surface surface) {
    shortcuts(b, surface, new FolderOrder(m, null));
  }

  void shortcuts(LinearLayout b, Surface surface, FolderOrder order) {
    boolean manage = surface == Surface.MANAGE;
    boolean reorder = manage || surface == Surface.DRAWER;
    for (FolderOrder.Source source : FolderOrder.sources(m)) {
      if (source.drive != null) {
        Volumes.Drive drive = source.drive;
        if (surface == Surface.FOLDERS_ONLY
            || (surface == Surface.HOME_WITH_METERS && drive.root != null)) continue;
        LinearLayout row = m.volumes.row(b, manage, drive);
        if (reorder) {
          Shortcut shortcut = Shortcut.drive(m, drive);
          row.setContentDescription(shortcut.name());
          order.add(row, source, () -> shortcut.edit(manage));
        }
        if (surface != Surface.DRAWER) m.gap(b, 6);
        continue;
      }
      UriPermission grant = source.grant;
      Uri tree = grant.getUri();
      Shortcut shortcut = Shortcut.connected(m, tree);
      String name = shortcut.name();
      LinearLayout r = m.add(b, m.row());
      m.pad(r, 16, 6);
      m.put(r, m.icon(shortcut.icon(), m.accent), 26, 26, 0);
      m.gap(r, 14);
      m.put(r, m.one(name, 16, m.fg, true), 0, 48, 1);
      m.touch(r, m.panel, 22, () -> browse(tree));
      shortcut.bind(r, manage);
      if (reorder) {
        r.setContentDescription(name);
        order.add(r, source, () -> shortcut.edit(manage));
      }
      if (manage)
        m.button(
            r,
            ic_close,
            "Disconnect " + name,
            () ->
                m.confirm(
                    "Disconnect folder?",
                    name + " will disappear from Lilac. Files stay with your provider.",
                    "Disconnect",
                    () -> {
                      try {
                        m.getContentResolver()
                            .releasePersistableUriPermission(
                                tree,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | (grant.isWritePermission()
                                        ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                        : 0));
                        SharedPreferences.Editor edit = m.prefs.edit().remove("tree:" + tree);
                        shortcut.clear(edit);
                        if (StartPage.key(m).equals("tree:" + tree))
                          edit.putString("startPage", "home");
                        edit.apply();
                        revision++;
                        if (m.page == 0) m.render();
                        else m.side.bind();
                        locations();
                      } catch (Exception e) {
                        m.toast(m.error(e));
                      }
                    }));
      if (surface != Surface.DRAWER) m.gap(b, 6);
    }
  }

  void locations() {
    LinearLayout b = m.sheet("Storage & connected folders");
    locationsDialog = m.dialog;
    m.option(b, ic_storage, "Internal storage", () -> m.openDir(m.root));
    if (!m.volumes.mounted.isEmpty() || !m.volumes.pins().isEmpty()) {
      m.hint(b, "Star a drive to keep its shortcut when disconnected.");
    }
    m.hint(b, "Hold and drag a drive or folder to reorder it.");
    shortcuts(b, Surface.MANAGE);
    m.add(b, m.pill(ic_add, "Connect folder", m.chip, m.onChip, this::connect));
    m.hint(
        b,
        "Select a folder on an SD card, USB drive or cloud provider. Choose Use this folder to pin"
            + " it to Home.");
    m.option(b, ic_terminal, "Connect Termux folder", this::termux);
    if (m.all) m.option(b, ic_download, "Import individual files", () -> m.pick(m.dir));
  }

  void termux() {
    LinearLayout b = m.sheet("Connect Termux");
    termuxDialog = m.dialog;
    m.hint(
        b,
        "In the Android folder picker, open the side menu, choose Termux, then select a folder and"
            + " tap Use this folder. Lilac saves the shortcut under Connected folders.");
    m.hint(
        b,
        "If Termux is missing, open it once and check that your installation provides Android"
            + " folder access. Its private paths cannot be opened directly.");
    m.option(b, ic_terminal, "Choose folder", this::connect);
  }

  void connect() {
    connect(null);
  }

  private static final String RESTORE = "restoreDocumentsUiPackage";
  private static final java.util.concurrent.ExecutorService picker =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  private boolean connecting;
  private boolean pickerOpen;

  void savePicker(android.os.Bundle state) {
    if (!pickerOpen) return;
    state.putBoolean("folderPickerOpen", true);
    if (m.dialog == null) return;
    if (m.dialog == locationsDialog) state.putBoolean("pickerLocations", true);
    if (m.dialog == termuxDialog) state.putBoolean("pickerTermux", true);
  }

  void restorePickerState(android.os.Bundle state) {
    if (!state.getBoolean("folderPickerOpen")) return;
    connecting = pickerOpen = true;
    if (state.getBoolean("pickerLocations")) locations();
    else if (state.getBoolean("pickerTermux")) termux();
  }

  boolean awaitingFolder() {
    return pickerOpen;
  }

  private void restorePicker() {
    connecting = pickerOpen = false;
    picker.execute(() -> {
      String pkg = m.prefs.getString(RESTORE, null);
      if (pkg == null) return;
      try {
        if (RootAccess.togglePicker(m, pkg, false)) {
          m.prefs.edit().remove(RESTORE).commit();
          return;
        }
      } catch (Exception ignored) {}
      m.ui.post(() -> m.toast("Could not restore the DocumentsUI override. Check Root or Shizuku."));
    });
  }

  private void launchPicker(Intent intent, String pkg) {
    try {
      if (m.isFinishing() || m.isDestroyed()) {
        restorePicker();
        return;
      }
      pickerOpen = true;
      m.startActivityForResult(intent.setPackage(pkg), 71);
    } catch (Exception e) {
      restorePicker();
      m.toast(m.error(e));
    }
  }

  private void preparePicker(Intent intent) {
    connecting = true;
    picker.execute(() -> {
      try {
        android.content.pm.PackageManager pm = m.getPackageManager();
        boolean disabled = RootAccess.isDocumentsUiDisabled(m);
        for (String pkg : RootAccess.DOCUMENTS_UI_PACKAGES) {
          int flags = android.content.pm.PackageManager.MATCH_DEFAULT_ONLY;
          if (disabled) flags |= android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS;
          if (pm.queryIntentActivities(intent.setPackage(pkg), flags).isEmpty()) continue;
          if (disabled) {
            if (!RootAccess.ensureAny(m)) throw new IOException("Root or Shizuku access required");
            if (!m.prefs.edit().putString(RESTORE, pkg).commit()
                || !RootAccess.togglePicker(m, pkg, true))
              throw new IOException("Could not enable Android DocumentsUI");
          }
          m.ui.post(() -> launchPicker(intent, pkg));
          return;
        }
        throw new IOException("Android DocumentsUI is unavailable");
      } catch (Exception e) {
        m.ui.post(() -> {
          restorePicker();
          m.toast(m.error(e));
        });
      }
    });
  }

  void connect(File initialDir) {
    if (connecting) return;
    // Keep the calling sheet on the back stack. browse() closes it on success.
    try {
      Intent intent =
          new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
              .addFlags(
                  Intent.FLAG_GRANT_READ_URI_PERMISSION
                      | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                      | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                      | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
      if (initialDir != null && initialDir.getPath().startsWith(m.root.getPath())) {
        String rel = initialDir.getPath().substring(m.root.getPath().length());
        while (rel.startsWith("/")) rel = rel.substring(1);
        Uri initialUri =
            DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents", "primary:" + rel);
        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri);
      }
      preparePicker(intent);
    } catch (Exception e) {
      m.toast(m.error(e));
    }
  }

  void browse(Uri tree) {
    m.close();
    current = new CloudFolder(m, tree);
    current.open();
  }

  void upload(Uri parent) {
    pendingUpload = parent;
    try {
      m.startActivityForResult(
          new Intent(Intent.ACTION_OPEN_DOCUMENT)
              .setType("*/*")
              .addCategory(Intent.CATEGORY_OPENABLE),
          76);
    } catch (Exception e) {
      m.toast(m.error(e));
    }
  }

  boolean result(int code, int status, Intent data) {
    if (code == 76) {
      Uri parent = pendingUpload;
      pendingUpload = null;
      if (status == Activity.RESULT_OK
          && parent != null
          && data != null
          && data.getData() != null
          && "content".equals(data.getData().getScheme())) {
        Uri source = data.getData();
        m.job(
            () -> CloudFolder.upload(m.getContentResolver(), source, parent),
            () -> {
              if (current != null) current.load();
              else
                browse(
                    DocumentsContract.buildTreeDocumentUri(
                        parent.getAuthority(), DocumentsContract.getTreeDocumentId(parent)));
            });
      }
      return true;
    }
    if (code == 71) restorePicker();
    if (code != 71 && code != 72) return false;
    if (status != Activity.RESULT_OK || data == null || data.getData() == null) return true;
    Uri uri = data.getData();
    if (!"content".equals(uri.getScheme())) return true;
    if (code == 71) {
      try {
        m.getContentResolver()
            .takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | (data.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
        revision++;
        if (m.page == 0) m.render();
        else m.side.bind();
      } catch (Exception e) {
        m.toast("Access lasts this session");
      }
      if (DocumentsContract.isTreeUri(uri)) browse(uri);
    } else if (exportFile != null && m.valid(exportFile)) {
      File f = exportFile;
      exportFile = null;
      m.job(
          () -> {
            Disk.safe(f);
            try (InputStream in = new FileInputStream(f);
                OutputStream out = m.getContentResolver().openOutputStream(uri, "wt")) {
              Disk.check(out != null, "Destination unavailable");
              Disk.pump(in, out, Long.MAX_VALUE);
            }
            return "Saved a copy";
          },
          null);
    } else m.toast("Select the source file again");
    return true;
  }
}
