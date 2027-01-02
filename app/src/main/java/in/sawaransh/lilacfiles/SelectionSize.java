package in.sawaransh.lilacfiles;

import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.*;

/** One cancellable measurement per selection, independent of browsing and preview work. */
final class SelectionSize {
  private final Main m;
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private Future<?> task;
  private int generation;
  private final Runnable start = this::measure;
  private final Runnable pending = this::pending;

  private void pending() {
    m.selectionBytes.setText("Calculating…");
  }

  SelectionSize(Main m) {
    this.m = m;
  }

  void cancel() {
    generation++;
    m.ui.removeCallbacks(start);
    m.ui.removeCallbacks(pending);
    if (task != null) task.cancel(true);
    task = null;
  }

  void update() {
    cancel();
    TextView label = m.selectionBytes;
    if (label == null) return;
    label.animate().cancel();
    if (!m.selecting || m.selected.size() < 2) {
      label.setVisibility(View.GONE);
      return;
    }
    label.setText("");
    label.setAlpha(1);
    m.ui.postDelayed(pending, 280);
    label.setVisibility(View.VISIBLE);
    // Coalesce range drags before copying a potentially very large selection.
    m.ui.postDelayed(start, 90);
  }

  private void measure() {
    int ticket = generation;
    ArrayList<File> files = new ArrayList<>(m.selected);
    task = worker.submit(() -> {
      SelectionDetails.Total total = new SelectionDetails(files, null).measure();
      if (total == null) return;
      m.ui.post(() -> {
        if (ticket != generation || !m.selecting || m.isDestroyed()) return;
        m.ui.removeCallbacks(pending);
        TextView label = m.selectionBytes;
        String size = m.size(total.bytes);
        label.setText(total.skipped == 0 ? size : total.files == 0 ? "Size unavailable" : size + " · partial");
        if (Motion.enabled()) Motion.fade(label);
      });
    });
  }

  void close() {
    cancel();
    worker.shutdownNow();
  }
}
