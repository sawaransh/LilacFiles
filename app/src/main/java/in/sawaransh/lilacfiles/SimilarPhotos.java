package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.DuplicateScan.*;

import android.graphics.*;
import java.io.*;
import java.util.*;

/** Compare tiny software thumbnails on device. Match only against the group's anchor. */
final class SimilarPhotos {
  static final class Sample {
    Copy first;
    final int[] colors = new int[72];
    final float aspect;
    long hash;

    Sample(Bitmap bitmap, float ratio) {
      aspect = ratio;
      bitmap.getPixels(colors, 0, 9, 0, 0, 9, 8);
      for (int i = 0; i < 72; i++)
        if (i % 9 != 8) hash = (hash << 1) | (luma(colors[i]) > luma(colors[i + 1]) ? 1 : 0);
    }

    int luma(int c) {
      return Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c);
    }

    boolean matches(Sample other) {
      if (Math.abs(aspect / other.aspect - 1) > .06 || Long.bitCount(hash ^ other.hash) > 4)
        return false;
      int diff = 0;
      for (int i = 0; i < 72; i++) {
        int a = colors[i], b = other.colors[i];
        diff +=
            Math.abs(Color.red(a) - Color.red(b))
                + Math.abs(Color.green(a) - Color.green(b))
                + Math.abs(Color.blue(a) - Color.blue(b));
        if (diff > 72 * 3 * 16) return false;
      }
      return true;
    }

    // Four or fewer changed bits leave at least one of five bands intact.
    int band(int b) {
      return (b << 13) | (int) ((hash >>> (13 * b)) & 8191);
    }
  }

  final Map<Integer, List<Sample>> buckets = new HashMap<>();

  Copy add(Copy c) throws IOException {
    float[] ratio = {1};
    Bitmap bitmap =
        ImageDecoder.decodeBitmap(
            ImageDecoder.createSource(c.file),
            (decoder, info, source) -> {
              c.pixels = (long) info.getSize().getWidth() * info.getSize().getHeight();
              ratio[0] = info.getSize().getWidth() / (float) info.getSize().getHeight();
              decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
              decoder.setTargetSize(9, 8);
            });
    Sample sample;
    try {
      sample = new Sample(bitmap, ratio[0]);
    } finally {
      bitmap.recycle();
    }
    for (int b = 0; b < 5; b++) {
      List<Sample> bucket = buckets.get(sample.band(b));
      if (bucket != null)
        for (Sample anchor : bucket) {
          if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
          if (sample.matches(anchor)) return anchor.first;
        }
    }
    sample.first = c;
    for (int b = 0; b < 5; b++)
      buckets.computeIfAbsent(sample.band(b), x -> new ArrayList<>()).add(sample);
    return null;
  }

  static boolean fingerprint(Copy c) throws IOException {
    if (c.hash != null) return true;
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
