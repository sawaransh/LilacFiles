package in.sawaransh.lilacfiles;

import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;

/**
 * Manages both:
 * 1) Smart device recents (curated user folders + WhatsApp/Telegram received media & docs,
 *    with strict .nomedia, sticker, Sent/Private, cache, temp, and user-excluded folder filtering).
 * 2) Opened-in-Lilac history (explicitly opened files, kept separate from backed-up settings).
 */
final class RecentFiles {
  static final String MODE_KEY = "recentMode"; // 0 = Smart recent (default), 1 = Opened in Lilac
  static final String EXCLUDED_KEY = "recentExcludedFolders";
  private static final int MAX_HISTORY = 200;
  private static final int MAX_SMART_SCAN = 4000;
  private static final int MAX_SMART_DEPTH = 4;

  private static final String[] USER_ROOTS = {
    "Download",
    "Downloads",
    "DCIM",
    "Pictures",
    "Documents",
    "Movies",
    "Music",
    "Recordings",
    "Audiobooks"
  };

  private static final String[] MESSENGER_ROOTS = {
    "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images",
    "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video",
    "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents",
    "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio",
    "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Images",
    "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Video",
    "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Documents",
    "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Audio",
    "WhatsApp/Media/WhatsApp Images",
    "WhatsApp/Media/WhatsApp Video",
    "WhatsApp/Media/WhatsApp Documents",
    "WhatsApp/Media/WhatsApp Audio",
    "Telegram/Telegram Images",
    "Telegram/Telegram Video",
    "Telegram/Telegram Documents",
    "Telegram/Telegram Audio",
    "Android/media/org.telegram.messenger/Telegram/Telegram Images",
    "Android/media/org.telegram.messenger/Telegram/Telegram Video",
    "Android/media/org.telegram.messenger/Telegram/Telegram Documents",
    "Android/media/org.telegram.messenger/Telegram/Telegram Audio"
  };

  private static final Set<String> JUNK_DIRS =
      new HashSet<>(
          Arrays.asList(
              ".thumbnails",
              "thumbnails",
              "thumbs",
              "cache",
              ".cache",
              "temp",
              "tmp",
              ".trash",
              ".trash-storage",
              ".recycle",
              "sent",
              "private",
              "stickers",
              "whatsapp stickers",
              "whatsapp business stickers",
              "whatsapp animated gifs",
              "whatsapp business animated gifs",
              "whatsapp profile photos",
              "whatsapp business profile photos",
              "whatsapp voice notes",
              "whatsapp business voice notes",
              ".statuses",
              "statuses",
              ".shared",
              ".links",
              "backups",
              "databases",
              "avatars",
              "emojis",
              "custom_stickers",
              "voice notes"));

  private static final Set<String> JUNK_EXTS =
      new HashSet<>(
          Arrays.asList(
              "tmp",
              "temp",
              "crdownload",
              "part",
              "partial",
              "download",
              "nomedia",
              "log",
              "bak",
              "old",
              "db",
              "db-wal",
              "db-shm",
              "sqlite",
              "sqlite3",
              "journal",
              "lck",
              "lock",
              "thumbdata",
              "crypt",
              "crypt12",
              "crypt14",
              "crypt15",
              "exo"));

  private final Main m;
  private final SharedPreferences history;

  RecentFiles(Main m) {
    this.m = m;
    history = m.getSharedPreferences("recent-files", 0);
  }

  boolean isSmartDefault() {
    return m.prefs.getInt(MODE_KEY, 0) == 0;
  }

  void setSmartDefault(boolean smart) {
    m.prefs.edit().putInt(MODE_KEY, smart ? 0 : 1).apply();
  }

  List<String> excludedFolders() {
    List<String> out = new ArrayList<>();
    try {
      JSONArray arr = new JSONArray(m.prefs.getString(EXCLUDED_KEY, "[]"));
      for (int i = 0; i < arr.length(); i++) {
        String p = arr.optString(i, "");
        if (!p.isEmpty()) out.add(p);
      }
    } catch (JSONException ignored) {
    }
    return out;
  }

  void excludeFolder(File folder) {
    if (folder == null) return;
    String path = folder.getPath();
    List<String> list = excludedFolders();
    if (!list.contains(path)) {
      list.add(path);
      saveExcluded(list);
    }
  }

  void unexcludeFolder(String path) {
    List<String> list = excludedFolders();
    if (list.remove(path)) saveExcluded(list);
  }

  void clearExcluded() {
    saveExcluded(Collections.emptyList());
  }

  private void saveExcluded(List<String> list) {
    JSONArray arr = new JSONArray();
    for (String p : list) arr.put(p);
    m.prefs.edit().putString(EXCLUDED_KEY, arr.toString()).apply();
  }

