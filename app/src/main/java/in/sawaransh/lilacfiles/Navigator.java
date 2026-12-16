package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;

final class Navigator {
  final Main m;
  final LinkedList<File> past = new LinkedList<>(), forward = new LinkedList<>();
  final LinkedHashMap<File, Integer> positions =
      new LinkedHashMap<File, Integer>() {
        protected boolean removeEldestEntry(Map.Entry<File, Integer> e) {
          return size() > 100;
        }
      };
  File other;
  boolean split, secondActive;
  GridView second;
  LinearLayout activeActions, otherActions;
  final ArrayList<String> tasks = new ArrayList<>();

  Navigator(Main m) {
    this.m = m;
  }

  boolean pref(String name, boolean def) {
    return m.prefs.getBoolean(name, def);
  }

  void remember() {
    if (m.page == 1 && m.listView != null)
      positions.put(m.dir, m.listView.getFirstVisiblePosition());
  }

  void visit(File f, boolean record) {
    if (f == null || !m.valid(f) || !f.isDirectory()) {
      m.toast("Folder is unavailable");
      return;
    }
    remember();
    if (record && !m.dir.equals(f)) {
      past.remove(m.dir);
      past.addFirst(m.dir);
      if (past.size() > 50) past.removeLast();
      forward.clear();
    }
    if (m.slideDirection == 0 && m.page == 1 && !m.dir.equals(f))
      m.slideDirection = f.equals(m.dir.getParentFile()) ? -1 : 1;
    m.scrollY = 0;
    m.dir = f;
    m.tabs.set(m.tab, f);
    m.saveTabs();
    m.selected.clear();
    m.hideKeyboard();
    m.page = 1;
    m.scrollAt = positions.getOrDefault(f, 0);
    m.render();
  }

  void history(boolean back) {
    LinkedList<File> from = back ? past : forward, to = back ? forward : past;
    while (!from.isEmpty()) {
      File f = from.removeFirst();
      if (m.valid(f) && f.isDirectory()) {
        to.addFirst(m.dir);
        visit(f, false);
        return;
      }
    }
    m.toast(back ? "No earlier folder" : "No later folder");
  }

  void reset() {
    other = null;
    secondActive = false;
    past.clear();
    forward.clear();
    positions.clear();
  }

  void switchTab(int n) {
    if (n < 0 || n >= m.tabs.size()) return;
    if (m.page == 1) m.slideDirection = Integer.compare(n, m.tab);
    m.tab = n;
    File f = m.tabs.get(n);
    visit(m.valid(f) && f.isDirectory() ? f : m.root, true);
  }

  void newTab(File folder) {
    m.tabs.add(folder);
    switchTab(m.tabs.size() - 1);
  }

  void closeTab(int n) {
    if (m.tabs.size() < 2) return;
    m.tabs.remove(n);
    if (m.tab > n || m.tab == m.tabs.size()) m.tab--;
    switchTab(m.tab);
  }

  void swipe(int delta) {
    if (m.page != 1 || !m.selected.isEmpty()) return;
    int n = m.tab + delta;
    if (n >= 0 && n < m.tabs.size()) switchTab(n);
    else if (pref("cycle", false) && m.tabs.size() > 1) switchTab(n < 0 ? m.tabs.size() - 1 : 0);
    else if (n < 0) drawer();
    else newTab(m.root);
  }

  float sx, sy;
  boolean tracking, atTop, horizontal, pulling;
  ImageView pullIcon;

  void releaseGesture() {
    tracking = horizontal = pulling = false;
    if (pullIcon != null) {
      m.body.getOverlay().remove(pullIcon);
      pullIcon = null;
    }
    if (m.body != null && m.body.getTranslationX() != 0)
      m.body.animate().translationX(0).setDuration(155).setInterpolator(Motion.EASE).start();
  }

