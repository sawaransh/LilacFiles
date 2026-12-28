package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;

/**
 * Relaxed, self-explanatory Folder Comparison workspace with responsive 2-pane landscape layout,
 * smooth transitions, rotation persistence, and seamless return from opened files.
 */
final class FolderCompare extends BaseAdapter {
  static final int MAX_FILES = 10000;

  static final class Result {
    final List<String> onlyLeft = new ArrayList<>();
    final List<String> onlyRight = new ArrayList<>();
    final List<String> different = new ArrayList<>();
    final List<String> identical = new ArrayList<>();
  }

  static final class Row {
    final String rel;
    final int kind; // 1 = onlyLeft, 2 = onlyRight, 3 = different, 4 = identical

    Row(String rel, int kind) {
      this.rel = rel;
      this.kind = kind;
    }
  }

  static Result compare(File left, File right) throws Exception {
    Result r = new Result();
    Map<String, File> leftMap = new TreeMap<>();
    Map<String, File> rightMap = new TreeMap<>();
    index(left, left, leftMap);
    index(right, right, rightMap);

    Set<String> all = new TreeSet<>(leftMap.keySet());
    all.addAll(rightMap.keySet());
    for (String rel : all) {
      if (Thread.currentThread().isInterrupted()) break;
      File a = leftMap.get(rel);
      File b = rightMap.get(rel);
      if (a != null && b == null) r.onlyLeft.add(rel);
      else if (a == null && b != null) r.onlyRight.add(rel);
      else if (a.length() != b.length()) r.different.add(rel);
      else if (Arrays.equals(sha256(a), sha256(b))) r.identical.add(rel);
      else r.different.add(rel);
    }
    return r;
  }

  static List<String> diffLines(File a, File b) throws IOException {
    List<String> la = Files.readAllLines(a.toPath(), StandardCharsets.UTF_8);
    List<String> lb = Files.readAllLines(b.toPath(), StandardCharsets.UTF_8);
    List<String> out = new ArrayList<>();
    int max = Math.max(la.size(), lb.size());
    int shown = 0;
    for (int i = 0; i < max && shown < 200; i++) {
      String sa = i < la.size() ? la.get(i) : null;
      String sb = i < lb.size() ? lb.get(i) : null;
      if (Objects.equals(sa, sb)) continue;
      if (sa != null) {
        out.add("- " + (i + 1) + ": " + sa);
        shown++;
      }
      if (sb != null && shown < 200) {
        out.add("+ " + (i + 1) + ": " + sb);
        shown++;
      }
    }
    return out;
  }

  private static void index(File root, File dir, Map<String, File> out) {
    if (out.size() >= MAX_FILES || Thread.currentThread().isInterrupted()) return;
    File[] list = dir.listFiles();
    if (list == null) return;
    String base = root.getPath();
    for (File f : list) {
      if (out.size() >= MAX_FILES || Thread.currentThread().isInterrupted()) return;
      if (f.getName().equalsIgnoreCase(Disk.BIN) || Files.isSymbolicLink(f.toPath())) continue;
      if (f.isDirectory()) {
        index(root, f, out);
      } else if (f.isFile()) {
        String rel = f.getPath().substring(base.length());
        if (rel.startsWith("/")) rel = rel.substring(1);
        out.put(rel, f);
      }
    }
  }

  private static byte[] sha256(File f) throws Exception {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    byte[] buf = new byte[65536];
    try (InputStream in = new FileInputStream(f)) {
      int n;
      while ((n = in.read(buf)) != -1) {
        Disk.checkpoint(n);
        md.update(buf, 0, n);
      }
    }
    return md.digest();
  }

  private static void copyRelative(File srcRoot, File dstRoot, List<String> relPaths, MediaUpdates media)
      throws IOException {
    byte[] buf = new byte[65536];
    for (String rel : relPaths) {
      File src = new File(srcRoot, rel);
      File dst = new File(dstRoot, rel);
      File parent = dst.getParentFile();
      if (parent != null && !parent.exists()) Disk.check(parent.mkdirs(), "Cannot create folder");
      try (InputStream in = new FileInputStream(src);
          OutputStream out = new FileOutputStream(dst)) {
        int n;
        while ((n = in.read(buf)) != -1) {
          Disk.checkpoint(n);
          out.write(buf, 0, n);
        }
      }
      media.add(null, dst);
    }
  }

