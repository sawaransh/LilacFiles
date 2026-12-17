package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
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

  void unlock() {
    KeyguardManager k = m.getSystemService(KeyguardManager.class);
    Intent prompt =
        k.createConfirmDeviceCredentialIntent(
            "Unlock Secure", "Confirm your screen lock to view private copies");
    if (!k.isDeviceSecure() || prompt == null) {
      m.toast("Set a device screen lock first");
      return;
    }
    m.startActivityForResult(prompt, 46);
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
