package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.function.Supplier;

/** Attached above the page so a folder change never detaches the active drag. */
final class DragMenu {
  final Main m;
  final Navigator.Drag batch;
  final LinearLayout panel, places;
  final FrameLayout host, overlay;
  final android.graphics.Rect bounds = new android.graphics.Rect();
  final int[] offset = new int[2];

  static final class Target {
    final Supplier<File> destination;
    final Runnable navigate;

    Target(Supplier<File> destination, Runnable navigate) {
      this.destination = destination;
      this.navigate = navigate;
    }
  }
  View hovered;
  Drawable hoveredForeground;
  Runnable pending;
  int page;

  DragMenu(Main m, Navigator.Drag batch) {
    this.m = m;
    this.batch = batch;
    host = m.findViewById(android.R.id.content);
    panel = m.col();
    panel.setBackground(m.shape(m.raised, 24));
    panel.setElevation(m.dp(10));
    m.pad(panel, 8, 6);
    places = m.add(panel, m.col());
    places.setVisibility(View.GONE);
    LinearLayout bar = m.add(panel, m.row());
    target(bar, "Locations", () -> null, () -> show(0));
    target(bar, "Up", this::parent, null);
    target(bar, "Drop here", () -> m.page == 1 ? m.dir : null, null);
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM);
    lp.setMargins(m.dp(8), 0, m.dp(8), m.frame.getPaddingBottom() + m.dp(6));
    // Android may skip DRAG_STARTED on rows inflated after navigation. Hit-test
    // the current page from one listener that stays attached for the entire drag.
    overlay = new FrameLayout(m);
    overlay.addView(panel, lp);
    host.addView(overlay, new FrameLayout.LayoutParams(MATCH, MATCH));
    overlay.setOnDragListener(this::drag);
  }

  View hit(View view, int x, int y) {
    if (view.getVisibility() != View.VISIBLE || !view.getGlobalVisibleRect(bounds)
        || !bounds.contains(x, y)) return null;
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int i = group.getChildCount() - 1; i >= 0; i--) {
        View found = hit(group.getChildAt(i), x, y);
        if (found != null) return found;
      }
    }
    return view.getTag(R.id.drag_destination) != null ? view : null;
  }

  boolean drag(View layer, DragEvent event) {
    if (event.getLocalState() != batch) return false;
    switch (event.getAction()) {
      case DragEvent.ACTION_DRAG_LOCATION:
      case DragEvent.ACTION_DROP:
        layer.getLocationInWindow(offset);
        int x = offset[0] + (int) event.getX(), y = offset[1] + (int) event.getY();
        View view = hit(panel.getGlobalVisibleRect(bounds) && bounds.contains(x, y) ? panel : m.frame, x, y);
        Target target = view == null ? null : (Target) view.getTag(R.id.drag_destination);
        if (event.getAction() == DragEvent.ACTION_DROP) {
          clear();
          File dest = target == null ? null : target.destination.get();
          if (dest == null) return false;
          m.navx.dropTransfer(batch.files, dest);
        } else if (hovered != view) {
          clear();
          if (view != null) hover(view, target);
        }
        break;
      case DragEvent.ACTION_DRAG_EXITED:
        clear();
        break;
      case DragEvent.ACTION_DRAG_ENDED:
        clear();
        m.ui.post(this::finish);
        break;
    }
    return true;
  }

  File parent() {
    return m.page == 1 && !m.volumes.atRoot(m.dir) ? m.dir.getParentFile() : m.root;
  }

  void show(int index) {
    LinkedHashMap<File, String> folders = new LinkedHashMap<>();
    folders.put(m.root, m.title(m.root));
    for (Volumes.Drive d : m.volumes.shortcuts()) folders.put(d.root, d.name);
    for (File f : m.tabs) folders.putIfAbsent(f, "Tab · " + m.title(f));
    for (String path : m.orderedStars()) {
      File f = new File(path);
      if (m.valid(f) && f.isDirectory()) folders.putIfAbsent(f, "★ " + m.title(f));
    }
    List<File> entries = new ArrayList<>(folders.keySet());
    int count = m.side.shortWindow() ? 4 : 8;
    page = index * count >= entries.size() ? 0 : index;
    places.removeAllViews();
    places.setVisibility(View.VISIBLE);
    LinearLayout row = null;
    for (int i = page * count; i < Math.min(entries.size(), (page + 1) * count); i++) {
      if (i % 2 == 0) row = m.add(places, m.row());
      File f = entries.get(i);
      target(row, folders.get(f), () -> f, null);
    }
    row = m.add(places, m.row());
    if (entries.size() > count) target(row, "More", () -> null, () -> show(page + 1));
    target(row, "Hide locations", () -> null, () -> places.setVisibility(View.GONE));
  }

  void target(LinearLayout row, String title, Supplier<File> dest, Runnable navigate) {
    TextView label = m.put(row, m.one(title, 13, m.fg, true), 0, 46, 1);
    label.setGravity(Gravity.CENTER);
    label.setBackground(m.shape(m.chip, 16));
    ((LinearLayout.LayoutParams) label.getLayoutParams()).setMargins(4, 3, 4, 3);
    label.setTag(R.id.drag_destination, new Target(dest, navigate));
  }

  void open(File folder) {
    if (folder == null || !m.valid(folder) || !folder.isDirectory()) return;
    for (File source : batch.files) if (folder.toPath().startsWith(source.toPath())) return;
    places.setVisibility(View.GONE);
    if (m.page != 1 || !folder.equals(m.dir)) {
      m.frame.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
      m.openDir(folder);
    }
  }

  void hover(View view, Target target) {
    hovered = view;
    File dest = target.destination != null ? target.destination.get() : null;
    if (dest != null) {
      hoveredForeground = view.getForeground();
      GradientDrawable ring = m.shape((m.accent & 0x00ffffff) | 0x26000000, 18);
      ring.setStroke(m.dp(2), m.accent);
      view.setForeground(ring);
      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
      if (Motion.enabled()) {
        view.animate().scaleX(1.015f).scaleY(1.015f).setDuration(120).setInterpolator(Motion.EASE).start();
      }
    } else {
      view.setAlpha(.62f);
    }
    if (target.navigate == null) return;
    pending = () -> {
      if (hovered == view && view.isShown() && view.getTag(R.id.drag_destination) == target
          && m.navx.menu == this && !m.busy && m.dialog == null && !m.paused)
        target.navigate.run();
    };
    m.ui.postDelayed(pending, 650);
  }

  void clear() {
    if (pending != null) m.ui.removeCallbacks(pending);
    pending = null;
    if (hovered != null) {
      hovered.animate().cancel();
      hovered.setScaleX(1f);
      hovered.setScaleY(1f);
      hovered.setAlpha(1f);
      if (hoveredForeground != null) {
        hovered.setForeground(hoveredForeground);
        hoveredForeground = null;
      } else if (hovered.getForeground() instanceof GradientDrawable) {
        hovered.setForeground(null);
      }
    }
    hovered = null;
  }

  void finish() {
    clear();
    host.removeView(overlay);
    if (m.navx.menu == this) m.navx.menu = null;
  }
}
