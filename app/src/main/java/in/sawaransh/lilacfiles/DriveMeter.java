package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;

import android.view.*;
import android.widget.*;
import java.io.File;

/** Compact secondary meter within the Home storage card. */
final class DriveMeter {
  final Main m;
  final Volumes.Drive drive;
  final LinearLayout row;
  final TextView amount;
  final ProgressBar gauge;
  final String title;
  int generation;

  DriveMeter(Main m, Volumes.Drive drive) {
    this.m = m;
    this.drive = drive;
    Shortcut shortcut = Shortcut.drive(m, drive);
    title = shortcut.name();
    row = m.add(m.storageCard, m.col());
    row.setMinimumHeight(m.dp(48));
    row.setPadding(m.dp(18), m.dp(11), m.dp(18), m.dp(3));
    m.touch(row, 0, 10, () -> m.volumes.open(drive));
    shortcut.bind(row, false);
    LinearLayout heading = m.add(row, m.row());
    m.put(heading, m.icon(shortcut.icon(), m.sub), 18, 18, 0);
    m.gap(heading, 7);
    m.put(heading, m.one(title, 14, m.fg, true), 0, WRAP, 1);
    amount = m.label("…", 13, m.sub, false);
    if (m.side.contentWidth() < 360 || m.getResources().getConfiguration().fontScale > 1.15f) {
      m.gap(row, 3);
      m.add(row, amount);
    } else {
      m.gap(heading, 8);
      m.put(heading, amount, WRAP, WRAP, 0);
    }
    m.gap(row, 7);
    gauge =
        m.put(
            row, new ProgressBar(m, null, android.R.attr.progressBarStyleHorizontal), MATCH, 5, 0);
    gauge.setMax(1000);
    gauge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  void refresh() {
    int request = ++generation;
    m.images.execute(
        () -> {
          long total = 0, free = 0;
          try {
            File root = drive.root;
            free = root.getUsableSpace();
            total = root.getTotalSpace();
          } catch (SecurityException unavailable) {
            total = 0;
          }
          long capacity = total, available = free;
          m.ui.post(
              () -> {
                if (request == generation
                    && !m.isDestroyed()
                    && m.driveMeters.contains(this)
                    && m.volumes.mounted.get(drive.root) == drive) update(capacity, available);
              });
        });
  }

  void update(long total, long free) {
    long used = total - Math.max(0, Math.min(free, total));
    String summary = total > 0 ? m.size(used) + " / " + m.size(total) : "Unavailable";
    amount.setText(summary);
    row.setContentDescription(
        title
            + ", "
            + (total > 0 ? m.size(used) + " used of " + m.size(total) : "Storage unavailable"));
    gauge.setVisibility(total > 0 ? View.VISIBLE : View.INVISIBLE);
    gauge.setProgress(
        total > 0 ? (int) Math.round(1000d * used / total) : 0,
        gauge.isLaidOut() && Motion.enabled());
  }
}