  void pull(float dy) {
    if (pullIcon == null) {
      pullIcon = m.icon(pref("pullHidden", false) ? ic_visibility : ic_refresh, m.onChip);
      pullIcon.setBackground(m.shape(m.chip, 22));
      m.pad(pullIcon, 10, 10);
      int x = (m.body.getWidth() - m.dp(44)) / 2;
      pullIcon.layout(x, 0, x + m.dp(44), m.dp(44));
      m.body.getOverlay().add(pullIcon);
    }
    float amount = Math.max(0, Math.min(1, dy / m.dp(108)));
    pullIcon.setTranslationY(m.dp(56 * amount - 44));
    pullIcon.setRotation((amount - 1) * 180);
  }

  boolean gesture(MotionEvent e) {
    int action = e.getActionMasked();
    if (m.page != 1
        || m.dialog != null
        || m.selecting
        || m.body == null
        || e.getPointerCount() > 1
        || action == MotionEvent.ACTION_CANCEL) {
      if (tracking) releaseGesture();
      return false;
    }
    if (action == MotionEvent.ACTION_DOWN) {
      sx = e.getRawX();
      sy = e.getRawY();
      int[] a = new int[2];
      m.body.getLocationOnScreen(a);
      tracking = sy >= a[1] && sy < a[1] + m.body.getHeight() && !dual();
      atTop = m.listView == null || !m.listView.canScrollVertically(-1);
      return false;
    }
    if (!tracking) return false;
    float dx = e.getRawX() - sx, dy = e.getRawY() - sy;
    if (!horizontal && !pulling && Math.max(Math.abs(dx), Math.abs(dy)) > m.dp(12)) {
      horizontal = Math.abs(dx) > Math.abs(dy) * 1.65f && pref("swipe", true);
      pulling = atTop && dy > Math.abs(dx) * 2;
      if (!horizontal && !pulling) tracking = false;
    }
    boolean consumed = horizontal || pulling;
    if (action == MotionEvent.ACTION_MOVE && consumed && Motion.enabled()) {
      if (horizontal) {
        m.body.animate().cancel();
        m.body.setTranslationX(Math.max(-m.dp(42), Math.min(m.dp(42), dx * .22f)));
      } else pull(dy);
    }
    if (action == MotionEvent.ACTION_UP) {
      if (horizontal && Math.abs(dx) > m.dp(78)) m.frame.post(() -> swipe(dx < 0 ? 1 : -1));
      if (pulling && dy > m.dp(108))
        m.frame.post(
            () -> {
              if (pref("pullHidden", false)) hidden();
              else m.refresh();
            });
      releaseGesture();
    }
    return consumed;
  }

  void hidden() {
    m.hidden = !m.hidden;
    m.prefs.edit().putBoolean("hidden", m.hidden).apply();
    m.refresh();
    m.toast(m.hidden ? "Showing hidden files" : "Hidden files off");
  }

  void toggle(LinearLayout b, String key, String label, boolean def) {
    boolean value = pref(key, def);
    LinearLayout item = m.add(b, m.row());
    m.pad(item, 13, 14);
    ImageView icon =
        m.put(
            item,
            m.icon(
                value ? ic_check_circle_fill : ic_radio_button_unchecked, value ? m.accent : m.sub),
            23,
            23,
            0);
    m.gap(item, 15);
    m.put(item, m.label(label, 16, m.fg, false), 0, WRAP, 1);
    item.setStateDescription(value ? "On" : "Off");
    m.touch(
        item,
        0,
        20,
        () -> {
          boolean next = !pref(key, def);
          icon.setImageResource(next ? ic_check_circle_fill : ic_radio_button_unchecked);
          icon.setColorFilter(next ? m.accent : m.sub);
          if (Motion.enabled()) {
            icon.setScaleX(.76f);
            icon.setScaleY(.76f);
            icon.animate()
                .scaleX(1)
                .scaleY(1)
                .setDuration(170)
                .setInterpolator(Motion.EASE)
                .start();
          }
          item.setStateDescription(next ? "On" : "Off");

          m.prefs.edit().putBoolean(key, next).apply();
          if (key.equals("dockLabels")) m.updateFooter(false);
          if (key.equals("autoDual")) {
            m.prefs.edit().remove("split").apply();
            split = false;
            denyAuto = false;
          }
          if (key.equals("folderView")) {
            m.grid = pref("grid", false);
            m.sort = m.prefs.getInt("sort", 0);
          }
          if (Arrays.asList(
                  "autoDual",
                  "tabs",
                  "closeTab",
                  "crumbs",
                  "iconSelect",
                  "thumb",
                  "round",
                  "fullName",
                  "extension",
                  "folderView")
              .contains(key)) m.settingsUi.refreshOnClose = true;
        });
  }

