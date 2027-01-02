package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.text.DateFormat;
import java.util.*;

/**
 * Full-screen Root / Shizuku folder workspace for restricted locations (Android/data, Android/obb)
 * with multi-select batch Copy/Delete, Rename, Import into folder, New folder, and edit write-back.
 */
final class RootBrowser extends BaseAdapter {
  static final int REQ_IMPORT = 7302;
  static RootBrowser active;

  final Main m;
  final String rootPath;
  String currentPath;
  WorkspaceScreen screen;
  LinearLayout crumbHost, batchBar;
  TextView statusView, batchCount;
  FastScroll.List listView;
  final List<RootAccess.Entry> allEntries = new ArrayList<>();
  final List<RootAccess.Entry> visible = new ArrayList<>();
  final LinkedHashSet<String> selectedPaths = new LinkedHashSet<>();
  boolean selecting = false;
  String filterQuery = "";
  int ticket;
  final DateFormat dateFmt =
      DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);

  static void open(Main m, File startDir) {
    RootAccess.init(m);
    new RootBrowser(m, startDir.getAbsolutePath()).show();
  }

  private RootBrowser(Main m, String startPath) {
    this.m = m;
    this.rootPath = startPath;
    this.currentPath = startPath;
  }

  private void show() {
    active = this;
    screen = new WorkspaceScreen(m, labelFor(currentPath), this::handleBack);
    screen.onDismissed =
        () -> {
          if (active == this) active = null;
        };
    screen.addHeaderAction(ic_upload_file, "Import files here", this::startImport);
    screen.addHeaderAction(ic_create_new_folder, "New folder", this::createFolder);
    screen.addHeaderAction(ic_refresh, "Refresh", () -> load(currentPath));

    LinearLayout top = m.add(screen.content, m.col());
    m.pad(top, 16, 4);

    crumbHost = m.add(top, m.col());
    m.gap(top, 8);
    screen.searchBar(
        top,
        "Filter this folder…",
        q -> {
          filterQuery = q.trim().toLowerCase(Locale.ROOT);
          applyFilter();
        });
    statusView = m.add(top, m.one("Loading…", 12, m.sub, false));
    m.pad(statusView, 6, 8);

    listView = m.put(screen.content, new FastScroll.List(m), MATCH, 0, 1);
    listView.setDivider(new ColorDrawable(0));
    listView.setDividerHeight(m.dp(4));
    listView.setSelector(new ColorDrawable(0));
    listView.setPadding(m.dp(16), 0, m.dp(16), m.dp(18));
    listView.setClipToPadding(false);
    listView.setAdapter(this);

    // Multi-select batch action bar (hidden until long-press)
    batchBar = m.add(screen.content, m.row());
    batchBar.setGravity(Gravity.CENTER_VERTICAL);
    batchBar.setBackground(m.shape(m.panel, 22));
    batchBar.setElevation(m.dp(6));
    m.pad(batchBar, 12, 8);
    LinearLayout.LayoutParams blp = (LinearLayout.LayoutParams) batchBar.getLayoutParams();
    blp.setMargins(m.dp(14), m.dp(4), m.dp(14), m.dp(10));
    batchBar.setLayoutParams(blp);
    batchBar.setVisibility(View.GONE);

    m.button(batchBar, ic_close, "Cancel selection", this::clearSelection);
    batchCount = m.put(batchBar, m.one("0 selected", 14, m.fg, true), 0, WRAP, 1);
    m.button(batchBar, ic_select_all, "Select all", this::selectAll);
    m.button(batchBar, ic_content_copy, "Copy selected to storage", this::batchCopyOut);
    m.button(batchBar, ic_delete_forever, "Delete selected", this::batchDelete);

    load(currentPath);
  }

  private String labelFor(String path) {
    int slash = path.lastIndexOf('/');
    return slash >= 0 && slash + 1 < path.length() ? path.substring(slash + 1) : path;
  }

  private void handleBack() {
    if (selecting) {
      clearSelection();
      return;
    }
    if (!currentPath.equals(rootPath) && currentPath.startsWith(rootPath + "/")) {
      int slash = currentPath.lastIndexOf('/');
      if (slash > 0) {
        load(currentPath.substring(0, slash));
        return;
      }
    }
    screen.close();
  }

  private void clearSelection() {
    selecting = false;
    selectedPaths.clear();
    batchBar.setVisibility(View.GONE);
    notifyDataSetChanged();
  }

  private void selectAll() {
    if (selectedPaths.size() == visible.size()) {
      clearSelection();
      return;
    }
    selecting = true;
    for (RootAccess.Entry e : visible) selectedPaths.add(e.path);
    updateBatchBar();
    notifyDataSetChanged();
  }

  private void toggleSelection(RootAccess.Entry entry) {
    selecting = true;
    if (!selectedPaths.remove(entry.path)) selectedPaths.add(entry.path);
    if (selectedPaths.isEmpty()) {
      clearSelection();
      return;
    }
    updateBatchBar();
    notifyDataSetChanged();
  }

  private void updateBatchBar() {
    batchBar.setVisibility(selecting && !selectedPaths.isEmpty() ? View.VISIBLE : View.GONE);
    String label = selectedPaths.size() + " selected";
    if (selectedPaths.size() > 1) {
      long bytes = 0;
      boolean partial = false;
      for (RootAccess.Entry entry : selectedEntries()) {
        if (entry.dir || entry.size < 0) partial = true;
        else bytes += entry.size;
      }
      label += "\n" + (partial && bytes == 0 ? "Size unavailable"
          : m.size(bytes) + (partial ? " · partial" : ""));
    }
    batchCount.setSingleLine(false);
    batchCount.setMaxLines(2);
    batchCount.setText(label);
  }

  private void batchCopyOut() {
    List<RootAccess.Entry> targets = selectedEntries();
    if (targets.isEmpty()) return;
    Folders.choose(
        m,
        "Copy " + targets.size() + " items to",
        "Copy here",
        dest -> {
          clearSelection();
          m.toast("Copying " + targets.size() + " item(s)…");
          m.scan.submit(
              () -> {
                int ok = 0;
                for (RootAccess.Entry e : targets) {
                  try {
                    if (RootAccess.copyOut(e.path, new File(dest, e.name))) ok++;
                  } catch (Exception ignored) {
                  }
                }
                int done = ok;
                m.ui.post(
                    () ->
                        m.toast(
                            "Copied " + done + " of " + targets.size() + " to " + m.title(dest)));
              });
        });
  }

  private void batchDelete() {
    List<RootAccess.Entry> targets = selectedEntries();
    if (targets.isEmpty()) return;
    m.confirm(
        "Delete " + targets.size() + " items?",
        "Selected items will be permanently deleted via " + RootAccess.backendLabel() + ".",
        "Delete",
        () -> {
          clearSelection();
          m.scan.submit(
              () -> {
                int ok = 0;
                for (RootAccess.Entry e : targets) {
                  try {
                    if (RootAccess.delete(e.path)) ok++;
                  } catch (Exception ignored) {
                  }
                }
                int done = ok;
                m.ui.post(
                    () -> {
                      m.toast("Deleted " + done + " of " + targets.size());
                      open(m, new File(currentPath));
                    });
              });
        });
  }

  private List<RootAccess.Entry> selectedEntries() {
    List<RootAccess.Entry> out = new ArrayList<>();
    for (RootAccess.Entry e : allEntries) {
      if (selectedPaths.contains(e.path)) out.add(e);
    }
    return out;
  }

  private void startImport() {
    try {
      Intent pick =
          new Intent(m, FilePickerActivity.class)
              .setAction(Intent.ACTION_OPEN_DOCUMENT)
              .addCategory(Intent.CATEGORY_OPENABLE)
              .setType("*/*")
              .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
      m.startActivityForResult(pick, REQ_IMPORT);
    } catch (Exception e) {
      m.toast(m.error(e));
    }
  }

  void importFiles(List<File> files) {
    if (files.isEmpty()) return;
    String dstDir = currentPath;
    m.toast("Importing " + files.size() + " file(s)…");
    m.scan.submit(
        () -> {
          int ok = 0;
          for (File f : files) {
            try {
              if (RootAccess.copyIn(f, dstDir + "/" + f.getName())) ok++;
            } catch (Exception ignored) {
            }
          }
          int done = ok;
          m.ui.post(
              () -> {
                m.toast("Imported " + done + " of " + files.size());
                if (screen != null && screen.dialog.isShowing()) load(dstDir);
              });
        });
  }

  private void renderBreadcrumbs() {
    crumbHost.removeAllViews();
    HorizontalScrollView hs = m.add(crumbHost, new HorizontalScrollView(m));
    hs.setHorizontalScrollBarEnabled(false);
    LinearLayout row = m.row();
    row.setGravity(Gravity.CENTER_VERTICAL);
    hs.addView(row);

    String rel = currentPath.startsWith(rootPath) ? currentPath.substring(rootPath.length()) : "";
    addCrumb(
        row,
        RootAccess.backendLabel() + " · " + labelFor(rootPath),
        rel.isEmpty(),
        () -> load(rootPath));
    if (!rel.isEmpty()) {
      String[] segs = rel.substring(1).split("/");
      StringBuilder acc = new StringBuilder(rootPath);
      for (int i = 0; i < segs.length; i++) {
        acc.append('/').append(segs[i]);
        final String target = acc.toString();
        boolean last = i == segs.length - 1;
        m.gap(row, 4);
        m.put(row, m.icon(ic_chevron_right, m.sub), 14, 14, 0);
        m.gap(row, 4);
        addCrumb(
            row,
            segs[i],
            last,
            () -> {
              if (!last) load(target);
            });
      }
    }
    hs.post(() -> hs.fullScroll(View.FOCUS_RIGHT));
  }

  private void addCrumb(LinearLayout row, String title, boolean active, Runnable click) {
    LinearLayout chip = m.row();
    chip.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(chip, 11, 5);
    chip.setMinimumHeight(m.dp(30));
    m.put(chip, m.one(title, 12, active ? m.onChip : m.sub, active), WRAP, WRAP, 0);
    m.touch(chip, active ? m.chip : m.raised, 15, click);
    m.put(row, chip, WRAP, WRAP, 0);
  }

  void load(String path) {
    if (selecting) clearSelection();
    currentPath = path;
    int id = ++ticket;
    screen.setTitle(labelFor(path));
    renderBreadcrumbs();
    statusView.setText("Loading via " + RootAccess.backendLabel() + "…");
    boolean showHidden = m.hidden;
    m.scan.submit(
        () -> {
          try {
            List<RootAccess.Entry> entries = RootAccess.list(path, showHidden);
            m.ui.post(
                () -> {
                  if (id != ticket || screen == null || !screen.dialog.isShowing()) return;
                  allEntries.clear();
                  allEntries.addAll(entries);
                  applyFilter();
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (id != ticket || screen == null || !screen.dialog.isShowing()) return;
                  allEntries.clear();
                  visible.clear();
                  notifyDataSetChanged();
                  statusView.setText(RootAccess.backendLabel() + " error: " + m.error(e));
                });
          }
        });
  }

  private void applyFilter() {
    visible.clear();
    for (RootAccess.Entry e : allEntries) {
      if (filterQuery.isEmpty() || e.name.toLowerCase(Locale.ROOT).contains(filterQuery)) {
        visible.add(e);
      }
    }
    statusView.setText(
        visible.isEmpty()
            ? (filterQuery.isEmpty() ? "Empty folder" : "No matching items")
            : visible.size()
                + (visible.size() == 1 ? " item" : " items")
                + " · "
                + RootAccess.backendLabel());
    notifyDataSetChanged();
  }

  private void createFolder() {
    LinearLayout box = m.sheet("New folder");
    EditText input = m.add(box, new EditText(m));
    input.setSingleLine(true);
    input.setText("New folder");
    input.setSelection(0, input.getText().length());
    input.setTextColor(m.fg);
    input.setHintTextColor(m.sub);
    input.setBackground(m.shape(m.raised, 16));
    m.pad(input, 14, 14);
    m.gap(box, 12);
    m.add(
        box,
        m.pill(
            ic_check,
            "Create",
            m.accent,
            m.onAccent,
            () -> {
              String name = input.getText().toString().trim();
              if (name.isEmpty() || name.contains("/")) {
                input.setError("Invalid name");
                return;
              }
              m.close();
              m.scan.submit(
                  () -> {
                    boolean ok = false;
                    try {
                      ok = RootAccess.mkdir(currentPath + "/" + name);
                    } catch (Exception ignored) {
                    }
                    boolean created = ok;
                    m.ui.post(
                        () -> {
                          m.toast(created ? "Folder created" : "Could not create folder");
                          open(m, new File(currentPath));
                        });
                  });
            }));
  }

  private void renameEntry(RootAccess.Entry entry) {
    LinearLayout box = m.sheet("Rename");
    EditText input = m.add(box, new EditText(m));
    input.setSingleLine(true);
    input.setText(entry.name);
    int dot = entry.dir ? -1 : entry.name.lastIndexOf('.');
    input.setSelection(0, dot > 0 ? dot : entry.name.length());
    input.setTextColor(m.fg);
    input.setHintTextColor(m.sub);
    input.setBackground(m.shape(m.raised, 16));
    m.pad(input, 14, 14);
    m.gap(box, 12);
    m.add(
        box,
        m.pill(
            ic_check,
            "Save",
            m.accent,
            m.onAccent,
            () -> {
              String nextName = input.getText().toString().trim();
              if (nextName.isEmpty() || nextName.contains("/")) {
                input.setError("Invalid name");
                return;
              }
              m.close();
              String nextPath = currentPath + "/" + nextName;
              m.scan.submit(
                  () -> {
                    boolean ok = false;
                    try {
                      ok = RootAccess.rename(entry.path, nextPath);
                    } catch (Exception ignored) {
                    }
                    boolean renamed = ok;
                    m.ui.post(
                        () -> {
                          m.toast(renamed ? "Renamed" : "Rename failed");
                          open(m, new File(currentPath));
                        });
                  });
            }));
  }

  private void openEntry(RootAccess.Entry entry) {
    if (selecting) {
      toggleSelection(entry);
      return;
    }
    if (entry.dir) {
      load(entry.path);
      return;
    }
    m.toast("Opening " + entry.name + "…");
    m.scan.submit(
        () -> {
          File cacheDir = new File(m.getCacheDir(), "root_preview");
          File out = new File(cacheDir, entry.name);
          boolean ok = false;
          try {
            ok = RootAccess.copyOut(entry.path, out);
          } catch (Exception ignored) {
          }
          boolean ready = ok && out.isFile();
          m.ui.post(
              () -> {
                if (!ready) {
                  m.toast("Unable to read " + entry.name);
                  return;
                }
                if (DocumentActivity.textFile(out) && out.length() <= DocumentActivity.LIMIT) {
                  m.startActivity(
                      DocumentActivity.screen(m)
                          .putExtra("path", out.getAbsolutePath())
                          .putExtra("rootPath", entry.path)
                          .putExtra("new", false));
                } else {
                  m.external(out, false);
                }
              });
        });
  }

  private void showEntryMenu(RootAccess.Entry entry) {
    LinearLayout box = m.sheet(entry.name);
    m.option(box, ic_edit, "Rename", () -> renameEntry(entry));
    m.option(
        box,
        ic_content_copy,
        "Copy to storage…",
        () ->
            Folders.choose(
                m,
                "Copy to",
                "Copy here",
                dest ->
                    m.scan.submit(
                        () -> {
                          boolean ok = false;
                          try {
                            ok = RootAccess.copyOut(entry.path, new File(dest, entry.name));
                          } catch (Exception ignored) {
                          }
                          boolean copied = ok;
                          m.ui.post(
                              () ->
                                  m.toast(
                                      copied
                                          ? "Copied to " + m.title(dest)
                                          : "Failed to copy " + entry.name));
                        })));
    m.option(box, ic_copy_path, "Copy path", () -> m.tools.clip(entry.path));
    m.option(
        box,
        ic_delete_forever,
        "Delete permanently",
        () ->
            m.confirm(
                "Delete permanently?",
                entry.name + " will be permanently deleted via " + RootAccess.backendLabel() + ".",
                "Delete",
                () ->
                    m.scan.submit(
                        () -> {
                          boolean ok = false;
                          try {
                            ok = RootAccess.delete(entry.path);
                          } catch (Exception ignored) {
                          }
                          boolean deleted = ok;
                          m.ui.post(
                              () -> {
                                m.toast(deleted ? "Deleted" : "Delete failed");
                                open(m, new File(currentPath));
                              });
                        })));
  }

  @Override
  public int getCount() {
    return visible.size();
  }

  @Override
  public RootAccess.Entry getItem(int pos) {
    return visible.get(pos);
  }

  @Override
  public long getItemId(int pos) {
    return pos;
  }

  @Override
  public View getView(int pos, View convertView, ViewGroup parent) {
    RootAccess.Entry entry = getItem(pos);
    boolean picked = selectedPaths.contains(entry.path);

    LinearLayout row = m.row();
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(m.dp(56));
    m.pad(row, 14, 11);

    ImageView ic =
        m.put(
            row,
            m.icon(
                picked
                    ? ic_check_circle_fill
                    : entry.dir ? ic_folder_fill : ic_description_fill,
                picked || entry.dir ? m.accent : m.sub),
            34,
            34,
            0);
    ic.setBackground(m.shape(picked || entry.dir ? m.chip : m.raised, 11));
    m.pad(ic, 7, 7);
    m.gap(row, 12);

    LinearLayout col = m.put(row, m.col(), 0, WRAP, 1);
    TextView nameTv = m.add(col, m.one(entry.name, 15, m.fg, true));
    nameTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    String meta =
        entry.dir
            ? (entry.modifiedMs > 0 ? dateFmt.format(new Date(entry.modifiedMs)) : "Folder")
            : m.size(entry.size)
                + (entry.modifiedMs > 0
                    ? "  ·  " + dateFmt.format(new Date(entry.modifiedMs))
                    : "");
    m.add(col, m.one(meta, 12, m.sub, false));

    if (!selecting) {
      ImageView more = m.put(row, m.icon(ic_more_vert, m.sub), 36, 36, 0);
      m.pad(more, 8, 8);
      more.setContentDescription("Options for " + entry.name);
      m.touch(more, 0, 18, () -> showEntryMenu(entry));
    }

    row.setContentDescription(entry.name);
    row.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x16000000),
            m.shape(picked ? m.chip : m.panel, 18),
            m.shape(Color.WHITE, 18)));
    row.setOnClickListener(v -> openEntry(entry));
    row.setOnLongClickListener(
        v -> {
          toggleSelection(entry);
          return true;
        });
    row.setLayoutParams(new AbsListView.LayoutParams(MATCH, WRAP));
    return row;
  }
}
