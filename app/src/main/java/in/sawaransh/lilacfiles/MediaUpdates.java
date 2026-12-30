package in.sawaransh.lilacfiles;

import android.content.Context;
import android.media.MediaScannerConnection;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Publish completed filesystem changes to Android's media index off the transfer and UI threads. */
final class MediaUpdates {
  private static final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final Map<File, File> changes = new LinkedHashMap<>();

  void add(File oldPath, File destination) {
    changes.put(destination, oldPath);
  }

  void publish(Context context) {
    publish(context, true);
  }

  // Moves into private storage must only notify Android about the former public paths.
  void publish(Context context, boolean includeDestination) {
    if (changes.isEmpty()) return;
    Context app = context.getApplicationContext();
    worker.execute(() -> batches(includeDestination, paths -> {
      try {
        MediaScannerConnection.scanFile(app, paths, null, null);
      } catch (RuntimeException unavailable) {
        // A provider error must not turn a completed transfer into a failed one.
        android.util.Log.w("LilacFiles", "Media scanner unavailable");
      }
    }));
  }

  void batches(Consumer<String[]> scan) {
    batches(true, scan);
  }

  void batches(boolean includeDestination, Consumer<String[]> scan) {
    List<String> paths = new ArrayList<>(128);
    for (Map.Entry<File, File> change : changes.entrySet()) {
      File old = change.getValue();
      Path target = change.getKey().toPath();
      try {
        Files.walkFileTree(target, new SimpleFileVisitor<Path>() {
          @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
            if (attrs.isRegularFile()) {
              // The old filename matters too, especially across volumes and after undo.
              if (old != null) paths.add(old.toPath().resolve(target.relativize(file)).toString());
              if (includeDestination) paths.add(file.toString());
              if (paths.size() >= 128) flush(paths, scan);
            }
            return FileVisitResult.CONTINUE;
          }

          @Override public FileVisitResult visitFileFailed(Path file, IOException error) {
            return FileVisitResult.CONTINUE;
          }
        });
      } catch (IOException | SecurityException unavailable) {
        // A removable volume may disappear while other volumes still need indexing.
      }
    }
    flush(paths, scan);
  }

  private static void flush(List<String> paths, Consumer<String[]> scan) {
    if (paths.isEmpty()) return;
    scan.accept(paths.toArray(new String[0]));
    paths.clear();
  }
}
