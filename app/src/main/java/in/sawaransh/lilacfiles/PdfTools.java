package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.*;
import android.os.ParcelFileDescriptor;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;

/**
 * Full-screen visual PDF Toolbox built on Android's native PdfRenderer and PdfDocument.
 * Provides an intuitive, zero-dependency workflow for:
 * - Visual page organization, rotation, reordering, extraction & splitting
 * - Multi-folder visual PDF merging with drag/button reordering
 * - Live-page interactive signature placement & resizing with ink colors
 * - Live-preview watermarks & customizable page numbering
 * - PDF size reduction (DPI + JPEG stream optimization + optional grayscale)
 * - Visual Images-to-PDF builder & PDF-to-Images (PNG/JPEG) exporter
 */
final class PdfTools {
  private static final int A4_W = 595;
  private static final int A4_H = 842;

  /** Launch the standalone PDF Toolbox hub (e.g. from Toolbox tab or Sidebar). */
  static void hub(Main m) {
    WorkspaceScreen ws = new WorkspaceScreen(m, "PDF Toolbox", null);
    renderHub(m, ws);
  }

  /** Launch PDF Studio pre-loaded with a specific PDF file. */
  static void open(Main m, File pdf) {
    open(m, pdf, 0);
  }

  /** Launch PDF Studio pre-loaded with a specific PDF file and active reader page index. */
  static void open(Main m, File pdf, int initialPage) {
    if (pdf == null || !pdf.isFile()) {
      hub(m);
      return;
    }
    WorkspaceScreen ws = new WorkspaceScreen(m, "PDF Toolbox", null);
    renderPdfStudio(m, ws, pdf, Math.max(0, initialPage), null);
  }

  /** Launch visual Images-to-PDF workspace pre-populated with selected images. */
  static void imagesToPdf(Main m, List<File> images) {
    WorkspaceScreen ws = new WorkspaceScreen(m, "Images to PDF", null);
    renderImagesToPdf(m, ws, images == null ? Collections.emptyList() : images, null);
  }

  /** Launch visual Merge PDFs workspace pre-populated with selected PDFs. */
  static void mergePdfs(Main m, List<File> pdfs) {
    WorkspaceScreen ws = new WorkspaceScreen(m, "Merge PDFs", null);
    renderMerger(m, ws, pdfs == null ? Collections.emptyList() : pdfs, null);
  }

  /** Launch Export Pages to Images workspace for a PDF. */
  static void toImages(Main m, File pdf) {
    WorkspaceScreen ws = new WorkspaceScreen(m, "PDF to Images", null);
    renderExportImages(m, ws, pdf, null);
  }

  // ============================================================================================
  // 1. STANDALONE HUB & FILE PICKERS
  // ============================================================================================

  private static void renderHub(Main m, WorkspaceScreen ws) {
    ws.setTitle("PDF Toolbox");
    ws.onBack = null;
    ws.content.removeAllViews();

    ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 16, 8);
    sc.addView(body);

    m.add(
        body,
        m.label(
            "Pick a tool below or tap any PDF on your device to edit, sign, split, merge, or compress.",
            13,
            m.sub,
            false));
    m.gap(body, 12);

    Object[][] toolDefs = {
      {
        ic_split_scene,
        "Organize & Split",
        "Reorder, rotate, remove or split pages visually",
        (Runnable)
            () ->
                pickSinglePdf(
                    m,
                    ws,
                    "Choose PDF to organize",
                    f -> renderOrganizer(m, ws, f, () -> renderHub(m, ws)))
      },
      {
        ic_article_fill,
        "Merge PDFs",
        "Combine multiple PDFs from any folder",
        (Runnable) () -> renderMerger(m, ws, Collections.emptyList(), () -> renderHub(m, ws))
      },
      {
        ic_brush,
        "Sign PDF",
        "Draw & drag your signature onto any page",
        (Runnable)
            () ->
                pickSinglePdf(
                    m,
                    ws,
                    "Choose PDF to sign",
                    f -> renderSigner(m, ws, f, 0, () -> renderHub(m, ws)))
      },
      {
        ic_edit,
        "Watermark & Numbers",
        "Live-preview text stamps & page numbering",
        (Runnable)
            () ->
                pickSinglePdf(
                    m,
                    ws,
                    "Choose PDF to stamp",
                    f -> renderWatermark(m, ws, f, () -> renderHub(m, ws)))
      },
      {
        ic_compress,
        "Reduce PDF Size",
        "Shrink large or scanned PDFs for sharing",
        (Runnable)
            () ->
                pickSinglePdf(
                    m,
                    ws,
                    "Choose PDF to compress",
                    f -> renderCompressor(m, ws, f, () -> renderHub(m, ws)))
      },
      {
        ic_photo_library,
        "Images to PDF",
        "Turn photos & scans into a clean PDF",
        (Runnable) () -> renderImagesToPdf(m, ws, Collections.emptyList(), () -> renderHub(m, ws))
      },
      {
        ic_image_fill,
        "PDF to Images",
        "Export pages as crisp PNG or JPEG images",
        (Runnable)
            () ->
                pickSinglePdf(
                    m,
                    ws,
                    "Choose PDF to export",
                    f -> renderExportImages(m, ws, f, () -> renderHub(m, ws)))
      }
    };

    for (int i = 0; i < toolDefs.length; i += 2) {
      LinearLayout row = m.add(body, m.row());
      row.setBaselineAligned(false);
      addHubTile(
          m,
          row,
          (int) toolDefs[i][0],
          (String) toolDefs[i][1],
          (String) toolDefs[i][2],
          (Runnable) toolDefs[i][3]);
      m.gap(row, 10);
      if (i + 1 < toolDefs.length) {
        addHubTile(
            m,
            row,
            (int) toolDefs[i + 1][0],
            (String) toolDefs[i + 1][1],
            (String) toolDefs[i + 1][2],
            (Runnable) toolDefs[i + 1][3]);
      } else {
        m.put(row, new View(m), 0, 1, 1);
      }
      m.gap(body, 10);
    }

    m.gap(body, 8);
    m.add(body, m.one("PDFs on this device", 16, m.fg, true));
    m.gap(body, 8);
    LinearLayout pdfList = m.add(body, m.col());
    EditText filterBox =
        ws.searchBar(
            body,
            "Filter PDFs by name…",
            q -> {});
    // Move searchBar right above pdfList
    body.removeView(filterBox.getParent() instanceof View ? (View) filterBox.getParent() : filterBox);
    int listIdx = body.indexOfChild(pdfList);
    View searchWrap = (View) filterBox.getParent();
    body.addView(searchWrap, listIdx);
    m.gap(body, 6);
    body.removeView(pdfList);
    body.addView(pdfList);

