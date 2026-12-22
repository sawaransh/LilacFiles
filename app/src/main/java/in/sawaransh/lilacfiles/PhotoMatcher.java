package in.sawaransh.lilacfiles;

import java.io.*;
import java.util.*;

/**
 * Platform-neutral, streaming candidate index. Adapters supply bytes or a normalized 9x8 RGB
 * thumbnail.
 */
final class PhotoMatcher<T> {
  interface Fingerprints<T> {
    long prefix(T item) throws IOException;

    String full(T item) throws IOException;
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
    final int[] colors;
    final float aspect;
    long hash;

    Sample(T item, int[] rgb, float ratio) {
      first = item;
      colors = rgb.clone();
      aspect = ratio;

      for (int i = 0; i < 72; i++)
        if (i % 9 != 8) hash = (hash << 1) | (luma(colors[i]) > luma(colors[i + 1]) ? 1 : 0);
    }

    int red(int c) {
      return (c >>> 16) & 255;
    }

    int green(int c) {
      return (c >>> 8) & 255;
    }

    int blue(int c) {
      return c & 255;
    }

    int luma(int c) {
      return red(c) * 3 + green(c) * 6 + blue(c);
    }

    boolean matches(Sample<T> other) {
      if (Math.abs(aspect / other.aspect - 1) > .06 || Long.bitCount(hash ^ other.hash) > 4)
        return false;
      int diff = 0;
      for (int i = 0; i < 72; i++) {
        int a = colors[i], b = other.colors[i];
        diff +=
            Math.abs(red(a) - red(b)) + Math.abs(green(a) - green(b)) + Math.abs(blue(a) - blue(b));
        if (diff > 72 * 3 * 16) return false;
      }
      return true;
    }

    // Four or fewer changed bits leave at least one of five bands intact.
    int band(int b) {
      return (b << 13) | (int) ((hash >>> (13 * b)) & 8191);
    }
  }

  final Map<Integer, List<Sample<T>>> buckets = new HashMap<>();

  T visuallySimilar(T item, int[] rgb, float ratio) throws IOException {
    if (rgb.length != 72 || ratio <= 0 || !Float.isFinite(ratio))
      throw new IllegalArgumentException();
    Sample<T> sample = new Sample<>(item, rgb, ratio);
    for (int b = 0; b < 5; b++) {
      List<Sample<T>> bucket = buckets.get(sample.band(b));
      if (bucket != null)
        for (Sample<T> anchor : bucket) {
          if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
          if (sample.matches(anchor)) return anchor.first;
        }
    }

    for (int b = 0; b < 5; b++)
      buckets.computeIfAbsent(sample.band(b), x -> new ArrayList<>()).add(sample);
    return null;
  }
}
