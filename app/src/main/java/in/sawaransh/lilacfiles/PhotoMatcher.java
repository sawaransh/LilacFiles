package in.sawaransh.lilacfiles;

import java.io.*;
import java.util.*;

/**
 * Platform-neutral, streaming candidate index for exact duplicates and perceptual photo matching.
 * Combines a 128-bit 2D gradient dHash (horizontal + vertical), 9-band LSH recall, and
 * exposure-normalized YCbCr structural cross-correlation (NCC) over area-averaged 9x9 thumbnails.
 */
final class PhotoMatcher<T> {
  interface Fingerprints<T> {
    long prefix(T item) throws IOException;

    String full(T item) throws IOException;
  }

  static final class VisualMatch<T> {
    final T anchor;
    final int score; // 85..99 perceptual similarity score

    VisualMatch(T anchor, int score) {
      this.anchor = anchor;
      this.score = score;
    }
  }

  // Unique sizes do not touch the disk. Repeated sizes first compare a cheap sample.
  private final Map<Long, T> sizes = new HashMap<>();
  private final Map<Long, Map<Long, T>> prefixes = new HashMap<>();
  private final Map<String, T> contents = new HashMap<>();

  T exact(T item, long bytes, Fingerprints<T> io) throws IOException {
    if (bytes <= 0) return null;
    T first = sizes.putIfAbsent(bytes, item);
    if (first == null) return null;
    Map<Long, T> bucket = prefixes.computeIfAbsent(bytes, n -> new HashMap<>());
    if (bucket.isEmpty()) {
      try {
        bucket.put(io.prefix(first), first);
      } catch (IOException e) {
        sizes.put(bytes, item);
        throw e;
      }
    }
    long sample = io.prefix(item);
    T candidate = bucket.putIfAbsent(sample, item);
    if (candidate == null) return null;
    String digest;
    try {
      digest = io.full(candidate);
    } catch (IOException e) {
      bucket.put(sample, item);
      throw e;
    }
    contents.putIfAbsent(digest, candidate);
    String key = io.full(item);
    T anchor = contents.putIfAbsent(key, item);
    return anchor == item ? null : anchor;
  }

  static final class Sample<T> {
    final T first;
    final float aspect;
    final long hashH, hashV;
    final int meanY, madY;
    final float normLen;
    final short[] normY = new short[64];
    final short[] cb = new short[64];
    final short[] cr = new short[64];
    final int coarseSignature;

    Sample(T item, int[] rgb9x9, float ratio) {
      first = item;
      aspect = ratio;

      int[] luma9x9 = new int[81];
      for (int i = 0; i < 81; i++) {
        int c = rgb9x9[i];
        int r = (c >>> 16) & 255, g = (c >>> 8) & 255, b = c & 255;
        luma9x9[i] = (77 * r + 150 * g + 29 * b) >> 8;
      }

      long hh = 0L, hv = 0L;
      int sumY = 0;
      int[] y64 = new int[64];
      for (int row = 0; row < 8; row++) {
        int base = row * 9;
        for (int col = 0; col < 8; col++) {
          int idx64 = (row << 3) | col;
          int c00 = luma9x9[base + col];
          int c01 = luma9x9[base + col + 1];
          int c10 = luma9x9[base + 9 + col];
          hh = (hh << 1) | (c00 > c01 ? 1L : 0L);
          hv = (hv << 1) | (c00 > c10 ? 1L : 0L);

          // 2x2 cell average gives smooth 8x8 interior block colors
          int c11 = luma9x9[base + 9 + col + 1];
          int yVal = (c00 + c01 + c10 + c11 + 2) >> 2;
          y64[idx64] = yVal;
          sumY += yVal;

          int px = rgb9x9[base + col];
          int r = (px >>> 16) & 255, g = (px >>> 8) & 255, b = px & 255;
          cb[idx64] = (short) (((-43 * r - 85 * g + 128 * b) >> 8) + 128);
          cr[idx64] = (short) (((128 * r - 107 * g - 21 * b) >> 8) + 128);
        }
      }
      hashH = hh;
      hashV = hv;
      meanY = (sumY + 32) >> 6;

      int madSum = 0;
      long sqSum = 0;
      int[] quad = new int[4];
      for (int i = 0; i < 64; i++) {
        int d = y64[i] - meanY;
        normY[i] = (short) d;
        madSum += Math.abs(d);
        sqSum += (long) d * d;
        int q = ((i >> 5) << 1) | ((i & 7) >> 2);
        quad[q] += y64[i];
      }
      madY = (madSum + 32) >> 6;
      normLen = (float) Math.sqrt(Math.max(1L, sqSum));

      int qMask = 0;
      int qAvg = sumY >> 2;
      for (int q = 0; q < 4; q++) {
        int diff = (quad[q] - qAvg) >> 4; // coarse signed quadrant offset
        qMask = (qMask << 3) | (Math.max(0, Math.min(7, diff + 4)) & 7);
      }
      int aspectBucket = ratio < 0.85f ? 0 : ratio > 1.18f ? 2 : 1;
      coarseSignature = (aspectBucket << 12) | qMask;
    }