  final Main m;
  File left, right;
  Result result;
  WorkspaceScreen screen;
  LinearLayout mainPage, diffPage, filterHolder, suggestionsHolder, syncActionsBox, statusRow;
  TextView summaryView;
  FastScroll.List listView;
  final List<Row> visible = new ArrayList<>();
  int filter = 0; // 0 = All diffs, 1 = Only left, 2 = Only right, 3 = Modified, 4 = Identical
  boolean showingDiff = false;
  String currentDiffRel;
  int savedPos, savedTop;
  int scanId;
  int pickingSide = 0; // 0 = none, 1 = Folder 1, 2 = Folder 2
  boolean suspendedForViewer = false;

  FolderCompare(Main m, File left, File right) {
    this.m = m;
    this.left = left;
    this.right = right;
  }

  static void open(Main m, File initialLeft) {
    if (!m.all) {
      m.accessInfo();
      return;
    }
    File l =
        initialLeft != null
                && initialLeft.isDirectory()
                && (!m.volumes.atRoot(initialLeft) || m.page == 1)
            ? initialLeft
            : m.valid(m.dir) && m.dir.isDirectory() && !m.volumes.atRoot(m.dir) ? m.dir : null;
    File r =
        m.navx.dual()
                && m.navx.other != null
                && m.navx.other.isDirectory()
                && !m.navx.other.equals(l)
            ? m.navx.other
            : null;
    new FolderCompare(m, l, r).show();
  }

  static void run(Main m, File left, File right) {
    new FolderCompare(m, left, right).show();
  }

  static void restore(Main m, Bundle state, Result retainedResult) {
    if (!m.all) return;
    File l =
        state.containsKey("compareLeft") ? new File(state.getString("compareLeft")) : null;
    File r =
        state.containsKey("compareRight") ? new File(state.getString("compareRight")) : null;
    if (l != null && (!m.valid(l) || !l.isDirectory())) l = null;
    if (r != null && (!m.valid(r) || !r.isDirectory())) r = null;

    FolderCompare fc = new FolderCompare(m, l, r);
    fc.filter = state.getInt("compareFilter", 0);
    fc.savedPos = state.getInt("comparePos", 0);
    fc.savedTop = state.getInt("compareTop", 0);
    fc.result = retainedResult;
    String diffRel = state.getString("compareDiff", null);

    if (state.containsKey("media")) {
      // A media viewer will open immediately on top; keep fc suspended so Back returns to fc.
      fc.suspendedForViewer = true;
      fc.currentDiffRel = diffRel;
      fc.showingDiff = diffRel != null;
      m.activeCompare = fc;
      return;
    }

    fc.showRestored(diffRel);

    int pickSide = state.getInt("comparePickSide", 0);
    if (pickSide == 1 || pickSide == 2) {
      File pickDir =
          state.containsKey("comparePickDir") ? new File(state.getString("comparePickDir")) : null;
      fc.pickSide(pickSide == 1, pickDir);
    }
  }

  void saveState(Bundle b) {
    b.putBoolean("compareOpen", true);
    if (left != null) b.putString("compareLeft", left.getPath());
    if (right != null) b.putString("compareRight", right.getPath());
    b.putInt("compareFilter", filter);
    if (showingDiff && currentDiffRel != null) b.putString("compareDiff", currentDiffRel);
    captureScrollState();
    b.putInt("comparePos", savedPos);
    b.putInt("compareTop", savedTop);
    if (pickingSide != 0 && Folders.activeModal != null && Folders.activeModal.currentDir != null) {
      b.putInt("comparePickSide", pickingSide);
      b.putString("comparePickDir", Folders.activeModal.currentDir.getPath());
    }
  }

  void captureScrollState() {
    if (listView != null && listView.getVisibility() == View.VISIBLE && !showingDiff) {
      savedPos = listView.getFirstVisiblePosition();
      savedTop = listView.getChildCount() > 0 ? listView.getChildAt(0).getTop() : 0;
    }
  }

