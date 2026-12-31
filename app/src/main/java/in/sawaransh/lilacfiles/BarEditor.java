package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.view.*;
import android.widget.*;
import java.util.*;

final class BarEditor {
  final Preferences screen;
  final Main m;
  final int mode; // 0 = Main navigation, 1 = Browse tools, 2 = Selection bar
  final LinearLayout list;
  final ArrayList<Integer> enabled = new ArrayList<>();

  BarEditor(Preferences screen, boolean tools) {
    this(screen, tools ? 1 : 0);
  }

  BarEditor(Preferences screen, int mode) {
    this.screen = screen;
    this.m = screen.m;
    this.mode = mode;
    list = m.col();
    int[] initial =
        mode == 2 ? Dock.selectionOrder(m) : Dock.order(m, mode == 1);
    for (int id : initial) enabled.add(id);
  }

  private int[] choices() {
    return mode == 2 ? Dock.allFileActions : mode == 1 ? Dock.allTools : Dock.mainDestinations;
  }

  private int[] defaults() {
    return mode == 2 ? Dock.fileActions : mode == 1 ? Dock.browse : Dock.mainDestinations;
  }

  private String prefKey() {
    return mode == 2 ? "selectionLayout" : Dock.key(mode == 1);
  }

  private int screenId() {
    return mode == 2 ? 26 : mode == 1 ? 9 : 8;
  }

  private int maxCount() {
    return mode == 0 ? Dock.mainDestinations.length : Dock.MAX_TOOLS;
  }

  void show() {
    if (mode == 1)
      m.navx.toggle(screen.box, "showBrowseTools", "Use tools instead of tabs in Browse", false,
          enabled -> {
            m.updateFooter(false);
            m.browseFab.attachIfNeeded();
          });
    m.hint(
        screen.box,
        mode == 2
            ? "Drag the handles to reorder selection actions. Choose up to seven buttons."
            : mode == 1
                ? "Drag the handles to reorder. Choose up to seven tools."
                : "Drag the handles to reorder. Hold Starred in Browse to bookmark the current folder.");
    m.add(screen.box, list);
    for (int id : enabled) row(list, id, true);
    int[] choices = choices();
    if (enabled.size() < choices.length) screen.group("Available");
    for (int id : choices) if (!enabled.contains(id)) row(screen.box, id, false);
    m.gap(screen.box, 12);
    screen.item(
        ic_reset_settings,
        "Reset to default",
        3,
        () -> {
          enabled.clear();
          for (int id : defaults()) enabled.add(id);
          save();
        });
  }

  void save() {
    m.prefs.edit().putString(prefKey(), android.text.TextUtils.join(",", enabled)).apply();
    if (mode == 2) screen.refreshOnClose = true;
    m.updateFooter(false);
    if (mode == 1) m.browseFab.attachIfNeeded();
    screen.show(screenId());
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
    String title = mode == 2 && id == 4 ? "Move to bin" : Dock.labels[id];
    m.put(line, m.one(title, 15, m.fg, true), 0, WRAP, 1);
    Switch toggle = m.put(line, new Switch(m), 60, 48, 0);
    toggle.setContentDescription(title);
    toggle.setChecked(on);
    boolean required = mode == 0 && (id == 0 || id == 1);
    toggle.setEnabled(!required);
    if (required) return;
    line.setOnClickListener(v -> toggle.performClick());
    toggle.setOnClickListener(
        v -> {
          if (on && enabled.size() == 1 || !on && enabled.size() == maxCount()) {
            toggle.setChecked(on);
            m.toast(on ? "Keep at least one button" : "Turn off a button before adding another");
            return;
          }
          if (on) enabled.remove(Integer.valueOf(id));
          else enabled.add(id);
          save();
        });
  }
}
