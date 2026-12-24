package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.animation.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

final class PhotoSurface extends ImageView {
  final MediaStage s;
  final Main m;
  final List<File> files = new ArrayList<>();
  final Map<File, Picture> nearby = new HashMap<>();
  final Set<File> failed = new HashSet<>();
  int pending;
  final ExecutorService decoder = Executors.newSingleThreadExecutor();
  final GestureDetector gestures;
  final ScaleGestureDetector pinch;

  int index, axis, turn;
  float zoom = 1, x, y, page, dy, vx, vy;
  boolean multi, dead;
  ValueAnimator motion;
  final RectF bounds = new RectF();
  final RectF origin = new RectF();

  static final class Picture {
    Drawable image;
    int width, height;
    String type;
  }

  PhotoSurface(MediaStage stage) {
    super(stage.m);
    s = stage;
    m = s.m;
    s.root.addView(this, 0, new FrameLayout.LayoutParams(MATCH, MATCH));
    s.actions();
    gestures =
        new GestureDetector(
            m,
            new GestureDetector.SimpleOnGestureListener() {
              public boolean onDown(MotionEvent e) {
                return true;
              }

              public boolean onSingleTapConfirmed(MotionEvent e) {
                if (dead || s.closing) return true;
                if (zoom == 1 && e.getX() < getWidth() * .09f && index > 0) settle(-1);
                else if (zoom == 1 && e.getX() > getWidth() * .91f && index + 1 < files.size())
                  settle(1);
                else s.toggle();
                return true;
              }

              public boolean onDoubleTap(MotionEvent e) {
                if (!ready()) return true;
                float start = zoom, target = zoom > 1.01f ? 1 : 2.6f, fx = e.getX(), fy = e.getY();
                animateTo(230, t -> scale(start + (target - start) * t, fx, fy), () -> {});
                return true;
              }

              public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float delta) {
                if (!ready() || multi) return true;
                if (zoom > 1) {
                  x -= dx;
                  y -= delta;
                  clamp();
                  invalidate();
                  return true;
                }
                if (axis == 0) axis = Math.abs(dx) > Math.abs(delta) ? 1 : 2;
                if (axis == 1) {
                  page -= dx;
                  if (!can(page < 0 ? 1 : -1)) page *= .65f;
                } else dy -= delta;
                invalidate();
                return true;
              }

              public boolean onFling(MotionEvent a, MotionEvent b, float dx, float delta) {
                vx = dx;
                vy = delta;
                return true;
              }
            });
    pinch =
        new ScaleGestureDetector(
            m,
            new ScaleGestureDetector.SimpleOnScaleGestureListener() {
              public boolean onScale(ScaleGestureDetector d) {
                if (ready()) scale(zoom * d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                return true;
              }
            });
    pinch.setQuickScaleEnabled(false);
    // Retain the search/category order; otherwise browse siblings.
    GridView grid = m.listView;
    if (grid != null && (m.page != 1 || s.file.getParentFile().equals(m.dir))) {
      for (int i = 0; i < grid.getCount(); i++) files.add((File) grid.getItemAtPosition(i));
    }
    boolean hidden = m.hidden;
    decoder.execute(
        () -> {
          Picture initial = decode(s.file);
          List<File> order = new ArrayList<>(files);
          if (!order.contains(s.file)) {
            File[] siblings = s.file.getParentFile().listFiles();
            order.clear();
            if (siblings != null) Collections.addAll(order, siblings);
            order.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
          }
          order.removeIf(
              f ->
                  !f.equals(s.original)
                      && ((!hidden && f.isHidden()) || Disk.kind(f) != 0 || !m.valid(f)));
          if (!order.contains(s.original)) order.add(s.original);
          m.ui.post(
              () -> {
                if (dead || s.closing) return;
                if (initial == null) {
                  s.failed(s.original);
                  return;
                }
                files.clear();
                files.addAll(order);
                index = order.indexOf(s.original);
                nearby.put(s.original, initial);
                display();
                post(
                    () -> {
                      if (ready() && sourceBounds()) {
                        float left = origin.centerX() - getWidth() / 2f,
                            top = origin.centerY() - getHeight() / 2f;
                        transform(left, top, true);
                      }
                    });
              });
        });
  }

  Picture decode(File f) {
    try {
      Picture p = new Picture();
      p.image =
          ImageDecoder.decodeDrawable(
              ImageDecoder.createSource(f),
              (d, i, src) -> {
                p.width = i.getSize().getWidth();
                p.height = i.getSize().getHeight();
                p.type = i.getMimeType();
                double max = Math.min(5500000, Runtime.getRuntime().maxMemory() / 64d);
                double fraction =
                    Math.min(
                        1,
                        Math.min(
                            4096d / Math.max(p.width, p.height),
                            Math.sqrt(max / ((double) p.width * p.height))));
                if (fraction < 1)
                  d.setTargetSize(
                      Math.max(1, (int) (p.width * fraction)),
                      Math.max(1, (int) (p.height * fraction)));
                d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
              });
      return p;
    } catch (Exception | OutOfMemoryError e) {
      return null;
    }
  }

