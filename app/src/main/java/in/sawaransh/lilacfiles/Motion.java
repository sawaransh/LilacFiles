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
}
