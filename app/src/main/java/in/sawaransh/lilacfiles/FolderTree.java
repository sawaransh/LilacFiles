package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Landscape navigation. Probe visible rows and fully list only expanded branches. */
final class FolderTree extends BaseAdapter {
  final Main m;
  final LinkedHashSet<File> expanded = new LinkedHashSet<>();
  final Map<File, List<File>> children = new HashMap<>();
  final Map<File, Future<?>> pending = new HashMap<>();
  // Keep slow directory checks off the queue that opens the selected folder.
  final ThreadPoolExecutor checks =
      new ThreadPoolExecutor(2, 2, 15, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
  final Map<File, FutureTask<Boolean>> probes = new HashMap<>();
  final Map<File, Boolean> branches = new HashMap<>();
  final ArrayList<File> rows = new ArrayList<>();
  File root, current, anchor;
  int offset;
  boolean hidden, tracking;
  File reveal, requested;
  ListView list;

  FolderTree(Main m) {
    this.m = m;
    checks.allowCoreThreadTimeOut(true);
  }

  boolean enabled() {
    Configuration c = m.getResources().getConfiguration();
    return m.page == 1
        && m.navx.pref("splitTree", true)
        && !m.navx.dual()
        && c.screenWidthDp > c.screenHeightDp
        && m.side.contentWidth() >= 416;
  }

  int fileWidth() {
    int width = m.side.contentWidth();
    if (enabled()) return Math.round(width * .56f);
    return m.navx.dual() && m.navx.horizontal() ? width / 2 : width;
  }

  boolean intercept(MotionEvent event) {
    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
      android.graphics.Rect bounds = new android.graphics.Rect();
      tracking =
          list != null
              && list.getGlobalVisibleRect(bounds)
              && bounds.contains((int) event.getX(), (int) event.getY());
    }
    return tracking;
  }

  void save(Bundle state) {
    if (current == null) return;
    ArrayList<String> paths = new ArrayList<>();
    // Keep saved instance state small even after exploring a large tree.
    for (File f : expanded) {
      if (paths.size() >= 48) break;
      if (f.getPath().length() <= 512) paths.add(f.getPath());
    }
    state.putStringArrayList("branches", paths);
  }

  void restore(Bundle state) {
    ArrayList<String> paths = state.getStringArrayList("branches");
    if (paths != null) for (String path : paths) expanded.add(new File(path));
  }

