package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.pdf.*;
import android.os.ParcelFileDescriptor;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/**
 * Zero-dependency PDF Toolbox built on Android's native PdfRenderer and PdfDocument.
 * Uses Lilac's rounded inputs and styled toggles exclusively.
 */
final class PdfTools {
  private static final int A4_W = 595;
  private static final int A4_H = 842;

  static void open(Main m, File pdf) {
    LinearLayout box = m.sheet("PDF Toolbox");
    m.hint(box, pdf.getName());
    m.option(box, ic_image_fill, "Export pages as PNG images", () -> toImages(m, pdf));
    m.option(box, ic_content_copy, "Split or reorder pages", () -> splitOrReorder(m, pdf));
    m.option(box, ic_edit, "Add watermark & page numbers", () -> watermarkSheet(m, pdf));
    m.option(box, ic_edit, "Add handwritten signature", () -> signatureSheet(m, pdf));
    m.option(box, ic_article_fill, "Merge with another PDF", () -> mergePicker(m, pdf));
  }

  static void imagesToPdf(Main m, List<File> images) {
    if (images.isEmpty()) return;
    File folder = images.get(0).getParentFile();
    File[] output = new File[1];
    m.transfer(
        "Creating PDF",
        () -> {
          String base = images.size() == 1 ? stripExt(images.get(0).getName()) : "Images";
          File dest = output[0] = Disk.unique(folder, base + ".pdf");
          PdfDocument doc = new PdfDocument();
          try {
            int pageNo = 1;
            for (File img : images) {
              BitmapFactory.Options bounds = new BitmapFactory.Options();
              bounds.inJustDecodeBounds = true;
              BitmapFactory.decodeFile(img.getPath(), bounds);
              if (bounds.outWidth <= 0 || bounds.outHeight <= 0) continue;

              int sample = 1;
              while (bounds.outWidth / sample > 2000 || bounds.outHeight / sample > 2000) sample *= 2;
              BitmapFactory.Options opts = new BitmapFactory.Options();
              opts.inSampleSize = sample;
              Bitmap bmp = BitmapFactory.decodeFile(img.getPath(), opts);
              if (bmp == null) continue;

              boolean landscape = bmp.getWidth() > bmp.getHeight();
              int pw = landscape ? A4_H : A4_W;
              int ph = landscape ? A4_W : A4_H;
              PdfDocument.Page page =
                  doc.startPage(new PdfDocument.PageInfo.Builder(pw, ph, pageNo++).create());
              Canvas c = page.getCanvas();
              c.drawColor(Color.WHITE);
              float scale = Math.min((float) pw / bmp.getWidth(), (float) ph / bmp.getHeight());
              float dw = bmp.getWidth() * scale;
              float dh = bmp.getHeight() * scale;
              c.drawBitmap(
                  bmp,
                  null,
                  new RectF((pw - dw) / 2f, (ph - dh) / 2f, (pw + dw) / 2f, (ph + dh) / 2f),
                  null);
              doc.finishPage(page);
              bmp.recycle();
              Disk.checkpoint(1);
            }
            Disk.check(pageNo > 1, "No readable images found");
            try (OutputStream out = new FileOutputStream(dest)) {
              doc.writeTo(out);
            }
          } finally {
            doc.close();
          }
          return "Created " + dest.getName();
        },
        () -> m.reveal(folder));
  }

  static void mergePdfs(Main m, List<File> pdfs) {
    if (pdfs.size() < 2) {
      m.toast("Select at least 2 PDF files to merge");
      return;
    }
    File folder = pdfs.get(0).getParentFile();
    m.transfer(
        "Merging PDFs",
        () -> {
          File dest = Disk.unique(folder, "Merged.pdf");
          PdfDocument doc = new PdfDocument();
          int outPage = 1;
          try {
            for (File f : pdfs) {
              try (ParcelFileDescriptor pfd =
                      ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                  PdfRenderer renderer = new PdfRenderer(pfd)) {
                for (int i = 0; i < renderer.getPageCount(); i++) {
                  appendRenderedPage(doc, renderer, i, outPage++, null, false, null, 0, 0);
                  Disk.checkpoint(1);
                }
              }
            }
            try (OutputStream out = new FileOutputStream(dest)) {
              doc.writeTo(out);
            }
          } finally {
            doc.close();
          }
          return "Created " + dest.getName() + " (" + (outPage - 1) + " pages)";
        },
        () -> m.reveal(folder));
  }

