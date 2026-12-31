package in.sawaransh.lilacfiles;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.view.*;
import android.widget.OverScroller;
import java.util.concurrent.Executor;
import java.util.function.IntConsumer;

/** A continuous PDF viewport. Only the owner opens and closes the renderer, on the same worker. */
final class PdfStrip extends View {
  private final Executor worker;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final IntConsumer changed;
  private final Runnable failed;
  private final Paint white = new Paint();
  private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
  private final android.util.SparseBooleanArray errors = new android.util.SparseBooleanArray();
  private final SparseArray<Float> ratios = new SparseArray<>();
  private final SparseArray<Bitmap> pages = new SparseArray<>();
  private final OverScroller fling;
  private final GestureDetector drag;
  private final ScaleGestureDetector scale;
  private ValueAnimator zoom;
  private PdfRenderer renderer;
  private int first, count, current = -1, requested = -1, turns, lastY;
  private float top, x, factor = 1, estimate = 1.414f;
  private boolean busy, closed, multi;

  PdfStrip(Context context, Executor worker, IntConsumer changed, Runnable failed) {
    super(context);
    white.setColor(Color.WHITE);
    this.worker = worker;
    this.changed = changed;
    this.failed = failed;
    fling = new OverScroller(context);
    scale = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
      @Override public boolean onScale(ScaleGestureDetector d) {
        zoomTo(factor * d.getScaleFactor(), d.getFocusX(), d.getFocusY());
        return true;
      }
    });
    scale.setQuickScaleEnabled(false);
    drag = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
      @Override public boolean onDown(MotionEvent e) { return true; }

      @Override public boolean onDoubleTap(MotionEvent e) {
        animateZoom(factor > 1 ? 1 : 2.5f, e.getX(), e.getY());
        return true;
      }

      @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
        if (b.getPointerCount() == 1 && !scale.isInProgress()) {
          requested = -1;
          x -= dx;
          top -= dy;
          constrain();
        }
        return true;
      }

      @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
        if (multi) return false;
        if (factor == 1 && Math.abs(vx) > Math.abs(vy) * 1.5f) {
          jump(current + (vx < 0 ? 1 : -1));
        } else {
          requested = -1;
          lastY = 0;
          fling.fling(0, 0, 0, (int) vy, 0, 0, -1000000, 1000000);
          postInvalidateOnAnimation();
        }
        return true;
      }
    });
  }

  void open(PdfRenderer pdf, int page) {
    if (closed) return;
    renderer = pdf;
    count = pdf.getPageCount();
    if (count == 0) { failed.run(); return; }
    jump(Math.max(0, Math.min(count - 1, page)));
  }

  private void stop() {
    fling.forceFinished(true);
    if (zoom != null) zoom.cancel();
  }

  void close() {
    closed = true;
    stop();
    pages.clear();
  }

  void jump(int page) {
    if (page < 0 || page >= count) return;
    stop();
    requested = first = page;
    top = 0;
    constrain();
  }

  void rotate() {
    turns = (turns + 1) % 4;
    factor = 1;
    jump(current);
  }

  void smoothZoom(float by) {
    animateZoom(factor * by, getWidth() / 2f, getHeight() / 2f);
  }

  private void animateZoom(float to, float cx, float cy) {
    stop();
    zoom = ValueAnimator.ofFloat(factor, Math.max(1, Math.min(8, to)));
    zoom.setDuration(200);
    zoom.setInterpolator(Motion.EASE);
    zoom.addUpdateListener(a -> zoomTo((float) a.getAnimatedValue(), cx, cy));
    zoom.start();
  }

  private void zoomTo(float value, float cx, float cy) {
    float next = Math.max(1, Math.min(8, value));
    float ratio = next / factor;
    x = cx + (x - cx) * ratio;
    top = cy + (top - cy) * ratio;
    requested = -1;
    factor = next;
    constrain();
  }

  private float height(int page) {
    float ratio = ratios.get(page, estimate);
    return Math.max(1, getWidth() * factor * (turns % 2 == 0 ? ratio : 1 / ratio));
  }

  // Keep coordinates local to the first visible page, even for very long documents.
  private void constrain() {
    if (closed || count == 0 || getWidth() == 0 || getHeight() == 0) return;
    x = Math.max(getWidth() * (1 - factor), Math.min(0, x));
    while (first < count - 1 && top + height(first) <= 0) top += height(first++);
    float bottom = top;
    int end = first;
    while (end < count && bottom < getHeight()) bottom += height(end++);
    if (bottom < getHeight()) top += getHeight() - bottom;
    while (top > 0 && first > 0) top -= height(--first);
    top = Math.min(0, top);
    int page = first;
    if (top + height(first) < Math.min(height(first), getHeight()) * .5f && page < count - 1)
      page++;
    if (end == count && bottom <= getHeight() + .5f && (first > 0 || top < 0)) page = count - 1;
    if (requested >= first && requested < end) page = requested;
    if (page != current) {
      current = page;
      setContentDescription("Page " + (page + 1) + " of " + count);
      changed.accept(page);
    }
    invalidate();
  }

  @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    if (oldW > 0) { top *= (float) w / oldW; x *= (float) w / oldW; }
    constrain();
  }

  @Override public boolean onTouchEvent(MotionEvent e) {
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { stop(); multi = false; }
    if (e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) { stop(); multi = true; }
    scale.onTouchEvent(e);
    drag.onTouchEvent(e);
    return true;
  }

  @Override public void computeScroll() {
    if (fling.computeScrollOffset()) {
      top += fling.getCurrY() - lastY;
      lastY = fling.getCurrY();
      constrain();
    }
  }

  @Override protected void onDraw(Canvas c) {
    if (closed || count == 0) return;
    float y = top, w = getWidth() * factor;
    int p = first;
    for (; p < count && y < getHeight(); p++) {
      float h = height(p);
      Bitmap b = pages.get(p);
      if (b == null) {
        c.drawRect(x, y, x + w, y + h, white);
        if (errors.get(p)) { failed.run(); return; }
        load(p);
      } else {
        c.save();
        c.translate(x + w / 2, y + h / 2);
        c.rotate(turns * 90);
        float halfW = (turns % 2 == 0 ? w : h) / 2;
        float halfH = (turns % 2 == 0 ? h : w) / 2;
        c.drawBitmap(b, null, new RectF(-halfW, -halfH, halfW, halfH), paint);
        c.restore();
      }
      y += h;
    }
    // Pin the visible strip plus one neighbor on either side. A byte-only LRU
    // can evict the first visible page while rendering the last, looping forever.
    for (int i = pages.size() - 1; i >= 0; i--) {
      int key = pages.keyAt(i);
      if (key < first - 1 || key > p) pages.removeAt(i);
    }
    if (p < count && pages.get(p) == null) load(p);
    if (first > 0 && pages.get(first - 1) == null) load(first - 1);
  }

  // One outstanding render keeps fast flings from queueing obsolete pages.
  private void load(int n) {
    if (busy || closed || errors.get(n)) return;
    busy = true;
    int width = getWidth(), viewport = getHeight();
    worker.execute(() -> {
      try (PdfRenderer.Page page = renderer.openPage(n)) {
        int w = page.getWidth(), h = page.getHeight();
        float s = Math.min(2400f / Math.max(w, h), Math.max(1400, width * 1.5f) / w);
        // Bound the pixel budget even for many short pages or a rotated strip.
        double shortSide = Math.min(w, h) / (double) Math.max(w, h);
        double slots = 4 + viewport / (width * shortSide);
        s = Math.min(s, (float) Math.sqrt(10_000_000d / slots / w / h));
        Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(w * s)),
            Math.max(1, Math.round(h * s)), Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.WHITE);
        page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        ui.post(() -> {
          if (closed) return;
          busy = false;
          if (ratios.size() == 0) estimate = (float) h / w;
          ratios.put(n, (float) h / w);
          pages.put(n, b);
          constrain();
        });
      } catch (Exception | LinkageError | OutOfMemoryError error) {
        ui.post(() -> {
          if (closed) return;
          busy = false;
          errors.put(n, true);
          invalidate();
        });
      }
    });
  }
}
