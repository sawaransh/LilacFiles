package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.DuplicateScan.*;

import android.graphics.*;
import java.io.*;
import java.util.*;

/** Compare tiny software thumbnails on device. Match only against the group's anchor. */
final class SimilarPhotos {
  static final class Sample {
    final List<Copy> copies = new ArrayList<>();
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

  final List<Sample> anchors = new ArrayList<>();
  final Map<Integer, List<Sample>> buckets = new HashMap<>();

  void add(Copy c) throws IOException {
    float[] ratio = {1};
    Bitmap bitmap =
        ImageDecoder.decodeBitmap(
            ImageDecoder.createSource(c.file),
            (decoder, info, source) -> {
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
          if (sample.matches(anchor)) {
            anchor.copies.add(c);
            return;
          }
        }
    }
    sample.copies.add(c);
    anchors.add(sample);
    for (int b = 0; b < 5; b++)
      buckets.computeIfAbsent(sample.band(b), x -> new ArrayList<>()).add(sample);
  }

  void finish(DuplicateScan scan) throws IOException {
    for (Sample anchor : anchors) {
      if (anchor.copies.size() < 2) continue;
      List<Copy> verified = new ArrayList<>();
      for (Copy c : anchor.copies) {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        try {
          c.hash = Tools.hashes(c.file, false)[0];
          if (c.unchanged()) verified.add(c);
          else scan.skipped++;
        } catch (InterruptedIOException stop) {
          throw stop;
        } catch (Exception e) {
          scan.skipped++;
        }
      }
      if (verified.size() > 1) scan.groups.add(new Group(verified));
    }
    scan.groups.sort(Comparator.comparingInt((Group g) -> g.files.size()).reversed());
  }
}
