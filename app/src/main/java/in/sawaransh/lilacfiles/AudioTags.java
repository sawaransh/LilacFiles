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
    return parse(stream, null);
  }

  static String parse(FileInputStream stream, FileMetadata metadata) throws IOException {
    FileChannel channel = stream.getChannel();
    DataInputStream in = new DataInputStream(stream);
    int magic = in.readInt();
    if (magic == 0x664c6143) return flac(in, channel, metadata);
    if (magic == 0x4f676753) return oggLyrics(channel, metadata);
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
      if (metadata != null && format == 0 && length <= 65536
          && (frame >>> 24 == 'T' || frame == 0x434f4d4d)) {
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        String key = new String(ByteBuffer.allocate(4).putInt(frame).array(), StandardCharsets.US_ASCII);
        int encoding = bytes[0] & 255;
        Charset[] encodings = {StandardCharsets.ISO_8859_1, StandardCharsets.UTF_16,
            StandardCharsets.UTF_16BE, StandardCharsets.UTF_8};
        if (encoding < encodings.length) {
          int start = key.equals("COMM") ? 4 : 1;
          if (start < length) {
            String value = new String(bytes,start,length-start,encodings[encoding]);
            int separator = value.indexOf(0);
            if (separator >= 0 && (key.equals("COMM") || key.equals("TXXX"))) {
              if (key.equals("TXXX")) key = value.substring(0,separator);
              value = value.substring(separator+1).replace("\ufeff","");
            }
            metadata.tag(key,value);
          }
        }
      }
      if (metadata == null && frame == 0x55534c54 && format == 0 && length >= 6 && length <= 65536) {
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

  private static void comment(FileMetadata metadata, String entry) {
    int split = entry.indexOf('=');
    if (split > 0 && split < 64) metadata.tag(entry.substring(0,split),entry.substring(split+1));
  }

  private static int syncSize(int n) {
    if ((n & 0x80808080) != 0) return -1;
    return ((n >>> 24) << 21) | (((n >> 16) & 127) << 14) | (((n >> 8) & 127) << 7) | (n & 127);
  }

  private static String flac(DataInputStream in, FileChannel channel, FileMetadata metadata) throws IOException {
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
            if (metadata != null) comment(metadata,entry);
            else if (entry.regionMatches(true, 0, "LYRICS=", 0, 7)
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

  private static String oggLyrics(FileChannel channel, FileMetadata metadata) throws IOException {
    channel.position(0);
    // Read up to first 64 KB to inspect the Vorbis/Opus comment header packet.
    int max = (int) Math.min(channel.size(), 65536L);
    byte[] buf = new byte[max];
    ByteBuffer bb = ByteBuffer.wrap(buf);
    while (bb.hasRemaining() && channel.read(bb) > 0) {}
    int len = bb.position();
    // Skip page 0 (BOS header) and read page 1 (comment header).
    int pos = 0;
    for (int page = 0; page < 2 && pos + 27 <= len; page++) {
      if (buf[pos] != 'O' || buf[pos + 1] != 'g' || buf[pos + 2] != 'g' || buf[pos + 3] != 'S')
        return null;
      int segs = buf[pos + 26] & 255;
      if (pos + 27 + segs > len) return null;
      int bodySize = 0;
      for (int i = 0; i < segs; i++) bodySize += buf[pos + 27 + i] & 255;
      int bodyStart = pos + 27 + segs;
      if (page == 1 && bodyStart + bodySize <= len) {
        int headerOff = -1;
        if (bodySize >= 8 && new String(buf, bodyStart, 8, StandardCharsets.ISO_8859_1).equals("OpusTags")) {
          headerOff = bodyStart + 8;
        } else if (bodySize >= 7 && buf[bodyStart] == 3
            && new String(buf, bodyStart + 1, 6, StandardCharsets.ISO_8859_1).equals("vorbis")) {
          headerOff = bodyStart + 7;
        }
        if (headerOff < 0) return null;
        ByteBuffer cb =
            ByteBuffer.wrap(buf, headerOff, bodyStart + bodySize - headerOff)
                .order(ByteOrder.LITTLE_ENDIAN);
        if (cb.remaining() < 4) return null;
        int vendorLen = cb.getInt();
        if (vendorLen < 0 || vendorLen > cb.remaining()) return null;
        cb.position(cb.position() + vendorLen);
        if (cb.remaining() < 4) return null;
        int count = cb.getInt();
        for (int j = 0; j < count && cb.remaining() >= 4; j++) {
          int n = cb.getInt();
          if (n < 0 || n > cb.remaining()) return null;
          String entry = new String(buf, cb.position(), n, StandardCharsets.UTF_8);
          if (metadata != null) comment(metadata,entry);
          else if (entry.regionMatches(true, 0, "LYRICS=", 0, 7)
              || entry.regionMatches(true, 0, "UNSYNCEDLYRICS=", 0, 15)) {
            String text = entry.substring(entry.indexOf('=') + 1).trim();
            if (!text.isEmpty()) return text;
          }
          cb.position(cb.position() + n);
        }
      }
      pos = bodyStart + bodySize;
    }
    return null;
  }
}
