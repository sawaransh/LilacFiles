package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.text.*;
import android.view.*;
import android.widget.*;

/**
 * Native full-screen Lilac workspace container matching Settings and Duplicates:
 * themed backdrop (no white predictive-back flash), edge-to-edge insets, tonal header,
 * segmented chips, rounded inputs, and styled switches.
 */
final class WorkspaceScreen {
  private static final java.util.Set<Dialog> ACTIVE =
      java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

  static boolean isWorkspaceDialog(Dialog d) {
    return d != null && ACTIVE.contains(d);
  }

  final Main m;
  final Dialog dialog;
  final FrameLayout host;
  final LinearLayout root, header, actions, content;
  final TextView titleView;
  Runnable onBack, onDismissed;

  WorkspaceScreen(Main m, String title, Runnable backAction) {
    this.m = m;
    this.onBack = backAction;
    m.close();
    host = new FrameLayout(m);
    host.setBackgroundColor(m.bg);
    root = m.col();
    root.setBackgroundColor(m.bg);
    host.addView(root, new FrameLayout.LayoutParams(MATCH, MATCH));
    host.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          Insets safe =
              insets.getInsets(
                  WindowInsets.Type.systemBars()
                      | WindowInsets.Type.displayCutout()
                      | WindowInsets.Type.ime());
          root.setPadding(safe.left, safe.top + m.dp(4), safe.right, safe.bottom);
          return insets;
        });

    header = m.add(root, m.row());
    m.pad(header, 10, 6);
    m.tonalButton(header, ic_arrow_back, "Back", this::handleBack, true);
    m.gap(header, 8);
    titleView = m.put(header, m.one(title, 21, m.fg, true), 0, WRAP, 1);
    actions = m.actionGroup(header);
    actions.setVisibility(View.GONE);

    content = m.put(root, m.col(), MATCH, 0, 1);

    dialog =
        new Dialog(m, android.R.style.Theme_Material_Light_NoActionBar) {
          @Override
          public void cancel() {
            if (!Motion.enabled() || !root.isLaidOut()) {
              super.cancel();
              return;
            }
            root.animate()
                .translationY(root.getHeight() * 0.08f)
                .alpha(0f)
                .setDuration(170)
                .setInterpolator(Motion.EASE)
                .withEndAction(
                    () -> {
                      if (m.dialog == this) m.close();
                      else dismiss();
                    })
                .start();
          }

          @Override
          public void onBackPressed() {
            handleBack();
          }
        };

    m.dialog = dialog;
    ACTIVE.add(dialog);
    Window w = dialog.getWindow();
    w.setBackgroundDrawable(new ColorDrawable(m.bg));
    w.setDecorFitsSystemWindows(false);
    w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    w.setWindowAnimations(0);
    w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    dialog.setContentView(host);
    w.setLayout(MATCH, MATCH);

    if (Build.VERSION.SDK_INT >= 34) {
      Motion.predictive(dialog.getOnBackInvokedDispatcher(), () -> root, this::handleBack);
    } else if (Build.VERSION.SDK_INT >= 33) {
      dialog
          .getOnBackInvokedDispatcher()
          .registerOnBackInvokedCallback(
              android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
    }

    root.addOnLayoutChangeListener(
        new View.OnLayoutChangeListener() {
          public void onLayoutChange(
              View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
            v.removeOnLayoutChangeListener(this);
            Motion.enter(v, 0, m.dp(28));
          }
        });

    dialog.setOnDismissListener(
        d -> {
          ACTIVE.remove(d);
          if (m.dialog == d) m.dialog = null;
          if (onDismissed != null) onDismissed.run();
        });
    dialog.show();
    m.systemBars(w);
  }

  void handleBack() {
    m.hideKeyboard();
    if (onBack != null) onBack.run();
    else close();
  }

  void close() {
    dialog.cancel();
  }

  void setTitle(String title) {
    titleView.setText(title);
  }

  ImageView addHeaderAction(int icon, String desc, Runnable click) {
    actions.setVisibility(View.VISIBLE);
    return m.button(actions, icon, desc, click);
  }

  EditText searchBar(LinearLayout parent, String hint, java.util.function.Consumer<String> onQuery) {
    LinearLayout wrap = m.put(parent, m.row(), MATCH, 48, 0);
    wrap.setBackground(m.shape(m.panel, 24));
    m.pad(wrap, 14, 0);
    m.put(wrap, m.icon(ic_search, m.sub), 20, 20, 0);
    m.gap(wrap, 10);
    EditText input = m.put(wrap, new EditText(m), 0, 48, 1);
    input.setSingleLine(true);
    input.setHint(hint);
    input.setTextColor(m.fg);
    input.setHintTextColor(m.sub);
    input.setTextSize(15);
    input.setBackground(null);
    ImageView clear =
        m.put(wrap, m.icon(ic_close, m.sub), 34, 34, 0);
    m.pad(clear, 7, 7);
    clear.setVisibility(View.GONE);
    m.touch(clear, 0, 17, () -> input.setText(""));
    input.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(Editable e) {
            String q = e.toString();
            clear.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
            onQuery.accept(q);
          }
        });
    return input;
  }

  // Use the same short, interruptible transition for forward, back and result changes.
  void reveal(View view, int direction) {
    view.animate().cancel();
    if (!Motion.enabled()) {
      view.setTranslationX(0);
      view.setAlpha(1);
      return;
    }
    int sign = root.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -1 : 1;
    view.setTranslationX(sign * direction * m.dp(22));
    view.setAlpha(direction == 0 ? .72f : .35f);
    view.animate().translationX(0).alpha(1).setDuration(direction == 0 ? 150 : 220)
        .setInterpolator(Motion.EASE).start();
  }

  LinearLayout segmentedTabs(
      LinearLayout parent, String[] labels, int active, java.util.function.IntConsumer onSelect) {
    LinearLayout bar = m.add(parent, m.row());
    bar.setBackground(m.shape(m.panel, 24));
    m.pad(bar, 4, 4);
    for (int i = 0; i < labels.length; i++) {
      final int idx = i;
      boolean on = i == active;
      TextView tab = m.put(bar, m.one(labels[i], 13, on ? m.onAccent : m.sub, true), 0, 40, 1);
      tab.setGravity(Gravity.CENTER);
      tab.setSelected(on);
      m.touch(
          tab,
          on ? m.accent : 0,
          20,
          () -> {
            if (idx != active) onSelect.accept(idx);
          });
      if (i + 1 < labels.length) m.gap(bar, 4);
    }
    return bar;
  }

  LinearLayout card(LinearLayout parent) {
    LinearLayout c = m.add(parent, m.col());
    c.setBackground(m.shape(m.panel, 22));
    m.pad(c, 16, 14);
    return c;
  }

  EditText inputField(LinearLayout parent, String hint, String initial, boolean secret) {
    EditText e = m.put(parent, new EditText(m), MATCH, 48, 0);
    e.setSingleLine(true);
    e.setHint(hint);
    e.setText(initial == null ? "" : initial);
    e.setTextColor(m.fg);
    e.setHintTextColor(m.sub);
    e.setTextSize(15);
    e.setBackground(m.shape(m.raised, 16));
    m.pad(e, 14, 0);
    if (secret) {
      e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    } else {
      e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    }
    return e;
  }

  void switchRow(
      LinearLayout parent,
      int icon,
      String label,
      String subtitle,
      boolean initial,
      java.util.function.Consumer<Boolean> onToggle) {
    boolean[] state = {initial};
    LinearLayout row = m.add(parent, m.row());
    m.pad(row, 14, 12);
    if (icon != 0) {
      m.put(row, m.icon(icon, m.accent), 22, 22, 0);
      m.gap(row, 12);
    }
    LinearLayout text = m.put(row, m.col(), 0, WRAP, 1);
    m.add(text, m.one(label, 15, m.fg, true));
    if (subtitle != null && !subtitle.isEmpty()) {
      m.gap(text, 2);
      m.add(text, m.label(subtitle, 13, m.sub, false));
    }
    Switch sw = m.put(row, new Switch(m), WRAP, WRAP, 0);
    sw.setClickable(false);
    sw.setFocusable(false);
    sw.setChecked(initial);
    sw.setThumbTintList(ColorStateList.valueOf(initial ? m.accent : m.sub));
    sw.setTrackTintList(ColorStateList.valueOf(m.chip));
    m.touch(
        row,
        m.panel,
        20,
        () -> {
          state[0] = !state[0];
          sw.setChecked(state[0]);
          sw.setThumbTintList(ColorStateList.valueOf(state[0] ? m.accent : m.sub));
          onToggle.accept(state[0]);
        });
  }
}
