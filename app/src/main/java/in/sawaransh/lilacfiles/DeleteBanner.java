package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.view.*;
import android.widget.*;

/** A single top overlay, shared between the activity, viewer and photo review. */
final class DeleteBanner extends LinearLayout {
  final Main m;
  final ImageView symbol, end;
  final TextView message, count;
  final ProgressBar bar;
  final Runnable timeout = this::collapse;
  boolean running;

  DeleteBanner(Main main) {
    super(main);
    m = main;
    setOrientation(VERTICAL);
    m.pad(this, 18, 12);
    setElevation(m.dp(5));
    setVisibility(GONE);
    LinearLayout row = m.add(this, m.row());
    symbol = m.put(row, m.icon(ic_delete, m.onChip), 24, 24, 0);
    m.gap(row, 12);
    message = m.put(row, m.label("", 15, m.onChip, true), 0, WRAP, 1);
    message.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
    message.setMaxLines(3);
    message.setEllipsize(android.text.TextUtils.TruncateAt.END);
    count = m.put(row, m.one("", 13, m.onChip, true), WRAP, WRAP, 0);
    m.gap(row, 8);
    end = m.put(row, m.icon(ic_check, m.onChip), 22, 22, 0);
    bar =
        m.put(
            this, new ProgressBar(m, null, android.R.attr.progressBarStyleHorizontal), MATCH, 9, 0);
    bar.setVisibility(GONE);
    setOnClickListener(
        v -> {
          if (!running) collapse();
        });
    setOnTouchListener(
        new OnTouchListener() {
          float start;

          public boolean onTouch(View v, MotionEvent e) {
            if (running) return false;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) start = e.getRawY();
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE && start - e.getRawY() > m.dp(14))
              collapse();
            return false;
          }
        });
  }

  void host() {
    ViewGroup parent = (ViewGroup) m.frame.getParent();
    if (m.dialog instanceof MediaStage) parent = ((MediaStage) m.dialog).root;
    else if (m.comparing != null && m.dialog == m.comparing.dialog) parent = m.comparing.overlay;
    if (parent == null || getParent() == parent) return;
    if (getParent() != null) ((ViewGroup) getParent()).removeView(this);
    setTranslationX(0);
    parent.addView(this, layout(m));
  }

  static FrameLayout.LayoutParams layout(Main m) {
    int width = Math.min(m.dp(500), m.getResources().getDisplayMetrics().widthPixels - m.dp(24));
    FrameLayout.LayoutParams lp =
        new FrameLayout.LayoutParams(width, WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    lp.topMargin = m.frame.getPaddingTop() + m.dp(6);
    return lp;
  }

  void progress(Deletion task, int done) {
    boolean start = !running;
    running = true;
    m.ui.removeCallbacks(timeout);
    if (start) {
      host();
      animate().cancel();
      setBackground(m.shape(m.chip, 27));
      symbol.setImageResource(task.permanent ? ic_delete_forever : ic_delete);
      symbol.setColorFilter(m.onChip);
      end.setColorFilter(m.onChip);
      message.setTextColor(m.onChip);
      count.setTextColor(m.onChip);
      message.setText(task.permanent ? "Deleting…" : "Moving to bin…");
      end.setVisibility(GONE);
      bar.setProgressTintList(ColorStateList.valueOf(m.accent));
      bar.setIndeterminateTintList(ColorStateList.valueOf(m.accent));
      bar.setProgressBackgroundTintList(ColorStateList.valueOf(m.blend(m.chip, m.onChip, .16f)));
      bar.setIndeterminate(task.items.size() == 1);
      bar.setMax(task.items.size());
      bar.setProgress(0);
      bar.setVisibility(VISIBLE);
      setVisibility(VISIBLE);
      boolean motion = Motion.enabled();
      setAlpha(motion ? 0 : 1);
      setScaleX(motion ? .38f : 1);
      setScaleY(motion ? .62f : 1);
      setTranslationY(motion ? -m.dp(42) : 0);
      if (motion)
        animate()
            .alpha(1)
            .scaleX(1)
            .scaleY(1)
            .translationY(0)
            .setDuration(280)
            .setInterpolator(Motion.EASE)
            .start();
    }
    bar.setProgress(done, Motion.enabled());
    count.setText(task.items.size() > 1 ? done + " / " + task.items.size() : "");
  }

  void complete(Deletion task, int success) {
    if (!running) progress(task, 0);
    host();
    running = false;
    boolean error = task.failures > 0;
    int total = task.items.size();
    message.setText(
        error
            ? success + " of " + total + " completed · " + task.reason
            : task.privateCopy
                ? "Private copy deleted"
                : task.permanent ? "Deleted" : "Moved to bin");
    count.setText(!error && total > 1 ? total + " / " + total : "");
    end.setImageResource(error ? ic_info : ic_check);
    end.setVisibility(VISIBLE);
    Motion.enter(end, 0, m.dp(7));
    if (total > 1) bar.setProgress(success, Motion.enabled());
    else bar.setVisibility(GONE);
    m.ui.postDelayed(timeout, error ? 5000 : 1800);
  }

  void collapse() {
    if (running || getVisibility() != VISIBLE) return;
    m.ui.removeCallbacks(timeout);
    animate().cancel();
    animate()
        .scaleX(.72f)
        .scaleY(.76f)
        .alpha(0)
        .translationY(-m.dp(45))
        .setDuration(Motion.enabled() ? 180 : 0)
        .setInterpolator(Motion.EASE)
        .withEndAction(
            () -> {
              if (!running) {
                setVisibility(GONE);
                bar.setVisibility(GONE);
                if (getParent() != null) ((ViewGroup) getParent()).removeView(this);
              }
            })
        .start();
  }
}
