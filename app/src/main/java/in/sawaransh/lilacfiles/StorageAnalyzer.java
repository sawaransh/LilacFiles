package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.Future;

/**
 * Full-screen Storage Analyzer & Cleanup workspace.
 * Provides volume capacity breakdown, proportional category bar, interactive folder usage
 * explorer, and actionable cleanup tools (unified Similar & duplicate photos, exact file
 * duplicates, large files, old downloads, APKs, empty files, and Recycle Bin).
 */
final class StorageAnalyzer {
  private static final int[] CATEGORY_COLORS_DARK = {
    0xFF90CAF9, // Images
    0xFFCE93D8, // Videos
    0xFFFFCC80, // Audio
    0xFFA5D6A7, // Documents
    0xFFFFAB91, // Archives
    0xFF80CBC4, // Apps
    0xFFB0BEC5  // Other
  };
  private static final int[] CATEGORY_COLORS_LIGHT = {
    0xFF1E88E5, // Images
    0xFF8E24AA, // Videos
    0xFFFB8C00, // Audio
    0xFF43A047, // Documents
    0xFFF4511E, // Archives
    0xFF00897B, // Apps
    0xFF546E7A  // Other
  };

  final Main m;
  WorkspaceScreen screen;
  File volumeRoot;
  File folderCursor;
  int activeTab = 0; // 0 = Overview, 1 = Folder usage
  HomeIndex.Result data;
  Future<?> loadingTask;
  int ticket;

  LinearLayout tabHolder;
  ScrollView scroll;
  LinearLayout body;

  StorageAnalyzer(Main m) {
    this.m = m;
    this.volumeRoot = m.root;
    this.folderCursor = m.root;
  }

  void open() {
    if (!m.all) {
      m.accessInfo();
      return;
    }
    screen = new WorkspaceScreen(m, "Storage analyzer", this::handleBack);
    screen.onDismissed = this::cancelLoad;
    screen.addHeaderAction(ic_refresh, "Refresh analysis", () -> reload(true));

    LinearLayout top = m.add(screen.content, m.col());
    m.pad(top, 16, 4);

    List<File> roots = m.volumes.roots();
    if (roots.size() > 1) {
      HorizontalScrollView volScroll = new HorizontalScrollView(m);
      volScroll.setHorizontalScrollBarEnabled(false);
      LinearLayout volRow = m.row();
      volScroll.addView(volRow);
      for (int i = 0; i < roots.size(); i++) {
        File r = roots.get(i);
        boolean active = r.equals(volumeRoot);
        Volumes.Drive d = m.volumes.mounted.get(r);
        String label = d != null ? Shortcut.drive(m, d).name() : m.title(r);
        LinearLayout chip =
            m.pill(
                ic_storage,
                label,
                active ? m.accent : m.panel,
                active ? m.onAccent : m.fg,
                () -> {
                  if (!r.equals(volumeRoot)) {
                    volumeRoot = r;
                    folderCursor = r;
                    open();
                  }
                });
        m.put(volRow, chip, WRAP, WRAP, 0);
        if (i + 1 < roots.size()) m.gap(volRow, 8);
      }
      top.addView(volScroll);
      m.gap(top, 8);
    }

    tabHolder = m.add(top, m.col());
    rebuildTabs();

    scroll = m.put(screen.content, new ScrollView(m), MATCH, 0, 1);
    scroll.setVerticalScrollBarEnabled(false);
    scroll.setClipToPadding(false);
    scroll.setPadding(0, 0, 0, m.dp(24));
    body = m.col();
    scroll.addView(body);
    m.pad(body, 16, 8);

    reload(false);
  }

  private void handleBack() {
    if (activeTab == 1 && folderCursor != null && !folderCursor.equals(volumeRoot)) {
      File parent = folderCursor.getParentFile();
      if (parent != null && parent.toPath().startsWith(volumeRoot.toPath())) {
        folderCursor = parent;
        renderBody();
        return;
      }
    }
    if (activeTab == 1) {
      activeTab = 0;
      rebuildTabs();
      renderBody();
      return;
    }
    screen.close();
  }

  private void rebuildTabs() {
    tabHolder.removeAllViews();
    screen.segmentedTabs(
        tabHolder,
        new String[] {"Overview & cleanup", "Folder usage"},
        activeTab,
        idx -> {
          activeTab = idx;
          rebuildTabs();
          scroll.scrollTo(0, 0);
          renderBody();
        });
  }