  private List<File> paths() {
    List<File> files = new ArrayList<>();
    try {
      JSONArray list = new JSONArray(history.getString("paths", "[]"));
      for (int i = 0; i < list.length() && i < MAX_HISTORY; i++) {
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
    if (files.size() > MAX_HISTORY) files.remove(MAX_HISTORY);
    save(files);
  }

  void forget(Set<File> removed) {
    List<File> files = paths();
    if (files.removeIf(f -> Deletion.contains(removed, f))) save(files);
  }

  // Call on a worker. Reads either Smart device recents or Opened-in-Lilac history.
  List<HomeIndex.Entry> readHome(List<File> roots, boolean hidden, int limit) {
    return isSmartDefault()
        ? readSmart(roots, hidden, limit)
        : read(roots, hidden, limit);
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

  // Call on a worker. Scans curated user folders + WhatsApp/Telegram received folders while
  // filtering out stickers, Sent/Private, .nomedia folders, caches, temp files, and hidden folders.
  List<HomeIndex.Entry> readSmart(List<File> roots, boolean hidden, int limit) {
    int cap = Math.max(1, Math.min(limit, 150));
    List<String> excluded = excludedFolders();
    PriorityQueue<HomeIndex.Entry> top =
        new PriorityQueue<>(cap + 1, Comparator.comparingLong(e -> e.time));
    Set<String> seen = new HashSet<>();
    int[] scanned = {0};

    for (File base : roots) {
      if (Thread.currentThread().isInterrupted() || base == null || !base.isDirectory()) continue;
      for (String rel : USER_ROOTS) {
        if (scanned[0] >= MAX_SMART_SCAN || Thread.currentThread().isInterrupted()) break;
        File dir = new File(base, rel);
        if (dir.isDirectory()) {
          walkSmart(base, dir, 0, false, hidden, excluded, top, cap, seen, scanned);
        }
      }
      for (String rel : MESSENGER_ROOTS) {
        if (scanned[0] >= MAX_SMART_SCAN || Thread.currentThread().isInterrupted()) break;
        File dir = new File(base, rel);
        if (dir.isDirectory()) {
          walkSmart(base, dir, 0, true, hidden, excluded, top, cap, seen, scanned);
        }
      }
    }

    // Also blend in files explicitly opened in Lilac (unless their folder was excluded).
    for (HomeIndex.Entry entry : read(roots, hidden, Math.min(30, cap))) {
      if (isExcluded(entry.file.getParentFile(), excluded)) continue;
      if (seen.add(entry.file.getPath())) {
        offer(top, entry, cap);
      }
    }

    List<HomeIndex.Entry> result = new ArrayList<>(top);
    result.sort((a, b) -> Long.compare(b.time, a.time));
    return result;
  }

  private void walkSmart(
      File base,
      File dir,
      int depth,
      boolean messenger,
      boolean hidden,
      List<String> excluded,
      PriorityQueue<HomeIndex.Entry> top,
      int cap,
      Set<String> seen,
      int[] scanned) {
    if (depth > (messenger ? 1 : MAX_SMART_DEPTH)
        || scanned[0] >= MAX_SMART_SCAN
        || Thread.currentThread().isInterrupted()) return;
    if (isExcluded(dir, excluded)) return;
    String dirName = dir.getName();
    if (depth > 0) {
      if (dirName.equalsIgnoreCase(Disk.BIN)) return;
      if (!hidden && dirName.startsWith(".")) return;
      if (JUNK_DIRS.contains(dirName.toLowerCase(Locale.ROOT))) return;
      if (new File(dir, ".nomedia").exists()) return;
    }

    List<File> subdirs = null;
    try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir.toPath())) {
      for (Path p : stream) {
        if (scanned[0] >= MAX_SMART_SCAN || Thread.currentThread().isInterrupted()) break;
        scanned[0]++;
        File f = p.toFile();
        String name = f.getName();
        if (name.startsWith(".") || name.equalsIgnoreCase(Disk.BIN)) continue;
        try {
          BasicFileAttributes attrs =
              Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
          if (attrs.isDirectory()) {
            String low = name.toLowerCase(Locale.ROOT);
            if (!JUNK_DIRS.contains(low)) {
              if (subdirs == null) subdirs = new ArrayList<>();
              subdirs.add(f);
            }
            continue;
          }
          if (!attrs.isRegularFile() || attrs.size() <= 0) continue;
          if (!isAppropriateFile(f, attrs.size(), messenger)) continue;
          if (seen.add(f.getPath())) {
            offer(top, new HomeIndex.Entry(f, attrs, Disk.fileKind(f)), cap);
          }
        } catch (IOException | SecurityException ignored) {
        }
      }
    } catch (IOException | DirectoryIteratorException | SecurityException ignored) {
    }

    if (subdirs != null) {
      for (File sub : subdirs) {
        if (scanned[0] >= MAX_SMART_SCAN || Thread.currentThread().isInterrupted()) break;
        walkSmart(base, sub, depth + 1, messenger, hidden, excluded, top, cap, seen, scanned);
      }
    }
  }

  private static boolean isAppropriateFile(File f, long size, boolean messenger) {
    String ext = Disk.ext(f);
    if (ext.isEmpty() || JUNK_EXTS.contains(ext) || ext.startsWith("crypt")) return false;
    if (messenger) {
      // WhatsApp/Telegram stickers are .webp and voice notes are .opus; skip those junk types.
      if (ext.equals("webp") || ext.equals("opus")) return false;
      // Skip tiny messenger thumbnails/icons under 8 KB for images.
      if (Disk.fileKind(f) == 0 && size < 8 * 1024) return false;
    }
    int kind = Disk.fileKind(f);
    // Keep Photos/Screenshots (0), Videos (1), Audio (2), Documents (3), Archives (4), APKs (5),
    // plus readable text/code files. Skip unknown binary/system files (kind 6).
    return kind <= 5 || DocumentActivity.textFile(f);
  }

  private static boolean isExcluded(File dir, List<String> excluded) {
    if (dir == null || excluded.isEmpty()) return false;
    String path = dir.getPath();
    for (String ex : excluded) {
      if (path.equals(ex) || path.startsWith(ex + File.separator)) return true;
    }
    return false;
  }

  private static void offer(PriorityQueue<HomeIndex.Entry> top, HomeIndex.Entry entry, int cap) {
    if (top.size() < cap) {
      top.offer(entry);
    } else if (entry.time > top.peek().time) {
      top.poll();
      top.offer(entry);
    }
  }
}
