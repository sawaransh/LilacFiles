package in.sawaransh.lilacfiles;

import android.animation.*;
import android.view.*;
import java.util.*;

/** A short shared-axis transition for drill-downs. The dock animates independently. */
final class PageMotion {
  final Main m;
  private int shown = -1;
  private ValueAnimator animator;
  private final List<View> outgoing = new ArrayList<>(), incoming = new ArrayList<>();
  private int direction;
  private View origin;
  private boolean search;
  private float anchorX, anchorY;

  PageMotion(Main m) {
    this.m = m;
  }

  void finish() {
    if (animator != null) animator.end();
  }

  void before() {
    finish();
    int from = shown, to = m.page;
    shown = to;
    direction = 0;
    if (from < 0
        || from == to
        || !m.all
        || !m.frame.isLaidOut()
        || !Motion.enabled()
        || from == 6
        || to == 6) return;
    search = from == 5 || to == 5;
    if (!search && !(from == 0 && (to == 1 || to == 4) || to == 0 && (from == 1 || from == 4)))
      return;
    direction = search ? (to == 5 ? 1 : -1) : to == 0 ? -1 : 1;
    if (to == 5) {
      View icon = origin = m.frame.findViewWithTag("searchAnchor");
      anchorX = m.frame.getWidth() * .75f;
      anchorY = m.frame.getPaddingTop() + m.dp(32);
      if (icon != null && icon.isShown()) {
        int[] at = new int[2], base = new int[2];
        icon.getLocationInWindow(at);
        m.frame.getLocationInWindow(base);
        anchorX = at[0] - base[0] + icon.getWidth() / 2f;
        anchorY = at[1] - base[1] + icon.getHeight() / 2f;
      }
    }
    // Move the old content to the non-interactive overlay for just the outgoing frames.
    for (int i = 0; i < m.frame.getChildCount(); i++) {
      View v = m.frame.getChildAt(i);
      if (v != m.footer && v.getVisibility() == View.VISIBLE && v.getWidth() > 0) outgoing.add(v);
    }
    for (View v : outgoing) {
      // Never draw an outgoing scrolling page over the independently animated dock.
      if (m.dock != null && v.getBottom() > m.footer.getTop()) {
        v.setClipBounds(
            new android.graphics.Rect(
                0, 0, v.getWidth(), Math.max(0, m.footer.getTop() - v.getTop())));
      }
      m.frame.removeView(v);
      m.frame.getOverlay().add(v);
    }
  }

  void after() {
    if (direction == 0) return;
    if (search && direction < 0) origin = m.frame.findViewWithTag("searchAnchor");
    if (origin != null) origin.setAlpha(0f);
    for (int i = 0; i < m.frame.getChildCount(); i++) {
      View part = m.frame.getChildAt(i);
      if (part != m.footer && part.getVisibility() == View.VISIBLE) incoming.add(part);
    }
    float dx =
        (m.frame.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -1 : 1) * direction * m.dp(24);
    animator = ValueAnimator.ofFloat(0, 1);
    animator.setDuration(search ? 300 : 245);
    animator.setInterpolator(Motion.EASE);
    animator.addUpdateListener(a -> apply((float) a.getAnimatedValue(), dx));
    animator.addListener(
        new AnimatorListenerAdapter() {
          @Override
          public void onAnimationEnd(Animator a) {
            for (View v : outgoing) {
              m.frame.getOverlay().remove(v);
              v.setClipBounds(null);
              v.setTranslationX(0);
              v.setAlpha(1);
            }
            if (origin != null) origin.setAlpha(1);
            origin = null;
            outgoing.clear();
            incoming.clear();
            animator = null;
          }
        });
    apply(0, dx);
    animator.start();
  }

  private void apply(float t, float dx) {
    for (View v : outgoing) {
      if (v instanceof SearchBar) {
        ((SearchBar) v).reveal(1 - t, anchorX, anchorY);
        continue;
      }
      v.setAlpha(Math.max(0, 1 - t * 1.95f));
      if (!search) v.setTranslationX(-dx * .6f * t);
    }
    for (View v : incoming) {
      if (v instanceof SearchBar) {
        ((SearchBar) v).reveal(t, anchorX, anchorY);
        continue;
      }
      v.setAlpha(Math.max(0, (t - .23f) / .77f));
      if (!search) v.setTranslationX(dx * (1 - t));
    }
  }
}
