package in.sawaransh.lilacfiles;

import android.graphics.*;
import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.List;

/**
 * Bounded, one-frame-at-a-time SDR transform & compressor.
 * Supports cropping, resolution scaling, FPS pacing, bitrate targeting, flip, hue, and pen/mosaic markup
 * while preserving timestamps and copying audio when unmuted.
 */
final class VideoTransform {
  private static final int EOS = MediaCodec.BUFFER_FLAG_END_OF_STREAM;
  private static final int YUV = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible;
  private static final String UNSUPPORTED = "This device cannot transform this video format";
  private final boolean flipX, flipY;
  private final int cos, sin;
  private final FrameMarkup markup;
  private final int cropX, cropY, cropW, cropH, outW, outH;

  VideoTransform(boolean x, boolean y, float hue) {
    this(x, y, hue, null, 0, 0, 0, 0, 0, 0);
  }

  VideoTransform(
      boolean x,
      boolean y,
      float hue,
      FrameMarkup markup,
      int cropX,
      int cropY,
      int cropW,
      int cropH,
      int outW,
      int outH) {
    flipX = x;
    flipY = y;
    cos = Math.round(1024 * (float) Math.cos(Math.PI * hue));
    sin = Math.round(1024 * (float) Math.sin(Math.PI * hue));
    this.markup = markup;
    this.cropX = cropX;
    this.cropY = cropY;
    this.cropW = cropW;
    this.cropH = cropH;
    this.outW = outW;
    this.outH = outH;
  }

  /** Computes exact encoder output dimensions (in display orientation) for live UI size/resolution preview. */
  static int[] computeOutputDimensions(
      int srcDisplayW, int srcDisplayH, RectF cropNorm, float resScale, int maxLongEdge) {
    float cw = Math.max(16f, srcDisplayW * (cropNorm == null ? 1f : cropNorm.width()));
    float ch = Math.max(16f, srcDisplayH * (cropNorm == null ? 1f : cropNorm.height()));
    float s = Math.min(1f, Math.max(0.15f, resScale));
    if (maxLongEdge > 0) {
      s = Math.min(s, maxLongEdge / Math.max(cw, ch));
    }
    boolean unchanged =
        s >= 0.999f
            && (cropNorm == null
                || (cropNorm.left <= 0.002f
                    && cropNorm.top <= 0.002f
                    && cropNorm.right >= 0.998f
                    && cropNorm.bottom >= 0.998f));
    if (unchanged) {
      return new int[] {Math.max(2, srcDisplayW & ~1), Math.max(2, srcDisplayH & ~1)};
    }
    int ow = align16(Math.round(cw * s));
    int oh = align16(Math.round(ch * s));
    return new int[] {ow, oh};
  }

  private static int align16(int v) {
    if (v <= 64) return 64;
    return ((v + 8) / 16) * 16;
  }

  /** Pre-rasterized mosaic block mask and YUV pen overlay in output encoder frame coordinates. */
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

