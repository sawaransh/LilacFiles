package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.os.SystemClock;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.File;

/**
 * Draw over the list itself so range selection, grid reflow and split panels retain their parents.
 */
final class FastScroll {
  static final class Grid extends GridView {
    final FastScroll bar;

    Grid(Main m) {
      super(m);
      bar = new FastScroll(m, this);
    }

    @Override protected void onDetachedFromWindow() {
      if (getAdapter() instanceof FileRows) ((FileRows) getAdapter()).stopPrefetch();
      super.onDetachedFromWindow();
    }

    // GridView can pass INVALID_POSITION to its adapter in touch mode with LAYOUT_SPECIFIC.
    // Use its grid-aware selection path, then align the visible row once children exist.
    int pending = -1, offset;
    // setSelection otherwise defers the target until keyboard focus returns in touch mode.
    boolean positioning;

    @Override
    public boolean isInTouchMode() {
      return !positioning && super.isInTouchMode();
    }

    @Override
    public void setSelectionFromTop(int position, int top) {
      if (getCount() == 0) return;
      pending = Math.max(0, Math.min(position, getCount() - 1));
      offset = top;
      positioning = true;
      try {
        setSelection(pending);
      } finally {
        positioning = false;
      }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
      super.onLayout(changed, l, t, r, b);
      if (pending < 0) return;
      int target = Math.min(pending, getCount() - 1);
      pending = -1;
      if (target < 0) return;
      View child = getChildAt(target - getFirstVisiblePosition());
      // GridView.handleDataChanged can override an earlier selection when replacing a
      // listing in touch mode. Place it after that pass, still before the first draw.
      if (child == null) {
        positioning = true;
        try {
          setSelection(target);
          super.layoutChildren();
          child = getChildAt(target - getFirstVisiblePosition());
        } finally {
          positioning = false;
        }
      }
      if (child != null && child.getTop() != offset) {
        // AbsListView caps one scroll at the padded viewport. A visible anchor can
        // sit below that limit when rows extend underneath the floating controls.
        int step = Math.max(1, getHeight() - getPaddingTop() - getPaddingBottom() - 1);
        int distance = child.getTop() - offset;
        while (Math.abs(distance) > step) {
          int delta = distance > 0 ? step : -step;
          scrollListBy(delta);
          distance -= delta;
        }
        scrollListBy(distance);
      }
    }

    public void draw(Canvas c) {
      super.draw(c);
      bar.draw(c);
    }

    public boolean dispatchTouchEvent(MotionEvent e) {
      return bar.touch(e) || super.dispatchTouchEvent(e);
    }
  }

  static final class List extends ListView {
    final FastScroll bar;

    List(Main m) {
      super(m);
      bar = new FastScroll(m, this);
    }

    public void draw(Canvas c) {
      super.draw(c);
      bar.draw(c);
    }

    public boolean dispatchTouchEvent(MotionEvent e) {
      return bar.touch(e) || super.dispatchTouchEvent(e);
    }
  }

  final Main m;
  final AbsListView view;
  final TextPaint ink = new TextPaint(Paint.ANTI_ALIAS_FLAG);
  final boolean enabled;
  int first = -1, target = -1;
  float y, offset;
  long last;
  boolean dragging, shown;

  FastScroll(Main m, AbsListView v) {
    this.m = m;
    view = v;
    enabled = true;
    if (!enabled) return;
    v.setVerticalScrollBarEnabled(false);
    ink.setTextSize(m.dp(14));
    ink.setTypeface(Typeface.DEFAULT_BOLD);
    v.addOnAttachStateChangeListener(
        new View.OnAttachStateChangeListener() {
          public void onViewAttachedToWindow(View v) {}

          public void onViewDetachedFromWindow(View v) {
            release();
          }
        });
  }

  int columns() {
    return view instanceof GridView ? Math.max(1, ((GridView) view).getNumColumns()) : 1;
  }

  float travel() {
    return view.getHeight() - view.getPaddingBottom() - m.dp(68);
  }

  boolean rtl() {
    return view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
  }

  boolean eligible() {
    return enabled
        && travel() > m.dp(52)
        && view.getChildCount() > 0
        && view.getCount() >= Math.max(40, 3 * view.getChildCount());
  }

