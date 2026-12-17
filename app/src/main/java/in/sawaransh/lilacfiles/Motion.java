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