  private void createWorkspaceShell() {
    m.activeCompare = this;
    suspendedForViewer = false;
    screen = new WorkspaceScreen(m, "Compare folders", this::handleBack);
    screen.addHeaderAction(
        ic_refresh,
        "Re-scan",
        () -> {
          if (!showingDiff && left != null && right != null) startScan();
        });
    screen.onDismissed =
        () -> {
          if (!suspendedForViewer && !m.isChangingConfigurations() && m.activeCompare == this) {
            m.activeCompare = null;
          }
        };
    mainPage = m.put(screen.content, m.col(), MATCH, 0, 1);
    diffPage = m.put(screen.content, m.col(), MATCH, 0, 1);
    diffPage.setVisibility(View.GONE);
  }

  void show() {
    createWorkspaceShell();
    renderMain();
    if (left != null && right != null) startScan();
  }

  private void showRestored(String diffRel) {
    createWorkspaceShell();
    renderMain();
    if (left != null && right != null) {
      if (result != null) {
        rebuildFiltersAndList(false);
        if (listView != null) listView.setSelectionFromTop(savedPos, savedTop);
      } else {
        startScan();
      }
      if (diffRel != null) {
        File a = new File(left, diffRel), b = new File(right, diffRel);
        if (a.isFile() && b.isFile()) openDiffView(diffRel, false);
      }
    }
  }

  private void reopenAfterViewer() {
    if (m.isDestroyed() || m.isFinishing() || m.activeCompare != this) return;
    String diffRel = showingDiff ? currentDiffRel : null;
    showingDiff = false;
    showRestored(diffRel);
  }

  void watchViewerUntilReturn(Dialog viewerDialog) {
    if (viewerDialog == null) return;
    m.ui.post(
        new Runnable() {
          @Override
          public void run() {
            if (m.isDestroyed()
                || m.isFinishing()
                || m.isChangingConfigurations()
                || m.activeCompare != FolderCompare.this
                || !suspendedForViewer) {
              return;
            }
            if (m.dialog != null && (screen == null || m.dialog != screen.dialog)) {
              m.ui.postDelayed(this, 60);
              return;
            }
            if (m.dialog == null) {
              reopenAfterViewer();
            }
          }
        });
  }

  private void openFileAndReturn(File target) {
    if (target == null || !target.isFile()) return;
    captureScrollState();
    suspendedForViewer = true;
    m.open(target);
    if (screen != null && m.dialog == screen.dialog) {
      // Target opened in an external Activity (e.g. DocumentActivity); workspace stays open below.
      suspendedForViewer = false;
    } else if (m.dialog != null) {
      // Target opened an in-Activity viewer Dialog (e.g. MediaStage, PDF, Archive); reopen on exit.
      watchViewerUntilReturn(m.dialog);
    } else {
      suspendedForViewer = false;
    }
  }

  private void handleBack() {
    if (showingDiff) {
      showingDiff = false;
      currentDiffRel = null;
      screen.setTitle("Compare folders");
      if (Motion.enabled()) {
        diffPage
            .animate()
            .alpha(0f)
            .translationX(m.dp(20))
            .setDuration(150)
            .setInterpolator(Motion.EASE)
            .withEndAction(
                () -> {
                  diffPage.setVisibility(View.GONE);
                  diffPage.setAlpha(1f);
                  diffPage.setTranslationX(0f);
                  mainPage.setVisibility(View.VISIBLE);
                  Motion.enter(mainPage, -m.dp(16), 0);
                  if (listView != null) listView.setSelectionFromTop(savedPos, savedTop);
                })
            .start();
      } else {
        diffPage.setVisibility(View.GONE);
        mainPage.setVisibility(View.VISIBLE);
        if (listView != null) listView.setSelectionFromTop(savedPos, savedTop);
      }
      return;
    }
    m.activeCompare = null;
    screen.close();
  }

  private File suggestedStartDir(File current, File opposite) {
    if (current != null && m.valid(current) && current.isDirectory()) return current;
    if (opposite != null && opposite.getParentFile() != null && m.valid(opposite.getParentFile())) {
      return opposite.getParentFile();
    }
    return m.valid(m.dir) && m.dir.isDirectory() ? m.dir : m.root;
  }

  private void pickSide(boolean first) {
    pickSide(first, null);
  }

