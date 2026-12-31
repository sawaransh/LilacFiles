package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Future;

/**
 * Polished multi-folder scope selector used before running Similar/Duplicate Photo scans
 * and Duplicate File scans. Supports 1-tap presets, hierarchical include/exclude rules,
 * clear subfolder navigation, and live search filtering.
 */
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

    Scope(File driveRoot, File initialSelected) {
      this.base = driveRoot;
      if (driveRoot.equals(initialSelected)) {
        rules.put(driveRoot, true);
      } else {
        rules.put(driveRoot, false);
        set(initialSelected, true);
      }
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
        for (File p = child; p != null && !p.equals(base); ) {
          p = p.getParentFile();
          if (p != null) partial.add(p);
        }
    }

    boolean hasSelection() {
      return rules.containsValue(true);
    }

    boolean isAllSelected() {
      return Boolean.TRUE.equals(rules.get(base)) && rules.size() == 1;
    }

    String description(Main m) {
      int yes = 0, no = 0;
      List<String> includedNames = new ArrayList<>();
      for (Map.Entry<File, Boolean> rule : rules.entrySet()) {
        if (rule.getValue()) {
          yes++;
          if (includedNames.size() < 2) includedNames.add(m.title(rule.getKey()));
        } else if (!rule.getKey().equals(base)) {
          no++;
        }
      }
      if (yes == 0) return "No folders selected — tap folders below to include them";
      String lead =
          yes <= 2 ? String.join(", ", includedNames) : includedNames.get(0) + " + " + (yes - 1) + " more";
      return lead + (no == 0 ? " · Including subfolders" : " · " + no + " excluded");
    }
  }

  final Main m;
  final boolean forPhotos;
  Scope scope;
  final Map<File, Scope> byDrive = new HashMap<>();
  final LinearLayout crumbs, filterBar, presetRow, current;
  final EditText filter;
  final List<File> children = new ArrayList<>();
  int generation;
  final LinearLayout panel, scan;
  final ListView list;
  final TextView status, summary, clearToggle;
  final List<File> folders = new ArrayList<>();
  Future<?> task;
  File dir;

  PhotoFolders(Main m, Scope scope, Runnable back, Runnable confirm, boolean forPhotos) {
    this.m = m;
    this.scope = scope;
    this.forPhotos = forPhotos;

    panel = m.col();
    panel.setBackgroundColor(m.bg);

    // Header
    LinearLayout head = m.add(panel, m.row());
    m.pad(head, 12, 8);
    m.tonalButton(head, ic_arrow_back, "Back", back, true);
    m.gap(head, 10);
    m.put(
        head,
        m.one(forPhotos ? "Choose photo folders" : "Choose folders to scan", 21, m.fg, true),
        0,
        WRAP,
        1);

    boolean wide = SideSheet.landscape(m);
    LinearLayout panes = m.put(panel, wide ? m.row() : m.col(), MATCH, 0, 1);
    LinearLayout leftPane = wide ? m.put(panes, m.col(), 0, MATCH, 0.9f) : panes;
    LinearLayout rightPane = wide ? m.put(panes, m.col(), 0, MATCH, 1.1f) : panes;
    m.pad(rightPane, 16, 4);
    if (wide) m.pad(leftPane, 16, 4);

    // Quick scope presets + clear summary card
    LinearLayout topCard = m.add(wide ? leftPane : rightPane, m.col());
    topCard.setBackground(m.shape(m.panel, 22));
    m.pad(topCard, 16, 14);

    LinearLayout sumHead = m.add(topCard, m.row());
    sumHead.setGravity(Gravity.CENTER_VERTICAL);
    m.put(sumHead, m.icon(forPhotos ? ic_photo_library : ic_difference, m.accent), 20, 20, 0);
    m.gap(sumHead, 8);
    m.put(sumHead, m.one("Scan scope", 13, m.accent, true), 0, WRAP, 1);
    clearToggle = m.one("Clear all", 13, m.accent, true);
    m.pad(clearToggle, 10, 4);
    m.touch(
        clearToggle,
        m.chip,
        14,
        () -> {
          boolean any = this.scope.hasSelection();
          this.scope.set(this.scope.base, !any);
          update();
        });
    m.put(sumHead, clearToggle, WRAP, WRAP, 0);

    m.gap(topCard, 6);
    summary = m.add(topCard, m.label("", 14, m.fg, true));
    m.gap(topCard, 10);

    HorizontalScrollView presetScroll = new HorizontalScrollView(m);
    presetScroll.setHorizontalScrollBarEnabled(false);
    presetRow = m.row();
    presetScroll.addView(presetRow);
    topCard.addView(presetScroll);
    buildPresets();

    m.gap(rightPane, 10);

    // Breadcrumbs + current folder card
    crumbs = m.add(rightPane, m.col());
    current = m.add(rightPane, m.row());
    current.setBackground(m.shape(m.chip, 18));

    // Folder search filter
    filterBar = m.put(rightPane, m.row(), MATCH, 46, 0);
    filterBar.setBackground(m.shape(m.panel, 23));
    ((LinearLayout.LayoutParams) filterBar.getLayoutParams()).topMargin = m.dp(8);
    m.pad(filterBar, 14, 0);
    m.put(filterBar, m.icon(ic_search, m.sub), 19, 19, 0);
    m.gap(filterBar, 10);
    filter = m.put(filterBar, new EditText(m), 0, MATCH, 1);
    filter.setHint("Filter subfolders…");
    filter.setSingleLine(true);
    filter.setTextSize(15);
    filter.setTextColor(m.fg);
    filter.setHintTextColor(m.sub);
    filter.setBackground(null);
    ImageView clearFilter = m.button(filterBar, ic_close, "Clear filter", () -> filter.setText(""));
    clearFilter.setVisibility(View.GONE);
    filter.addTextChangedListener(
        new android.text.TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(android.text.Editable e) {
            clearFilter.setVisibility(e.length() == 0 ? View.GONE : View.VISIBLE);
            showMatches();
          }
        });
    filterBar.setVisibility(View.GONE);

    status = m.add(rightPane, m.label("", 14, m.sub, false));
    m.pad(status, 14, 14);

    list = m.put(rightPane, new FastScroll.List(m), MATCH, 0, 1);
    list.setDivider(new ColorDrawable(0));
    list.setDividerHeight(m.dp(6));
    list.setClipToPadding(false);
    list.setPadding(0, m.dp(8), 0, m.dp(10));
    list.setSelector(new ColorDrawable(0));
    list.setAdapter(this);

    if (wide) m.put(leftPane, new View(m), MATCH, 0, 1);

    // Sticky bottom action footer
    LinearLayout foot = m.add(wide ? leftPane : panel, m.col());
    foot.setBackgroundColor(m.panel);
    m.pad(foot, 16, 12);
    m.add(
        foot,
        m.one(
            forPhotos
                ? "Finds visually similar shots and exact photo copies in one scan."
                : "Compares file sizes and SHA-256 checksums across selected folders.",
            12,
            m.sub,
            false));
    m.gap(foot, 10);
    scan =
        m.add(
            foot,
            m.pill(
                forPhotos ? ic_photo_library : ic_difference,
                forPhotos ? "Scan photos" : "Scan for duplicates",
                m.accent,
                m.onAccent,
                confirm));

    byDrive.put(m.volumes.rootFor(scope.base), scope);
    load(dirForInitialLoad(scope));
  }

  private static File dirForInitialLoad(Scope s) {
    if (s.rules.size() == 2 && Boolean.FALSE.equals(s.rules.get(s.base))) {
      for (Map.Entry<File, Boolean> e : s.rules.entrySet()) {
        if (e.getValue() && e.getKey().getParentFile() != null) {
          return e.getKey().getParentFile();
        }
      }
    }
    return s.base;
  }

  private void buildPresets() {
    presetRow.removeAllViews();
    File base = scope.base;
    addPresetChip(
        "All storage",
        scope.isAllSelected(),
        () -> {
          scope.set(base, true);
          load(base);
        });
    if (forPhotos) {
      File dcim = new File(base, "DCIM");
      File pics = new File(base, "Pictures");
      if (dcim.isDirectory() || pics.isDirectory()) {
        boolean camOnly =
            Boolean.FALSE.equals(scope.rules.get(base))
                && (!dcim.isDirectory() || scope.includes(dcim))
                && (!pics.isDirectory() || scope.includes(pics))
                && scope.rules.size() <= 3;
        addPresetChip(
            "Camera & Pictures",
            camOnly,
            () -> {
              scope.set(base, false);
              if (dcim.isDirectory()) scope.set(dcim, true);
              if (pics.isDirectory()) scope.set(pics, true);
              load(base);
            });
      }
    }
    File dl = new File(base, "Download");
    if (dl.isDirectory()) {
      boolean dlOnly =
          Boolean.FALSE.equals(scope.rules.get(base))
              && Boolean.TRUE.equals(scope.rules.get(dl))
              && scope.rules.size() == 2;
      addPresetChip(
          "Downloads",
          dlOnly,
          () -> {
            scope.set(base, false);
            scope.set(dl, true);
            load(base);
          });
    }
    addPresetChip(
        "Pick specific…",
        !scope.hasSelection(),
        () -> {
          scope.set(base, false);
          update();
        });
  }

  private void addPresetChip(String label, boolean active, Runnable click) {
    if (presetRow.getChildCount() > 0) m.gap(presetRow, 8);
    LinearLayout chip =
        m.pill(0, label, active ? m.accent : m.raised, active ? m.onAccent : m.fg, click);
    m.put(presetRow, chip, WRAP, WRAP, 0);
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
      Scope wider = new Scope(drive);
      wider.set(drive, false);
      for (Map.Entry<File, Boolean> rule : scope.rules.entrySet())
        wider.set(rule.getKey(), rule.getValue());
      byDrive.put(drive, scope = wider);
    }
    if (folder.equals(drive) && m.volumes.mounted.isEmpty()) crumbs.removeAllViews();
    else Folders.breadcrumbs(m, crumbs, folder, drive, (target, sign) -> load(target));
    m.pad(crumbs, 0, crumbs.getChildCount() == 0 ? 0 : 6);
    current.setVisibility(folder.equals(drive) ? View.GONE : View.VISIBLE);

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
              List<File> found = new ArrayList<>();
              boolean ok = false;
              try {
                Disk.safe(folder);
                try (DirectoryStream<Path> paths = Files.newDirectoryStream(folder.toPath())) {
                  for (Path path : paths) {
                    if (Thread.currentThread().isInterrupted()) return;
                    File f = path.toFile();
                    if ((hidden || !f.isHidden())
                        && !f.getName().equalsIgnoreCase(Disk.BIN)
                        && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) found.add(f);
                  }
                }
                found.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
                ok = true;
              } catch (IOException | RuntimeException ignored) {
              }
              boolean success = ok;
              m.ui.post(
                  () -> {
                    if (generation != ticket || task == null) return;
                    this.children.addAll(found);
                    filterBar.setVisibility(found.size() > 5 ? View.VISIBLE : View.GONE);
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
    status.setText(q.isEmpty() ? "No subfolders inside this folder" : "No matching subfolders");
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
    if (dir != null && !dir.equals(scope.base)) {
      bind(current, dir, true);
    }
    summary.setText(scope.description(m));
    boolean enabled = scope.hasSelection();
    clearToggle.setText(enabled ? "Clear all" : "Select all");
    scan.setEnabled(enabled);
    scan.setAlpha(enabled ? 1f : .45f);
    buildPresets();
    notifyDataSetChanged();
  }

  void bind(LinearLayout row, File f, boolean top) {
    boolean mixed = scope.partial.contains(f), checked = scope.includes(f);
    String name = top ? "Include all of " + m.title(f) : m.title(f);
    row.setGravity(Gravity.CENTER_VERTICAL);
    if (!top) {
      row.setBackground(m.shape(checked || mixed ? m.blend(m.panel, m.accent, .14f) : m.panel, 18));
    }
    LinearLayout choice = m.put(row, m.row(), 0, WRAP, 1);
    choice.setGravity(Gravity.CENTER_VERTICAL);
    choice.setMinimumHeight(m.dp(56));
    m.pad(choice, 14, 6);
    m.put(
        choice,
        m.icon(
            mixed ? ic_partial_check : checked ? ic_check_box : ic_check_box_outline_blank,
            checked || mixed ? m.accent : m.sub),
        24,
        24,
        0);
    m.gap(choice, 12);
    if (!top) {
      m.put(choice, m.icon(ic_folder_fill, checked || mixed ? m.accent : m.sub), 22, 22, 0);
      m.gap(choice, 10);
    }
    LinearLayout textCol = m.put(choice, m.col(), 0, WRAP, 1);
    TextView label = m.add(textCol, m.one(name, 15, top ? m.onChip : m.fg, checked || mixed || top));
    label.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    if (!top && mixed) {
      m.add(textCol, m.one("Some subfolders selected", 11, m.accent, false));
    }
    choice.setStateDescription(
        mixed ? "Partially selected" : checked ? "Selected" : "Not selected");
    m.touch(
        choice,
        0,
        18,
        () -> {
          scope.set(f, mixed || !checked);
          update();
        });
    if (!top) {
      ImageView drill = m.button(row, ic_chevron_right, "Open " + name, () -> load(f));
      m.pad(drill, 12, 12);
    }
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
