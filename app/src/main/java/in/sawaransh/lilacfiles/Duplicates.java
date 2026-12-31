package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.DuplicateScan.*;
import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.Future;

final class Duplicates extends BaseAdapter {
  final Main m;
  final File scope;
  PhotoFolders picker;
  PhotoFolders.Scope folders;
  LinearLayout layout;
  TextView location;
  final Dialog dialog;
  final List<Object> rows = new ArrayList<>();
  final List<Group> visible = new ArrayList<>();
  final Set<Group> automatic = new HashSet<>();
  final Set<Group> manual = new HashSet<>();
  final String[] keepRules = {"Most pixels", "Newest", "Oldest", "Largest file"};
  int rule;
  final List<File> lastBatch = new ArrayList<>();
  int movedCount;
  long movedBytes;
  boolean choosingRule, exactPhotos, largestFirst;
  int photoFilter = 0; // 0 = All matches, 1 = Exact copies, 2 = Visual similar
  LinearLayout filterChipsRow;
  Background.Task scanTask;

  static void photos(Main m, File base) {
    Duplicates ui = new Duplicates(m, true, base);
    ui.photoFilter = 1;
    ui.open();
  }

  String photoTitle() {
    return "Similar & duplicate photos";
  }

  String[] rules() {
    return new String[] {"Most pixels", "Camera first", "Newest", "Oldest", "Largest file"};
  }

  void stopScan() {
    if (job != null) job.cancel(true);
    if (scanTask != null) {
      scanTask.cancelled = true;
      scanTask.finish(false);
      scanTask = null;
    }
  }

  void interruptScan() {
    if (!scanning) return;
    generation++;
    stopScan();
    finishScan("Scan stopped · Results so far");
  }

  final Set<Copy> chosen = new LinkedHashSet<>();
  final Map<Copy, Group> membership = new HashMap<>();
  final DateFormat date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
  PhotoPreview preview;
  FrameLayout overlay;
  TextView activity;
  ImageView scanButton;
  final List<Match> incoming = new ArrayList<>();
  boolean moving, scanning, scrolling, touching, dirty;
  int savedPosition, savedOffset;
  LinearLayout controls, footer;
  TextView title, summary;
  LinearLayout outcome;
  ListView list;
  EditText search;
  ProgressBar progress;
  DuplicateScan result;
  Future<?> job;
  boolean review, newest;
  final Runnable filter = () -> rebuild(true);

  final boolean similar;

  Duplicates(Main m) {
    this(m, false, m.page == 1 ? m.dir : m.root);
  }

  Duplicates(Main m, boolean similar, File base) {
    this.similar = similar;
    this.m = m;
    scope = base;
    dialog =
        new Dialog(m, android.R.style.Theme_Material_Light_NoActionBar) {
          @Override
          public boolean dispatchTouchEvent(MotionEvent e) {
            if (!similar) return super.dispatchTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) touching = true;
            boolean handled = super.dispatchTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_UP
                || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
              touching = false;
              m.ui.post(Duplicates.this::applyMatches);
            }
            return handled;
          }