  private void pickSide(boolean first, File explicitStart) {
    pickingSide = first ? 1 : 2;
    File start =
        explicitStart != null && m.valid(explicitStart) && explicitStart.isDirectory()
            ? explicitStart
            : first ? suggestedStartDir(left, right) : suggestedStartDir(right, left);
    Folders.choose(
        m,
        start,
        first ? "Folder 1" : "Folder 2",
        "Select",
        picked -> {
          pickingSide = 0;
          if (first) left = picked;
          else right = picked;
          renderMain();
          if (left != null && right != null) startScan();
        });
    if (m.dialog != null && screen != null && m.dialog != screen.dialog) {
      Dialog picker = m.dialog;
      picker.setOnCancelListener(d -> pickingSide = 0);
    }
  }

  private void swapSides() {
    if (showingDiff || (left == null && right == null)) return;
    File tmp = left;
    left = right;
    right = tmp;
    renderMain();
    if (Motion.enabled()) Motion.fade(mainPage);
    if (left != null && right != null) startScan();
  }

  private void renderMain() {
    mainPage.removeAllViews();
    boolean land = SideSheet.landscape(m);
    if (land) {
      renderLandscapeMain();
    } else {
      renderPortraitMain();
    }
  }

  private void renderPortraitMain() {
    LinearLayout top = m.add(mainPage, m.col());
    m.pad(top, 16, 8);

    // Relaxed, self-explanatory Folder 1 / Swap / Folder 2 row
    LinearLayout pair = m.add(top, m.row());
    pair.setGravity(Gravity.CENTER_VERTICAL);
    folderButton(pair, "Folder 1", "Choose Folder 1", left, false, () -> pickSide(true));
    m.gap(pair, 10);
    swapButton(pair, false);
    m.gap(pair, 10);
    folderButton(pair, "Folder 2", "Choose Folder 2", right, false, () -> pickSide(false));

    filterHolder = m.add(top, m.col());

    statusRow = m.add(top, m.row());
    statusRow.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(statusRow, 4, 8);
    summaryView = m.put(statusRow, m.one("", 13, m.sub, false), 0, WRAP, 1);
    syncActionsBox = m.put(statusRow, m.row(), WRAP, WRAP, 0);

    suggestionsHolder = m.put(mainPage, m.col(), MATCH, 0, 1);
    m.pad(suggestionsHolder, 16, 6);

    listView = m.put(mainPage, new FastScroll.List(m), MATCH, 0, 1);
    styleResultsList(listView);

    bindInitialVisibility();
  }

  private void renderLandscapeMain() {
    LinearLayout split = m.put(mainPage, m.row(), MATCH, 0, 1);
    split.setGravity(Gravity.TOP);
    m.pad(split, 16, 6);

    Rect bounds = m.getWindowManager().getCurrentWindowMetrics().getBounds();
    int winW =
        bounds.width() > 0 ? bounds.width() : m.getResources().getDisplayMetrics().widthPixels;
    int leftPaneW = Math.min(m.dp(276), Math.max(m.dp(216), Math.round(winW * 0.34f / m.dp(1)) * m.dp(1)));

    ScrollView leftScroll = new ScrollView(m);
    leftScroll.setVerticalScrollBarEnabled(false);
    split.addView(leftScroll, new LinearLayout.LayoutParams(leftPaneW, MATCH));
    LinearLayout leftCol = m.col();
    leftScroll.addView(leftCol);

    folderButton(leftCol, "Folder 1", "Choose Folder 1", left, true, () -> pickSide(true));
    m.gap(leftCol, 8);
    LinearLayout swapWrap = m.add(leftCol, m.row());
    swapWrap.setGravity(Gravity.CENTER);
    swapButton(swapWrap, true);
    m.gap(leftCol, 8);
    folderButton(leftCol, "Folder 2", "Choose Folder 2", right, true, () -> pickSide(false));

    m.gap(leftCol, 12);
    statusRow = m.add(leftCol, m.col());
    summaryView = m.add(statusRow, m.label("", 13, m.sub, false));
    m.pad(summaryView, 4, 4);
    m.gap(statusRow, 6);
    syncActionsBox = m.add(statusRow, m.col());

    m.gap(split, 16);

    // Right pane gets the full vertical height for suggestions or filter chips + results list
    LinearLayout rightCol = m.put(split, m.col(), 0, MATCH, 1);
    filterHolder = m.add(rightCol, m.col());
    suggestionsHolder = m.put(rightCol, m.col(), MATCH, 0, 1);
    listView = m.put(rightCol, new FastScroll.List(m), MATCH, 0, 1);
    styleResultsList(listView);
    listView.setPadding(0, m.dp(4), 0, m.dp(14));

    bindInitialVisibility();
  }

