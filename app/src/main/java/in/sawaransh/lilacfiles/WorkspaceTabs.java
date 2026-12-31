package in.sawaransh.lilacfiles;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;

/** Persistent segments with a single indicator that follows the measured tab bounds. */
final class WorkspaceTabs extends LinearLayout {
  private final Main m;
  private final TextView[] tabs;
  private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final IntConsumer changed;
  private int selected;
  private float position;
  private ValueAnimator slide;

  WorkspaceTabs(Main m, String[] names, int initial, IntConsumer changed) {
    super(m);
    this.m = m;
    this.changed = changed;
    selected = initial;
    position = initial;
    fill.setColor(m.accent);
    setBackground(m.shape(m.panel, 24));
    m.pad(this, 4, 4);
    setWillNotDraw(false);
    tabs = new TextView[names.length];
    for (int i = 0; i < names.length; i++) {
      int index = i;
      if (i > 0) m.gap(this, 4);
      TextView tab = tabs[i] = m.put(this, m.one(names[i], 13, m.sub, true), 0, 40, 1);
      tab.setGravity(Gravity.CENTER);
      tab.setContentDescription(names[i]);
      tab.setSelected(i == initial);
      m.touch(tab, 0, 20, () -> select(index));
      Motion.press(tab, .96f);
    }
    update(position);
  }

  void select(int index) {
    if (selected == index) return;
    int previous = selected;
    tabs[previous].setSelected(false);
    selected = index;
    tabs[index].setSelected(true);
    if (slide != null) slide.cancel();
    if (!Motion.enabled() || !isLaidOut()) update(index);
    else {
      slide = ValueAnimator.ofFloat(position, index);
      slide.setDuration(225);
      slide.setInterpolator(Motion.EASE);
      slide.addUpdateListener(a -> update((float) a.getAnimatedValue()));
      slide.start();
    }
    changed.accept(index);
  }

  private void update(float value) {
    position = value;
    for (int i = 0; i < tabs.length; i++)
      tabs[i].setTextColor(m.blend(m.sub, m.onAccent, Math.max(0f, 1 - Math.abs(i - value))));
    invalidate();
  }

  @Override protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    int i = (int) position;
    TextView a = tabs[i], b = tabs[Math.min(i + 1, tabs.length - 1)];
    float t = position - i;
    canvas.drawRoundRect(a.getLeft() + (b.getLeft() - a.getLeft()) * t, a.getTop(),
        a.getRight() + (b.getRight() - a.getRight()) * t, a.getBottom(),
        m.dp(20), m.dp(20), fill);
  }

  @Override protected void onDetachedFromWindow() {
    if (slide != null) slide.cancel();
    update(selected);
    super.onDetachedFromWindow();
  }
}