  void preferences(LinearLayout b) {
    toggle(b, "start", "Start in last folder", false);
    toggle(b, "swipe", "Swipe between tabs", true);
    toggle(b, "cycle", "Loop through open tabs", false);
    toggle(b, "pullHidden", "Pull down to toggle hidden files", false);
    toggle(b, "lastFolder", "Back visits previous folder", false);
    toggle(b, "tabs", "Show tab bar", true);
    toggle(b, "closeTab", "Show tab close buttons", true);
    toggle(b, "crumbs", "Show breadcrumbs", true);
    toggle(b, "iconSelect", "Tap icons to select", true);
    toggle(b, "thumb", "Show thumbnails", true);
    toggle(b, "round", "Rounded thumbnails", true);
    toggle(b, "fullName", "Wrap long names", false);
    toggle(b, "extension", "Show file extensions", true);
    toggle(b, "folderView", "Remember view and sort per folder", false);
    toggle(b, "autoDual", "Dual panel in landscape", true);
    toggle(b, "wideMedia", "Black media background", true);
    toggle(b, "haptic", "Vibrate on selection", true);
  }

  void drawer() {
    LinearLayout b = m.sheet("Locations", true);
    FrameLayout.LayoutParams lp =
        (FrameLayout.LayoutParams) ((View) b.getParent()).getLayoutParams();
    lp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
    lp.width = Math.min(m.dp(342), (int) (m.getResources().getDisplayMetrics().widthPixels * .87));
    lp.height = MATCH;
    lp.topMargin = 0;

    ((View) b.getParent()).setLayoutParams(lp);
    m.option(b, ic_home, "Home", () -> m.go(0));
    m.option(b, ic_storage, m.title(m.root), () -> m.openDir(m.root));
    if (m.root.equals(m.phone))
      m.option(b, ic_download, "Downloads", () -> m.openDir(new File(m.root, "Download")));
    m.option(
        b,
        ic_lock_fill,
        m.all
            ? (m.root.equals(m.phone) ? "Workspace" : "Internal storage")
            : "Connect phone storage",
        () -> {
          if (!m.all) m.accessInfo();
          else {
            m.switchRoot(m.root.equals(m.phone) ? m.vault : m.phone);
            m.go(1);
          }
        });
    m.option(b, ic_open_in_new, "Other storage & cloud", m.providers::locations);
    m.option(
        b,
        ic_history,
        "Recent files",
        () -> {
          m.category = -1;
          m.go(4);
        });
    m.option(b, ic_star, "Starred", () -> m.go(2));
    m.option(b, ic_delete, "Bin", () -> m.go(3));
    List<String> marks = new ArrayList<>(m.stars());
    Collections.sort(marks);
    for (String path : marks) {
      File f = new File(path);
      if (m.valid(f) && f.isDirectory())
        m.option(b, ic_folder_special_fill, f.getName(), () -> m.openDir(f));
    }
    m.hint(b, "Tools");
    m.option(b, ic_difference, "Duplicate files", m.tools::duplicates);
    m.option(b, ic_content_paste, "Tasks & clipboard", this::tasks);
    m.option(b, ic_settings, "Settings", m::settings);
    if (!past.isEmpty()) m.hint(b, "Visited folders");
    for (File f : past) if (f.exists()) m.option(b, ic_schedule, m.title(f), () -> m.openDir(f));
  }

