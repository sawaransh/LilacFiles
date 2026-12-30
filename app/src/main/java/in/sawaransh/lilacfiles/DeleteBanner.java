package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/**
 * Full-stadium Material 3 floating status capsule shared across deletions, moves, copies,
 * the media viewer, and photo comparison review. Matches the floating navigation dock's exact
 * `height / 2` capsule rounding at all times and displays progress via a rightmost circular
 * filling percentage pill.
 */
final class DeleteBanner extends LinearLayout {
  final Main m;
  final LinearLayout iconBadge, actionWrap;
  final ImageView symbol, end, pauseBtn, cancelBtn;
  final TextView message, detail, count;
  final CircleProgress bar;
  final View barGap;
  final Runnable timeout = this::collapse;
  boolean running;
  boolean transferMode;
  Runnable actionClick;
  TextView actionBtn;

  DeleteBanner(Main main) {
    super(main);
    m = main;
    setOrientation(VERTICAL);
    m.pad(this, 18, 10);
    setElevation(m.dp(5));
    setVisibility(GONE);
    setClickable(true);
    setClipToOutline(true);
    setOutlineProvider(
        new ViewOutlineProvider() {
          @Override
          public void getOutline(View view, Outline outline) {
            int w = view.getWidth(), h = view.getHeight();
            if (w > 0 && h > 0) outline.setRoundRect(0, 0, w, h, h / 2f);
          }
        });

    LinearLayout row = m.add(this, m.row());
    row.setGravity(Gravity.CENTER_VERTICAL);

    // Keep iconBadge as a transparent wrapper for API compatibility with existing callers/tests.
    iconBadge = m.put(row, m.row(), 24, 24, 0);
    iconBadge.setGravity(Gravity.CENTER);
    symbol = m.put(iconBadge, m.icon(ic_delete, m.onChip), 22, 22, 0);

    m.gap(row, 12);

    LinearLayout textCol = m.put(row, m.col(), 0, WRAP, 1);
    message = m.add(textCol, m.label("", 15, m.onChip, true));
    message.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
    message.setMaxLines(1);
    message.setEllipsize(TextUtils.TruncateAt.END);

    detail = m.add(textCol, m.one("", 12, m.onChip, false));
    detail.setAlpha(.78f);
    detail.setVisibility(GONE);

    m.gap(row, 8);

    // Kept updated for state/test inspection; hidden visually in favor of the right circle badge.
    count = m.put(row, m.one("", 12, m.onChip, true), WRAP, WRAP, 0);
    count.setVisibility(GONE);

    actionWrap = m.put(row, m.row(), WRAP, WRAP, 0);
    actionWrap.setGravity(Gravity.CENTER_VERTICAL);
    pauseBtn = m.button(actionWrap, ic_pause, "Pause transfer", () -> {});
    pauseBtn.getLayoutParams().width = m.dp(34);
    pauseBtn.getLayoutParams().height = m.dp(34);
    m.pad(pauseBtn, 7, 7);
    pauseBtn.setVisibility(GONE);

    cancelBtn = m.button(actionWrap, ic_close, "Cancel transfer", () -> {});
    cancelBtn.getLayoutParams().width = m.dp(34);
    cancelBtn.getLayoutParams().height = m.dp(34);
    m.pad(cancelBtn, 7, 7);
    cancelBtn.setVisibility(GONE);

    actionBtn = m.put(row, m.one("Open", 13, m.onChip, true), WRAP, 34, 0);
    actionBtn.setGravity(Gravity.CENTER);
    m.pad(actionBtn, 14, 0);
    actionBtn.setVisibility(GONE);

    // Circular filling percentage indicator on the rightmost side of the capsule
    bar = m.put(row, new CircleProgress(m), 38, 38, 0);
    bar.setVisibility(GONE);

    end = m.put(row, m.icon(ic_check, m.onChip), 22, 22, 0);
    end.setVisibility(GONE);

    barGap = new Space(m);
    barGap.setVisibility(GONE);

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

  private void styleSurface() {
    setBackground(m.shape(m.chip, 999));
    invalidateOutline();
    iconBadge.setBackground(null);
    symbol.setColorFilter(m.onChip);
    message.setTextColor(m.onChip);
    detail.setTextColor(m.onChip);
    count.setBackground(null);
    count.setTextColor(m.onChip);
    end.setBackground(null);
    end.setColorFilter(m.onChip);
    pauseBtn.setColorFilter(m.onChip);
    cancelBtn.setColorFilter(m.onChip);
    actionBtn.setBackground(m.shape((m.onChip & 0x00ffffff) | 0x22000000, 999));
    actionBtn.setTextColor(m.onChip);
    bar.syncTheme();
  }

  private void animateIn() {
    setVisibility(VISIBLE);
    boolean motion = Motion.enabled();
    setAlpha(motion ? 0f : 1f);
    setScaleX(motion ? .90f : 1f);
    setScaleY(motion ? .90f : 1f);
    setTranslationY(motion ? -m.dp(32) : 0);
    if (motion)
      animate()
          .alpha(1f)
          .scaleX(1f)
          .scaleY(1f)
          .translationY(0f)
          .setDuration(240)
          .setInterpolator(Motion.EASE)
          .start();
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
    boolean start = !running || transferMode;
    running = true;
    transferMode = false;
    m.ui.removeCallbacks(timeout);
    if (start) {
      host();
      animate().cancel();
      styleSurface();
      symbol.setImageResource(task.permanent ? ic_delete_forever : ic_delete);
      message.setText(task.permanent ? "Deleting…" : "Moving to bin…");
      detail.setVisibility(GONE);
      pauseBtn.setVisibility(GONE);
      cancelBtn.setVisibility(GONE);
      actionBtn.setVisibility(GONE);
      end.setVisibility(GONE);
      int total = Math.max(1, task.items.size());
      bar.setIndeterminate(total == 1);
      bar.setMax(total);
      bar.resetProgress();
      bar.setVisibility(VISIBLE);
      animateIn();
    }
    int total = task.items.size();
    bar.updateProgress(done, total);
    if (total > 1) {
      count.setText(done + " / " + total);
      detail.setText(Math.round(100f * done / total) + "% complete");
      detail.setVisibility(VISIBLE);
    } else {
      count.setText("");
    }
    count.setVisibility(GONE);
    invalidateOutline();
  }

  void complete(Deletion task, int success) {
    if (!running || transferMode) progress(task, 0);
    host();
    running = false;
    boolean error = task.failures > 0;
    int total = task.items.size();
    if (total > 1) count.setText(success + " / " + total);
    message.setText(
        error
            ? success + " of " + total + " completed · " + task.reason
            : task.privateCopy
                ? "Private copy deleted"
                : task.permanent ? "Deleted" : "Moved to bin");
    detail.setVisibility(GONE);
    pauseBtn.setVisibility(GONE);
    cancelBtn.setVisibility(GONE);
    actionBtn.setVisibility(GONE);
    count.setVisibility(GONE);
    bar.setIndeterminate(false);
    bar.setVisibility(GONE);
    barGap.setVisibility(GONE);
    end.setImageResource(error ? ic_info : ic_check);
    end.setColorFilter(m.onChip);
    end.setVisibility(VISIBLE);
    Motion.enter(end, 0, m.dp(5));
    invalidateOutline();
    m.ui.postDelayed(timeout, error ? 5000 : 1800);
  }

  void transferProgress(Background.Task task, boolean move) {
    boolean start = !running || !transferMode;
    running = true;
    transferMode = true;
    m.ui.removeCallbacks(timeout);
    if (start) {
      host();
      animate().cancel();
      styleSurface();
      symbol.setImageResource(move ? ic_drive_file_move : ic_content_copy);
      message.setText(task.title);
      actionBtn.setVisibility(GONE);
      end.setVisibility(GONE);
      pauseBtn.setVisibility(VISIBLE);
      cancelBtn.setVisibility(VISIBLE);
      m.touch(pauseBtn, 0, 17, task::pause);
      m.touch(cancelBtn, 0, 17, task::cancel);
      bar.resetProgress();
      bar.setVisibility(VISIBLE);
      animateIn();
    }
    pauseBtn.setImageResource(task.paused ? ic_play_arrow : ic_pause);
    pauseBtn.setContentDescription(task.paused ? "Resume transfer" : "Pause transfer");
    String sub = task.paused ? "Paused" : task.detail;
    if (sub != null && !sub.isEmpty()) {
      detail.setText(sub);
      detail.setVisibility(VISIBLE);
    } else {
      detail.setVisibility(GONE);
    }
    if (task.total > 0) {
      bar.setIndeterminate(false);
      bar.updateProgress(task.completed, task.total);
      count.setText(task.completed + " / " + task.total);
    } else {
      bar.setIndeterminate(!task.paused);
      count.setText("");
    }
    count.setVisibility(GONE);
    invalidateOutline();
  }

  void completeTransfer(
      String titleText, String subtitleText, boolean move, boolean error, Runnable openAction) {
    host();
    running = false;
    transferMode = true;
    m.ui.removeCallbacks(timeout);
    styleSurface();
    symbol.setImageResource(move ? ic_drive_file_move : ic_content_copy);
    message.setText(titleText);
    if (subtitleText != null && !subtitleText.isEmpty()) {
      detail.setText(subtitleText);
      detail.setVisibility(VISIBLE);
    } else {
      detail.setVisibility(GONE);
    }
    pauseBtn.setVisibility(GONE);
    cancelBtn.setVisibility(GONE);
    count.setVisibility(GONE);
    bar.setIndeterminate(false);
    bar.setVisibility(GONE);
    barGap.setVisibility(GONE);
    if (openAction != null && !error) {
      actionClick = openAction;
      actionBtn.setVisibility(VISIBLE);
      m.touch(
          actionBtn,
          (m.onChip & 0x00ffffff) | 0x22000000,
          999,
          () -> {
            Runnable r = actionClick;
            actionClick = null;
            collapse();
            if (r != null) r.run();
          });
      end.setVisibility(GONE);
    } else {
      actionBtn.setVisibility(GONE);
      end.setImageResource(error ? ic_info : ic_check);
      end.setColorFilter(m.onChip);
      end.setVisibility(VISIBLE);
      Motion.enter(end, 0, m.dp(5));
    }
    if (getVisibility() != VISIBLE) animateIn();
    invalidateOutline();
    m.ui.postDelayed(timeout, openAction != null ? 4500 : (error ? 5000 : 1800));
  }

  void collapse() {
    if (running || getVisibility() != VISIBLE) return;
    m.ui.removeCallbacks(timeout);
    animate().cancel();
    animate()
        .scaleX(.86f)
        .scaleY(.86f)
        .alpha(0f)
        .translationY(-m.dp(32))
        .setDuration(Motion.enabled() ? 180 : 0)
        .setInterpolator(Motion.EASE)
        .withEndAction(
            () -> {
              if (!running) {
                setVisibility(GONE);
                bar.setVisibility(GONE);
                barGap.setVisibility(GONE);
                if (getParent() != null) ((ViewGroup) getParent()).removeView(this);
              }
            })
        .start();
  }

  /**
   * Circular filling percentage indicator on the rightmost side of the capsule.
   * Extends ProgressBar so existing progress/max/indeterminate queries work seamlessly.
   */
  static final class CircleProgress extends ProgressBar {
    final Main m;
    final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint ringTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path circleClip = new Path();
    final RectF arcBounds = new RectF();
    float displayFraction;
    ValueAnimator animator;

    CircleProgress(Context c) {
      super(c, null, android.R.attr.progressBarStyleHorizontal);
      this.m = (Main) c;
      setProgressDrawable(null);
      setIndeterminateDrawable(null);
      ringTrackPaint.setStyle(Paint.Style.STROKE);
      ringPaint.setStyle(Paint.Style.STROKE);
      ringPaint.setStrokeCap(Paint.Cap.ROUND);
      textPaint.setTextAlign(Paint.Align.CENTER);
      textPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, 700, false));
      syncTheme();
    }

