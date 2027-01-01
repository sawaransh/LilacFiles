package in.sawaransh.lilacfiles;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.view.*;
import android.widget.OverScroller;
import java.util.concurrent.Executor;
import java.util.function.IntConsumer;

/**
 * Continuous PDF viewport with crisp screen-DPI base pages, on-demand High-DPI vector viewport
 * re-rendering when zoomed in, zero-jitter two-finger focal pinch+pan, and 2D inertial fling.
 * Only the owner opens and closes PdfRenderer, on the same worker.
 */
final class PdfStrip extends View {
  private static final class HiResTile {
    final int page;
    final int turns;
    final float renderedFactor;
    final RectF normRect; // [0..1] within the rotated page box
    final Bitmap bitmap;

    HiResTile(int page, int turns, float renderedFactor, RectF normRect, Bitmap bitmap) {
      this.page = page;
      this.turns = turns;
      this.renderedFactor = renderedFactor;
      this.normRect = normRect;
      this.bitmap = bitmap;
    }

    void recycle() {
      if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
    }
  }

  private final Executor worker;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final IntConsumer changed;
  private final Runnable failed;
  private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
  private final SparseBooleanArray errors = new SparseBooleanArray();
  private final SparseArray<Float> ratios = new SparseArray<>();
  private final SparseArray<Bitmap> pages = new SparseArray<>();
  private final SparseArray<HiResTile> hiResTiles = new SparseArray<>();
  private final OverScroller fling;
  private final GestureDetector tapDetector;
  private final float pageGapPx;
  private ValueAnimator zoomAnim;
  private PdfRenderer renderer;

  private int first, count, current = -1, requested = -1, turns;
  private int lastFlingX, lastFlingY;
  private float top, x, factor = 1f, estimate = 1.414f;
  private boolean busy, hiResBusy, closed;
  private int hiResGeneration;

  // Direct pointer tracking eliminates pointer-lift jumps and focal drift during 2-finger pinch+pan
  private boolean pinching;
  private int activePointerId = MotionEvent.INVALID_POINTER_ID;
  private float lastTouchX, lastTouchY;
  private float prevFocusX, prevFocusY, prevSpan;
  private VelocityTracker velocityTracker;

  private final Runnable requestHiResRunnable = this::triggerHiResRender;

  PdfStrip(Context context, Executor worker, IntConsumer changed, Runnable failed) {
    super(context);
    white.setColor(Color.WHITE);
    shadow.setColor(0x1E000000);
    pageGapPx = Math.round(6f * context.getResources().getDisplayMetrics().density);
    this.worker = worker;
    this.changed = changed;
    this.failed = failed;
    fling = new OverScroller(context);
    tapDetector =
        new GestureDetector(
            context,
            new GestureDetector.SimpleOnGestureListener() {
              @Override
              public boolean onDown(MotionEvent e) {
                return true;
              }

              @Override
              public boolean onDoubleTap(MotionEvent e) {
                float target = factor > 1.08f ? 1f : 2.6f;
                animateZoom(target, e.getX(), e.getY());
                return true;
              }
            });
  }

  void open(PdfRenderer pdf, int page) {
    if (closed) return;
    renderer = pdf;
    count = pdf.getPageCount();
    if (count == 0) {
      failed.run();
      return;
    }
    jump(Math.max(0, Math.min(count - 1, page)));
  }

  private void stopMotion() {
    fling.forceFinished(true);
    if (zoomAnim != null) {
      zoomAnim.cancel();
      zoomAnim = null;
    }
  }

  private void clearHiRes() {
    hiResGeneration++;
    ui.removeCallbacks(requestHiResRunnable);
    for (int i = 0; i < hiResTiles.size(); i++) hiResTiles.valueAt(i).recycle();
    hiResTiles.clear();
  }