    int band(int b) {
      if (b < 4) {
        return (b << 16) | (int) ((hashH >>> (16 * b)) & 0xFFFFL);
      }
      if (b < 8) {
        int s = b - 4;
        return (b << 16) | (int) ((hashV >>> (16 * s)) & 0xFFFFL);
      }
      return (8 << 16) | (coarseSignature & 0xFFFF);
    }

    /** Returns perceptual similarity percentage (85..99), or -1 if not a reliable match. */
    int similarityScore(Sample<T> other) {
      float ratioDiff = Math.max(aspect / other.aspect, other.aspect / aspect);
      if (ratioDiff > 1.075f) return -1;

      int ham = Long.bitCount(hashH ^ other.hashH) + Long.bitCount(hashV ^ other.hashV);
      if (ham > 26) return -1;

      int meanDiff = Math.abs(meanY - other.meanY);
      if (meanDiff > 44) return -1;

      int lumaSad = 0, chromaSad = 0;
      long dot = 0;
      for (int i = 0; i < 64; i++) {
        int nyA = normY[i], nyB = other.normY[i];
        lumaSad += Math.abs(nyA - nyB);
        dot += (long) nyA * nyB;
        chromaSad += Math.abs(cb[i] - other.cb[i]) + Math.abs(cr[i] - other.cr[i]);
      }
      float avgLumaSad = lumaSad / 64f;
      float avgChromaSad = chromaSad / 64f;
      if (avgChromaSad > 18.5f || avgLumaSad > 15.5f) return -1;

      int minDetail = Math.min(madY, other.madY);
      if (minDetail < 9) {
        // Low-contrast / flat scene (dark night sky, blank page): require very strict match
        if (meanDiff > 10 || ham > 10 || avgChromaSad > 7.5f || avgLumaSad > 5.5f) return -1;
        int flatScore = 99 - Math.round(ham * 0.6f + avgChromaSad * 0.8f);
        return Math.max(88, Math.min(99, flatScore));
      }

      float ncc = dot / (normLen * other.normLen);
      if (ncc < 0.875f) return -1;
      // Tighter gate when Hamming distance is near upper bound
      if (ham > 20 && (ncc < 0.92f || avgChromaSad > 11f)) return -1;

      float structSim = (1f - ham / 128f) * 0.35f + ncc * 0.45f + (1f - avgChromaSad / 40f) * 0.20f;
      int pct = Math.round(structSim * 100f);
      return Math.max(86, Math.min(99, pct));
    }
  }

  final Map<Integer, List<Sample<T>>> buckets = new HashMap<>();

  T visuallySimilar(T item, int[] rgb, float ratio) throws IOException {
    VisualMatch<T> m = matchVisually(item, rgb, ratio);
    return m == null ? null : m.anchor;
  }

  VisualMatch<T> matchVisually(T item, int[] rgb, float ratio) throws IOException {
    if ((rgb.length != 81 && rgb.length != 72) || ratio <= 0 || !Float.isFinite(ratio))
      throw new IllegalArgumentException();
    int[] grid = rgb.length == 81 ? rgb : expand9x8To9x9(rgb);
    Sample<T> sample = new Sample<>(item, grid, ratio);

    Set<Sample<T>> checked = null;
    Sample<T> bestAnchor = null;
    int bestScore = -1;

    for (int b = 0; b < 9; b++) {
      List<Sample<T>> bucket = buckets.get(sample.band(b));
      if (bucket == null) continue;
      if (checked == null) checked = new HashSet<>();
      for (Sample<T> anchor : bucket) {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        if (!checked.add(anchor)) continue;
        int score = sample.similarityScore(anchor);
        if (score > bestScore) {
          bestScore = score;
          bestAnchor = anchor;
        }
      }
    }

    if (bestAnchor != null) {
      return new VisualMatch<>(bestAnchor.first, bestScore);
    }

    for (int b = 0; b < 9; b++) {
      buckets.computeIfAbsent(sample.band(b), x -> new ArrayList<>()).add(sample);
    }
    return null;
  }

  private static int[] expand9x8To9x9(int[] rgb72) {
    int[] out = new int[81];
    System.arraycopy(rgb72, 0, out, 0, 72);
    System.arraycopy(rgb72, 63, out, 72, 9);
    return out;
  }
}