  void tasks() {
    LinearLayout b = m.sheet("Tasks & clipboard");
    m.undo.offer(b);
    if (m.busy) m.hint(b, "File operation in progress…");
    if (!m.clip.isEmpty()) {
      m.option(
          b,
          ic_content_paste,
          (m.move ? "Move" : "Copy") + " " + m.clip.size() + " here",
          () -> {
            if (m.page == 1) m.paste();
            else m.go(1);
          });
      m.option(
          b,
          ic_close,
          "Clear clipboard",
          () -> {
            m.clip.clear();
            m.updateFooter(true);
          });
      for (File f : new ArrayList<>(m.clip))
        m.option(
            b,
            ic_close,
            "Remove " + f.getName(),
            () -> {
              m.clip.remove(f);
              m.updateFooter(true);
              tasks();
            });
    } else m.hint(b, "Copy or move files to add them here.");
    if (!tasks.isEmpty()) m.hint(b, "This session");
    for (String task : tasks) m.hint(b, task);
  }

  void log(String msg) {
    if (msg == null) return;
    tasks.add(
        0,
        java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(new Date())
            + "   "
            + msg);
    if (tasks.size() > 20) tasks.remove(20);
  }

  String viewKey(String key) {
    return pref("folderView", false) && m.page == 1 ? key + ":" + m.dir : key;
  }

  boolean denyAuto;

  boolean dual() {
    return m.page == 1
        && (split
            || (!denyAuto
                && pref("autoDual", true)
                && m.getResources().getConfiguration().screenWidthDp
                    > m.getResources().getConfiguration().screenHeightDp));
  }

  void dualToggle() {
    split = !dual();
    denyAuto = !split;
    m.prefs.edit().putBoolean("split", split).apply();
    m.go(1);
  }

  void activateOther() {
    File f = other;
    other = m.dir;
    secondActive = !secondActive;
    visit(f, true);
  }

  void bars() {
    HorizontalScrollView strip = m.put(m.frame, new HorizontalScrollView(m), MATCH, WRAP, 0);
    strip.setHorizontalScrollBarEnabled(false);
    LinearLayout bar = m.row();
    m.pad(bar, 12, 2);
    strip.addView(bar);
    for (int i = 0; i < m.tabs.size(); i++) {
      int n = i;
      File f = m.tabs.get(n);
      boolean active = i == m.tab;
      LinearLayout item = m.put(bar, m.row(), WRAP, 42, 0);
      m.gap(item, 12);
      m.put(
          item,
          m.icon(active ? ic_folder_open : ic_folder_fill, active ? m.onChip : m.sub),
          18,
          18,
          0);
      m.gap(item, 7);
      TextView v =
          m.put(item, m.one(m.title(f), 14, active ? m.onChip : m.sub, true), WRAP, WRAP, 0);
      v.setMaxWidth(m.dp(135));
      m.touch(
          item,
          active ? m.chip : m.panel,
          18,
          () -> {
            if (!active) switchTab(n);
          });
      item.setSelected(active);

      item.setOnLongClickListener(
          x -> {
            tabMenu(n);
            return true;
          });
      if (m.tabs.size() > 1 && pref("closeTab", true)) {
        ImageView close = m.button(item, ic_close, "Close " + m.title(f), () -> closeTab(n));
        close.getLayoutParams().width = m.dp(40);
        m.pad(close, 11, 11);
      } else m.gap(item, 15);
      if (active) strip.post(() -> strip.scrollTo(Math.max(0, item.getLeft() - m.dp(24)), 0));
      m.gap(bar, 5);
    }
    m.button(bar, ic_add, "New tab", () -> newTab(m.root));
  }

