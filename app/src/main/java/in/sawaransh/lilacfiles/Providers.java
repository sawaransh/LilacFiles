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
    if (m.page == 0) m.render();
  }

  void shortcuts(LinearLayout b, boolean manage) {
    for (UriPermission grant : m.getContentResolver().getPersistedUriPermissions()) {
      Uri tree = grant.getUri();
      if (!grant.isReadPermission() || !DocumentsContract.isTreeUri(tree)) continue;
      String name = title(tree);
      LinearLayout r = m.add(b, m.row());
      m.pad(r, 16, 6);
      m.put(r, m.icon(ic_folder_shared, m.accent), 26, 26, 0);
      m.gap(r, 14);
      m.put(r, m.one(name, 16, m.fg, true), 0, 48, 1);
      m.touch(r, m.panel, 22, () -> browse(tree));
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
                        m.prefs.edit().remove("tree:" + tree).apply();
                        revision++;
                        if (m.page == 0) m.render();
                        locations();
                      } catch (Exception e) {
                        m.toast(m.error(e));
                      }
                    }));
      m.gap(b, 6);
    }
  }

  void locations() {
    LinearLayout b = m.sheet("Cloud & connected folders");
    shortcuts(b, true);
    m.add(
        b,
        m.pill(
            ic_add,
            "Connect folder",
            m.chip,
            m.onChip,
            () -> {
              m.close();
              try {
                m.startActivityForResult(
                    new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                        .addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION),
                    71);
              } catch (Exception e) {
                m.toast(m.error(e));
              }
            }));
    m.hint(
        b,
        "Choose a folder in Drive, another provider or an SD card. Tap Use this folder to pin it to"
            + " Home.");
    m.option(b, ic_download, "Import individual files", () -> m.pick(m.dir));
    m.hint(b, "If a provider only offers individual files, use Import instead.");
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
