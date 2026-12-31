package in.sawaransh.lilacfiles;

import android.content.UriPermission;
import android.provider.DocumentsContract;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Shared long-press drag for shortcuts, sidebar items and whole sections. */
final class FolderOrder implements View.OnTouchListener, Runnable {
  static final String INTERNAL = "internal", MANAGE = "manage";
  static final String KEY = "connectedFolderOrder";

  static final class Source {
    final Volumes.Drive drive;
    final UriPermission grant;
    final String key;

    Source(Volumes.Drive drive, UriPermission grant) {
      this.drive = drive;
      this.grant = grant;
      // Preserve existing folder keys. Drive identity does not depend on its current mount path.
      key = drive == null ? grant.getUri().toString() : "drive:" + drive.id;
    }
  }

  static List<Source> sources(Main m) {
    List<Source> result = new ArrayList<>();
    for (Volumes.Drive drive : m.volumes.shortcuts()) result.add(new Source(drive, null));
    for (UriPermission grant : m.getContentResolver().getPersistedUriPermissions())
      if (grant.isReadPermission() && DocumentsContract.isTreeUri(grant.getUri()))
        result.add(new Source(null, grant));
    List<String> order = Arrays.asList(m.prefs.getString(KEY, "").split("\n"));
    boolean legacy = order.stream().noneMatch(key -> key.startsWith("drive:") || key.equals(INTERNAL));
    result.sort(
        Comparator.comparingInt(
            source -> {
              if (legacy && source.drive != null) return -1;
              int rank = order.indexOf(source.key);
              return rank < 0 ? Integer.MAX_VALUE : rank;
            }));
    return result;
  }

  static List<UriPermission> grants(Main m) {
    List<UriPermission> grants = new ArrayList<>();
    for (Source source : sources(m)) if (source.grant != null) grants.add(source.grant);
    return grants;
  }

  final Main m;
  final SidePanel panel;
  final List<View> rows = new ArrayList<>();
  final List<String> keys = new ArrayList<>();
  java.util.function.Consumer<List<String>> save;
  boolean sections;
  final Map<View, List<View>> blocks = new HashMap<>();
  View held;
  ScrollView scroll;
  int from, to, step, gap, initialScroll;
  float down, finger;
  boolean selected, dragging;
  View pressed, previous;
  android.graphics.drawable.Drawable previousBackground;
  Runnable edit;
  android.graphics.drawable.Drawable background;

  FolderOrder(Main m, SidePanel panel) {
    this.m = m;
    this.panel = panel;
  }

  // Storage management and the sidebar share one order. Keep hidden rows and
  // disconnected drives in their slots while moving only the visible entries.
  private static List<String> storageOrder(Main m) {
    List<String> all = new ArrayList<>();
    for (String key : m.prefs.getString(KEY, "").split("\n"))
      if (!key.isEmpty() && !all.contains(key)) all.add(key);
    return all;
  }

  static void resetStorageActions(Main m, android.content.SharedPreferences.Editor edit) {
    List<String> all = storageOrder(m);
    all.remove(INTERNAL);
    all.remove(MANAGE);
    edit.putString(KEY, String.join("\n", all));
  }

  private List<String> withStorageActions() {
    List<String> all = storageOrder(m);
    if (!all.contains(INTERNAL)) all.add(0, INTERNAL);
    if (!all.contains(MANAGE)) all.add(MANAGE);
    for (String key : keys) if (!all.contains(key))
      all.add(all.get(all.size() - 1).equals(MANAGE) ? all.size() - 1 : all.size(), key);
    return all;
  }

  void storage(LinearLayout parent) {
    if (rows.isEmpty()) return;
    int start = parent.indexOfChild(rows.get(0)), index = 0;
    for (String key : withStorageActions()) {
      int old = keys.indexOf(key);
      if (old < 0) continue;
      if (old != index) {
        keys.add(index, keys.remove(old));
        View v = rows.remove(old);
        rows.add(index, v);
        parent.removeView(v);
        parent.addView(v, start + index);
      }
      index++;
    }
  }

  void heading(LinearLayout parent, int start, int section) {
    if (start >= parent.getChildCount()) return;
    View header = parent.getChildAt(start);
    String key = Integer.toString(section);
    if (header instanceof TextView) add(header, key, null);
    else {
      // Headerless bookmarks still travel as an independent section.
      rows.add(header);
      keys.add(key);
    }
  }