  void tabMenu(int n) {
    LinearLayout b = m.sheet(m.title(m.tabs.get(n)));
    m.option(b, ic_tab_duplicate, "Clone tab", () -> newTab(m.tabs.get(n)));
    m.option(
        b,
        ic_vertical_split,
        "Open in second panel",
        () -> {
          other = m.tabs.get(n);
          split = true;
          m.prefs.edit().putBoolean("split", true).apply();
          m.go(1);
        });
    if (n > 0)
      m.option(
          b,
          ic_arrow_back,
          "Move left",
          () -> {
            Collections.swap(m.tabs, n, n - 1);
            switchTab(n - 1);
          });
    if (n + 1 < m.tabs.size())
      m.option(
          b,
          ic_arrow_forward,
          "Move right",
          () -> {
            Collections.swap(m.tabs, n, n + 1);
            switchTab(n + 1);
          });
    if (m.tabs.size() > 1) {
      if (n > 0)
        m.option(
            b,
            ic_left_panel_open,
            "Close tabs to left",
            () -> {
              m.tabs.subList(0, n).clear();
              switchTab(0);
            });
      if (n < m.tabs.size() - 1)
        m.option(
            b,
            ic_right_panel_open,
            "Close tabs to right",
            () -> {
              m.tabs.subList(n + 1, m.tabs.size()).clear();
              switchTab(n);
            });
      m.option(b, ic_close, "Close tab", () -> closeTab(n));
      m.option(
          b,
          ic_tab,
          "Close other tabs",
          () -> {
            File f = m.tabs.get(n);
            m.tabs.clear();
            m.tabs.add(f);
            switchTab(0);
          });
    }
  }

  void path() {
    m.ask(
        "Go to folder",
        m.dir.getPath(),
        s -> {
          File f = s.startsWith("/") ? new File(s) : new File(m.dir, s);
          if (m.valid(f)) m.openDir(f);
          else m.toast("Choose a folder in " + m.title(m.root));
        });
  }

  void setupBody() {
    second = null;
    activeActions = otherActions = null;
    if (!dual()) {
      m.body = m.put(m.frame, m.col(), MATCH, 0, 1);
      m.pad(m.body, 12, 3);
      m.load();
      return;
    }
    if (other == null || !m.valid(other) || !other.isDirectory()) other = m.root;
    boolean landscape = m.getResources().getConfiguration().screenWidthDp >= 600;
    LinearLayout pair = m.put(m.frame, landscape ? m.row() : m.col(), MATCH, 0, 1);
    m.pad(pair, 9, 3);
    LinearLayout a = m.col(), b = m.col();
    m.put(pair, secondActive ? b : a, landscape ? 0 : MATCH, landscape ? MATCH : 0, 1);
    m.gap(pair, 6);
    m.put(pair, secondActive ? a : b, landscape ? 0 : MATCH, landscape ? MATCH : 0, 1);
    header(a, m.dir, true);
    header(b, other, false);
    m.body = m.put(a, m.col(), MATCH, 0, 1);
    LinearLayout right = m.put(b, m.col(), MATCH, 0, 1);
    drop(m.body, m.dir);
    drop(right, other);
    m.load();
    File dest = other;
    int ticket = m.epoch;
    boolean hidden = m.hidden;
    m.scan.submit(
        () -> {
          List<File> data = new ArrayList<>();
          String err = null;
          try {
            for (File f : Disk.list(dest))
              if (!f.getName().equalsIgnoreCase(Disk.BIN)
                  && (hidden || !f.isHidden())
                  && !Files.isSymbolicLink(f.toPath())) data.add(f);
            data.sort(
                Comparator.<File>comparingInt(f -> f.isDirectory() ? 0 : 1)
                    .thenComparing(File::getName, String.CASE_INSENSITIVE_ORDER));
          } catch (Exception e) {
            err = m.error(e);
          }
          String msg = err;
          m.ui.post(
              () -> {
                if (ticket != m.epoch || m.isDestroyed()) return;
                if (data.isEmpty()) {
                  m.hint(right, msg == null ? "Empty folder · Drop files here" : msg);
                  return;
                }
                second = m.put(right, new GridView(m), MATCH, 0, 1);
                second.setNumColumns(1);
                second.setVerticalSpacing(m.dp(2));
                second.setSelector(new ColorDrawable(0));
                second.setAdapter(
                    new BaseAdapter() {
                      public int getCount() {
                        return data.size();
                      }

                      public File getItem(int i) {
                        return data.get(i);
                      }

                      public long getItemId(int i) {
                        return i;
                      }

                      public View getView(int i, View old, ViewGroup parent) {
                        FileCell cell =
                            old instanceof FileCell ? (FileCell) old : new FileCell(m, false, true);
                        return cell.bind(data.get(i));
                      }
                    });
              });
        });
  }

