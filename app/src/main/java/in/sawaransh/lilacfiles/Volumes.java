package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.Context;
import android.os.Environment;
import android.os.storage.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/** The live Android mount table is authoritative. Saved shortcuts never grant file access. */
final class Volumes {
  static final class Drive {
    final File root;
    final String id, name;
    final boolean readOnly;

    Drive(File root, String id, String name, boolean readOnly) {
      this.root = root;
      this.id = id;
      this.name = name;
      this.readOnly = readOnly;
    }

    String detail() {
      return root == null ? "Disconnected" : root.getPath() + (readOnly ? " · Read only" : "");
    }
  }

  final Main m;
  volatile Map<File, Drive> mounted = Collections.emptyMap();
  int revision;
  StorageManager manager;

  Volumes(Main m) {
    this.m = m;
  }

  static Map<File, Drive> discover(Context c) {
    Map<File, Drive> result = new LinkedHashMap<>();
    try {
      for (StorageVolume volume : c.getSystemService(StorageManager.class).getStorageVolumes()) {
        try {
          boolean readOnly = Environment.MEDIA_MOUNTED_READ_ONLY.equals(volume.getState());
          if (volume.isPrimary()
              || (!readOnly && !Environment.MEDIA_MOUNTED.equals(volume.getState()))) continue;
          File dir = volume.getDirectory();
          if (dir == null || dir.getParentFile() == null) continue;
          Disk.safe(dir);
          String id = volume.getUuid();
          String name = volume.getDescription(c);
          if (name == null || name.trim().isEmpty()) name = "External storage";
          result.put(dir, new Drive(dir, id == null ? dir.getName() : id, name, readOnly));
        } catch (IOException | RuntimeException ignored) {
          /* Removed during enumeration. */
        }
      }
    } catch (RuntimeException ignored) {
      /* The system picker is still available. */
    }
    return Collections.unmodifiableMap(result);
  }

  final StorageManager.StorageVolumeCallback events =
      new StorageManager.StorageVolumeCallback() {
        @Override
        public void onStateChanged(StorageVolume v) {
          m.ui.removeCallbacks(update);
          m.ui.postDelayed(update, 180);
        }
      };
  final Runnable update = this::refresh;

  private int discovery;

  private boolean restoringTabs;

  void startInBackground() {
    listen();
    restoringTabs = true;
    refresh();
  }

  void start() {
    mounted = discover(m);
    listen();
  }

  private void listen() {
    try {
      manager = m.getSystemService(StorageManager.class);
      manager.registerStorageVolumeCallback(m.getMainExecutor(), events);
    } catch (RuntimeException e) {
      manager = null;
    }
  }

  void stop() {
    if (manager != null) manager.unregisterStorageVolumeCallback(events);
    m.ui.removeCallbacks(update);
  }

  void refresh() {
    if (m.isDestroyed() || m.isFinishing()) return;
    int ticket = ++discovery;
    boolean restore = restoringTabs;
    Map<File, Drive> original = mounted;
    m.images.execute(
        () -> {
          Map<File, Drive> next = discover(m);
          List<File> tabs = restore ? m.readTabs(next.keySet()) : null;
          m.ui.post(
              () -> {
                if (ticket != discovery
                    || m.isDestroyed()
                    || m.isFinishing()
                    || original != mounted) return;
                restoringTabs = false;
                if (restore) m.restoreTabs(tabs);
                replace(next);
                if (restore && m.all && !next.isEmpty()) BinCleanup.check(m);
              });
        });
  }

  void replace(Map<File, Drive> next) {
    if (mounted.keySet().equals(next.keySet())
        && next.values().stream()
            .allMatch(
                d -> {
                  Drive old = mounted.get(d.root);
                  return old.id.equals(d.id)
                      && old.name.equals(d.name)
                      && old.readOnly == d.readOnly;
                })) return;
    mounted = next;
    revision++;
    if (m.frame == null) return;
    boolean lost = rootFor(m.dir) == null;
    m.tabs.replaceAll(f -> rootFor(f) == null ? m.root : f);
    if (lost) {
      m.dir = m.root;
      if (m.page == 5 && m.prev == 1) m.page = 1;
      m.scrollAt = m.scrollY = 0;
      m.toast("Storage disconnected");
    }
    m.selected.removeIf(f -> rootFor(f) == null && m.page != 6);
    m.navx.past.removeIf(f -> rootFor(f) == null);
    m.navx.forward.removeIf(f -> rootFor(f) == null);
    if (m.navx.other != null && rootFor(m.navx.other) == null) m.navx.other = m.root;
    m.saveTabs();
    if (lost || m.page != 6) m.refresh();
    if (m.dialog != null && m.dialog == m.providers.locationsDialog) m.providers.locations();
  }

