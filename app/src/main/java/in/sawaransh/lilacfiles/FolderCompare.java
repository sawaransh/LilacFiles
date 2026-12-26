package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;

/**
 * Compact, organized Folder Comparison workspace with paired Left/Right folder selector,
 * quick-pick suggestions, scrollable filter chips, virtualized results list, and text diff viewer.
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

  private static void copyRelative(File srcRoot, File dstRoot, List<String> relPaths)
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
    }
  }

  final Main m;
  File left, right;
  Result result;
  WorkspaceScreen screen;
  LinearLayout mainPage, diffPage, filterHolder, emptyGuideHolder;
  LinearLayout statusRow, syncActionsBox;
  TextView summaryView;
  FastScroll.List listView;
  final List<Row> visible = new ArrayList<>();
  int filter = 0; // 0 = All diffs, 1 = Only left, 2 = Only right, 3 = Modified, 4 = Identical
  boolean showingDiff = false;
  int savedPos, savedTop;
  int scanId;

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
        initialLeft != null && initialLeft.isDirectory() && (!m.volumes.atRoot(initialLeft) || m.page == 1)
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

  private void show() {
    screen = new WorkspaceScreen(m, "Compare folders", this::handleBack);
    screen.addHeaderAction(
        ic_refresh,
        "Re-scan",
        () -> {
          if (!showingDiff && left != null && right != null) startScan();
        });
    mainPage = m.put(screen.content, m.col(), MATCH, 0, 1);
    diffPage = m.put(screen.content, m.col(), MATCH, 0, 1);
    diffPage.setVisibility(View.GONE);
    renderMain();
    if (left != null && right != null) startScan();
  }

  private void handleBack() {
    if (showingDiff) {
      showingDiff = false;
      screen.setTitle("Compare folders");
      diffPage.setVisibility(View.GONE);
      mainPage.setVisibility(View.VISIBLE);
      if (listView != null) listView.setSelectionFromTop(savedPos, savedTop);
      return;
    }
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
    File start = first ? suggestedStartDir(left, right) : suggestedStartDir(right, left);
    Folders.choose(
        m,
        start,
        first ? "Choose Folder 1" : "Choose Folder 2",
        "Select",
        picked -> {
          if (first) left = picked;
          else right = picked;
          renderMain();
          if (left != null && right != null) startScan();
        });
  }

  private void swapSides() {
    if (showingDiff || (left == null && right == null)) return;
    File tmp = left;
    left = right;
    right = tmp;
    renderMain();
    if (left != null && right != null) startScan();
  }

  private void renderMain() {
    mainPage.removeAllViews();
    LinearLayout top = m.add(mainPage, m.col());
    m.pad(top, 14, 4);

    // Unified paired selector card: [Folder 1] [Swap] [Folder 2]
    LinearLayout selectorCard = m.add(top, m.row());
    selectorCard.setGravity(Gravity.CENTER_VERTICAL);
    selectorCard.setBackground(m.shape(m.panel, 20));
    m.pad(selectorCard, 8, 8);

    folderSlot(selectorCard, "FOLDER 1", "Choose Folder 1", left, () -> pickSide(true));
    m.gap(selectorCard, 6);

    boolean canSwap = left != null || right != null;
    ImageView swapBtn =
        m.put(selectorCard, m.icon(ic_swap_horiz, canSwap ? m.onChip : m.sub), 34, 34, 0);
    m.pad(swapBtn, 8, 8);
    swapBtn.setContentDescription("Swap folders");
    swapBtn.setTooltipText("Swap folders");
    m.touch(swapBtn, canSwap ? m.chip : m.raised, 17, this::swapSides);
    Motion.press(swapBtn, .9f);

    m.gap(selectorCard, 6);
    folderSlot(selectorCard, "FOLDER 2", "Choose Folder 2", right, () -> pickSide(false));

    filterHolder = m.add(top, m.col());

    statusRow = m.add(top, m.row());
    statusRow.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(statusRow, 4, 6);
    summaryView = m.put(statusRow, m.one("", 12, m.sub, false), 0, WRAP, 1);
    syncActionsBox = m.put(statusRow, m.row(), WRAP, WRAP, 0);

    emptyGuideHolder = m.add(mainPage, m.col());
    m.pad(emptyGuideHolder, 14, 4);

    listView = m.put(mainPage, new FastScroll.List(m), MATCH, 0, 1);
    listView.setDivider(new ColorDrawable(0));
    listView.setDividerHeight(m.dp(4));
    listView.setSelector(new ColorDrawable(0));
    listView.setPadding(m.dp(14), 0, m.dp(14), m.dp(16));
    listView.setClipToPadding(false);
    listView.setAdapter(this);

    if (left == null || right == null) {
      statusRow.setVisibility(View.GONE);
      listView.setVisibility(View.GONE);
      renderQuickPickGuide();
    } else {
      emptyGuideHolder.setVisibility(View.GONE);
      statusRow.setVisibility(View.VISIBLE);
      listView.setVisibility(View.VISIBLE);
      summaryView.setText("Ready to compare");
    }
  }

  private void folderSlot(
      LinearLayout parent, String tag, String a11yLabel, File folder, Runnable pick) {
    LinearLayout slot = m.put(parent, m.col(), 0, WRAP, 1);
    m.pad(slot, 11, 8);
    LinearLayout head = m.add(slot, m.row());
    head.setGravity(Gravity.CENTER_VERTICAL);
    m.put(
        head,
        m.icon(folder == null ? ic_create_new_folder : ic_folder_open, m.accent),
        13,
        13,
        0);
    m.gap(head, 4);
    m.put(head, m.one(tag, 10, m.accent, true), 0, WRAP, 1);

    m.gap(slot, 2);
    m.add(
        slot,
        m.one(
            folder == null ? "Select folder…" : m.title(folder),
            14,
            folder == null ? m.sub : m.fg,
            true));

    String parentLine;
    if (folder == null) {
      parentLine = "Tap to browse";
    } else {
      File vol = m.volumes.rootFor(folder);
      parentLine =
          vol == null || folder.equals(vol)
              ? "Storage root"
              : folder.getParentFile().equals(vol)
                  ? m.title(vol)
                  : m.title(vol) + "/" + vol.toPath().relativize(folder.getParentFile().toPath());
    }
    TextView subTv = m.add(slot, m.one(parentLine, 11, m.sub, false));
    subTv.setEllipsize(TextUtils.TruncateAt.START);

    slot.setContentDescription(a11yLabel);
    m.touch(slot, m.raised, 14, pick);
    Motion.press(slot, .97f);
  }

  private void renderQuickPickGuide() {
    emptyGuideHolder.removeAllViews();
    emptyGuideHolder.setVisibility(View.VISIBLE);
    boolean needLeft = left == null;

    LinearLayout card = m.add(emptyGuideHolder, m.col());
    card.setBackground(m.shape(m.panel, 20));
    m.pad(card, 16, 14);

    LinearLayout head = m.add(card, m.row());
    head.setGravity(Gravity.CENTER_VERTICAL);
    ImageView badge = m.put(head, m.icon(ic_compare_arrows, m.accent), 34, 34, 0);
    badge.setBackground(m.shape(m.chip, 11));
    m.pad(badge, 7, 7);
    m.gap(head, 11);
    LinearLayout titles = m.put(head, m.col(), 0, WRAP, 1);
    m.add(
        titles,
        m.one(
            needLeft ? "Pick Folder 1 to start" : "Pick Folder 2 to compare",
            15,
            m.fg,
            true));
    m.add(
        titles,
        m.one(
            needLeft
                ? "Select two folders to compare files by size & SHA-256"
                : "Comparing against " + m.title(left),
            12,
            m.sub,
            false));

    List<File> suggestions = collectSuggestions();
    if (!suggestions.isEmpty()) {
      m.gap(card, 12);
      m.add(card, m.one("Quick select", 11, m.accent, true));
      m.gap(card, 6);
      LinearLayout list = m.add(card, m.col());
      list.setBackground(m.shape(m.raised, 15));
      list.setClipToOutline(true);
      for (int i = 0; i < suggestions.size(); i++) {
        File cand = suggestions.get(i);
        LinearLayout row = m.add(list, m.row());
        row.setGravity(Gravity.CENTER_VERTICAL);
        m.pad(row, 12, 9);
        m.put(row, m.icon(ic_folder_open, m.accent), 18, 18, 0);
        m.gap(row, 10);
        LinearLayout txt = m.put(row, m.col(), 0, WRAP, 1);
        m.add(txt, m.one(m.title(cand), 13, m.fg, true));
        File vol = m.volumes.rootFor(cand);
        String rel =
            vol != null && !cand.equals(vol)
                ? m.title(vol) + " / " + vol.toPath().relativize(cand.toPath())
                : cand.getPath();
        m.add(txt, m.one(rel, 11, m.sub, false));
        m.put(row, m.icon(ic_add, m.sub), 16, 16, 0);
        m.touch(
            row,
            0,
            0,
            () -> {
              if (left == null) left = cand;
              else right = cand;
              renderMain();
              if (left != null && right != null) startScan();
            });
        if (i + 1 < suggestions.size()) {
          View div = new View(m);
          div.setBackgroundColor(m.blend(m.raised, m.line, .5f));
          LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(MATCH, 1);
          dlp.setMarginStart(m.dp(40));
          list.addView(div, dlp);
        }
      }
    }

    m.gap(card, 12);
    LinearLayout browseBtn =
        m.pill(
            ic_folder_open,
            needLeft ? "Browse for Folder 1…" : "Browse for Folder 2…",
            m.chip,
            m.onChip,
            () -> pickSide(needLeft));
    browseBtn.setMinimumHeight(m.dp(42));
    m.pad(browseBtn, 14, 9);
    m.add(card, browseBtn);
  }

  private List<File> collectSuggestions() {
    LinkedHashSet<File> out = new LinkedHashSet<>();
    for (File t : m.tabs) {
      if (usableSuggestion(t)) out.add(t);
    }
    for (File p : m.navx.past) {
      if (out.size() >= 5) break;
      if (usableSuggestion(p)) out.add(p);
    }
    File other = left != null ? left : right;
    if (other != null && other.getParentFile() != null && m.valid(other.getParentFile())) {
      File[] siblings = other.getParentFile().listFiles();
      if (siblings != null) {
        Arrays.sort(siblings, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File s : siblings) {
          if (out.size() >= 5) break;
          if (usableSuggestion(s) && !s.isHidden()) out.add(s);
        }
      }
    }
    for (String common : new String[] {"Documents", "Download", "Pictures", "DCIM", "Music"}) {
      if (out.size() >= 5) break;
      File f = new File(m.root, common);
      if (usableSuggestion(f)) out.add(f);
    }
    return new ArrayList<>(out);
  }

  private boolean usableSuggestion(File f) {
    return f != null
        && m.valid(f)
        && f.isDirectory()
        && !m.volumes.atRoot(f)
        && !f.equals(left)
        && !f.equals(right);
  }

  private void startScan() {
    if (left != null && left.equals(right)) {
      result = new Result();
      visible.clear();
      notifyDataSetChanged();
      filterHolder.removeAllViews();
      syncActionsBox.removeAllViews();
      statusRow.setVisibility(View.VISIBLE);
      summaryView.setText("Both slots point to the same folder — choose a different second folder.");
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
    emptyGuideHolder.setVisibility(View.GONE);
    summaryView.setText("Comparing files by size & SHA-256…");

    File l = left, r = right;
    m.images.submit(
        () -> {
          try {
            Result res = compare(l, r);
            m.ui.post(
                () -> {
                  if (ticket != scanId || screen == null || !screen.dialog.isShowing()) return;
                  result = res;
                  rebuildFiltersAndList();
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (ticket != scanId || screen == null || !screen.dialog.isShowing()) return;
                  summaryView.setText("Error: " + m.error(e));
                });
          }
        });
  }

  private void rebuildFiltersAndList() {
    if (result == null) return;
    filterHolder.removeAllViews();
    m.gap(filterHolder, 8);
    int diffs = result.onlyLeft.size() + result.onlyRight.size() + result.different.size();
    String[] labels = {
      "All changes · " + diffs,
      "Only 1 · " + result.onlyLeft.size(),
      "Only 2 · " + result.onlyRight.size(),
      "Modified · " + result.different.size(),
      "Identical · " + result.identical.size()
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
      m.pad(chip, 13, 6);
      chip.setMinimumHeight(m.dp(33));
      m.put(
          chip,
          m.one(labels[i], 12, active ? m.onAccent : m.sub, active),
          WRAP,
          WRAP,
          0);
      chip.setSelected(active);
      m.touch(
          chip,
          active ? m.accent : m.panel,
          17,
          () -> {
            if (filter != idx) {
              filter = idx;
              rebuildFiltersAndList();
            }
          });
      m.put(chipRow, chip, WRAP, WRAP, 0);
      if (i + 1 < labels.length) m.gap(chipRow, 6);
    }

    syncActionsBox.removeAllViews();
    if (!result.onlyLeft.isEmpty()) {
      addCompactSyncBtn(
          syncActionsBox,
          ic_arrow_forward,
          "Copy " + result.onlyLeft.size() + " → 2",
          "Copy " + result.onlyLeft.size() + " → " + m.title(right),
          () -> syncFiles(left, right, result.onlyLeft));
    }
    if (!result.onlyLeft.isEmpty() && !result.onlyRight.isEmpty()) m.gap(syncActionsBox, 6);
    if (!result.onlyRight.isEmpty()) {
      addCompactSyncBtn(
          syncActionsBox,
          ic_arrow_back,
          "Copy " + result.onlyRight.size() + " → 1",
          "Copy " + result.onlyRight.size() + " → " + m.title(left),
          () -> syncFiles(right, left, result.onlyRight));
    }

    visible.clear();
    if (filter == 0 || filter == 3) for (String s : result.different) visible.add(new Row(s, 3));
    if (filter == 0 || filter == 1) for (String s : result.onlyLeft) visible.add(new Row(s, 1));
    if (filter == 0 || filter == 2) for (String s : result.onlyRight) visible.add(new Row(s, 2));
    if (filter == 4) for (String s : result.identical) visible.add(new Row(s, 4));

    summaryView.setText(
        diffs == 0 && filter == 0
            ? "Identical (" + result.identical.size() + " files)"
            : visible.size() + (visible.size() == 1 ? " file" : " files"));
    notifyDataSetChanged();
  }

  private void addCompactSyncBtn(
      LinearLayout parent, int icon, String shortText, String desc, Runnable action) {
    LinearLayout btn = m.row();
    btn.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(btn, 10, 5);
    btn.setMinimumHeight(m.dp(30));
    m.put(btn, m.icon(icon, m.onChip), 14, 14, 0);
    m.gap(btn, 4);
    m.put(btn, m.one(shortText, 11, m.onChip, true), WRAP, WRAP, 0);
    btn.setContentDescription(desc);
    btn.setTooltipText(desc);
    m.touch(btn, m.chip, 15, action);
    Motion.press(btn, .95f);
    m.put(parent, btn, WRAP, WRAP, 0);
  }

  private void syncFiles(File from, File to, List<String> paths) {
    List<String> copy = new ArrayList<>(paths);
    screen.close();
    m.transfer(
        "Syncing missing files",
        () -> {
          copyRelative(from, to, copy);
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
    m.pad(row, 12, 9);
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
            ? "Modified · View diff"
            : item.kind == 1
                ? "Only in " + m.title(left)
                : item.kind == 2 ? "Only in " + m.title(right) : "Identical";

    ImageView badge =
        m.put(row, m.icon(icon, item.kind == 4 ? m.sub : m.accent), 30, 30, 0);
    badge.setBackground(m.shape(item.kind == 3 ? m.chip : m.raised, 10));
    m.pad(badge, 6, 6);
    m.gap(row, 10);

    LinearLayout col = m.put(row, m.col(), 0, WRAP, 1);
    m.add(col, m.one(leaf, 14, m.fg, true));
    m.add(col, m.one(dirPrefix + statusText, 11, item.kind == 3 ? m.accent : m.sub, false));

    m.gap(row, 6);
    m.put(row, m.icon(ic_chevron_right, m.sub), 16, 16, 0);

    m.touch(
        row,
        m.panel,
        15,
        () -> {
          if (item.kind == 3) {
            savedPos = listView.getFirstVisiblePosition();
            savedTop = listView.getChildCount() > 0 ? listView.getChildAt(0).getTop() : 0;
            openDiffView(item.rel);
          } else {
            File target = new File(item.kind == 2 ? right : left, item.rel);
            if (target.isFile()) {
              screen.close();
              m.open(target);
            }
          }
        });
    row.setLayoutParams(new AbsListView.LayoutParams(MATCH, WRAP));
    return row;
  }

  private void openDiffView(String rel) {
    showingDiff = true;
    screen.setTitle(rel);
    mainPage.setVisibility(View.GONE);
    diffPage.removeAllViews();
    diffPage.setVisibility(View.VISIBLE);

    ScrollView sc = m.put(diffPage, new ScrollView(m), MATCH, 0, 1);
    LinearLayout body = m.col();
    m.pad(body, 14, 8);
    sc.addView(body);

    File a = new File(left, rel);
    File b = new File(right, rel);
    LinearLayout meta = m.add(body, m.row());
    meta.setBackground(m.shape(m.panel, 18));
    m.pad(meta, 14, 10);
    LinearLayout leftMeta = m.put(meta, m.col(), 0, WRAP, 1);
    m.add(leftMeta, m.one("FOLDER 1 · " + m.title(left), 10, m.accent, true));
    m.add(leftMeta, m.one(m.size(a.length()), 14, m.fg, true));
    m.gap(meta, 10);
    LinearLayout rightMeta = m.put(meta, m.col(), 0, WRAP, 1);
    m.add(rightMeta, m.one("FOLDER 2 · " + m.title(right), 10, m.accent, true));
    m.add(rightMeta, m.one(m.size(b.length()), 14, m.fg, true));
    m.gap(body, 8);

    LinearLayout diffCard = screen.card(body);
    if (!DocumentActivity.textFile(a) || a.length() > 512 * 1024 || b.length() > 512 * 1024) {
      m.add(
          diffCard,
          m.label("Binary or large file — contents differ by SHA-256.", 13, m.fg, false));
      return;
    }
    try {
      List<String> lines = diffLines(a, b);
      if (lines.isEmpty()) {
        m.add(
            diffCard,
            m.label("No line differences found (line endings may differ).", 13, m.sub, false));
      } else {
        for (String line : lines) {
          boolean add = line.startsWith("+");
          TextView tv = m.add(diffCard, m.label(line, 12, add ? m.onChip : m.sub, add));
          tv.setTypeface(Typeface.MONOSPACE);
          if (add) tv.setBackground(m.shape(m.chip, 6));
          else tv.setBackground(m.shape(m.raised, 6));
          m.pad(tv, 8, 3);
          m.gap(diffCard, 2);
        }
      }
    } catch (Exception e) {
      m.add(diffCard, m.label("Unable to read text diff: " + m.error(e), 13, m.sub, false));
    }
  }
}
