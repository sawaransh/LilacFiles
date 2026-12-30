package in.sawaransh.lilacfiles;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import java.io.*;

/**
 * Full Storage Access Framework DocumentsProvider backing Lilac Files' system file picker.
 * Enables persistable URI grants and full DocumentFile.fromTreeUri / fromSingleUri support
 * for ACTION_OPEN_DOCUMENT, ACTION_CREATE_DOCUMENT, and ACTION_OPEN_DOCUMENT_TREE.
 */
public final class LilacDocumentsProvider extends DocumentsProvider {
  static final String AUTHORITY = "in.sawaransh.lilacfiles.documents";
  static final String ROOT_ID = "primary";

  private static final String[] DEFAULT_ROOT_PROJECTION = {
    Root.COLUMN_ROOT_ID,
    Root.COLUMN_FLAGS,
    Root.COLUMN_ICON,
    Root.COLUMN_TITLE,
    Root.COLUMN_SUMMARY,
    Root.COLUMN_DOCUMENT_ID,
    Root.COLUMN_AVAILABLE_BYTES
  };

  private static final String[] DEFAULT_DOCUMENT_PROJECTION = {
    Document.COLUMN_DOCUMENT_ID,
    Document.COLUMN_MIME_TYPE,
    Document.COLUMN_DISPLAY_NAME,
    Document.COLUMN_LAST_MODIFIED,
    Document.COLUMN_FLAGS,
    Document.COLUMN_SIZE
  };

  private static File storageRoot() {
    try {
      return Environment.getExternalStorageDirectory().getCanonicalFile();
    } catch (IOException e) {
      return Environment.getExternalStorageDirectory().getAbsoluteFile();
    }
  }

  static String docIdFor(File file) {
    File base = storageRoot();
    String basePath = base.getPath();
    String path;
    try {
      path = file.getCanonicalPath();
    } catch (IOException e) {
      path = file.getAbsolutePath();
    }
    if (path.equals(basePath)) return ROOT_ID + ":";
    if (path.startsWith(basePath + "/")) return ROOT_ID + ":" + path.substring(basePath.length() + 1);
    return ROOT_ID + ":" + path;
  }

  static Uri documentUri(File file) {
    return DocumentsContract.buildDocumentUri(AUTHORITY, docIdFor(file));
  }

  static Uri treeUri(File folder) {
    return DocumentsContract.buildTreeDocumentUri(AUTHORITY, docIdFor(folder));
  }

  private File fileFor(String docId) throws FileNotFoundException {
    if (ConnectedTree.handles(docId) || docId == null) throw new FileNotFoundException("Null document id");
    File base = storageRoot();
    String rel = docId.startsWith(ROOT_ID + ":") ? docId.substring(ROOT_ID.length() + 1) : docId;
    while (rel.startsWith("/")) rel = rel.substring(1);
    File target = rel.isEmpty() ? base : new File(base, rel);
    try {
      File canon = target.getCanonicalFile();
      if (!canon.equals(base) && !canon.getPath().startsWith(base.getPath() + "/")) {
        throw new FileNotFoundException("Outside storage root");
      }
      return canon;
    } catch (IOException e) {
      throw new FileNotFoundException(e.getMessage());
    }
  }

  @Override
  public boolean onCreate() {
    return true;
  }

  @Override
  public Cursor queryRoots(String[] projection) {
    MatrixCursor result =
        new MatrixCursor(projection != null ? projection : DEFAULT_ROOT_PROJECTION);
    File base = storageRoot();
    MatrixCursor.RowBuilder row = result.newRow();
    row.add(Root.COLUMN_ROOT_ID, ROOT_ID);
    row.add(
        Root.COLUMN_FLAGS,
        Root.FLAG_LOCAL_ONLY | Root.FLAG_SUPPORTS_CREATE | Root.FLAG_SUPPORTS_IS_CHILD);
    row.add(Root.COLUMN_ICON, R.mipmap.lilac);
    row.add(Root.COLUMN_TITLE, "Lilac Files");
    row.add(Root.COLUMN_SUMMARY, "Internal storage");
    row.add(Root.COLUMN_DOCUMENT_ID, ROOT_ID + ":");
    row.add(Root.COLUMN_AVAILABLE_BYTES, base.getUsableSpace());
    return result;
  }

