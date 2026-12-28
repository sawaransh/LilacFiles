package in.sawaransh.lilacfiles;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Session-only compressed previews behind the hot bitmap cache. Never scans storage on launch. */
final class PreviewStore implements Closeable {
  private static final int SEGMENT = 16 << 20;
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
          new ThreadPoolExecutor.DiscardPolicy());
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
      return bytes == null ? null : BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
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
    if (closed || bitmap.getAllocationByteCount() > (4 << 20)) return;
    encoder.execute(
        () -> {
          try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 91, out))
              write(dir, key, out.toByteArray());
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
    encoder.shutdownNow();
    synchronized (this) {
      for (Segment segment : segments) segment.close();
      segments.clear();
    }
  }
}
