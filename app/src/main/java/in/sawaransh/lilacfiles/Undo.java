package in.sawaransh.lilacfiles;

import android.widget.LinearLayout;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;

final class Undo {
  static final class Change {
    final File before, after;
    final long size, modified;
    final Object identity;

    Change(File before, File after) {
      this.before = before;
      this.after = after;
      size = after.length();
      modified = after.lastModified();
      identity = identityOf(after);
    }

    static Object identityOf(File f) {
      try {
        return Files.readAttributes(f.toPath(), BasicFileAttributes.class).fileKey();
      } catch (Exception e) {
        return null;
      }
    }

    void validate(Main m) throws IOException {
      Disk.safe(before);
      Disk.safe(after);
      Disk.check(
          m.valid(before)
              && m.valid(after)
              && after.exists()
              && before.getParentFile().isDirectory(),
          "Location unavailable");
      Disk.check(!before.exists(), "Original name is now occupied");
      Disk.check(
          after.length() == size
              && after.lastModified() == modified
              && Objects.equals(identity, identityOf(after)),
          "File changed since the operation");
    }
  }

  final Main m;

  static final class Batch {
    final String action;
    final List<Change> changes;

    Batch(String action, List<Change> changes) {
      this.action = action;
      this.changes = changes;
    }
  }

  volatile Batch last;

  Undo(Main m) {
    this.m = m;
  }

  void record(String action, List<Change> list) {
    if (!list.isEmpty()) last = new Batch(action, list);
  }

  void offer(LinearLayout box) {
    Batch batch = last;
    if (batch == null || m.busy) return;
    Change first = batch.changes.get(0);
    m.option(
        box,
        R.drawable.ic_undo,
        "Undo " + batch.action,
        () ->
            m.confirm(
                "Undo " + batch.action + "?",
                batch.changes.size()
                    + " item(s)\n"
                    + first.after
                    + " → "
                    + first.before
                    + (batch.changes.size() > 1 ? "\n…" : ""),
                "Undo",
                () ->
                    m.job(
                        () -> {
                          Disk.check(batch == last, "There is a newer operation");
                          for (Change change : batch.changes) change.validate(m);
                          last = null;
                          MediaUpdates media = new MediaUpdates();
                          try {
                            for (Change change : batch.changes) {
                              change.validate(m);
                              m.volumes.move(change.after, change.before);
                              media.add(change.after, change.before);
                              m.relink(change.after, change.before);
                            }
                          } finally {
                            media.publish(m);
                          }
                          return "Undone";
                        },
                        null)));
  }
}
