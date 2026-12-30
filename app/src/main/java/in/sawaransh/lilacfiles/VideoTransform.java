package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.List;

/** Bounded, one-frame-at-a-time SDR transform. Preserve timestamps and copy the audio track. */
final class VideoTransform {
  private static final int EOS = MediaCodec.BUFFER_FLAG_END_OF_STREAM;
  private static final int YUV = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible;
  private static final String UNSUPPORTED = "This device cannot transform this video format";
  private final boolean flipX, flipY;
  private final int cos, sin;
  private final FrameMarkup markup;

  VideoTransform(boolean x, boolean y, float hue) {
    this(x, y, hue, null);
  }

  VideoTransform(boolean x, boolean y, float hue, FrameMarkup markup) {
    flipX = x;
    flipY = y;
    cos = Math.round(1024 * (float) Math.cos(Math.PI * hue));
    sin = Math.round(1024 * (float) Math.sin(Math.PI * hue));
    this.markup = markup;
  }

  /** Pre-rasterized mosaic block mask and YUV pen overlay in raw encoder frame coordinates. */
  static final class FrameMarkup {
    final int block, cols, rows;
    final boolean[] mosaicMask;
    final boolean hasMosaic;
    final int[] penYuv; // packed: (alpha << 24) | (y << 16) | (u << 8) | v
    final int penMinX, penMinY, penMaxX, penMaxY;
    final boolean hasPen;

    private FrameMarkup(
        int block,
        int cols,
        int rows,
        boolean[] mosaicMask,
        boolean hasMosaic,
        int[] penYuv,
        int penMinX,
        int penMinY,
        int penMaxX,
        int penMaxY,
        boolean hasPen) {
      this.block = block;
      this.cols = cols;
      this.rows = rows;
      this.mosaicMask = mosaicMask;
      this.hasMosaic = hasMosaic;
      this.penYuv = penYuv;
      this.penMinX = penMinX;
      this.penMinY = penMinY;
      this.penMaxX = penMaxX;
      this.penMaxY = penMaxY;
      this.hasPen = hasPen;
    }

