package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.text.*;
import android.transition.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.Future;

/** Build an immutable preview off the UI thread. Validate the same plan again before writing. */
final class BatchRename implements TextWatcher {
  final Main m;
  final List<File> files;
  final String[][] values = {{"File", "1"}, {"", ""}, {"", ""}};
  final String[][] fields = {
    {"Base name", "Start at"}, {"Find", "Replace with"}, {"Prefix", "Suffix"}
  };
  final TextView[] tabViews = new TextView[3];
  final TextView[] labelViews = new TextView[2];
  LinearLayout sheetBox, tabs, inputs, preview, actions;
  LinearLayout renameButton;
  TextView statusHint, countHint;
  EditText left, right;
  Dialog dialog;
  int mode = -1, revision;
  boolean suppressWatch;
  Map<File, File> latestPlan;
  String latestA = "", latestB = "";
  int latestMode;
  Future<?> pending;

  BatchRename(Main m, List<File> files) {
    this.m = m;
    this.files = new ArrayList<>(files);
  }

  void open(String prefix) {
    values[0][0] = prefix;
    sheetBox = m.sheet("Batch rename");
    dialog = m.dialog;
    tabs = m.add(sheetBox, m.row());
    String[] names = {"Number", "Replace", "Affixes"};
    for (int i = 0; i < 3; i++) {
      int target = i;
      TextView tab = m.put(tabs, m.one(names[i], 14, m.sub, true), 0, 46, 1);
      tab.setGravity(Gravity.CENTER);
      tabViews[i] = tab;
      m.touch(
          tab,
          0,
          24,
          () -> {
            if (target != mode) select(target, true);
          });
      if (i < 2) m.gap(tabs, 4);
    }

    inputs = m.add(sheetBox, m.col());
    LinearLayout labels = m.add(inputs, m.row());
    LinearLayout row = m.add(inputs, m.row());
    for (int i = 0; i < 2; i++) {
      TextView label = m.put(labels, m.label("", 13, m.sub, true), 0, 40, 1);
      m.pad(label, 10, 0);
      labelViews[i] = label;
    }
    left = m.organize.input(row, "", "");
    m.gap(row, 8);
    right = m.organize.input(row, "", "");
    left.setSelectAllOnFocus(true);
    left.addTextChangedListener(this);
    right.addTextChangedListener(this);

    m.hint(sheetBox, "Extensions stay unchanged. Numbering follows selection order.");

    actions = m.add(sheetBox, m.col());
    statusHint = m.add(actions, m.label("", 14, m.sub, false));
    m.pad(statusHint, 9, 8);
    statusHint.setVisibility(View.GONE);
    renameButton =
        m.add(
            actions,
            m.pill(
                ic_check,
                "Rename",
                m.accent,
                m.onAccent,
                () -> {
                  Map<File, File> changes = latestPlan;
                  if (changes == null || changes.isEmpty() || dialog != m.dialog) return;
                  int chosenMode = latestMode;
                  String chosenA = latestA, chosenB = latestB;
                  m.close();
                  m.job(
                      () -> {
                        Disk.check(
                            changes.equals(plan(chosenMode, chosenA, chosenB)),
                            "Names changed. Review the selection again.");
                        return execute(changes);
                      },
                      null);
                }));
    renameButton.setVisibility(View.GONE);

    countHint = m.add(sheetBox, m.label("", 14, m.sub, false));
    m.pad(countHint, 9, 6);
    countHint.setVisibility(View.GONE);
    preview = m.add(sheetBox, m.col());
    select(0, false);
  }

