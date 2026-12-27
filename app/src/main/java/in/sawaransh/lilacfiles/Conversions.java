package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.media.*;
import android.text.*;
import android.widget.LinearLayout;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.*;

final class Conversions {
  static boolean supports(File file) {
    int kind = Disk.fileKind(file);
    return Documents.preview(file) || Disk.ext(file).equals("pdf") || kind >= 0 && kind <= 2;
  }

  static void show(Main m, File file) {
    LinearLayout box = m.sheet("Convert");
    m.hint(box, file.getName());
    if (Documents.preview(file)) {
      m.option(box, ic_article_fill, "View document", () -> Documents.text(m, file));
      m.hint(
          box, "Export readable text and cached values. Images, styling and formulas are omitted.");
      m.option(
          box,
          ic_file_save,
          "PDF · text layout",
          () -> export(m, file, "pdf", dest -> pdf(read(file), dest)));
      m.option(
          box,
          ic_article_fill,
          "Plain text",
          () ->
              export(
                  m,
                  file,
                  "txt",
                  dest -> {
                    try (InputStream stream = new FileInputStream(file)) {
                      String value = OfficePreview.read(stream);
                      Disk.check(!value.isEmpty(), "No readable text found");
                      Files.write(
                          dest.toPath(), value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                  }));
      if (Disk.ext(file).equals("xlsx"))
        m.option(box, ic_file_save, "CSV · one per worksheet", () -> csv(m, file));
    } else if (Disk.ext(file).equals("pdf")) {
      m.option(box, ic_image_fill, "PNG · one per page", () -> PdfTools.toImages(m, file));
    } else if (Disk.fileKind(file) == 0) {
      m.hint(box, "Still image · first frame only");
      m.option(
          box,
          ic_image_fill,
          "JPEG",
          () -> MediaStudio.convert(m, file, "jpg", Bitmap.CompressFormat.JPEG, 90));
      m.option(
          box,
          ic_image_fill,
          "PNG",
          () -> MediaStudio.convert(m, file, "png", Bitmap.CompressFormat.PNG, 100));
      m.option(
          box,
          ic_image_fill,
          "WebP",
          () -> MediaStudio.convert(m, file, "webp", Bitmap.CompressFormat.WEBP_LOSSY, 90));
      m.option(
          box,
          ic_article_fill,
          "PDF",
          () -> PdfTools.imagesToPdf(m, Collections.singletonList(file)));
    } else {
      m.hint(
          box,
          "Copies compatible tracks without re-encoding. Uses the first audio and video tracks.");
      if (Disk.fileKind(file) == 1)
        m.option(
            box,
            ic_play_arrow,
            "MP4 · video",
            () -> export(m, file, "mp4", dest -> remux(file, dest, false)));
      m.option(
          box,
          ic_sound,
          "M4A · AAC audio only",
          () -> export(m, file, "m4a", dest -> remux(file, dest, true)));
    }
    m.hint(box, "New files are saved beside the original.");
    m.option(box, ic_open_in_new, "Open with", () -> m.external(file, false));
    Motion.enter(box, 0, m.dp(10));
  }

  interface Writer {
    void write(File dest) throws Exception;
  }

  static void export(Main m, File source, String extension, Writer writer) {
    File folder = source.getParentFile();
    m.transfer(
        "Converting to " + extension.toUpperCase(Locale.ROOT),
        () -> {
          Disk.safe(source);
          File dest = Disk.unique(folder, base(source) + "." + extension);
          Disk.check(dest.createNewFile(), "Cannot create output file");
          boolean complete = false;
          try {
            try {
              writer.write(dest);
            } catch (OutOfMemoryError exhausted) {
              throw new IOException("File too large. Try Open with.");
            }
            Disk.check(dest.length() > 0, "No output created");
            complete = true;
            return "Created " + dest.getName();
          } finally {
            if (!complete) dest.delete();
          }
        },
        () -> m.reveal(folder));
  }

  private static String base(File source) {
    String name = source.getName();
    return name.substring(0, name.lastIndexOf('.'));
  }

  private static List<OfficePreview.Section> read(File file) throws Exception {
    try (InputStream stream = new FileInputStream(file)) {
      return OfficePreview.sections(stream);
    }
  }

  private static void csv(Main m, File file) {
    File parent = file.getParentFile();
    m.transfer(
        "Exporting worksheets",
        () -> {
          Disk.safe(file);
          List<OfficePreview.Section> sheets = read(file);
          Disk.check(!sheets.isEmpty(), "No worksheets found");
          List<File> outputs = new ArrayList<>();
          try {
            for (OfficePreview.Section sheet : sheets) {
              Disk.checkpoint(1);
              Disk.check(sheet.csv != null, "Invalid worksheet");
              File dest =
                  Disk.unique(
                      parent, base(file) + (sheets.size() > 1 ? " - " + sheet.title : "") + ".csv");
              Disk.check(dest.createNewFile(), "Cannot create CSV");
              outputs.add(dest);
              Files.write(
                  dest.toPath(), sheet.csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            return "Exported " + outputs.size() + " CSV file(s)";
          } catch (Exception e) {
            for (File output : outputs) output.delete();
            throw e;
          }
        },
        () -> m.reveal(parent));
  }

  static void pdf(List<OfficePreview.Section> sections, File dest) throws Exception {
    TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    paint.setTextSize(13);
    int pageNumber = 0;
    PdfDocument document = new PdfDocument();
    try {
      for (OfficePreview.Section section : sections) {
        if (section.text.trim().isEmpty()) continue;
        boolean slide = section.title.startsWith("Slide ");
        int width = slide ? 842 : 595, height = slide ? 595 : 842;
        String text = section.title + "\n\n" + section.text;
        StaticLayout layout =
            StaticLayout.Builder.obtain(text, 0, text.length(), paint, width - 72)
                .setIncludePad(false)
                .build();
        for (int line = 0; line < layout.getLineCount(); ) {
          Disk.checkpoint(1);
          Disk.check(++pageNumber <= 250, "Too many PDF pages");
          int top = layout.getLineTop(line);
          int end = line + 1;
          while (end < layout.getLineCount() && layout.getLineBottom(end) - top <= height - 72)
            end++;
          PdfDocument.Page page =
              document.startPage(
                  new PdfDocument.PageInfo.Builder(width, height, pageNumber).create());
          try {
            Canvas canvas = page.getCanvas();
            canvas.translate(36, 36 - top);
            canvas.clipRect(0, top, width - 72, layout.getLineBottom(end - 1));
            layout.draw(canvas);
          } finally {
            document.finishPage(page);
          }
          line = end;
        }
      }
      Disk.check(pageNumber > 0, "No readable text found");
      try (OutputStream out = new FileOutputStream(dest)) {
        document.writeTo(out);
      }
    } finally {
      document.close();
    }
  }

  static void remux(File file, File dest, boolean audioOnly) throws IOException {
    MediaExtractor extractor = new MediaExtractor();
    MediaMuxer muxer = null;
    try {
      extractor.setDataSource(file.getPath());
      muxer = new MediaMuxer(dest.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
      Map<Integer, Integer> tracks = new HashMap<>();
      boolean video = false, audio = false;
      for (int i = 0; i < extractor.getTrackCount(); i++) {
        MediaFormat format = extractor.getTrackFormat(i);
        String mime = format.getString(MediaFormat.KEY_MIME, "");
        if (!audio && mime.startsWith("audio/")) {
          Disk.check("audio/mp4a-latm".equals(mime), "Requires AAC audio. Try Open with.");
          audio = true;
        } else if (!audioOnly && !video && mime.startsWith("video/")) {
          Disk.check(
              mime.matches("video/(avc|hevc|mp4v-es)"),
              "Unsupported MP4 video codec. Try Open with.");
          video = true;
          muxer.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION, 0));
        } else continue;
        tracks.put(i, muxer.addTrack(format));
        extractor.selectTrack(i);
      }
      Disk.check(audioOnly ? audio : video, "No compatible track found");
      muxer.start();
      ByteBuffer buffer = ByteBuffer.allocateDirect(1024 * 1024);
      MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
      int samples = 0;
      while (extractor.getSampleTrackIndex() >= 0) {
        Disk.checkpoint(0);
        long size = extractor.getSampleSize();
        Disk.check(size > 0 && size <= 16 * 1024 * 1024, "Unsupported media sample size");
        if (size > buffer.capacity()) buffer = ByteBuffer.allocateDirect((int) size);
        buffer.clear();
        int flags = extractor.getSampleFlags();
        Disk.check(
            (flags & ~MediaExtractor.SAMPLE_FLAG_SYNC) == 0,
            "Encrypted or partial tracks are unsupported");
        int n = extractor.readSampleData(buffer, 0);
        Disk.check(n == size, "Incomplete media sample");
        info.set(0, n, extractor.getSampleTime(), flags);
        muxer.writeSampleData(tracks.get(extractor.getSampleTrackIndex()), buffer, info);
        samples++;
        if (!extractor.advance()) break;
      }
      Disk.check(samples > 0, "Empty track");
      muxer.stop();
    } catch (RuntimeException e) {
      throw new IOException("Cannot copy these tracks. Try Open with.", e);
    } finally {
      extractor.release();
      if (muxer != null) muxer.release();
    }
  }
}
