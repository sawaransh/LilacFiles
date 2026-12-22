package in.sawaransh.lilacfiles;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.*;

// Opaque, short-lived, read-only capabilities. No user-supplied filesystem paths.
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

  static Uri grant(Context c, File f) throws IOException {
    Disk.safe(f);
    Disk.check(f.isFile() && f.canRead(), "Cannot read this file");
    SharedPreferences prefs = c.getSharedPreferences("links", 0);
    String key = UUID.randomUUID().toString();
    SharedPreferences.Editor e = prefs.edit();
    long now = System.currentTimeMillis();
    for (Map.Entry<String, ?> entry : prefs.getAll().entrySet())
      if (Long.parseLong(entry.getValue().toString().split(":", 2)[0]) < now)
        e.remove(entry.getKey());
    e.putString(key, (now + 3600000) + ":" + f.getPath()).apply();
    return Uri.parse("content://in.sawaransh.lilacfiles.read/" + key);
  }

  private File find(Uri u) {
    try {
      String[] info =
          getContext()
              .getSharedPreferences("links", 0)
              .getString(u.getLastPathSegment(), "0:")
              .split(":", 2);
      if (Long.parseLong(info[0]) < System.currentTimeMillis()) return null;
      File f = new File(info[1]);
      Disk.safe(f);
      return f.isFile() ? f : null;
    } catch (Exception e) {
      return null;
    }
  }

  public boolean onCreate() {
    return true;
  }

  public String getType(Uri u) {
    File f = find(u);
    return f == null ? null : mime(f);
  }

  public Cursor query(Uri u, String[] cols, String sel, String[] vals, String sort) {
    File f = find(u);
    if (f == null) return null;
    if (cols == null) cols = new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
    MatrixCursor result = new MatrixCursor(cols);
    MatrixCursor.RowBuilder row = result.newRow();
    for (String k : cols)
      if (k.equals(OpenableColumns.DISPLAY_NAME)) row.add(f.getName());
      else if (k.equals(OpenableColumns.SIZE)) row.add(f.length());
      else row.add(null);
    return result;
  }

  public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
    File f = find(u);
    if (f == null || !"r".equals(mode)) throw new FileNotFoundException();
    return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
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