  private void cancelLoad() {
    ticket++;
    if (loadingTask != null) {
      loadingTask.cancel(true);
      loadingTask = null;
    }
  }

  private void reload(boolean forceFresh) {
    cancelLoad();
    int id = ++ticket;
    if (volumeRoot.equals(m.root)) {
      if (forceFresh) m.homeIndex.invalidate();
      m.homeIndex.request(m);
      HomeIndex.Result ready = m.homeIndex.searchable;
      if (!forceFresh && ready != null) {
        data = ready;
        renderBody();
        return;
      }
    }

    body.removeAllViews();
    LinearLayout loadingBox = m.add(body, m.col());
    loadingBox.setGravity(Gravity.CENTER);
    m.pad(loadingBox, 16, 48);
    ProgressBar spinner = m.put(loadingBox, new ProgressBar(m), 38, 38, 0);
    spinner.setIndeterminateTintList(ColorStateList.valueOf(m.accent));
    m.gap(loadingBox, 14);
    m.add(loadingBox, m.one("Analyzing " + m.title(volumeRoot) + "…", 15, m.fg, true));
    m.gap(loadingBox, 4);
    m.add(loadingBox, m.one("Scanning file sizes, categories, and folders", 13, m.sub, false));

    if (volumeRoot.equals(m.root)) {
      pollHomeIndex(id);
    } else {
      File target = volumeRoot;
      boolean showHidden = m.hidden;
      loadingTask =
          m.images.submit(
              () -> {
                HomeIndex.Result res = HomeIndex.collect(target, showHidden);
                m.ui.post(
                    () -> {
                      if (id != ticket || screen == null || m.dialog != screen.dialog) return;
                      data = res;
                      renderBody();
                    });
              });
    }
  }

  private void pollHomeIndex(int id) {
    if (id != ticket || screen == null || m.dialog != screen.dialog || m.isDestroyed()) return;
    HomeIndex.Result ready = m.homeIndex.searchable;
    if (ready != null) {
      data = ready;
      renderBody();
      return;
    }
    m.ui.postDelayed(() -> pollHomeIndex(id), 200);
  }

  private int[] palette() {
    return m.dark ? CATEGORY_COLORS_DARK : CATEGORY_COLORS_LIGHT;
  }

  private void renderBody() {
    body.removeAllViews();
    if (data == null) {
      m.hint(body, "Storage unavailable.");
      return;
    }
    if (activeTab == 1) {
      renderFoldersTab();
    } else {
      renderOverviewTab();
    }
    if (Motion.enabled()) Motion.fade(body);
  }

