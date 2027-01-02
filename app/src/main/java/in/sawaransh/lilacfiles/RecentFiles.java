package in.sawaransh.lilacfiles;

import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;

/** Explicit opens only. Kept separate from backed-up settings and the storage index. */
final class RecentFiles {
  private static final int MAX = 200;
  private final SharedPreferences history;

  RecentFiles(Main m) {
    history = m.getSharedPreferences("recent-files", 0);
  }

  private List<File> paths() {
    List<File> files = new ArrayList<>();
    try {
      JSONArray list = new JSONArray(history.getString("paths", "[]"));
      for (int i = 0; i < list.length() && i < MAX; i++) {
        String path = list.optString(i, "");
        if (path.startsWith("/")) files.add(new File(path));
      }
    } catch (JSONException ignored) {
    }
    return files;
  }

  private void save(List<File> files) {
    JSONArray list = new JSONArray();
    for (File file : files) list.put(file.getPath());
    history.edit().putString("paths", list.toString()).apply();
  }

  void opened(File file) {
    List<File> files = paths();
    if (!files.isEmpty() && files.get(0).equals(file)) return;
    files.remove(file);
    files.add(0, file);
    if (files.size() > MAX) files.remove(MAX);
    save(files);
  }

  void forget(Set<File> removed) {
    List<File> files = paths();
    if (files.removeIf(f -> Deletion.contains(removed, f))) save(files);
  }

  // Call on a worker. Keep disconnected volumes in history, but never display stale rows.
  List<HomeIndex.Entry> read(List<File> roots, boolean hidden, int limit) {
    List<HomeIndex.Entry> rows = new ArrayList<>();
    for (File file : paths()) {
      if (Thread.currentThread().isInterrupted() || rows.size() >= limit) break;
      File base = Volumes.rootFor(roots.get(0), roots, file);
      if (base == null || (!hidden && file.getPath().contains("/."))) continue;
      try {
        if (!Volumes.allowed(base, file)) continue;
        BasicFileAttributes attrs = Files.readAttributes(file.toPath(), BasicFileAttributes.class);
        if (attrs.isRegularFile() && file.canRead())
          rows.add(new HomeIndex.Entry(file, attrs, Disk.fileKind(file)));
      } catch (IOException | SecurityException ignored) {
        // Removed, inaccessible, or disconnected while reading.
      }
    }
    return rows;
  }
}
