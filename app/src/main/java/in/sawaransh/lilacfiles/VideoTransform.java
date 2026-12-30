package in.sawaransh.lilacfiles;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.nio.ByteBuffer;

/** Bounded, one-frame-at-a-time SDR transform. Preserve timestamps and copy the audio track. */
final class VideoTransform {
  private static final int EOS = MediaCodec.BUFFER_FLAG_END_OF_STREAM;
  private static final int YUV = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible;
  private static final String UNSUPPORTED = "This device cannot transform this video format";
  private final boolean flipX, flipY;
  private final int cos, sin;

  VideoTransform(boolean x, boolean y, float hue) {
    flipX = x;
    flipY = y;
    cos = Math.round(1024 * (float) Math.cos(Math.PI * hue));
    sin = Math.round(1024 * (float) Math.sin(Math.PI * hue));
  }

  static void export(File src, File dest, long start, long end, boolean mute, int rotation,
      boolean x, boolean y, float hue, int fps, long bitrate) throws IOException {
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
      Disk.check((w | h) % 2 == 0 && transfer != MediaFormat.COLOR_TRANSFER_HLG
          && transfer != MediaFormat.COLOR_TRANSFER_ST2084, UNSUPPORTED);
      int sourceAngle = input.getInteger(MediaFormat.KEY_ROTATION, 0);
      input.setInteger(MediaFormat.KEY_ROTATION, 0);
      input.setInteger(MediaFormat.KEY_COLOR_FORMAT, YUV);
      decoder = MediaCodec.createDecoderByType(input.getString(MediaFormat.KEY_MIME));
      decoder.configure(input, null, null, 0);
      MediaFormat output = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
      output.setInteger(MediaFormat.KEY_COLOR_FORMAT, YUV);
      output.setInteger(MediaFormat.KEY_BIT_RATE, (int) Math.min(80000000L, Math.max(100000, bitrate)));
      output.setInteger(MediaFormat.KEY_FRAME_RATE, Math.max(1, fps));
      output.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
      for (String key : new String[] {MediaFormat.KEY_COLOR_STANDARD, MediaFormat.KEY_COLOR_RANGE,
          MediaFormat.KEY_COLOR_TRANSFER})
        if (input.containsKey(key)) output.setInteger(key, input.getInteger(key));
      encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
      encoder.configure(output, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
      encoder.start();
      decoder.start();
      mux = new MediaMuxer(dest.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
      mux.setOrientationHint((sourceAngle + rotation) % 360);
      int sound = audio < 0 ? -1 : mux.addTrack(reader.getTrackFormat(audio));
      reader.selectTrack(video);
      reader.seekTo(start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
      boolean sideways = sourceAngle % 180 != 0;
      new VideoTransform(sideways ? y : x, sideways ? x : y, hue)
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
      if (mux != null) try { mux.release(); } catch (RuntimeException ignored) {}
      if (!complete) dest.delete();
    }
  }

  private void run(MediaExtractor reader, MediaCodec dec, MediaCodec enc, MediaMuxer mux,
      long start, long end, int w, int h) throws IOException {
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
          try (Image src = dec.getOutputImage(pending); Image dst = enc.getInputImage(in)) {
            transform(src, dst, w, h);
          }
        }
        sentEnd = (frame.flags & EOS) != 0;
        enc.queueInputBuffer(in, 0, keep ? w * h * 3 / 2 : 0, Math.max(0, pts - start),
            sentEnd ? EOS : 0);
      }
      dec.releaseOutputBuffer(pending, false);
      pending = -1;
      last = SystemClock.elapsedRealtime();
    }
    Disk.check(written, "No video frames to export");
  }

  private void transform(Image src, Image dst, int w, int h) throws IOException {
    Disk.check(src != null && dst != null && src.getFormat() == ImageFormat.YUV_420_888
        && dst.getFormat() == ImageFormat.YUV_420_888, UNSUPPORTED);
    Rect crop = src.getCropRect();
    Disk.check(crop.width() == w && crop.height() == h, UNSUPPORTED);
    Image.Plane[] a = src.getPlanes(), b = dst.getPlanes();
    ByteBuffer y = a[0].getBuffer(), target = b[0].getBuffer();
    byte[] row = new byte[w];
    for (int j = 0; j < h; j++) {
      y.position((crop.top + (flipY ? h - j - 1 : j)) * a[0].getRowStride() + crop.left);
      y.get(row);
      if (flipX) for (int i = 0; i < w / 2; i++) {
        byte tmp = row[i];
        row[i] = row[w - 1 - i];
        row[w - 1 - i] = tmp;
      }
      target.position(j * b[0].getRowStride());
      target.put(row);
    }
    chroma(a[1].getBuffer(), a[2].getBuffer(), b[1].getBuffer(), b[2].getBuffer(),
        a[1].getRowStride(), a[1].getPixelStride(), b[1].getRowStride(), b[1].getPixelStride(),
        crop.left / 2, crop.top / 2, w / 2, h / 2);
  }

  void chroma(ByteBuffer u, ByteBuffer v, ByteBuffer outU, ByteBuffer outV, int stride, int pixel,
      int outStride, int outPixel, int left, int top, int width, int height) {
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