  private void styleResultsList(FastScroll.List lv) {
    lv.setDivider(new ColorDrawable(0));
    lv.setDividerHeight(m.dp(6));
    lv.setSelector(new ColorDrawable(0));
    lv.setPadding(m.dp(16), m.dp(2), m.dp(16), m.dp(18));
    lv.setClipToPadding(false);
    lv.setAdapter(this);
  }

  private void bindInitialVisibility() {
    if (left == null || right == null) {
      statusRow.setVisibility(View.GONE);
      listView.setVisibility(View.GONE);
      suggestionsHolder.setVisibility(View.VISIBLE);
      renderSuggestedFolders();
    } else {
      suggestionsHolder.setVisibility(View.GONE);
      statusRow.setVisibility(View.VISIBLE);
      listView.setVisibility(View.VISIBLE);
    }
  }

  private void swapButton(LinearLayout parent, boolean verticalIcon) {
    boolean canSwap = left != null || right != null;
    ImageView swapBtn =
        m.put(
            parent,
            m.icon(verticalIcon ? ic_swap_vert : ic_swap_horiz, canSwap ? m.onChip : m.sub),
            40,
            40,
            0);
    m.pad(swapBtn, 9, 9);
    swapBtn.setContentDescription("Swap folders");
    swapBtn.setTooltipText("Swap folders");
    m.touch(swapBtn, canSwap ? m.chip : m.panel, 20, this::swapSides);
    Motion.press(swapBtn, .9f);
  }

  private void folderButton(
      LinearLayout parent,
      String label,
      String a11yLabel,
      File folder,
      boolean fullWidth,
      Runnable pick) {
    LinearLayout card =
        fullWidth ? m.add(parent, m.col()) : m.put(parent, m.col(), 0, WRAP, 1);
    card.setMinimumHeight(m.dp(66));
    card.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(card, 16, 14);

    if (folder == null) {
      LinearLayout row = m.add(card, m.row());
      row.setGravity(Gravity.CENTER_VERTICAL);
      m.put(row, m.icon(ic_folder_open, m.accent), 21, 21, 0);
      m.gap(row, 10);
      m.put(row, m.one(label, 15, m.fg, true), 0, WRAP, 1);
    } else {
      m.add(card, m.one(label, 12, m.accent, true));
      m.gap(card, 3);
      m.add(card, m.one(m.title(folder), 15, m.fg, true));
    }

    card.setContentDescription(a11yLabel);
    m.touch(card, m.panel, 20, pick);
    Motion.press(card, .97f);
  }

