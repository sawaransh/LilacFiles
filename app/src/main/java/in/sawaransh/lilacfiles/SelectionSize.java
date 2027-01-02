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
    reveal("Calculating…");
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
    if (!m.selecting || m.selected.isEmpty()) {
      label.setText("");
      label.setVisibility(View.GONE);
      return;
    }
    boolean entering = label.getVisibility() != View.VISIBLE;
    label.setVisibility(View.VISIBLE);
    if (!Motion.enabled()) {
      label.setText("");
    } else if (entering) {
      label.setAlpha(0f);
      label.setTranslationY(m.dp(4));
    } else {
      label.animate().alpha(0f).translationY(-m.dp(3)).setDuration(80)
          .setInterpolator(Motion.EASE).start();
    }
    m.ui.postDelayed(pending, 280);
    // Coalesce range drags before copying a potentially very large selection.
    m.ui.postDelayed(start, entering ? 24 : 90);
  }

  private void reveal(String value) {
    TextView label = m.selectionBytes;
    label.animate().cancel();
    label.setText(value);
    if (!Motion.enabled()) {
      label.setAlpha(1);
      label.setTranslationY(0);
      return;
    }
    label.setAlpha(0f);
    label.setTranslationY(m.dp(4));
    label.animate().alpha(1f).translationY(0).setDuration(165).setInterpolator(Motion.EASE).start();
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
        String size = m.size(total.bytes);
        reveal(total.skipped == 0 ? size : total.files == 0 ? "Size unavailable" : size + " · partial");
      });
    });
  }

  void close() {
    cancel();
    worker.shutdownNow();
  }
}
