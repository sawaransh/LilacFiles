package in.sawaransh.lilacfiles;

import android.animation.*;
import android.view.View;
import android.view.animation.PathInterpolator;

/** Short, interruptible transitions. Keep the final layout and hit targets stable. */
final class Motion {
  static final PathInterpolator EASE = new PathInterpolator(.2f, 0f, 0f, 1f);

  static boolean enabled() {
    return ValueAnimator.areAnimatorsEnabled();
  }

  static void fade(View view) {
    if (!enabled()) return;
    view.animate().cancel();
    view.setAlpha(.55f);
    view.animate().alpha(1).setDuration(155).setInterpolator(EASE).start();
  }

  static void enter(View v, float x, float y) {
    v.animate().cancel();
    v.setTranslationX(enabled() ? x : 0);
    v.setTranslationY(enabled() ? y : 0);

    if (enabled())
      v.animate().translationX(0).translationY(0).setDuration(190).setInterpolator(EASE).start();
  }

  static void animatePopupOpen(
      View panel,
      int startPx,
      int radiusPx,
      boolean fromBottom,
      boolean rtl,
      java.util.function.Consumer<Animator> tracker) {
    panel.addOnLayoutChangeListener(
        new View.OnLayoutChangeListener() {
          @Override
          public void onLayoutChange(
              View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
            v.removeOnLayoutChangeListener(this);
            int w = r - l, h = b - t;
            if (!enabled() || w <= 0 || h <= 0) {
              v.setClipBounds(null);
              v.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
              return;
            }
            int sw = Math.min(w, startPx), sh = Math.min(h, startPx);
            int sLeft = rtl ? 0 : w - sw;
            int sRight = rtl ? sw : w;
            int sTop = fromBottom ? h - sh : 0;
            int sBottom = fromBottom ? h : sh;
            final android.graphics.Rect cur = new android.graphics.Rect(sLeft, sTop, sRight, sBottom);
            v.setClipBounds(null);
            v.setOutlineProvider(
                new android.view.ViewOutlineProvider() {
                  @Override
                  public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(cur, radiusPx);
                  }
                });
            v.invalidateOutline();
            v.setAlpha(0.45f);
            v.animate().alpha(1f).setDuration(140).setInterpolator(EASE).start();

            ValueAnimator reveal = ValueAnimator.ofFloat(0f, 1f);
            reveal.setDuration(210);
            reveal.setInterpolator(EASE);
            reveal.addUpdateListener(
                anim -> {
                  float f = (float) anim.getAnimatedValue();
                  cur.set(
                      Math.round(sLeft * (1f - f)),
                      Math.round(sTop * (1f - f)),
                      Math.round(sRight + (v.getWidth() - sRight) * f),
                      Math.round(sBottom + (v.getHeight() - sBottom) * f));
                  v.invalidateOutline();
                });
            reveal.addListener(
                new AnimatorListenerAdapter() {
                  @Override
                  public void onAnimationEnd(Animator animation) {
                    v.setAlpha(1f);
                    v.setClipBounds(null);
                    v.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
                    v.invalidateOutline();
                    if (tracker != null) tracker.accept(null);
                  }
                });
            if (tracker != null) tracker.accept(reveal);
            reveal.start();
          }
        });
  }

  static void animatePopupExpand(
      View panel,
      View content,
      int oldH,
      int radiusPx,
      boolean fromBottom,
      java.util.function.Consumer<Animator> tracker) {
    if (!enabled() || oldH <= 0) {
      panel.setClipBounds(null);
      panel.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
      content.setTranslationY(0f);
      return;
    }
    panel.addOnLayoutChangeListener(
        new View.OnLayoutChangeListener() {
          @Override
          public void onLayoutChange(
              View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
            v.removeOnLayoutChangeListener(this);
            int newW = r - l, newH = b - t;
            if (!enabled() || newW <= 0 || newH <= oldH) {
              v.setClipBounds(null);
              v.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
              content.setTranslationY(0f);
              fade(content);
              return;
            }
            final int[] edge = {fromBottom ? (newH - oldH) : oldH};
            v.setClipBounds(null);
            v.setOutlineProvider(
                new android.view.ViewOutlineProvider() {
                  @Override
                  public void getOutline(View view, android.graphics.Outline outline) {
                    if (fromBottom) {
                      outline.setRoundRect(
                          0, edge[0], view.getWidth(), view.getHeight(), radiusPx);
                    } else {
                      outline.setRoundRect(0, 0, view.getWidth(), edge[0], radiusPx);
                    }
                  }
                });
            v.invalidateOutline();
            if (fromBottom) content.setTranslationY(newH - oldH);

            ValueAnimator expand =
                ValueAnimator.ofInt(fromBottom ? (newH - oldH) : oldH, fromBottom ? 0 : newH);
            expand.setDuration(225);
            expand.setInterpolator(EASE);
            expand.addUpdateListener(
                anim -> {
                  int val = (int) anim.getAnimatedValue();
                  edge[0] = val;
                  v.invalidateOutline();
                  if (fromBottom) content.setTranslationY(val);
                });
            expand.addListener(
                new AnimatorListenerAdapter() {
                  @Override
                  public void onAnimationEnd(Animator animation) {
                    content.setTranslationY(0f);
                    v.setClipBounds(null);
                    v.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
                    v.invalidateOutline();
                    if (tracker != null) tracker.accept(null);
                  }
                });
            if (tracker != null) tracker.accept(expand);
            fade(content);
            expand.start();
          }
        });
  }

  static void press(View view, float scale) {
    if (!enabled()) return;
    StateListAnimator states = new StateListAnimator();
    for (boolean down : new boolean[] {true, false}) {
      float target = down ? scale : 1;
      ObjectAnimator animator =
          ObjectAnimator.ofPropertyValuesHolder(
              view,
              PropertyValuesHolder.ofFloat(View.SCALE_X, target),
              PropertyValuesHolder.ofFloat(View.SCALE_Y, target));
      animator.setDuration(down ? 90 : 230);
      animator.setInterpolator(
          down ? EASE : new android.view.animation.OvershootInterpolator(.85f));
      states.addState(down ? new int[] {android.R.attr.state_pressed} : new int[0], animator);
    }
    view.setStateListAnimator(states);
  }

  @android.annotation.TargetApi(34)
  static void predictive(
      android.window.OnBackInvokedDispatcher dispatcher,
      java.util.function.Supplier<View> surface,
      Runnable back) {
    dispatcher.registerOnBackInvokedCallback(
        0,
        new android.window.OnBackAnimationCallback() {
          View target;

          public void onBackStarted(android.window.BackEvent event) {
            target = enabled() ? surface.get() : null;
            if (target != null) target.animate().cancel();
          }

          public void onBackProgressed(android.window.BackEvent event) {
            if (target == null) return;
            float progress = event.getProgress();
            float shift =
                Math.min(
                    target.getWidth() * .055f,
                    32 * target.getResources().getDisplayMetrics().density);
            target.setTranslationX(
                (event.getSwipeEdge() == android.window.BackEvent.EDGE_LEFT ? 1 : -1)
                    * progress
                    * shift);
            target.setScaleX(1 - progress * .045f);
            target.setScaleY(1 - progress * .045f);
          }

          public void onBackCancelled() {
            if (target != null)
              target
                  .animate()
                  .translationX(0)
                  .alpha(1)
                  .scaleX(1)
                  .scaleY(1)
                  .setDuration(210)
                  .setInterpolator(EASE)
                  .start();
            target = null;
          }

          public void onBackInvoked() {
            if (target != null) {
              target.setTranslationX(0);
              target.setScaleX(1);
              target.setScaleY(1);
              target.setAlpha(1);
            }
            target = null;
            back.run();
          }
        });
  }
}
