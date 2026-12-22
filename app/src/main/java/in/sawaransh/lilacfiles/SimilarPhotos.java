package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.DuplicateScan.*;

import android.graphics.*;
import java.io.*;
import java.util.*;

/** Compare tiny software thumbnails on device. Match only against the group's anchor. */
final class SimilarPhotos {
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
    return matcher.exact(item, item.size, io);
  }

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
    int[] colors = new int[72];
    try {
      bitmap.getPixels(colors, 0, 9, 0, 0, 9, 8);
    } finally {
      bitmap.recycle();
    }
    return matcher.visuallySimilar(c, colors, ratio[0]);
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
