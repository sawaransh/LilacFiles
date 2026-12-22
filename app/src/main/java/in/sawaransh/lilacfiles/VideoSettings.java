package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.graphics.Insets;
import android.view.*;
import android.widget.*;

/** Shared controls for Settings and the live video overlay. */
final class VideoSettings {
  static boolean enabled(Main m, String action) {
    return m.navx.pref("videoGestures", true) && m.navx.pref(action, true);
  }

  static int skip(Main m, boolean left) {
    return (left ? -1000 : 1000) * m.prefs.getInt("videoSkip", 10);
  }

  static boolean brightness(Main m, boolean left) {
    return left != m.navx.pref("videoSwap", false);
  }

  static void show(MediaStage s) {
    if (s.menu != null || s.movie == null || s.movie.dead) return;
    Main m = s.m;
    s.root.removeCallbacks(s.movie.hide);
    FrameLayout overlay = new FrameLayout(m);
    s.menu = overlay;
    overlay.setBackgroundColor(0x78000000);
    overlay.setOnClickListener(v -> s.hideMenu());
    LinearLayout panel = m.col();
    panel.setClickable(true);
    panel.setBackground(m.shape(m.bg, 28));
    panel.setClipToOutline(true);
    m.pad(panel, 14, 10);
    LinearLayout title = m.add(panel, m.row());
    m.pad(title, 8, 0);
    m.put(title, m.label("Video settings", 20, m.fg, true), 0, WRAP, 1);
    m.button(title, ic_close, "Close video settings", s::hideMenu);
    ScrollView scroll = m.add(panel, new ScrollView(m));
    s.videoOptions = scroll;
    LinearLayout body = m.col();
    scroll.addView(body);
    draw(m, body, overlay);
    FrameLayout.LayoutParams params =
        new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    overlay.addView(panel, params);
    overlay.setOnApplyWindowInsetsListener(
        (v, i) -> {
          Insets bars =
              i.getInsetsIgnoringVisibility(
                  WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          int gap = m.dp(12);
          int width = m.getWindowManager().getCurrentWindowMetrics().getBounds().width();
          int extra = Math.max(0, (width - bars.left - bars.right - m.dp(480)) / 2);
          v.setPadding(
              bars.left + gap + extra, bars.top + gap, bars.right + gap + extra, bars.bottom + gap);
          return i;
        });
    s.root.addView(overlay, new FrameLayout.LayoutParams(MATCH, MATCH));
    overlay.requestApplyInsets();
    Motion.enter(panel, 0, m.dp(22));
  }

  static void draw(Main m, LinearLayout box, ViewGroup container) {
    m.hint(box, "A single tap always shows or hides the controls.");
    LinearLayout gestures = m.col();
    m.navx.toggle(
        box,
        "videoGestures",
        "Enable gestures",
        true,
        on -> {
          if (Motion.enabled() && container.isLaidOut())
            android.transition.TransitionManager.beginDelayedTransition(
                container,
                new android.transition.ChangeBounds()
                    .setDuration(220)
                    .setInterpolator(Motion.EASE));
          gestures.setVisibility(on ? View.VISIBLE : View.GONE);
        });
    m.add(box, gestures);
    gestures.setVisibility(m.navx.pref("videoGestures", true) ? View.VISIBLE : View.GONE);
    m.navx.toggle(gestures, "videoDouble", "Double tap to skip", true);
    choices(
        m,
        gestures,
        "Skip interval",
        "videoSkip",
        10,
        new int[] {5, 10, 15, 30},
        new String[] {"5 s", "10 s", "15 s", "30 s"});
    m.navx.toggle(gestures, "videoSeek", "Swipe to seek", true);
    choices(
        m,
        gestures,
        "Full-width swipe",
        "videoRange",
        120,
        new int[] {30, 60, 120, 300},
        new String[] {"30 s", "1 min", "2 min", "5 min"});
    TextView sides = m.add(gestures, m.label("", 14, m.sub, false));
    m.pad(sides, 9, 9);
    Runnable describe =
        () ->
            sides.setText(
                brightness(m, true)
                    ? "Left · Brightness     Right · Volume"
                    : "Left · Volume     Right · Brightness");
    describe.run();
    m.navx.toggle(gestures, "videoLight", "Swipe for brightness", true);
    m.navx.toggle(gestures, "videoVolume", "Swipe for volume", true);
    m.navx.toggle(gestures, "videoSwap", "Swap sides", false, on -> describe.run());
    choices(
        m,
        box,
        "Hide controls after",
        "videoHide",
        3500,
        new int[] {2000, 3500, 5000, 0},
        new String[] {"2 s", "3.5 s", "5 s", "Never"});
    m.navx.toggle(box, "videoFast", "Fast seeking", true);
    m.hint(
        box,
        "Long jumps land on a nearby keyframe for faster playback. Turn off for precise seeking.");
  }

  static void choices(
      Main m, LinearLayout box, String label, String key, int def, int[] values, String[] labels) {
    TextView title = m.add(box, m.label(label, 14, m.accent, true));
    m.pad(title, 9, 9);
    LinearLayout row = m.add(box, m.row());
    for (int i = 0; i < values.length; i++) {
      int index = i;
      TextView button = m.put(row, m.one(labels[i], 14, m.fg, true), 0, 48, 1);
      button.setGravity(Gravity.CENTER);
      button.setContentDescription(label + ", " + labels[i]);
      m.touch(
          button,
          0,
          24,
          () -> {
            m.prefs.edit().putInt(key, values[index]).apply();
            highlight(m, row, index);
          });
      Motion.press(button, .95f);
      if (i + 1 < values.length) m.gap(row, 4);
    }
    int value = m.prefs.getInt(key, def);
    for (int i = 0; i < values.length; i++) if (value == values[i]) highlight(m, row, i);
    m.gap(box, 10);
  }

  private static void highlight(Main m, LinearLayout row, int selected) {
    for (int i = 0; i < row.getChildCount(); i++) {
      View v = row.getChildAt(i);
      if (!(v instanceof TextView)) continue;
      boolean active = i == 2 * selected;
      v.setSelected(active);
      v.setBackground(m.shape(active ? m.accent : m.raised, 24));
      ((TextView) v).setTextColor(active ? m.onAccent : m.fg);
    }
  }
}
