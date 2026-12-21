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
  boolean browsing;
  final Runnable follow =
      () -> {
        browsing = false;
        active = -2;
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
          if (data.times.isEmpty()) return;
          int time = data.times.get(index);
          removeCallbacks(follow);
          browsing = false;
          service.seek(time);
          active = -2;
          sync(time);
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
    active = -2;
  }

  void inset(int h) {
    int gap = data != null && !data.times.isEmpty() ? Math.max(0, h / 2 - m.dp(32)) : m.dp(12);
    setPadding(m.dp(14), gap, m.dp(14), gap);
  }

  void display(Lyrics lyrics, int tint) {
    accent = tint;
    if (data == lyrics) {
      invalidateViews();
      return;
    }
    data = lyrics;
    active = -2;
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
            line.setGravity(Gravity.CENTER);
            line.setLineSpacing(m.dp(3), 1);
            line.setText(getItem(i));
            style(line, i, false);
            return line;
          }
        });
  }

  void style(TextView line, int i, boolean animate) {
    boolean current = active == i;
    float scale = current || data.times.isEmpty() ? 1 : .91f;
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
    if (data == null || data.times.isEmpty() || getHeight() == 0 || !isShown()) return;
    int index = data.index(ms);
    if (index == active) return;
    int old = active;
    active = index;
    for (int i = 0; i < getChildCount(); i++) {
      int pos = getFirstVisiblePosition() + i;
      if (pos == index || pos == old) style((TextView) getChildAt(i), pos, true);
    }
    if (browsing) return;
    int target = Math.max(0, index);
    if (!Motion.enabled() || old == -2 || Math.abs(index - old) > 4) setSelectionFromTop(target, 0);
    else smoothScrollToPositionFromTop(target, 0, 330);
  }
}
