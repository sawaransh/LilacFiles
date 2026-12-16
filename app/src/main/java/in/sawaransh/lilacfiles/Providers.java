package in.sawaransh.lilacfiles;

import static android.provider.DocumentsContract.Document.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.database.Cursor;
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

  void locations() {
    LinearLayout b = m.sheet("Other storage");
    m.hint(
        b,
        "Choose an SD card, USB folder or installed cloud provider through Android. Connected"
            + " folders are read-only in Lilac. Import files to edit local copies.");
    m.option(
        b,
        ic_add,
        "Connect folder",
        () -> {
          try {
            m.startActivityForResult(
                new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                    .addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),
                71);
          } catch (Exception e) {
            m.toast(m.error(e));
          }
        });
    m.option(b, ic_upload_file, "Import files here", () -> m.pick(m.dir));
    for (UriPermission grant : m.getContentResolver().getPersistedUriPermissions()) {
      Uri tree = grant.getUri();
      if (!grant.isReadPermission() || !DocumentsContract.isTreeUri(tree)) continue;
      String title = DocumentsContract.getTreeDocumentId(tree);
      m.option(b, ic_folder_shared, title, () -> browse(tree, new ArrayList<>()));
      m.option(
          b,
          ic_close,
          "Disconnect " + title,
          () -> {
            try {
              m.getContentResolver()
                  .releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
              locations();
            } catch (Exception e) {
              m.toast(m.error(e));
            }
          });
    }
  }

  boolean result(int code, int status, Intent data) {
    if (code != 71 && code != 72) return false;
    if (status != Activity.RESULT_OK || data == null || data.getData() == null) return true;
    Uri uri = data.getData();
    if (!"content".equals(uri.getScheme())) return true;
    if (code == 71) {
      try {
        m.getContentResolver()
            .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
      } catch (Exception e) {
        m.toast("Access lasts this session");
      }
      browse(uri, new ArrayList<>());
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

  static class Doc {
    String id, name, mime;

    Doc(Cursor c) {
      id = c.getString(0);
      name = c.getString(1);
      mime = c.getString(2);
    }

    boolean folder() {
      return MIME_TYPE_DIR.equals(mime);
    }
  }

  void browse(Uri tree, ArrayList<Doc> path) {
    String id =
        path.isEmpty() ? DocumentsContract.getTreeDocumentId(tree) : path.get(path.size() - 1).id;
    LinearLayout b = m.sheet(path.isEmpty() ? "Connected folder" : path.get(path.size() - 1).name);
    Dialog owner = m.dialog;
    File dest = m.dir;
    m.option(
        b,
        ic_arrow_back,
        "Back",
        () -> {
          if (path.isEmpty()) locations();
          else {
            path.remove(path.size() - 1);
            browse(tree, path);
          }
        });
    TextView status = m.add(b, m.label("Loading…", 14, m.sub, false));
    m.pad(status, 12, 10);
    m.images.submit(
        () -> {
          ArrayList<Doc> entries = new ArrayList<>();
          try (Cursor c =
              m.getContentResolver()
                  .query(
                      DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
                      new String[] {COLUMN_DOCUMENT_ID, COLUMN_DISPLAY_NAME, COLUMN_MIME_TYPE},
                      null,
                      null,
                      null)) {
            Disk.check(c != null, "Provider unavailable");
            while (c.moveToNext()) {
              Doc doc = new Doc(c);
              if (doc.name != null && doc.id != null) entries.add(doc);
            }
            entries.sort(
                Comparator.<Doc>comparingInt(x -> x.folder() ? 0 : 1)
                    .thenComparing(x -> x.name, String.CASE_INSENSITIVE_ORDER));
            m.ui.post(
                () -> {
                  if (owner != m.dialog) return;
                  status.setText(entries.size() + " items · Import into " + m.title(dest));
                  page(tree, path, b, entries, 0, dest);
                });
          } catch (Exception e) {
            m.ui.post(() -> status.setText(m.error(e)));
          }
        });
  }

  void page(Uri tree, ArrayList<Doc> path, LinearLayout b, List<Doc> entries, int from, File dest) {
    for (int n = from; n < Math.min(from + 80, entries.size()); n++) {
      Doc doc = entries.get(n);
      m.option(
          b,
          doc.folder() ? ic_folder_fill : ic_download,
          doc.name,
          () -> {
            if (doc.folder()) {
              path.add(doc);
              browse(tree, path);
              return;
            }
            Uri u = DocumentsContract.buildDocumentUriUsingTree(tree, doc.id);
            m.confirm(
                "Import a copy?",
                doc.name + " → " + m.title(dest),
                "Import",
                () ->
                    m.job(
                        () -> {
                          try (InputStream in = m.getContentResolver().openInputStream(u)) {
                            Disk.check(in != null, "File unavailable");
                            Disk.write(in, Disk.unique(dest, doc.name), Long.MAX_VALUE);
                          }
                          return "Imported " + doc.name;
                        },
                        () -> m.openDir(dest)));
          });
    }
    if (entries.size() > from + 80) {
      LinearLayout more =
          m.pill(
              ic_more_horiz,
              "Load more",
              m.chip,
              m.onChip,
              () -> {
                b.removeViewAt(b.getChildCount() - 1);
                page(tree, path, b, entries, from + 80, dest);
              });
      m.add(b, more);
    }
  }
}
