package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.widget.LinearLayout;
import java.io.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** A folder choice belongs to one operation and never changes the active tab. */
final class Folders {
  final Main m;
  final String title, action;
  final boolean allowRoot;
  final Consumer<File> accept;
  final LinearLayout sheet;
  final Dialog owner;
  final BiConsumer<LinearLayout, File> header;
  int generation;

  static void choose(Main m, String title, String action, Consumer<File> accept) {
    choose(m, title, action, true, accept);
  }

  static void choose(
      Main m, String title, String action, boolean allowRoot, Consumer<File> accept) {
    if (!m.all) {
      m.accessInfo();
      return;
    }
    new Folders(m, title, action, allowRoot, accept)
        .show(m.valid(m.dir) && m.dir.isDirectory() ? m.dir : m.root);
  }

  private Folders(Main m, String title, String action, boolean allowRoot, Consumer<File> accept) {
    this.allowRoot = allowRoot;
    this.title = title;
    this.m = m;
    this.action = action;
    this.accept = accept;
    header = null;
    sheet = m.add(m.sheet(title), m.col());
    owner = m.dialog;
  }

  // An embedded picker keeps Settings open and lets the caller render its own confirmation.
  Folders(Preferences ui, BiConsumer<LinearLayout, File> header) {
    m = ui.m;
    this.header = header;
    sheet = m.add(ui.box, m.col());
    owner = m.dialog;
    allowRoot = true;
    title = action = null;
    accept = null;
  }

  void show(File folder) {
    int id = ++generation;
    sheet.removeAllViews();
    ((android.view.View) sheet.getParent().getParent()).scrollTo(0, 0);
    if (!m.valid(folder)) {
      m.hint(sheet, "Folder unavailable");
      return;
    }
    File root = m.volumes.rootFor(folder);
    if (header != null) header.accept(sheet, folder);
    else
      m.hint(
          sheet,
          m.title(root)
              + (folder.equals(root) ? "" : " / " + root.toPath().relativize(folder.toPath())));
    if (!folder.equals(root)) {
      link(
          sheet,
          ic_arrow_upward,
          "Up to " + m.title(folder.getParentFile()),
          () -> show(folder.getParentFile()));
      if (!folder.getParentFile().equals(root))
        link(sheet, ic_storage, m.title(root), () -> show(root));
    }
    for (File drive : m.volumes.roots())
      if (!drive.equals(root)) {
        Volumes.Drive volume = m.volumes.mounted.get(drive);
        Shortcut shortcut = volume != null ? Shortcut.drive(m, volume) : null;
        link(
            sheet,
            shortcut == null ? ic_storage : shortcut.icon(),
            shortcut == null ? m.title(drive) : shortcut.name(),
            () -> show(drive));
      }
    if (header == null && (!folder.equals(root) || allowRoot)) {
      m.add(
          sheet,
          m.pill(
              ic_check,
              action,
              m.chip,
              m.onChip,
              () -> {
                if (!m.all || !m.valid(folder) || !folder.isDirectory()) {
                  m.toast("Folder unavailable");
                  return;
                }
                m.close();
                accept.accept(folder);
              }));
    }
    if (header == null)
      link(
          sheet,
          ic_create_new_folder,
          "New folder",
          () ->
              m.ask(
                  "New folder",
                  "New folder",
                  name -> {
                    try {
                      Disk.check(m.valid(folder) && folder.isDirectory(), "Folder unavailable");
                      File next = Disk.child(folder, name);
                      Disk.check(next.mkdir(), "Cannot create folder");
                      new Folders(m, title, action, allowRoot, accept).show(next);
                    } catch (IOException e) {
                      m.toast(e.getMessage());
                      new Folders(m, title, action, allowRoot, accept).show(folder);
                    }
                  }));
    LinearLayout list = m.add(sheet, m.col());
    m.hint(list, "Loading folders…");
    boolean hidden = m.hidden;
    m.scan.submit(
        () -> {
          ArrayList<File> children = new ArrayList<>();
          try {
            for (File f : Disk.list(folder))
              if (f.isDirectory() && (hidden || !f.isHidden()) && m.valid(f)) children.add(f);
            children.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
          } catch (IOException | SecurityException ex) {
            m.ui.post(
                () -> {
                  if (owner == m.dialog && generation == id) {
                    list.removeAllViews();
                    m.hint(list, "Cannot read this folder");
                  }
                });
            return;
          }
          m.ui.post(
              () -> {
                if (owner == m.dialog && generation == id) page(list, children, 0);
              });
        });
  }

  void link(LinearLayout group, int icon, String label, Runnable click) {
    m.optionRow(group, icon, label, click);
  }

  void page(LinearLayout list, List<File> children, int start) {
    list.removeAllViews();
    if (children.isEmpty()) m.hint(list, "No subfolders");
    if (start > 0)
      link(list, ic_arrow_back, "Previous folders", () -> page(list, children, start - 40));
    for (int i = start; i < Math.min(start + 40, children.size()); i++) {
      File child = children.get(i);
      link(list, ic_folder_open, child.getName(), () -> show(child));
    }
    if (start + 40 < children.size())
      link(list, ic_arrow_forward, "More folders", () -> page(list, children, start + 40));
  }

  static File previous(Main m) {
    return new File(m.getFilesDir(), "Workspace");
  }

  static boolean hasPreviousFiles(Main m) {
    String[] names = previous(m).list();
    if (names != null) for (String name : names) if (!name.equals(Disk.BIN)) return true;
    return false;
  }

  static File oldBin(Main m) {
    return new File(previous(m), Disk.BIN);
  }

  static boolean hasPreviousBin(Main m) {
    String[] names = oldBin(m).list();
    return names != null && names.length > 0;
  }

  static void recoverBin(Main m) {
    m.confirm(
        "Recover deleted files?",
        "Copy the contents of the previous Bin into shared storage. Other apps may see these files."
            + " Private originals stay in place.",
        "Choose folder",
        () ->
            choose(
                m,
                "Recover deleted files",
                "Recover here",
                dest -> {
                  File[] result = new File[1];
                  m.job(
                      () -> {
                        File target = result[0] = Disk.unique(dest, "Recovered Bin");
                        Disk.check(target.mkdir(), "Cannot create folder");
                        for (File box : Disk.list(oldBin(m).getCanonicalFile())) {
                          Disk.safe(box);
                          if (box.isDirectory())
                            for (File file : Disk.list(box))
                              Disk.transfer(file, Disk.unique(target, file.getName()), false);
                        }
                        return "Recovered deleted files";
                      },
                      () -> m.openDir(result[0]));
                }));
  }

  static void recover(Main m) {
    m.confirm(
        "Recover previous files?",
        "Copy files from earlier versions, including hidden files, into a new folder in shared"
            + " storage. Other apps may see the copies. Private originals stay in place. Bin items"
            + " are excluded.",
        "Choose folder",
        () ->
            choose(
                m,
                "Recover to",
                "Recover here",
                dest ->
                    m.job(
                        () -> {
                          File target = Disk.unique(dest, "Recovered files");
                          Disk.transfer(previous(m).getCanonicalFile(), target, false);
                          return "Copied to " + target.getName();
                        },
                        () -> m.openDir(dest))));
  }
}
