package in.sawaransh.lilacfiles;

import java.util.Arrays;

/** Positions are relative to the center, keyed by action rather than by slot. */
final class DockPose {
  final float[] x = new float[Dock.icons.length],
      y = new float[x.length],
      alpha = new float[x.length];
  final int[] color = new int[x.length];
  final float[] label = new float[Dock.icons.length], size = new float[label.length];
  float width, focus, radius, opacity;
  int centerAction = -1;

  void reset(float width) {
    this.width = width;
    centerAction = -1;
    Arrays.fill(alpha, 0);
    Arrays.fill(y, 0);
    Arrays.fill(label, 0);
    opacity = 1;
  }

  void icon(int id, float position, int ink, float visibility) {
    x[id] = position;
    color[id] = ink;
    alpha[id] = visibility;
  }

  static float lerp(float a, float b, float t) {
    return a + (b - a) * t;
  }

  static float reveal(float t) {
    float k = Math.max(0, Math.min(1, (t - .22f) / .53f));
    return k * k * (3 - 2 * k);
  }

  // Shared icons travel once. Only unmatched icons contract and fade through the handoff.
  void blend(Main m, DockPose a, DockPose b, float t) {
    centerAction = t < .5f ? a.centerAction : b.centerAction;
    width = lerp(a.width, b.width, t);
    focus = lerp(a.focus, b.focus, t);
    radius = lerp(a.radius, b.radius, t);
    opacity = lerp(a.opacity, b.opacity, t);
    float out = Math.max(0, 1 - t * 2.4f), in = Math.max(0, 1 - (1 - t) * 2.4f);
    for (int i = 0; i < x.length; i++) {
      if (a.alpha[i] > 0 && b.alpha[i] > 0) {
        icon(
            i,
            lerp(a.x[i], b.x[i], t),
            m.blend(a.color[i], b.color[i], t),
            lerp(a.alpha[i], b.alpha[i], t));
      } else if (a.alpha[i] > 0) {
        icon(i, lerp(a.x[i], b.focus, t * .2f), a.color[i], out * a.alpha[i]);
      } else {
        icon(i, lerp(b.x[i], a.focus, (1 - t) * .2f), b.color[i], in * b.alpha[i]);
      }
      y[i] = lerp(a.y[i], b.y[i], t);
      // Let reordered tools pass above and below one another instead of overlapping.
      if (alpha[i] > 0 && a.alpha[i] > 0 && b.alpha[i] > 0) {
        for (int j = 0; j < x.length; j++) {
          if (a.alpha[j] <= 0 || b.alpha[j] <= 0) continue;
          float before = a.x[i] - a.x[j], after = b.x[i] - b.x[j];
          if (before * after >= 0) continue;
          float crossing = before / (before - after);
          float phase = t <= crossing ? t / crossing : (1 - t) / (1 - crossing);
          y[i] += Math.signum(before) * m.dp(11) * phase * (2 - phase);
          break;
        }
      }
      // Bring the primary tool into the moving indicator as the wide label folds away.
      if (i == b.centerAction && a.alpha[i] == 0) {
        x[i] = focus;
        alpha[i] = b.alpha[i] * reveal(t);
      } else if (i == a.centerAction && b.alpha[i] == 0) {
        x[i] = focus;
        alpha[i] = a.alpha[i] * reveal(1 - t);
      }
      if (i < label.length) {
        size[i] = a.label[i] > 0 ? a.size[i] : b.size[i];
        label[i] =
            a.label[i] > 0 && b.label[i] > 0
                ? lerp(a.label[i], b.label[i], t)
                : a.label[i] * out + b.label[i] * in;
      }
    }
  }
}
