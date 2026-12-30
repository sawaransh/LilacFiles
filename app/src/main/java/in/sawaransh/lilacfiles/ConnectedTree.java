package in.sawaransh.lilacfiles;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.FileNotFoundException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.json.JSONArray;

// Only IDs returned by the source provider below a user-picked folder can be opened.
final class ConnectedTree {
  private static final String PREFIX = "linked:";
  private final Context context;
  private final SharedPreferences ids;

  ConnectedTree(Context context) {
    this.context = context;
    ids = context.getSharedPreferences("linkedTrees", 0);
  }

  static boolean handles(String id) {
    return id != null && id.startsWith(PREFIX);
  }

  static Uri share(Context c, Uri target, boolean write) {
    String id = PREFIX + UUID.randomUUID();
    new ConnectedTree(c).remember(id, "", target, write);
    return DocumentsContract.buildTreeDocumentUri(LilacDocumentsProvider.AUTHORITY, id);
  }

  private void remember(String id, String parent, Uri target, boolean write) {
    String value = new JSONArray().put(parent).put(target.toString()).put(write).toString();
    ids.edit().putString(id, value).apply();
  }

  private String child(String parent, Uri tree, String document, boolean write) {
    String id = PREFIX + UUID.nameUUIDFromBytes((parent + ":" + document).getBytes(StandardCharsets.UTF_8));
    remember(id, parent, DocumentsContract.buildDocumentUriUsingTree(tree, document), write);
    return id;
  }

  boolean contains(String parent, String id) {
    if (!handles(parent)) return false;
    try {
      while (handles(id)) {
        if (id.equals(parent)) return true;
        id = new JSONArray(ids.getString(id, "")).getString(0);
      }
    } catch (Exception ignored) {}
    return false;
  }

  private Uri resolve(String id, boolean write) throws FileNotFoundException {
    try {
      JSONArray data = new JSONArray(ids.getString(id, ""));
      Uri target = Uri.parse(data.getString(1));
      if ((!write || data.getBoolean(2)) && Reader.linked(context, target, write)) return target;
    } catch (Exception ignored) {}
    throw new FileNotFoundException("Connected folder unavailable");
  }

  Cursor query(String id, MatrixCursor rows, boolean children) throws FileNotFoundException {
    Uri target = resolve(id, false);
    boolean write;
    try {
      resolve(id, true);
      write = true;
    } catch (FileNotFoundException ignored) {
      write = false;
    }
    Uri uri = children ? DocumentsContract.buildChildDocumentsUriUsingTree(
        target, DocumentsContract.getDocumentId(target)) : target;
    try (Cursor cursor = context.getContentResolver().query(uri, CloudFolder.COLUMNS, null, null, null)) {
      if (cursor == null) throw new FileNotFoundException();
      while (cursor.moveToNext()) {
        CloudFolder.Doc doc = new CloudFolder.Doc(cursor);
        if (doc.id == null) continue;
        String key = children ? child(id, target, doc.id, write) : id;
        MatrixCursor.RowBuilder row = rows.newRow();
        for (String column : rows.getColumnNames()) {
          switch (column) {
            case Document.COLUMN_DOCUMENT_ID: row.add(key); break;
            case Document.COLUMN_DISPLAY_NAME: row.add(doc.name); break;
            case Document.COLUMN_MIME_TYPE: row.add(doc.mime); break;
            case Document.COLUMN_SIZE: row.add(doc.size < 0 ? null : doc.size); break;
            case Document.COLUMN_LAST_MODIFIED: row.add(doc.time); break;
            case Document.COLUMN_FLAGS:
              row.add(write ? doc.flags & (Document.FLAG_SUPPORTS_WRITE | Document.FLAG_DIR_SUPPORTS_CREATE) : 0);
              break;
            default: row.add(null);
          }
        }
      }
    }
    return rows;
  }

  ParcelFileDescriptor open(String id, String mode, CancellationSignal signal) throws FileNotFoundException {
    Uri uri = resolve(id, !"r".equals(mode));
    ParcelFileDescriptor fd = context.getContentResolver().openFileDescriptor(uri, mode, signal);
    if (fd == null) throw new FileNotFoundException();
    return fd;
  }

  String create(String parent, String type, String name) throws FileNotFoundException {
    Uri target = resolve(parent, true);
    Uri created = DocumentsContract.createDocument(context.getContentResolver(), target, type, name);
    if (created == null) throw new FileNotFoundException();
    return child(parent, target, DocumentsContract.getDocumentId(created), true);
  }
}
