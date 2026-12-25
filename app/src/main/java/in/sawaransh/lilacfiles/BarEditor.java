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
    int[] choices = tools ? Dock.allTools : Dock.mainDestinations;
    if (enabled.size() < choices.length) screen.group("Available");
    for (int id : choices) if (!enabled.contains(id)) row(screen.box, id, false);
    m.gap(screen.box, 12);
    screen.item(
        ic_reset_settings,
        "Reset to default",
        3,
        () -> {
          enabled.clear();
          for (int id : tools ? Dock.browse : Dock.mainDestinations) enabled.add(id);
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
      grip.setOnTouchListener(new ReorderDrag(screen, list, enabled, line, id, this::save));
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
          if (on && enabled.size() == 1
              || !on && enabled.size() == (tools ? Dock.MAX_TOOLS : Dock.mainDestinations.length)) {
            toggle.setChecked(on);
            m.toast(on ? "Keep at least one tool" : "Turn off a tool before adding another");
            return;
          }
          if (on) enabled.remove(Integer.valueOf(id));
          else enabled.add(id);
          save();
        });
  }
}