    void syncTheme() {
      int base = m.onChip & 0x00ffffff;
      bgPaint.setColor(base | 0x16000000);
      ringTrackPaint.setColor(base | 0x24000000);
      ringTrackPaint.setStrokeWidth(m.dp(2.4f));
      fillPaint.setColor((m.accent & 0x00ffffff) | (m.dark ? 0x48000000 : 0x36000000));
      ringPaint.setColor(m.accent);
      ringPaint.setStrokeWidth(m.dp(2.6f));
      textPaint.setColor(m.onChip);
      textPaint.setTextSize(m.dp(10));
      invalidate();
    }

    void resetProgress() {
      if (animator != null) animator.cancel();
      displayFraction = 0f;
      super.setProgress(0);
      invalidate();
    }

    void updateProgress(int done, int total) {
      int max = Math.max(1, total);
      int clamped = Math.max(0, Math.min(max, done));
      setMax(max);
      super.setProgress(clamped);
      float target = clamped / (float) max;
      if (!Motion.enabled()) {
        displayFraction = target;
        invalidate();
        return;
      }
      if (animator != null) animator.cancel();
      animator = ValueAnimator.ofFloat(displayFraction, target);
      animator.setDuration(150);
      animator.setInterpolator(Motion.EASE);
      animator.addUpdateListener(
          a -> {
            displayFraction = (float) a.getAnimatedValue();
            invalidate();
          });
      animator.start();
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
      float w = getWidth(), h = getHeight();
      if (w <= 0 || h <= 0) return;
      float cx = w / 2f, cy = h / 2f;
      float r = Math.min(w, h) / 2f;
      float inset = m.dp(1.6f);
      arcBounds.set(cx - r + inset, cy - r + inset, cx + r - inset, cy + r - inset);

      // Circular backdrop + rising fill inside clipped circle
      canvas.save();
      circleClip.reset();
      circleClip.addCircle(cx, cy, r - inset, Path.Direction.CW);
      canvas.clipPath(circleClip);
      canvas.drawColor(bgPaint.getColor());
      if (!isIndeterminate() && displayFraction > 0.005f) {
        float fillTop = (cy + r - inset) - (2f * (r - inset) * displayFraction);
        canvas.drawRect(cx - r, fillTop, cx + r, cy + r, fillPaint);
      }
      canvas.restore();

      // Circular track + active ring
      canvas.drawOval(arcBounds, ringTrackPaint);
      if (isIndeterminate()) {
        float angle = (SystemClock.uptimeMillis() % 1100L) / 1100f * 360f;
        canvas.drawArc(arcBounds, angle - 90f, 96f, false, ringPaint);
        if (isAttachedToWindow() && getVisibility() == VISIBLE) postInvalidateOnAnimation();
      } else {
        float sweep = Math.max(4f, 360f * displayFraction);
        if (displayFraction > 0f) {
          canvas.drawArc(arcBounds, -90f, sweep, false, ringPaint);
        }
        int pct = Math.max(0, Math.min(100, Math.round(displayFraction * 100f)));
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textY = cy - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(pct + "%", cx, textY, textPaint);
      }
    }
  }
}