  void last(LinearLayout parent, int id) {
    add(parent.getChildAt(parent.getChildCount() - 1), Integer.toString(id), null);
  }

  void add(View row, Source source, Runnable editor) {
    add(row, source.key, editor);
  }

  void add(View row, String key, Runnable editor) {
    rows.add(row);
    keys.add(key);
    row.setOnTouchListener(this);
    row.setOnLongClickListener(
        v -> {
          if (held != null) return true;
          if (pressed != v) {
            if (editor != null) editor.run();
            return true;
          }
          edit = editor;
          dragging = false;
          if (panel != null) {
            for (int i = 0; i < panel.links.getChildCount(); i++) {
              View other = panel.links.getChildAt(i);
              if (other != v && other.isSelected()) {
                previous = other;
                previousBackground = other.getBackground();
                other.setSelected(false);
                other.setBackground(null);
                break;
              }
            }
          }
          if (panel != null
              && panel.connected != null
              && m.providers.current != null
              && m.providers.current.pendingTree != null) m.providers.current.back();
          held = v;
          from = to = rows.indexOf(v);
          if (sections) {
            // Collect at gesture start so recent item drags are reflected in the block.
            LinearLayout parent = (LinearLayout) v.getParent();
            for (int i = 0; i < rows.size(); i++) {
              View header = rows.get(i);
              int end = i + 1 == rows.size() ? parent.getChildCount() : parent.indexOfChild(rows.get(i + 1));
              List<View> block = new ArrayList<>();
              for (int j = parent.indexOfChild(header); j < end; j++) block.add(parent.getChildAt(j));
              blocks.put(header, block);
            }
          }
          gap = !sections && rows.size() > 1 ? rows.get(1).getTop() - rows.get(0).getBottom() : 0;
          step = height(v) + gap;
          scroll = null;
          for (ViewParent p = v.getParent(); p != null; p = p.getParent())
            if (p instanceof ScrollView) {
              scroll = (ScrollView) p;
              break;
            }
          initialScroll = scroll == null ? 0 : scroll.getScrollY();
          v.getParent().requestDisallowInterceptTouchEvent(true);
          selected = v.isSelected();
          v.setSelected(true);
          v.setActivated(true);
          background = v.getBackground();
          v.setBackground(m.shape(m.chip, 24));
          v.setTranslationZ(m.dp(6));
          if (panel != null && !panel.expanded()) panel.expandForDrag();
          v.announceForAccessibility(
              "Move "
                  + v.getContentDescription()
                  + ", position "
                  + (from + 1)
                  + " of "
                  + rows.size());
          return true;
        });
    row.addOnAttachStateChangeListener(
        new View.OnAttachStateChangeListener() {
          public void onViewAttachedToWindow(View v) {}

          public void onViewDetachedFromWindow(View v) {
            if (held == v) finish(false);
          }
        });
  }

