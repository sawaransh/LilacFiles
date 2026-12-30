package in.sawaransh.lilacfiles;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.*;

// Only server-registered files can be opened. Never resolve a supplied URI into a file path.
public final class Reader extends ContentProvider {
  static final String APK_MIME = "application/vnd.android.package-archive";

  static String mime(File f) {
    String office = Documents.office.get(Disk.ext(f));
    if (office != null) return office;
    if (Disk.ext(f).equals("apk")) return APK_MIME;
    String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(Disk.ext(f));
    if (type == null && DocumentActivity.textFile(f)) return "text/plain";
    return type == null ? "application/octet-stream" : type;
  }

  private static final Uri BASE = Uri.parse("content://in.sawaransh.lilacfiles.read");

  // Sharing and installation keep independent, opaque links. An external viewer needs a
  // repeatable identity for bookmarks, including when the user reopens a file days later.
  static Uri grant(Context c, File f) throws IOException {
    String token = UUID.randomUUID().toString();
    return register(c, f, token, Uri.withAppendedPath(BASE, token), false, 3600000L);
  }

  static ClipData dragClip(Context context, List<File> files) throws IOException {
    SharedPreferences prefs = context.getSharedPreferences("links", 0);
    SharedPreferences.Editor links = prefs.edit();
    long expires = System.currentTimeMillis() + 3600000L;
    Set<String> types = new LinkedHashSet<>();
    List<ClipData.Item> items = new ArrayList<>();
    for (File file : files) {
      Disk.safe(file);
      Uri uri;
      if (file.isDirectory()) {
        if (!Disk.inside(android.os.Environment.getExternalStorageDirectory(), file)) return null;
        uri = LilacDocumentsProvider.documentUri(file);
        types.add(DocumentsContract.Document.MIME_TYPE_DIR);
      } else {
        Disk.check(file.isFile() && file.canRead(), "File unavailable");
        String token = UUID.randomUUID().toString();
        links.putString(token, expires + ":r:" + file.getPath());
        uri = Uri.withAppendedPath(BASE, token);
        types.add(mime(file));
      }
      items.add(new ClipData.Item(uri));
    }
    purgeExpired(prefs, links);
    links.apply();
    ClipData clip = new ClipData("Lilac Files", types.toArray(new String[0]), items.get(0));
    for (int i = 1; i < items.size(); i++) clip.addItem(items.get(i));
    return clip;
  }

  // Writable grant used by FilePickerActivity for ACTION_OPEN_DOCUMENT / ACTION_CREATE_DOCUMENT.
  static Uri grantWrite(Context c, File f) throws IOException {
    String token = UUID.randomUUID().toString();
    return register(c, f, token, Uri.withAppendedPath(BASE, token), true, 86400000L);
  }

  static Uri view(Context c, File f) throws IOException {
    Uri uri = BASE.buildUpon().path(f.getAbsolutePath()).build();
    return register(c, f, uri.toString(), uri, false, 3600000L);
  }

  private static Uri register(
      Context c, File f, String key, Uri uri, boolean writable, long ttlMs) throws IOException {
    Disk.safe(f);
    if (writable) {
      File parent = f.getParentFile();
      Disk.check(parent != null && parent.isDirectory(), "Folder unavailable");
      if (!f.exists()) Disk.check(f.createNewFile(), "Cannot create file");
      Disk.check(f.isFile(), "Invalid file");
    } else {
      Disk.check(f.isFile() && f.canRead(), "Cannot read this file");
    }
    SharedPreferences prefs = c.getSharedPreferences("links", 0);
    SharedPreferences.Editor e = prefs.edit();
    long now = System.currentTimeMillis();
    purgeExpired(prefs, e);
    String modeTag = writable ? "rw:" : "r:";
    e.putString(key, (now + ttlMs) + ":" + modeTag + f.getPath()).apply();
    return uri;
  }