    static FrameMarkup build(int rawW, int rawH, int displayRotation, List<VideoEditor.Stroke> strokes) {
      if (strokes == null || strokes.isEmpty() || rawW <= 0 || rawH <= 0) return null;
      int rot = ((displayRotation % 360) + 360) % 360;
      // Map normalized [0..1] display coordinates back to unrotated encoder buffer [0..rawW, 0..rawH]
      Matrix toRaw = new Matrix();
      if (rot == 90) {
        // Display (dx, dy) = (1 - ry, rx) -> (rx, ry) = (dy, 1 - dx)
        toRaw.setValues(new float[] {0f, rawW, 0f, -rawH, 0f, rawH, 0f, 0f, 1f});
      } else if (rot == 180) {
        toRaw.setValues(new float[] {-rawW, 0f, rawW, 0f, -rawH, rawH, 0f, 0f, 1f});
      } else if (rot == 270) {
        // Display (dx, dy) = (ry, 1 - rx) -> (rx, ry) = (1 - dy, dx)
        toRaw.setValues(new float[] {0f, -rawW, rawW, rawH, 0f, 0f, 0f, 0f, 1f});
      } else {
        toRaw.setScale(rawW, rawH);
      }

      float minEdge = Math.min(rawW, rawH);
      int block = Math.max(8, ((int) (minEdge / 22f)) & ~1);
      int cols = (rawW + block - 1) / block;
      int rows = (rawH + block - 1) / block;

      boolean anyMosaic = false, anyPen = false;
      for (VideoEditor.Stroke st : strokes) {
        if (st.mosaic) anyMosaic = true;
        else anyPen = true;
      }

      boolean[] mask = null;
      if (anyMosaic) {
        Bitmap mBmp = Bitmap.createBitmap(rawW, rawH, Bitmap.Config.ALPHA_8);
        Canvas mc = new Canvas(mBmp);
        Paint mp = new Paint(Paint.ANTI_ALIAS_FLAG);
        mp.setColor(Color.WHITE);
        mp.setStyle(Paint.Style.STROKE);
        mp.setStrokeCap(Paint.Cap.ROUND);
        mp.setStrokeJoin(Paint.Join.ROUND);
        for (VideoEditor.Stroke st : strokes) {
          if (!st.mosaic) continue;
          Path p = new Path(st.normPath);
          p.transform(toRaw);
          mp.setStrokeWidth(Math.max(block * 0.8f, st.normWidth * minEdge));
          mc.drawPath(p, mp);
        }
        Bitmap tiny = Bitmap.createScaledBitmap(mBmp, cols, rows, true);
        mBmp.recycle();
        mask = new boolean[cols * rows];
        anyMosaic = false;
        for (int y = 0; y < rows; y++) {
          for (int x = 0; x < cols; x++) {
            if (Color.alpha(tiny.getPixel(x, y)) > 24) {
              mask[y * cols + x] = true;
              anyMosaic = true;
            }
          }
        }
        tiny.recycle();
      }

      int[] penYuv = null;
      int minX = rawW, minY = rawH, maxX = -1, maxY = -1;
      if (anyPen) {
        Bitmap pBmp = Bitmap.createBitmap(rawW, rawH, Bitmap.Config.ARGB_8888);
        Canvas pc = new Canvas(pBmp);
        Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
        pp.setStyle(Paint.Style.STROKE);
        pp.setStrokeCap(Paint.Cap.ROUND);
        pp.setStrokeJoin(Paint.Join.ROUND);
        for (VideoEditor.Stroke st : strokes) {
          if (st.mosaic) continue;
          Path p = new Path(st.normPath);
          p.transform(toRaw);
          pp.setColor(st.color);
          pp.setStrokeWidth(Math.max(2f, st.normWidth * minEdge));
          pc.drawPath(p, pp);
        }
        int[] argb = new int[rawW * rawH];
        pBmp.getPixels(argb, 0, rawW, 0, 0, rawW, rawH);
        pBmp.recycle();
        penYuv = new int[rawW * rawH];
        anyPen = false;
        for (int y = 0; y < rawH; y++) {
          int rowOff = y * rawW;
          for (int x = 0; x < rawW; x++) {
            int c = argb[rowOff + x];
            int a = (c >>> 24) & 0xff;
            if (a == 0) continue;
            int r = (c >> 16) & 0xff;
            int g = (c >> 8) & 0xff;
            int b = c & 0xff;
            int yv = Math.min(255, Math.max(0, ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16));
            int uv = Math.min(255, Math.max(0, ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128));
            int vv = Math.min(255, Math.max(0, ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128));
            penYuv[rowOff + x] = (a << 24) | (yv << 16) | (uv << 8) | vv;
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
            anyPen = true;
          }
        }
        if (!anyPen) penYuv = null;
      }

      if (!anyMosaic && !anyPen) return null;
      return new FrameMarkup(block, cols, rows, mask, anyMosaic, penYuv, minX, minY, maxX, maxY, anyPen);
    }