  boolean ready() {
    return getDrawable() != null && !dead && !s.closing;
  }

  boolean can(int d) {
    return index + d >= 0 && index + d < files.size();
  }

  File waiting;

  void advanceAfterDelete() {
    if (dead || s.closing) return;
    // Keep drawing the last frame until the adjacent photo is decoded.
    if (waiting == null) waiting = files.get(can(1) ? index + 1 : index - 1);
    if (failed.contains(waiting)) {
      s.finish();
      return;
    }
    if (nearby.get(waiting) == null) return;
    nearby.remove(files.remove(index));
    index = Math.min(index, files.size() - 1);
    waiting = null;
    display();
    if (Motion.enabled()) {
      setAlpha(.45f);
      animate().alpha(1).setDuration(180).start();
    }
  }

  // Only the displayed image owns a callback and runs its animation.
  static void showImage(ImageView view, Drawable image) {
    Drawable previous = view.getDrawable();
    if (previous instanceof Animatable) ((Animatable) previous).stop();
    view.setImageDrawable(image);
    if (image instanceof Animatable) ((Animatable) image).start();
  }

  void display() {
    File f = files.get(index);
    Picture p = nearby.get(f);
    if (p == null) {
      s.failed(f);
      return;
    }
    showImage(this, p.image);
    turn = 0;
    reset();
    String dims = p.width + " × " + p.height;
    s.update(
        f,
        (index + 1) + " / " + files.size() + "   ·   " + dims + "   ·   " + m.size(f.length()),
        p.type + "  ·  " + dims);
    Set<File> keep = new HashSet<>();
    keep.add(f);
    for (int d : new int[] {-1, 1})
      if (can(d)) {
        File n = files.get(index + d);
        keep.add(n);
        if (!nearby.containsKey(n)) {
          nearby.put(n, null);
          decoder.execute(
              () -> {
                Picture other = decode(n);
                m.ui.post(
                    () -> {
                      if (dead || !nearby.containsKey(n)) return;
                      nearby.put(n, other);
                      invalidate();
                      if (other == null) failed.add(n);
                      if (waiting != null && waiting.equals(n)) {
                        advanceAfterDelete();
                        return;
                      }
                      if (pending != 0 && can(pending) && files.get(index + pending).equals(n)) {
                        int move = pending;
                        pending = 0;
                        if (other == null) s.failed(n);
                        else settle(move);
                      }
                    });
              });
        }
      }
    nearby.keySet().retainAll(keep);
  }

  void rotate() {
    if (ready()) {
      turn = (turn + 1) % 4;
      reset();
      invalidate();
    }
  }

  void reset() {
    zoom = 1;
    x = y = page = dy = 0;
    setScaleX(1);
    setScaleY(1);
    setTranslationX(0);
    setTranslationY(0);
    setClipBounds(null);
  }

  boolean sourceBounds() {
    if (s.source == null || !s.file.equals(s.original) || !s.source.isShown()) return false;
    int[] a = new int[2], b = new int[2];
    s.source.getLocationOnScreen(a);
    getLocationOnScreen(b);
    origin.set(
        a[0] - b[0],
        a[1] - b[1],
        a[0] - b[0] + s.source.getWidth(),
        a[1] - b[1] + s.source.getHeight());
    return origin.width() > 0 && getWidth() > 0;
  }

  void transform(float left, float top, boolean entering) {
    fit(getDrawable(), turn);
    float start = Math.max(origin.width() / bounds.width(), origin.height() / bounds.height());
    animateTo(
        275,
        t -> {
          float u = entering ? t : 1 - t, k = start + (1 - start) * u;
          setScaleX(k);
          setScaleY(k);
          setTranslationX(left * (1 - u));
          setTranslationY(top * (1 - u));
          int w = (int) ((origin.width() / start * (1 - u) + getWidth() * u) / 2),
              h = (int) ((origin.height() / start * (1 - u) + getHeight() * u) / 2);
          setClipBounds(
              new Rect(
                  getWidth() / 2 - w,
                  getHeight() / 2 - h,
                  getWidth() / 2 + w,
                  getHeight() / 2 + h));
        },
        () -> {
          if (entering) reset();
          else s.finish();
        });
  }

  void exit() {
    s.controls(false);
    if (motion != null) motion.cancel();
    if (getDrawable() != null && zoom == 1 && dy == 0 && sourceBounds())
      transform(origin.centerX() - getWidth() / 2f, origin.centerY() - getHeight() / 2f, false);
    else {
      float start = dy;
      animateTo(205, t -> dy = start + (getHeight() - start) * t, s::finish);
    }
  }

