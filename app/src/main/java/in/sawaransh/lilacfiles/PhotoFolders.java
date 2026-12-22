package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Future;

final class PhotoFolders extends BaseAdapter {
  // A parent supplies the default for its subtree. Only exceptions need a rule.
  static final class Scope {
    final File base;
    final Map<File, Boolean> rules = new LinkedHashMap<>();
    final Set<File> partial = new HashSet<>();

    Scope(File base) {
      this.base = base;
      rules.put(base, true);
    }

    Scope(Scope other) {
      base = other.base;
      rules.putAll(other.rules);
      partial.addAll(other.partial);
    }

    boolean includes(File folder) {
      for (File node = folder; node != null; node = node.getParentFile()) {
        Boolean rule = rules.get(node);
        if (rule != null) return rule;
      }
      return false;
    }

    void set(File folder, boolean include) {
      rules.keySet().removeIf(f -> f.toPath().startsWith(folder.toPath()));
      if (folder.equals(base) || include != includes(folder.getParentFile()))
        rules.put(folder, include);
      partial.clear();
      for (File child : rules.keySet())
        for (File p = child; !p.equals(base); ) {
          p = p.getParentFile();
          partial.add(p);
        }
    }

    String description(Main m) {
      int yes = 0, no = 0;
      String name = "";
      for (Map.Entry<File, Boolean> rule : rules.entrySet()) {
        if (rule.getValue()) {
          yes++;
          name = m.title(rule.getKey());
        } else if (!rule.getKey().equals(base)) no++;
      }
      if (yes == 0) return "No folders selected";
      return (yes == 1 ? name : yes + " folders")
          + (no == 0 ? " · Including subfolders" : " · " + no + " excluded");
    }
  }

  final Main m;
  final Scope scope;
  final LinearLayout panel, current, scan;
  final ListView list;
  final TextView status, summary;
  final List<File> folders = new ArrayList<>();
  Future<?> task;
  File dir;

  boolean exact;
  final LinearLayout modes;
  final TextView explanation;

  void mode(boolean value) {
    exact = value;
    modes.removeAllViews();
    for (int i = 0; i < 2; i++) {
      boolean same = i == 0;
      if (i == 1) m.gap(modes, 6);
      LinearLayout tab =
          m.put(
              modes,
              m.pill(
                  0,
                  same ? "Exact copies" : "Similar photos",
                  same == exact ? m.accent : m.raised,
                  same == exact ? m.onAccent : m.fg,
                  () -> mode(same)),
              0,
              WRAP,
              1);
      tab.setSelected(same == exact);
    }
    explanation.setText(
        exact
            ? "Find identical photo files, even with different names. Choose folders below."
            : "Compare appearance and colour. Different shots can look alike, so review before"
                + " moving.");
  }

  PhotoFolders(Main m, Scope scope, Runnable back, Runnable confirm, boolean exact) {
    this.m = m;
    this.scope = scope;
    panel = m.col();
    panel.setBackgroundColor(m.bg);
    LinearLayout head = m.add(panel, m.row());
    m.pad(head, 10, 6);
    m.tonalButton(head, ic_arrow_back, "Back", back, true);
    m.gap(head, 10);
    m.put(head, m.one("Choose photo folders", 20, m.fg, true), 0, WRAP, 1);
    modes = m.add(panel, m.row());
    m.pad(modes, 14, 4);
    explanation = m.add(panel, m.label("", 14, m.sub, false));
    m.pad(explanation, 18, 10);
    mode(exact);
    current = m.add(panel, m.row());
    current.setBackground(m.shape(m.raised, 22));
    status = m.add(panel, m.label("", 14, m.sub, false));
    m.pad(status, 16, 14);
    list = m.put(panel, new FastScroll.List(m), MATCH, 0, 1);
    list.setDivider(null);
    list.setAdapter(this);
    LinearLayout foot = m.add(panel, m.col());
    foot.setBackgroundColor(m.panel);
    m.pad(foot, 16, 12);
    summary = m.add(foot, m.one("", 14, m.sub, false));
    m.gap(foot, 10);
    scan = m.add(foot, m.pill(ic_image_fill, "Scan photos", m.accent, m.onAccent, confirm));
    load(scope.base);
  }

  void load(File folder) {
    cancel();
    dir = folder;
    folders.clear();
    update();
    status.setVisibility(View.VISIBLE);
    status.setText("Loading folders…");
    boolean hidden = m.hidden;
    task =
        m.images.submit(
            () -> {
              List<File> children = new ArrayList<>();
              boolean ok = false;
              try {
                Disk.safe(folder);
                try (DirectoryStream<Path> paths = Files.newDirectoryStream(folder.toPath())) {
                  for (Path path : paths) {
                    if (Thread.currentThread().isInterrupted()) return;
                    File f = path.toFile();
                    if ((hidden || !f.isHidden())
                        && !f.getName().equalsIgnoreCase(Disk.BIN)
                        && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) children.add(f);
                  }
                }
                children.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
                ok = true;
              } catch (IOException | RuntimeException ignored) {
              }
              boolean success = ok;
              m.ui.post(
                  () -> {
                    if (dir != folder || task == null) return;
                    folders.clear();
                    folders.addAll(children);
                    status.setText(success ? "No subfolders here" : "Couldn’t list all subfolders");
                    status.setVisibility(success && !children.isEmpty() ? View.GONE : View.VISIBLE);
                    notifyDataSetChanged();
                    list.setSelection(0);
                  });
            });
  }

  void cancel() {
    if (task != null) task.cancel(true);
    task = null;
  }

  void update() {
    current.removeAllViews();
    bind(current, dir, true);
    summary.setText(scope.description(m));
    boolean enabled = scope.rules.containsValue(true);
    scan.setEnabled(enabled);
    scan.setAlpha(enabled ? 1f : .45f);
    notifyDataSetChanged();
  }

  void bind(LinearLayout row, File f, boolean top) {
    boolean mixed = scope.partial.contains(f), checked = scope.includes(f);
    String name =
        top && !f.equals(m.root)
            ? f.getPath().substring(m.root.getPath().length() + 1)
            : m.title(f);
    LinearLayout choice = m.put(row, m.row(), 0, WRAP, 1);
    choice.setMinimumHeight(m.dp(56));
    m.pad(choice, 14, 4);
    m.put(
        choice,
        m.icon(
            mixed ? ic_partial_check : checked ? ic_check_box : ic_check_box_outline_blank,
            m.accent),
        24,
        24,
        0);
    m.gap(choice, 12);
    TextView label = m.put(choice, m.one(name, 16, m.fg, top), 0, WRAP, 1);
    label.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
    choice.setStateDescription(
        mixed ? "Partially selected" : checked ? "Selected" : "Not selected");
    m.touch(
        choice,
        0,
        22,
        () -> {
          scope.set(f, mixed || !checked);
          update();
        });
    if (!top) m.button(row, ic_chevron_right, "Open " + name, () -> load(f));
  }

  public int getCount() {
    return folders.size();
  }

  public File getItem(int index) {
    return folders.get(index);
  }

  public long getItemId(int index) {
    return index;
  }

  public View getView(int index, View recycled, ViewGroup parent) {
    LinearLayout row = recycled == null ? m.row() : (LinearLayout) recycled;
    row.removeAllViews();
    bind(row, getItem(index), false);
    return row;
  }
}
