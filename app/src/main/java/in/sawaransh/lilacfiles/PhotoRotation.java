package in.sawaransh.lilacfiles;

import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.media.ExifInterface;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;

final class PhotoRotation {
  static Bitmap decode(File file, int limit) throws IOException {
    // ImageDecoder applies EXIF orientation, including mirrored phone camera photos.
    return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (decoder, info, src) -> {
      decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
      int w = info.getSize().getWidth(), h = info.getSize().getHeight();
      double scale = (double) limit / Math.max(w, h);
      if (scale < 1) decoder.setTargetSize(Math.max(1, (int) (w * scale)), Math.max(1, (int) (h * scale)));
    });
  }

  static int orientation(int original, int steps) {
    // Clockwise cycles for normal and mirrored EXIF orientations.
    int[] next = {6, 6, 7, 8, 5, 2, 3, 4, 1};
    int value = original < 1 || original > 8 ? 1 : original;
    for (int i = Math.floorMod(steps, 4); i > 0; i--) value = next[value];
    return value;
  }

  static void save(File file, int steps, String type, BasicFileAttributes opened) throws IOException {
    Disk.safe(file);
    Disk.check(opened != null && opened.isRegularFile() && file.canWrite(), "Read-only photo");
    File temp = File.createTempFile(".lilac-rotate-", ".tmp", file.getParentFile());
    try {
      if ("image/png".equals(type)) {
        rotatePng(file, temp, steps);
      } else {
        Disk.check("image/jpeg".equals(type) || "image/webp".equals(type), "Unsupported format");
        Files.copy(file.toPath(), temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
        String tag = ExifInterface.TAG_ORIENTATION;
        int target;
        try (RandomAccessFile data = new RandomAccessFile(temp, "rw")) {
          ExifInterface exif = new ExifInterface(data.getFD());
          target = orientation(exif.getAttributeInt(tag, 1), steps);
          exif.setAttribute(tag, Integer.toString(target));
          exif.saveAttributes();
          data.getFD().sync();
        }
        try (FileInputStream in = new FileInputStream(temp)) {
          Disk.check(new ExifInterface(in).getAttributeInt(tag, 0) == target, "Unsupported orientation");
        }
      }
      decode(temp, 128).recycle();
      Disk.safe(file);
      BasicFileAttributes now = Files.readAttributes(file.toPath(), BasicFileAttributes.class);
      Disk.check(java.util.Objects.equals(now.fileKey(), opened.fileKey())
          && now.size() == opened.size() && now.lastModifiedTime().equals(opened.lastModifiedTime()),
          "Photo changed while open");
      Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
    } finally {
      temp.delete();
    }
  }

  // Android ignores PNG orientation tags. Rotate pixels losslessly for static PNGs.
  private static void rotatePng(File file, File temp, int steps) throws IOException {
    try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
      Disk.check(in.readLong() == 0x89504e470d0a1a0aL, "Invalid PNG");
      while (true) {
        int size = in.readInt(), chunk = in.readInt();
        Disk.check(size >= 0 && chunk != 0x6163544c, "Animated PNG");
        if (chunk == 0x49444154) break;
        in.seek(in.getFilePointer() + size + 4L);
      }
    }
    Bitmap src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (d, info, source) -> {
      long pixels = (long) info.getSize().getWidth() * info.getSize().getHeight();
      if (pixels > Runtime.getRuntime().maxMemory() / 24) throw new IllegalArgumentException();
      d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
    });
    Bitmap output = null;
    try (FileOutputStream out = new FileOutputStream(temp)) {
      android.graphics.Matrix matrix = new android.graphics.Matrix();
      matrix.setRotate(steps * 90f);
      output = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), matrix, false);
      Disk.check(output.compress(Bitmap.CompressFormat.PNG, 100, out), "Cannot encode PNG");
      out.getFD().sync();
    } finally {
      if (output != null && output != src) output.recycle();
      src.recycle();
    }
  }
}
