package in.sawaransh.lilacfiles;

import static android.hardware.biometrics.BiometricManager.Authenticators.*;
import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.hardware.biometrics.*;
import android.os.CancellationSignal;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

final class Secure {
  final Main m;
  volatile boolean unlocked;

  Secure(Main m) {
    this.m = m;
  }

  File folder() {
    File base = m.getFilesDir();
    try {
      base = base.getCanonicalFile();
    } catch (IOException ignored) { // Disk.safe will reject unresolved paths.
    }
    return new File(base, "Secure");
  }

  private File current;
  GridView grid;
  private int filter = -1;
  private boolean newest;
  private java.util.concurrent.Future<?> pending;
  private final Map<File, Integer> positions = new HashMap<>();

  private void cancelScan() {
    if (pending != null) pending.cancel(true);
    pending = null;
    grid = null;
  }

  void reset() {
    cancelScan();
    positions.clear();
    filter = -1;
    unlocked = false;
    current = null;
  }

  boolean up() {
    if (!unlocked || current == null) return false;
    if (filter != -1) {
      filter = -1;
      m.render();
      return true;
    }
    if (current.equals(folder())) return false;
    current = current.getParentFile();
    m.render();
    return true;
  }

  void lock() {
    reset();
    if (m.page == 6) {
      m.close();
      m.render();
    }
  }

  CancellationSignal prompt;

  boolean biometrics() {
    return m.navx.pref("secureBiometric", false);
  }

  void cancelPrompt() {
    if (prompt != null) prompt.cancel();
    prompt = null;
  }

