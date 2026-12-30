package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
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
    final Runnable onDrop;

    Target(Supplier<File> destination, Runnable navigate) {
      this(destination, navigate, null);
    }

    Target(Supplier<File> destination, Runnable navigate, Runnable onDrop) {
      this.destination = destination;
      this.navigate = navigate;
      this.onDrop = onDrop;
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
    panel.setBackground(m.shape(m.dockMotion.surface(), 28));
    panel.setElevation(m.dp(6));
    m.pad(panel, 6, 6);
    places = m.add(panel, m.col());
    places.setVisibility(View.GONE);
    LinearLayout bar = m.add(panel, m.row());
    target(bar, "Locations", () -> null, () -> show(0), null);
    target(bar, "Up", this::parent, null, null);
    target(bar, "Drop here", () -> m.page == 1 ? m.dir : null, null, null);

    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM);
    int navHeight =
        m.footer != null && m.footer.getHeight() > 0 ? m.footer.getHeight() : m.dp(68);
    int bottomGap = m.frame.getPaddingBottom() + navHeight + m.dp(10);
    lp.setMargins(m.dp(14), 0, m.dp(14), bottomGap);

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
        View view =
            hit(panel.getGlobalVisibleRect(bounds) && bounds.contains(x, y) ? panel : m.frame, x, y);
        Target target = view == null ? null : (Target) view.getTag(R.id.drag_destination);
        if (event.getAction() == DragEvent.ACTION_DROP) {
          clear();
          if (target != null && target.onDrop != null) {
            target.onDrop.run();
            return true;
          }
          File dest = target == null ? null : target.destination.get();
          if (dest == null) {
            // Fallback: dropping anywhere in empty space inside the current Browse folder moves here.
            if (m.page == 1 && m.body != null && m.body.getGlobalVisibleRect(bounds)
                && bounds.contains(x, y)) {
              dest = m.dir;
            } else {
              return false;
            }
          }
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
    int count = m.side.shortWindow() ? 4 : 6;
    page = index * count >= entries.size() ? 0 : index;
    places.removeAllViews();
    places.setVisibility(View.VISIBLE);
    LinearLayout row = null;
    for (int i = page * count; i < Math.min(entries.size(), (page + 1) * count); i++) {
      if (i % 2 == 0) row = m.add(places, m.row());
      File f = entries.get(i);
      target(row, folders.get(f), () -> f, null, null);
    }
    // Special non-moving drop destinations: Starred & Secure folder
    LinearLayout special = m.add(places, m.row());
    target(special, "Starred", () -> null, null, () -> m.star(batch.files));
    target(special, "Secure", () -> null, null, this::copyToSecure);
    row = m.add(places, m.row());
    if (entries.size() > count) target(row, "More", () -> null, () -> show(page + 1), null);
    target(row, "Hide locations", () -> null, () -> places.setVisibility(View.GONE), null);
  }

  private void copyToSecure() {
    int copied = 0;
    for (File f : batch.files) {
      if (f != null && f.isFile() && m.valid(f)) {
        m.secure.copy(f);
        copied++;
      }
    }
    if (copied == 0) m.toast("Select files to copy to Secure");
  }

  void target(
      LinearLayout row, String title, Supplier<File> dest, Runnable navigate, Runnable onDrop) {
    TextView label = m.put(row, m.one(title, 13, m.onChip, true), 0, 44, 1);
    label.setGravity(Gravity.CENTER);
    label.setBackground(m.shape(m.chip, 22));
    ((LinearLayout.LayoutParams) label.getLayoutParams()).setMargins(m.dp(3), m.dp(3), m.dp(3), m.dp(3));
    label.setTag(R.id.drag_destination, new Target(dest, navigate, onDrop));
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
    boolean validDrop =
        (target.onDrop != null)
            || (target.destination != null && target.destination.get() != null);
    if (validDrop) {
      hoveredForeground = view.getForeground();
      int radius = view instanceof FileCell ? (((FileCell) view).tile ? 22 : 16) : 22;
      GradientDrawable ring = m.shape((m.accent & 0x00ffffff) | 0x22000000, radius);
      ring.setStroke(m.dp(2), m.accent);
      // Inset inside view bounds so the border never clips against the screen/list edges.
      view.setForeground(new InsetDrawable(ring, m.dp(1), m.dp(1), m.dp(1), m.dp(1)));
      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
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
      hovered.setAlpha(1f);
      if (hoveredForeground != null) {
        hovered.setForeground(hoveredForeground);
        hoveredForeground = null;
      } else if (hovered.getForeground() instanceof InsetDrawable
          || hovered.getForeground() instanceof GradientDrawable) {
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