  private void renderOverviewTab() {
    long totalSpace = Math.max(1L, volumeRoot.getTotalSpace());
    long freeSpace = Math.max(0L, volumeRoot.getUsableSpace());
    long usedSpace = Math.max(0L, totalSpace - freeSpace);
    int usedPct = (int) Math.min(100, Math.round(usedSpace * 100.0 / totalSpace));

    // 1. Capacity & visual multi-segment breakdown card
    LinearLayout hero = m.add(body, m.col());
    hero.setBackground(m.shape(m.panel, 24));
    m.pad(hero, 18, 16);

    LinearLayout headRow = m.add(hero, m.row());
    headRow.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout headText = m.put(headRow, m.col(), 0, WRAP, 1);
    m.add(headText, m.one(m.title(volumeRoot), 18, m.fg, true));
    m.gap(headText, 2);
    m.add(
        headText,
        m.one(
            m.size(usedSpace) + " used of " + m.size(totalSpace) + "  ·  " + m.size(freeSpace) + " free",
            13,
            m.sub,
            false));

    TextView badge = m.one(usedPct + "%", 15, m.onChip, true);
    badge.setBackground(m.shape(m.chip, 16));
    m.pad(badge, 12, 6);
    m.put(headRow, badge, WRAP, WRAP, 0);

    m.gap(hero, 14);
    long indexedBytes = 0;
    for (long b : data.bytes) indexedBytes += b;
    long systemOther = Math.max(0L, usedSpace - indexedBytes);
    m.put(hero, new BreakdownBar(data.bytes, systemOther, freeSpace), MATCH, 16, 0);

    m.gap(hero, 14);
    int[] colors = palette();
    // Compact 2-column legend for non-zero categories + System/Apps
    List<int[]> nonZeroCats = new ArrayList<>();
    for (int k = 0; k < m.kinds.length; k++) {
      if (data.bytes[k] > 0 || data.counts[k] > 0) nonZeroCats.add(new int[] {k});
    }
    for (int i = 0; i < nonZeroCats.size(); i += 2) {
      LinearLayout legRow = m.add(hero, m.row());
      legendCell(legRow, nonZeroCats.get(i)[0], colors);
      m.gap(legRow, 10);
      if (i + 1 < nonZeroCats.size()) {
        legendCell(legRow, nonZeroCats.get(i + 1)[0], colors);
      } else {
        legendStaticCell(legRow, "System & app data", m.size(systemOther), m.line);
      }
      if (i + 2 < nonZeroCats.size()) m.gap(hero, 8);
    }
    if (nonZeroCats.size() % 2 == 0 && systemOther > 0) {
      m.gap(hero, 8);
      LinearLayout sysRow = m.add(hero, m.row());
      legendStaticCell(sysRow, "System & app data", m.size(systemOther), m.line);
      m.gap(sysRow, 10);
      legendStaticCell(sysRow, "Free space", m.size(freeSpace), m.raised);
    }

    // 2. Smart Cleanup & Duplicate Detection section
    sectionHeader("Cleanup & duplicates");

    cleanupCard(
        ic_photo_library,
        "Similar & duplicate photos",
        "Find visually similar shots and exact photo copies together",
        "Scan",
        1,
        () -> {
          screen.close();
          new Duplicates(m, true, volumeRoot).open();
        });
    m.gap(body, 4);
    cleanupCard(
        ic_difference,
        "Duplicate files",
        "Find exact byte-for-byte duplicate files across chosen folders",
        "Scan",
        volumeRoot.equals(m.root) ? 0 : 2,
        () -> {
          screen.close();
          new Duplicates(m, false, volumeRoot).open();
        });

    if (volumeRoot.equals(m.root)) {
      List<File> binFiles = Collections.emptyList();
      try {
        binFiles = m.binItems();
      } catch (java.io.IOException ignored) {
      }
      long binBytes = 0;
      for (File bf : binFiles) binBytes += bf.length();
      int[] filterIcons = {0, ic_storage, ic_download, ic_android, ic_article_fill};
      int totalCards = (SearchIndex.labels.length - 1) + (binFiles.isEmpty() ? 0 : 1);
      int drawn = 0;
      for (int n = 1; n < SearchIndex.labels.length; n++) {
        final int filter = n;
        drawn++;
        boolean isLast = drawn == totalCards;
        m.gap(body, 4);
        String rightLabel =
            data.index.counts[n]
                + (data.index.counts[n] == 1 ? " file" : " files")
                + (n == 4 || data.index.totals[n] == 0 ? "" : " · " + m.size(data.index.totals[n]))
                + (data.limited ? "*" : "");
        cleanupCard(
            filterIcons[n],
            SearchIndex.labels[n],
            SearchIndex.descriptions[n],
            rightLabel,
            isLast ? 2 : 0,
            () -> {
              screen.close();
              m.tools.preset = filter;
              m.tools.days = 0;
              m.tools.types = 0;
              m.tools.minBytes = 0;
              m.tools.recursive = true;
              m.prev = m.page;
              m.query = "";
              m.go(5);
            });
      }
      if (!binFiles.isEmpty()) {
        m.gap(body, 4);
        cleanupCard(
            ic_delete,
            "Recycle Bin",
            "Permanently empty items waiting in the Bin to reclaim space",
            binFiles.size() + " items · " + m.size(binBytes),
            2,
            () -> {
              screen.close();
              m.go(3);
            });
      }
    }

    // 3. Top Folders Preview
    List<FolderStat> topFolders = computeFolderStats(volumeRoot);
    if (!topFolders.isEmpty()) {
      LinearLayout head = m.add(body, m.row());
      head.setGravity(Gravity.CENTER_VERTICAL);
      m.pad(head, 4, 14);
      m.put(head, m.one("Largest folders", 16, m.accent, true), 0, WRAP, 1);
      LinearLayout allBtn =
          m.pill(
              0,
              "Explore all ▸",
              m.panel,
              m.accent,
              () -> {
                folderCursor = volumeRoot;
                activeTab = 1;
                rebuildTabs();
                scroll.scrollTo(0, 0);
                renderBody();
              });
      m.put(head, allBtn, WRAP, WRAP, 0);

      long maxFolderBytes = Math.max(1L, topFolders.get(0).bytes);
      int limit = Math.min(5, topFolders.size());
      for (int i = 0; i < limit; i++) {
        FolderStat fs = topFolders.get(i);
        int pos = limit == 1 ? 3 : i == 0 ? 1 : i == limit - 1 ? 2 : 0;
        folderUsageRow(
            fs,
            maxFolderBytes,
            pos,
            () -> {
              folderCursor = fs.folder;
              activeTab = 1;
              rebuildTabs();
              scroll.scrollTo(0, 0);
              renderBody();
            });
        if (i + 1 < limit) m.gap(body, 4);
      }
    }

    if (data.limited) {
      m.gap(body, 10);
      m.hint(body, "* Partial index on very large storage volumes.");
    }
  }