    populatePdfDiscoveryList(
        m,
        ws,
        pdfList,
        filterBox,
        f -> renderPdfStudio(m, ws, f, 0, () -> renderHub(m, ws)));
    ws.reveal(ws.content, 0);
  }

  private static void addHubTile(
      Main m, LinearLayout row, int icon, String title, String desc, Runnable click) {
    LinearLayout card = m.put(row, m.col(), 0, WRAP, 1);
    m.pad(card, 14, 14);
    ImageView ic = m.put(card, m.icon(icon, m.onChip), 40, 40, 0);
    ic.setBackground(m.shape(m.chip, 14));
    m.pad(ic, 9, 9);
    m.gap(card, 10);
    m.add(card, m.one(title, 15, m.fg, true));
    m.gap(card, 3);
    TextView sub = m.add(card, m.label(desc, 12, m.sub, false));
    sub.setMinLines(2);
    m.touch(card, m.panel, 22, click);
    Motion.press(card, .97f);
  }

  private static void pickSinglePdf(
      Main m,
      WorkspaceScreen ws,
      String heading,
      java.util.function.Consumer<File> onPicked) {
    Runnable prevBack = ws.onBack != null ? ws.onBack : () -> renderHub(m, ws);
    ws.setTitle(heading);
    ws.onBack = prevBack;
    ws.content.removeAllViews();

    LinearLayout top = m.add(ws.content, m.col());
    m.pad(top, 16, 6);
    LinearLayout listHolder = m.col();
    EditText search = ws.searchBar(top, "Search PDF files…", q -> {});
    m.gap(top, 6);

    ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    m.pad(listHolder, 16, 6);
    sc.addView(listHolder);

    populatePdfDiscoveryList(m, ws, listHolder, search, onPicked);
    ws.reveal(ws.content, 1);
  }

  private static void populatePdfDiscoveryList(
      Main m,
      WorkspaceScreen ws,
      LinearLayout holder,
      EditText searchInput,
      java.util.function.Consumer<File> onSelect) {
    TextView loading = m.add(holder, m.label("Scanning PDFs…", 14, m.sub, false));
    m.pad(loading, 6, 12);
    List<File> allPdfs = new ArrayList<>();

    Runnable renderFiltered =
        () -> {
          String q = searchInput.getText().toString().trim().toLowerCase(Locale.ROOT);
          holder.removeAllViews();
          int shown = 0;
          for (File f : allPdfs) {
            if (!q.isEmpty() && !f.getName().toLowerCase(Locale.ROOT).contains(q)) continue;
            if (++shown > 80) break;
            addFilePickerRow(m, holder, f, ic_picture_as_pdf_fill, () -> onSelect.accept(f));
            m.gap(holder, 6);
          }
          if (shown == 0) {
            m.add(
                holder,
                m.label(
                    allPdfs.isEmpty() ? "No PDF files found on storage." : "No matching PDF files.",
                    14,
                    m.sub,
                    false));
          }
        };

    searchInput.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(Editable e) {
            if (!allPdfs.isEmpty()) renderFiltered.run();
          }
        });

    m.scan.execute(
        () -> {
          List<File> found = discoverFilesByExt(m, Collections.singleton("pdf"), 250);
          m.ui.post(
              () -> {
                if (!ws.dialog.isShowing()) return;
                allPdfs.clear();
                allPdfs.addAll(found);
                renderFiltered.run();
              });
        });
  }

  private static void showMultiFilePickerSheet(
      Main m,
      String title,
      Set<String> exts,
      int fallbackIcon,
      Set<File> alreadyQueued,
      java.util.function.Consumer<List<File>> onAdd) {
    LinearLayout box = m.sheet(title);
    android.app.Dialog sheetDialog = m.dialog;
    EditText filter = styledField(m, box, "Search files…");
    m.gap(box, 8);

    Set<File> picked = new LinkedHashSet<>();
    TextView addBtnLabel = m.one("Add selected", 14, m.onAccent, true);
    LinearLayout addBtn = m.row();
    m.pad(addBtn, 18, 12);
    addBtn.setMinimumHeight(m.dp(48));
    addBtn.setGravity(Gravity.CENTER);
    m.put(addBtn, m.icon(ic_add, m.onAccent), 20, 20, 0);
    m.gap(addBtn, 8);
    addBtn.addView(addBtnLabel);

    LinearLayout listCol = m.add(box, m.col());
    TextView status = m.add(listCol, m.label("Finding files…", 14, m.sub, false));
    m.pad(status, 8, 12);
    m.gap(box, 10);
    m.add(box, addBtn);
    m.touch(
        addBtn,
        m.accent,
        24,
        () -> {
          if (picked.isEmpty()) {
            m.toast("Tap one or more files first");
            return;
          }
          List<File> res = new ArrayList<>(picked);
          m.close();
          onAdd.accept(res);
        });

    List<File> candidates = new ArrayList<>();
    Runnable renderRows =
        new Runnable() {
          @Override
          public void run() {
            String q = filter.getText().toString().trim().toLowerCase(Locale.ROOT);
            listCol.removeAllViews();
            int shown = 0;
            for (File f : candidates) {
              if (alreadyQueued.contains(f)) continue;
              if (!q.isEmpty() && !f.getName().toLowerCase(Locale.ROOT).contains(q)) continue;
              if (++shown > 60) break;
              boolean on = picked.contains(f);
              LinearLayout r = m.add(listCol, m.row());
              m.pad(r, 12, 10);
              m.put(
                  r,
                  m.icon(
                      on ? ic_check_circle_fill : ic_radio_button_unchecked,
                      on ? m.accent : m.sub),
                  22,
                  22,
                  0);
              m.gap(r, 10);
              ImageView thumb = m.put(r, m.icon(fallbackIcon, m.accent), 36, 36, 0);
              thumb.setClipToOutline(true);
              thumb.setBackground(m.shape(m.raised, 10));
              m.pad(thumb, 6, 6);
              m.thumb(thumb, f, Disk.fileKind(f), f.lastModified(), f.length());
              m.gap(r, 10);
              LinearLayout meta = m.put(r, m.col(), 0, WRAP, 1);
              m.add(meta, m.one(f.getName(), 14, m.fg, true));
              File parent = f.getParentFile();
              m.add(
                  meta,
                  m.one(
                      m.size(f.length()) + (parent != null ? "  ·  " + m.title(parent) : ""),
                      12,
                      m.sub,
                      false));
              m.touch(
                  r,
                  on ? m.chip : m.raised,
                  16,
                  () -> {
                    if (!picked.add(f)) picked.remove(f);
                    addBtnLabel.setText(
                        picked.isEmpty() ? "Add selected" : "Add " + picked.size() + " selected");
                    run();
                  });
              m.gap(listCol, 5);
            }
            if (shown == 0) {
              m.hint(listCol, "No matching files found.");
            }
          }
        };

    filter.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(Editable e) {
            if (!candidates.isEmpty()) renderRows.run();
          }
        });

    m.scan.execute(
        () -> {
          List<File> found = discoverFilesByExt(m, exts, 250);
          m.ui.post(
              () -> {
                if (m.dialog != sheetDialog) return;
                candidates.clear();
                candidates.addAll(found);
                renderRows.run();
              });
        });
  }

  private static void addFilePickerRow(
      Main m, LinearLayout parent, File f, int iconRes, Runnable click) {
    LinearLayout row = m.add(parent, m.row());
    m.pad(row, 12, 10);
    ImageView thumb = m.put(row, m.icon(iconRes, m.accent), 42, 42, 0);
    thumb.setBackground(m.shape(m.raised, 12));
    thumb.setClipToOutline(true);
    m.pad(thumb, 8, 8);
    m.thumb(thumb, f, Disk.fileKind(f), f.lastModified(), f.length());
    m.gap(row, 12);
    LinearLayout col = m.put(row, m.col(), 0, WRAP, 1);
    TextView title = m.add(col, m.one(f.getName(), 15, m.fg, true));
    title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    m.gap(col, 2);
    File p = f.getParentFile();
    m.add(
        col,
        m.one(
            m.size(f.length()) + (p != null ? "  ·  " + m.volumes.relative(p) : ""),
            12,
            m.sub,
            false));
    m.put(row, m.icon(ic_chevron_right, m.sub), 20, 20, 0);
    m.touch(row, m.panel, 18, click);
    Motion.press(row, .98f);
  }

  private static List<File> discoverFilesByExt(Main m, Set<String> exts, int maxCount) {
    PriorityQueue<File> newest =
        new PriorityQueue<>(maxCount + 1, Comparator.comparingLong(File::lastModified));
    Set<String> seen = new HashSet<>();
    List<File> roots = new ArrayList<>();
    if (m.page == 1 && m.valid(m.dir) && m.dir.isDirectory()) roots.add(m.dir);
    for (File base : m.volumes.roots()) {
      for (String sub :
          new String[] {
            "Download",
            "Downloads",
            "Documents",
            "DCIM",
            "Pictures",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images",
            "WhatsApp/Media/WhatsApp Documents",
            "Telegram/Telegram Documents"
          }) {
        File d = new File(base, sub);
        if (d.isDirectory()) roots.add(d);
      }
      roots.add(base);
    }
    int[] scanned = {0};
    for (File dir : roots) {
      if (scanned[0] > 6000) break;
      scanExtBounded(dir, 0, dir.equals(m.root) ? 2 : 3, exts, newest, maxCount, seen, scanned);
    }
    List<File> sorted = new ArrayList<>(newest);
    sorted.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
    return sorted;
  }

  private static void scanExtBounded(
      File dir,
      int depth,
      int maxDepth,
      Set<String> exts,
      PriorityQueue<File> top,
      int cap,
      Set<String> seen,
      int[] scanned) {
    if (depth > maxDepth || scanned[0] > 6000 || Thread.currentThread().isInterrupted()) return;
    try (DirectoryStream<java.nio.file.Path> ds = Files.newDirectoryStream(dir.toPath())) {
      for (java.nio.file.Path p : ds) {
        if (++scanned[0] > 6000) break;
        File f = p.toFile();
        String n = f.getName();
        if (n.startsWith(".") || n.equalsIgnoreCase(Disk.BIN)) continue;
        if (depth == 0 && n.equals("Android")) continue;
        try {
          BasicFileAttributes a =
              Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
          if (a.isDirectory()) {
            scanExtBounded(f, depth + 1, maxDepth, exts, top, cap, seen, scanned);
          } else if (a.isRegularFile() && a.size() > 0 && exts.contains(Disk.ext(f))) {
            if (seen.add(f.getPath())) {
              if (top.size() < cap) top.offer(f);
              else if (a.lastModifiedTime().toMillis() > top.peek().lastModified()) {
                top.poll();
                top.offer(f);
              }
            }
          }
        } catch (IOException | SecurityException ignored) {
        }
      }
    } catch (IOException | DirectoryIteratorException | SecurityException ignored) {
    }
  }

  // ============================================================================================
  // 2. SINGLE-PDF STUDIO OVERVIEW
  // ============================================================================================

  private static void renderPdfStudio(
      Main m, WorkspaceScreen ws, File pdf, int activePage, Runnable backTo) {
    ws.setTitle("PDF Toolbox");
    ws.onBack = backTo;
    ws.content.removeAllViews();

    ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 16, 8);
    sc.addView(body);

    // Header summary card with live page-1 preview & page count
    LinearLayout hero = ws.card(body);
    LinearLayout heroRow = m.add(hero, m.row());
    ImageView previewImg = m.put(heroRow, m.icon(ic_picture_as_pdf_fill, m.accent), 62, 80, 0);
    previewImg.setBackground(m.shape(m.raised, 12));
    previewImg.setClipToOutline(true);
    previewImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
    m.gap(heroRow, 14);
    LinearLayout info = m.put(heroRow, m.col(), 0, WRAP, 1);
    TextView nameView = m.add(info, m.label(pdf.getName(), 16, m.fg, true));
    nameView.setMaxLines(2);
    nameView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    m.gap(info, 4);
    TextView metaView = m.add(info, m.one(m.size(pdf.length()) + "  ·  Loading pages…", 13, m.sub, false));
    m.gap(info, 8);
    LinearLayout openReaderBtn =
        m.pill(
            ic_open_in_new,
            "Read PDF",
            m.chip,
            m.onChip,
            () -> {
              ws.close();
              m.viewers.preview(pdf, activePage);
            });
    m.pad(openReaderBtn, 14, 8);
    openReaderBtn.setMinimumHeight(m.dp(38));
    info.addView(openReaderBtn, new LinearLayout.LayoutParams(WRAP, WRAP));

    m.images.execute(
        () -> {
          int pages = 0;
          Bitmap cover = null;
          try (ParcelFileDescriptor pfd =
                  ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
              PdfRenderer renderer = new PdfRenderer(pfd)) {
            pages = renderer.getPageCount();
            if (pages > 0) cover = renderPageThumb(renderer, Math.min(activePage, pages - 1), 220);
          } catch (Exception ignored) {
          }
          final int pageTotal = pages;
          final Bitmap bmp = cover;
          m.ui.post(
              () -> {
                if (!ws.dialog.isShowing()) return;
                if (pageTotal > 0) {
                  metaView.setText(
                      pageTotal + (pageTotal == 1 ? " page" : " pages") + "  ·  " + m.size(pdf.length()));
                } else {
                  metaView.setText(m.size(pdf.length()) + "  ·  Protected or unreadable PDF");
                }
                if (bmp != null) {
                  previewImg.setColorFilter(null);
                  previewImg.setPadding(0, 0, 0, 0);
                  previewImg.setImageBitmap(bmp);
                }
              });
        });

    m.gap(body, 14);
    m.add(body, m.one("Tools for this PDF", 15, m.fg, true));
    m.gap(body, 8);

    Runnable returnHere = () -> renderPdfStudio(m, ws, pdf, activePage, backTo);
    addStudioActionRow(
        m,
        body,
        ic_split_scene,
        "Organize, Split & Extract Pages",
        "Visual page grid to reorder, rotate, delete, or split pages into separate PDFs",
        () -> renderOrganizer(m, ws, pdf, returnHere));
    addStudioActionRow(
        m,
        body,
        ic_brush,
        "Sign PDF",
        "Draw your signature and drag or resize it directly onto page " + (activePage + 1),
        () -> renderSigner(m, ws, pdf, activePage, returnHere));
    addStudioActionRow(
        m,
        body,
        ic_edit,
        "Watermark & Page Numbers",
        "Live page preview with customizable text stamps and page numbering",
        () -> renderWatermark(m, ws, pdf, returnHere));
    addStudioActionRow(
        m,
        body,
        ic_compress,
        "Reduce PDF Size",
        "Compress high-resolution or scanned pages with size estimation",
        () -> renderCompressor(m, ws, pdf, returnHere));
    addStudioActionRow(
        m,
        body,
        ic_article_fill,
        "Merge with Other PDFs",
        "Combine this PDF with documents from any folder in your chosen order",
        () -> renderMerger(m, ws, Collections.singletonList(pdf), returnHere));
    addStudioActionRow(
        m,
        body,
        ic_image_fill,
        "Export Pages as Images",
        "Save all or selected pages as crisp PNG or compact JPEG images",
        () -> renderExportImages(m, ws, pdf, returnHere));

    ws.reveal(ws.content, 0);
  }

  private static void addStudioActionRow(
      Main m, LinearLayout parent, int icon, String title, String desc, Runnable click) {
    LinearLayout card = m.add(parent, m.row());
    m.pad(card, 14, 13);
    ImageView ic = m.put(card, m.icon(icon, m.onChip), 42, 42, 0);
    ic.setBackground(m.shape(m.chip, 14));
    m.pad(ic, 10, 10);
    m.gap(card, 13);
    LinearLayout txt = m.put(card, m.col(), 0, WRAP, 1);
    m.add(txt, m.one(title, 15, m.fg, true));
    m.gap(txt, 2);
    m.add(txt, m.label(desc, 12, m.sub, false));
    m.gap(card, 8);
    m.put(card, m.icon(ic_chevron_right, m.sub), 20, 20, 0);
    m.touch(card, m.panel, 20, click);
    Motion.press(card, .98f);
    m.gap(parent, 8);
  }

  // ============================================================================================
  // 3. VISUAL PAGE ORGANIZER, REORDER, ROTATE & SPLIT
  // ============================================================================================

  private static final class PageSlot {
    final int sourceIndex; // 0-based original page
    int rotation = 0; // 0, 90, 180, 270
    boolean selected = true;
    Bitmap thumb;

    PageSlot(int sourceIndex) {
      this.sourceIndex = sourceIndex;
    }
  }

  private static void renderOrganizer(Main m, WorkspaceScreen ws, File pdf, Runnable backTo) {
    ws.setTitle("Organize & Split");
    ws.onBack = backTo;
    ws.content.removeAllViews();

    List<PageSlot> slots = new ArrayList<>();
    int[] mode = {0}; // 0 = Save combined PDF of checked pages, 1 = Split checked into separate PDFs

    ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 14, 6);
    sc.addView(body);

    // Output mode tabs
    LinearLayout modeHolder = m.add(body, m.col());
    m.gap(body, 10);

    // Quick selection chips
    LinearLayout quickBar = m.add(body, m.row());
    TextView countBadge = m.put(quickBar, m.one("Loading…", 13, m.accent, true), 0, WRAP, 1);

    LinearLayout gridHost = m.add(body, m.col());
    m.gap(body, 12);

    // Output name card
    LinearLayout outCard = ws.card(body);
    TextView outTitle = m.add(outCard, m.one("Output PDF name", 13, m.sub, true));
    m.gap(outCard, 6);
    EditText outName =
        ws.inputField(outCard, "File or folder name", stripExt(pdf.getName()) + " edited.pdf", false);

    // Sticky bottom action bar
    LinearLayout bottom = m.add(ws.content, m.row());
    m.pad(bottom, 16, 10);
    TextView primaryBtnText = m.one("Save PDF", 15, m.onAccent, true);
    LinearLayout primaryBtn = m.put(bottom, m.row(), MATCH, 50, 0);
    primaryBtn.setGravity(Gravity.CENTER);
    m.put(primaryBtn, m.icon(ic_check, m.onAccent), 20, 20, 0);
    m.gap(primaryBtn, 8);
    primaryBtn.addView(primaryBtnText);

    Runnable rebuildGrid =
        new Runnable() {
          @Override
          public void run() {
            modeHolder.removeAllViews();
            ws.segmentedTabs(
                modeHolder,
                new String[] {"Save as One PDF", "Split into Files"},
                mode[0],
                idx -> {
                  mode[0] = idx;
                  if (idx == 0) {
                    outTitle.setText("Output PDF name");
                    outName.setText(stripExt(pdf.getName()) + " edited.pdf");
                    primaryBtnText.setText("Save PDF");
                  } else {
                    outTitle.setText("Output folder name");
                    outName.setText(stripExt(pdf.getName()) + " split");
                    primaryBtnText.setText("Split Pages");
                  }
                  run();
                });

            int checked = 0;
            for (PageSlot s : slots) if (s.selected) checked++;
            countBadge.setText(checked + " of " + slots.size() + " pages included");

            gridHost.removeAllViews();
            int cols = Math.max(2, Math.min(4, m.side.contentWidth() / 170));
            for (int i = 0; i < slots.size(); i += cols) {
              LinearLayout r = m.add(gridHost, m.row());
              r.setBaselineAligned(false);
              for (int c = 0; c < cols; c++) {
                if (c > 0) m.gap(r, 8);
                int idx = i + c;
                if (idx >= slots.size()) {
                  m.put(r, new View(m), 0, 1, 1);
                  continue;
                }
                PageSlot slot = slots.get(idx);
                LinearLayout card = m.put(r, m.col(), 0, WRAP, 1);
                m.pad(card, 8, 8);
                card.setBackground(
                    m.shape(
                        slot.selected ? m.blend(m.panel, m.accent, .16f) : m.panel, 18));
                card.setAlpha(slot.selected ? 1f : .52f);

                // Top badge row: Page # + checkmark
                LinearLayout topRow = m.add(card, m.row());
                m.put(
                    topRow,
                    m.one(
                        "Page "
                            + (slot.sourceIndex + 1)
                            + (slot.rotation != 0 ? " · " + slot.rotation + "°" : ""),
                        12,
                        slot.selected ? m.fg : m.sub,
                        true),
                    0,
                    WRAP,
                    1);
                m.put(
                    topRow,
                    m.icon(
                        slot.selected ? ic_check_circle_fill : ic_radio_button_unchecked,
                        slot.selected ? m.accent : m.sub),
                    20,
                    20,
                    0);
                m.gap(card, 6);

                // Thumbnail frame
                FrameLayout thumbWrap = m.put(card, new FrameLayout(m), MATCH, 168, 0);
                thumbWrap.setBackground(m.shape(Color.WHITE, 12));
                thumbWrap.setClipToOutline(true);
                ImageView img = new ImageView(m);
                img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                if (slot.thumb != null) {
                  img.setImageBitmap(slot.thumb);
                  img.setRotation(slot.rotation);
                } else {
                  img.setImageResource(ic_picture_as_pdf);
                  img.setColorFilter(0xFF999999);
                  m.pad(img, 36, 36);
                }
                thumbWrap.addView(img, new FrameLayout.LayoutParams(MATCH, MATCH));
                m.touch(
                    card,
                    slot.selected ? m.blend(m.panel, m.accent, .16f) : m.panel,
                    18,
                    () -> {
                      slot.selected = !slot.selected;
                      run();
                    });

                m.gap(card, 6);
                // Reorder & rotate mini-toolbar
                LinearLayout tools = m.add(card, m.row());
                tools.setGravity(Gravity.CENTER);
                ImageView leftBtn =
                    m.put(tools, m.icon(ic_chevron_left, idx > 0 ? m.fg : m.line), 34, 32, 0);
                m.pad(leftBtn, 6, 5);
                if (idx > 0) {
                  m.touch(
                      leftBtn,
                      m.raised,
                      10,
                      () -> {
                        Collections.swap(slots, idx, idx - 1);
                        run();
                      });
                }
                m.gap(tools, 4);
                ImageView rotBtn = m.put(tools, m.icon(ic_rotate_right, m.fg), 34, 32, 0);
                m.pad(rotBtn, 7, 6);
                m.touch(
                    rotBtn,
                    m.raised,
                    10,
                    () -> {
                      slot.rotation = (slot.rotation + 90) % 360;
                      run();
                    });
                m.gap(tools, 4);
                ImageView rightBtn =
                    m.put(
                        tools,
                        m.icon(ic_chevron_right, idx + 1 < slots.size() ? m.fg : m.line),
                        34,
                        32,
                        0);
                m.pad(rightBtn, 6, 5);
                if (idx + 1 < slots.size()) {
                  m.touch(
                      rightBtn,
                      m.raised,
                      10,
                      () -> {
                        Collections.swap(slots, idx, idx + 1);
                        run();
                      });
                }
              }
              m.gap(gridHost, 8);
            }
          }
        };

    addMiniChip(
        m,
        quickBar,
        "All",
        () -> {
          for (PageSlot s : slots) s.selected = true;
          rebuildGrid.run();
        });
    m.gap(quickBar, 6);
    addMiniChip(
        m,
        quickBar,
        "None",
        () -> {
          for (PageSlot s : slots) s.selected = false;
          rebuildGrid.run();
        });
    m.gap(quickBar, 6);
    addMiniChip(
        m,
        quickBar,
        "Range…",
        () -> {
          m.ask(
              "Select page range (e.g. 1-4, 7)",
              "",
              spec -> {
                List<Integer> picked = parsePageSpec(spec, slots.size());
                if (picked.isEmpty()) {
                  m.toast("Enter valid page numbers between 1 and " + slots.size());
                  return;
                }
                Set<Integer> set = new HashSet<>(picked);
                for (PageSlot s : slots) s.selected = set.contains(s.sourceIndex + 1);
                rebuildGrid.run();
              });
        });

    m.touch(
        primaryBtn,
        m.accent,
        25,
        () -> {
          List<PageSlot> chosen = new ArrayList<>();
          for (PageSlot s : slots) if (s.selected) chosen.add(s);
          if (chosen.isEmpty()) {
            m.toast("Include at least one page");
            return;
          }
          String rawOut = outName.getText().toString().trim();
          if (rawOut.isEmpty()) rawOut = stripExt(pdf.getName()) + (mode[0] == 0 ? " edited.pdf" : " split");
          final String finalName = rawOut;
          final int chosenMode = mode[0];
          File folder = pdf.getParentFile();
          File[] revealTarget = {folder};
          ws.close();
          m.transfer(
              chosenMode == 0 ? "Saving PDF" : "Splitting PDF pages",
              () -> {
                try (ParcelFileDescriptor pfd =
                        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
                    PdfRenderer renderer = new PdfRenderer(pfd)) {
                  if (chosenMode == 1) {
                    File outDir = Disk.unique(folder, stripExt(finalName));
                    Disk.check(outDir.mkdirs(), "Cannot create output folder");
                    revealTarget[0] = outDir;
                    for (int i = 0; i < chosen.size(); i++) {
                      PageSlot s = chosen.get(i);
                      PdfDocument single = new PdfDocument();
                      try {
                        appendStyledPage(
                            single, renderer, s.sourceIndex, 1, s.rotation, null, null, 2.0f, 100, false);
                        File pFile =
                            new File(
                                outDir,
                                String.format(Locale.US, "page-%03d.pdf", s.sourceIndex + 1));
                        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(pFile))) {
                          single.writeTo(out);
                        }
                      } finally {
                        single.close();
                      }
                      Disk.checkpoint(1);
                    }
                    return "Split " + chosen.size() + " page(s) to " + outDir.getName();
                  } else {
                    String fn =
                        finalName.toLowerCase(Locale.ROOT).endsWith(".pdf")
                            ? finalName
                            : finalName + ".pdf";
                    File dest = Disk.unique(folder, fn);
                    PdfDocument doc = new PdfDocument();
                    try {
                      for (int i = 0; i < chosen.size(); i++) {
                        PageSlot s = chosen.get(i);
                        appendStyledPage(
                            doc, renderer, s.sourceIndex, i + 1, s.rotation, null, null, 2.0f, 100, false);
                        Disk.checkpoint(1);
                      }
                      try (OutputStream out = new BufferedOutputStream(new FileOutputStream(dest))) {
                        doc.writeTo(out);
                      }
                    } finally {
                      doc.close();
                    }
                    return "Created " + dest.getName() + " (" + chosen.size() + " pages)";
                  }
                }
              },
              () -> m.reveal(revealTarget[0]));
        });

    m.images.execute(
        () -> {
          try (ParcelFileDescriptor pfd =
                  ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
              PdfRenderer renderer = new PdfRenderer(pfd)) {
            int total = renderer.getPageCount();
            for (int i = 0; i < total; i++) slots.add(new PageSlot(i));
            m.ui.post(
                () -> {
                  if (ws.dialog.isShowing()) rebuildGrid.run();
                });
            for (int i = 0; i < total; i++) {
              if (!ws.dialog.isShowing()) return;
              Bitmap t = renderPageThumb(renderer, i, 240);
              slots.get(i).thumb = t;
              if (i % 4 == 3 || i == total - 1) {
                m.ui.post(
                    () -> {
                      if (ws.dialog.isShowing()) rebuildGrid.run();
                    });
              }
            }
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (ws.dialog.isShowing()) {
                    m.toast("Cannot read PDF: " + m.error(e));
                    if (backTo != null) backTo.run();
                  }
                });
          }
        });

    ws.reveal(ws.content, 1);
  }

  // ============================================================================================
  // 4. VISUAL MULTI-FOLDER MERGE PDFS
  // ============================================================================================

  private static void renderMerger(
      Main m, WorkspaceScreen ws, List<File> initialPdfs, Runnable backTo) {
    ws.setTitle("Merge PDFs");
    ws.onBack = backTo;
    ws.content.removeAllViews();

    List<File> queue = new ArrayList<>();
    Map<File, Integer> pageCounts = new HashMap<>();
    for (File f : initialPdfs) {
      if (f != null && f.isFile() && !queue.contains(f)) queue.add(f);
    }
    File[] destFolder = {
      !queue.isEmpty() && queue.get(0).getParentFile() != null
          ? queue.get(0).getParentFile()
          : (m.page == 1 && m.valid(m.dir) ? m.dir : m.root)
    };

    ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 16, 8);
    sc.addView(body);

    LinearLayout headerRow = m.add(body, m.row());
    TextView summaryText = m.put(headerRow, m.one("0 PDFs queued", 14, m.sub, true), 0, WRAP, 1);
    LinearLayout addMoreBtn =
        m.pill(ic_add, "Add PDFs", m.chip, m.onChip, () -> {});
    m.pad(addMoreBtn, 14, 8);
    addMoreBtn.setMinimumHeight(m.dp(40));
    headerRow.addView(addMoreBtn);
    m.gap(body, 10);

    LinearLayout queueCol = m.add(body, m.col());
    m.gap(body, 12);

    LinearLayout outCard = ws.card(body);
    m.add(outCard, m.one("Merged PDF filename", 13, m.sub, true));
    m.gap(outCard, 6);
    EditText nameField = ws.inputField(outCard, "Merged.pdf", "Merged.pdf", false);
    m.gap(outCard, 10);
    LinearLayout folderRow = m.add(outCard, m.row());
    m.pad(folderRow, 12, 10);
    m.put(folderRow, m.icon(ic_folder_open, m.accent), 20, 20, 0);
    m.gap(folderRow, 10);
    TextView folderText =
        m.put(folderRow, m.one("Save in: " + m.title(destFolder[0]), 14, m.fg, false), 0, WRAP, 1);
    m.put(folderRow, m.one("Change", 13, m.accent, true), WRAP, WRAP, 0);
    m.touch(
        folderRow,
        m.raised,
        16,
        () ->
            Folders.choose(
                m,
                "Save merged PDF in",
                "Select folder",
                picked -> {
                  destFolder[0] = picked;
                  folderText.setText("Save in: " + m.title(picked));
                }));

    LinearLayout bottom = m.add(ws.content, m.row());
    m.pad(bottom, 16, 10);
    LinearLayout mergeBtn =
        m.put(
            bottom,
            m.pill(
                ic_check,
                "Merge PDFs",
                m.accent,
                m.onAccent,
                () -> {
                  if (queue.size() < 2) {
                    m.toast("Add at least 2 PDF files to merge");
                    return;
                  }
                  String raw = nameField.getText().toString().trim();
                  if (raw.isEmpty()) raw = "Merged.pdf";
                  final String fn =
                      raw.toLowerCase(Locale.ROOT).endsWith(".pdf") ? raw : raw + ".pdf";
                  final List<File> snapshot = new ArrayList<>(queue);
                  final File outDir = destFolder[0];
                  ws.close();
                  m.transfer(
                      "Merging " + snapshot.size() + " PDFs",
                      () -> {
                        File dest = Disk.unique(outDir, fn);
                        PdfDocument doc = new PdfDocument();
                        int outPage = 1;
                        try {
                          for (File f : snapshot) {
                            try (ParcelFileDescriptor pfd =
                                    ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                                PdfRenderer renderer = new PdfRenderer(pfd)) {
                              for (int i = 0; i < renderer.getPageCount(); i++) {
                                appendStyledPage(
                                    doc, renderer, i, outPage++, 0, null, null, 2.0f, 100, false);
                                Disk.checkpoint(1);
                              }
                            }
                          }
                          try (OutputStream out =
                              new BufferedOutputStream(new FileOutputStream(dest))) {
                            doc.writeTo(out);
                          }
                        } finally {
                          doc.close();
                        }
                        return "Created " + dest.getName() + " (" + (outPage - 1) + " pages)";
                      },
                      () -> m.reveal(outDir));
                }),
            MATCH,
            50,
            0);

    Runnable renderQueue =
        new Runnable() {
          @Override
          public void run() {
            queueCol.removeAllViews();
            int totalPages = 0;
            for (File f : queue) {
              Integer pc = pageCounts.get(f);
              if (pc != null && pc > 0) totalPages += pc;
            }
            summaryText.setText(
                queue.size()
                    + (queue.size() == 1 ? " PDF" : " PDFs")
                    + (totalPages > 0 ? "  ·  " + totalPages + " total pages" : ""));

            if (queue.isEmpty()) {
              LinearLayout empty = ws.card(queueCol);
              m.add(
                  empty,
                  m.label(
                      "No PDFs added yet. Tap \"Add PDFs\" to pick 2 or more documents from any folder.",
                      14,
                      m.sub,
                      false));
              return;
            }

            for (int i = 0; i < queue.size(); i++) {
              final int idx = i;
              File f = queue.get(i);
              LinearLayout row = m.add(queueCol, m.row());
              m.pad(row, 12, 10);
              row.setBackground(m.shape(m.panel, 18));

              TextView num = m.put(row, m.one(Integer.toString(i + 1), 13, m.onChip, true), 28, 28, 0);
              num.setGravity(Gravity.CENTER);
              num.setBackground(m.shape(m.chip, 14));
              m.gap(row, 10);

              ImageView thumb = m.put(row, m.icon(ic_picture_as_pdf_fill, m.accent), 36, 44, 0);
              thumb.setBackground(m.shape(m.raised, 8));
              thumb.setClipToOutline(true);
              m.thumb(thumb, f, 3, f.lastModified(), f.length());
              m.gap(row, 10);

              LinearLayout col = m.put(row, m.col(), 0, WRAP, 1);
              m.add(col, m.one(f.getName(), 14, m.fg, true));
              Integer pc = pageCounts.get(f);
              m.add(
                  col,
                  m.one(
                      (pc != null && pc > 0 ? pc + " pages  ·  " : "") + m.size(f.length()),
                      12,
                      m.sub,
                      false));

              if (idx > 0) {
                ImageView up = m.put(row, m.icon(ic_arrow_upward, m.fg), 34, 34, 0);
                m.pad(up, 7, 7);
                m.touch(
                    up,
                    m.raised,
                    17,
                    () -> {
                      Collections.swap(queue, idx, idx - 1);
                      run();
                    });
                m.gap(row, 4);
              }
              if (idx + 1 < queue.size()) {
                ImageView dn = m.put(row, m.icon(ic_arrow_downward, m.fg), 34, 34, 0);
                m.pad(dn, 7, 7);
                m.touch(
                    dn,
                    m.raised,
                    17,
                    () -> {
                      Collections.swap(queue, idx, idx + 1);
                      run();
                    });
                m.gap(row, 4);
              }
              ImageView del = m.put(row, m.icon(ic_close, m.sub), 34, 34, 0);
              m.pad(del, 7, 7);
              m.touch(
                  del,
                  0,
                  17,
                  () -> {
                    queue.remove(idx);
                    run();
                  });
              m.gap(queueCol, 6);

              if (!pageCounts.containsKey(f)) {
                pageCounts.put(f, -1);
                m.images.execute(
                    () -> {
                      int c = readPdfPageCount(f);
                      m.ui.post(
                          () -> {
                            pageCounts.put(f, c);
                            if (ws.dialog.isShowing()) run();
                          });
                    });
              }
            }
          }
        };

    m.touch(
        addMoreBtn,
        m.chip,
        20,
        () ->
            showMultiFilePickerSheet(
                m,
                "Add PDFs to merge",
                Collections.singleton("pdf"),
                ic_picture_as_pdf_fill,
                new HashSet<>(queue),
                added -> {
                  for (File f : added) if (!queue.contains(f)) queue.add(f);
                  if (queue.size() == added.size() && !queue.isEmpty() && queue.get(0).getParentFile() != null) {
                    destFolder[0] = queue.get(0).getParentFile();
                    folderText.setText("Save in: " + m.title(destFolder[0]));
                  }
                  renderQueue.run();
                }));

    renderQueue.run();
    ws.reveal(ws.content, 1);
  }

  // ============================================================================================
  // 5. LIVE INTERACTIVE PAGE SIGNER (DRAG & RESIZE ON LIVE RENDERED PAGE!)
  // ============================================================================================

  private static void renderSigner(
      Main m, WorkspaceScreen ws, File pdf, int startPage, Runnable backTo) {
    ws.setTitle("Sign PDF");
    ws.onBack = backTo;
    ws.content.removeAllViews();

    int[] curPage = {Math.max(0, startPage)};
    int[] totalPages = {1};
    boolean[] signAllPages = {false};
    int[] inkColors = {0xFF141824, 0xFF0F4C81, 0xFFB01E28}; // Midnight Black, Royal Blue, Crimson
    String[] inkNames = {"Black", "Blue", "Red"};
    int[] inkIdx = {0};

    ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 16, 6);
    sc.addView(body);

    // Page navigation header above live page preview
    LinearLayout pageBar = m.add(body, m.row());
    pageBar.setGravity(Gravity.CENTER_VERTICAL);
    ImageView prevBtn = m.put(pageBar, m.icon(ic_chevron_left, m.fg), 38, 38, 0);
    m.pad(prevBtn, 8, 8);
    TextView pageLabel = m.put(pageBar, m.one("Page 1", 14, m.fg, true), 0, WRAP, 1);
    pageLabel.setGravity(Gravity.CENTER);
    ImageView nextBtn = m.put(pageBar, m.icon(ic_chevron_right, m.fg), 38, 38, 0);
    m.pad(nextBtn, 8, 8);
    m.gap(body, 8);

    // Live interactive PDF page + draggable/resizable signature overlay!
    LiveSignatureStage stage = new LiveSignatureStage(m);
    stage.setBackground(m.shape(m.panel, 18));
    stage.setClipToOutline(true);
    body.addView(stage, new LinearLayout.LayoutParams(MATCH, m.dp(320)));
    m.gap(body, 6);
    m.add(
        body,
        m.label(
            "Draw your signature below, then drag it anywhere on the page above or pull the corner dot to resize.",
            12,
            m.sub,
            false));
    m.gap(body, 10);

    // Signature drawing card
    LinearLayout padCard = ws.card(body);
    LinearLayout padHead = m.add(padCard, m.row());
    m.put(padHead, m.one("Your signature", 14, m.fg, true), 0, WRAP, 1);
    LinearLayout inkRow = m.put(padHead, m.row(), WRAP, WRAP, 0);
    SignaturePad sigPad = new SignaturePad(m);
    sigPad.onChanged = () -> stage.setSignatureBitmap(sigPad.empty ? null : sigPad.exportTrimmed());

    Runnable buildInkChips =
        new Runnable() {
          @Override
          public void run() {
            inkRow.removeAllViews();
            for (int i = 0; i < inkColors.length; i++) {
              final int idx = i;
              boolean on = inkIdx[0] == i;
              TextView c =
                  m.put(inkRow, m.one(inkNames[i], 12, on ? m.onAccent : m.sub, true), WRAP, 30, 0);
              c.setGravity(Gravity.CENTER);
              m.pad(c, 10, 0);
              m.touch(
                  c,
                  on ? m.accent : m.raised,
                  15,
                  () -> {
                    inkIdx[0] = idx;
                    sigPad.setInkColor(inkColors[idx]);
                    run();
                  });
              if (i + 1 < inkColors.length) m.gap(inkRow, 4);
            }
          }
        };
    buildInkChips.run();

    m.gap(padCard, 8);
    sigPad.setBackground(m.shape(Color.WHITE, 16));
    sigPad.setClipToOutline(true);
    padCard.addView(sigPad, new LinearLayout.LayoutParams(MATCH, m.dp(150)));
    m.gap(padCard, 8);
    LinearLayout padActions = m.add(padCard, m.row());
    addMiniChip(m, padActions, "Clear signature", sigPad::clear);
    m.gap(padActions, 6);
    addMiniChip(m, padActions, "Smaller", () -> stage.scaleSignature(0.82f));
    m.gap(padActions, 6);
    addMiniChip(m, padActions, "Larger", () -> stage.scaleSignature(1.22f));

    m.gap(body, 10);
    ws.switchRow(
        body,
        ic_content_copy,
        "Apply signature to every page",
        "Off places it only on the currently previewed page",
        false,
        on -> signAllPages[0] = on);

    m.gap(body, 10);
    LinearLayout outCard = ws.card(body);
    m.add(outCard, m.one("Output filename", 13, m.sub, true));
    m.gap(outCard, 6);
    EditText outName =
        ws.inputField(outCard, "Signed PDF name", stripExt(pdf.getName()) + " signed.pdf", false);

    Runnable loadPreviewPage =
        () -> {
          pageLabel.setText("Page " + (curPage[0] + 1) + " of " + totalPages[0]);
          m.images.execute(
              () -> {
                try (ParcelFileDescriptor pfd =
                        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
                    PdfRenderer renderer = new PdfRenderer(pfd)) {
                  totalPages[0] = Math.max(1, renderer.getPageCount());
                  curPage[0] = Math.max(0, Math.min(curPage[0], totalPages[0] - 1));
                  Bitmap bmp = renderPageThumb(renderer, curPage[0], 900);
                  m.ui.post(
                      () -> {
                        if (!ws.dialog.isShowing()) return;
                        pageLabel.setText("Page " + (curPage[0] + 1) + " of " + totalPages[0]);
                        stage.setPageBitmap(bmp);
                      });
                } catch (Exception ignored) {
                }
              });
        };

    m.touch(
        prevBtn,
        m.panel,
        19,
        () -> {
          if (curPage[0] > 0) {
            curPage[0]--;
            loadPreviewPage.run();
          }
        });
    m.touch(
        nextBtn,
        m.panel,
        19,
        () -> {
          if (curPage[0] + 1 < totalPages[0]) {
            curPage[0]++;
            loadPreviewPage.run();
          }
        });
    loadPreviewPage.run();

    LinearLayout bottom = m.add(ws.content, m.row());
    m.pad(bottom, 16, 10);
    m.put(
        bottom,
        m.pill(
            ic_check,
            "Save Signed PDF",
            m.accent,
            m.onAccent,
            () -> {
              if (sigPad.empty) {
                m.toast("Draw your signature first");
                return;
              }
              final Bitmap sigBmp = sigPad.exportTrimmed();
              if (sigBmp == null) {
                m.toast("Draw your signature first");
                return;
              }
              final float normX = stage.sigCenterX;
              final float normY = stage.sigCenterY;
              final float normW = stage.sigWidthFrac;
              final int targetIdx = curPage[0];
              final boolean allPages = signAllPages[0];
              String raw = outName.getText().toString().trim();
              if (raw.isEmpty()) raw = stripExt(pdf.getName()) + " signed.pdf";
              final String fn = raw.toLowerCase(Locale.ROOT).endsWith(".pdf") ? raw : raw + ".pdf";
              File folder = pdf.getParentFile();
              ws.close();
              m.transfer(
                  "Signing PDF",
                  () -> {
                    File dest = Disk.unique(folder, fn);
                    try (ParcelFileDescriptor pfd =
                            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
                        PdfRenderer renderer = new PdfRenderer(pfd)) {
                      int total = renderer.getPageCount();
                      PdfDocument doc = new PdfDocument();
                      try {
                        for (int i = 0; i < total; i++) {
                          SignatureOverlay ov =
                              (allPages || i == targetIdx)
                                  ? new SignatureOverlay(sigBmp, normX, normY, normW)
                                  : null;
                          appendStyledPage(
                              doc, renderer, i, i + 1, 0, null, ov, 2.0f, 100, false);
                          Disk.checkpoint(1);
                        }
                        try (OutputStream out =
                            new BufferedOutputStream(new FileOutputStream(dest))) {
                          doc.writeTo(out);
                        }
                      } finally {
                        doc.close();
                      }
                    } finally {
                      sigBmp.recycle();
                    }
                    return "Created " + dest.getName();
                  },
                  () -> m.reveal(folder));
            }),
        MATCH,
        50,
        0);

    ws.reveal(ws.content, 1);
  }

  // ============================================================================================
  // 6. LIVE-PREVIEW WATERMARK & PAGE NUMBERS
  // ============================================================================================

  private static final class StampConfig {
    String watermark = "";
    int wmStyle = 0; // 0 = Diagonal, 1 = Top header, 2 = Bottom footer
    int wmOpacity = 1; // 0 = Subtle, 1 = Medium, 2 = Strong
    int wmColorIdx = 0; // 0 = Slate, 1 = Red, 2 = Navy
    boolean pageNumbers = true;
    int numFormat = 0; // 0 = "1 / N", 1 = "Page 1 of N", 2 = "1"
    int numPos = 0; // 0 = Bottom Center, 1 = Bottom Right, 2 = Top Right
    int currentPage = 1;
    int totalPages = 1;
  }

  private static void renderWatermark(Main m, WorkspaceScreen ws, File pdf, Runnable backTo) {
    ws.setTitle("Watermark & Numbers");
    ws.onBack = backTo;
    ws.content.removeAllViews();

    StampConfig cfg = new StampConfig();
    Bitmap[] basePage = {null};

    ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 16, 6);
    sc.addView(body);

    // Live rendered page preview!
    ImageView livePreview = new ImageView(m);
    livePreview.setScaleType(ImageView.ScaleType.FIT_CENTER);
    livePreview.setBackground(m.shape(m.panel, 18));
    livePreview.setClipToOutline(true);
    m.pad(livePreview, 10, 10);
    body.addView(livePreview, new LinearLayout.LayoutParams(MATCH, m.dp(240)));
    m.gap(body, 12);

    Runnable refreshPreview =
        () -> {
          if (basePage[0] == null) return;
          Bitmap copy = basePage[0].copy(Bitmap.Config.ARGB_8888, true);
          Canvas c = new Canvas(copy);
          drawStampOverlay(c, copy.getWidth(), copy.getHeight(), cfg);
          livePreview.setImageBitmap(copy);
        };

    // Watermark card
    LinearLayout wmCard = ws.card(body);
    m.add(wmCard, m.one("Watermark text", 14, m.fg, true));
    m.gap(wmCard, 6);
    EditText wmField = ws.inputField(wmCard, "Optional (e.g. CONFIDENTIAL)", "", false);
    m.gap(wmCard, 8);
    LinearLayout presets = m.add(wmCard, m.row());
    for (String p : new String[] {"CONFIDENTIAL", "DRAFT", "SAMPLE", "Clear"}) {
      addMiniChip(
          m,
          presets,
          p,
          () -> wmField.setText(p.equals("Clear") ? "" : p));
      m.gap(presets, 6);
    }
    m.gap(wmCard, 10);
    LinearLayout wmStyleHost = m.add(wmCard, m.col());
    m.gap(wmCard, 8);
    LinearLayout wmOpacityHost = m.add(wmCard, m.col());
    m.gap(wmCard, 8);
    LinearLayout wmColorHost = m.add(wmCard, m.col());

    // Page numbers card
    m.gap(body, 10);
    LinearLayout numCard = ws.card(body);
    ws.switchRow(
        numCard,
        0,
        "Add page numbers",
        "Stamp sequential page numbers across the document",
        true,
        on -> {
          cfg.pageNumbers = on;
          refreshPreview.run();
        });
    m.gap(numCard, 8);
    LinearLayout numFmtHost = m.add(numCard, m.col());
    m.gap(numCard, 8);
    LinearLayout numPosHost = m.add(numCard, m.col());

    Runnable rebuildControls =
        new Runnable() {
          @Override
          public void run() {
            wmStyleHost.removeAllViews();
            ws.segmentedTabs(
                wmStyleHost,
                new String[] {"Diagonal", "Top", "Bottom"},
                cfg.wmStyle,
                i -> {
                  cfg.wmStyle = i;
                  run();
                  refreshPreview.run();
                });
            wmOpacityHost.removeAllViews();
            ws.segmentedTabs(
                wmOpacityHost,
                new String[] {"Subtle", "Medium", "Strong"},
                cfg.wmOpacity,
                i -> {
                  cfg.wmOpacity = i;
                  run();
                  refreshPreview.run();
                });
            wmColorHost.removeAllViews();
            ws.segmentedTabs(
                wmColorHost,
                new String[] {"Slate", "Red", "Blue"},
                cfg.wmColorIdx,
                i -> {
                  cfg.wmColorIdx = i;
                  run();
                  refreshPreview.run();
                });
            numFmtHost.removeAllViews();
            ws.segmentedTabs(
                numFmtHost,
                new String[] {"1 / N", "Page 1 of N", "1"},
                cfg.numFormat,
                i -> {
                  cfg.numFormat = i;
                  run();
                  refreshPreview.run();
                });
            numPosHost.removeAllViews();
            ws.segmentedTabs(
                numPosHost,
                new String[] {"Bottom Center", "Bottom Right", "Top Right"},
                cfg.numPos,
                i -> {
                  cfg.numPos = i;
                  run();
                  refreshPreview.run();
                });
          }
        };
    rebuildControls.run();

    wmField.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(Editable e) {
            cfg.watermark = e.toString().trim();
            refreshPreview.run();
          }
        });

    m.gap(body, 10);
    LinearLayout outCard = ws.card(body);
    m.add(outCard, m.one("Output filename", 13, m.sub, true));
    m.gap(outCard, 6);
    EditText outName =
        ws.inputField(outCard, "Output PDF name", stripExt(pdf.getName()) + " stamped.pdf", false);

    m.images.execute(
        () -> {
          try (ParcelFileDescriptor pfd =
                  ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
              PdfRenderer renderer = new PdfRenderer(pfd)) {
            cfg.totalPages = Math.max(1, renderer.getPageCount());
            Bitmap bmp = renderPageThumb(renderer, 0, 720);
            m.ui.post(
                () -> {
                  if (!ws.dialog.isShowing()) return;
                  basePage[0] = bmp;
                  refreshPreview.run();
                });
          } catch (Exception ignored) {
          }
        });

    LinearLayout bottom = m.add(ws.content, m.row());
    m.pad(bottom, 16, 10);
    m.put(
        bottom,
        m.pill(
            ic_check,
            "Save Stamped PDF",
            m.accent,
            m.onAccent,
            () -> {
              if (cfg.watermark.isEmpty() && !cfg.pageNumbers) {
                m.toast("Enter watermark text or enable page numbers");
                return;
              }
              String raw = outName.getText().toString().trim();
              if (raw.isEmpty()) raw = stripExt(pdf.getName()) + " stamped.pdf";
              final String fn = raw.toLowerCase(Locale.ROOT).endsWith(".pdf") ? raw : raw + ".pdf";
              File folder = pdf.getParentFile();
              ws.close();
              m.transfer(
                  "Stamping PDF",
                  () -> {
                    File dest = Disk.unique(folder, fn);
                    try (ParcelFileDescriptor pfd =
                            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
                        PdfRenderer renderer = new PdfRenderer(pfd)) {
                      int total = renderer.getPageCount();
                      cfg.totalPages = total;
                      PdfDocument doc = new PdfDocument();
                      try {
                        for (int i = 0; i < total; i++) {
                          cfg.currentPage = i + 1;
                          appendStyledPage(
                              doc, renderer, i, i + 1, 0, cfg, null, 2.0f, 100, false);
                          Disk.checkpoint(1);
                        }
                        try (OutputStream out =
                            new BufferedOutputStream(new FileOutputStream(dest))) {
                          doc.writeTo(out);
                        }
                      } finally {
                        doc.close();
                      }
                    }
                    return "Created " + dest.getName();
                  },
                  () -> m.reveal(folder));
            }),
        MATCH,
        50,
        0);

    ws.reveal(ws.content, 1);
  }

  // ============================================================================================
  // 7. REDUCE PDF SIZE / COMPRESS PDF
  // ============================================================================================

  private static void renderCompressor(Main m, WorkspaceScreen ws, File pdf, Runnable backTo) {
    ws.setTitle("Reduce PDF Size");
    ws.onBack = backTo;
    ws.content.removeAllViews();

    int[] preset = {1}; // 0 = High (150 DPI, q82), 1 = Balanced (115 DPI, q68), 2 = Compact (78 DPI, q52)
    boolean[] grayscale = {false};
    int[] pageCount = {Math.max(1, readPdfPageCount(pdf))};
    long origBytes = pdf.length();

    ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 16, 8);
    sc.addView(body);

    LinearLayout statsCard = ws.card(body);
    LinearLayout statsRow = m.add(statsCard, m.row());
    LinearLayout leftCol = m.put(statsRow, m.col(), 0, WRAP, 1);
    m.add(leftCol, m.one("Original size", 12, m.sub, false));
    m.gap(leftCol, 2);
    m.add(leftCol, m.one(m.size(origBytes), 20, m.fg, true));
    LinearLayout rightCol = m.put(statsRow, m.col(), 0, WRAP, 1);
    m.add(rightCol, m.one("Estimated new size", 12, m.sub, false));
    m.gap(rightCol, 2);
    TextView estView = m.add(rightCol, m.one("…", 20, m.accent, true));

    Runnable updateEstimate =
        () -> {
          long perPageEst =
              preset[0] == 0 ? 155_000L : preset[0] == 1 ? 82_000L : 40_000L;
          if (grayscale[0]) perPageEst = (long) (perPageEst * 0.62f);
          long rawEst = Math.min((long) (origBytes * (preset[0] == 0 ? 0.78 : preset[0] == 1 ? 0.48 : 0.28)),
              Math.max(24_000L, pageCount[0] * perPageEst));
          estView.setText("~" + m.size(rawEst));
        };
    updateEstimate.run();

    m.gap(body, 12);
    LinearLayout presetCard = ws.card(body);
    m.add(presetCard, m.one("Compression level", 14, m.fg, true));
    m.gap(presetCard, 8);
    LinearLayout presetHost = m.add(presetCard, m.col());
    TextView presetDesc =
        m.add(presetCard, m.label("", 13, m.sub, false));
    ((LinearLayout.LayoutParams) presetDesc.getLayoutParams()).topMargin = m.dp(8);

    String[] descs = {
      "High (150 DPI) · Preserves crisp text & detailed diagrams.",
      "Balanced (115 DPI) · Ideal for email attachments & uploads.",
      "Compact (78 DPI) · Maximum size reduction for large scans."
    };
    Runnable renderPresetTabs =
        new Runnable() {
          @Override
          public void run() {
            presetHost.removeAllViews();
            ws.segmentedTabs(
                presetHost,
                new String[] {"High", "Balanced", "Compact"},
                preset[0],
                i -> {
                  preset[0] = i;
                  presetDesc.setText(descs[i]);
                  updateEstimate.run();
                  run();
                });
            presetDesc.setText(descs[preset[0]]);
          }
        };
    renderPresetTabs.run();

    m.gap(body, 10);
    ws.switchRow(
        body,
        ic_contrast,
        "Grayscale mode",
        "Convert pages to black & white for even smaller scanned documents",
        false,
        on -> {
          grayscale[0] = on;
          updateEstimate.run();
        });

    m.gap(body, 10);
    LinearLayout outCard = ws.card(body);
    m.add(outCard, m.one("Save copy as", 13, m.sub, true));
    m.gap(outCard, 6);
    EditText outName =
        ws.inputField(
            outCard, "Compressed PDF name", stripExt(pdf.getName()) + " compressed.pdf", false);

    LinearLayout bottom = m.add(ws.content, m.row());
    m.pad(bottom, 16, 10);
    m.put(
        bottom,
        m.pill(
            ic_compress,
            "Save Compressed Copy",
            m.accent,
            m.onAccent,
            () -> {
              float scale = preset[0] == 0 ? (150f / 72f) : preset[0] == 1 ? (115f / 72f) : (78f / 72f);
              int jpegQ = preset[0] == 0 ? 80 : preset[0] == 1 ? 66 : 50;
              boolean gray = grayscale[0];
              String raw = outName.getText().toString().trim();
              if (raw.isEmpty()) raw = stripExt(pdf.getName()) + " compressed.pdf";
              final String fn = raw.toLowerCase(Locale.ROOT).endsWith(".pdf") ? raw : raw + ".pdf";
              File folder = pdf.getParentFile();
              ws.close();
              m.transfer(
                  "Compressing PDF",
                  () -> {
                    File dest = Disk.unique(folder, fn);
                    try (ParcelFileDescriptor pfd =
                            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
                        PdfRenderer renderer = new PdfRenderer(pfd)) {
                      int total = renderer.getPageCount();
                      PdfDocument doc = new PdfDocument();
                      try {
                        for (int i = 0; i < total; i++) {
                          appendStyledPage(
                              doc, renderer, i, i + 1, 0, null, null, scale, jpegQ, gray);
                          Disk.checkpoint(1);
                        }
                        try (OutputStream out =
                            new BufferedOutputStream(new FileOutputStream(dest))) {
                          doc.writeTo(out);
                        }
                      } finally {
                        doc.close();
                      }
                    }
                    return "Saved " + dest.getName() + " (" + m.size(dest.length()) + ")";
                  },
                  () -> m.reveal(folder));
            }),
        MATCH,
        50,
        0);

    ws.reveal(ws.content, 1);
  }

  // ============================================================================================
  // 8. VISUAL IMAGES TO PDF & PDF TO IMAGES
  // ============================================================================================

  private static void renderImagesToPdf(
      Main m, WorkspaceScreen ws, List<File> initialImages, Runnable backTo) {
    ws.setTitle("Images to PDF");
    ws.onBack = backTo;
    ws.content.removeAllViews();

    List<File> queue = new ArrayList<>();
    for (File f : initialImages) if (f != null && f.isFile() && !queue.contains(f)) queue.add(f);

    int[] pageMode = {0}; // 0 = A4 Auto, 1 = Fit to Image (borderless), 2 = A4 with Margins
    int[] qualityMode = {0}; // 0 = High, 1 = Balanced, 2 = Compact
    File[] destFolder = {
      !queue.isEmpty() && queue.get(0).getParentFile() != null
          ? queue.get(0).getParentFile()
          : (m.page == 1 && m.valid(m.dir) ? m.dir : m.root)
    };

    ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 16, 8);
    sc.addView(body);

    LinearLayout topRow = m.add(body, m.row());
    TextView countLabel = m.put(topRow, m.one("0 images", 14, m.sub, true), 0, WRAP, 1);
    LinearLayout addBtn = m.pill(ic_add, "Add images", m.chip, m.onChip, () -> {});
    m.pad(addBtn, 14, 8);
    addBtn.setMinimumHeight(m.dp(40));
    topRow.addView(addBtn);
    m.gap(body, 10);

    LinearLayout listCol = m.add(body, m.col());
    m.gap(body, 10);

    LinearLayout layoutCard = ws.card(body);
    m.add(layoutCard, m.one("Page layout", 13, m.sub, true));
    m.gap(layoutCard, 6);
    LinearLayout layoutTabs = m.add(layoutCard, m.col());
    m.gap(layoutCard, 10);
    m.add(layoutCard, m.one("Image quality", 13, m.sub, true));
    m.gap(layoutCard, 6);
    LinearLayout qualTabs = m.add(layoutCard, m.col());

    Runnable rebuildTabs =
        new Runnable() {
          @Override
          public void run() {
            layoutTabs.removeAllViews();
            ws.segmentedTabs(
                layoutTabs,
                new String[] {"A4 Auto", "Fit Image", "A4 Margin"},
                pageMode[0],
                i -> {
                  pageMode[0] = i;
                  run();
                });
            qualTabs.removeAllViews();
            ws.segmentedTabs(
                qualTabs,
                new String[] {"High", "Balanced", "Compact"},
                qualityMode[0],
                i -> {
                  qualityMode[0] = i;
                  run();
                });
          }
        };
    rebuildTabs.run();

    m.gap(body, 10);
    LinearLayout outCard = ws.card(body);
    m.add(outCard, m.one("Output PDF filename", 13, m.sub, true));
    m.gap(outCard, 6);
    String defaultStem = queue.size() == 1 ? stripExt(queue.get(0).getName()) : "Images";
    EditText nameField = ws.inputField(outCard, "Images.pdf", defaultStem + ".pdf", false);

    Runnable renderQueue =
        new Runnable() {
          @Override
          public void run() {
            countLabel.setText(queue.size() + (queue.size() == 1 ? " image" : " images"));
            listCol.removeAllViews();
            if (queue.isEmpty()) {
              LinearLayout empty = ws.card(listCol);
              m.add(
                  empty,
                  m.label(
                      "Tap \"Add images\" to choose photos or screenshots in the order they should appear.",
                      14,
                      m.sub,
                      false));
              return;
            }
            for (int i = 0; i < queue.size(); i++) {
              final int idx = i;
              File f = queue.get(i);
              LinearLayout r = m.add(listCol, m.row());
              m.pad(r, 10, 8);
              r.setBackground(m.shape(m.panel, 16));
              ImageView thumb = m.put(r, new ImageView(m), 44, 44, 0);
              thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
              thumb.setBackground(m.shape(m.raised, 10));
              thumb.setClipToOutline(true);
              m.thumb(thumb, f, 0, f.lastModified(), f.length());
              m.gap(r, 10);
              LinearLayout meta = m.put(r, m.col(), 0, WRAP, 1);
              m.add(meta, m.one((i + 1) + ". " + f.getName(), 14, m.fg, true));
              m.add(meta, m.one(m.size(f.length()), 12, m.sub, false));

              if (idx > 0) {
                ImageView up = m.put(r, m.icon(ic_arrow_upward, m.fg), 34, 34, 0);
                m.pad(up, 7, 7);
                m.touch(
                    up,
                    m.raised,
                    17,
                    () -> {
                      Collections.swap(queue, idx, idx - 1);
                      run();
                    });
                m.gap(r, 4);
              }
              if (idx + 1 < queue.size()) {
                ImageView dn = m.put(r, m.icon(ic_arrow_downward, m.fg), 34, 34, 0);
                m.pad(dn, 7, 7);
                m.touch(
                    dn,
                    m.raised,
                    17,
                    () -> {
                      Collections.swap(queue, idx, idx + 1);
                      run();
                    });
                m.gap(r, 4);
              }
              ImageView del = m.put(r, m.icon(ic_close, m.sub), 34, 34, 0);
              m.pad(del, 7, 7);
              m.touch(
                  del,
                  0,
                  17,
                  () -> {
                    queue.remove(idx);
                    run();
                  });
              m.gap(listCol, 6);
            }
          }
        };
    renderQueue.run();

    Set<String> imgExts =
        new HashSet<>(Arrays.asList("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp"));
    m.touch(
        addBtn,
        m.chip,
        20,
        () ->
            showMultiFilePickerSheet(
                m,
                "Add images",
                imgExts,
                ic_image_fill,
                new HashSet<>(queue),
                added -> {
                  boolean wasEmpty = queue.isEmpty();
                  for (File f : added) if (!queue.contains(f)) queue.add(f);
                  if (wasEmpty && !queue.isEmpty() && queue.get(0).getParentFile() != null) {
                    destFolder[0] = queue.get(0).getParentFile();
                  }
                  renderQueue.run();
                }));

    LinearLayout bottom = m.add(ws.content, m.row());
    m.pad(bottom, 16, 10);
    m.put(
        bottom,
        m.pill(
            ic_check,
            "Create PDF",
            m.accent,
            m.onAccent,
            () -> {
              if (queue.isEmpty()) {
                m.toast("Add at least one image");
                return;
              }
              String raw = nameField.getText().toString().trim();
              if (raw.isEmpty()) raw = "Images.pdf";
              final String fn = raw.toLowerCase(Locale.ROOT).endsWith(".pdf") ? raw : raw + ".pdf";
              final List<File> snapshot = new ArrayList<>(queue);
              final int pMode = pageMode[0];
              final int maxPx = qualityMode[0] == 0 ? 2200 : qualityMode[0] == 1 ? 1500 : 1000;
              final int jpegQ = qualityMode[0] == 0 ? 92 : qualityMode[0] == 1 ? 78 : 60;
              final File folder = destFolder[0];
              ws.close();
              m.transfer(
                  "Creating PDF from " + snapshot.size() + " image(s)",
                  () -> {
                    File dest = Disk.unique(folder, fn);
                    PdfDocument doc = new PdfDocument();
                    try {
                      int pageNo = 1;
                      for (File img : snapshot) {
                        Bitmap bmp = decodeSampledImage(img, maxPx, jpegQ);
                        if (bmp == null) continue;
                        int pw, ph;
                        float pad = 0f;
                        if (pMode == 1) { // Fit to Image
                          float ratio = 595f / Math.max(1, Math.min(bmp.getWidth(), bmp.getHeight()));
                          pw = Math.max(72, Math.round(bmp.getWidth() * ratio));
                          ph = Math.max(72, Math.round(bmp.getHeight() * ratio));
                        } else {
                          boolean land = bmp.getWidth() > bmp.getHeight();
                          pw = land ? A4_H : A4_W;
                          ph = land ? A4_W : A4_H;
                          if (pMode == 2) pad = 32f;
                        }
                        PdfDocument.Page page =
                            doc.startPage(
                                new PdfDocument.PageInfo.Builder(pw, ph, pageNo++).create());
                        Canvas c = page.getCanvas();
                        c.drawColor(Color.WHITE);
                        float availW = pw - pad * 2f;
                        float availH = ph - pad * 2f;
                        float scFactor =
                            Math.min(availW / bmp.getWidth(), availH / bmp.getHeight());
                        float dw = bmp.getWidth() * scFactor;
                        float dh = bmp.getHeight() * scFactor;
                        c.drawBitmap(
                            bmp,
                            null,
                            new RectF(
                                (pw - dw) / 2f, (ph - dh) / 2f, (pw + dw) / 2f, (ph + dh) / 2f),
                            new Paint(Paint.FILTER_BITMAP_FLAG));
                        doc.finishPage(page);
                        bmp.recycle();
                        Disk.checkpoint(1);
                      }
                      Disk.check(pageNo > 1, "No readable images found");
                      try (OutputStream out = new BufferedOutputStream(new FileOutputStream(dest))) {
                        doc.writeTo(out);
                      }
                    } finally {
                      doc.close();
                    }
                    return "Created " + dest.getName();
                  },
                  () -> m.reveal(folder));
            }),
        MATCH,
        50,
        0);

    ws.reveal(ws.content, 1);
  }

  private static void renderExportImages(
      Main m, WorkspaceScreen ws, File pdf, Runnable backTo) {
    ws.setTitle("PDF to Images");
    ws.onBack = backTo;
    ws.content.removeAllViews();

    int[] fmt = {0}; // 0 = PNG, 1 = JPEG
    int[] dpi = {1}; // 0 = Standard (150 DPI), 1 = Sharp (250 DPI)
    int total = Math.max(1, readPdfPageCount(pdf));

    ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 16, 8);
    sc.addView(body);

    LinearLayout card = ws.card(body);
    m.add(card, m.one(pdf.getName() + "  ·  " + total + (total == 1 ? " page" : " pages"), 15, m.fg, true));
    m.gap(card, 12);
    m.add(card, m.one("Image format", 13, m.sub, true));
    m.gap(card, 6);
    LinearLayout fmtHost = m.add(card, m.col());
    m.gap(card, 10);
    m.add(card, m.one("Resolution", 13, m.sub, true));
    m.gap(card, 6);
    LinearLayout dpiHost = m.add(card, m.col());
    m.gap(card, 10);
    m.add(card, m.one("Pages to export (leave blank for all " + total + " pages)", 13, m.sub, true));
    m.gap(card, 6);
    EditText rangeField = ws.inputField(card, "All pages (or e.g. 1-3, 5)", "", false);

    Runnable rebuild =
        new Runnable() {
          @Override
          public void run() {
            fmtHost.removeAllViews();
            ws.segmentedTabs(
                fmtHost,
                new String[] {"PNG (Lossless)", "JPEG (Compact)"},
                fmt[0],
                i -> {
                  fmt[0] = i;
                  run();
                });
            dpiHost.removeAllViews();
            ws.segmentedTabs(
                dpiHost,
                new String[] {"Standard (150 DPI)", "High (250 DPI)"},
                dpi[0],
                i -> {
                  dpi[0] = i;
                  run();
                });
          }
        };
    rebuild.run();

    LinearLayout bottom = m.add(ws.content, m.row());
    m.pad(bottom, 16, 10);
    m.put(
        bottom,
        m.pill(
            ic_image_fill,
            "Export Images",
            m.accent,
            m.onAccent,
            () -> {
              String spec = rangeField.getText().toString().trim();
              final boolean useJpeg = fmt[0] == 1;
              final float targetScale = dpi[0] == 0 ? 1.8f : 2.8f;
              File folder = pdf.getParentFile();
              File[] outDir = new File[1];
              ws.close();
              m.transfer(
                  "Exporting PDF pages",
                  () -> {
                    try (ParcelFileDescriptor pfd =
                            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
                        PdfRenderer renderer = new PdfRenderer(pfd)) {
                      int count = renderer.getPageCount();
                      List<Integer> pages;
                      if (spec.isEmpty()) {
                        pages = new ArrayList<>(count);
                        for (int i = 1; i <= count; i++) pages.add(i);
                      } else {
                        pages = parsePageSpec(spec, count);
                        Disk.check(!pages.isEmpty(), "Enter valid page numbers (1-" + count + ")");
                      }
                      File dest =
                          outDir[0] = Disk.unique(folder, stripExt(pdf.getName()) + " pages");
                      Disk.check(dest.mkdirs(), "Cannot create output folder");
                      for (int pNo : pages) {
                        try (PdfRenderer.Page page = renderer.openPage(pNo - 1)) {
                          float s =
                              Math.min(
                                  targetScale,
                                  3400f / Math.max(page.getWidth(), page.getHeight()));
                          int w = Math.max(1, Math.round(page.getWidth() * s));
                          int h = Math.max(1, Math.round(page.getHeight() * s));
                          Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                          bmp.eraseColor(Color.WHITE);
                          page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                          File img =
                              new File(
                                  dest,
                                  String.format(
                                      Locale.US,
                                      "page-%03d.%s",
                                      pNo,
                                      useJpeg ? "jpg" : "png"));
                          try (OutputStream out =
                              new BufferedOutputStream(new FileOutputStream(img))) {
                            Disk.check(
                                bmp.compress(
                                    useJpeg
                                        ? Bitmap.CompressFormat.JPEG
                                        : Bitmap.CompressFormat.PNG,
                                    useJpeg ? 90 : 100,
                                    out),
                                "Cannot export page");
                          } finally {
                            bmp.recycle();
                          }
                        }
                        Disk.checkpoint(1);
                      }
                      return "Exported " + pages.size() + " page(s) to " + dest.getName();
                    }
                  },
                  () -> m.reveal(outDir[0]));
            }),
        MATCH,
        50,
        0);

    ws.reveal(ws.content, 1);
  }

  // ============================================================================================
  // 9. RENDERING, OVERLAYS & HELPERS
  // ============================================================================================

  private static final class SignatureOverlay {
    final Bitmap bitmap;
    final float normCenterX, normCenterY, normWidth;

    SignatureOverlay(Bitmap bitmap, float normCenterX, float normCenterY, float normWidth) {
      this.bitmap = bitmap;
      this.normCenterX = normCenterX;
      this.normCenterY = normCenterY;
      this.normWidth = normWidth;
    }
  }

  private static void appendStyledPage(
      PdfDocument doc,
      PdfRenderer renderer,
      int srcIndex,
      int dstPageNo,
      int rotationDeg,
      StampConfig stamp,
      SignatureOverlay sig,
      float renderScale,
      int jpegQuality,
      boolean grayscale) {
    try (PdfRenderer.Page src = renderer.openPage(srcIndex)) {
      int origW = Math.max(1, src.getWidth());
      int origH = Math.max(1, src.getHeight());
      boolean swap = rotationDeg == 90 || rotationDeg == 270;
      int dstW = swap ? origH : origW;
      int dstH = swap ? origW : origH;

      float cappedScale =
          Math.min(renderScale, 2800f / Math.max(origW, origH));
      int bmpW = Math.max(1, Math.round(origW * cappedScale));
      int bmpH = Math.max(1, Math.round(origH * cappedScale));
      Bitmap bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888);
      bmp.eraseColor(Color.WHITE);
      src.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);

      if (grayscale) {
        Bitmap grayBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888);
        Canvas gc = new Canvas(grayBmp);
        Paint gp = new Paint();
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(0f);
        gp.setColorFilter(new ColorMatrixColorFilter(cm));
        gc.drawBitmap(bmp, 0, 0, gp);
        bmp.recycle();
        bmp = grayBmp;
      }

      if (jpegQuality < 100) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality, bos);
        bmp.recycle();
        byte[] bytes = bos.toByteArray();
        bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
      }

      PdfDocument.Page dst =
          doc.startPage(new PdfDocument.PageInfo.Builder(dstW, dstH, dstPageNo).create());
      Canvas c = dst.getCanvas();
      c.drawColor(Color.WHITE);
      Paint filterPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

      c.save();
      if (rotationDeg == 90) {
        c.translate(dstW, 0);
        c.rotate(90);
      } else if (rotationDeg == 180) {
        c.translate(dstW, dstH);
        c.rotate(180);
      } else if (rotationDeg == 270) {
        c.translate(0, dstH);
        c.rotate(270);
      }
      c.drawBitmap(bmp, null, new RectF(0, 0, origW, origH), filterPaint);
      c.restore();
      bmp.recycle();

      if (stamp != null) {
        drawStampOverlay(c, dstW, dstH, stamp);
      }
      if (sig != null && sig.bitmap != null) {
        float sw = dstW * sig.normWidth;
        float sh = sw * sig.bitmap.getHeight() / Math.max(1f, sig.bitmap.getWidth());
        float cx = dstW * sig.normCenterX;
        float cy = dstH * sig.normCenterY;
        RectF target = new RectF(cx - sw / 2f, cy - sh / 2f, cx + sw / 2f, cy + sh / 2f);
        c.drawBitmap(sig.bitmap, null, target, filterPaint);
      }
      doc.finishPage(dst);
    }
  }

  private static void drawStampOverlay(Canvas c, int pw, int ph, StampConfig cfg) {
    if (cfg.watermark != null && !cfg.watermark.isEmpty()) {
      int alpha = cfg.wmOpacity == 0 ? 0x26 : cfg.wmOpacity == 1 ? 0x4C : 0x7A;
      int rgb =
          cfg.wmColorIdx == 1 ? 0xB81D24 : cfg.wmColorIdx == 2 ? 0x1B4D89 : 0x555B66;
      Paint wp = new Paint(Paint.ANTI_ALIAS_FLAG);
      wp.setColor((alpha << 24) | rgb);
      wp.setTypeface(Typeface.DEFAULT_BOLD);
      wp.setTextAlign(Paint.Align.CENTER);
      if (cfg.wmStyle == 0) { // Diagonal
        wp.setTextSize(Math.max(18f, Math.min(pw, ph) * 0.085f));
        c.save();
        c.rotate(-35f, pw / 2f, ph / 2f);
        c.drawText(cfg.watermark, pw / 2f, ph / 2f, wp);
        c.restore();
      } else if (cfg.wmStyle == 1) { // Top banner
        wp.setTextSize(Math.max(12f, Math.min(pw, ph) * 0.036f));
        c.drawText(cfg.watermark, pw / 2f, Math.max(24f, ph * 0.045f), wp);
      } else { // Bottom footer
        wp.setTextSize(Math.max(12f, Math.min(pw, ph) * 0.036f));
        c.drawText(cfg.watermark, pw / 2f, ph - Math.max(30f, ph * 0.055f), wp);
      }
    }
    if (cfg.pageNumbers && cfg.totalPages > 0) {
      String txt =
          cfg.numFormat == 0
              ? (cfg.currentPage + " / " + cfg.totalPages)
              : cfg.numFormat == 1
                  ? ("Page " + cfg.currentPage + " of " + cfg.totalPages)
                  : Integer.toString(cfg.currentPage);
      Paint np = new Paint(Paint.ANTI_ALIAS_FLAG);
      np.setColor(0xBB333842);
      np.setTextSize(Math.max(10f, Math.min(pw, ph) * 0.022f));
      float marginX = Math.max(20f, pw * 0.045f);
      float marginY = Math.max(18f, ph * 0.032f);
      if (cfg.numPos == 0) {
        np.setTextAlign(Paint.Align.CENTER);
        c.drawText(txt, pw / 2f, ph - marginY, np);
      } else if (cfg.numPos == 1) {
        np.setTextAlign(Paint.Align.RIGHT);
        c.drawText(txt, pw - marginX, ph - marginY, np);
      } else {
        np.setTextAlign(Paint.Align.RIGHT);
        c.drawText(txt, pw - marginX, marginY + np.getTextSize(), np);
      }
    }
  }

  private static Bitmap renderPageThumb(PdfRenderer renderer, int index, int maxDim) {
    try (PdfRenderer.Page p = renderer.openPage(index)) {
      float scale = (float) maxDim / Math.max(1, Math.max(p.getWidth(), p.getHeight()));
      int w = Math.max(1, Math.round(p.getWidth() * scale));
      int h = Math.max(1, Math.round(p.getHeight() * scale));
      Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
      b.eraseColor(Color.WHITE);
      p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
      return b;
    }
  }

  private static int readPdfPageCount(File f) {
    try (ParcelFileDescriptor pfd =
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer r = new PdfRenderer(pfd)) {
      return r.getPageCount();
    } catch (Exception e) {
      return 0;
    }
  }

  private static Bitmap decodeSampledImage(File img, int maxDim, int jpegQuality) {
    Bitmap bmp = null;
    try {
      bmp = PhotoRotation.decode(img, maxDim);
    } catch (Exception ignored) {
      BitmapFactory.Options bounds = new BitmapFactory.Options();
      bounds.inJustDecodeBounds = true;
      BitmapFactory.decodeFile(img.getPath(), bounds);
      if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        int sample = 1;
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        bmp = BitmapFactory.decodeFile(img.getPath(), opts);
      }
    }
    if (bmp == null) return null;
    if (jpegQuality < 90) {
      ByteArrayOutputStream bos = new ByteArrayOutputStream();
      bmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality, bos);
      bmp.recycle();
      byte[] arr = bos.toByteArray();
      bmp = BitmapFactory.decodeByteArray(arr, 0, arr.length);
    }
    return bmp;
  }

  private static void addMiniChip(Main m, LinearLayout row, String text, Runnable click) {
    TextView chip = m.put(row, m.one(text, 12, m.onChip, true), WRAP, 32, 0);
    chip.setGravity(Gravity.CENTER);
    m.pad(chip, 12, 0);
    m.touch(chip, m.chip, 16, click);
    Motion.press(chip, .96f);
  }

  private static EditText styledField(Main m, LinearLayout parent, String hint) {
    EditText e = m.put(parent, new EditText(m), MATCH, 46, 0);
    e.setSingleLine(true);
    e.setHint(hint);
    e.setTextColor(m.fg);
    e.setHintTextColor(m.sub);
    e.setTextSize(15);
    e.setBackground(m.shape(m.raised, 18));
    m.pad(e, 14, 0);
    return e;
  }

  static List<Integer> parsePageSpec(String spec, int maxPage) {
    List<Integer> out = new ArrayList<>();
    for (String part : spec.split(",")) {
      String p = part.trim();
      if (p.isEmpty()) continue;
      int dash = p.indexOf('-');
      try {
        if (dash >= 0) {
          int a = Integer.parseInt(p.substring(0, dash).trim());
          int b = Integer.parseInt(p.substring(dash + 1).trim());
          int step = a <= b ? 1 : -1;
          for (int i = a; step > 0 ? i <= b : i >= b; i += step) {
            if (i >= 1 && i <= maxPage) out.add(i);
          }
        } else {
          int n = Integer.parseInt(p);
          if (n >= 1 && n <= maxPage) out.add(n);
        }
      } catch (NumberFormatException ignored) {
      }
    }
    return out;
  }

  private static String stripExt(String name) {
    int dot = name.lastIndexOf('.');
    return dot > 0 ? name.substring(0, dot) : name;
  }

  /** Interactive live PDF page canvas allowing 1-finger drag and corner-handle resize of signature. */
  private static final class LiveSignatureStage extends View {
    private final Main m;
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pageRect = new RectF();
    private final RectF sigRect = new RectF();
    private Bitmap pageBmp;
    private Bitmap sigBmp;

    // Normalized coordinates within pageRect (0..1)
    float sigCenterX = 0.74f;
    float sigCenterY = 0.84f;
    float sigWidthFrac = 0.28f;

    private int dragMode = 0; // 0 = none, 1 = move, 2 = resize
    private float lastX, lastY;

    LiveSignatureStage(Main m) {
      super(m);
      this.m = m;
      borderPaint.setStyle(Paint.Style.STROKE);
      borderPaint.setStrokeWidth(m.dp(1.8f));
      borderPaint.setColor(m.accent);
      borderPaint.setPathEffect(new DashPathEffect(new float[] {m.dp(5), m.dp(4)}, 0));
      handlePaint.setStyle(Paint.Style.FILL);
      handlePaint.setColor(m.accent);
    }

    void setPageBitmap(Bitmap bmp) {
      this.pageBmp = bmp;
      invalidate();
    }

    void setSignatureBitmap(Bitmap bmp) {
      if (this.sigBmp != null && this.sigBmp != bmp) this.sigBmp.recycle();
      this.sigBmp = bmp;
      invalidate();
    }

    void scaleSignature(float factor) {
      sigWidthFrac = Math.max(0.10f, Math.min(0.75f, sigWidthFrac * factor));
      clampSignature();
      invalidate();
    }

    private void clampSignature() {
      float halfW = sigWidthFrac / 2f;
      sigCenterX = Math.max(halfW, Math.min(1f - halfW, sigCenterX));
      sigCenterY = Math.max(0.04f, Math.min(0.96f, sigCenterY));
    }

    @Override
    protected void onDraw(Canvas c) {
      super.onDraw(c);
      int vw = getWidth(), vh = getHeight();
      if (vw <= 0 || vh <= 0 || pageBmp == null) return;
      float pad = m.dp(10);
      float availW = vw - pad * 2f;
      float availH = vh - pad * 2f;
      float scale = Math.min(availW / pageBmp.getWidth(), availH / pageBmp.getHeight());
      float pw = pageBmp.getWidth() * scale;
      float ph = pageBmp.getHeight() * scale;
      pageRect.set((vw - pw) / 2f, (vh - ph) / 2f, (vw + pw) / 2f, (vh + ph) / 2f);
      c.drawBitmap(pageBmp, null, pageRect, bitmapPaint);

      if (sigBmp != null) {
        float sw = pageRect.width() * sigWidthFrac;
        float sh = sw * sigBmp.getHeight() / Math.max(1f, sigBmp.getWidth());
        float cx = pageRect.left + pageRect.width() * sigCenterX;
        float cy = pageRect.top + pageRect.height() * sigCenterY;
        sigRect.set(cx - sw / 2f, cy - sh / 2f, cx + sw / 2f, cy + sh / 2f);
        c.drawBitmap(sigBmp, null, sigRect, bitmapPaint);
        RectF frame = new RectF(sigRect);
        frame.inset(-m.dp(4), -m.dp(4));
        c.drawRoundRect(frame, m.dp(6), m.dp(6), borderPaint);
        c.drawCircle(frame.right, frame.bottom, m.dp(7), handlePaint);
      }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      if (sigBmp == null || pageRect.width() <= 0) return false;
      float x = e.getX(), y = e.getY();
      int action = e.getActionMasked();
      if (action == MotionEvent.ACTION_DOWN) {
        float handleDist = (float) Math.hypot(x - (sigRect.right + m.dp(4)), y - (sigRect.bottom + m.dp(4)));
        RectF touchBox = new RectF(sigRect);
        touchBox.inset(-m.dp(18), -m.dp(18));
        if (handleDist <= m.dp(24)) {
          dragMode = 2;
        } else if (touchBox.contains(x, y)) {
          dragMode = 1;
        } else if (pageRect.contains(x, y)) {
          // Tap anywhere on the page to jump the signature there and start dragging!
          sigCenterX = (x - pageRect.left) / pageRect.width();
          sigCenterY = (y - pageRect.top) / pageRect.height();
          clampSignature();
          dragMode = 1;
          invalidate();
        } else {
          dragMode = 0;
          return false;
        }
        getParent().requestDisallowInterceptTouchEvent(true);
        lastX = x;
        lastY = y;
        return true;
      } else if (action == MotionEvent.ACTION_MOVE && dragMode != 0) {
        float dx = x - lastX;
        float dy = y - lastY;
        lastX = x;
        lastY = y;
        if (dragMode == 1) {
          sigCenterX += dx / pageRect.width();
          sigCenterY += dy / pageRect.height();
        } else if (dragMode == 2) {
          sigWidthFrac =
              Math.max(0.10f, Math.min(0.75f, sigWidthFrac + (dx * 1.4f) / pageRect.width()));
        }
        clampSignature();
        invalidate();
        return true;
      } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
        dragMode = 0;
      }
      return true;
    }
  }

  private static final class SignaturePad extends View {
    private final List<Stroke> strokes = new ArrayList<>();
    private Stroke current;
    private int currentColor = 0xFF141824;
    boolean empty = true;
    Runnable onChanged;
    private float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = 0, maxY = 0;

    private static final class Stroke {
      final android.graphics.Path path = new android.graphics.Path();
      final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

      Stroke(int color, float widthPx) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(widthPx);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
      }
    }

    SignaturePad(Context c) {
      super(c);
    }

    void setInkColor(int color) {
      this.currentColor = color;
      for (Stroke s : strokes) s.paint.setColor(color);
      invalidate();
      if (onChanged != null && !empty) onChanged.run();
    }

    void clear() {
      strokes.clear();
      current = null;
      empty = true;
      minX = minY = Float.MAX_VALUE;
      maxX = maxY = 0;
      invalidate();
      if (onChanged != null) onChanged.run();
    }

    Bitmap exportTrimmed() {
      if (empty || getWidth() <= 0 || getHeight() <= 0) return null;
      float pad = 16f;
      int left = Math.max(0, (int) (minX - pad));
      int top = Math.max(0, (int) (minY - pad));
      int right = Math.min(getWidth(), (int) (maxX + pad));
      int bottom = Math.min(getHeight(), (int) (maxY + pad));
      if (right - left < 8 || bottom - top < 8) {
        left = 0;
        top = 0;
        right = getWidth();
        bottom = getHeight();
      }
      Bitmap b = Bitmap.createBitmap(right - left, bottom - top, Bitmap.Config.ARGB_8888);
      Canvas c = new Canvas(b);
      c.translate(-left, -top);
      for (Stroke s : strokes) c.drawPath(s.path, s.paint);
      return b;
    }

    @Override
    protected void onDraw(Canvas c) {
      super.onDraw(c);
      // Draw a subtle signature baseline guide
      Paint line = new Paint();
      line.setColor(0x22000000);
      line.setStrokeWidth(2f);
      float y = getHeight() * 0.78f;
      c.drawLine(getWidth() * 0.08f, y, getWidth() * 0.92f, y, line);
      for (Stroke s : strokes) c.drawPath(s.path, s.paint);
    }

    private void recordBounds(float x, float y) {
      if (x < minX) minX = x;
      if (y < minY) minY = y;
      if (x > maxX) maxX = x;
      if (y > maxY) maxY = y;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      float x = e.getX(), y = e.getY();
      int action = e.getActionMasked();
      if (action == MotionEvent.ACTION_DOWN) {
        getParent().requestDisallowInterceptTouchEvent(true);
        float strokeW = 3.2f * getResources().getDisplayMetrics().density;
        current = new Stroke(currentColor, strokeW);
        current.path.moveTo(x, y);
        strokes.add(current);
        empty = false;
        recordBounds(x, y);
      } else if (action == MotionEvent.ACTION_MOVE && current != null) {
        current.path.lineTo(x, y);
        recordBounds(x, y);
      } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
        if (current != null) current.path.lineTo(x, y);
        recordBounds(x, y);
        if (onChanged != null) onChanged.run();
      }
      invalidate();
      return true;
    }
  }
}
