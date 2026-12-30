package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ScaleDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/**
 * Elevated floating capsule progress banner shared across deletions, moves, copies,
 * the media viewer, and photo comparison review.
 */
final class DeleteBanner extends LinearLayout {
  final Main m;
  final LinearLayout iconBadge, actionWrap;
  final ImageView symbol, end, pauseBtn, cancelBtn;
  final TextView message, detail, count;
  final ProgressBar bar;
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
    m.pad(this, 14, 12);
    setElevation(m.dp(10));
    setVisibility(GONE);
    setClickable(true);

    LinearLayout row = m.add(this, m.row());
    row.setGravity(Gravity.CENTER_VERTICAL);

    iconBadge = m.put(row, m.row(), 38, 38, 0);
    iconBadge.setGravity(Gravity.CENTER);
    symbol = m.put(iconBadge, m.icon(ic_delete, m.accent), 20, 20, 0);

    m.gap(row, 12);

    LinearLayout textCol = m.put(row, m.col(), 0, WRAP, 1);
    message = m.add(textCol, m.label("", 14, m.fg, true));
    message.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
    message.setMaxLines(2);
    message.setEllipsize(TextUtils.TruncateAt.END);

    detail = m.add(textCol, m.one("", 12, m.sub, false));
    detail.setVisibility(GONE);

    m.gap(row, 8);

    count = m.put(row, m.one("", 12, m.onChip, true), WRAP, WRAP, 0);
    m.pad(count, 10, 4);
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

    actionBtn = m.put(row, m.one("Open", 13, m.onAccent, true), WRAP, 32, 0);
    actionBtn.setGravity(Gravity.CENTER);
    m.pad(actionBtn, 12, 0);
    actionBtn.setVisibility(GONE);

    end = m.put(row, m.icon(ic_check, m.onAccent), 28, 28, 0);
    m.pad(end, 5, 5);
    end.setVisibility(GONE);

    barGap = m.put(this, new Space(m), MATCH, 10, 0);
    barGap.setVisibility(GONE);

    bar =
        m.put(
            this, new ProgressBar(m, null, android.R.attr.progressBarStyleHorizontal), MATCH, 7, 0);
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

  private void styleSurface() {
    int surface = m.dark ? m.blend(m.panel, m.accent, .14f) : m.blend(Color.WHITE, m.accent, .07f);
    if (m.amoled()) surface = 0xff191919;
    GradientDrawable bg = m.shape(surface, 26);
    bg.setStroke(Math.max(1, m.dp(1)), (m.accent & 0x00ffffff) | (m.dark ? 0x44000000 : 0x33000000));
    setBackground(bg);

    int badgeFill = (m.accent & 0x00ffffff) | (m.dark ? 0x33000000 : 0x22000000);
    iconBadge.setBackground(m.shape(badgeFill, 19));
    symbol.setColorFilter(m.accent);

    message.setTextColor(m.fg);
    detail.setTextColor(m.sub);

    count.setBackground(m.shape(badgeFill, 12));
    count.setTextColor(m.accent);

    end.setBackground(m.shape(m.accent, 14));
    end.setColorFilter(m.onAccent);

    pauseBtn.setColorFilter(m.fg);
    cancelBtn.setColorFilter(m.fg);

    actionBtn.setBackground(m.shape(m.accent, 16));
    actionBtn.setTextColor(m.onAccent);

    LayerDrawable track =
        new LayerDrawable(
            new Drawable[] {
              m.shape((m.fg & 0x00ffffff) | (m.dark ? 0x24000000 : 0x18000000), 4),
              new ScaleDrawable(m.shape(m.accent, 4), Gravity.START, 1f, -1f)
            });
    track.setId(0, android.R.id.background);
    track.setId(1, android.R.id.progress);
    bar.setProgressDrawable(track);
    bar.setIndeterminateTintList(ColorStateList.valueOf(m.accent));
    bar.setProgressBackgroundTintList(
        ColorStateList.valueOf((m.fg & 0x00ffffff) | (m.dark ? 0x24000000 : 0x18000000)));
  }