  private static void purgeExpired(SharedPreferences prefs, SharedPreferences.Editor e) {
    long now = System.currentTimeMillis();
    for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
      try {
        if (Long.parseLong(entry.getValue().toString().split(":", 2)[0]) < now)
          e.remove(entry.getKey());
      } catch (NumberFormatException ignored) {
        e.remove(entry.getKey());
      }
    }
  }

  static boolean linked(Context c, Uri target, boolean write) {
    if (!"content".equals(target.getScheme()) || BASE.getAuthority().equals(target.getAuthority())
        || !DocumentsContract.isTreeUri(target)) return false;
    Uri tree = DocumentsContract.buildTreeDocumentUri(
        target.getAuthority(), DocumentsContract.getTreeDocumentId(target));
    // A browser calling this provider has its own UID. Check Lilac's grant.
    long caller = android.os.Binder.clearCallingIdentity();
    try {
      for (UriPermission grant : c.getContentResolver().getPersistedUriPermissions())
        if (grant.getUri().equals(tree) && grant.isReadPermission()
            && (!write || grant.isWritePermission())) return true;
      return false;
    } finally {
      android.os.Binder.restoreCallingIdentity(caller);
    }
  }

  static Uri proxy(Context c, Uri target, String name, long size, String mime, boolean write)
      throws IOException {
    Disk.check(linked(c, target, write), "Folder access expired");
    String token = UUID.randomUUID().toString();
    SharedPreferences prefs = c.getSharedPreferences("links", 0);
    SharedPreferences.Editor edit = prefs.edit();
    purgeExpired(prefs, edit);
    org.json.JSONArray info = new org.json.JSONArray()
        .put(target.toString()).put(name).put(size).put(mime).put(write);
    edit.putString(token, (System.currentTimeMillis() + 86400000L) + ":saf:" + info).apply();
    return Uri.withAppendedPath(BASE, token);
  }

  private static final class Grant {
    final File file;
    final boolean writable;

    Uri target;
    String name, type;
    long size;

    Grant(File file, boolean writable) {
      this.file = file;
      this.writable = writable;
    }
  }

  private Grant findGrant(Uri u) {
    try {
      String key = u.toString();
      if (u.getPathSegments().size() == 1
          && Uri.withAppendedPath(BASE, u.getLastPathSegment()).equals(u))
        key = u.getLastPathSegment();
      String raw = getContext().getSharedPreferences("links", 0).getString(key, null);
      if (raw == null) return null;
      String[] info = raw.split(":", 2);
      if (info.length < 2 || Long.parseLong(info[0]) < System.currentTimeMillis()) return null;
      String rest = info[1];
      if (rest.startsWith("saf:")) {
        org.json.JSONArray metadata = new org.json.JSONArray(rest.substring(4));
        Grant g = new Grant(null, metadata.getBoolean(4));
        g.target = Uri.parse(metadata.getString(0));
        g.name = metadata.getString(1);
        g.size = metadata.getLong(2);
        g.type = metadata.getString(3);
        return linked(getContext(), g.target, false) ? g : null;
      }
      boolean writable = false;
      if (rest.startsWith("rw:")) {
        writable = true;
        rest = rest.substring(3);
      } else if (rest.startsWith("r:")) {
        rest = rest.substring(2);
      }
      File f = new File(rest);
      Disk.safe(f);
      return (writable ? (f.isFile() || !f.exists()) : f.isFile()) ? new Grant(f, writable) : null;
    } catch (Exception e) {
      return null;
    }
  }

  public boolean onCreate() {
    return true;
  }

  public String getType(Uri u) {
    Grant g = findGrant(u);
    return g == null ? null : g.target != null ? g.type : mime(g.file);
  }

  public Cursor query(Uri u, String[] cols, String sel, String[] vals, String sort) {
    Grant g = findGrant(u);
    if (g == null) return null;
    File f = g.file;
    if (cols == null) cols = new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
    MatrixCursor result = new MatrixCursor(cols);
    MatrixCursor.RowBuilder row = result.newRow();
    for (String k : cols)
      if (k.equals(OpenableColumns.DISPLAY_NAME)) row.add(f == null ? g.name : f.getName());
      else if (k.equals(OpenableColumns.SIZE)) row.add(f != null ? Long.valueOf(f.length()) : g.size < 0 ? null : Long.valueOf(g.size));
      else if (DocumentsContract.Document.COLUMN_DOCUMENT_ID.equals(k))
        row.add(u.getLastPathSegment());
      else if (DocumentsContract.Document.COLUMN_MIME_TYPE.equals(k)) row.add(f == null ? g.type : mime(f));
      else if (DocumentsContract.Document.COLUMN_LAST_MODIFIED.equals(k)) row.add(f == null ? null : f.lastModified());
      else if (DocumentsContract.Document.COLUMN_FLAGS.equals(k))
        row.add(g.writable ? DocumentsContract.Document.FLAG_SUPPORTS_WRITE : 0);
      else if (f != null && "_data".equals(k) && f.getAbsolutePath().equals(u.getPath()))
        row.add(f.getAbsolutePath());
      else row.add(null);
    return result;
  }

  public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
    Grant g = findGrant(u);
    if (g == null) throw new FileNotFoundException();
    if (g.target != null) {
      if (!"r".equals(mode) && (!g.writable || !linked(getContext(), g.target, true)))
        throw new FileNotFoundException("Read-only document");
      ParcelFileDescriptor fd = getContext().getContentResolver().openFileDescriptor(g.target, mode);
      if (fd == null) throw new FileNotFoundException("Provider unavailable");
      return fd;
    }
    if ("r".equals(mode)) {
      return ParcelFileDescriptor.open(g.file, ParcelFileDescriptor.MODE_READ_ONLY);
    }
    if (!g.writable) throw new FileNotFoundException();
    return ParcelFileDescriptor.open(g.file, ParcelFileDescriptor.parseMode(mode));
  }

  public Uri insert(Uri u, ContentValues v) {
    throw new UnsupportedOperationException();
  }

  public int update(Uri u, ContentValues v, String s, String[] a) {
    throw new UnsupportedOperationException();
  }

  public int delete(Uri u, String s, String[] a) {
    throw new UnsupportedOperationException();
  }
}
