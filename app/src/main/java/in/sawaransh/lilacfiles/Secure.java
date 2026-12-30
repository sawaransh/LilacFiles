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
  boolean unlocked;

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

  void reset() {
    unlocked = false;
    current = null;
  }

  boolean up() {
    if (!unlocked || current == null || current.equals(folder())) return false;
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
        "Originals will leave shared storage. Unlock Secure to copy them back out before uninstalling Lilac or clearing app data.",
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
        try {
          Disk.moveAcrossDrives(f, target);
        } finally {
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

  void actions(File f) {
    if (!unlocked || !privateEntry(f)) return;
    LinearLayout sheet = m.sheet(f.getName());
    m.dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    if (f.isFile()) {
      m.hint(sheet, m.size(f.length()));
      if (Disk.fileKind(f) <= 1)
        m.option(sheet, ic_visibility, "View privately", () -> new SecurePreview(m, f).open());
    }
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

  void show() {
    LinearLayout h = m.add(m.frame, m.row());
    m.pad(h, 16, 6);
    if (unlocked && (current == null || !privateEntry(current) || !current.isDirectory()))
      current = folder();
    boolean nested = unlocked && !current.equals(folder());
    if (nested) m.button(h, ic_arrow_back, "Up", this::up);
    m.put(h, m.one(nested ? current.getName() : "Secure", 24, m.fg, true), 0, WRAP, 1);
    if (unlocked) m.button(h, ic_lock_fill, "Lock now", this::lock);
    File[] files = unlocked ? current.listFiles() : null;
    LinearLayout box = m.body = m.col();
    if (files == null || files.length == 0) {
      ScrollView sc = m.put(m.frame, new ScrollView(m), MATCH, 0, 1);
      sc.setFillViewport(true);
      m.dockMotion.watch(sc);
      sc.addView(box);
      m.pad(box, 20, 16);
      box.setGravity(Gravity.CENTER);
      ImageView v = m.put(box, m.icon(ic_lock_fill, m.onChip), 88, 88, 0);
      v.setBackground(m.shape(m.chip, 44));
      m.pad(v, 24, 24);
      m.gap(box, 20);
      m.put(
          box,
          m.label(unlocked ? "Empty folder" : "Secure folder", 23, m.fg, true),
          WRAP,
          WRAP,
          0);
      TextView text =
          m.add(
              box,
              m.label(
                  unlocked
                      ? "Move files and folders here to keep them out of shared storage."
                      : "Unlock with your device screen lock. Private copies are removed when you"
                          + " uninstall Lilac.",
                  15,
                  m.sub,
                  false));
      m.pad(text, 12, 16);
      text.setGravity(Gravity.CENTER);
      m.put(
          box,
          m.pill(
              unlocked ? ic_folder_open : ic_fingerprint,
              unlocked ? "Browse files" : "Unlock",
              m.accent,
              m.onAccent,
              unlocked ? () -> Folders.importToSecure(m) : this::unlock),
          WRAP,
          WRAP,
          0);
      return;
    }
    m.put(m.frame, box, MATCH, 0, 1);
    m.pad(box, 16, 0);
    m.add(box, m.pill(ic_folder_open, nested ? "Add to Secure root" : "Browse files",
        m.chip, m.onChip, () -> Folders.importToSecure(m)));
    m.gap(box, 8);
    Arrays.sort(files, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
    ListView list = m.put(box, new ListView(m), MATCH, 0, 1);
    list.setDivider(null);
    m.dockMotion.watch(list);
    list.setAdapter(new BaseAdapter() {
      public int getCount() { return files.length; }
      public File getItem(int position) { return files[position]; }
      public long getItemId(int position) { return position; }

      public View getView(int position, View recycled, ViewGroup parent) {
        LinearLayout row = (LinearLayout) recycled;
        if (row == null) {
          row = m.row();
          m.pad(row, 10, 4);
          m.put(row, m.icon(ic_lock_fill, m.accent), 24, 24, 0);
          TextView name = m.put(row, m.one("", 16, m.fg, false), 0, WRAP, 1);
          m.pad(name, 14, 0);
          m.button(row, ic_more_vert, "Options", () -> {});
          row.setMinimumHeight(m.dp(56));
        }
        File f = getItem(position);
        int kind = Disk.kind(f);
        ((ImageView) row.getChildAt(0)).setImageResource(kind < 0 ? ic_folder_fill
            : kind == 0 ? ic_image_fill : kind == 1 ? ic_movie_fill : ic_lock_fill);
        ((TextView) row.getChildAt(1)).setText(f.getName());
        View options = row.getChildAt(2);
        options.setVisibility(kind < 0 ? View.VISIBLE : View.GONE);
        options.setContentDescription("Options for " + f.getName());
        options.setOnClickListener(v -> actions(f));
        m.touch(row, 0, 18, () -> {
          if (!unlocked || !privateEntry(f)) return;
          if (kind < 0) {
            current = f;
            m.render();
          } else actions(f);
        });
        return row;
      }
    });
  }
}
