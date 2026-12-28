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
  Scope scope;
  final Map<File, Scope> byDrive = new HashMap<>();
  final LinearLayout crumbs, filterBar;
  final EditText filter;
  final List<File> children = new ArrayList<>();
  int generation;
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
    boolean wide = SideSheet.landscape(m);
    LinearLayout panes = m.put(panel, wide ? m.row() : m.col(), MATCH, 0, 1);
    LinearLayout controls = wide ? m.put(panes, m.col(), 0, MATCH, 1) : panes;
    LinearLayout browser = wide ? m.put(panes, m.col(), 0, MATCH, 1) : panes;
    m.pad(browser, 14, 6);
    if (wide) m.pad(controls, 14, 6);
    modes = m.add(controls, m.row());
    m.pad(modes, 0, 4);
    explanation = m.add(controls, m.label("", 14, m.sub, false));
    m.pad(explanation, 6, 8);
    mode(exact);
    crumbs = m.add(browser, m.col());
    current = m.add(browser, m.row());
    current.setBackground(m.shape(m.chip, 20));
    filterBar = m.put(browser, m.row(), MATCH, 46, 0);
    filterBar.setBackground(m.shape(m.raised, 22));
    ((LinearLayout.LayoutParams) filterBar.getLayoutParams()).topMargin = m.dp(8);
    m.pad(filterBar, 12, 0);
    m.put(filterBar, m.icon(ic_search, m.sub), 19, 19, 0);
    m.gap(filterBar, 10);
    filter = m.put(filterBar, new EditText(m), 0, MATCH, 1);
    filter.setHint("Filter folders…");
    filter.setSingleLine(true);
    filter.setTextSize(15);
    filter.setTextColor(m.fg);
    filter.setHintTextColor(m.sub);
    filter.setBackground(null);
    m.button(filterBar, ic_close, "Clear filter", () -> filter.setText(""));
    filter.addTextChangedListener(
        new android.text.TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(android.text.Editable e) {
            showMatches();
          }
        });
    filterBar.setVisibility(View.GONE);
    status = m.add(browser, m.label("", 14, m.sub, false));
    m.pad(status, 16, 14);
    list = m.put(browser, new FastScroll.List(m), MATCH, 0, 1);
    list.setBackground(m.shape(m.raised, 20));
    list.setClipToOutline(true);
    list.setDivider(new android.graphics.drawable.ColorDrawable(m.line));
    list.setDividerHeight(1);
    ((LinearLayout.LayoutParams) list.getLayoutParams()).topMargin = m.dp(8);
    list.setSelector(new android.graphics.drawable.ColorDrawable(0));
    list.setAdapter(this);
    if (wide) m.put(controls, new View(m), MATCH, 0, 1);
    LinearLayout foot = m.add(controls, m.col());
    foot.setBackground(m.shape(m.panel, 22));
    ((LinearLayout.LayoutParams) foot.getLayoutParams()).topMargin = m.dp(8);
    m.pad(foot, 14, 10);
    summary = m.add(foot, m.one("", 14, m.sub, false));
    m.gap(foot, 10);
    scan = m.add(foot, m.pill(ic_image_fill, "Scan photos", m.accent, m.onAccent, confirm));
    byDrive.put(m.volumes.rootFor(scope.base), scope);
    load(scope.base);
  }

  void load(File folder) {
    File drive = m.volumes.rootFor(folder);
    if (drive == null) {
      m.toast("Folder unavailable");
      return;
    }
    int direction = dir == null ? 0 : dir.toPath().startsWith(folder.toPath()) ? -1 : 1;
    cancel();
    int ticket = generation;
    dir = folder;
    scope = byDrive.computeIfAbsent(drive, Scope::new);
    if (!folder.toPath().startsWith(scope.base.toPath())) {
      // Moving above the original folder must not silently select its siblings.
      Scope wider = new Scope(drive);
      wider.set(drive, false);
      for (Map.Entry<File, Boolean> rule : scope.rules.entrySet())
        wider.set(rule.getKey(), rule.getValue());
      byDrive.put(drive, scope = wider);
    }
    if (folder.equals(drive) && m.volumes.mounted.isEmpty()) crumbs.removeAllViews();
    else Folders.breadcrumbs(m, crumbs, folder, drive, (target, sign) -> load(target));
    m.pad(crumbs, 0, crumbs.getChildCount() == 0 ? 0 : 6);
    children.clear();
    if (filter.hasFocus()) {
      ((android.view.inputmethod.InputMethodManager) m.getSystemService(Main.INPUT_METHOD_SERVICE))
          .hideSoftInputFromWindow(filter.getWindowToken(), 0);
      filter.clearFocus();
    }
    filter.setText("");
    filterBar.setVisibility(View.GONE);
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
                    if (generation != ticket || task == null) return;
                    this.children.addAll(children);
                    filterBar.setVisibility(children.size() > 8 ? View.VISIBLE : View.GONE);
                    showMatches();
                    if (!success) status.setText("Couldn’t list all subfolders");
                    if (direction != 0) Motion.enter(list, direction * m.dp(18), 0);
                  });
            });
  }

  void showMatches() {
    String q = filter.getText().toString().trim().toLowerCase(Locale.ROOT);
    folders.clear();
    for (File child : children)
      if (child.getName().toLowerCase(Locale.ROOT).contains(q)) folders.add(child);
    status.setText(q.isEmpty() ? "No subfolders here" : "No matching folders");
    status.setVisibility(folders.isEmpty() ? View.VISIBLE : View.GONE);
    notifyDataSetChanged();
    list.setSelection(0);
  }

  void cancel() {
    generation++;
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
    String name = top && crumbs.getChildCount() > 0 ? "Include this folder" : m.title(f);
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
    if (!top) {
      m.put(choice, m.icon(ic_folder_open, m.accent), 22, 22, 0);
      m.gap(choice, 10);
    }
    TextView label = m.put(choice, m.one(name, 15, top ? m.onChip : m.fg, top), 0, WRAP, 1);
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