    void apply(Image dst, int w, int h) {
      Image.Plane[] planes = dst.getPlanes();
      ByteBuffer yBuf = planes[0].getBuffer();
      ByteBuffer uBuf = planes[1].getBuffer();
      ByteBuffer vBuf = planes[2].getBuffer();
      int yStride = planes[0].getRowStride();
      int uvStride = planes[1].getRowStride();
      int uvPixel = planes[1].getPixelStride();

      if (hasMosaic && mosaicMask != null) {
        int halfBlock = block / 2;
        for (int by = 0; by < rows; by++) {
          for (int bx = 0; bx < cols; bx++) {
            if (!mosaicMask[by * cols + bx]) continue;
            int x0 = bx * block, y0 = by * block;
            int x1 = Math.min(w, x0 + block), y1 = Math.min(h, y0 + block);
            int sumY = 0, countY = 0;
            for (int y = y0; y < y1; y++) {
              int ro = y * yStride;
              for (int x = x0; x < x1; x++) {
                sumY += yBuf.get(ro + x) & 0xff;
                countY++;
              }
            }
            byte avgY = (byte) (countY > 0 ? sumY / countY : 128);
            for (int y = y0; y < y1; y++) {
              int ro = y * yStride;
              for (int x = x0; x < x1; x++) {
                yBuf.put(ro + x, avgY);
              }
            }

            int ux0 = bx * halfBlock, uy0 = by * halfBlock;
            int ux1 = Math.min(w / 2, ux0 + halfBlock), uy1 = Math.min(h / 2, uy0 + halfBlock);
            int sumU = 0, sumV = 0, countUV = 0;
            for (int y = uy0; y < uy1; y++) {
              int ro = y * uvStride;
              for (int x = ux0; x < ux1; x++) {
                int idx = ro + x * uvPixel;
                sumU += uBuf.get(idx) & 0xff;
                sumV += vBuf.get(idx) & 0xff;
                countUV++;
              }
            }
            if (countUV > 0) {
              byte avgU = (byte) (sumU / countUV);
              byte avgV = (byte) (sumV / countUV);
              for (int y = uy0; y < uy1; y++) {
                int ro = y * uvStride;
                for (int x = ux0; x < ux1; x++) {
                  int idx = ro + x * uvPixel;
                  uBuf.put(idx, avgU);
                  vBuf.put(idx, avgV);
                }
              }
            }
          }
        }
      }

      if (hasPen && penYuv != null) {
        for (int y = penMinY; y <= penMaxY; y++) {
          int pRow = y * w;
          int yRow = y * yStride;
          int uvRow = (y >> 1) * uvStride;
          boolean evenY = (y & 1) == 0;
          for (int x = penMinX; x <= penMaxX; x++) {
            int packed = penYuv[pRow + x];
            int a = (packed >>> 24) & 0xff;
            if (a == 0) continue;
            int py = (packed >> 16) & 0xff;
            int yi = yRow + x;
            int curY = yBuf.get(yi) & 0xff;
            yBuf.put(yi, (byte) ((py * a + curY * (255 - a)) / 255));
            if (evenY && (x & 1) == 0) {
              int pu = (packed >> 8) & 0xff;
              int pv = packed & 0xff;
              int cIdx = uvRow + (x >> 1) * uvPixel;
              int curU = uBuf.get(cIdx) & 0xff;
              int curV = vBuf.get(cIdx) & 0xff;
              uBuf.put(cIdx, (byte) ((pu * a + curU * (255 - a)) / 255));
              vBuf.put(cIdx, (byte) ((pv * a + curV * (255 - a)) / 255));
            }
          }
        }
      }
    }
  }

  static void export(
      File src,
      File dest,
      long start,
      long end,
      boolean mute,
      int rotation,
      boolean x,
      boolean y,
      float hue,
      int fps,
      long bitrate)
      throws IOException {
    export(src, dest, start, end, mute, rotation, x, y, hue, fps, bitrate, null);
  }

