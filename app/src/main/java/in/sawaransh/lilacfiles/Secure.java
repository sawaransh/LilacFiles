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

  void lock() {
    unlocked = false;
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

  void copy(File f) {
    m.confirm(
        "Copy to Secure?",
        "The original stays where it is. Secure copies require your device screen lock to view and"
            + " are deleted if you uninstall Lilac.",
        "Copy",
        () ->
            m.job(
                () -> {
                  Disk.check(
                      m.getSystemService(KeyguardManager.class).isDeviceSecure(),
                      "Set a device screen lock first");
                  Disk.check(m.valid(f) && f.isFile(), "File unavailable");
                  folder().mkdirs();
                  Disk.transfer(f, Disk.unique(folder(), f.getName()), false);
                  return "Copied to Secure";
                },
                null));
  }

  void show() {
    LinearLayout h = m.add(m.frame, m.row());
    m.pad(h, 16, 6);
    m.put(h, m.one("Secure", 26, m.fg, true), 0, WRAP, 1);
    if (unlocked) m.button(h, ic_lock_fill, "Lock now", this::lock);
    ScrollView sc = m.put(m.frame, new ScrollView(m), MATCH, 0, 1);
    sc.setFillViewport(true);
    m.dockMotion.watch(sc);
    LinearLayout box = m.body = m.col();
    sc.addView(box);
    m.pad(box, 20, 16);
    File[] files = unlocked ? folder().listFiles() : null;
    if (files == null || files.length == 0) {
      box.setGravity(Gravity.CENTER);
      ImageView v = m.put(box, m.icon(ic_lock_fill, m.onChip), 88, 88, 0);
      v.setBackground(m.shape(m.chip, 44));
      m.pad(v, 24, 24);
      m.gap(box, 20);
      m.put(
          box,
          m.label(unlocked ? "No private copies" : "Secure folder", 23, m.fg, true),
          WRAP,
          WRAP,
          0);
      TextView text =
          m.add(
              box,
              m.label(
                  unlocked
                      ? "Use the lock button in a photo or video, or choose Copy to Secure in a"
                          + " file menu."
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
              unlocked ? () -> m.go(1) : this::unlock),
          WRAP,
          WRAP,
          0);
      return;
    }
    m.hint(box, "Copy files out of Secure before uninstalling Lilac.");
    Arrays.sort(files, Comparator.comparing(File::getName));
    for (File f : files)
      if (f.isFile()) {
        m.option(
            box,
            ic_lock_fill,
            f.getName(),
            () -> {
              LinearLayout sheet = m.sheet(f.getName());
              m.hint(sheet, m.size(f.length()));
              m.option(
                  sheet,
                  ic_content_copy,
                  "Copy to folder…",
                  () ->
                      Folders.choose(
                          m,
                          "Copy out of Secure",
                          "Copy here",
                          folder -> {
                            if (!unlocked) return;
                            m.job(
                                () -> {
                                  Disk.transfer(f, Disk.unique(folder, f.getName()), false);
                                  return "Copied to " + m.title(folder);
                                },
                                null);
                          }));
              m.option(
                  sheet,
                  ic_delete_forever,
                  "Delete private copy",
                  () ->
                      m.confirm(
                          "Delete private copy?",
                          f.getName(),
                          "Delete",
                          () -> m.startDeletion(Collections.singletonList(f), true, true)));
            });
        box.getChildAt(box.getChildCount() - 1).setTag(f);
      }
  }

  void removeRows(Set<File> files) {
    for (int i = m.body.getChildCount() - 1; i >= 0; i--)
      if (files.contains(m.body.getChildAt(i).getTag())) m.body.removeViewAt(i);
    if (m.body.getChildCount() == 1) {
      m.body.removeAllViews();
      m.hint(m.body, "No private copies");
    }
  }
}