  static void toImages(Main m, File pdf) {
    File folder = pdf.getParentFile();
    File[] outDir = new File[1];
    m.transfer(
        "Exporting PDF pages",
        () -> {
          File dest = outDir[0] = Disk.unique(folder, stripExt(pdf.getName()) + " pages");
          Disk.check(dest.mkdirs(), "Cannot create output folder");
          int count;
          try (ParcelFileDescriptor pfd =
                  ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
              PdfRenderer renderer = new PdfRenderer(pfd)) {
            count = renderer.getPageCount();
            for (int i = 0; i < count; i++) {
              try (PdfRenderer.Page page = renderer.openPage(i)) {
                float scale = Math.min(2f, 3000f / Math.max(page.getWidth(), page.getHeight()));
                int w = Math.max(1, Math.round(page.getWidth() * scale));
                int h = Math.max(1, Math.round(page.getHeight() * scale));
                Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.WHITE);
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                File png = new File(dest, String.format(Locale.US, "page-%03d.png", i + 1));
                try (OutputStream out = new FileOutputStream(png)) {
                  Disk.check(bmp.compress(Bitmap.CompressFormat.PNG, 100, out), "Cannot export page");
                } catch (IOException failure) {
                  png.delete();
                  throw failure;
                } finally {
                  bmp.recycle();
                }
              }
              Disk.checkpoint(1);
            }
          }
          return "Exported " + count + " page(s) to " + dest.getName();
        },
        () -> m.reveal(outDir[0]));
  }

  private static EditText styledField(Main m, LinearLayout parent, String hint) {
    EditText e = m.put(parent, new EditText(m), MATCH, 48, 0);
    e.setSingleLine(true);
    e.setHint(hint);
    e.setTextColor(m.fg);
    e.setHintTextColor(m.sub);
    e.setTextSize(15);
    e.setBackground(m.shape(m.raised, 18));
    m.pad(e, 14, 0);
    return e;
  }

  private static void splitOrReorder(Main m, File pdf) {
    LinearLayout box = m.sheet("Split or reorder pages");
    m.hint(
        box,
        "Enter page numbers or ranges (for example 1-3,5 or 3,1,2).\nLeave blank to split every"
            + " page into its own PDF file.");
    EditText input = styledField(m, box, "Page numbers (e.g. 1-3,5)");
    m.gap(box, 12);
    m.add(
        box,
        m.pill(
            ic_check,
            "Apply",
            m.accent,
            m.onAccent,
            () -> {
              String spec = input.getText().toString().trim();
              File folder = pdf.getParentFile();
              m.close();
              m.transfer(
                  spec.isEmpty() ? "Splitting PDF" : "Reordering PDF",
                  () -> {
                    try (ParcelFileDescriptor pfd =
                            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
                        PdfRenderer renderer = new PdfRenderer(pfd)) {
                      int total = renderer.getPageCount();
                      if (spec.isEmpty()) {
                        File outDir = Disk.unique(folder, stripExt(pdf.getName()) + " split");
                        Disk.check(outDir.mkdirs(), "Cannot create output folder");
                        for (int i = 0; i < total; i++) {
                          PdfDocument single = new PdfDocument();
                          try {
                            appendRenderedPage(single, renderer, i, 1, null, false, null, 0, 0);
                            try (OutputStream out =
                                new FileOutputStream(
                                    new File(
                                        outDir,
                                        String.format(Locale.US, "page-%03d.pdf", i + 1)))) {
                              single.writeTo(out);
                            }
                          } finally {
                            single.close();
                          }
                          Disk.checkpoint(1);
                        }
                        return "Split into " + total + " PDF files";
                      }
                      List<Integer> order = parsePageSpec(spec, total);
                      Disk.check(!order.isEmpty(), "No valid page numbers entered");
                      File dest = Disk.unique(folder, stripExt(pdf.getName()) + " edited.pdf");
                      PdfDocument doc = new PdfDocument();
                      try {
                        for (int i = 0; i < order.size(); i++) {
                          appendRenderedPage(
                              doc, renderer, order.get(i) - 1, i + 1, null, false, null, 0, 0);
                          Disk.checkpoint(1);
                        }
                        try (OutputStream out = new FileOutputStream(dest)) {
                          doc.writeTo(out);
                        }
                      } finally {
                        doc.close();
                      }
                      return "Created " + dest.getName() + " (" + order.size() + " pages)";
                    }
                  },
                  () -> m.reveal(folder));
            }));
  }

  private static void watermarkSheet(Main m, File pdf) {
    LinearLayout box = m.sheet("Watermark & page numbers");
    EditText text = styledField(m, box, "Diagonal watermark text (optional)");
    m.gap(box, 10);

    boolean[] addNums = {true};
    LinearLayout toggleRow = m.add(box, m.row());
    m.pad(toggleRow, 14, 12);
    m.put(toggleRow, m.one("Add page numbers (Page X / N)", 15, m.fg, false), 0, WRAP, 1);
    Switch sw = m.put(toggleRow, new Switch(m), WRAP, WRAP, 0);
    sw.setClickable(false);
    sw.setFocusable(false);
    sw.setChecked(true);
    sw.setThumbTintList(ColorStateList.valueOf(m.accent));
    sw.setTrackTintList(ColorStateList.valueOf(m.chip));
    m.touch(
        toggleRow,
        m.raised,
        18,
        () -> {
          addNums[0] = !addNums[0];
          sw.setChecked(addNums[0]);
          sw.setThumbTintList(ColorStateList.valueOf(addNums[0] ? m.accent : m.sub));
        });

    m.gap(box, 12);
    m.add(
        box,
        m.pill(
            ic_check,
            "Create PDF",
            m.accent,
            m.onAccent,
            () -> {
              String wm = text.getText().toString().trim();
              if (wm.isEmpty() && !addNums[0]) {
                m.toast("Enter a watermark or enable page numbers");
                return;
              }
              File folder = pdf.getParentFile();
              m.close();
              m.transfer(
                  "Updating PDF",
                  () -> {
                    File dest = Disk.unique(folder, stripExt(pdf.getName()) + " marked.pdf");
                    try (ParcelFileDescriptor pfd =
                            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
                        PdfRenderer renderer = new PdfRenderer(pfd)) {
                      int total = renderer.getPageCount();
                      PdfDocument doc = new PdfDocument();
                      try {
                        for (int i = 0; i < total; i++) {
                          appendRenderedPage(
                              doc,
                              renderer,
                              i,
                              i + 1,
                              wm.isEmpty() ? null : wm,
                              addNums[0],
                              null,
                              i + 1,
                              total);
                          Disk.checkpoint(1);
                        }
                        try (OutputStream out = new FileOutputStream(dest)) {
                          doc.writeTo(out);
                        }
                      } finally {
                        doc.close();
                      }
                    }
                    return "Created " + dest.getName();
                  },
                  () -> m.reveal(folder));
            }));
  }

  private static void signatureSheet(Main m, File pdf) {
    WorkspaceScreen ws = new WorkspaceScreen(m, "Sign " + pdf.getName(), null);
    LinearLayout body = m.add(ws.content, m.col());
    m.pad(body, 16, 8);
    m.add(
        body,
        m.label(
            "Draw your signature below. It will be placed on the bottom-right of the selected page.",
            14,
            m.sub,
            false));
    m.gap(body, 12);

    SignaturePad pad = new SignaturePad(m);
    pad.setBackground(m.shape(Color.WHITE, 20));
    pad.setClipToOutline(true);
    body.addView(pad, new LinearLayout.LayoutParams(MATCH, m.dp(210)));

    m.gap(body, 12);
    EditText pageInput = ws.inputField(body, "Page number (default 1)", "1", false);
    pageInput.setInputType(InputType.TYPE_CLASS_NUMBER);
    m.gap(body, 14);

    LinearLayout row = m.add(body, m.row());
    m.put(row, m.pill(0, "Clear", m.panel, m.fg, pad::clear), 0, WRAP, 1);
    m.gap(row, 10);
    m.put(
        row,
        m.pill(
            ic_check,
            "Sign PDF",
            m.accent,
            m.onAccent,
            () -> {
              if (pad.empty) {
                m.toast("Draw your signature first");
                return;
              }
              int targetPage = 1;
              String ps = pageInput.getText().toString().trim();
              if (!ps.isEmpty()) {
                try {
                  targetPage = Math.max(1, Integer.parseInt(ps));
                } catch (NumberFormatException ignored) {
                }
              }
              final int signPage = targetPage;
              final Bitmap sig = pad.exportBitmap();
              File folder = pdf.getParentFile();
              ws.close();
              m.transfer(
                  "Signing PDF",
                  () -> {
                    File dest = Disk.unique(folder, stripExt(pdf.getName()) + " signed.pdf");
                    try (ParcelFileDescriptor pfd =
                            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
                        PdfRenderer renderer = new PdfRenderer(pfd)) {
                      int total = renderer.getPageCount();
                      int clamped = Math.min(signPage, total);
                      PdfDocument doc = new PdfDocument();
                      try {
                        for (int i = 0; i < total; i++) {
                          appendRenderedPage(
                              doc,
                              renderer,
                              i,
                              i + 1,
                              null,
                              false,
                              (i + 1) == clamped ? sig : null,
                              i + 1,
                              total);
                          Disk.checkpoint(1);
                        }
                        try (OutputStream out = new FileOutputStream(dest)) {
                          doc.writeTo(out);
                        }
                      } finally {
                        doc.close();
                      }
                    } finally {
                      sig.recycle();
                    }
                    return "Created " + dest.getName();
                  },
                  () -> m.reveal(folder));
            }),
        0,
        WRAP,
        1);
  }

  private static void mergePicker(Main m, File firstPdf) {
    File folder = firstPdf.getParentFile();
    File[] siblings = folder == null ? null : folder.listFiles();
    List<File> candidates = new ArrayList<>();
    if (siblings != null) {
      for (File f : siblings) {
        if (f.isFile() && !f.equals(firstPdf) && Disk.ext(f).equals("pdf")) candidates.add(f);
      }
    }
    candidates.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
    LinearLayout box = m.sheet("Merge with PDF");
    if (candidates.isEmpty()) {
      m.hint(
          box,
          "No other PDF files found in this folder. Tip: select multiple PDFs in Browse and choose"
              + " Merge PDFs.");
      return;
    }
    for (File other : candidates) {
      m.option(
          box, ic_article_fill, other.getName(), () -> mergePdfs(m, Arrays.asList(firstPdf, other)));
    }
  }

  private static void appendRenderedPage(
      PdfDocument doc,
      PdfRenderer renderer,
      int srcIndex,
      int dstPageNo,
      String watermark,
      boolean pageNumbers,
      Bitmap signature,
      int displayPage,
      int totalPages) {
    try (PdfRenderer.Page src = renderer.openPage(srcIndex)) {
      int pw = Math.max(1, src.getWidth());
      int ph = Math.max(1, src.getHeight());
      Bitmap bmp = Bitmap.createBitmap(pw * 2, ph * 2, Bitmap.Config.ARGB_8888);
      bmp.eraseColor(Color.WHITE);
      src.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);

      PdfDocument.Page dst =
          doc.startPage(new PdfDocument.PageInfo.Builder(pw, ph, dstPageNo).create());
      Canvas c = dst.getCanvas();
      c.drawColor(Color.WHITE);
      c.drawBitmap(bmp, null, new RectF(0, 0, pw, ph), null);
      bmp.recycle();

      if (watermark != null && !watermark.isEmpty()) {
        Paint wp = new Paint(Paint.ANTI_ALIAS_FLAG);
        wp.setColor(0x33666666);
        wp.setTextSize(Math.max(20f, Math.min(pw, ph) * 0.08f));
        wp.setTextAlign(Paint.Align.CENTER);
        wp.setTypeface(Typeface.DEFAULT_BOLD);
        c.save();
        c.rotate(-35f, pw / 2f, ph / 2f);
        c.drawText(watermark, pw / 2f, ph / 2f, wp);
        c.restore();
      }
      if (pageNumbers && totalPages > 0) {
        Paint np = new Paint(Paint.ANTI_ALIAS_FLAG);
        np.setColor(0xAA444444);
        np.setTextSize(10f);
        np.setTextAlign(Paint.Align.CENTER);
        c.drawText("Page " + displayPage + " / " + totalPages, pw / 2f, ph - 16f, np);
      }
      if (signature != null) {
        float sw = pw * 0.28f;
        float sh = sw * signature.getHeight() / Math.max(1f, signature.getWidth());
        c.drawBitmap(
            signature, null, new RectF(pw - sw - 28f, ph - sh - 28f, pw - 28f, ph - 28f), null);
      }
      doc.finishPage(dst);
    }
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

  private static final class SignaturePad extends View {
    final Path path = new Path();
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    boolean empty = true;

    SignaturePad(Context c) {
      super(c);
      paint.setColor(0xFF1A1A2E);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(6f);
      paint.setStrokeCap(Paint.Cap.ROUND);
      paint.setStrokeJoin(Paint.Join.ROUND);
    }

    void clear() {
      path.reset();
      empty = true;
      invalidate();
    }

    Bitmap exportBitmap() {
      Bitmap b =
          Bitmap.createBitmap(
              Math.max(1, getWidth()), Math.max(1, getHeight()), Bitmap.Config.ARGB_8888);
      Canvas c = new Canvas(b);
      c.drawPath(path, paint);
      return b;
    }

    @Override
    protected void onDraw(Canvas c) {
      super.onDraw(c);
      c.drawPath(path, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      float x = e.getX(), y = e.getY();
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
        getParent().requestDisallowInterceptTouchEvent(true);
        path.moveTo(x, y);
        empty = false;
      } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
        path.lineTo(x, y);
      }
      invalidate();
      return true;
    }
  }
}
