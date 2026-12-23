package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.text.*;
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
  LinearLayout tabs, inputs, preview, actions;
  EditText left, right;
  Dialog dialog;
  int mode, revision;
  Future<?> pending;

  BatchRename(Main m, List<File> files) {
    this.m = m;
    this.files = new ArrayList<>(files);
  }

  void open(String prefix) {
    values[0][0] = prefix;
    LinearLayout b = m.sheet("Batch rename");
    dialog = m.dialog;
    tabs = m.add(b, m.row());
    inputs = m.add(b, m.col());
    m.hint(b, "Extensions stay unchanged. Numbering follows selection order.");
    actions = m.add(b, m.col());
    preview = m.add(b, m.col());
    select(0);
  }

  void select(int next) {
    if (left != null) {
      values[mode][0] = left.getText().toString();
      values[mode][1] = right.getText().toString();
    }
    mode = next;
    tabs.removeAllViews();
    inputs.removeAllViews();
    String[] names = {"Number", "Replace", "Affixes"};
    for (int i = 0; i < 3; i++) {
      int target = i;
      TextView tab = m.put(tabs, m.one(names[i], 14, i == mode ? m.onChip : m.sub, true), 0, 46, 1);
      tab.setGravity(Gravity.CENTER);
      tab.setSelected(i == mode);
      m.touch(
          tab,
          i == mode ? m.chip : 0,
          24,
          () -> {
            if (target != mode) select(target);
          });
      if (i < 2) m.gap(tabs, 4);
    }
    LinearLayout labels = m.add(inputs, m.row());
    LinearLayout row = m.add(inputs, m.row());
    for (int i = 0; i < 2; i++) {
      TextView label = m.put(labels, m.label(fields[mode][i], 13, m.sub, true), 0, 40, 1);
      m.pad(label, 10, 0);
    }
    left = m.organize.input(row, fields[mode][0], values[mode][0]);
    m.gap(row, 8);
    right = m.organize.input(row, fields[mode][1], values[mode][1]);
    if (mode == 0) right.setInputType(InputType.TYPE_CLASS_NUMBER);
    left.setSelectAllOnFocus(true);
    left.addTextChangedListener(this);
    right.addTextChangedListener(this);
    Motion.fade(inputs);
    update();
  }

  public void beforeTextChanged(CharSequence t, int s, int c, int a) {}

  public void onTextChanged(CharSequence t, int s, int b, int c) {}

  public void afterTextChanged(Editable s) {
    update();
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

  void update() {
    int id = ++revision;
    if (pending != null) pending.cancel(true);
    actions.removeAllViews();
    preview.removeAllViews();
    m.hint(actions, "Checking names…");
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
                            actions.removeAllViews();
                            m.add(
                                actions,
                                m.pill(
                                    ic_check,
                                    "Rename",
                                    m.accent,
                                    m.onAccent,
                                    () -> {
                                      if (id != revision || dialog != m.dialog) return;
                                      m.close();
                                      m.job(
                                          () -> {
                                            Disk.check(
                                                changes.equals(plan(type, a, b)),
                                                "Names changed. Review the selection again.");
                                            return execute(changes);
                                          },
                                          null);
                                    }));
                            m.hint(
                                preview, changes.size() + " of " + files.size() + " will change");
                            more(changes.entrySet().iterator());
                          });
                    } catch (IOException ex) {
                      m.ui.post(
                          () -> {
                            if (id == revision && dialog == m.dialog) {
                              actions.removeAllViews();
                              m.hint(actions, ex.getMessage());
                            }
                          });
                    }
                  });
        },
        110);
  }

  void more(Iterator<Map.Entry<File, File>> entries) {
    for (int i = 0; i < 10 && entries.hasNext(); i++) {
      Map.Entry<File, File> e = entries.next();
      LinearLayout card = m.add(preview, m.col());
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