  void close() {
    closed = true;
    stopMotion();
    clearHiRes();
    for (int i = 0; i < pages.size(); i++) {
      Bitmap b = pages.valueAt(i);
      if (b != null && !b.isRecycled()) b.recycle();
    }
    pages.clear();
    if (velocityTracker != null) {
      velocityTracker.recycle();
      velocityTracker = null;
    }
  }

  void jump(int page) {
    if (page < 0 || page >= count) return;
    stopMotion();
    requested = first = page;
    top = 0;
    constrain();
    scheduleHiRes(80);
  }

  void rotate() {
    turns = (turns + 1) % 4;
    factor = 1f;
    x = 0f;
    clearHiRes();
    jump(Math.max(0, current));
  }

  void smoothZoom(float by) {
    animateZoom(factor * by, getWidth() / 2f, getHeight() / 2f);
  }

  private void animateZoom(float to, final float cx, final float cy) {
    stopMotion();
    final float clamped = Math.max(1f, Math.min(8f, to));
    if (Math.abs(clamped - factor) < 0.005f) return;
    zoomAnim = ValueAnimator.ofFloat(factor, clamped);
    zoomAnim.setDuration(210);
    zoomAnim.setInterpolator(Motion.EASE);
    zoomAnim.addUpdateListener(
        a -> {
          zoomTo((float) a.getAnimatedValue(), cx, cy, cx, cy);
        });
    zoomAnim.addListener(
        new android.animation.AnimatorListenerAdapter() {
          @Override
          public void onAnimationEnd(android.animation.Animator animation) {
            if (factor <= 1.15f) clearHiRes();
            else scheduleHiRes(40);
          }
        });
    zoomAnim.start();
  }

  /** Focal-preserving zoom + simultaneous 2-finger pan from (oldFx, oldFy) -> (newFx, newFy). */
  private void zoomTo(float value, float oldFx, float oldFy, float newFx, float newFy) {
    float next = Math.max(1f, Math.min(8f, value));
    float ratio = next / Math.max(0.001f, factor);
    x = newFx + (x - oldFx) * ratio;
    top = newFy + (top - oldFy) * ratio;
    requested = -1;
    factor = next;
    if (factor <= 1.12f) clearHiRes();
    constrain();
  }

  private float pageHeight(int page) {
    float ratio = ratios.get(page, estimate);
    return Math.max(1f, getWidth() * factor * (turns % 2 == 0 ? ratio : 1f / ratio));
  }

  private float slotHeight(int page) {
    return pageHeight(page) + (page < count - 1 ? pageGapPx : 0f);
  }

  // Keep coordinates local to the first visible page, even for 1,000+ page documents.
  private void constrain() {
    if (closed || count == 0 || getWidth() == 0 || getHeight() == 0) return;
    x = Math.max(getWidth() * (1f - factor), Math.min(0f, x));
    while (first < count - 1 && top + slotHeight(first) <= 0f) {
      top += slotHeight(first++);
    }
    float bottom = top;
    int end = first;
    while (end < count && bottom < getHeight()) {
      bottom += slotHeight(end++);
    }
    if (bottom < getHeight()) {
      top += getHeight() - bottom;
    }
    while (top > 0f && first > 0) {
      top -= slotHeight(--first);
    }
    if (first == 0 && bottom < getHeight()) {
      // Short single-page landscape PDF: center vertically
      float totalH = 0f;
      for (int i = 0; i < count; i++) totalH += slotHeight(i);
      if (totalH < getHeight()) top = (getHeight() - totalH) / 2f;
      else top = Math.min(0f, top);
    } else {
      top = Math.min(0f, top);
    }

    int page = first;
    if (top + pageHeight(first) < Math.min(pageHeight(first), getHeight()) * .5f
        && page < count - 1) {
      page++;
    }
    if (end == count && bottom <= getHeight() + .5f && (first > 0 || top < 0)) {
      page = count - 1;
    }
    if (requested >= first && requested < end) page = requested;
    if (page != current) {
      current = page;
      setContentDescription("Page " + (page + 1) + " of " + count);
      changed.accept(page);
    }
    invalidate();
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    if (oldW > 0) {
      top *= (float) w / oldW;
      x *= (float) w / oldW;
    }
    clearHiRes();
    constrain();
    scheduleHiRes(100);
  }

