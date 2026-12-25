package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;

/**
 * Full-screen Folder Comparison workspace with interactive Left/Right folder cards,
 * filter tabs, virtualized results list, one-tap sync, and in-page text diff viewer.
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
  LinearLayout mainPage, diffPage, filterHolder, syncHolder;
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
    File l = initialLeft != null && initialLeft.isDirectory() ? initialLeft : m.root;
    File r =
        m.navx.dual() && m.navx.other != null && m.navx.other.isDirectory() && !m.navx.other.equals(l)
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
        ic_swap_horiz,
        "Swap folders",
        () -> {
          if (showingDiff || (left == null && right == null)) return;
          File tmp = left;
          left = right;
          right = tmp;
          renderMain();
          if (left != null && right != null) startScan();
        });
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

  private void renderMain() {
    mainPage.removeAllViews();
    LinearLayout top = m.add(mainPage, m.col());
    m.pad(top, 16, 4);

    // Two folder selector pills side-by-side (both editable in place)
    LinearLayout pair = m.add(top, m.row());
    folderCard(
        pair,
        "Folder 1",
        left,
        () ->
            Folders.choose(
                m,
                "Choose Folder 1",
                "Select",
                picked -> {
                  left = picked;
                  renderMain();
                  if (left != null && right != null) startScan();
                }));
    m.gap(pair, 8);
    folderCard(
        pair,
        "Folder 2",
        right,
        () ->
            Folders.choose(
                m,
                "Choose Folder 2",
                "Select",
                picked -> {
                  right = picked;
                  renderMain();
                  if (left != null && right != null) startScan();
                }));

    m.gap(top, 8);
    filterHolder = m.add(top, m.col());
    syncHolder = m.add(top, m.col());
    summaryView =
        m.add(
            top,
            m.one(
                left == null || right == null
                    ? "Tap Folder 1 and Folder 2 above to compare."
                    : "Ready",
                13,
                m.sub,
                false));
    m.pad(summaryView, 4, 8);

    listView = m.put(mainPage, new FastScroll.List(m), MATCH, 0, 1);
    listView.setDivider(null);
    listView.setSelector(new ColorDrawable(0));
    listView.setPadding(m.dp(14), 0, m.dp(14), m.dp(16));
    listView.setClipToPadding(false);
    listView.setAdapter(this);
  }

  private void folderCard(LinearLayout parent, String label, File folder, Runnable pick) {
    LinearLayout c = m.put(parent, m.col(), 0, WRAP, 1);
    m.pad(c, 14, 10);
    m.add(c, m.one(label, 11, m.accent, true));
    m.gap(c, 2);
    m.add(c, m.one(folder == null ? "Choose…" : m.title(folder), 15, m.fg, true));
    m.touch(c, m.panel, 18, pick);
  }

  private void startScan() {
    int ticket = ++scanId;
    result = null;
    visible.clear();
    notifyDataSetChanged();
    filterHolder.removeAllViews();
    syncHolder.removeAllViews();
    summaryView.setText("Comparing files by size and SHA-256…");

    File l = left, r = right;
    m.images.submit(
        () -> {
          try {
            Result res = compare(l, r);
            m.ui.post(
                () -> {
                  if (ticket != scanId || screen == null || m.dialog != screen.dialog) return;
                  result = res;
                  rebuildFiltersAndList();
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (ticket != scanId || screen == null || m.dialog != screen.dialog) return;
                  summaryView.setText("Error: " + m.error(e));
                });
          }
        });
  }

  private void rebuildFiltersAndList() {
    if (result == null) return;
    filterHolder.removeAllViews();
    int diffs = result.onlyLeft.size() + result.onlyRight.size() + result.different.size();
    screen.segmentedTabs(
        filterHolder,
        new String[] {
          "Diffs (" + diffs + ")",
          "Left (" + result.onlyLeft.size() + ")",
          "Right (" + result.onlyRight.size() + ")",
          "Changed (" + result.different.size() + ")",
          "Same (" + result.identical.size() + ")"
        },
        filter,
        idx -> {
          filter = idx;
          rebuildFiltersAndList();
        });

    syncHolder.removeAllViews();
    if (!result.onlyLeft.isEmpty() || !result.onlyRight.isEmpty()) {
      m.gap(syncHolder, 8);
      LinearLayout row = m.add(syncHolder, m.row());
      if (!result.onlyLeft.isEmpty()) {
        m.put(
            row,
            m.pill(
                ic_arrow_forward,
                "Copy " + result.onlyLeft.size() + " → " + m.title(right),
                m.chip,
                m.onChip,
                () -> syncFiles(left, right, result.onlyLeft)),
            0,
            WRAP,
            1);
      }
      if (!result.onlyLeft.isEmpty() && !result.onlyRight.isEmpty()) m.gap(row, 8);
      if (!result.onlyRight.isEmpty()) {
        m.put(
            row,
            m.pill(
                ic_arrow_back,
                "Copy " + result.onlyRight.size() + " → " + m.title(left),
                m.chip,
                m.onChip,
                () -> syncFiles(right, left, result.onlyRight)),
            0,
            WRAP,
            1);
      }
    }

    visible.clear();
    if (filter == 0 || filter == 3) for (String s : result.different) visible.add(new Row(s, 3));
    if (filter == 0 || filter == 1) for (String s : result.onlyLeft) visible.add(new Row(s, 1));
    if (filter == 0 || filter == 2) for (String s : result.onlyRight) visible.add(new Row(s, 2));
    if (filter == 4) for (String s : result.identical) visible.add(new Row(s, 4));

    summaryView.setText(
        diffs == 0 && filter == 0
            ? "Folders are completely identical (" + result.identical.size() + " files)."
            : visible.size() + (visible.size() == 1 ? " file" : " files") + " shown");
    notifyDataSetChanged();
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
    m.pad(row, 14, 11);
    Row item = getItem(pos);
    int icon =
        item.kind == 3
            ? ic_difference
            : item.kind == 1
                ? ic_arrow_forward
                : item.kind == 2 ? ic_arrow_back : ic_check_circle_fill;
    String badge =
        item.kind == 3
            ? "Modified · Tap to view diff"
            : item.kind == 1
                ? "Only in " + m.title(left)
                : item.kind == 2 ? "Only in " + m.title(right) : "Identical";

    m.put(row, m.icon(icon, item.kind == 4 ? m.sub : m.accent), 22, 22, 0);
    m.gap(row, 12);
    LinearLayout col = m.put(row, m.col(), 0, WRAP, 1);
    m.add(col, m.one(item.rel, 14, m.fg, true));
    m.add(col, m.one(badge, 12, item.kind == 3 ? m.accent : m.sub, false));

    m.touch(
        row,
        m.panel,
        18,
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
    m.pad(body, 16, 10);
    sc.addView(body);

    File a = new File(left, rel);
    File b = new File(right, rel);
    LinearLayout meta = screen.card(body);
    m.add(
        meta,
        m.label(
            m.title(left) + ": " + m.size(a.length()) + "\n" + m.title(right) + ": " + m.size(b.length()),
            14,
            m.sub,
            false));
    m.gap(body, 10);

    LinearLayout diffCard = screen.card(body);
    if (!DocumentActivity.textFile(a) || a.length() > 512 * 1024 || b.length() > 512 * 1024) {
      m.add(diffCard, m.label("Binary or large file — contents differ by SHA-256.", 14, m.fg, false));
      return;
    }
    try {
      List<String> lines = diffLines(a, b);
      if (lines.isEmpty()) {
        m.add(diffCard, m.label("No line differences found (line endings may differ).", 14, m.sub, false));
      } else {
        for (String line : lines) {
          boolean add = line.startsWith("+");
          TextView tv =
              m.add(
                  diffCard,
                  m.label(line, 13, add ? m.accent : m.sub, add));
          tv.setTypeface(Typeface.MONOSPACE);
          m.pad(tv, 4, 2);
        }
      }
    } catch (Exception e) {
      m.add(diffCard, m.label("Unable to read text diff: " + m.error(e), 14, m.sub, false));
    }
  }
}