  void animateTo(int ms, Consumer<Float> step, Runnable done) {
    if (motion != null) motion.cancel();
    if (!Motion.enabled()) {
      step.accept(1f);
      invalidate();
      done.run();
      return;
    }
    motion = ValueAnimator.ofFloat(0, 1);
    motion.setDuration(ms);
    motion.setInterpolator(Motion.EASE);
    motion.addUpdateListener(
        a -> {
          step.accept((float) a.getAnimatedValue());
          invalidate();
        });
    motion.addListener(
        new AnimatorListenerAdapter() {
          boolean cancelled;

          public void onAnimationCancel(Animator a) {
            cancelled = true;
          }

          public void onAnimationEnd(Animator a) {
            if (!cancelled) done.run();
          }
        });
    motion.start();
  }

  void settle(int d) {
    if (!ready()) return;
    if (zoom > 1 && d != 0) reset();
    if (!can(d)) d = 0;
    pending = 0;
    if (d != 0 && nearby.get(files.get(index + d)) == null) {
      if (failed.contains(files.get(index + d))) {
        s.failed(files.get(index + d));
        return;
      }
      pending = d;
      s.notifyUser("Loading…");
      d = 0;
    }
    final int delta = d;
    float start = page, vertical = dy, end = -delta * (getWidth() + m.dp(12));
    int ms =
        (int)
            Math.max(
                125,
                Math.min(265, 1000 * Math.abs(end - start) / Math.max(m.dp(1200), Math.abs(vx))));
    animateTo(
        ms,
        t -> {
          page = start + (end - start) * t;
          dy = vertical * (1 - t);
        },
        () -> {
          page = dy = 0;
          if (delta != 0) {
            File n = files.get(index + delta);
            if (nearby.get(n) == null) {
              s.notifyUser("Image not ready");
              invalidate();
              return;
            }
            index += delta;
            display();
          }
          invalidate();
        });
  }

  void scale(float z, float fx, float fy) {
    float target = Math.max(1, Math.min(8, z)), r = target / zoom;
    x = x * r + (fx - getWidth() / 2f) * (1 - r);
    y = y * r + (fy - getHeight() / 2f) * (1 - r);
    zoom = target;
    clamp();
    invalidate();
  }

  void fit(Drawable d, int turns) {
    float w = d.getIntrinsicWidth(), h = d.getIntrinsicHeight();
    if (turns % 2 == 1) {
      float t = w;
      w = h;
      h = t;
    }
    float k = Math.min(getWidth() / w, getHeight() / h);
    bounds.set(0, 0, w * k, h * k);
  }

  void clamp() {
    fit(getDrawable(), turn);
    float w = Math.max(0, (bounds.width() * zoom - getWidth()) / 2),
        h = Math.max(0, (bounds.height() * zoom - getHeight()) / 2);
    x = Math.max(-w, Math.min(w, x));
    y = Math.max(-h, Math.min(h, y));
  }

  public boolean onTouchEvent(MotionEvent e) {
    if (s.deleting || waiting != null) return true;
    if (dead || s.closing) return true;
    if (s.info.getVisibility() == View.VISIBLE) {
      if (e.getActionMasked() == MotionEvent.ACTION_UP) s.back();
      return true;
    }
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      if (motion != null && motion.isRunning()) {
        motion.cancel();
        if (getClipBounds() != null) reset();
      }
      pending = 0;
      multi = false;
      axis = 0;
      vx = vy = 0;
    }
    if (e.getPointerCount() > 1) {
      multi = true;
      page = dy = 0;
    }
    pinch.onTouchEvent(e);
    gestures.onTouchEvent(e);
    if (action == MotionEvent.ACTION_CANCEL) settle(0);
    else if (action == MotionEvent.ACTION_UP && !multi) {
      if (axis == 2 && (dy > m.dp(92) || vy > m.dp(850))) s.back();
      else if (axis == 2 && (dy < -m.dp(72) || vy < -m.dp(850))) {
        settle(0);
        s.information();
      } else if (axis != 0 || page != 0 || dy != 0)
        settle(
            axis == 1 && Math.abs(page + vx * .13f) > getWidth() * .22f
                ? (page + vx * .13f < 0 ? 1 : -1)
                : 0);
    }
    return true;
  }

  protected void onDraw(Canvas c) {
    if (getDrawable() == null) return;
    for (int d = -1; d <= 1; d++) {
      if (!can(d) || d != 0 && page == 0) continue;
      Picture p = nearby.get(files.get(index + d));
      if (p == null) continue;
      int turns = d == 0 ? turn : 0;
      float w = p.image.getIntrinsicWidth(), h = p.image.getIntrinsicHeight();
      float scale =
          Math.min(getWidth() / (turns % 2 == 0 ? w : h), getHeight() / (turns % 2 == 0 ? h : w));
      c.save();
      c.translate(
          getWidth() / 2f + page + d * (getWidth() + m.dp(12)) + x, getHeight() / 2f + y + dy);
      c.rotate(turns * 90);
      c.scale(scale * zoom, scale * zoom);
      c.translate(-w / 2, -h / 2);
      p.image.setBounds(0, 0, (int) w, (int) h);
      p.image.draw(c);
      c.restore();
    }
  }

  void release() {
    dead = true;
    if (motion != null) motion.cancel();
    decoder.shutdownNow();
    nearby.clear();
    showImage(this, null);
  }
}