  private void renderFoldersTab() {
    if (folderCursor == null || !folderCursor.toPath().startsWith(volumeRoot.toPath())) {
      folderCursor = volumeRoot;
    }

    // Breadcrumb bar
    LinearLayout crumbWrap = m.add(body, m.col());
    Folders.breadcrumbs(
        m,
        crumbWrap,
        folderCursor,
        volumeRoot,
        (target, sign) -> {
          folderCursor = target;
          scroll.scrollTo(0, 0);
          renderBody();
        });
    if (crumbWrap.getChildCount() > 0) m.gap(body, 8);

    List<FolderStat> stats = computeFolderStats(folderCursor);
    long dirTotal = 0;
    int dirFiles = 0;
    for (FolderStat s : stats) {
      dirTotal += s.bytes;
      dirFiles += s.fileCount;
    }

    LinearLayout summaryCard = m.add(body, m.row());
    summaryCard.setGravity(Gravity.CENTER_VERTICAL);
    summaryCard.setBackground(m.shape(m.chip, 20));
    m.pad(summaryCard, 16, 12);
    LinearLayout sumText = m.put(summaryCard, m.col(), 0, WRAP, 1);
    m.add(
        sumText,
        m.one(
            folderCursor.equals(volumeRoot) ? m.title(volumeRoot) : folderCursor.getName(),
            16,
            m.onChip,
            true));
    m.gap(sumText, 2);
    m.add(
        sumText,
        m.one(
            m.size(dirTotal) + " across " + dirFiles + (dirFiles == 1 ? " file" : " files"),
            13,
            m.sub,
            false));
    m.put(
        summaryCard,
        m.pill(
            ic_folder_open,
            "Browse",
            m.accent,
            m.onAccent,
            () -> {
              File dest = folderCursor;
              screen.close();
              m.openDir(dest);
            }),
        WRAP,
        WRAP,
        0);

    m.gap(body, 12);
    if (stats.isEmpty()) {
      m.hint(body, "No files found inside this folder.");
      return;
    }

    long maxBytes = Math.max(1L, stats.get(0).bytes);
    int limit = Math.min(80, stats.size());
    for (int i = 0; i < limit; i++) {
      FolderStat fs = stats.get(i);
      int pos = limit == 1 ? 3 : i == 0 ? 1 : i == limit - 1 ? 2 : 0;
      folderUsageRow(
          fs,
          maxBytes,
          pos,
          () -> {
            if (fs.isDirectory) {
              folderCursor = fs.folder;
              scroll.scrollTo(0, 0);
              renderBody();
            } else {
              screen.close();
              m.open(fs.folder);
            }
          });
      if (i + 1 < limit) m.gap(body, 4);
    }
  }

  private void legendCell(LinearLayout row, int kind, int[] colors) {
    LinearLayout cell = m.put(row, m.row(), 0, WRAP, 1);
    cell.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(cell, 10, 8);
    View dot = m.put(cell, new View(m), 10, 10, 0);
    dot.setBackground(m.shape(colors[kind], 5));
    m.gap(cell, 8);
    LinearLayout info = m.put(cell, m.col(), 0, WRAP, 1);
    m.add(info, m.one(m.kinds[kind], 13, m.fg, true));
    m.add(
        info,
        m.one(
            m.size(data.bytes[kind]) + " · " + data.counts[kind],
            11,
            m.sub,
            false));
    if (volumeRoot.equals(m.root) && kind < 6) {
      m.touch(
          cell,
          m.raised,
          14,
          () -> {
            screen.close();
            m.category = kind;
            m.go(4);
          });
    } else {
      cell.setBackground(m.shape(m.raised, 14));
    }
  }