  private void renderSuggestedFolders() {
    suggestionsHolder.removeAllViews();
    List<File> suggestions = collectSuggestions();
    if (suggestions.isEmpty()) return;

    ScrollView sc = m.put(suggestionsHolder, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout wrap = m.col();
    sc.addView(wrap);

    if (!SideSheet.landscape(m)) m.gap(wrap, 8);
    LinearLayout card = m.add(wrap, m.col());
    card.setBackground(m.shape(m.panel, 22));
    card.setClipToOutline(true);

    for (int i = 0; i < suggestions.size(); i++) {
      File cand = suggestions.get(i);
      LinearLayout row = m.add(card, m.row());
      row.setGravity(Gravity.CENTER_VERTICAL);
      row.setMinimumHeight(m.dp(56));
      m.pad(row, 18, 13);
      m.put(row, m.icon(ic_folder_open, m.accent), 22, 22, 0);
      m.gap(row, 14);
      m.put(row, m.one(m.title(cand), 15, m.fg, true), 0, WRAP, 1);
      m.put(row, m.icon(ic_chevron_right, m.sub), 18, 18, 0);
      m.touch(
          row,
          0,
          0,
          () -> {
            if (left == null) left = cand;
            else right = cand;
            renderMain();
            if (Motion.enabled()) Motion.fade(mainPage);
            if (left != null && right != null) startScan();
          });
      if (i + 1 < suggestions.size()) {
        View div = new View(m);
        div.setBackgroundColor(m.blend(m.panel, m.line, .45f));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(MATCH, 1);
        dlp.setMarginStart(m.dp(54));
        card.addView(div, dlp);
      }
    }
  }

  private List<File> collectSuggestions() {
    LinkedHashSet<File> out = new LinkedHashSet<>();
    for (File t : m.tabs) {
      if (usableSuggestion(t)) out.add(t);
    }
    for (File p : m.navx.past) {
      if (out.size() >= 6) break;
      if (usableSuggestion(p)) out.add(p);
    }
    File other = left != null ? left : right;
    if (other != null && other.getParentFile() != null && m.valid(other.getParentFile())) {
      File[] siblings = other.getParentFile().listFiles();
      if (siblings != null) {
        Arrays.sort(siblings, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File s : siblings) {
          if (out.size() >= 6) break;
          if (usableSuggestion(s)) out.add(s);
        }
      }
    }
    for (String common : new String[] {"Documents", "Download", "Pictures", "DCIM", "Music"}) {
      if (out.size() >= 6) break;
      File f = new File(m.root, common);
      if (usableSuggestion(f)) out.add(f);
    }
    return new ArrayList<>(out);
  }

  private boolean usableSuggestion(File f) {
    if (f == null
        || !m.valid(f)
        || !f.isDirectory()
        || f.isHidden()
        || m.volumes.atRoot(f)
        || f.equals(left)
        || f.equals(right)) {
      return false;
    }
    File androidDir = new File(m.root, "Android");
    if (f.equals(androidDir) || f.getPath().startsWith(androidDir.getPath() + "/")) {
      return false;
    }
    return true;
  }

  private void startScan() {
    if (left != null && left.equals(right)) {
      result = new Result();
      visible.clear();
      notifyDataSetChanged();
      filterHolder.removeAllViews();
      syncActionsBox.removeAllViews();
      statusRow.setVisibility(View.VISIBLE);
      summaryView.setText("Same folder selected");
      return;
    }
    int ticket = ++scanId;
    result = null;
    visible.clear();
    notifyDataSetChanged();
    filterHolder.removeAllViews();
    syncActionsBox.removeAllViews();
    statusRow.setVisibility(View.VISIBLE);
    listView.setVisibility(View.VISIBLE);
    suggestionsHolder.setVisibility(View.GONE);
    summaryView.setText("Comparing…");

    File l = left, r = right;
    m.images.submit(
        () -> {
          try {
            Result res = compare(l, r);
            m.ui.post(
                () -> {
                  if (ticket != scanId || screen == null || !screen.dialog.isShowing()) return;
                  result = res;
                  savedPos = 0;
                  savedTop = 0;
                  rebuildFiltersAndList(true);
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (ticket != scanId || screen == null || !screen.dialog.isShowing()) return;
                  summaryView.setText(m.error(e));
                });
          }
        });
  }

  private void rebuildFiltersAndList(boolean animateList) {
    if (result == null) return;
    filterHolder.removeAllViews();
    boolean land = SideSheet.landscape(m);
    if (!land) m.gap(filterHolder, 10);

    int diffs = result.onlyLeft.size() + result.onlyRight.size() + result.different.size();
    String[] labels = {
      "All · " + diffs,
      "Folder 1 · " + result.onlyLeft.size(),
      "Folder 2 · " + result.onlyRight.size(),
      "Modified · " + result.different.size(),
      "Same · " + result.identical.size()
    };

    HorizontalScrollView chipScroll = m.add(filterHolder, new HorizontalScrollView(m));
    chipScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout chipRow = m.row();
    chipScroll.addView(chipRow);
    for (int i = 0; i < labels.length; i++) {
      final int idx = i;
      boolean active = filter == i;
      LinearLayout chip = m.row();
      chip.setGravity(Gravity.CENTER);
      m.pad(chip, 15, 8);
      chip.setMinimumHeight(m.dp(36));
      m.put(chip, m.one(labels[i], 13, active ? m.onAccent : m.sub, active), WRAP, WRAP, 0);
      chip.setSelected(active);
      m.touch(
          chip,
          active ? m.accent : m.panel,
          18,
          () -> {
            if (filter != idx) {
              filter = idx;
              savedPos = 0;
              savedTop = 0;
              rebuildFiltersAndList(true);
            }
          });
      m.put(chipRow, chip, WRAP, WRAP, 0);
      if (i + 1 < labels.length) m.gap(chipRow, 8);
    }
    if (land) m.gap(filterHolder, 8);

    syncActionsBox.removeAllViews();
    if (!result.onlyLeft.isEmpty()) {
      addSyncButton(
          syncActionsBox,
          ic_arrow_forward,
          "Copy " + result.onlyLeft.size() + " → 2",
          "Copy " + result.onlyLeft.size() + " → " + m.title(right),
          land,
          () -> syncFiles(left, right, result.onlyLeft));
    }
    if (!result.onlyLeft.isEmpty() && !result.onlyRight.isEmpty()) {
      m.gap(syncActionsBox, 6);
    }
    if (!result.onlyRight.isEmpty()) {
      addSyncButton(
          syncActionsBox,
          ic_arrow_back,
          "Copy " + result.onlyRight.size() + " → 1",
          "Copy " + result.onlyRight.size() + " → " + m.title(left),
          land,
          () -> syncFiles(right, left, result.onlyRight));
    }

    visible.clear();
    if (filter == 0 || filter == 3) for (String s : result.different) visible.add(new Row(s, 3));
    if (filter == 0 || filter == 1) for (String s : result.onlyLeft) visible.add(new Row(s, 1));
    if (filter == 0 || filter == 2) for (String s : result.onlyRight) visible.add(new Row(s, 2));
    if (filter == 4) for (String s : result.identical) visible.add(new Row(s, 4));

    summaryView.setText(
        diffs == 0 && filter == 0
            ? "Identical · " + result.identical.size() + " files"
            : visible.size() + (visible.size() == 1 ? " file" : " files"));
    notifyDataSetChanged();
    if (animateList && Motion.enabled() && listView != null) {
      Motion.fade(listView);
    }
  }

  private void addSyncButton(
      LinearLayout parent,
      int icon,
      String shortText,
      String desc,
      boolean fullWidth,
      Runnable action) {
    LinearLayout btn = m.row();
    btn.setGravity(Gravity.CENTER);
    m.pad(btn, 12, 7);
    btn.setMinimumHeight(m.dp(34));
    m.put(btn, m.icon(icon, m.onChip), 15, 15, 0);
    m.gap(btn, 5);
    m.put(btn, m.one(shortText, 12, m.onChip, true), WRAP, WRAP, 0);
    btn.setContentDescription(desc);
    btn.setTooltipText(desc);
    m.touch(btn, m.chip, 17, action);
    Motion.press(btn, .95f);
    if (fullWidth) m.add(parent, btn);
    else m.put(parent, btn, WRAP, WRAP, 0);
  }

  private void syncFiles(File from, File to, List<String> paths) {
    List<String> copy = new ArrayList<>(paths);
    m.activeCompare = null;
    screen.close();
    m.transfer(
        "Syncing missing files",
        () -> {
          MediaUpdates media = new MediaUpdates();
          try {
            copyRelative(from, to, copy, media);
          } finally {
            media.publish(m);
          }
          return "Copied " + copy.size() + " missing file(s) to " + m.title(to);
        },
        () -> new FolderCompare(m, left, right).show());
  }

  @Override
  public int getCount() {
    return visible.size();
  }

  @Override
  public Row getItem(int pos) {
    return visible.get(pos);
  }

  @Override
  public long getItemId(int pos) {
    return pos;
  }

  @Override
  public View getView(int pos, View convertView, ViewGroup parent) {
    LinearLayout row = m.row();
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(m.dp(56));
    m.pad(row, 15, 12);
    Row item = getItem(pos);
    int icon =
        item.kind == 3
            ? ic_difference
            : item.kind == 1
                ? ic_arrow_forward
                : item.kind == 2 ? ic_arrow_back : ic_check_circle_fill;

    int slash = item.rel.lastIndexOf('/');
    String leaf = slash >= 0 ? item.rel.substring(slash + 1) : item.rel;
    String dirPrefix = slash >= 0 ? item.rel.substring(0, slash) + "  ·  " : "";
    String statusText =
        item.kind == 3
            ? "Modified"
            : item.kind == 1
                ? m.title(left)
                : item.kind == 2 ? m.title(right) : "Same";

    ImageView badge =
        m.put(row, m.icon(icon, item.kind == 4 ? m.sub : m.accent), 34, 34, 0);
    badge.setBackground(m.shape(item.kind == 3 ? m.chip : m.raised, 12));
    m.pad(badge, 7, 7);
    m.gap(row, 12);

    LinearLayout col = m.put(row, m.col(), 0, WRAP, 1);
    m.add(col, m.one(leaf, 15, m.fg, true));
    m.gap(col, 2);
    m.add(col, m.one(dirPrefix + statusText, 12, item.kind == 3 ? m.accent : m.sub, false));

    m.gap(row, 8);
    m.put(row, m.icon(ic_chevron_right, m.sub), 18, 18, 0);
    row.setContentDescription(item.rel);

    m.touch(
        row,
        m.panel,
        18,
        () -> {
          if (item.kind == 3) {
            captureScrollState();
            openDiffView(item.rel, true);
          } else {
            File target = new File(item.kind == 2 ? right : left, item.rel);
            openFileAndReturn(target);
          }
        });
    row.setLayoutParams(new AbsListView.LayoutParams(MATCH, WRAP));
    return row;
  }

  private void openDiffView(String rel, boolean animate) {
    showingDiff = true;
    currentDiffRel = rel;
    screen.setTitle(rel);
    mainPage.setVisibility(View.GONE);
    diffPage.removeAllViews();
    diffPage.setVisibility(View.VISIBLE);
    if (animate && Motion.enabled()) {
      Motion.enter(diffPage, m.dp(20), 0);
    }

    ScrollView sc = m.put(diffPage, new ScrollView(m), MATCH, 0, 1);
    LinearLayout body = m.col();
    m.pad(body, 16, 10);
    sc.addView(body);

    File a = new File(left, rel);
    File b = new File(right, rel);
    LinearLayout meta = m.add(body, m.row());
    meta.setGravity(Gravity.CENTER_VERTICAL);
    m.put(
        meta,
        diffFileCard("Folder 1 · " + m.title(left), m.size(a.length()), () -> openFileAndReturn(a)),
        0,
        WRAP,
        1);
    m.gap(meta, 10);
    m.put(
        meta,
        diffFileCard("Folder 2 · " + m.title(right), m.size(b.length()), () -> openFileAndReturn(b)),
        0,
        WRAP,
        1);
    m.gap(body, 12);

    LinearLayout diffCard = screen.card(body);
    if (!DocumentActivity.textFile(a) || a.length() > 512 * 1024 || b.length() > 512 * 1024) {
      m.add(
          diffCard,
          m.label("Binary or large file — contents differ by SHA-256.", 14, m.fg, false));
      return;
    }
    try {
      List<String> lines = diffLines(a, b);
      if (lines.isEmpty()) {
        m.add(
            diffCard,
            m.label("Line endings differ.", 14, m.sub, false));
      } else {
        for (String line : lines) {
          boolean add = line.startsWith("+");
          TextView tv = m.add(diffCard, m.label(line, 12.5f < 13 ? 13 : 13, add ? m.onChip : m.sub, add));
          tv.setTypeface(Typeface.MONOSPACE);
          tv.setBackground(m.shape(add ? m.chip : m.raised, 8));
          m.pad(tv, 10, 4);
          m.gap(diffCard, 3);
        }
      }
    } catch (Exception e) {
      m.add(diffCard, m.label(m.error(e), 14, m.sub, false));
    }
  }

  private LinearLayout diffFileCard(String header, String sizeLabel, Runnable openFile) {
    LinearLayout card = m.col();
    m.pad(card, 14, 12);
    m.add(card, m.one(header, 12, m.accent, true));
    m.gap(card, 3);
    LinearLayout bottom = m.add(card, m.row());
    bottom.setGravity(Gravity.CENTER_VERTICAL);
    m.put(bottom, m.one(sizeLabel, 15, m.fg, true), 0, WRAP, 1);
    m.put(bottom, m.icon(ic_open_in_new, m.sub), 17, 17, 0);
    m.touch(card, m.panel, 18, openFile);
    Motion.press(card, .97f);
    return card;
  }
}