  private void animateIn() {
    setVisibility(VISIBLE);
    boolean motion = Motion.enabled();
    setAlpha(motion ? 0f : 1f);
    setScaleX(motion ? .86f : 1f);
    setScaleY(motion ? .86f : 1f);
    setTranslationY(motion ? -m.dp(36) : 0);
    if (motion)
      animate()
          .alpha(1f)
          .scaleX(1f)
          .scaleY(1f)
          .translationY(0f)
          .setDuration(260)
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
    lp.topMargin = m.frame.getPaddingTop() + m.dp(8);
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
      bar.setProgress(0);
      barGap.setVisibility(VISIBLE);
      bar.setVisibility(VISIBLE);
      animateIn();
    }
    int total = task.items.size();
    bar.setProgress(done, Motion.enabled());
    if (total > 1) {
      count.setText(done + " / " + total);
      count.setVisibility(VISIBLE);
      detail.setText(Math.round(100f * done / total) + "% complete");
      detail.setVisibility(VISIBLE);
    } else {
      count.setVisibility(GONE);
    }
  }

  void complete(Deletion task, int success) {
    if (!running || transferMode) progress(task, 0);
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
    detail.setVisibility(GONE);
    pauseBtn.setVisibility(GONE);
    cancelBtn.setVisibility(GONE);
    actionBtn.setVisibility(GONE);
    count.setVisibility(GONE);
    int iconColor = error ? m.fg : m.onAccent;
    end.setImageResource(error ? ic_info : ic_check);
    end.setBackground(m.shape(error ? m.raised : m.accent, 14));
    end.setColorFilter(iconColor);
    end.setVisibility(VISIBLE);
    Motion.enter(end, 0, m.dp(6));
    if (total > 1 && !error) {
      bar.setIndeterminate(false);
      bar.setProgress(success, Motion.enabled());
    } else {
      bar.setVisibility(GONE);
      barGap.setVisibility(GONE);
    }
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
      barGap.setVisibility(VISIBLE);
      bar.setVisibility(VISIBLE);
      animateIn();
    }
    pauseBtn.setImageResource(task.paused ? ic_play_arrow : ic_pause);
    pauseBtn.setContentDescription(task.paused ? "Resume transfer" : "Pause transfer");
    detail.setText(task.paused ? "Paused" : task.detail);
    detail.setVisibility(VISIBLE);
    if (task.total > 0) {
      bar.setIndeterminate(false);
      bar.setMax(task.total);
      bar.setProgress(task.completed, Motion.enabled());
      count.setText(task.completed + " / " + task.total);
      count.setVisibility(VISIBLE);
    } else {
      bar.setIndeterminate(!task.paused);
      count.setVisibility(GONE);
    }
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
    if (openAction != null && !error) {
      actionClick = openAction;
      actionBtn.setVisibility(VISIBLE);
      m.touch(actionBtn, m.accent, 16, () -> {
        Runnable r = actionClick;
        actionClick = null;
        collapse();
        if (r != null) r.run();
      });
      end.setVisibility(GONE);
    } else {
      actionBtn.setVisibility(GONE);
      end.setImageResource(error ? ic_info : ic_check);
      end.setBackground(m.shape(error ? m.raised : m.accent, 14));
      end.setColorFilter(error ? m.fg : m.onAccent);
      end.setVisibility(VISIBLE);
      Motion.enter(end, 0, m.dp(6));
    }
    bar.setIndeterminate(false);
    bar.setVisibility(GONE);
    barGap.setVisibility(GONE);
    if (getVisibility() != VISIBLE) animateIn();
    m.ui.postDelayed(timeout, openAction != null ? 4500 : (error ? 5000 : 1800));
  }

  void collapse() {
    if (running || getVisibility() != VISIBLE) return;
    m.ui.removeCallbacks(timeout);
    animate().cancel();
    animate()
        .scaleX(.82f)
        .scaleY(.82f)
        .alpha(0f)
        .translationY(-m.dp(36))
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
}