  private void legendStaticCell(LinearLayout row, String title, String val, int swatch) {
    LinearLayout cell = m.put(row, m.row(), 0, WRAP, 1);
    cell.setGravity(Gravity.CENTER_VERTICAL);
    cell.setBackground(m.shape(m.raised, 14));
    m.pad(cell, 10, 8);
    View dot = m.put(cell, new View(m), 10, 10, 0);
    dot.setBackground(m.shape(swatch, 5));
    m.gap(cell, 8);
    LinearLayout info = m.put(cell, m.col(), 0, WRAP, 1);
    m.add(info, m.one(title, 13, m.fg, true));
    m.add(info, m.one(val, 11, m.sub, false));
  }

  private void cleanupCard(
      int iconRes, String title, String subtitle, String metric, int pos, Runnable onClick) {
    LinearLayout row = m.add(body, m.row());
    row.setGravity(Gravity.CENTER_VERTICAL);
    m.pad(row, 14, 13);

    ImageView icon = m.put(row, m.icon(iconRes, m.accent), 40, 40, 0);
    icon.setBackground(m.shape(m.chip, 13));
    m.pad(icon, 9, 9);
    m.gap(row, 12);

    LinearLayout text = m.put(row, m.col(), 0, WRAP, 1);
    m.add(text, m.one(title, 15, m.fg, true));
    m.gap(text, 2);
    TextView sub = m.add(text, m.label(subtitle, 12, m.sub, false));
    sub.setMaxLines(2);
    sub.setEllipsize(TextUtils.TruncateAt.END);

    m.gap(row, 8);
    TextView badge = m.one(metric, 12, m.accent, true);
    m.put(row, badge, WRAP, WRAP, 0);
    m.gap(row, 4);
    m.put(row, m.icon(ic_chevron_right, m.sub), 18, 18, 0);

    GradientDrawable bg = groupedBg(pos);
    row.setBackground(bg);
    row.setForeground(
        new RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x16000000), null, bg));
    row.setOnClickListener(v -> onClick.run());
  }

  private void folderUsageRow(FolderStat fs, long maxBytes, int pos, Runnable onClick) {
    LinearLayout card = m.add(body, m.col());
    m.pad(card, 14, 12);
    GradientDrawable bg = groupedBg(pos);
    card.setBackground(bg);
    card.setForeground(
        new RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x26ffffff : 0x16000000), null, bg));

    LinearLayout top = m.add(card, m.row());
    top.setGravity(Gravity.CENTER_VERTICAL);
    m.put(
        top,
        m.icon(
            fs.isDirectory ? ic_folder_fill : FileIcons.symbol(fs.folder, m.symbols[fs.kind]),
            fs.isDirectory ? m.accent : m.sub),
        22,
        22,
        0);
    m.gap(top, 10);
    TextView name = m.put(top, m.one(fs.name, 15, m.fg, true), 0, WRAP, 1);
    name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    m.gap(top, 8);
    m.put(top, m.one(m.size(fs.bytes), 13, m.accent, true), WRAP, WRAP, 0);
    if (fs.isDirectory) {
      m.gap(top, 4);
      m.put(top, m.icon(ic_chevron_right, m.sub), 18, 18, 0);
    }

    m.gap(card, 7);
    float ratio = Math.max(0.02f, Math.min(1f, fs.bytes / (float) maxBytes));
    m.put(card, new UsageBar(ratio), MATCH, 6, 0);

    if (fs.isDirectory) {
      m.gap(card, 4);
      m.add(
          card,
          m.one(
              fs.fileCount + (fs.fileCount == 1 ? " file" : " files"),
              11,
              m.sub,
              false));
    }
    card.setOnClickListener(v -> onClick.run());
  }

  private void sectionHeader(String title) {
    m.gap(body, 16);
    TextView tv = m.add(body, m.label(title, 16, m.accent, true));
    m.pad(tv, 4, 4);
    m.gap(body, 6);
  }

  private GradientDrawable groupedBg(int position) {
    float t = m.dp((position & 1) > 0 ? 22 : 8);
    float b = m.dp((position & 2) > 0 ? 22 : 8);
    GradientDrawable bg = m.shape(m.panel, 0);
    bg.setCornerRadii(new float[] {t, t, t, t, b, b, b, b});
    return bg;
  }

  private static final class FolderStat {
    final File folder;
    final String name;
    final boolean isDirectory;
    final int kind;
    long bytes;
    int fileCount;

    FolderStat(File folder, String name, boolean isDirectory, int kind) {
      this.folder = folder;
      this.name = name;
      this.isDirectory = isDirectory;
      this.kind = kind;
    }
  }

  private List<FolderStat> computeFolderStats(File parent) {
    if (data == null) return Collections.emptyList();
    String prefix =
        volumeRoot.equals(parent)
            ? ""
            : parent.getPath().substring(volumeRoot.getPath().length() + 1) + "/";
    Map<String, FolderStat> buckets = new HashMap<>();
    for (SearchIndex.Item item : data.index.items) {
      if (item.kind < 0) continue; // Only aggregate file sizes
      if (!item.path.startsWith(prefix)) continue;
      int slash = item.path.indexOf('/', prefix.length());
      if (slash >= 0) {
        String childName = item.path.substring(prefix.length(), slash);
        FolderStat st =
            buckets.computeIfAbsent(
                "d:" + childName,
                k -> new FolderStat(new File(parent, childName), childName, true, -1));
        st.bytes += item.size;
        st.fileCount++;
      } else if (!volumeRoot.equals(parent)) {
        String fileName = item.path.substring(prefix.length());
        FolderStat st =
            buckets.computeIfAbsent(
                "f:" + fileName,
                k -> new FolderStat(new File(parent, fileName), fileName, false, item.kind));
        st.bytes += item.size;
        st.fileCount = 1;
      }
    }
    List<FolderStat> list = new ArrayList<>(buckets.values());
    list.sort(
        Comparator.<FolderStat>comparingLong(s -> s.bytes)
            .reversed()
            .thenComparing(s -> s.name, String.CASE_INSENSITIVE_ORDER));
    return list;
  }

  private final class BreakdownBar extends View {
    final long[] catBytes;
    final long sysBytes, freeBytes, total;
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path clip = new Path();
    final RectF rect = new RectF();

    BreakdownBar(long[] catBytes, long sysBytes, long freeBytes) {
      super(m);
      this.catBytes = catBytes.clone();
      this.sysBytes = sysBytes;
      this.freeBytes = freeBytes;
      long sum = sysBytes + freeBytes;
      for (long b : catBytes) sum += b;
      this.total = Math.max(1L, sum);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      int w = getWidth(), h = getHeight();
      if (w <= 0 || h <= 0) return;
      rect.set(0, 0, w, h);
      clip.rewind();
      float r = h / 2f;
      clip.addRoundRect(rect, r, r, Path.Direction.CW);
      canvas.save();
      canvas.clipPath(clip);

      paint.setColor(m.raised);
      canvas.drawRect(rect, paint);

      int[] colors = palette();
      float x = 0f;
      float gapPx = m.dp(1.5f);
      for (int i = 0; i < catBytes.length; i++) {
        if (catBytes[i] <= 0) continue;
        float segW = Math.max(m.dp(3), (catBytes[i] / (float) total) * w);
        paint.setColor(colors[i]);
        canvas.drawRect(x, 0, Math.min(w, x + segW - gapPx), h, paint);
        x += segW;
      }
      if (sysBytes > 0 && x < w) {
        float segW = Math.max(m.dp(3), (sysBytes / (float) total) * w);
        paint.setColor(m.line);
        canvas.drawRect(x, 0, Math.min(w, x + segW - gapPx), h, paint);
      }
      canvas.restore();
    }
  }

  private final class UsageBar extends View {
    final float fraction;
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF rect = new RectF();

    UsageBar(float fraction) {
      super(m);
      this.fraction = fraction;
    }

    @Override
    protected void onDraw(Canvas canvas) {
      int w = getWidth(), h = getHeight();
      if (w <= 0 || h <= 0) return;
      float r = h / 2f;
      rect.set(0, 0, w, h);
      paint.setColor(m.raised);
      canvas.drawRoundRect(rect, r, r, paint);
      rect.set(0, 0, Math.max(h, w * fraction), h);
      paint.setColor(m.accent);
      canvas.drawRoundRect(rect, r, r, paint);
    }
  }
}