  void authenticate(int methods, String title, Runnable success) {
    if (prompt != null) return;
    if (!m.getSystemService(KeyguardManager.class).isDeviceSecure()) {
      m.toast("Set a device PIN, password or pattern first");
      return;
    }
    CancellationSignal request = prompt = new CancellationSignal();
    try {
      new BiometricPrompt.Builder(m)
          .setTitle(title)
          .setAllowedAuthenticators(methods)
          .build()
          .authenticate(
              request,
              m.getMainExecutor(),
              new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                  if (prompt != request) return;
                  prompt = null;
                  if (!m.isFinishing() && !m.isDestroyed() && !m.paused) success.run();
                }

                @Override
                public void onAuthenticationError(int code, CharSequence message) {
                  if (prompt != request) return;
                  prompt = null;
                  if (code != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                      && code != BiometricPrompt.BIOMETRIC_ERROR_CANCELED)
                    m.toast(message.toString());
                }
              });
    } catch (RuntimeException e) {
      prompt = null;
      m.toast("Screen lock unavailable. Check device security settings.");
    }
  }

  void unlock() {
    boolean available =
        biometrics()
            && m.getSystemService(BiometricManager.class).canAuthenticate(BIOMETRIC_STRONG)
                == BiometricManager.BIOMETRIC_SUCCESS;
    authenticate(
        DEVICE_CREDENTIAL | (available ? BIOMETRIC_STRONG : 0),
        "Unlock Secure",
        () -> {
          if (m.page == 6) {
            unlocked = true;
            m.render();
            reveal(m.body, 0, 12);
          }
        });
  }

  void setup(boolean biometric) {
    try {
      m.startActivity(
          biometric
              ? new Intent(Settings.ACTION_BIOMETRIC_ENROLL)
                  .putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, BIOMETRIC_STRONG)
              : new Intent("android.app.action.SET_NEW_PASSWORD"));
    } catch (ActivityNotFoundException | SecurityException e) {
      try {
        m.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
      } catch (RuntimeException ignored) {
        m.toast("Open Security in Android settings");
      }
    }
  }

  void settings(Preferences ui) {
    boolean enabled = biometrics();
    ui.group("Unlock methods");
    ui.item(
        ic_fingerprint,
        "Biometric unlock · " + (enabled ? "On" : "Off"),
        1,
        () -> {
          if (!enabled
              && m.getSystemService(BiometricManager.class).canAuthenticate(BIOMETRIC_STRONG)
                  != BiometricManager.BIOMETRIC_SUCCESS) {
            setup(true);
            return;
          }
          authenticate(
              DEVICE_CREDENTIAL,
              "Confirm unlock settings",
              () -> {
                m.prefs.edit().putBoolean("secureBiometric", !enabled).apply();
                if (ui.owner != null && ui.screen == 13) ui.show(13);
              });
        });
    ui.item(ic_settings, "Manage fingerprints & biometrics", 2, () -> setup(true));
    m.hint(
        ui.box,
        "Use an enrolled fingerprint or another strong biometric supported by your phone. Confirm"
            + " your screen lock to change this option.");
    ui.group("Backup lock");
    ui.item(ic_lock_fill, "Set or change screen lock", 3, () -> setup(false));
    m.hint(
        ui.box,
        "Your phone’s PIN, pattern or password also unlocks Secure if biometrics fail. Changing"
            + " this lock affects the entire device. Secure locks when you leave.");
  }

  void move(List<File> selection) {
    List<File> items = m.top(new ArrayList<>(new LinkedHashSet<>(selection)));
    if (items.isEmpty()) return;
    if (!m.getSystemService(KeyguardManager.class).isDeviceSecure()) {
      m.toast("Set a device PIN, password or pattern first");
      return;
    }
    String count = items.size() == 1 ? "1 item" : items.size() + " items";
    m.confirm("Move " + count + " to Secure?",
        "Originals will leave shared storage. Unlock Secure to restore them before uninstalling Lilac or clearing app data.",
        "Move", () -> m.transfer("Moving to Secure", () -> {
          moveItems(items);
          return "Moved " + count + " to Secure";
        }, null));
  }

  void moveItems(List<File> items) throws IOException {
    File base = folder();
    Disk.check(m.getSystemService(KeyguardManager.class).isDeviceSecure(), "Set a screen lock first");
    Disk.safe(base);
    Disk.check(base.isDirectory() || base.mkdir(), "Secure folder unavailable");
    for (File f : items) {
      Disk.check(m.all && m.valid(f) && !m.volumes.atRoot(f) && f.exists(), "Source unavailable");
    }
    MediaUpdates media = new MediaUpdates();
    Set<File> removed = new HashSet<>();
    try {
      int done = 0;
      for (File f : items) {
        Disk.checkpoint(0);
        File target = Disk.unique(base, f.getName());
        // Persist before deleting any source. The private top-level name can differ
        // from the public name when two imports have the same filename.
        Disk.check(origins().edit().putString(target.getName(), f.getAbsolutePath()).commit(),
            "Could not save the original location");
        try {
          Disk.moveAcrossDrives(f, target);
        } finally {
          if (!target.exists()) forgetOrigin(target);
          if (target.exists()) media.add(f, target);
          if (!f.exists()) removed.add(f);
        }
        if (Disk.monitor.get() != null) Disk.monitor.get().progress(++done, items.size());
      }
    } finally {
      media.publish(m, false);
      if (!removed.isEmpty()) m.ui.post(() -> {
        m.homeIndex.invalidate();
        if (m.homeIndex.result != null)
          m.homeIndex.result.recent.removeIf(entry -> Deletion.contains(removed, entry.file));
        Set<String> stars = m.stars();
        if (stars.removeIf(path -> Deletion.contains(removed, new File(path))))
          m.prefs.edit().putStringSet("stars", stars).apply();
        m.homeIndex.worker.execute(() -> {
          for (String suffix : new String[] {"", "-h"}) {
            new android.util.AtomicFile(new File(m.getCacheDir(), "search-v1" + suffix)).delete();
            new android.util.AtomicFile(new File(m.getFilesDir(), "home-v1" + suffix)).delete();
          }
        });
      });
    }
  }

  boolean privateEntry(File f) {
    try {
      Disk.safe(f);
      return !f.equals(folder()) && Disk.inside(folder(), f) && (f.isFile() || f.isDirectory());
    } catch (IOException | SecurityException e) {
      return false;
    }
  }

  // Separate from user preferences so locations never enter settings exports.
  SharedPreferences origins() {
    return m.getSharedPreferences("secure-origins", Context.MODE_PRIVATE);
  }

  void forgetOrigin(File item) {
    if (folder().equals(item.getParentFile())) origins().edit().remove(item.getName()).apply();
  }

  File original(File item) {
    if (!unlocked || m.page != 6 || !privateEntry(item)) return null;
    java.nio.file.Path path = folder().toPath().relativize(item.toPath());
    String source = origins().getString(path.getName(0).toString(), null);
    if (source == null) return null;
    File result = new File(source);
    for (int i = 1; i < path.getNameCount(); i++) result = new File(result, path.getName(i).toString());
    return result;
  }

  private void confirmRestore(File item, File original) {
    if (!unlocked || m.page != 6 || !privateEntry(item)) return;
    m.confirm("Restore to original location?",
        original.getPath() + "\n\nThis item will leave Secure. Existing files will be kept.",
        "Restore", () -> {
          if (!original.equals(original(item))) return;
          moveOut(item, original, true);
        });
    m.dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  }

  private void moveOut(File item, File destination, boolean restore) {
    if (!unlocked || m.page != 6 || !privateEntry(item)) return;
    remember();
    m.transfer(restore ? "Restoring from Secure" : "Moving from Secure", () -> {
      File target = export(item, destination, restore);
      return (restore ? "Restored " : "Moved ") + target.getName();
    }, null);
  }

  File export(File item, File destination, boolean restore) throws IOException {
    File parent = destination.getParentFile();
    Disk.check(unlocked && m.page == 6 && privateEntry(item), "Unlock Secure first");
    Disk.check(m.all && parent != null && m.valid(parent) && m.valid(destination),
        "Storage unavailable. Reconnect the drive or choose another folder.");
    Disk.safe(parent);
    Disk.check(parent.isDirectory() || (restore && parent.mkdirs()), "Folder unavailable");
    File target = Disk.unique(parent, destination.getName());
    Disk.check(m.valid(target), "Destination unavailable");
    Disk.moveAcrossDrives(item, target);
    forgetOrigin(item);
    MediaUpdates media = new MediaUpdates();
    media.add(null, target);
    media.publish(m);
    return target;
  }

  void actions(File f) {
    if (!unlocked || !privateEntry(f)) return;
    LinearLayout sheet = m.sheet(f.getName());
    m.dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    if (f.isFile()) {
      m.hint(sheet, m.size(f.length()));
      if (canPreview(f))
        m.option(sheet, ic_visibility, "View privately", () -> new SecurePreview(m, f).open());
    }
    File source = original(f);
    if (source != null)
      m.option(sheet, ic_history, "Restore to original location", () -> confirmRestore(f, source));
    m.option(sheet, ic_drive_file_move, "Move to folder…", () ->
        Folders.choose(m, "Move out of Secure", "Move here",
            dest -> moveOut(f, new File(dest, f.getName()), false)));
    m.option(sheet, ic_content_copy, "Copy to folder…", () ->
        Folders.choose(m, "Copy out of Secure", "Copy here", dest -> {
          if (!unlocked || !privateEntry(f) || !m.valid(dest)) return;
          m.transfer("Copying from Secure", () -> {
            File target = Disk.unique(dest, f.getName());
            Disk.transfer(f, target, false);
            MediaUpdates media = new MediaUpdates();
            media.add(null, target);
            media.publish(m);
            return "Copied to " + m.title(dest);
          }, null);
        }));
    m.option(sheet, ic_delete_forever, "Delete private copy", () -> {
      m.confirm("Delete private copy?", f.getName() + (f.isDirectory() ? " and all its contents" : ""),
          "Delete", () -> m.startDeletion(Collections.singletonList(f), true, true));
      m.dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    });
  }

  private boolean canPreview(File file) {
    return Disk.fileKind(file) <= 2 || DocumentActivity.textFile(file)
        || Disk.ext(file).equals("pdf") || OfficeLayout.supports(file)
        || Disk.ext(file).matches("zip|jar|cbz|apk");
  }

  void open(File file) {
    if (!unlocked || m.page != 6 || !privateEntry(file)) return;
    if (file.isDirectory()) {
      remember();
      current = file;
      filter = -1;
      m.render();
    } else if (canPreview(file)) new SecurePreview(m, file).open();
    else actions(file);
  }

  private void remember() {
    if (grid != null && filter < 0) positions.put(current, grid.getFirstVisiblePosition());
  }

  // Private thumbnails stay in the attached cell only, never in Browse's cache.
  java.util.concurrent.Future<?> thumbnail(ImageView image, File file, int kind) {
    GridView owner = grid;
    Object request = new Object();
    image.setTag(request);
    int w = Math.min(640, Math.max(m.dp(64), image.getWidth()));
    int h = Math.min(640, Math.max(m.dp(48), image.getHeight()));
    return m.thumbs.submit(() -> {
      try {
        if (!privateEntry(file)) return;
        android.util.Size size = new android.util.Size(w, h);
        android.graphics.Bitmap bitmap =
            kind == 0
                ? PreviewFrame.photo(file, size)
                : kind == 1
                    ? PreviewFrame.video(file, size)
                    : kind == 2
                        ? AudioTags.thumbnail(file, Math.max(256, Math.max(w, h)))
                        : DocumentThumbs.render(file, size);
        if (bitmap == null) return;
        m.ui.post(() -> {
          if (!unlocked || owner != grid || image.getTag() != request || m.isDestroyed()) return;
          image.setScaleType(ImageView.ScaleType.CENTER_CROP);
          image.clearColorFilter();
          m.pad(image, 0, 0);
          image.setImageBitmap(bitmap);
          Motion.fade(image);
        });
      } catch (IOException | RuntimeException | OutOfMemoryError unavailable) {
        // Keep the type icon when a preview cannot be decoded.
      }
    });
  }

  private void reveal(View view, int x, int y) {
    if (!Motion.enabled()) return;
    view.animate().cancel();
    view.setAlpha(.55f);
    view.setTranslationX(m.dp(x));
    view.setTranslationY(m.dp(y));
    view.animate().alpha(1).translationX(0).translationY(0)
        .setDuration(190).setInterpolator(Motion.EASE).start();
  }

  void show() {
    cancelScan();
    LinearLayout h = m.add(m.frame, m.row());
    m.pad(h, 10, m.side.shortWindow() ? 1 : 6);
    if (unlocked && (current == null || !privateEntry(current) || !current.isDirectory()))
      current = folder();
    boolean nested = unlocked && !current.equals(folder());
    if (nested || filter >= 0) {
      m.tonalButton(h, ic_arrow_back, "Up", this::up, true);
      m.gap(h, 8);
    }
    String title = filter >= 0 ? m.kinds[filter] : nested ? current.getName() : "Secure";
    m.put(h, m.one(title, 21, m.fg, true), 0, WRAP, 1);
    LinearLayout box = m.body = m.col();
    if (!unlocked) {
      ScrollView sc = m.put(m.frame, new ScrollView(m), MATCH, 0, 1);
      sc.setFillViewport(true);
      m.dockMotion.watch(sc);
      sc.addView(box);
      m.pad(box, 24, 16);
      box.setGravity(Gravity.CENTER);
      ImageView v = m.put(box, m.icon(ic_lock_fill, m.onChip), 80, 80, 0);
      v.setBackground(m.shape(m.chip, 40));
      m.pad(v, 22, 22);
      m.gap(box, 18);
      m.add(box, m.label("Secure folder", 23, m.fg, true)).setGravity(Gravity.CENTER);
      TextView text = m.add(box, m.label("Unlock with your device screen lock.", 15, m.sub, false));
      m.pad(text, 8, 14);
      text.setGravity(Gravity.CENTER);
      m.put(box, m.pill(ic_fingerprint, "Unlock", m.accent, m.onAccent, this::unlock), WRAP, WRAP, 0);
      return;
    }

    m.grid = m.prefs.getBoolean("grid", false);
    LinearLayout actions = m.actionGroup(h);
    m.button(actions, ic_folder_open, "Browse files", () -> Folders.importToSecure(m));
    m.button(actions, m.grid ? ic_view_list : ic_grid_view, m.grid ? "List view" : "Grid view",
        () -> {
          remember();
          m.prefs.edit().putBoolean("grid", !m.grid).apply();
          m.render();
        });
    m.button(actions, ic_lock_fill, "Lock now", this::lock);
    m.put(m.frame, box, MATCH, 0, 1);
    m.pad(box, 10, 0);
    LinearLayout controls = m.add(box, m.row());
    HorizontalScrollView scroll = m.put(controls, new HorizontalScrollView(m), 0, 52, 1);
    scroll.setHorizontalScrollBarEnabled(false);
    LinearLayout chips = m.row();
    scroll.addView(chips);
    for (int i = -1; i < m.kinds.length; i++) {
      int kind = i;
      boolean active = filter == kind;
      String label = kind < 0 ? "All" : m.kinds[kind];
      LinearLayout chip = m.pill(kind < 0 ? ic_folder_fill : m.symbols[kind], label,
          active ? m.chip : m.panel, active ? m.onChip : m.sub, () -> {
            if (kind == filter) return;
            remember();
            filter = kind;
            m.render();
          });
      chip.setSelected(active);
      m.put(chips, chip, WRAP, 48, 0);
      m.gap(chips, 6);
      if (active) scroll.post(() -> scroll.scrollTo(chip.getLeft() - m.dp(12), 0));
    }
    m.button(controls, ic_sort, newest ? "Sort by name" : "Newest first", () -> {
      newest = !newest;
      positions.clear();
      m.render();
      m.toast(newest ? "Newest first" : "Name A–Z");
    });
    m.gap(box, 8);
    GridView list = grid = m.put(box, new GridView(m), MATCH, 0, 1);
    list.setSelector(android.R.color.transparent);
    list.setVerticalScrollBarEnabled(false);
    m.configureGrid(list);
    m.dockMotion.watch(list);
    TextView status = m.put(box, m.label("Loading…", 15, m.sub, false), MATCH, 0, 1);
    status.setGravity(Gravity.CENTER);
    list.setEmptyView(status);
    File directory = current;
    int kind = filter;
    boolean byDate = newest;
    boolean tiles = m.grid;
    pending = m.scan.submit(() -> {
      List<File> files = new ArrayList<>();
      Map<File, Long> dates = new HashMap<>();
      Set<File> dirs = new HashSet<>();
      Deque<File> todo = new ArrayDeque<>();
      todo.add(directory);
      while (!todo.isEmpty()) {
        File[] children = todo.removeFirst().listFiles();
        if (children == null) continue;
        for (File file : children) {
          if (Thread.currentThread().isInterrupted()) return;
          if (java.nio.file.Files.isSymbolicLink(file.toPath())) continue;
          if (file.isDirectory()) {
            if (kind >= 0) {
              todo.add(file);
              continue;
            }
            dirs.add(file);
          } else if (kind >= 0 && Disk.fileKind(file) != kind) continue;
          files.add(file);
          if (byDate) dates.put(file, file.lastModified());
        }
      }
      Comparator<File> order = Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER);
      if (byDate) order = Comparator.<File>comparingLong(dates::get).reversed().thenComparing(order);
      files.sort(Comparator.<File, Boolean>comparing(f -> !dirs.contains(f)).thenComparing(order));
      m.ui.post(() -> {
        if (!unlocked || grid != list || m.isDestroyed()) return;
        status.setText(kind >= 0 ? "No matching files" : "Empty folder");
        list.setAdapter(new BaseAdapter() {
          public int getCount() { return files.size(); }
          public File getItem(int position) { return files.get(position); }
          public long getItemId(int position) { return position; }
          public View getView(int position, View recycled, ViewGroup parent) {
            FileCell cell = recycled instanceof FileCell ? (FileCell) recycled
                : new FileCell(m, tiles, false);
            return cell.bind(getItem(position));
          }
        });
        if (kind < 0) list.setSelection(positions.getOrDefault(directory, 0));
        reveal(list, 10, 0);
      });
    });
  }
}