  private static float pointerSpan(MotionEvent e) {
    float dx = e.getX(1) - e.getX(0);
    float dy = e.getY(1) - e.getY(0);
    return (float) Math.hypot(dx, dy);
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (closed || count == 0) return false;
    tapDetector.onTouchEvent(e);

    int action = e.getActionMasked();
    if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
    velocityTracker.addMovement(e);

    switch (action) {
      case MotionEvent.ACTION_DOWN: {
        stopMotion();
        ui.removeCallbacks(requestHiResRunnable);
        pinching = false;
        activePointerId = e.getPointerId(0);
        lastTouchX = e.getX(0);
        lastTouchY = e.getY(0);
        getParent().requestDisallowInterceptTouchEvent(true);
        break;
      }

      case MotionEvent.ACTION_POINTER_DOWN: {
        stopMotion();
        ui.removeCallbacks(requestHiResRunnable);
        if (e.getPointerCount() >= 2) {
          pinching = true;
          prevSpan = Math.max(16f, pointerSpan(e));
          prevFocusX = (e.getX(0) + e.getX(1)) / 2f;
          prevFocusY = (e.getY(0) + e.getY(1)) / 2f;
        }
        break;
      }

      case MotionEvent.ACTION_MOVE: {
        if (pinching && e.getPointerCount() >= 2) {
          float span = Math.max(16f, pointerSpan(e));
          float fx = (e.getX(0) + e.getX(1)) / 2f;
          float fy = (e.getY(0) + e.getY(1)) / 2f;
          float scaleDelta = span / Math.max(16f, prevSpan);
          zoomTo(factor * scaleDelta, prevFocusX, prevFocusY, fx, fy);
          prevSpan = span;
          prevFocusX = fx;
          prevFocusY = fy;
        } else if (!pinching) {
          int idx = e.findPointerIndex(activePointerId);
          if (idx >= 0) {
            float cx = e.getX(idx), cy = e.getY(idx);
            float dx = cx - lastTouchX, dy = cy - lastTouchY;
            lastTouchX = cx;
            lastTouchY = cy;
            if (Math.abs(dx) > 0.2f || Math.abs(dy) > 0.2f) {
              requested = -1;
              x += dx;
              top += dy;
              constrain();
            }
          }
        }
        break;
      }

      case MotionEvent.ACTION_POINTER_UP: {
        int upIdx = e.getActionIndex();
        if (e.getPointerCount() - 1 >= 2) {
          // Still >= 2 fingers touching: re-seed pinch centroid from first two remaining fingers
          int i0 = upIdx == 0 ? 1 : 0;
          int i1 = (upIdx <= 1) ? 2 : 1;
          float dx = e.getX(i1) - e.getX(i0);
          float dy = e.getY(i1) - e.getY(i0);
          prevSpan = Math.max(16f, (float) Math.hypot(dx, dy));
          prevFocusX = (e.getX(i0) + e.getX(i1)) / 2f;
          prevFocusY = (e.getY(i0) + e.getY(i1)) / 2f;
        } else {
          // Transitioning smoothly from 2 fingers -> 1 finger with zero jump!
          pinching = false;
          int remIdx = upIdx == 0 ? 1 : 0;
          activePointerId = e.getPointerId(remIdx);
          lastTouchX = e.getX(remIdx);
          lastTouchY = e.getY(remIdx);
          if (velocityTracker != null) velocityTracker.clear();
          scheduleHiRes(80);
        }
        break;
      }

      case MotionEvent.ACTION_UP: {
        if (!pinching && velocityTracker != null) {
          velocityTracker.computeCurrentVelocity(1000, ViewConfiguration.get(getContext()).getScaledMaximumFlingVelocity());
          float vx = velocityTracker.getXVelocity(activePointerId);
          float vy = velocityTracker.getYVelocity(activePointerId);
          float minFling = ViewConfiguration.get(getContext()).getScaledMinimumFlingVelocity();
          if (Math.hypot(vx, vy) > minFling) {
            requested = -1;
            lastFlingX = 0;
            lastFlingY = 0;
            fling.fling(
                0,
                0,
                factor > 1.01f ? Math.round(vx) : 0,
                Math.round(vy),
                -3_000_000,
                3_000_000,
                -3_000_000,
                3_000_000);
            postInvalidateOnAnimation();
          } else {
            scheduleHiRes(70);
          }
        } else {
          scheduleHiRes(70);
        }
        pinching = false;
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        if (velocityTracker != null) {
          velocityTracker.recycle();
          velocityTracker = null;
        }
        getParent().requestDisallowInterceptTouchEvent(false);
        break;
      }

      case MotionEvent.ACTION_CANCEL: {
        pinching = false;
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        if (velocityTracker != null) {
          velocityTracker.recycle();
          velocityTracker = null;
        }
        scheduleHiRes(90);
        break;
      }
    }
    return true;
  }

