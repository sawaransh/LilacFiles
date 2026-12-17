package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.view.*;
import android.widget.*;
import java.util.*;

final class BarEditor {
  final Preferences screen;
  final Main m;
  final boolean tools;
  final LinearLayout list;
  final ArrayList<Integer> enabled = new ArrayList<>();

  BarEditor(Preferences screen, boolean tools) {
    this.screen = screen;
    this.m = screen.m;
    this.tools = tools;
    list = m.col();
    for (int id : Dock.order(m, tools)) enabled.add(id);
  }

  void show() {
    m.hint(
        screen.box,
        tools
            ? "Drag the handles to reorder. Choose up to seven tools."
            : "Drag the handles to reorder. Home and Browse stay available.");
    m.add(screen.box, list);
    for (int id : enabled) row(list, id, true);
    int[] choices = tools ? Dock.allTools : new int[] {0, 1, 2, 3, 4};
    if (enabled.size() < choices.length) screen.group("Available");
    for (int id : choices) if (!enabled.contains(id)) row(screen.box, id, false);
    m.gap(screen.box, 12);
    screen.item(
        ic_reset_settings,
        "Reset to default",
        3,
        () -> {
          enabled.clear();
          for (int id : tools ? Dock.browse : new int[] {0, 1, 2, 3, 4}) enabled.add(id);
          save();
        });
  }

  void save() {
    m.prefs.edit().putString(Dock.key(tools), android.text.TextUtils.join(",", enabled)).apply();
    m.updateFooter(false);
    screen.show(tools ? 9 : 8);
  }

  void row(LinearLayout parent, int id, boolean on) {
    LinearLayout line = m.put(parent, m.row(), MATCH, 60, 0);
    ((LinearLayout.LayoutParams) line.getLayoutParams()).bottomMargin = m.dp(4);
    line.setBackground(m.shape(m.panel, 20));
    m.pad(line, 6, 0);
    if (on) {
      ImageView grip = m.put(line, m.icon(ic_drag_indicator, m.sub), 44, 52, 0);
      m.pad(grip, 10, 12);
      grip.setContentDescription("Reorder " + Dock.labels[id]);
      grip.setOnTouchListener(new Drag(line, id));
      grip.setOnClickListener(
          v -> {
            int from = enabled.indexOf(id);
            enabled.remove(from);
            enabled.add(from == 0 ? enabled.size() : from - 1, id);
            save();
          });
    } else m.gap(line, 12);
    m.put(line, m.icon(Dock.icons[id], on ? m.accent : m.sub), 22, 22, 0);
    m.gap(line, 12);
    m.put(line, m.one(Dock.labels[id], 15, m.fg, true), 0, WRAP, 1);
    Switch toggle = m.put(line, new Switch(m), 60, 48, 0);
    toggle.setContentDescription(Dock.labels[id]);
    toggle.setChecked(on);
    boolean required = !tools && (id == 0 || id == 1);
    toggle.setEnabled(!required);
    if (required) return;
    line.setOnClickListener(v -> toggle.performClick());
    toggle.setOnClickListener(
        v -> {
          if (on && enabled.size() == 1 || !on && enabled.size() == Dock.browse.length) {
            toggle.setChecked(on);
            m.toast(on ? "Keep at least one tool" : "Turn off a tool before adding another");
            return;
          }
          if (on) enabled.remove(Integer.valueOf(id));
          else enabled.add(id);
          save();
        });
  }

  final class Drag implements View.OnTouchListener {
    final View line;
    final int id;
    int from, to, scroll;
    float start;
    boolean moved;

    Drag(View line, int id) {
      this.line = line;
      this.id = id;
    }

    public boolean onTouch(View handle, MotionEvent e) {
      int action = e.getActionMasked(), step = m.dp(64);
      if (action == MotionEvent.ACTION_DOWN) {
        handle.getParent().requestDisallowInterceptTouchEvent(true);
        start = e.getRawY();
        scroll = screen.sc.getScrollY();
        from = to = enabled.indexOf(id);
        moved = false;
        line.setElevation(m.dp(7));
        line.setBackground(m.shape(m.chip, 20));
      } else if (action == MotionEvent.ACTION_MOVE) {
        int[] xy = new int[2];
        screen.sc.getLocationOnScreen(xy);
        float y = e.getRawY() - xy[1];
        if (y < m.dp(60)) screen.sc.scrollBy(0, -m.dp(8));
        if (y > screen.sc.getHeight() - m.dp(60)) screen.sc.scrollBy(0, m.dp(8));
        float delta = e.getRawY() - start + screen.sc.getScrollY() - scroll;
        moved |= Math.abs(delta) > m.dp(5);
        line.setTranslationY(
            Math.max(-from * step, Math.min((enabled.size() - 1 - from) * step, delta)));
        int next = Math.max(0, Math.min(enabled.size() - 1, from + Math.round(delta / step)));
        if (next != to) {
          to = next;
          handle.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
          for (int i = 0; i < enabled.size(); i++)
            if (i != from) {
              float offset = i > from && i <= to ? -step : i < from && i >= to ? step : 0;
              list.getChildAt(i)
                  .animate()
                  .translationY(offset)
                  .setDuration(135)
                  .setInterpolator(Motion.EASE)
                  .start();
            }
        }
      } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
        handle.getParent().requestDisallowInterceptTouchEvent(false);
        if (action == MotionEvent.ACTION_UP && moved && from != to) {
          enabled.remove(from);
          enabled.add(to, id);
          save();
        } else {
          line.setElevation(0);
          line.setBackground(m.shape(m.panel, 20));
          for (int i = 0; i < list.getChildCount(); i++)
            list.getChildAt(i).animate().translationY(0).setDuration(130).start();
        }
      }
      return true;
    }
  }
}
