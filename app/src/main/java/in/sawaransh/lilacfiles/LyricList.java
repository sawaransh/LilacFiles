package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.view.*;
import android.widget.*;

final class LyricList extends ListView {
  View.OnTouchListener swipe;
  final Main m;
  final MusicService service;
  Lyrics data;
  int accent, active = -2;
  boolean browsing, recenter = true;
  final Runnable follow =
      () -> {
        browsing = false;
        recenter = true;
        followPosition();
      };

  void followPosition() {
    sync(service.position());
  }

  LyricList(Main m, MusicService service) {
    super(m);
    this.m = m;
    this.service = service;
    setDivider(null);
    setVerticalScrollBarEnabled(false);
    setClipToPadding(false);
    setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
    setOnItemClickListener(
        (list, v, index, id) -> {
          if (data == null || index < 0 || index >= data.times.size()) return;
          int time = data.times.get(index);
          removeCallbacks(follow);
          browsing = false;
          service.seek(time);
          recenter = false;
          sync(time, v);
        });
    setOnTouchListener(
        (v, e) -> {
          if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            removeCallbacks(follow);
            browsing = true;
          }
          if (e.getActionMasked() == MotionEvent.ACTION_UP
              || e.getActionMasked() == MotionEvent.ACTION_CANCEL) postDelayed(follow, 3600);
          return swipe != null && swipe.onTouch(v, e);
        });
  }

  protected void onDetachedFromWindow() {
    removeCallbacks(follow);
    super.onDetachedFromWindow();
  }

  protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    super.onSizeChanged(w, h, oldW, oldH);
    inset(h);
    recenter = true;
  }

  void inset(int h) {
    int gap = data != null && !data.times.isEmpty() ? Math.max(0, h / 2 - m.dp(32)) : m.dp(12);
    setPadding(m.dp(14), gap, m.dp(14), gap);
  }

  int fontSize() {
    return m.prefs.getInt("lyricSize", data != null && !data.times.isEmpty() ? 23 : 19);
  }

  void format(TextView line) {
    line.setTextSize(fontSize());
    line.setGravity(
        Gravity.CENTER_VERTICAL | m.prefs.getInt("lyricGravity", Gravity.CENTER_HORIZONTAL));
  }

  void controls(LinearLayout box) {
    TextView heading = m.add(box, m.label("", 14, m.sub, true));
    TextView preview = m.add(box, m.label("Lyrics", 19, m.fg, true));
    if (data != null && !data.lines.isEmpty()) preview.setText(data.lines.get(Math.max(0, active)));
    preview.setSingleLine();
    preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
    m.pad(preview, 12, 10);
    preview.setBackground(m.shape(m.panel, 16));
    LinearLayout row = m.add(box, m.row());
    String[] labels = {"Left", "Center", "Right"};
    int[] align = {Gravity.LEFT, Gravity.CENTER_HORIZONTAL, Gravity.RIGHT};
    Runnable refresh =
        () -> {
          heading.setText("Lyrics · " + fontSize() + " sp");
          format(preview);
          for (int i = 0; i < row.getChildCount(); i++) {
            TextView button = (TextView) row.getChildAt(i);
            boolean chosen = align[i] == m.prefs.getInt("lyricGravity", Gravity.CENTER_HORIZONTAL);
            button.setSelected(chosen);
            button.setTextColor(chosen ? m.onChip : m.fg);
            button.setBackground(m.shape(chosen ? m.chip : 0, 24));
          }
        };
    for (int i = 0; i < labels.length; i++) {
      int gravity = align[i];
      TextView button = m.put(row, m.label(labels[i], 14, m.fg, true), 0, 48, 1);
      button.setGravity(Gravity.CENTER);
      button.setContentDescription("Lyrics alignment, " + labels[i]);
      button.setOnClickListener(
          v -> {
            m.prefs.edit().putInt("lyricGravity", gravity).apply();
            refresh.run();
            invalidateViews();
          });
    }
    SeekBar size = m.put(box, new SeekBar(m), Main.MATCH, 48, 0);
    size.setContentDescription("Lyrics font size");
    size.setMin(14);
    size.setMax(36);
    size.setProgress(fontSize());
    size.setProgressTintList(android.content.res.ColorStateList.valueOf(m.accent));
    size.setThumbTintList(android.content.res.ColorStateList.valueOf(m.accent));
    size.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar bar) {}

          public void onStopTrackingTouch(SeekBar bar) {}

          public void onProgressChanged(SeekBar bar, int value, boolean user) {
            if (!user) return;
            m.prefs.edit().putInt("lyricSize", value).apply();
            refresh.run();
            invalidateViews();
          }
        });
    refresh.run();
  }

  void display(Lyrics lyrics, int tint) {
    if (data == lyrics && accent == tint) return;
    accent = tint;
    if (data == lyrics) {
      invalidateViews();
      return;
    }
    data = lyrics;
    active = -2;
    recenter = true;
    browsing = false;
    removeCallbacks(follow);
    inset(getHeight());
    setAdapter(
        new BaseAdapter() {
          public int getCount() {
            return data.lines.size();
          }

          public String getItem(int i) {
            return data.lines.get(i);
          }

          public long getItemId(int i) {
            return i;
          }

          public View getView(int i, View reuse, ViewGroup parent) {
            TextView line =
                reuse == null
                    ? m.label("", data.times.isEmpty() ? 19 : 23, m.fg, true)
                    : (TextView) reuse;
            m.pad(line, 12, 12);
            format(line);
            line.setLineSpacing(m.dp(3), 1);
            line.setText(getItem(i));
            style(line, i, false);
            return line;
          }
        });
  }

  void style(TextView line, int i, boolean animate) {
    boolean current = active == i;
    boolean centered =
        (line.getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.CENTER_HORIZONTAL;
    float scale = current || data.times.isEmpty() || !centered ? 1 : .91f;
    float alpha = current || data.times.isEmpty() ? 1 : .68f;
    line.setTextColor(current ? accent : data.times.isEmpty() ? m.fg : m.sub);
    line.setSelected(current);
    line.animate().cancel();
    if (animate && Motion.enabled())
      line.animate()
          .scaleX(scale)
          .scaleY(scale)
          .alpha(alpha)
          .setDuration(240)
          .setInterpolator(Motion.EASE)
          .start();
    else {
      line.setScaleX(scale);
      line.setScaleY(scale);
      line.setAlpha(alpha);
    }
  }

  void sync(int ms) {
    sync(ms, null);
  }

  private void sync(int ms, View tapped) {
    if (data == null || data.times.isEmpty() || getHeight() == 0 || !isShown()) return;
    int index = data.index(ms);
    // Repositioning the list must preserve the previous highlight until it is cleared.
    boolean jump = recenter;
    recenter = false;
    if (index == active && !jump && tapped == null) return;
    int old = active;
    active = index;
    for (int i = 0; i < getChildCount(); i++) {
      int pos = getFirstVisiblePosition() + i;
      if (jump || pos == index || pos == old) style((TextView) getChildAt(i), pos, !jump);
    }
    if (browsing) return;
    int target = Math.max(0, index);
    if (tapped != null && Motion.enabled()) {
      // Scroll by the measured distance so wrapped lines settle at the same anchor.
      int distance = tapped.getTop() - getPaddingTop();
      smoothScrollBy(distance, 280);
      tapped.animate().cancel();
      tapped.animate().scaleX(.94f).scaleY(.94f).alpha(1f)
          .setDuration(85).setInterpolator(Motion.EASE)
          .withEndAction(() -> {
            if (getPositionForView(tapped) == active)
              style((TextView) tapped, active, true);
          }).start();
    } else if (!Motion.enabled() || jump || Math.abs(index - old) > 4) setSelectionFromTop(target, 0);
    else smoothScrollToPositionFromTop(target, 0, 330);
  }
}