  static File rootFor(File primary, Collection<File> drives, File f) {
    if (f == null) return null;
    if (f.toPath().startsWith(primary.toPath())) return primary;
    for (File root : drives) if (f.toPath().startsWith(root.toPath())) return root;
    return null;
  }

  File rootFor(File f) {
    return rootFor(m.root, mounted.keySet(), f);
  }

  void move(File from, File to) throws java.io.IOException {
    File source = rootFor(from), target = rootFor(to);
    Disk.check(source != null && target != null, "Drive unavailable");
    if (source.equals(target)) Disk.transfer(from, to, true);
    else Disk.moveAcrossDrives(from, to);
  }

  boolean atRoot(File f) {
    return m.root.equals(f) || mounted.containsKey(f);
  }

  List<File> roots() {
    List<File> roots = new ArrayList<>();
    roots.add(m.root);
    roots.addAll(mounted.keySet());
    return roots;
  }

  static boolean allowed(File base, File file) throws IOException {
    return base != null
        && file.getAbsoluteFile().equals(file.getCanonicalFile())
        && Disk.inside(base, file)
        && !Disk.inside(new File(base, Disk.BIN), file);
  }

  String relative(File f) {
    File top = rootFor(f);
    if (top == null) return f.getName();
    if (top.equals(f)) return m.title(top);
    String path = top.toPath().relativize(f.toPath()).toString();
    return top.equals(m.root) ? path : m.title(top) + "/" + path;
  }

  void path(String value) {
    String text = value.trim();
    if (text.equals("/sdcard") || text.startsWith("/sdcard/")) text = m.root + text.substring(7);
    if (text.equals("~")
        || text.startsWith("~/")
        || text.startsWith("/data/data/com.termux/")
        || text.startsWith("/data/user/0/com.termux/")
        || text.equals("$HOME")
        || text.startsWith("$HOME/")) {
      m.providers.termux();
      return;
    }
    File folder = text.startsWith("/") ? new File(text) : new File(m.dir, text);
    if (m.valid(folder) && folder.isDirectory() && folder.canRead()) m.openDir(folder);
    else if (text.startsWith("/storage/") || text.startsWith("/mnt/")) m.providers.locations();
    else m.toast("Choose an accessible folder on a connected drive");
  }

  Set<String> pins() {
    return m.prefs.getStringSet("volumePins", Collections.emptySet());
  }

  List<Drive> shortcuts() {
    List<Drive> result = new ArrayList<>(mounted.values());
    Set<String> pins = new LinkedHashSet<>(pins());
    result.sort(Comparator.comparing(d -> !pins.contains(d.id)));
    for (Drive drive : result) pins.remove(drive.id);
    for (String id : pins)
      result.add(new Drive(null, id, m.prefs.getString("driveName:" + id, id), false));
    return result;
  }

  void toggle(Drive d) {
    Set<String> set = new HashSet<>(pins());
    boolean pin = set.add(d.id);
    if (!pin) set.remove(d.id);
    m.prefs
        .edit()
        .putStringSet("volumePins", set)
        .putString("driveName:" + d.id, pin ? d.name : null)
        .apply();
    revision++;
    if (m.page == 0) m.render();
    else m.side.bind();
    m.providers.locations();
  }

  void open(Drive d) {
    m.close();
    if (d.root == null || !mounted.containsKey(d.root)) {
      m.toast("Reconnect " + Shortcut.drive(m, d).name() + " to browse its files");
    } else if (!m.all || !d.root.canRead()) m.providers.connect();
    else m.openDir(d.root);
  }

  LinearLayout row(LinearLayout box, boolean manage, Drive d) {
    boolean pinned = pins().contains(d.id);
    Shortcut shortcut = Shortcut.drive(m, d);
    String name = shortcut.name();
    LinearLayout row = m.add(box, m.row());
    m.pad(row, 14, 8);
    m.touch(row, m.panel, 20, () -> open(d));
    m.put(row, m.icon(shortcut.icon(), m.accent), 24, 24, 0);
    m.gap(row, 12);
    LinearLayout text = m.put(row, m.col(), 0, WRAP, 1);
    m.add(text, m.one(name, 16, m.fg, true));
    m.add(text, m.one(d.detail(), 13, m.sub, false));
    row.setMinimumHeight(m.dp(64));
    shortcut.bind(row, manage);
    if (manage)
      m.button(
          row,
          pinned ? ic_star_fill : ic_star,
          (pinned ? "Unpin " : "Pin ") + name,
          () -> toggle(d));
    else if (pinned) m.put(row, m.icon(ic_star_fill, m.accent), 20, 20, 0);
    return row;
  }
}