    static FrameMarkup build(
        int outW,
        int outH,
        int displayRotation,
        RectF displayCrop,
        List<VideoEditor.Stroke> strokes) {
      if (strokes == null || strokes.isEmpty() || outW <= 0 || outH <= 0) return null;
      RectF dc = displayCrop == null ? new RectF(0, 0, 1, 1) : displayCrop;
      float dcW = Math.max(0.01f, dc.width());
      float dcH = Math.max(0.01f, dc.height());

      // First map full-frame normalized [0..1] stroke coordinates into cropped normalized [0..1] display coords:
      // cx = (dx - dc.left) / dcW, cy = (dy - dc.top) / dcH
      Matrix cropMap = new Matrix();
      cropMap.postTranslate(-dc.left, -dc.top);
      cropMap.postScale(1f / dcW, 1f / dcH);

      int rot = ((displayRotation % 360) + 360) % 360;
      Matrix toRaw = new Matrix();
      if (rot == 90) {
        toRaw.setValues(new float[] {0f, outW, 0f, -outH, 0f, outH, 0f, 0f, 1f});
      } else if (rot == 180) {
        toRaw.setValues(new float[] {-outW, 0f, outW, 0f, -outH, outH, 0f, 0f, 1f});
      } else if (rot == 270) {
        toRaw.setValues(new float[] {0f, -outW, outW, outH, 0f, 0f, 0f, 0f, 1f});
      } else {
        toRaw.setScale(outW, outH);
      }
      Matrix fullToOut = new Matrix(cropMap);
      fullToOut.postConcat(toRaw);

      float minEdge = Math.min(outW, outH) / Math.min(dcW, dcH);
      int block = Math.max(6, ((int) (Math.min(outW, outH) / 22f)) & ~1);
      int cols = (outW + block - 1) / block;
      int rows = (outH + block - 1) / block;

      boolean anyMosaic = false, anyPen = false;
      for (VideoEditor.Stroke st : strokes) {
        if (st.mosaic) anyMosaic = true;
        else anyPen = true;
      }

      boolean[] mask = null;
      if (anyMosaic) {
        Bitmap mBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ALPHA_8);
        Canvas mc = new Canvas(mBmp);
        Paint mp = new Paint(Paint.ANTI_ALIAS_FLAG);
        mp.setColor(Color.WHITE);
        mp.setStyle(Paint.Style.STROKE);
        mp.setStrokeCap(Paint.Cap.ROUND);
        mp.setStrokeJoin(Paint.Join.ROUND);
        for (VideoEditor.Stroke st : strokes) {
          if (!st.mosaic) continue;
          Path p = new Path(st.normPath);
          p.transform(fullToOut);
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
      int minX = outW, minY = outH, maxX = -1, maxY = -1;
      if (anyPen) {
        Bitmap pBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas pc = new Canvas(pBmp);
        Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
        pp.setStyle(Paint.Style.STROKE);
        pp.setStrokeCap(Paint.Cap.ROUND);
        pp.setStrokeJoin(Paint.Join.ROUND);
        for (VideoEditor.Stroke st : strokes) {
          if (st.mosaic) continue;
          Path p = new Path(st.normPath);
          p.transform(fullToOut);
          pp.setColor(st.color);
          pp.setStrokeWidth(Math.max(2f, st.normWidth * minEdge));
          pc.drawPath(p, pp);
        }
        int[] argb = new int[outW * outH];
        pBmp.getPixels(argb, 0, outW, 0, 0, outW, outH);
        pBmp.recycle();
        penYuv = new int[outW * outH];
        anyPen = false;
        for (int y = 0; y < outH; y++) {
          int rowOff = y * outW;
          for (int x = 0; x < outW; x++) {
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
      return new FrameMarkup(
          block, cols, rows, mask, anyMosaic, penYuv, minX, minY, maxX, maxY, anyPen);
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
    export(src, dest, start, end, mute, rotation, x, y, hue, fps, bitrate, null, null, 1f, 0);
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
    export(src, dest, start, end, mute, rotation, x, y, hue, fps, bitrate, strokes, null, 1f, 0);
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
      List<VideoEditor.Stroke> strokes,
      RectF cropNorm,
      float resScale,
      int maxLongEdge)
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
      int displayAngle = ((sourceAngle + rotation) % 360 + 360) % 360;
      boolean sideways = sourceAngle % 180 != 0;
      boolean rawFlipX = sideways ? y : x;
      boolean rawFlipY = sideways ? x : y;

      // Map display-space cropNorm [0..1] into unrotated raw frame coordinates
      RectF dc = cropNorm == null ? new RectF(0f, 0f, 1f, 1f) : new RectF(cropNorm);
      float rawL, rawT, rawR, rawB;
      if (displayAngle == 90) {
        rawL = dc.top;
        rawR = dc.bottom;
        rawT = 1f - dc.right;
        rawB = 1f - dc.left;
      } else if (displayAngle == 180) {
        rawL = 1f - dc.right;
        rawR = 1f - dc.left;
        rawT = 1f - dc.bottom;
        rawB = 1f - dc.top;
      } else if (displayAngle == 270) {
        rawL = 1f - dc.bottom;
        rawR = 1f - dc.top;
        rawT = dc.left;
        rawB = dc.right;
      } else {
        rawL = dc.left;
        rawR = dc.right;
        rawT = dc.top;
        rawB = dc.bottom;
      }
      // Account for mirror flips so the cropped region matches what the user saw on screen
      if (rawFlipX) {
        float nl = 1f - rawR, nr = 1f - rawL;
        rawL = nl;
        rawR = nr;
      }
      if (rawFlipY) {
        float nt = 1f - rawB, nb = 1f - rawT;
        rawT = nt;
        rawB = nb;
      }

      int cx = Math.max(0, Math.min(w - 16, Math.round(rawL * w))) & ~1;
      int cy = Math.max(0, Math.min(h - 16, Math.round(rawT * h))) & ~1;
      int cw = Math.max(16, Math.min(w - cx, Math.round((rawR - rawL) * w))) & ~1;
      int ch = Math.max(16, Math.min(h - cy, Math.round((rawB - rawT) * h))) & ~1;

      float s = Math.min(1f, Math.max(0.15f, resScale));
      if (maxLongEdge > 0) {
        s = Math.min(s, maxLongEdge / (float) Math.max(cw, ch));
      }
      int encW, encH;
      if (s >= 0.999f && cx == 0 && cy == 0 && cw == w && ch == h) {
        encW = w;
        encH = h;
      } else {
        encW = Math.min(w, align16(Math.round(cw * s)));
        encH = Math.min(h, align16(Math.round(ch * s)));
      }

      FrameMarkup overlay = FrameMarkup.build(encW, encH, displayAngle, dc, strokes);

      input.setInteger(MediaFormat.KEY_ROTATION, 0);
      input.setInteger(MediaFormat.KEY_COLOR_FORMAT, YUV);
      decoder = MediaCodec.createDecoderByType(input.getString(MediaFormat.KEY_MIME));
      decoder.configure(input, null, null, 0);
      MediaFormat output = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH);
      output.setInteger(MediaFormat.KEY_COLOR_FORMAT, YUV);
      output.setInteger(
          MediaFormat.KEY_BIT_RATE, (int) Math.min(80000000L, Math.max(100000L, bitrate)));
      int safeFps = Math.max(10, Math.min(120, fps));
      output.setInteger(MediaFormat.KEY_FRAME_RATE, safeFps);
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
      new VideoTransform(rawFlipX, rawFlipY, hue, overlay, cx, cy, cw, ch, encW, encH)
          .run(reader, decoder, encoder, mux, start, end, w, h, safeFps);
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
      int srcW,
      int srcH,
      int targetFps)
      throws IOException {
    MediaCodec.BufferInfo frame = new MediaCodec.BufferInfo(), packet = new MediaCodec.BufferInfo();
    boolean inputDone = false, sentEnd = false, written = false;
    int track = -1, pending = -1;
    long last = SystemClock.elapsedRealtime();
    long minIntervalUs = targetFps > 0 ? Math.round(1_000_000.0 / targetFps * 0.85) : 0;
    long lastKeptPts = Long.MIN_VALUE / 2;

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
      boolean inWindow = frame.size > 0 && pts >= start && (end <= 0 || pts <= end);
      boolean paceOk = !inWindow || minIntervalUs <= 0 || (pts - lastKeptPts) >= minIntervalUs;
      boolean keep = inWindow && paceOk;
      if (keep || (frame.flags & EOS) != 0) {
        int in = enc.dequeueInputBuffer(2500);
        if (in < 0) continue;
        if (keep) {
          lastKeptPts = pts;
          try (Image src = dec.getOutputImage(pending);
              Image dst = enc.getInputImage(in)) {
            transform(src, dst, srcW, srcH);
          }
        }
        sentEnd = (frame.flags & EOS) != 0;
        enc.queueInputBuffer(
            in, 0, keep ? outW * outH * 3 / 2 : 0, Math.max(0, pts - start), sentEnd ? EOS : 0);
      }
      dec.releaseOutputBuffer(pending, false);
      pending = -1;
      last = SystemClock.elapsedRealtime();
    }
    Disk.check(written, "No video frames to export");
  }

  private void transform(Image src, Image dst, int srcW, int srcH) throws IOException {
    Disk.check(
        src != null
            && dst != null
            && src.getFormat() == ImageFormat.YUV_420_888
            && dst.getFormat() == ImageFormat.YUV_420_888,
        UNSUPPORTED);
    Rect crop = src.getCropRect();
    Disk.check(crop.width() == srcW && crop.height() == srcH, UNSUPPORTED);
    Image.Plane[] a = src.getPlanes(), b = dst.getPlanes();
    ByteBuffer srcY = a[0].getBuffer(), dstY = b[0].getBuffer();
    int srcYStride = a[0].getRowStride(), dstYStride = b[0].getRowStride();

    if (cropX == 0 && cropY == 0 && cropW == srcW && cropH == srcH && outW == srcW && outH == srcH) {
      // Fast 1:1 row copy path when resolution & crop are unchanged
      byte[] row = new byte[srcW];
      for (int j = 0; j < srcH; j++) {
        srcY.position((crop.top + (flipY ? srcH - j - 1 : j)) * srcYStride + crop.left);
        srcY.get(row);
        if (flipX) {
          for (int i = 0; i < srcW / 2; i++) {
            byte tmp = row[i];
            row[i] = row[srcW - 1 - i];
            row[srcW - 1 - i] = tmp;
          }
        }
        dstY.position(j * dstYStride);
        dstY.put(row);
      }
      chroma1to1(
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
          srcW / 2,
          srcH / 2);
    } else {
      // Scaled / cropped YUV_420_888 path with anti-aliased 2x2 luma box filter when downscaling
      boolean boxFilter = cropW >= outW * 2 && cropH >= outH * 2;
      int baseLeft = crop.left + cropX;
      int baseTop = crop.top + cropY;
      int[] mapX = new int[outW];
      for (int x = 0; x < outW; x++) {
        int sx = (x * cropW) / outW;
        if (flipX) sx = cropW - 1 - sx;
        mapX[x] = baseLeft + sx;
      }
      byte[] outRow = new byte[outW];
      for (int y = 0; y < outH; y++) {
        int sy = (y * cropH) / outH;
        if (flipY) sy = cropH - 1 - sy;
        int r0 = (baseTop + sy) * srcYStride;
        if (boxFilter) {
          int r1 = (baseTop + Math.min(cropH - 1, sy + 1)) * srcYStride;
          for (int x = 0; x < outW; x++) {
            int sx0 = mapX[x];
            int sx1 = Math.min(crop.left + srcW - 1, sx0 + 1);
            int avg =
                ((srcY.get(r0 + sx0) & 0xff)
                        + (srcY.get(r0 + sx1) & 0xff)
                        + (srcY.get(r1 + sx0) & 0xff)
                        + (srcY.get(r1 + sx1) & 0xff)
                        + 2)
                    >> 2;
            outRow[x] = (byte) avg;
          }
        } else {
          for (int x = 0; x < outW; x++) {
            outRow[x] = srcY.get(r0 + mapX[x]);
          }
        }
        dstY.position(y * dstYStride);
        dstY.put(outRow);
      }

      // Chroma planes (half-resolution UV)
      ByteBuffer u = a[1].getBuffer(), v = a[2].getBuffer();
      ByteBuffer outU = b[1].getBuffer(), outV = b[2].getBuffer();
      int stride = a[1].getRowStride(), pixel = a[1].getPixelStride();
      int outStride = b[1].getRowStride(), outPixel = b[1].getPixelStride();
      int uvCropW = cropW / 2, uvCropH = cropH / 2;
      int uvOutW = outW / 2, uvOutH = outH / 2;
      int uvLeft = (crop.left + cropX) / 2, uvTop = (crop.top + cropY) / 2;
      int[] uvMapX = new int[uvOutW];
      for (int i = 0; i < uvOutW; i++) {
        int sx = (i * uvCropW) / uvOutW;
        if (flipX) sx = uvCropW - 1 - sx;
        uvMapX[i] = (uvLeft + sx) * pixel;
      }
      for (int j = 0; j < uvOutH; j++) {
        int sy = (j * uvCropH) / uvOutH;
        if (flipY) sy = uvCropH - 1 - sy;
        int rowBase = (uvTop + sy) * stride;
        int dstRow = j * outStride;
        for (int i = 0; i < uvOutW; i++) {
          int sIdx = rowBase + uvMapX[i];
          int cb = (u.get(sIdx) & 255) - 128, cr = (v.get(sIdx) & 255) - 128;
          int dIdx = dstRow + i * outPixel;
          outU.put(dIdx, channel(cos * cb + sin * cr));
          outV.put(dIdx, channel(cos * cr - sin * cb));
        }
      }
    }

    if (markup != null) {
      markup.apply(dst, outW, outH);
    }
  }

  private void chroma1to1(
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