  public boolean onTouch(View v, MotionEvent e) {
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN && held == null) {
      pressed = v;
      down = finger = e.getRawY();
    }
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) pressed = null;
    if (held != v) return false;
    if (action == MotionEvent.ACTION_MOVE) {
      finger = e.getRawY();
      if (!dragging && Math.abs(finger - down) <= ViewConfiguration.get(m).getScaledTouchSlop())
        return false;
      dragging = true;
      v.removeCallbacks(this);
      run();
    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
      finish(action == MotionEvent.ACTION_UP);
    return false; // Let View finish its long press without firing a click.
  }

  public void run() {
    if (held == null || step <= 0) return;
    float delta = finger - down + (scroll == null ? 0 : scroll.getScrollY() - initialScroll);
    // Drive rows include a second line, so use actual bounds for each drop slot.
    int min = rows.get(0).getTop() - held.getTop();
    View last = rows.get(rows.size() - 1);
    int max = last.getTop() + height(last) - held.getTop() - height(held);
    float translation = Math.max(min, Math.min(max, delta));
    for (View v : block(held)) v.setTranslationY(translation);
    int target = from;
    if (delta > 0) {
      while (target + 1 < rows.size() && held.getY() + height(held) > center(target + 1))
        target++;
    } else {
      while (target > 0 && held.getY() < center(target - 1)) target--;
    }
    if (target != to) {
      to = target;
      for (int i = 0; i < rows.size(); i++) {
        if (i == from) continue;
        int shift = i > from && i <= to ? -step : i < from && i >= to ? step : 0;
        for (View v : block(rows.get(i))) move(v, shift);
      }
    }
    if (scroll == null) return;
    int[] xy = new int[2];
    scroll.getLocationOnScreen(xy);
    float local = finger - xy[1];
    int edge = m.dp(42);
    int dir =
        local < edge && to > 0
            ? -1
            : local > scroll.getHeight() - edge && to < rows.size() - 1 ? 1 : 0;
    if (dir != 0 && scroll.canScrollVertically(dir)) {
      scroll.scrollBy(0, dir * m.dp(5));
      held.postOnAnimation(this);
    }
  }

  private List<View> block(View row) {
    return sections ? blocks.get(row) : Collections.singletonList(row);
  }

  private int height(View row) {
    if (!sections) return row.getHeight();
    List<View> views = blocks.get(row);
    return views.get(views.size() - 1).getBottom() - row.getTop();
  }

  private float center(int i) {
    View row = rows.get(i);
    return row.getTop() + height(row) / 2f;
  }

  void move(View row, float y) {
    row.animate().cancel();
    if (Motion.enabled())
      row.animate().translationY(y).setDuration(155).setInterpolator(Motion.EASE).start();
    else row.setTranslationY(y);
  }

  void finish(boolean commit) {
    View row = held;
    held = null;
    row.removeCallbacks(this);
    row.setTranslationZ(0);
    row.setSelected(selected);
    row.setActivated(false);
    row.setBackground(background);
    if (previous != null) {
      previous.setBackground(previousBackground);
      previous.setSelected(true);
      previous = null;
      previousBackground = null;
    }
    if (row.getParent() != null) row.getParent().requestDisallowInterceptTouchEvent(false);
    boolean changed = commit && from != to;
    Runnable openEditor = commit && !dragging ? edit : null;
    edit = null;
    if (changed) {
      keys.add(to, keys.remove(from));
      if (save != null) save.accept(keys);
      else {
        List<String> full = withStorageActions();
        SidebarLayout.merge(full, keys);
        m.prefs.edit().putString(KEY, String.join("\n", full)).apply();
        m.providers.revision++;
      }
    }
    if (!changed) for (View r : rows) for (View v : block(r)) move(v, 0);
    if (!commit && !row.isAttachedToWindow()) return;
    final int source = from, dest = to;
    m.ui.post(
        () -> {
          if (!row.isAttachedToWindow() || m.isDestroyed()) return;
          if (openEditor != null) {
            if (panel != null && panel.expanding) {
              panel.expanding = false;
              panel.bind();
              if (m.listView != null) m.configureGrid(m.listView);
            }
            openEditor.run();
            return;
          }
          if (changed) {
            LinearLayout parent = (LinearLayout) row.getParent();
            int start = parent.indexOfChild(rows.get(0));
            int top = rows.get(0).getTop();
            int stride = sections ? 1 : parent.indexOfChild(rows.get(1)) - start;
            for (View r : rows) for (View v : block(r)) {
              v.animate().cancel();
              v.setTranslationY(v.getTop() + v.getTranslationY());
              parent.removeView(v);
            }
            rows.add(dest, rows.remove(source));
            int slot = start;
            for (View r : rows) for (View v : block(r)) {
              parent.addView(v, slot);
              slot += stride;
              v.setTranslationY(v.getTranslationY() - top);
              top += v.getHeight() + gap;
              move(v, 0);
            }
          }
          m.ui.postDelayed(
              () -> {
                if (m.isDestroyed() || held != null) return;
                if (panel != null && panel.expanding) {
                  panel.expanding = false;
                  if (panel.rail.isAttachedToWindow()) panel.bind();
                  if (panel.connected == null && m.listView != null) m.configureGrid(m.listView);
                  if (panel.connected != null && m.providers.current != null)
                    m.providers.current.configure();
                }
                if (changed && save == null) m.refreshConnectedRows();
                if (panel != m.side) m.side.bind();
              },
              Motion.enabled() ? 170 : 0);
        });
  }
}
