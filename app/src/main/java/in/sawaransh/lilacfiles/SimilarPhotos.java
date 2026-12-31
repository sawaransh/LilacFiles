package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.DuplicateScan.*;

import android.graphics.*;
import java.io.*;

/**
 * On-device perceptual and byte-exact photo matcher.
 * Decodes each photo to a 64x64 software bitmap and box-averages blocks into an anti-aliased 9x9
 * grid before matching against group anchors.
 */
final class SimilarPhotos {
  private static final int DECODE_EDGE = 64;

  final PhotoMatcher<Copy> matcher = new PhotoMatcher<>();
  final PhotoMatcher.Fingerprints<Copy> io =
      new PhotoMatcher.Fingerprints<Copy>() {
        public long prefix(Copy c) throws IOException {
          if (!c.unchanged()) throw new IOException("Photo changed");
          Disk.safe(c.file);
          java.util.zip.CRC32 crc = new java.util.zip.CRC32();
          byte[] part = new byte[8192];
          try (DataInputStream in = new DataInputStream(new FileInputStream(c.file))) {
            int n = (int) Math.min(c.size, part.length);
            in.readFully(part, 0, n);
            crc.update(part, 0, n);
          }
          return crc.getValue();
        }

        public String full(Copy c) throws IOException {
          if (!fingerprint(c)) throw new IOException("Photo changed");
          return c.hash;
        }
      };

  Copy identical(Copy item) throws IOException {
    Copy anchor = matcher.exact(item, item.size, io);
    if (anchor != null) {
      item.exactCopy = true;
      item.similarity = 100;
      if (item.pixels == 0) populateDimensions(item);
      if (anchor.pixels == 0) populateDimensions(anchor);
    }
    return anchor;
  }

  Copy add(Copy c) throws IOException {
    float[] ratio = {1f};
    Bitmap bitmap =
        ImageDecoder.decodeBitmap(
            ImageDecoder.createSource(c.file),
            (decoder, info, source) -> {
              int w = info.getSize().getWidth(), h = info.getSize().getHeight();
              c.pixels = (long) w * h;
              ratio[0] = w / (float) Math.max(1, h);
              decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
              decoder.setMemorySizePolicy(ImageDecoder.MEMORY_POLICY_LOW_RAM);
              decoder.setTargetSize(DECODE_EDGE, DECODE_EDGE);
            });
    int[] raw = new int[DECODE_EDGE * DECODE_EDGE];
    try {
      bitmap.getPixels(raw, 0, DECODE_EDGE, 0, 0, DECODE_EDGE, DECODE_EDGE);
    } finally {
      bitmap.recycle();
    }
    int[] grid9x9 = areaAverage9x9(raw, DECODE_EDGE, DECODE_EDGE);
    PhotoMatcher.VisualMatch<Copy> match = matcher.matchVisually(c, grid9x9, ratio[0]);
    if (match != null) {
      c.similarity = match.score;
      return match.anchor;
    }
    c.similarity = 100;
    return null;
  }

  private static int[] areaAverage9x9(int[] src, int w, int h) {
    int[] out = new int[81];
    for (int gy = 0; gy < 9; gy++) {
      int y0 = (gy * h) / 9;
      int y1 = Math.max(y0 + 1, ((gy + 1) * h) / 9);
      for (int gx = 0; gx < 9; gx++) {
        int x0 = (gx * w) / 9;
        int x1 = Math.max(x0 + 1, ((gx + 1) * w) / 9);
        int rSum = 0, gSum = 0, bSum = 0, count = 0;
        for (int y = y0; y < y1; y++) {
          int rowOff = y * w;
          for (int x = x0; x < x1; x++) {
            int px = src[rowOff + x];
            rSum += (px >>> 16) & 255;
            gSum += (px >>> 8) & 255;
            bSum += px & 255;
            count++;
          }
        }
        int r = (rSum + (count >> 1)) / count;
        int g = (gSum + (count >> 1)) / count;
        int b = (bSum + (count >> 1)) / count;
        out[gy * 9 + gx] = 0xFF000000 | (r << 16) | (g << 8) | b;
      }
    }
    return out;
  }

  static void populateDimensions(Copy c) {
    try {
      BitmapFactory.Options opts = new BitmapFactory.Options();
      opts.inJustDecodeBounds = true;
      BitmapFactory.decodeFile(c.file.getPath(), opts);
      if (opts.outWidth > 0 && opts.outHeight > 0) {
        c.pixels = (long) opts.outWidth * opts.outHeight;
      }
    } catch (Exception ignored) {
    }
  }

  static boolean fingerprint(Copy c) throws IOException {
    if (c.hash != null)
      return true; // Frozen scan identity. A retained copy is verified again before each move.
    try {
      String hash = Tools.hashes(c.file, false)[0];
      if (!c.unchanged()) return false;
      c.hash = hash;
      return true;
    } catch (InterruptedIOException e) {
      throw e;
    } catch (Exception e) {
      return false;
    }
  }
}