  @Override
  public void computeScroll() {
    if (fling.computeScrollOffset()) {
      int cx = fling.getCurrX(), cy = fling.getCurrY();
      x += cx - lastFlingX;
      top += cy - lastFlingY;
      lastFlingX = cx;
      lastFlingY = cy;
      constrain();
      postInvalidateOnAnimation();
    } else if (factor > 1.15f && !pinching && activePointerId == MotionEvent.INVALID_POINTER_ID) {
      // Fling just came to rest while zoomed in — sharpen visible viewport if needed
      if (!needsNoHiResRefresh()) scheduleHiRes(50);
    }
  }

  private void scheduleHiRes(long delayMs) {
    ui.removeCallbacks(requestHiResRunnable);
    if (closed || renderer == null || factor <= 1.15f) return;
    ui.postDelayed(requestHiResRunnable, delayMs);
  }

  private boolean needsNoHiResRefresh() {
    if (factor <= 1.15f || getWidth() <= 0 || getHeight() <= 0) return true;
    float y = top, w = getWidth() * factor;
    for (int p = first; p < count && y < getHeight(); p++) {
      float h = pageHeight(p);
      float visL = Math.max(0f, x), visT = Math.max(0f, y);
      float visR = Math.min(getWidth(), x + w), visB = Math.min(getHeight(), y + h);
      if (visR - visL > 4f && visB - visT > 4f) {
        HiResTile tile = hiResTiles.get(p);
        if (tile == null
            || tile.turns != turns
            || Math.abs(tile.renderedFactor - factor) / factor > 0.14f) return false;
        float nL = (visL - x) / w, nT = (visT - y) / h;
        float nR = (visR - x) / w, nB = (visB - y) / h;
        if (nL < tile.normRect.left - 0.01f
            || nT < tile.normRect.top - 0.01f
            || nR > tile.normRect.right + 0.01f
            || nB > tile.normRect.bottom + 0.01f) return false;
      }
      y += slotHeight(p);
    }
    return true;
  }

