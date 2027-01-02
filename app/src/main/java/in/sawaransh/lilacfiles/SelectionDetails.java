package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;

import android.app.Dialog;
import android.os.SystemClock;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.NumberFormat;
import java.util.*;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/** A read-only snapshot of a selection, including nested and hidden files. */
final class SelectionDetails extends SimpleFileVisitor<Path> {
  private final Set<Path> roots = new LinkedHashSet<>();
  private final Consumer<Total> progress;
  private Path current;
  private long nextUpdate, bytes, files, folders, skipped;

  static final class Total {
    final long bytes, files, folders, skipped;

    Total(SelectionDetails scan) {
      bytes = scan.bytes;
      files = scan.files;
      folders = scan.folders;
      skipped = scan.skipped;
    }
  }

  SelectionDetails(Collection<File> selected, Consumer<Total> progress) {
    this.progress = progress;
    for (File f : selected) roots.add(f.toPath());
  }

  Total measure() {
    nextUpdate = SystemClock.uptimeMillis() + 180;
    for (Path path : roots) {
      if (Thread.currentThread().isInterrupted()) return null;
      current = path;
      try {
        Disk.safe(path.toFile());
        // Never follow links or count the contents of a selected subfolder twice.
        Files.walkFileTree(path, this);
      } catch (IOException | SecurityException unavailable) {
        skipped++;
      }
    }
    return Thread.currentThread().isInterrupted() ? null : new Total(this);
  }

  private FileVisitResult step() {
    if (Thread.currentThread().isInterrupted()) return FileVisitResult.TERMINATE;
    if (progress != null && SystemClock.uptimeMillis() >= nextUpdate) {
      nextUpdate = SystemClock.uptimeMillis() + 180;
      progress.accept(new Total(this));
    }
    return FileVisitResult.CONTINUE;
  }

  private boolean separate(Path p) {
    return !current.equals(p) && roots.contains(p);
  }

  @Override
  public FileVisitResult preVisitDirectory(Path p, BasicFileAttributes attrs) {
    if (separate(p) || Disk.BIN.equalsIgnoreCase(p.toFile().getName()))
      return FileVisitResult.SKIP_SUBTREE;
    folders++;
    return step();
  }

  @Override
  public FileVisitResult visitFile(Path p, BasicFileAttributes attrs) {
    if (!separate(p)) {
      if (attrs.isRegularFile()) {
        files++;
        bytes += attrs.size();
      } else skipped++;
    }
    return step();
  }

  @Override
  public FileVisitResult visitFileFailed(Path p, IOException failure) {
    if (!separate(p)) skipped++;
    return step();
  }

  @Override
  public FileVisitResult postVisitDirectory(Path p, IOException failure) {
    if (failure != null) skipped++;
    return step();
  }

  static void show(Main m, List<File> selected) {
    boolean single = selected.size() == 1;
    if (single && selected.get(0).isFile()) {
      FileInformation.show(m, selected.get(0));
      return;
    }
    LinearLayout box = m.sheet(single ? selected.get(0).getName() : "Selection details");
    Dialog owner = m.dialog;
    LinearLayout card = m.add(box, m.col());
    card.setBackground(m.shape(m.raised, 22));
    m.pad(card, 18, 16);
    TextView label = m.add(card, m.label("Calculating size…", 14, m.accent, true));
    m.gap(card, 5);
    TextView size = m.add(card, m.label("—", 28, m.fg, true));
    TextView exact = m.add(card, m.label("", 13, m.sub, false));
    m.gap(card, 10);
    TextView count = m.add(card, m.label("", 15, m.fg, false));
    TextView warning = m.add(box, m.label("", 14, m.sub, false));
    m.pad(warning, 10, 12);
    warning.setVisibility(View.GONE);
    if (single) {
      File f = selected.get(0);
      m.hint(
          box,
          f.getPath()
              + "\n\nModified "
              + java.text.DateFormat.getDateTimeInstance().format(new Date(f.lastModified())));
      m.option(
          box, R.drawable.ic_folder_open, "Show in folder", () -> m.openDir(f.getParentFile()));
    } else
      m.hint(
          box,
          NumberFormat.getIntegerInstance().format(selected.size())
              + " selected · Includes folder contents");
    NumberFormat fmt = NumberFormat.getIntegerInstance();
    Consumer<Total> display =
        total -> {
          if (m.dialog != owner || !owner.isShowing()) return;
          size.setText(m.size(total.bytes));
          exact.setText(fmt.format(total.bytes) + (total.bytes == 1 ? " byte" : " bytes"));
          count.setText(
              fmt.format(total.files)
                  + (total.files == 1 ? " file" : " files")
                  + "  ·  "
                  + fmt.format(total.folders)
                  + (total.folders == 1 ? " folder" : " folders"));
        };
    Future<?> job =
        m.scan.submit(
            () -> {
              Total result =
                  new SelectionDetails(selected, t -> m.ui.post(() -> display.accept(t))).measure();
              if (result == null) return;
              m.ui.post(
                  () -> {
                    if (m.dialog != owner || !owner.isShowing()) return;
                    display.accept(result);
                    label.setText(result.skipped == 0 ? "Total size" : "Partial size");
                    if (result.skipped > 0) {
                      warning.setText(
                          fmt.format(result.skipped)
                              + (result.skipped == 1 ? " entry skipped" : " entries skipped")
                              + " · Some files or folders were unavailable or linked.");
                      warning.setVisibility(View.VISIBLE);
                    }
                  });
            });
    owner.setOnDismissListener(
        d -> {
          job.cancel(true);
          if (m.dialog == owner) m.dialog = null;
        });
  }
}