  static boolean visibleFolder(Path path, boolean showHidden) {
    File f = path.toFile();
    return !f.getName().equalsIgnoreCase(Disk.BIN)
        && (showHidden || !f.isHidden())
        && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS);
  }

  static boolean hasChild(File folder, boolean showHidden) {
    try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder.toPath())) {
      for (Path path : stream) {
        if (Thread.currentThread().isInterrupted()) break;
        if (visibleFolder(path, showHidden)) return true;
      }
    } catch (IOException | RuntimeException unavailable) {
      // An unreadable branch has no usable expand action.
    }
    return false;
  }

  void resetChecks() {
    for (Future<?> task : probes.values()) task.cancel(true);
    checks.getQueue().clear();
    probes.clear();
    branches.clear();
  }

  void probe(File folder) {
    if (list == null
        || folder.equals(current)
        || pending.containsKey(folder)
        || probes.containsKey(folder)
        || checks.isShutdown()) return;
    boolean showHidden = hidden;
    FutureTask<Boolean> task =
        new FutureTask<>(() -> hasChild(folder, showHidden)) {
          @Override
          protected void done() {
            if (isCancelled()) return;
            m.ui.post(
                () -> {
                  if (!probes.remove(folder, this) || list == null) return;
                  try {
                    branches.put(folder, get());
                  } catch (java.util.concurrent.ExecutionException failure) {
                    branches.put(folder, false);
                  } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                  }
                  // Updating the arrow in place avoids relayout and preserves ongoing scrolling.
                  for (int i = 0; i < list.getChildCount(); i++) {
                    Row row = (Row) list.getChildAt(i);
                    if (folder.equals(row.folder)) row.updateArrow();
                  }
                });
          }
        };
    probes.put(folder, task);
    checks.execute(task);
  }

  void detach() {
    resetChecks();
    if (list != null) {
      remember();
      list.setAdapter(null);
      list = null;
    }
    for (Future<?> task : pending.values()) task.cancel(true);
    pending.clear();
    if (!enabled()) {
      children.clear();
      rows.clear();
    }
  }

  void remember() {
    if (list.getChildCount() == 0 || list.getFirstVisiblePosition() >= rows.size()) return;
    anchor = rows.get(list.getFirstVisiblePosition());
    offset = list.getChildAt(0).getTop();
  }

  void attach() {
    File drive = m.volumes.rootFor(m.dir);
    if (!Objects.equals(root, drive) || hidden != m.hidden) {
      children.clear();
      if (root != null) expanded.clear();
      root = drive;
      hidden = m.hidden;
      anchor = current = null;
    }
    requested = null;
    reveal = !m.dir.equals(current) || rows.isEmpty() ? m.dir : null;
    current = m.dir;
    if (reveal != null) {
      for (File f = current; f != null; f = f.getParentFile()) {
        expanded.add(f);
        if (f.equals(root)) break;
      }
    } else {
      // Retain the scroll anchor while refreshing the open branches.
      children.clear();
    }
    LinearLayout pair = m.put(m.frame, m.row(), MATCH, 0, 1);
    m.pad(pair, 10, 3);
    list = m.put(pair, new ListView(m), 0, MATCH, .44f);
    list.setAccessibilityPaneTitle("Folder tree");
    list.setRecyclerListener(
        view -> {
          FutureTask<Boolean> task = probes.remove(((Row) view).folder);
          if (task != null) {
            task.cancel(true);
            checks.remove(task);
          }
        });
    list.setSelector(new ColorDrawable(0));
    list.setDivider(null);
    list.setItemsCanFocus(true);
    list.setVerticalScrollBarEnabled(true);
    m.dockMotion.watch(list);
    m.gap(pair, 8);
    m.put(pair, new View(m), 1, MATCH, 0).setBackgroundColor(m.line);
    m.gap(pair, 10);
    m.body = m.put(pair, m.col(), 0, MATCH, .56f);
    m.body.setAccessibilityPaneTitle(m.title(current));
    m.load();
    list.setAdapter(this);
    rebuild();
  }

  // Reuse Browse's scan for the selected directory, including sort-independent filtering.
  void loaded(List<File> folders) {
    if (list == null) return;
    children.put(current, folders);
    rebuild();
  }

  void prune(Set<File> removed) {
    if (list == null || removed.isEmpty()) return;
    resetChecks();
    expanded.removeIf(f -> Deletion.contains(removed, f));
    children.keySet().removeIf(f -> Deletion.contains(removed, f));
    for (List<File> folders : children.values())
      folders.removeIf(f -> Deletion.contains(removed, f));
    rebuild();
  }

  void refreshBranches() {
    resetChecks();
    for (Future<?> task : pending.values()) task.cancel(true);
    pending.clear();
    requested = reveal = null;
    // Retain the current tree until the new listings arrive.
    for (File folder : rows)
      if (expanded.contains(folder) && !folder.equals(current)) request(folder);
  }

  void request(File folder) {
    if (folder.equals(current) || pending.containsKey(folder)) return;
    int ticket = m.epoch;
    boolean showHidden = hidden;
    pending.put(
        folder,
        m.scan.submit(
            () -> {
              ArrayList<File> found = new ArrayList<>();
              boolean failed = false;
              try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder.toPath())) {
                for (Path p : stream) {
                  if (Thread.currentThread().isInterrupted()) return;
                  if (visibleFolder(p, showHidden)) found.add(p.toFile());
                }
                found.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
              } catch (IOException | RuntimeException ex) {
                failed = true;
              }
              boolean unavailable = failed;
              m.ui.post(
                  () -> {
                    if (m.isDestroyed() || ticket != m.epoch || list == null) return;
                    pending.remove(folder);
                    if (!expanded.contains(folder)) return;
                    if (unavailable) {
                      expanded.remove(folder);
                      children.remove(folder);
                      branches.put(folder, false);
                      m.toast("Cannot list " + m.title(folder));
                    } else {
                      children.put(folder, found);
                      if (folder.equals(requested)) {
                        if (found.isEmpty()) m.toast("No subfolders in " + m.title(folder));
                        else reveal = found.get(0);
                        requested = null;
                      }
                    }
                    rebuild();
                  });
            }));
  }

  void rebuild() {
    if (list == null || root == null) return;
    remember();
    rows.clear();
    ArrayDeque<File> stack = new ArrayDeque<>();
    stack.push(root);
    while (!stack.isEmpty()) {
      File folder = stack.pop();
      rows.add(folder);
      if (!expanded.contains(folder)) continue;
      List<File> sub = children.get(folder);
      if (sub == null) request(folder);
      else for (int i = sub.size() - 1; i >= 0; --i) stack.push(sub.get(i));
    }
    notifyDataSetChanged();
    int index = reveal == null ? -1 : rows.indexOf(reveal);
    int first = anchor == null ? 0 : Math.max(0, rows.indexOf(anchor));
    if (index >= 0) {
      int height =
          list.getHeight() == 0
              ? m.getResources().getConfiguration().screenHeightDp - 120
              : (int) (list.getHeight() / m.getResources().getDisplayMetrics().density);
      int count = Math.max(2, (height - (int) (82 * (1 - m.dockMotion.fixed))) / 48);
      if (index < first || index >= first + count - 1) {
        first = Math.max(0, index - 1);
        offset = 0;
      }
      reveal = null;
    }
    list.setSelectionFromTop(first, offset);
  }

  void toggle(File folder) {
    requested = reveal = null;
    if (expanded.add(folder)) {
      if (!children.containsKey(folder)) requested = folder;
      else if (!children.get(folder).isEmpty()) reveal = children.get(folder).get(0);
    } else {
      expanded.remove(folder);
      if (!folder.equals(current)) {
        List<File> previous = children.remove(folder);
        if (previous != null) branches.put(folder, !previous.isEmpty());
      }
    }
    rebuild();
  }

  @Override
  public int getCount() {
    return rows.size();
  }

  @Override
  public File getItem(int i) {
    return rows.get(i);
  }

  @Override
  public long getItemId(int i) {
    return i;
  }

  final class Row extends LinearLayout {
    final ImageView arrow, icon;
    final LinearLayout label;
    final TextView name;
    File folder;

    Row() {
      super(m);
      setGravity(Gravity.CENTER_VERTICAL);
      arrow = m.button(this, ic_chevron_right, "", () -> toggle(folder));
      m.pad(arrow, 14, 14);
      label = m.put(this, m.row(), 0, 48, 1);
      icon = m.put(label, m.icon(ic_folder_fill, m.sub), 21, 21, 0);
      m.gap(label, 9);
      name = m.put(label, m.one("", 14, m.fg, true), 0, WRAP, 1);
      m.gap(label, 8);
      m.touch(
          label,
          0,
          16,
          () -> {
            if (!folder.equals(m.dir)) m.openDir(folder);
            else if (!expanded.contains(folder)) toggle(folder);
          });
    }

    void updateArrow() {
      List<File> known = children.get(folder);
      Boolean available = known != null ? Boolean.valueOf(!known.isEmpty()) : branches.get(folder);
      boolean expandable = Boolean.TRUE.equals(available);
      arrow.setVisibility(expandable ? VISIBLE : INVISIBLE);
      String hint =
          expandable
              ? (expanded.contains(folder) ? "Collapse " : "Expand ") + m.title(folder)
              : null;
      arrow.setContentDescription(hint);
      arrow.setTooltipText(hint);
      if (available == null) probe(folder);
    }

    void bind(File f) {
      boolean same = f.equals(folder);
      folder = f;
      String text = m.title(f);
      boolean active = f.equals(current);
      boolean open = expanded.contains(f);
      int depth = f.toPath().getNameCount() - root.toPath().getNameCount();
      setPaddingRelative(
          m.dp(Math.min(depth * 16, Math.max(20, (int) (m.side.contentWidth() * .44f) - 180))),
          0,
          0,
          0);
      setBackground(m.shape(active ? m.chip : 0, 16));
      label.setSelected(active);
      label.setContentDescription("Open " + text);
      label.setTooltipText(text);
      name.setText(text);
      name.setTextColor(active ? m.onChip : m.fg);
      icon.setImageResource(f.equals(root) ? ic_storage : active ? ic_folder_open : ic_folder_fill);
      icon.setColorFilter(active ? m.accent : m.sub);
      updateArrow();
      arrow.setColorFilter(active ? m.onChip : m.sub);
      arrow.setAlpha(pending.containsKey(f) ? .45f : 1f);

      float angle = open ? 90 : getLayoutDirection() == LAYOUT_DIRECTION_RTL ? 180 : 0;
      arrow.animate().cancel();
      if (same && Motion.enabled())
        arrow.animate().rotation(angle).setDuration(155).setInterpolator(Motion.EASE).start();
      else arrow.setRotation(angle);
      m.navx.drop(label, f);
    }
  }

  @Override
  public View getView(int i, View recycled, ViewGroup parent) {
    Row row = recycled instanceof Row ? (Row) recycled : new Row();
    row.bind(getItem(i));
    return row;
  }
}