  private void triggerHiResRender() {
    if (closed
        || hiResBusy
        || renderer == null
        || factor <= 1.15f
        || getWidth() <= 0
        || getHeight() <= 0) return;

    // Collect at most 2 visible page slices overlapping the current screen
    final int gen = ++hiResGeneration;
    final int viewW = getWidth(), viewH = getHeight();
    final int snapTurns = turns;
    final float snapFactor = factor;
    final float w = viewW * snapFactor;

    final int[] targetPages = {-1, -1};
    final RectF[] targetNorms = new RectF[2];
    final int[] tileWidths = new int[2], tileHeights = new int[2];
    int found = 0;

    float y = top;
    for (int p = first; p < count && y < viewH && found < 2; p++) {
      float h = pageHeight(p);
      // Slight overscan (12% of screen) so small micro-pans remain crisp without re-rendering
      float padX = viewW * 0.12f, padY = viewH * 0.12f;
      float visL = Math.max(x, -padX);
      float visT = Math.max(y, -padY);
      float visR = Math.min(x + w, viewW + padX);
      float visB = Math.min(y + h, viewH + padY);
      if (visR - visL > 8f && visB - visT > 8f) {
        int tw = Math.max(1, Math.min(2560, Math.round(visR - visL)));
        int th = Math.max(1, Math.min(2560, Math.round(visB - visT)));
        RectF norm =
            new RectF(
                (visL - x) / w,
                (visT - y) / h,
                (visR - x) / w,
                (visB - y) / h);
        HiResTile existing = hiResTiles.get(p);
        boolean freshEnough =
            existing != null
                && existing.turns == snapTurns
                && Math.abs(existing.renderedFactor - snapFactor) / snapFactor <= 0.10f
                && existing.normRect.left <= (Math.max(0f, x) - x) / w + 0.005f
                && existing.normRect.top <= (Math.max(0f, y) - y) / h + 0.005f
                && existing.normRect.right >= (Math.min(viewW, x + w) - x) / w - 0.005f
                && existing.normRect.bottom >= (Math.min(viewH, y + h) - y) / h - 0.005f;
        if (!freshEnough) {
          targetPages[found] = p;
          targetNorms[found] = norm;
          tileWidths[found] = tw;
          tileHeights[found] = th;
          found++;
        }
      }
      y += slotHeight(p);
    }

    if (found == 0) return;
    final int countToRender = found;
    hiResBusy = true;

    worker.execute(
        () -> {
          HiResTile[] rendered = new HiResTile[countToRender];
          try {
            for (int i = 0; i < countToRender; i++) {
              if (closed || gen != hiResGeneration) break;
              int pageIdx = targetPages[i];
              RectF norm = targetNorms[i];
              int tw = tileWidths[i], th = tileHeights[i];

              try (PdfRenderer.Page page = renderer.openPage(pageIdx)) {
                int pdfW = Math.max(1, page.getWidth());
                int pdfH = Math.max(1, page.getHeight());
                float fullW = tw / Math.max(0.001f, norm.width());
                float fullH = th / Math.max(0.001f, norm.height());
                float unrotW = snapTurns % 2 == 0 ? fullW : fullH;
                float unrotH = snapTurns % 2 == 0 ? fullH : fullW;

                Matrix m = new Matrix();
                m.postTranslate(-pdfW / 2f, -pdfH / 2f);
                m.postScale(unrotW / pdfW, unrotH / pdfH);
                if (snapTurns != 0) m.postRotate(snapTurns * 90f);
                m.postTranslate(fullW / 2f - norm.left * fullW, fullH / 2f - norm.top * fullH);

                Bitmap bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.WHITE);
                page.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                rendered[i] = new HiResTile(pageIdx, snapTurns, snapFactor, norm, bmp);
              }
            }
          } catch (Throwable ignored) {
          }

          ui.post(
              () -> {
                hiResBusy = false;
                if (closed || gen != hiResGeneration) {
                  for (HiResTile t : rendered) if (t != null) t.recycle();
                  if (!closed && factor > 1.15f && !needsNoHiResRefresh()) scheduleHiRes(50);
                  return;
                }
                // Evict tiles outside visible window
                for (int i = hiResTiles.size() - 1; i >= 0; i--) {
                  int pk = hiResTiles.keyAt(i);
                  if (pk < first - 1 || pk > first + 2) {
                    hiResTiles.valueAt(i).recycle();
                    hiResTiles.removeAt(i);
                  }
                }
                for (HiResTile t : rendered) {
                  if (t == null) continue;
                  HiResTile old = hiResTiles.get(t.page);
                  if (old != null) old.recycle();
                  hiResTiles.put(t.page, t);
                }
                invalidate();
              });
        });
  }

  @Override
  protected void onDraw(Canvas c) {
    if (closed || count == 0) return;
    float y = top, w = getWidth() * factor;
    int p = first;
    for (; p < count && y < getHeight(); p++) {
      float h = pageHeight(p);
      // Subtle elevation shadow under each page
      c.drawRect(x, y + 2f, x + w, y + h + 3f, shadow);

      Bitmap b = pages.get(p);
      if (b == null) {
        c.drawRect(x, y, x + w, y + h, white);
        if (errors.get(p)) {
          failed.run();
          return;
        }
        loadBasePage(p);
      } else {
        c.save();
        c.translate(x + w / 2f, y + h / 2f);
        c.rotate(turns * 90f);
        float halfW = (turns % 2 == 0 ? w : h) / 2f;
        float halfH = (turns % 2 == 0 ? h : w) / 2f;
        c.drawBitmap(b, null, new RectF(-halfW, -halfH, halfW, halfH), paint);
        c.restore();

        // Overlay High-DPI zoomed viewport tile when available
        if (factor > 1.15f) {
          HiResTile tile = hiResTiles.get(p);
          if (tile != null && tile.turns == turns && !tile.bitmap.isRecycled()) {
            RectF dst =
                new RectF(
                    x + tile.normRect.left * w,
                    y + tile.normRect.top * h,
                    x + tile.normRect.right * w,
                    y + tile.normRect.bottom * h);
            c.drawBitmap(tile.bitmap, null, dst, paint);
          }
        }
      }
      y += slotHeight(p);
    }

    // Pin visible strip plus one neighbor on either side
    for (int i = pages.size() - 1; i >= 0; i--) {
      int key = pages.keyAt(i);
      if (key < first - 1 || key > p) {
        Bitmap old = pages.valueAt(i);
        pages.removeAt(i);
        if (old != null && !old.isRecycled()) old.recycle();
      }
    }
    if (p < count && pages.get(p) == null) loadBasePage(p);
    if (first > 0 && pages.get(first - 1) == null) loadBasePage(first - 1);
  }

  // One outstanding base render keeps fast flings from queueing obsolete pages.
  private void loadBasePage(int n) {
    if (busy || closed || errors.get(n) || renderer == null) return;
    busy = true;
    int width = Math.max(720, getWidth()), viewport = Math.max(720, getHeight());
    worker.execute(
        () -> {
          try (PdfRenderer.Page page = renderer.openPage(n)) {
            int w = Math.max(1, page.getWidth()), h = Math.max(1, page.getHeight());
            // Crisp 1.45x screen-DPI base bitmap (up to 2600px long edge) so 1x reading is razor-sharp!
            float targetW = Math.max(1600f, width * 1.45f);
            float s = Math.min(2600f / Math.max(w, h), targetW / w);
            double shortSide = Math.min(w, h) / (double) Math.max(w, h);
            double slots = Math.max(3.0, 2.5 + viewport / Math.max(1.0, width * shortSide));
            s = Math.min(s, (float) Math.sqrt(18_000_000d / slots / w / h));
            Bitmap b =
                Bitmap.createBitmap(
                    Math.max(1, Math.round(w * s)),
                    Math.max(1, Math.round(h * s)),
                    Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            ui.post(
                () -> {
                  if (closed) {
                    b.recycle();
                    return;
                  }
                  busy = false;
                  float newRatio = (float) h / w;
                  if (ratios.size() == 0) estimate = newRatio;
                  ratios.put(n, newRatio);
                  Bitmap prev = pages.get(n);
                  pages.put(n, b);
                  if (prev != null && prev != b && !prev.isRecycled()) prev.recycle();
                  constrain();
                  if (factor > 1.15f) scheduleHiRes(40);
                });
          } catch (Exception | LinkageError | OutOfMemoryError error) {
            ui.post(
                () -> {
                  if (closed) return;
                  busy = false;
                  errors.put(n, true);
                  invalidate();
                });
          }
        });
  }
}
