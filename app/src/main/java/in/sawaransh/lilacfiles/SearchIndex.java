package in.sawaransh.lilacfiles;

import android.util.AtomicFile;
import java.io.*;
import java.util.*;

/** A disposable, app-private metadata snapshot. Never index Bin contents or follow links. */
final class SearchIndex {
  final List<Item> items = new ArrayList<>();
  static final long DAY = 86400000L;
  static final String[] labels = {
    "All files", "Large files", "Old downloads", "APK installers", "Empty files"
  };
  static final String[] descriptions = {
    "",
    "100 MB or larger",
    "Downloads older than 90 days",
    "Android installation packages",
    "Zero bytes"
  };
  final long[] totals = new long[labels.length];
  final int[] counts = new int[labels.length];
  final long now = System.currentTimeMillis();

  static final class Item {
    final String path;
    final long size, time;
    final int kind;

    Item(String path, long size, long time, int kind) {
      this.path = path;
      this.size = size;
      this.time = time;
      this.kind = kind;
    }

    boolean category(int n, long now) {
      if (n == 0) return true;
      if (kind < 0) return false;
      switch (n) {
        case 1:
          return size >= 100000000;
        case 2:
          return time > 0
              && time < now - 90 * DAY
              && (path.regionMatches(true, 0, "Download/", 0, 9)
                  || path.regionMatches(true, 0, "Downloads/", 0, 10));
        case 3:
          return kind == 5;
        case 4:
          return size == 0;
        default:
          return false;
      }
    }
  }

  void ensureCapacity(int count) {
    if (count > 0) ((ArrayList<Item>) items).ensureCapacity(count);
  }

  private static boolean unsafePath(String path) {
    if (path == null || path.isEmpty() || path.charAt(0) == '/') return true;
    int len = path.length();
    if (path.equals("..")
        || (len >= 3 && path.startsWith("../"))
        || (len >= 3 && path.endsWith("/.."))) return true;
    return path.indexOf("/../") >= 0;
  }

  void add(Item item) {
    items.add(item);
    for (int i = 1; i < labels.length; i++)
      if (item.category(i, now)) {
        counts[i]++;
        totals[i] += item.size;
      }
  }

  // Zero means unrestricted. Folders have kind -1 in the index.
  static final int FOLDERS = 1 << 7;

  void search(
      File root,
      File scope,
      boolean recursive,
      String query,
      int types,
      long min,
      int days,
      int preset,
      List<File> out,
      Map<File, Long> meta,
      Set<File> dirs,
      int mode) {
    search(root,scope,recursive,query,types,min,days,preset,out,meta,dirs,mode,null);
  }

  void search(File root, File scope, boolean recursive, String query, int types, long min,
      int days, int preset, List<File> out, Map<File,Long> meta, Set<File> dirs,
      int mode, Map<File,Long> folderBytes) {
    String prefix =
        root.equals(scope) ? "" : scope.getPath().substring(root.getPath().length() + 1) + "/";
    // Tag queries already supply a list of matching paths, including folders.
    String[] words =
        query.startsWith("tag:")
            ? new String[0]
            : query.toLowerCase(Locale.ROOT).trim().split("\\s+");
    long since = System.currentTimeMillis() - days * DAY;
    outer:
    for (Item i : items) {
      if (Thread.currentThread().isInterrupted()) return;
      if (!i.path.startsWith(prefix)
          || (!recursive && i.path.indexOf('/', prefix.length()) >= 0)
          || (types != 0 && (types & (i.kind < 0 ? FOLDERS : 1 << i.kind)) == 0)
          || i.size < min
          || (days > 0 && i.time < since)
          || !i.category(preset, now)
          || (i.kind < 0 && (min > 0 || query.isEmpty() && (types & FOLDERS) == 0))) continue;
      String path = i.path.toLowerCase(Locale.ROOT);
      int slash = path.lastIndexOf('/');
      for (String word : words) {
        if (word.startsWith("ext:")) {
          if (i.kind < 0 || !path.endsWith("." + word.substring(4))) continue outer;
        } else if (word.startsWith("in:")) {
          if (slash < 0 || !path.substring(0, slash).contains(word.substring(3))) continue outer;
        } else if (path.indexOf(word, slash + 1) < 0) continue outer;
      }
      File f = new File(root, i.path);
      out.add(f);
      if (i.kind < 0) dirs.add(f);
      else if (folderBytes != null) folderBytes.merge(f.getParentFile(),i.size,Long::sum);
      if (mode == 1 || mode == 2) meta.put(f, mode == 1 ? i.time : i.size);
    }
  }

  void save(File cache, File base, boolean hidden, boolean limited) {
    AtomicFile file = new AtomicFile(cache);
    FileOutputStream stream = null;
    try {
      stream = file.startWrite();
      DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stream, 65536));
      out.writeUTF(base.getPath());
      out.writeBoolean(hidden);
      out.writeBoolean(limited);
      out.writeInt(items.size());
      for (Item i : items) {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        out.writeUTF(i.path);
        out.writeLong(i.size);
        out.writeLong(i.time);
        out.writeByte(i.kind);
      }
      out.flush();
      file.finishWrite(stream);
    } catch (IOException e) {
      if (stream != null) file.failWrite(stream);
    }
  }

  static HomeIndex.Result read(File cache, File base, boolean hidden) {
    if (!cache.isFile() || System.currentTimeMillis() - cache.lastModified() > 7 * DAY) return null;
    try (DataInputStream in =
        new DataInputStream(new BufferedInputStream(new AtomicFile(cache).openRead(), 65536))) {
      if (!base.getPath().equals(in.readUTF()) || hidden != in.readBoolean()) return null;
      HomeIndex.Result result = new HomeIndex.Result();
      result.limited = in.readBoolean();
      int count = in.readInt();
      if (count < 0 || count > 60000) return null;
      result.index.ensureCapacity(count);
      for (int j = 0; j < count; j++) {
        String path = in.readUTF();
        if (unsafePath(path) || Thread.currentThread().isInterrupted()) return null;
        long size = in.readLong(), time = in.readLong();
        int kind = in.readByte();
        result.index.add(new Item(path, size, time, kind));
        if (kind >= 0) result.acceptLazy(base, path, time, size, kind);
      }
      result.free = base.getUsableSpace();
      result.total = Math.max(1, base.getTotalSpace());
      return result;
    } catch (IOException e) {
      return null;
    }
  }
}
