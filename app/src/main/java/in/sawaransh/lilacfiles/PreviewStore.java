package in.sawaransh.lilacfiles;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.LruCache;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Session-only compressed previews behind the hot bitmap cache. Never scans storage on launch. */
final class PreviewStore implements Closeable {
  private static final int SEGMENT = 16 << 20;
  // Keep a tiny immediately drawable copy even after the full tile leaves the bitmap LRU.
  private final LruCache<String, Bitmap> small =
      new LruCache<String, Bitmap>(
          (int) Math.min(16L << 20, Runtime.getRuntime().maxMemory() / 24)) {
        protected int sizeOf(String key, Bitmap value) {
          return value.getAllocationByteCount() + 128;
        }
      };

  Bitmap placeholder(String key) {
    return small.get(key);
  }

  void trim() {
    small.evictAll();
  }

  private void remember(String key, Bitmap bitmap) {
    if (closed || small.get(key) != null) return;
    int w = bitmap.getWidth(), h = bitmap.getHeight();
    float factor = Math.min(1f, 48f / Math.max(w, h));
    Bitmap mini =
        Bitmap.createBitmap(
            Math.max(1, Math.round(w * factor)),
            Math.max(1, Math.round(h * factor)),
            bitmap.hasAlpha() ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565);
    new Canvas(mini)
        .drawBitmap(
            bitmap,
            null,
            new Rect(0, 0, mini.getWidth(), mini.getHeight()),
            new Paint(Paint.FILTER_BITMAP_FLAG));
    small.put(key, mini);
  }

  private final Map<String, Boolean> missing =
      Collections.synchronizedMap(
          new LinkedHashMap<String, Boolean>(128, .75f, true) {
            protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) {
              return size() > 8192;
            }
          });
  private final ThreadPoolExecutor encoder =
      new ThreadPoolExecutor(
          0,
          1,
          10,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(5),
          new ThreadPoolExecutor.CallerRunsPolicy());
  private final ArrayDeque<Segment> segments = new ArrayDeque<>();
  private volatile boolean closed;

  private static final class Segment implements Closeable {
    final RandomAccessFile file;
    final Map<String, int[]> offsets = new HashMap<>();
    int end;

    Segment(File dir) throws IOException {
      File temp = File.createTempFile("previews-", ".tmp", dir);
      file = new RandomAccessFile(temp, "rw");
      // Unlink immediately. Android frees the data even if the process is killed.
      if (!temp.delete()) {
        file.close();
        throw new IOException("Cannot create private preview cache");
      }
    }

    public void close() {
      try {
        file.close();
      } catch (IOException ignored) {
      }
    }
  }

  boolean missing(String key) {
    return missing.get(key) != null;
  }

  void noArtwork(String key) {
    missing.put(key, true);
  }

  Bitmap get(String key) {
    try {
      byte[] bytes = read(key);
      if (bytes == null) return null;
      Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
      if (bitmap != null) remember(key, bitmap);
      return bitmap;
    } catch (IOException ignored) {
      return null;
    }
  }

  private synchronized byte[] read(String key) throws IOException {
    for (Segment segment : segments) {
      int[] pos = segment.offsets.get(key);
      if (pos == null) continue;
      byte[] bytes = new byte[pos[1]];
      segment.file.seek(pos[0]);
      segment.file.readFully(bytes);
      return bytes;
    }
    return null;
  }

  void save(File dir, String key, Bitmap bitmap) {
    if (closed) return;
    remember(key, bitmap);
    if (bitmap.getAllocationByteCount() > (4 << 20)) return;
    encoder.execute(
        () -> {
          try {

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Bitmap.CompressFormat format =
                bitmap.hasAlpha() ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.JPEG;
            if (bitmap.compress(format, 91, out)) write(dir, key, out.toByteArray());
          } catch (IOException | RuntimeException | OutOfMemoryError ignored) {
            // A full cache partition must never prevent viewing the original.
          }
        });
  }

  private synchronized void write(File dir, String key, byte[] bytes) throws IOException {
    if (closed || bytes.length > SEGMENT) return;
    Segment current = segments.peekFirst();
    if (current == null || current.end + bytes.length > SEGMENT || current.offsets.size() >= 4096) {
      if (segments.size() == 6) segments.removeLast().close();
      current = new Segment(dir);
      segments.addFirst(current);
    }
    current.file.seek(current.end);
    current.file.write(bytes);
    current.offsets.put(key, new int[] {current.end, bytes.length});
    current.end += bytes.length;
  }

  public void close() {
    closed = true;
    trim();
    encoder.shutdownNow();
    synchronized (this) {
      for (Segment segment : segments) segment.close();
      segments.clear();
    }
  }
}