  void header(LinearLayout box, File f, boolean active) {
    LinearLayout h = m.add(box, m.row());
    m.touch(h, active ? m.chip : m.raised, 16, active ? this::path : this::activateOther);
    m.button(
        h,
        ic_arrow_upward,
        "Up in " + m.title(f),
        () -> {
          if (f.equals(m.root)) return;
          if (active) m.openDir(f.getParentFile());
          else {
            other = f.getParentFile();
            m.refresh();
          }
        });
    m.put(h, m.one(m.title(f), 15, m.onChip, true), 0, 42, 1);
    LinearLayout actions = m.put(h, m.row(), WRAP, 48, 0);
    if (active) activeActions = actions;
    else otherActions = actions;
    m.gap(box, 4);
    drop(h, f);
  }

  void updateHeaders() {
    if (!dual() || activeActions == null) return;
    updateHeader(activeActions, m.dir, true);
    updateHeader(otherActions, other, false);
  }

  void updateHeader(LinearLayout h, File f, boolean active) {
    h.removeAllViews();
    if (!m.selected.isEmpty())
      m.button(
          h, ic_move_to_inbox, "Send here", () -> chooseTransfer(new ArrayList<>(m.selected), f));
    else if (!m.clip.isEmpty())
      m.button(h, ic_content_paste, "Paste in " + m.title(f), () -> m.pasteTo(f));
    else if (!active) m.button(h, ic_swap_horiz, "Activate panel", this::activateOther);
  }

  static final class Drag {
    final List<File> files;

    Drag(List<File> files) {
      this.files = files;
    }
  }

  void drag(View v, File f) {
    v.setOnLongClickListener(
        view -> {
          releaseGesture();
          List<File> files =
              m.selected.contains(f) ? new ArrayList<>(m.selected) : Collections.singletonList(f);
          return view.startDragAndDrop(
              ClipData.newPlainText("Lilac", files.size() + " items"),
              new View.DragShadowBuilder(view),
              new Drag(files),
              0);
        });
  }

  void drop(View v, File dest) {
    v.setOnDragListener(
        (view, e) -> {
          if (!(e.getLocalState() instanceof Drag)) return false;
          if (e.getAction() == DragEvent.ACTION_DRAG_ENTERED) view.setAlpha(.58f);
          if (e.getAction() == DragEvent.ACTION_DRAG_EXITED
              || e.getAction() == DragEvent.ACTION_DRAG_ENDED) view.setAlpha(1);
          if (e.getAction() == DragEvent.ACTION_DROP)
            chooseTransfer(((Drag) e.getLocalState()).files, dest);
          return true;
        });
  }

  void chooseTransfer(List<File> files, File dest) {
    if (!m.valid(dest) || !dest.isDirectory()) return;
    LinearLayout b = m.sheet("Transfer " + files.size() + " item" + (files.size() > 1 ? "s" : ""));
    m.hint(b, "Destination\n" + dest);
    m.option(
        b,
        ic_content_copy,
        "Copy here",
        () -> {
          m.clip.clear();
          m.clip.addAll(files);
          m.move = false;
          m.pasteTo(dest);
        });
    m.option(
        b,
        ic_drive_file_move,
        "Move here",
        () -> {
          m.clip.clear();
          m.clip.addAll(files);
          m.move = true;
          m.pasteTo(dest);
        });
  }
}