  static void export(
      File src,
      File dest,
      long start,
      long end,
      boolean mute,
      int rotation,
      boolean x,
      boolean y,
      float hue,
      int fps,
      long bitrate,
      List<VideoEditor.Stroke> strokes)
      throws IOException {
    MediaExtractor reader = new MediaExtractor();
    MediaCodec decoder = null, encoder = null;
    MediaMuxer mux = null;
    boolean complete = false;
    try {
      reader.setDataSource(src.getPath());
      int video = -1, audio = -1;
      for (int i = 0; i < reader.getTrackCount(); i++) {
        String mime = reader.getTrackFormat(i).getString(MediaFormat.KEY_MIME, "");
        if (video < 0 && mime.startsWith("video/")) video = i;
        if (audio < 0 && !mute && mime.startsWith("audio/")) audio = i;
      }
      Disk.check(video >= 0, "Missing video track");
      MediaFormat input = reader.getTrackFormat(video);
      int w = input.getInteger(MediaFormat.KEY_WIDTH), h = input.getInteger(MediaFormat.KEY_HEIGHT);
      int transfer = input.getInteger(MediaFormat.KEY_COLOR_TRANSFER, 0);
      Disk.check(
          (w | h) % 2 == 0
              && transfer != MediaFormat.COLOR_TRANSFER_HLG
              && transfer != MediaFormat.COLOR_TRANSFER_ST2084,
          UNSUPPORTED);
      int sourceAngle = input.getInteger(MediaFormat.KEY_ROTATION, 0);
      int displayAngle = (sourceAngle + rotation) % 360;
      FrameMarkup overlay = FrameMarkup.build(w, h, displayAngle, strokes);

      input.setInteger(MediaFormat.KEY_ROTATION, 0);
      input.setInteger(MediaFormat.KEY_COLOR_FORMAT, YUV);
      decoder = MediaCodec.createDecoderByType(input.getString(MediaFormat.KEY_MIME));
      decoder.configure(input, null, null, 0);
      MediaFormat output = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
      output.setInteger(MediaFormat.KEY_COLOR_FORMAT, YUV);
      output.setInteger(
          MediaFormat.KEY_BIT_RATE, (int) Math.min(80000000L, Math.max(100000, bitrate)));
      output.setInteger(MediaFormat.KEY_FRAME_RATE, Math.max(1, fps));
      output.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
      for (String key :
          new String[] {
            MediaFormat.KEY_COLOR_STANDARD,
            MediaFormat.KEY_COLOR_RANGE,
            MediaFormat.KEY_COLOR_TRANSFER
          }) if (input.containsKey(key)) output.setInteger(key, input.getInteger(key));
      encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
      encoder.configure(output, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
      encoder.start();
      decoder.start();
      mux = new MediaMuxer(dest.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
      mux.setOrientationHint(displayAngle);
      int sound = audio < 0 ? -1 : mux.addTrack(reader.getTrackFormat(audio));
      reader.selectTrack(video);
      reader.seekTo(start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
      boolean sideways = sourceAngle % 180 != 0;
      new VideoTransform(sideways ? y : x, sideways ? x : y, hue, overlay)
          .run(reader, decoder, encoder, mux, start, end, w, h);
      if (sound >= 0) {
        reader.unselectTrack(video);
        reader.selectTrack(audio);
        reader.seekTo(start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        ByteBuffer chunk = ByteBuffer.allocateDirect(1024 * 1024);
        while (reader.getSampleTime() >= 0 && (end <= 0 || reader.getSampleTime() <= end)) {
          Disk.checkpoint(0);
          long pts = reader.getSampleTime() - start;
          if (pts >= 0) {
            chunk.clear();
            int size = reader.readSampleData(chunk, 0);
            Disk.check(size > 0, "Unreadable audio");
            info.set(0, size, pts, reader.getSampleFlags() & MediaCodec.BUFFER_FLAG_KEY_FRAME);
            mux.writeSampleData(sound, chunk, info);
          }
          if (!reader.advance()) break;
        }
      }
      mux.stop();
      complete = true;
    } finally {
      reader.release();
      if (decoder != null) decoder.release();
      if (encoder != null) encoder.release();
      if (mux != null)
        try {
          mux.release();
        } catch (RuntimeException ignored) {
        }
      if (!complete) dest.delete();
    }
  }

  private void run(
      MediaExtractor reader,
      MediaCodec dec,
      MediaCodec enc,
      MediaMuxer mux,
      long start,
      long end,
      int w,
      int h)
      throws IOException {
    MediaCodec.BufferInfo frame = new MediaCodec.BufferInfo(), packet = new MediaCodec.BufferInfo();
    boolean inputDone = false, sentEnd = false, written = false;
    int track = -1, pending = -1;
    long last = SystemClock.elapsedRealtime();
    while (true) {
      Disk.checkpoint(0);
      Disk.check(SystemClock.elapsedRealtime() - last < 20000, "Video encoder stalled");
      int out = enc.dequeueOutputBuffer(packet, sentEnd ? 10000 : 0);
      if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
        track = mux.addTrack(enc.getOutputFormat());
        mux.start();
      } else if (out >= 0) {
        if (packet.size > 0 && (packet.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
          mux.writeSampleData(track, enc.getOutputBuffer(out), packet);
          written = true;
        }
        enc.releaseOutputBuffer(out, false);
        if ((packet.flags & EOS) != 0) break;
        last = SystemClock.elapsedRealtime();
        continue;
      }
      if (sentEnd) continue;
      if (!inputDone) {
        int in = dec.dequeueInputBuffer(0);
        if (in >= 0) {
          long pts = reader.getSampleTime();
          inputDone = pts < 0 || (end > 0 && pts > end + 1000000);
          int size = inputDone ? 0 : reader.readSampleData(dec.getInputBuffer(in), 0);
          Disk.check(size >= 0, "Unreadable frame");
          dec.queueInputBuffer(in, 0, size, inputDone ? 0 : pts, inputDone ? EOS : 0);
          if (!inputDone) reader.advance();
        }
      }
      if (pending < 0) pending = dec.dequeueOutputBuffer(frame, 2500);
      if (pending < 0) continue;
      long pts = frame.presentationTimeUs;
      boolean keep = frame.size > 0 && pts >= start && (end <= 0 || pts <= end);
      if (keep || (frame.flags & EOS) != 0) {
        int in = enc.dequeueInputBuffer(2500);
        if (in < 0) continue;
        if (keep) {
          try (Image src = dec.getOutputImage(pending);
              Image dst = enc.getInputImage(in)) {
            transform(src, dst, w, h);
          }
        }
        sentEnd = (frame.flags & EOS) != 0;
        enc.queueInputBuffer(
            in, 0, keep ? w * h * 3 / 2 : 0, Math.max(0, pts - start), sentEnd ? EOS : 0);
      }
      dec.releaseOutputBuffer(pending, false);
      pending = -1;
      last = SystemClock.elapsedRealtime();
    }
    Disk.check(written, "No video frames to export");
  }

  private void transform(Image src, Image dst, int w, int h) throws IOException {
    Disk.check(
        src != null
            && dst != null
            && src.getFormat() == ImageFormat.YUV_420_888
            && dst.getFormat() == ImageFormat.YUV_420_888,
        UNSUPPORTED);
    Rect crop = src.getCropRect();
    Disk.check(crop.width() == w && crop.height() == h, UNSUPPORTED);
    Image.Plane[] a = src.getPlanes(), b = dst.getPlanes();
    ByteBuffer y = a[0].getBuffer(), target = b[0].getBuffer();
    byte[] row = new byte[w];
    for (int j = 0; j < h; j++) {
      y.position((crop.top + (flipY ? h - j - 1 : j)) * a[0].getRowStride() + crop.left);
      y.get(row);
      if (flipX)
        for (int i = 0; i < w / 2; i++) {
          byte tmp = row[i];
          row[i] = row[w - 1 - i];
          row[w - 1 - i] = tmp;
        }
      target.position(j * b[0].getRowStride());
      target.put(row);
    }
    chroma(
        a[1].getBuffer(),
        a[2].getBuffer(),
        b[1].getBuffer(),
        b[2].getBuffer(),
        a[1].getRowStride(),
        a[1].getPixelStride(),
        b[1].getRowStride(),
        b[1].getPixelStride(),
        crop.left / 2,
        crop.top / 2,
        w / 2,
        h / 2);
    if (markup != null) {
      markup.apply(dst, w, h);
    }
  }

  void chroma(
      ByteBuffer u,
      ByteBuffer v,
      ByteBuffer outU,
      ByteBuffer outV,
      int stride,
      int pixel,
      int outStride,
      int outPixel,
      int left,
      int top,
      int width,
      int height) {
    for (int j = 0; j < height; j++) {
      int base = (top + (flipY ? height - 1 - j : j)) * stride + left * pixel;
      for (int i = 0; i < width; i++) {
        int src = base + (flipX ? width - 1 - i : i) * pixel;
        int cb = (u.get(src) & 255) - 128, cr = (v.get(src) & 255) - 128;
        int dst = j * outStride + i * outPixel;
        outU.put(dst, channel(cos * cb + sin * cr));
        outV.put(dst, channel(cos * cr - sin * cb));
      }
    }
  }

  private static byte channel(int value) {
    return (byte) Math.min(255, Math.max(0, 128 + ((value + 512) >> 10)));
  }
}