  @Override
  public Cursor queryDocument(String documentId, String[] projection) throws FileNotFoundException {
    MatrixCursor result =
        new MatrixCursor(projection != null ? projection : DEFAULT_DOCUMENT_PROJECTION);
    if (ConnectedTree.handles(documentId)) return new ConnectedTree(getContext()).query(documentId, result, false);
    includeFile(result, documentId, fileFor(documentId));
    return result;
  }

  @Override
  public Cursor queryChildDocuments(String parentDocumentId, String[] projection, String sortOrder)
      throws FileNotFoundException {
    MatrixCursor result =
        new MatrixCursor(projection != null ? projection : DEFAULT_DOCUMENT_PROJECTION);
    if (ConnectedTree.handles(parentDocumentId)) return new ConnectedTree(getContext()).query(parentDocumentId, result, true);
    File parent = fileFor(parentDocumentId);
    File[] children = parent.listFiles();
    if (children != null) {
      for (File f : children) {
        if (f.getName().equalsIgnoreCase(Disk.BIN)) continue;
        includeFile(result, docIdFor(f), f);
      }
    }
    return result;
  }

  private void includeFile(MatrixCursor result, String docId, File f) {
    boolean isDir = f.isDirectory();
    int flags = 0;
    if (isDir) {
      if (f.canWrite()) flags |= Document.FLAG_DIR_SUPPORTS_CREATE | Document.FLAG_SUPPORTS_DELETE | Document.FLAG_SUPPORTS_RENAME;
    } else {
      if (f.canWrite()) flags |= Document.FLAG_SUPPORTS_WRITE | Document.FLAG_SUPPORTS_DELETE | Document.FLAG_SUPPORTS_RENAME;
    }
    MatrixCursor.RowBuilder row = result.newRow();
    row.add(Document.COLUMN_DOCUMENT_ID, docId);
    row.add(Document.COLUMN_DISPLAY_NAME, f.equals(storageRoot()) ? "Internal storage" : f.getName());
    row.add(Document.COLUMN_SIZE, isDir ? 0L : f.length());
    row.add(Document.COLUMN_MIME_TYPE, isDir ? Document.MIME_TYPE_DIR : Reader.mime(f));
    row.add(Document.COLUMN_LAST_MODIFIED, f.lastModified());
    row.add(Document.COLUMN_FLAGS, flags);
  }

  @Override
  public boolean isChildDocument(String parentDocumentId, String documentId) {
    if (parentDocumentId == null || documentId == null) return false;
    if (ConnectedTree.handles(parentDocumentId) || ConnectedTree.handles(documentId))
      return new ConnectedTree(getContext()).contains(parentDocumentId, documentId);
    if (parentDocumentId.equals(documentId)) return true;
    if (parentDocumentId.equals(ROOT_ID + ":")) return documentId.startsWith(ROOT_ID + ":");
    return documentId.startsWith(parentDocumentId + "/");
  }

  @Override
  public ParcelFileDescriptor openDocument(
      String documentId, String mode, CancellationSignal signal) throws FileNotFoundException {
    if (ConnectedTree.handles(documentId)) return new ConnectedTree(getContext()).open(documentId, mode, signal);
    File f = fileFor(documentId);
    return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode));
  }

  @Override
  public String createDocument(String parentDocumentId, String mimeType, String displayName)
      throws FileNotFoundException {
    if (ConnectedTree.handles(parentDocumentId)) return new ConnectedTree(getContext()).create(parentDocumentId, mimeType, displayName);
    File parent = fileFor(parentDocumentId);
    if (!parent.isDirectory()) throw new FileNotFoundException("Not a folder");
    File target = new File(parent, displayName);
    try {
      if (Document.MIME_TYPE_DIR.equals(mimeType)) {
        if (!target.exists() && !target.mkdirs()) throw new FileNotFoundException("Cannot create folder");
      } else {
        if (!target.exists() && !target.createNewFile())
          throw new FileNotFoundException("Cannot create file");
      }
      return docIdFor(target);
    } catch (IOException e) {
      throw new FileNotFoundException(e.getMessage());
    }
  }

  @Override
  public String renameDocument(String documentId, String displayName) throws FileNotFoundException {
    File src = fileFor(documentId);
    File dst = new File(src.getParentFile(), displayName);
    if (!src.renameTo(dst)) throw new FileNotFoundException("Cannot rename");
    return docIdFor(dst);
  }

  @Override
  public void deleteDocument(String documentId) throws FileNotFoundException {
    File target = fileFor(documentId);
    try {
      Disk.erase(target);
    } catch (IOException e) {
      throw new FileNotFoundException(e.getMessage());
    }
  }
}