          @Override
          public void onBackPressed() {
            back();
          }
        };
  }

  void back() {
    if (moving) return;
    if (picker != null) {
      if (!picker.dir.equals(picker.scope.base)) picker.load(picker.dir.getParentFile());
      else if (folders != null) hidePicker();
      else m.close();
      return;
    }
    if (review) {
      review = false;
      returnToList();
    } else m.close();
  }

  void open() {
    if (!m.all) {
      m.accessInfo();
      return;
    }
    m.close();
    m.dialog = dialog;
    m.comparing = this;
    layout = m.col();
    layout.setBackgroundColor(m.bg);
    overlay = new FrameLayout(m);
    overlay.setOnApplyWindowInsetsListener(
        (v, i) -> {
          Insets a =
              i.getInsets(
                  WindowInsets.Type.systemBars()
                      | WindowInsets.Type.displayCutout()
                      | WindowInsets.Type.ime());
          v.setPadding(a.left, a.top, a.right, a.bottom);
          return i;
        });
    LinearLayout header = m.add(layout, m.row());
    m.pad(header, 10, 5);
    m.tonalButton(header, ic_arrow_back, "Back", this::back, true);
    m.gap(header, 8);
    title =
        m.put(
            header, m.one(similar ? photoTitle() : "Duplicate files", 21, m.fg, true), 0, WRAP, 1);
    scanButton =
        m.button(
            header,
            ic_refresh,
            "Scan again",
            () -> {
              if (moving) return;
              if (similar && scanning) {
                interruptScan();
              } else if (chosen.isEmpty()) chooseScope();
              else m.toast("Clear the selection before scanning again");
            });
    if (similar)
      m.button(
          header,
          ic_sort,
          "Sort photo groups",
          () -> {
            if (review || moving || result == null) return;
            largestFirst = !largestFirst;
            rebuild(true);
            m.toast(largestFirst ? "Largest savings first" : "Scan order");
          });
    LinearLayout top = m.add(layout, m.col());
    m.pad(top, 16, 2);
    location =
        m.add(
            top,
            m.one(scope.equals(m.root) ? "Internal storage" : relative(scope), 13, m.sub, false));
    location.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    summary = m.add(top, m.label("", 16, m.accent, true));
    m.pad(summary, 0, 8);
    progress =
        m.put(
            top, new ProgressBar(m, null, android.R.attr.progressBarStyleHorizontal), MATCH, 5, 0);
    activity = m.add(top, m.one("", 13, m.sub, false));
    m.pad(activity, 0, 6);
    activity.setVisibility(similar ? View.VISIBLE : View.GONE);
    controls = m.add(top, m.col());
    if (similar) {
      filterChipsRow = m.add(controls, m.row());
      m.gap(controls, 8);
    }
    search = m.put(controls, new EditText(m), MATCH, 48, 0);
    search.setSingleLine();
    search.setHint("Search by name or folder");
    search.setTextColor(m.fg);
    search.setHintTextColor(m.sub);
    search.setTextSize(15);
    search.setBackground(m.shape(m.panel, 24));
    m.pad(search, 18, 0);
    search.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(Editable s) {
            m.ui.removeCallbacks(filter);
            m.ui.postDelayed(filter, 120);
          }
        });
    list = m.put(layout, new FastScroll.List(m), MATCH, 0, 1);
    outcome = m.put(layout, m.col(), MATCH, 0, 1);
    outcome.setGravity(Gravity.CENTER);
    outcome.setVisibility(View.GONE);
    list.setDivider(null);
    list.setAdapter(this);
    if (similar) {
      list.setOnScrollListener(
          new AbsListView.OnScrollListener() {
            public void onScroll(AbsListView v, int first, int count, int total) {}

            public void onScrollStateChanged(AbsListView v, int state) {
              scrolling = state != SCROLL_STATE_IDLE;
              if (!scrolling) applyMatches();
            }
          });
    }
    list.setPadding(m.dp(14), 0, m.dp(14), m.dp(12));
    list.setClipToPadding(false);
    footer = m.add(layout, m.col());
    footer.setBackgroundColor(m.panel);
    m.pad(footer, 14, 10);
    overlay.addView(layout, new FrameLayout.LayoutParams(MATCH, MATCH));
    Window w = dialog.getWindow();
    // The inset padding and predictive back gesture expose the window behind both panels.
    w.setBackgroundDrawable(new ColorDrawable(m.bg));
    w.setDecorFitsSystemWindows(false);
    dialog.setContentView(overlay);
    w.setLayout(MATCH, MATCH);
    w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    dialog.setOnDismissListener(
        x -> {
          if (picker != null) picker.cancel();
          stopScan();
          m.ui.removeCallbacks(filter);
          if (preview != null) preview.dialog.dismiss();
          if (m.comparing == this) m.comparing = null;
          if (m.dialog == dialog) m.dialog = null;
        });
    dialog.show();
    m.systemBars(w);
    if (android.os.Build.VERSION.SDK_INT >= 34)
      Motion.predictive(dialog.getOnBackInvokedDispatcher(), () -> overlay, this::back);
    else if (android.os.Build.VERSION.SDK_INT >= 33)
      dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::back);
    chooseScope();
  }

  void chooseScope() {
    File driveRoot = m.volumes.rootFor(scope);
    if (driveRoot == null) driveRoot = m.root;
    PhotoFolders.Scope initialScope =
        folders != null
            ? new PhotoFolders.Scope(folders)
            : new PhotoFolders.Scope(driveRoot, scope);
    picker =
        new PhotoFolders(
            m,
            initialScope,
            this::back,
            () -> {
              if (!m.valid(picker.scope.base) || !picker.scope.base.isDirectory()) {
                m.toast("Folder unavailable");
                return;
              }
              title.setText(similar ? photoTitle() : "Duplicate files");
              folders = picker.scope;
              location.setText(folders.description(m));
              hidePicker();
              start();
            },
            similar);
    layout.setVisibility(View.GONE);
    overlay.addView(picker.panel, new FrameLayout.LayoutParams(MATCH, MATCH));
    Motion.enter(picker.panel, 0, m.dp(12));
  }

  void hidePicker() {
    picker.cancel();
    overlay.removeView(picker.panel);
    picker = null;
    layout.setVisibility(View.VISIBLE);
    Motion.fade(layout);
  }

  String relative(File file) {
    return m.volumes.relative(file);
  }

  int generation;

  void start() {
    int id = ++generation;
    stopScan();
    review = false;
    scanning = true;
    outcome.setVisibility(View.GONE);
    list.setVisibility(View.VISIBLE);
    incoming.clear();
    dirty = false;
    lastBatch.clear();
    movedCount = 0;
    movedBytes = 0;
    manual.clear();
    automatic.clear();
    chosen.clear();
    if (similar) {
      activity.setText("Comparing photos on this device…");
      scanButton.setImageResource(ic_close);
      scanButton.setContentDescription("Stop scan and keep results");
      scanButton.setTooltipText(scanButton.getContentDescription());
    }
    result = null;
    membership.clear();
    rows.clear();
    notifyDataSetChanged();
    controls.setVisibility(View.GONE);
    progress.setVisibility(View.VISIBLE);
    progress.setIndeterminate(true);
    summary.setText(
        similar
            ? (exactPhotos ? "Finding identical photos…" : "Looking for similar photos…")
            : "Looking for matching files…");
    footer.removeAllViews();
    m.hint(
        footer,
        exactPhotos
            ? "Only identical files are grouped. No photos move until you review and confirm."
            : similar
                ? "Comparing composition and colors on this device. Choose what to keep, then"
                    + " review the rest."
                : "Comparing file contents in this folder and its subfolders. Empty files and the"
                    + " Bin are skipped.");
    m.add(footer, m.pill(ic_close, "Cancel scan", m.raised, m.fg, m::close));
    boolean hidden = m.hidden;
    final boolean exact = exactPhotos;
    final PhotoFolders.Scope selectedFolders = folders;
    final Background.Task task =
        scanTask = similar ? new Background.Task(m, photoTitle(), true) : null;
    if (task != null) task.cancelScan = this::interruptScan;
    job =
        m.images.submit(
            () -> {
              DuplicateScan scan = new DuplicateScan();
              scan.similar = similar;
              scan.folders = selectedFolders;
              scan.exactPhotos = exact;
              if (similar)
                scan.publish =
                    batch ->
                        m.ui.post(
                            () -> {
                              if (id != generation || dialog != m.dialog) return;
                              incoming.addAll(batch);
                              applyMatches();
                            });
              try {
                if (task != null) {
                  Disk.monitor.set(task);
                  task.step(0);
                }
                scan.scan(
                    selectedFolders != null ? selectedFolders.base : scope,
                    hidden,
                    msg -> {
                      if (task != null) task.update(msg);
                      m.ui.post(
                          () -> {
                            if (id == generation && dialog == m.dialog)
                              (similar ? activity : summary).setText(msg);
                          });
                    });
                m.ui.post(
                    () -> {
                      if (id != generation || m.dialog != dialog) return;
                      if (similar) {
                        if (result == null) result = new DuplicateScan();
                        result.count = scan.count;
                        result.skipped = scan.skipped;
                        task.finish(true);
                        scanTask = null;
                        finishScan("Scan complete · " + scan.count + " photos checked");
                        return;
                      }
                      scanning = false;
                      progress.setVisibility(View.GONE);
                      result = scan;
                      for (Group g : scan.groups) for (Copy c : g.files) membership.put(c, g);
                      rebuild(true);
                    });
              } catch (Exception | OutOfMemoryError e) {
                m.ui.post(
                    () -> {
                      if (id != generation || dialog != m.dialog) return;
                      progress.setVisibility(View.GONE);
                      if (similar) {
                        task.finish(false);
                        scanTask = null;
                        finishScan("Scan interrupted · Partial results");
                        return;
                      }
                      summary.setText("Scan stopped. Try a smaller folder.");
                      footer.removeAllViews();
                      m.add(
                          footer,
                          m.pill(ic_refresh, "Try again", m.chip, m.onChip, this::chooseScope));
                    });
              } finally {
                Disk.monitor.remove();
              }
            });
  }

  void finishScan(String text) {
    scanning = false;
    activity.setText(text);
    progress.setVisibility(View.GONE);
    scanButton.setImageResource(ic_refresh);
    scanButton.setContentDescription("Scan again");
    scanButton.setTooltipText(scanButton.getContentDescription());
    dirty = true;
    applyMatches();
  }

  void applyMatches() {
    if (dialog != m.dialog
        || choosingRule
        || preview != null
        || review
        || moving
        || scrolling
        || touching
        || (!dirty && incoming.isEmpty())) return;
    boolean first = result == null;
    if (first) result = new DuplicateScan();
    for (Match match : incoming) {
      result.append(match);
      Group group = result.clusters.get(match.anchor);
      membership.put(match.anchor, group);
      membership.put(match.next, group);
    }
    incoming.clear();
    dirty = false;
    int pos = list.getFirstVisiblePosition();
    Object anchor = pos >= 0 && pos < rows.size() ? rows.get(pos) : null;
    int top = list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop();
    rebuild(false);
    if (anchor != null && rows.indexOf(anchor) != pos)
      list.setSelectionFromTop(Math.max(0, rows.indexOf(anchor)), top);
    if (first) Motion.fade(list);
  }

  void returnToList() {
    if (similar) {
      dirty = true;
      scrolling = touching = false;
      applyMatches();
    } else rebuild(false);
    list.setSelectionFromTop(Math.min(savedPosition, Math.max(0, rows.size() - 1)), savedOffset);
  }

  void moved(Set<File> removed, Set<File> moved, List<File> recoverable) {
    if (!recoverable.isEmpty()) {
      lastBatch.clear();
      lastBatch.addAll(recoverable);
    }
    for (Copy c : chosen)
      if (moved.contains(c.file)) {
        movedCount++;
        movedBytes += c.size;
      }
    moving = false;
    review = false;
    manual.clear();
    automatic.clear();
    for (Group g : result.groups) g.files.removeIf(c -> removed.contains(c.file));
    result.groups.removeIf(g -> g.files.size() < 2);
    chosen.clear();
    membership.keySet().removeIf(c -> removed.contains(c.file));
    returnToList();
  }

  void rebuild(boolean reset) {
    if (result == null || dialog != m.dialog) return;
    title.setText(review ? "Review copies" : similar ? photoTitle() : "Duplicate files");
    controls.setVisibility(review || result.groups.isEmpty() ? View.GONE : View.VISIBLE);
    protectedPaths = m.stars();
    String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
    rows.clear();
    visible.clear();
    long total = 0;
    List<Group> ordered = result.groups;
    if (largestFirst) {
      ordered = new ArrayList<>(result.groups);
      Map<Group, Long> savings = new HashMap<>();
      for (Group group : ordered) savings.put(group, potential(group));
      ordered.sort(Comparator.<Group>comparingLong(savings::get).reversed());
    }
    if (similar && filterChipsRow != null) {
      int exactGroups = 0, visualGroups = 0;
      for (Group g : result.groups) {
        if (g.exactExtraCount() > 0) exactGroups++;
        if (g.visualExtraCount() > 0) visualGroups++;
      }
      filterChipsRow.removeAllViews();
      String[] chipLabels = {
        "All (" + result.groups.size() + ")",
        "Exact copies (" + exactGroups + ")",
        "Similar (" + visualGroups + ")"
      };
      for (int c = 0; c < chipLabels.length; c++) {
        final int mode = c;
        boolean on = photoFilter == mode;
        if (c > 0) m.gap(filterChipsRow, 6);
        LinearLayout chip =
            m.pill(
                0,
                chipLabels[c],
                on ? m.accent : m.panel,
                on ? m.onAccent : m.fg,
                () -> {
                  photoFilter = mode;
                  rebuild(true);
                });
        m.put(filterChipsRow, chip, 0, WRAP, 1);
      }
    }
    for (Group group : ordered) {
      if (similar && !review) {
        if (photoFilter == 1 && group.exactExtraCount() == 0) continue;
        if (photoFilter == 2 && group.visualExtraCount() == 0) continue;
      }
      boolean match = !review && query.isEmpty();
      if (!match)
        for (Copy c : group.files)
          if (review
              ? chosen.contains(c)
              : relative(c.file).toLowerCase(Locale.ROOT).contains(query)) {
            match = true;
            break;
          }
      if (!match) continue;
      visible.add(group);
      rows.add(group);
      if (similar) {
        Copy best = preferred(group);
        if (review) {
          for (Copy c : group.files) if (!chosen.contains(c)) rows.add(c);
          for (Copy c : group.files) if (chosen.contains(c)) rows.add(c);
        } else {
          rows.add(best);
          for (Copy c : group.files) if (c != best) rows.add(c);
        }
      } else rows.addAll(group.files);
      if (similar) total += potential(group);
      else total += group.savings();
    }
    String detail =
        visible.isEmpty()
            ? (result.groups.isEmpty()
                ? (similar && !exactPhotos ? "No similar photos · " : "No duplicates · ")
                    + result.count
                    + " files checked"
                : "No matching groups")
            : visible.size()
                + (visible.size() == 1 ? " group" : " groups")
                + (similar
                    ? " · " + m.size(total) + " possible savings"
                    : " · " + m.size(total) + " in extra copies");
    summary.setText(
        (review ? "Check the marked copies before moving them." : detail)
            + (result.skipped > 0 ? " · " + result.skipped + " skipped" : ""));
    notifyDataSetChanged();
    if (reset) list.setSelection(0);
    actions();
  }

  void selectExtras(Group g) {
    Copy keep = g.files.get(newest ? g.files.size() - 1 : 0);
    automatic.add(g);
    markOthers(g, keep, m.stars());
  }

  long potential(Group g) {
    Copy keep = preferred(g);
    long total = 0;
    for (Copy c : g.files)
      if (c != keep && !protectedPaths.contains(c.file.getPath())) total += c.size;
    return total;
  }

  Set<String> protectedPaths = Collections.emptySet();

  Copy preferred(Group g) {
    if (similar) {
      for (Copy c : g.files) if (protectedPaths.contains(c.file.getPath())) return c;
    }
    if (similar && rule == 1) {
      return Collections.max(
          g.files,
          Comparator.<Copy>comparingInt(
                  c -> c.file.getPath().toLowerCase(Locale.ROOT).contains("/dcim/camera/") ? 1 : 0)
              .thenComparingLong(c -> c.pixels)
              .thenComparingLong(c -> -c.time)
              .thenComparing(c -> c.file.getPath()));
    }
    Comparator<Copy> byTime = Comparator.comparingLong(c -> c.time);
    Comparator<Copy> rank;
    switch (rule) {
      case 2:
        rank = byTime;
        break;
      case 3:
        rank = byTime.reversed();
        break;
      case 4:
        rank = Comparator.comparingLong(c -> c.size);
        break;
      default:
        rank = Comparator.comparingLong(c -> c.pixels);
    }
    return Collections.max(
        g.files,
        rank.thenComparingLong(c -> c.pixels).thenComparingLong(c -> c.size).thenComparing(byTime));
  }

  void markOthers(Group group, Copy keep, Set<String> stars) {
    for (Copy c : group.files) {
      if (c == keep || stars.contains(c.file.getPath())) chosen.remove(c);
      else chosen.add(c);
    }
  }

  void keepPhoto(Copy keep) {
    Group group = membership.get(keep);
    if (group == null || review || moving) return;
    manual.add(group);
    markOthers(group, keep, m.stars());
    refreshMarks();
  }

  void refreshMarks() {
    notifyDataSetChanged();
    actions();
  }

  void selectPhotos() {
    if (review || moving) return;
    if (m.ui.hasCallbacks(filter)) {
      m.ui.removeCallbacks(filter);
      rebuild(false);
    }
    Set<String> stars = m.stars();
    for (Group group : visible)
      if (!manual.contains(group)) {
        markOthers(group, preferred(group), stars);
        automatic.add(group);
      }
    refreshMarks();
    if (chosen.isEmpty()) m.toast("No extras to mark in these groups");
  }

  void selectExactPhotosOnly() {
    if (review || moving) return;
    if (m.ui.hasCallbacks(filter)) {
      m.ui.removeCallbacks(filter);
      rebuild(false);
    }
    Set<String> stars = m.stars();
    int marked = 0;
    for (Group group : visible) {
      if (manual.contains(group)) continue;
      Copy keep = preferred(group);
      Set<String> keptHashes = new HashSet<>();
      if (keep.hash != null) keptHashes.add(keep.hash);
      for (Copy c : group.files) {
        if (c == keep || stars.contains(c.file.getPath())) {
          chosen.remove(c);
          if (c.hash != null) keptHashes.add(c.hash);
        } else if (c.hash != null && !keptHashes.add(c.hash)) {
          chosen.add(c);
          marked++;
        } else {
          chosen.remove(c);
        }
      }
    }
    refreshMarks();
    if (marked == 0) m.toast("No exact duplicate copies in these groups");
    else m.toast("Marked " + marked + (marked == 1 ? " exact copy" : " exact copies"));
  }

  void photoTools() {
    boolean anyExact = false;
    for (Group g : visible) {
      if (g.exactExtraCount() > 0) {
        anyExact = true;
        break;
      }
    }
    LinearLayout row = m.add(footer, m.row());
    TextView ruleButton =
        m.put(row, m.one("Keep · " + rules()[rule] + " ▾", 13, m.onChip, true), 0, 46, 1.15f);
    ruleButton.setGravity(Gravity.CENTER);
    m.touch(
        ruleButton,
        m.chip,
        23,
        () -> {
          PopupMenu menu = new PopupMenu(m, ruleButton);
          for (int i = 0; i < rules().length; i++)
            menu.getMenu().add(0, i, i, "Keep · " + rules()[i]);
          menu.setOnMenuItemClickListener(
              item -> {
                rule = item.getItemId();
                for (Group group : visible)
                  if (automatic.contains(group) && !manual.contains(group))
                    markOthers(group, preferred(group), protectedPaths);
                rebuild(false);
                return true;
              });
          choosingRule = true;
          menu.setOnDismissListener(
              popup -> {
                choosingRule = false;
                applyMatches();
              });
          menu.show();
        });
    if (anyExact) {
      m.gap(row, 6);
      m.put(
          row,
          m.pill(0, "Mark exact", m.raised, m.accent, this::selectExactPhotosOnly),
          0,
          WRAP,
          0.95f);
    }
    m.gap(row, 6);
    m.put(row, m.pill(0, "Mark extras", m.raised, m.fg, this::selectPhotos), 0, WRAP, 0.95f);
  }

  void outcome(boolean show) {
    outcome.setVisibility(show ? View.VISIBLE : View.GONE);
    list.setVisibility(show ? View.GONE : View.VISIBLE);
    if (!show) return;
    outcome.removeAllViews();
    ImageView mark = m.put(outcome, m.icon(ic_check_circle_fill, m.accent), 54, 54, 0);
    mark.setBackground(m.shape(m.chip, 27));
    m.pad(mark, 12, 12);
    m.gap(outcome, 14);
    String heading = movedCount > 0 ? "Review complete" : "No matches found";
    m.put(outcome, m.label(heading, 20, m.fg, true), WRAP, WRAP, 0);
    m.gap(outcome, 6);
    String info =
        movedCount > 0
            ? "Your kept photos stayed in place."
            : "Try another folder or comparison mode.";
    if (result.skipped > 0)
      info += "\nSkipped " + result.skipped + " unavailable items or folders.";
    TextView note = m.put(outcome, m.label(info, 14, m.sub, false), WRAP, WRAP, 0);
    note.setGravity(Gravity.CENTER);
    if (movedCount == 0) {
      m.gap(outcome, 12);
      m.put(
          outcome,
          m.pill(ic_folder_open, "Choose folders", m.raised, m.fg, this::chooseScope),
          WRAP,
          WRAP,
          0);
    }
  }

  void actions() {
    outcome(
        similar
            && !scanning
            && result != null
            && result.groups.isEmpty()
            && m.getResources().getConfiguration().screenHeightDp > 590);
    footer.removeAllViews();
    if (moving) {
      m.hint(footer, "Checking the marked photos before moving them…");
      return;
    }
    if (!lastBatch.isEmpty() && !review && chosen.isEmpty()) {
      m.add(
          footer,
          m.pill(
              ic_undo,
              "Undo last batch · " + lastBatch.size(),
              m.chip,
              m.onChip,
              () -> {
                if (m.busy || moving) return;
                m.close();
                m.restore(new ArrayList<>(lastBatch));
              }));
      m.gap(footer, 5);
    }
    if (similar && result.groups.isEmpty() && scanning) {
      summary.setText("Looking for more matches…");
      m.hint(footer, "New matches will appear here.");
      return;
    }
    if (result.groups.isEmpty()) {
      if (similar && movedCount > 0) {
        summary.setText(movedCount + " moved to Bin · " + m.size(movedBytes));
        m.hint(
            footer,
            "You can restore copies from the Bin. Storage is reclaimed when they are permanently"
                + " removed.");
        m.add(
            footer,
            m.pill(
                ic_delete,
                "View Bin",
                m.raised,
                m.fg,
                () -> {
                  m.close();
                  m.go(3);
                }));
        m.gap(footer, 6);
      }
      m.add(footer, m.pill(ic_check, "Done", m.chip, m.onChip, m::close));
      return;
    }
    if (!review && similar && !visible.isEmpty()) photoTools();
    if (!review && !similar) {
      LinearLayout row = m.add(footer, m.row());
      m.put(
          row,
          m.pill(
              ic_sort,
              newest ? "Keep newest" : "Keep oldest",
              m.raised,
              m.fg,
              () -> {
                newest = !newest;
                for (Group g : visible) if (automatic.contains(g)) selectExtras(g);
                notifyDataSetChanged();
                actions();
              }),
          0,
          WRAP,
          1);
      m.gap(row, 8);
      m.put(
          row,
          m.pill(
              0,
              "Select extras",
              m.chip,
              m.onChip,
              () -> {
                for (Group g : visible) selectExtras(g);
                notifyDataSetChanged();
                actions();
              }),
          0,
          WRAP,
          1);
    }
    if (chosen.isEmpty()) {
      if (similar && !manual.isEmpty()) {
        m.add(
            footer,
            m.pill(
                ic_undo,
                "Reset manual choices",
                m.panel,
                m.onChip,
                () -> {
                  manual.clear();
                  actions();
                }));
        return;
      }
      m.hint(
          footer,
          exactPhotos
              ? "Mark extras keeps one original per group and protects starred files. Hold any copy"
                  + " to keep it instead."
              : similar
                  ? "Mark extras in matching groups. Stars and manual choices stay safe. Hold a"
                      + " photo to keep it and mark the rest."
                  : "Tap copies to mark them or select extras in the groups shown. One copy always"
                      + " stays.");
      return;
    }
    long bytes = 0;
    for (Copy c : chosen) bytes += c.size;
    if (review)
      m.hint(
          footer,
          exactPhotos
              ? "Check each original. Tap a marked copy to spare it. You can restore files from the"
                  + " Bin."
              : similar
                  ? "Tap a marked photo to spare it. Only marked photos move to the Bin."
                  : "Only marked files move to the Bin. Space is freed when you empty it.");
    else m.gap(footer, 8);
    LinearLayout bar = m.add(footer, m.row());
    if (!review)
      m.button(
          bar,
          ic_close,
          "Clear selection",
          () -> {
            manual.clear();
            automatic.clear();
            chosen.clear();
            notifyDataSetChanged();
            actions();
          });
    String text =
        (review ? "Move to bin" : "Review") + " · " + chosen.size() + " · " + m.size(bytes);
    m.put(
        bar,
        m.pill(
            0,
            text,
            m.accent,
            m.onAccent,
            () -> {
              if (!review) {
                savedPosition = list.getFirstVisiblePosition();
                savedOffset = list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop();
                review = true;
                search.clearFocus();
                m.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(search.getWindowToken(), 0);
                rebuild(true);
              } else move();
            }),
        0,
        WRAP,
        1);
  }

  void move() {
    if (m.busy) {
      m.toast("Another operation is running");
      return;
    }
    Map<File, Guard> guards = new LinkedHashMap<>();
    for (Group g : result.groups) {
      Copy keep = null;
      for (Copy c : g.files)
        if (!chosen.contains(c)) {
          keep = c;
          break;
        }
      if (keep == null) return;
      for (Copy c : g.files) {
        if (chosen.contains(c)) {
          boolean exactSame =
              keep.hash != null && keep.hash.equals(c.hash);
          guards.put(c.file, new Guard(keep, c, similar && !exactSame));
        }
      }
    }
    if (guards.isEmpty()) return;
    if (similar) {
      moving = true;
      actions();
    } else m.close();
    m.startDeletion(new ArrayList<>(guards.keySet()), false, false, guards);
  }

  public int getCount() {
    return rows.size();
  }

  public Object getItem(int i) {
    return rows.get(i);
  }

  public long getItemId(int i) {
    return i;
  }

  public int getViewTypeCount() {
    return 2;
  }

  public int getItemViewType(int i) {
    return rows.get(i) instanceof Group ? 0 : 1;
  }

  public View getView(int i, View old, ViewGroup parent) {
    if (rows.get(i) instanceof Group) {
      Group g = (Group) rows.get(i);
      LinearLayout row = m.row();
      m.pad(row, 6, 10);
      String groupTitle;
      if (similar) {
        int ex = g.exactExtraCount();
        int vis = g.visualExtraCount();
        if (ex > 0 && vis == 0) {
          groupTitle = g.files.size() + " identical copies · " + m.size(potential(g));
        } else if (ex > 0) {
          groupTitle =
              g.files.size()
                  + " photos ("
                  + ex
                  + " exact, "
                  + vis
                  + " similar) · "
                  + m.size(potential(g));
        } else {
          groupTitle =
              g.files.size()
                  + " similar · "
                  + g.bestVisualSimilarity()
                  + "% match · "
                  + m.size(potential(g));
        }
      } else {
        groupTitle = g.files.size() + " copies · " + m.size(g.files.get(0).size) + " each";
      }
      m.put(row, m.one(groupTitle, 14, m.sub, true), 0, WRAP, 1);
      if (!review && similar) {
        boolean hasMarks = !Collections.disjoint(chosen, g.files);
        m.put(
            row,
            m.pill(
                0,
                hasMarks ? "Clear group" : "Mark group",
                m.chip,
                m.onChip,
                () -> {
                  if (moving) return;
                  manual.add(g);
                  if (hasMarks) for (Copy c : g.files) chosen.remove(c);
                  else markOthers(g, preferred(g), m.stars());
                  refreshMarks();
                }),
            WRAP,
            WRAP,
            0);
      }
      if (!review && !similar)
        m.button(
            row,
            ic_select_all,
            "Select extras in group",
            () -> {
              selectExtras(g);
              notifyDataSetChanged();
              actions();
            });
      return row;
    }
    Copy c = (Copy) rows.get(i);
    Group g = membership.get(c);
    boolean selected = chosen.contains(c);
    LinearLayout row = m.row();
    m.pad(row, similar ? 7 : 12, similar ? 7 : 12);
    int kind = Disk.fileKind(c.file);
    boolean preview = kind <= 2;
    ImageView image =
        m.put(
            row,
            m.icon(FileIcons.symbol(c.file, m.symbols[kind]), m.accent),
            exactPhotos ? 88 : similar ? 108 : preview ? 64 : 48,
            exactPhotos ? 66 : similar ? 81 : 48,
            0);
    image.setBackground(m.shape(m.raised, 14));
    m.pad(image, exactPhotos ? 5 : 10, exactPhotos ? 5 : 10);
    if (preview) m.thumb(image, c.file, kind, c.time, c.size);
    if (kind == 5) FileIcons.apk(m, image, c.file, c.time, c.size);
    if (similar) {
      image.setContentDescription("Preview " + c.file.getName());
      image.setOnClickListener(v -> preview(c));
      if (!review)
        image.setOnLongClickListener(
            v -> {
              keepPhoto(c);
              return true;
            });
    }
    m.gap(row, 12);
    LinearLayout info = m.put(row, m.col(), 0, WRAP, 1);
    TextView name = m.add(info, m.label(c.file.getName(), 15, m.fg, true));
    Copy bestKeep = similar && g != null ? preferred(g) : null;
    boolean isExactDup = similar && g != null && g.isExactDuplicateOfOther(c, bestKeep);
    String relationTag = "";
    if (similar && c != bestKeep) {
      relationTag =
          isExactDup
              ? "  ·  Exact copy"
              : "  ·  " + Math.min(99, c.similarity) + "% similar";
    } else if (similar && c == bestKeep && !selected) {
      relationTag = "  ·  Suggested keep";
    }
    if (similar) {
      name.setMaxLines(2);
      name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
      m.gap(info, 4);
      m.add(
          info,
          m.one(
              m.size(c.size)
                  + (c.pixels > 0
                      ? " · " + String.format(Locale.getDefault(), "%.1f MP", c.pixels / 1000000d)
                      : "")
                  + relationTag,
              13,
              isExactDup || c == bestKeep ? m.accent : m.fg,
              true));
    }
    TextView folder = m.add(info, m.label(relative(c.file.getParentFile()), 13, m.sub, false));
    if (similar) {
      folder.setMaxLines(2);
      folder.setEllipsize(TextUtils.TruncateAt.MIDDLE);
      m.gap(info, 5);
    }
    m.add(
        info,
        m.label(
            (selected
                    ? "Move to bin"
                    : protectedPaths.contains(c.file.getPath())
                        ? "Starred · Keep"
                        : exactPhotos && !review && chosen.isEmpty()
                            ? (preferred(g) == c ? "Suggested keep" : "Extra copy")
                            : "Keep")
                + " · "
                + date.format(new Date(c.time)),
            12,
            selected ? m.onChip : m.sub,
            false));
    m.put(
        row,
        m.icon(
            selected ? ic_check_circle_fill : ic_radio_button_unchecked,
            selected ? m.accent : m.sub),
        26,
        26,
        0);
    int fill = selected ? m.chip : m.panel;
    if (review && selected)
      m.touch(
          row,
          fill,
          20,
          () -> {
            if (moving) return;
            manual.add(g);
            chosen.remove(c);
            if (chosen.isEmpty()) back();
            else rebuild(false);
          });
    else if (review) row.setBackground(m.shape(fill, 20));
    else {
      m.touch(row, fill, 20, () -> toggle(c));
      if (similar)
        row.setOnLongClickListener(
            v -> {
              keepPhoto(c);
              return true;
            });
    }
    if (!review) Motion.press(row, .978f);
    row.setStateDescription(selected ? "Marked for Bin" : "Keep");
    row.setSelected(selected);
    LinearLayout wrap = m.col();
    m.add(wrap, row);
    m.gap(wrap, 4);
    return wrap;
  }

  void toggle(Copy c) {
    if (review || moving) return;
    Group g = membership.get(c);
    if (g == null) return;
    if (!chosen.remove(c)) {
      if (m.stars().contains(c.file.getPath())) {
        m.toast("Starred files are protected");
        return;
      }
      int free = 0;
      for (Copy other : g.files) if (!chosen.contains(other) && ++free == 2) break;
      if (free < 2) {
        m.toast("Unmark another copy first to keep it.");
        return;
      }
      chosen.add(c);
    }
    list.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    if (similar) manual.add(g);
    automatic.remove(g);
    notifyDataSetChanged();
    actions();
  }

  void preview(Copy copy) {
    if (moving || preview != null) return;
    preview = new PhotoPreview(m, this);
    preview.copies.addAll(membership.get(copy).files);
    preview.show(preview.copies.indexOf(copy), 0);
  }
}