  void draw(Canvas c) {
    if (!(shown = eligible())) return;
    int index = Math.max(0, view.getFirstVisiblePosition()),
        w = view.getWidth(),
        n = view.getCount();
    long now = SystemClock.uptimeMillis();
    if (index != first) {
      first = index;
      last = now;
    }
    float inset = m.dp(34);
    if (!dragging) {
      int cols = columns();
      float fraction =
          Math.max(0, -view.getChildAt(0).getTop())
              / (float) Math.max(1, view.getChildAt(0).getHeight());
      float ratio = (index + fraction * cols) / Math.max(1, n - view.getChildCount() + cols);
      if (!view.canScrollVertically(1)) ratio = 1;
      y = inset + Math.min(1, ratio) * travel();
    }
    float focus = dragging ? 1 : Math.max(0, Math.min(1, (1200 - (now - last)) / 260f));
    if (!dragging && focus > 0) view.postInvalidateDelayed(Math.max(16, 945 - (now - last)));
    float half = m.dp(3) + m.dp(4) * focus, center = rtl() ? m.dp(5) + half : w - m.dp(5) - half;
    float h = m.dp(19) + focus * m.dp(6);
    ink.setColor(m.accent);
    ink.setAlpha((int) (122 + focus * 133));
    c.drawRoundRect(center - half, y - h, center + half, y + h, half, half, ink);
    if (focus > .5f) {
      ink.setColor(m.onAccent);
      for (int i = -1; i <= 1; i++) c.drawCircle(center, y + m.dp(5) * i, m.dp(1), ink);
    }
    if (!dragging || target < 0 || target >= n) return;
    Object item = view.getItemAtPosition(target);
    String name =
        item instanceof File
            ? ((File) item).getName()
            : item instanceof CloudFolder.Doc
                ? ((CloudFolder.Doc) item).name
                : item instanceof DuplicateScan.Copy
                    ? ((DuplicateScan.Copy) item).file.getName()
                    : "";
    String label =
        TextUtils.ellipsize(
                (target + 1) + " / " + n + (TextUtils.isEmpty(name) ? "" : "  ·  " + name),
                ink,
                Math.max(1, w - m.dp(66)),
                TextUtils.TruncateAt.END)
            .toString();
    float width = ink.measureText(label) + m.dp(24), l = rtl() ? m.dp(28) : w - width - m.dp(28);
    ink.setColor(m.accent);
    c.drawRoundRect(l, y - m.dp(21), l + width, y + m.dp(21), m.dp(22), m.dp(22), ink);
    ink.setColor(m.onAccent);
    c.drawText(label, l + m.dp(12), y - (ink.ascent() + ink.descent()) / 2, ink);
  }

  void release() {
    dragging = false;
    if (m.fastDragging == this) m.fastDragging = null;
    last = SystemClock.uptimeMillis();
    view.invalidate();
  }

  boolean touch(MotionEvent e) {
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      if (!shown
          || !eligible()
          || Math.abs(e.getY() - y) > m.dp(26)
          || (rtl() ? e.getX() : view.getWidth() - e.getX()) > m.dp(27)) return false;
      dragging = true;
      m.fastDragging = this;
      m.sectionSwipe = false;
      m.navx.releaseGesture();
      view.requestDisallowInterceptTouchEvent(true);
      view.smoothScrollBy(0, 0);
      offset = e.getY() - y;
      target = Math.max(0, view.getFirstVisiblePosition());
      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
      view.invalidate();
      return true;
    }
    if (!dragging) return false;
    if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP || !eligible()) {
      release();
      return true;
    }
    if (action == MotionEvent.ACTION_MOVE) {
      float t = Math.min(1, Math.max(0, (e.getY() - offset - m.dp(34)) / travel()));
      y = m.dp(34) + t * travel();
      int cols = columns(), count = view.getCount();
      int pos =
          t >= .995f ? count - 1 : Math.round(t * (count - view.getChildCount()) / cols) * cols;
      if (pos != target) {
        target = pos;
        view.setSelectionFromTop(pos, 0);
      }
      view.invalidate();
    }
    return true;
  }
}