  void select(int next, boolean animate) {
    if (mode >= 0 && left != null) {
      values[mode][0] = left.getText().toString();
      values[mode][1] = right.getText().toString();
    }
    mode = next;
    for (int i = 0; i < 3; i++) {
      boolean active = i == mode;
      TextView tab = tabViews[i];
      tab.setSelected(active);
      tab.setTextColor(active ? m.onChip : m.sub);
      int target = i;
      m.touch(
          tab,
          active ? m.chip : 0,
          24,
          () -> {
            if (target != mode) select(target, true);
          });
    }
    suppressWatch = true;
    try {
      for (int i = 0; i < 2; i++) labelViews[i].setText(fields[mode][i]);
      left.setHint(fields[mode][0]);
      left.setText(values[mode][0]);
      left.setSelection(left.getText().length());
      right.setHint(fields[mode][1]);
      right.setInputType(
          mode == 0
              ? InputType.TYPE_CLASS_NUMBER
              : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
      right.setText(values[mode][1]);
      right.setSelection(right.getText().length());
    } finally {
      suppressWatch = false;
    }
    update(animate);
  }

  public void beforeTextChanged(CharSequence t, int s, int c, int a) {}

  public void onTextChanged(CharSequence t, int s, int b, int c) {}

  public void afterTextChanged(Editable s) {
    if (!suppressWatch) update(false);
  }

  Map<File, File> plan(int type, String a, String b) throws IOException {
    Disk.check(m.top(files).size() == files.size(), "Deselect nested items first.");
    long number = 0;
    if (type == 0) {
      Disk.check(!a.trim().isEmpty(), "Enter a base name.");
      Disk.check(b.matches("[0-9]{1,9}"), "Enter a start number of up to nine digits.");
      number = Long.parseLong(b);
    } else if (type == 1) Disk.check(!a.isEmpty(), "Enter text to find.");
    Map<File, File> result = new LinkedHashMap<>();
    Set<String> used = new HashSet<>();
    for (File f : files) {
      if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
      Disk.check(m.valid(f) && !m.volumes.atRoot(f) && f.exists(), "Unavailable: " + f.getName());
      String name = f.getName();
      int dot = f.isFile() ? name.lastIndexOf('.') : -1;
      String stem = dot > 0 ? name.substring(0, dot) : name,
          ext = dot > 0 ? name.substring(dot) : "";
      String next =
          type == 0
              ? a.trim() + String.format(Locale.ROOT, " %03d", number++)
              : type == 1 ? stem.replace(a, b) : a + stem + b;
      Disk.check(!next.trim().isEmpty(), "Empty name for " + name);
      File dest = Disk.child(f.getParentFile(), next + ext);
      Disk.check(
          dest.getName().getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 255,
          "Name too long for " + name);
      if (f.equals(dest)) continue;
      Disk.check(
          !dest.exists() && used.add(dest.getPath().toLowerCase(Locale.ROOT)),
          "Name already in use: " + dest.getName());
      result.put(f, dest);
    }
    Disk.check(
        !result.isEmpty(),
        type == 1
            ? "No matching names to change."
            : "Add a prefix or suffix, or change the numbering.");
    return result;
  }

  void update(boolean animateTransition) {
    int id = ++revision;
    if (pending != null) pending.cancel(true);
    // Keep current preview cards stable while debouncing keystrokes so the sheet never flickers.
    int type = mode;
    String a = left.getText().toString(), b = right.getText().toString();
    m.ui.postDelayed(
        () -> {
          if (id != revision || dialog != m.dialog) return;
          pending =
              m.images.submit(
                  () -> {
                    try {
                      Map<File, File> changes = plan(type, a, b);
                      m.ui.post(
                          () -> {
                            if (id != revision || dialog != m.dialog) return;
                            if (animateTransition && Motion.enabled() && sheetBox.isLaidOut()) {
                              AutoTransition tr = new AutoTransition();
                              tr.setDuration(165);
                              tr.setInterpolator(Motion.EASE);
                              TransitionManager.beginDelayedTransition(sheetBox, tr);
                            }
                            latestPlan = changes;
                            latestMode = type;
                            latestA = a;
                            latestB = b;
                            statusHint.setVisibility(View.GONE);
                            renameButton.setVisibility(View.VISIBLE);
                            renameButton.setEnabled(true);
                            renameButton.setAlpha(1f);
                            countHint.setText(changes.size() + " of " + files.size() + " will change");
                            countHint.setVisibility(View.VISIBLE);
                            renderPreview(changes);
                          });
                    } catch (IOException ex) {
                      m.ui.post(
                          () -> {
                            if (id != revision || dialog != m.dialog) return;
                            if (animateTransition && Motion.enabled() && sheetBox.isLaidOut()) {
                              AutoTransition tr = new AutoTransition();
                              tr.setDuration(165);
                              tr.setInterpolator(Motion.EASE);
                              TransitionManager.beginDelayedTransition(sheetBox, tr);
                            }
                            latestPlan = null;
                            renameButton.setVisibility(View.GONE);
                            statusHint.setText(ex.getMessage());
                            statusHint.setVisibility(View.VISIBLE);
                            countHint.setVisibility(View.GONE);
                            preview.removeAllViews();
                          });
                    }
                  });
        },
        75);
  }

  private void renderPreview(Map<File, File> changes) {
    List<Map.Entry<File, File>> list = new ArrayList<>(changes.entrySet());
    int initialCount = Math.min(10, list.size());
    // Reuse existing card views in-place to avoid relayout jitter on every keystroke.
    List<LinearLayout> existingCards = new ArrayList<>();
    for (int i = 0; i < preview.getChildCount(); i++) {
      View child = preview.getChildAt(i);
      if (child instanceof LinearLayout && "previewCard".equals(child.getTag())) {
        existingCards.add((LinearLayout) child);
      }
    }
    if (existingCards.size() == initialCount && list.size() <= 10) {
      for (int i = 0; i < initialCount; i++) {
        Map.Entry<File, File> e = list.get(i);
        LinearLayout card = existingCards.get(i);
        ((TextView) card.getChildAt(0)).setText(e.getKey().getName());
        ((TextView) card.getChildAt(2)).setText("→  " + e.getValue().getName());
      }
      return;
    }
    preview.removeAllViews();
    more(list.iterator());
  }

  void more(Iterator<Map.Entry<File, File>> entries) {
    for (int i = 0; i < 10 && entries.hasNext(); i++) {
      Map.Entry<File, File> e = entries.next();
      LinearLayout card = m.add(preview, m.col());
      card.setTag("previewCard");
      m.pad(card, 16, 10);
      card.setBackground(m.shape(m.panel, 16));
      m.add(card, m.label(e.getKey().getName(), 13, m.sub, false));
      m.gap(card, 4);
      m.add(card, m.label("→  " + e.getValue().getName(), 16, m.accent, true));
      m.gap(preview, 4);
    }
    if (entries.hasNext())
      m.add(
          preview,
          m.pill(
              0,
              "Show more",
              m.chip,
              m.onChip,
              () -> {
                preview.removeViewAt(preview.getChildCount() - 1);
                more(entries);
              }));
  }

  String execute(Map<File, File> plan) throws IOException {
    List<Undo.Change> undo = new ArrayList<>();
    Map<File, File> done = new LinkedHashMap<>();
    try {
      for (Map.Entry<File, File> e : plan.entrySet()) {
        Disk.transfer(e.getKey(), e.getValue(), true);
        done.put(e.getKey(), e.getValue());
        undo.add(new Undo.Change(e.getKey(), e.getValue()));
      }
    } finally {
      m.undo.record("rename", undo);
      if (!done.isEmpty()) m.relink(done);
    }
    return "Renamed " + done.size() + " items";
  }
}
