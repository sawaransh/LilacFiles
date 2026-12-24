package in.sawaransh.lilacfiles;

import android.graphics.*;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.*;

final class AudioTags {
  static Bitmap thumbnail(File file, int size) throws IOException {
    try (android.media.MediaMetadataRetriever reader = new android.media.MediaMetadataRetriever()) {
      reader.setDataSource(file.getPath());
      byte[] art = reader.getEmbeddedPicture();
      return art == null ? null : decode(art, Math.min(1024, size * 2 - 1));
    }
  }

  static Bitmap decode(byte[] art) {
    return decode(art, 1024);
  }

  private static Bitmap decode(byte[] art, int limit) {
    BitmapFactory.Options opts = new BitmapFactory.Options();
    opts.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(art, 0, art.length, opts);
    int size = Math.max(opts.outWidth, opts.outHeight);
    if (size <= 0 || size > 32768) return null;
    opts.inSampleSize = 1;
    while (size / opts.inSampleSize > limit) opts.inSampleSize *= 2;
    opts.inJustDecodeBounds = false;
    return BitmapFactory.decodeByteArray(art, 0, art.length, opts);
  }

  // Seek past large covers without reading the track or allocating the entire tag.
  static String lyrics(File file) {
    try (FileInputStream stream = new FileInputStream(file)) {
      return parse(stream);
    } catch (IOException | RuntimeException ignored) {
      return null;
    }
  }

  static String sharedLyrics(android.content.Context context, android.net.Uri uri) {
    try (android.content.res.AssetFileDescriptor asset =
        context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
      if (asset == null || asset.getStartOffset() != 0) return null;
      try (FileInputStream stream = asset.createInputStream()) {
        return parse(stream);
      }
    } catch (IOException | RuntimeException ignored) {
      return null;
    }
  }

  static String parse(FileInputStream stream) throws IOException {
    FileChannel channel = stream.getChannel();
    DataInputStream in = new DataInputStream(stream);
    int magic = in.readInt();
    if (magic == 0x664c6143) return flac(in, channel);
    int version = magic & 255;
    if (magic >>> 8 != 0x494433 || (version != 3 && version != 4)) return null;
    in.readByte();
    int flags = in.readUnsignedByte();
    if ((flags & 0xc0) != 0) return null;
    long end = Math.min(channel.size(), 10L + syncSize(in.readInt()));
    for (int i = 0; i < 2048 && channel.position() + 10 <= end; i++) {
      int frame = in.readInt();
      int length = in.readInt();
      if (version == 4) length = syncSize(length);
      int format = in.readUnsignedShort() & 255;
      long next = channel.position() + length;
      if (frame == 0 || length <= 0 || next > end) break;
      if (frame == 0x55534c54 && format == 0 && length >= 6 && length <= 65536) {
        byte[] b = new byte[length];
        in.readFully(b);
        Charset[] enc = {
          StandardCharsets.ISO_8859_1,
          StandardCharsets.UTF_16,
          StandardCharsets.UTF_16BE,
          StandardCharsets.UTF_8
        };
        int code = b[0] & 255, step = code == 1 || code == 2 ? 2 : 1;
        // USLT starts with an encoding, language and terminated descriptor.
        for (int p = 4; code < enc.length && p + step < length; p += step) {
          if (b[p] != 0 || (step == 2 && b[p + 1] != 0)) continue;
          String text = new String(b, p + step, length - p - step, enc[code]).trim();
          if (!text.isEmpty()) return text;
          break;
        }
      }
      channel.position(next);
    }
    return null;
  }

  private static int syncSize(int n) {
    if ((n & 0x80808080) != 0) return -1;
    return ((n >>> 24) << 21) | (((n >> 16) & 127) << 14) | (((n >> 8) & 127) << 7) | (n & 127);
  }

  private static String flac(DataInputStream in, FileChannel channel) throws IOException {
    for (int i = 0; i < 128; i++) {
      int header = in.readInt(), size = header & 0xffffff;
      long next = channel.position() + size;
      if (next > channel.size()) return null;
      if (((header >>> 24) & 127) == 4 && size <= 262144) {
        byte[] data = new byte[size];
        in.readFully(data);
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int vendor = b.getInt();
        if (vendor < 0 || vendor > b.remaining()) return null;
        b.position(b.position() + vendor);
        int count = b.getInt();
        for (int j = 0; j < count && b.remaining() >= 4; j++) {
          int n = b.getInt();
          if (n < 0 || n > b.remaining()) return null;
          if (n <= 65536) {
            String entry = new String(data, b.position(), n, StandardCharsets.UTF_8);
            if (entry.regionMatches(true, 0, "LYRICS=", 0, 7)
                || entry.regionMatches(true, 0, "UNSYNCEDLYRICS=", 0, 15)) {
              String text = entry.substring(entry.indexOf('=') + 1).trim();
              if (!text.isEmpty()) return text;
            }
          }
          b.position(b.position() + n);
        }
      }
      if (header < 0) break;
      channel.position(next);
    }
    return null;
  }
}
