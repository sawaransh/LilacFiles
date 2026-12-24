package in.sawaransh.lilacfiles;

import android.content.UriPermission;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Move connected shortcuts without changing grants, file paths or the open folder. */
final class FolderOrder implements View.OnTouchListener, Runnable {
  static final String KEY = "connectedFolderOrder";

  static List<UriPermission> grants(Main m) {
    List<UriPermission> result = new ArrayList<>();
    for (UriPermission grant : m.getContentResolver().getPersistedUriPermissions())
      if (grant.isReadPermission() && DocumentsContract.isTreeUri(grant.getUri()))
        result.add(grant);
    List<String> order = Arrays.asList(m.prefs.getString(KEY, "").split("\n"));
    result.sort(
        Comparator.comparingInt(
            g -> {
              int rank = order.indexOf(g.getUri().toString());
              return rank < 0 ? Integer.MAX_VALUE : rank;
            }));
    return result;
  }

  final Main m;
  final SidePanel panel;
  final List<View> rows = new ArrayList<>();
  final List<String> keys = new ArrayList<>();
  View held;
  ScrollView scroll;
  int from, to, step, initialScroll;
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

  void add(View row, Uri uri, Runnable editor) {
    rows.add(row);
    keys.add(uri.toString());
    row.setOnTouchListener(this);
    row.setOnLongClickListener(
        v -> {
          if (held != null) return true;
          if (pressed != v) {
            editor.run();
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
          step = rows.size() > 1 ? rows.get(1).getTop() - rows.get(0).getTop() : v.getHeight();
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
    held.setTranslationY(Math.max(-from * step, Math.min((rows.size() - 1 - from) * step, delta)));
    int target = from + Math.round(held.getTranslationY() / step);
    if (target != to) {
      to = target;
      for (int i = 0; i < rows.size(); i++) {
        if (i == from) continue;
        int shift = i > from && i <= to ? -step : i < from && i >= to ? step : 0;
        move(rows.get(i), shift);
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
      m.prefs.edit().putString(KEY, String.join("\n", keys)).apply();
      m.providers.revision++;
    }
    if (!changed) for (View v : rows) move(v, 0);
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
            int stride = parent.indexOfChild(rows.get(1)) - start;
            for (View v : rows) {
              v.animate().cancel();
              v.setTranslationY(v.getTop() + v.getTranslationY());
              parent.removeView(v);
            }
            rows.add(dest, rows.remove(source));
            for (int i = 0; i < rows.size(); i++) {
              View v = rows.get(i);
              parent.addView(v, start + i * stride);
              v.setTranslationY(v.getTranslationY() - top - i * step);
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
                if (changed) m.refreshConnectedRows();
                if (panel != m.side) m.side.bind();
              },
              Motion.enabled() ? 170 : 0);
        });
  }
}
