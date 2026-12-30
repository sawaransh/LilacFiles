package in.sawaransh.lilacfiles;

import static java.nio.charset.StandardCharsets.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Stream audio unchanged into a sibling file. Only replace after a complete write. */
final class TagWriter {
  final String title, artist, album, albumArtist, genre, lyrics;
  final byte[] picture; // null keeps existing art, empty clears it
  static final int MAX = 16 * 1024 * 1024;

  TagWriter(String title, String artist, String album, String lyrics, byte[] picture) {
    this(title, artist, album, null, null, lyrics, picture);
  }

  TagWriter(String title, String artist, String album, String albumArtist, String genre,
      String lyrics, byte[] picture) {
    this.albumArtist = albumArtist;
    this.genre = genre;
    this.title = title;
    this.artist = artist;
    this.album = album;
    this.lyrics = lyrics;
    this.picture = picture;
  }

  private boolean replaceCategory(String key) {
    return (albumArtist != null && (key.equals("ALBUMARTIST") || key.equals("ALBUM ARTIST")
        || key.equals("ALBUM_ARTIST"))) || (genre != null && key.equals("GENRE"));
  }

  private void addCategories(List<byte[]> comments) {
    if (albumArtist != null && !albumArtist.isEmpty())
      comments.add(("ALBUMARTIST=" + albumArtist).getBytes(UTF_8));
    if (genre != null && !genre.isEmpty()) comments.add(("GENRE=" + genre).getBytes(UTF_8));
  }

  void save(Song song) throws IOException {
    File f = song.file;
    Disk.safe(f);
    Disk.check(
        f.isFile() && f.length() == song.size && f.lastModified() == song.modified,
        "File changed. Open it again.");
    File tmp = File.createTempFile(".lilac-", ".tmp", f.getParentFile());
    try {
      try (RandomAccessFile in = new RandomAccessFile(f, "r");
          FileOutputStream stream = new FileOutputStream(tmp);
          DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stream))) {
        String ext = Disk.ext(f);
        if (ext.equals("mp3")) mp3(in, out);
        else if (ext.equals("flac")) flac(in, out);
        else if (ext.equals("opus") || ext.equals("ogg")) ogg(in, out);
        else throw new IOException("Choose an MP3, FLAC, OGG, or OPUS file");
        long start = in.getFilePointer();
        Disk.check(start < song.size, "Missing audio");
        byte[] buffer = new byte[65536];
        for (int n; (n = in.read(buffer)) != -1; ) {
          if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
          out.write(buffer, 0, n);
        }
        out.flush();
        stream.getFD().sync();
      }
      Disk.safe(f);
      Disk.check(
          f.length() == song.size && f.lastModified() == song.modified,
          "Track changed during save");
      Files.move(
          tmp.toPath(),
          f.toPath(),
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
    } finally {
      tmp.delete();
    }
  }

  static int fromSync(int n) throws IOException {
    Disk.check((n & 0x80808080) == 0, "Invalid tag length");
    return (n & 127) | ((n >>> 1) & 0x3f80) | ((n >>> 2) & 0x1fc000) | ((n >>> 3) & 0xfe00000);
  }

  static int sync(int n) {
    return (n & 127) | ((n & 0x3f80) << 1) | ((n & 0x1fc000) << 2) | ((n & 0xfe00000) << 3);
  }

  static void frame(DataOutputStream tags, String id, byte[] data, int v) throws IOException {
    tags.writeBytes(id);
    tags.writeInt(v == 4 ? sync(data.length) : data.length);
    tags.writeShort(0);
    tags.write(data);
  }

  static void text(DataOutputStream tags, String id, String value, int v) throws IOException {
    if (value.isEmpty()) return;
    ByteArrayOutputStream b = new ByteArrayOutputStream();
    b.write(v == 4 ? 3 : 1);
    if (id.equals("USLT")) b.write((v == 4 ? "eng\0" : "eng\0\0").getBytes(ISO_8859_1));
    b.write(value.getBytes(v == 4 ? UTF_8 : UTF_16));
    Disk.check(b.size() <= 65536, "Text too long for this file");
    frame(tags, id, b.toByteArray(), v);
  }

  void mp3(RandomAccessFile in, DataOutputStream out) throws IOException {
    int magic = in.readInt(), v = 4;
    ByteArrayOutputStream raw = new ByteArrayOutputStream();
    DataOutputStream tags = new DataOutputStream(raw);
    if (magic >>> 8 == 0x494433) {
      v = magic & 255;
      Disk.check(
          (v == 3 || v == 4) && in.readUnsignedShort() == 0, "Unsupported ID3 version or flags");
      int size = fromSync(in.readInt());
      Disk.check(size <= MAX, "ID3 tag too large");
      long end = size + 10L;
      while (in.getFilePointer() < end) {
        int first = in.readUnsignedByte();
        if (first == 0) {
          byte[] padding = new byte[8192];
          while (in.getFilePointer() < end) {
            int n = (int) Math.min(end - in.getFilePointer(), padding.length);
            in.readFully(padding, 0, n);
            for (int pos = 0; pos < n; pos++) Disk.check(padding[pos] == 0, "Invalid ID3 padding");
          }
          break;
        }
        byte[] name = new byte[4];
        name[0] = (byte) first;
        in.readFully(name, 1, 3);
        String id = new String(name, ISO_8859_1);
        int len = in.readInt(), flags = in.readUnsignedShort();
        if (v == 4) len = fromSync(len);
        Disk.check(
            id.matches("[A-Z0-9]{4}") && len > 0 && in.getFilePointer() + len <= end,
            "Invalid ID3 frame");
        byte[] data = new byte[len];
        in.readFully(data);
        if ((title != null && id.equals("TIT2"))
            || (artist != null && id.equals("TPE1"))
            || (album != null && id.equals("TALB"))
            || (albumArtist != null && id.equals("TPE2"))
            || (genre != null && id.equals("TCON"))
            || (id.equals("USLT") && lyrics != null)
            || (id.equals("APIC") && picture != null)) continue;
        tags.write(name);
        tags.writeInt(v == 4 ? sync(len) : len);
        tags.writeShort(flags);
        tags.write(data);
      }
    } else in.seek(0);
    long audio = in.getFilePointer();
    Disk.check((in.readUnsignedShort() & 0xffe0) == 0xffe0, "Unrecognized MP3 data");
    in.seek(audio);
    if (title != null) text(tags, "TIT2", title, v);
    if (artist != null) text(tags, "TPE1", artist, v);
    if (album != null) text(tags, "TALB", album, v);
    if (albumArtist != null) text(tags, "TPE2", albumArtist, v);
    if (genre != null) text(tags, "TCON", genre, v);
    if (lyrics != null) text(tags, "USLT", lyrics, v);
    if (picture != null && picture.length > 0) {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      bytes.write("\0image/jpeg\0\3\0".getBytes(ISO_8859_1));
      bytes.write(picture);
      frame(tags, "APIC", bytes.toByteArray(), v);
    }
    out.writeBytes("ID3");
    out.writeByte(v);
    out.writeShort(0);
    out.writeInt(sync(raw.size()));
    raw.writeTo(out);
  }

  static void block(DataOutputStream out, int type, byte[] bytes) throws IOException {
    Disk.check(bytes.length < MAX, "FLAC block too large");
    out.writeInt((type << 24) | bytes.length);
    out.write(bytes);
  }

  static byte[] field(DataInputStream in) throws IOException {
    int n = Integer.reverseBytes(in.readInt());
    Disk.check(n >= 0 && n <= in.available(), "Invalid FLAC field");
    byte[] bytes = new byte[n];
    in.readFully(bytes);
    return bytes;
  }

  static void field(DataOutputStream out, byte[] bytes) throws IOException {
    out.writeInt(Integer.reverseBytes(bytes.length));
    out.write(bytes);
  }

  void flac(RandomAccessFile in, DataOutputStream out) throws IOException {
    Disk.check(in.readInt() == 0x664c6143, "Unrecognized FLAC");
    out.writeBytes("fLaC");
    List<byte[]> comments = new ArrayList<>();
    byte[] vendor = "Lilac Files".getBytes(UTF_8);
    int count = 0;
    boolean last = false;
    while (!last) {
      int header = in.readInt(), type = (header >>> 24) & 127, size = header & 0xffffff;
      Disk.check(
          ++count <= 128 && (count != 1 || type == 0 && size == 34), "Invalid FLAC metadata");
      last = header < 0;
      byte[] bytes = new byte[size];
      in.readFully(bytes);
      if (type == 4) {
        DataInputStream data = new DataInputStream(new ByteArrayInputStream(bytes));
        vendor = field(data);
        int n = Integer.reverseBytes(data.readInt());
        Disk.check(n >= 0 && n <= 50000, "Invalid comments");
        for (int i = 0; i < n; i++) {
          byte[] value = field(data);
          String key = new String(value, UTF_8).split("=", 2)[0].toUpperCase(Locale.ROOT);
          if ((title != null && key.equals("TITLE"))
              || (artist != null && key.equals("ARTIST"))
              || (album != null && key.equals("ALBUM"))
              || replaceCategory(key)
              || lyrics != null && (key.equals("LYRICS") || key.equals("UNSYNCEDLYRICS"))) continue;
          comments.add(value);
        }
      } else if (type != 1 && !(type == 6 && picture != null)) block(out, type, bytes);
    }
    if (picture != null && picture.length > 0) {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      DataOutputStream image = new DataOutputStream(bytes);
      image.writeInt(3);
      image.writeInt(10);
      image.writeBytes("image/jpeg");
      image.writeInt(0);
      android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
      options.inJustDecodeBounds = true;
      android.graphics.BitmapFactory.decodeByteArray(picture, 0, picture.length, options);
      image.writeInt(options.outWidth);
      image.writeInt(options.outHeight);
      image.writeInt(24);
      image.writeInt(0);
      image.writeInt(picture.length);
      image.write(picture);
      block(out, 6, bytes.toByteArray());
    }
    if (title != null) comments.add(("TITLE=" + title).getBytes(UTF_8));
    if (artist != null && !artist.isEmpty()) comments.add(("ARTIST=" + artist).getBytes(UTF_8));
    if (album != null && !album.isEmpty()) comments.add(("ALBUM=" + album).getBytes(UTF_8));
    addCategories(comments);
    if (lyrics != null && !lyrics.isEmpty()) comments.add(("LYRICS=" + lyrics).getBytes(UTF_8));
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    DataOutputStream tags = new DataOutputStream(bytes);
    field(tags, vendor);
    tags.writeInt(Integer.reverseBytes(comments.size()));
    for (byte[] comment : comments) field(tags, comment);
    Disk.check(bytes.size() <= 262144, "Comments too large");
    block(out, 132, bytes.toByteArray());
  }

  private static final int[] OGG_CRC = new int[256];

  static {
    for (int i = 0; i < 256; i++) {
      int r = i << 24;
      for (int j = 0; j < 8; j++) r = (r & 0x80000000) != 0 ? (r << 1) ^ 0x04c11db7 : (r << 1);
      OGG_CRC[i] = r;
    }
  }

  private static int oggCrc(byte[] data, int off, int len) {
    int crc = 0;
    for (int i = off; i < off + len; i++) {
      crc = (crc << 8) ^ OGG_CRC[((crc >>> 24) ^ (data[i] & 0xff)) & 0xff];
    }
    return crc;
  }

  private static byte[] readOggPage(RandomAccessFile in) throws IOException {
    byte[] head = new byte[27];
    in.readFully(head);
    Disk.check(
        head[0] == 'O' && head[1] == 'g' && head[2] == 'g' && head[3] == 'S',
        "Invalid OGG page");
    int segCount = head[26] & 0xff;
    byte[] segs = new byte[segCount];
    in.readFully(segs);
    int bodyLen = 0;
    for (byte b : segs) bodyLen += b & 0xff;
    byte[] page = new byte[27 + segCount + bodyLen];
    System.arraycopy(head, 0, page, 0, 27);
    System.arraycopy(segs, 0, page, 27, segCount);
    in.readFully(page, 27 + segCount, bodyLen);
    return page;
  }

  private static void writeOggPage(
      DataOutputStream out, byte[] headerProto, byte[] body, int seq) throws IOException {
    List<Integer> segList = new ArrayList<>();
    int rem = body.length;
    while (rem >= 255) {
      segList.add(255);
      rem -= 255;
    }
    segList.add(rem);
    Disk.check(segList.size() <= 255, "Comments too large for single OGG page");
    byte[] page = new byte[27 + segList.size() + body.length];
    System.arraycopy(headerProto, 0, page, 0, 27);
    page[5] = 0; // fresh page
    page[18] = (byte) (seq & 0xff);
    page[19] = (byte) ((seq >>> 8) & 0xff);
    page[20] = (byte) ((seq >>> 16) & 0xff);
    page[21] = (byte) ((seq >>> 24) & 0xff);
    page[22] = page[23] = page[24] = page[25] = 0; // zero CRC slot
    page[26] = (byte) segList.size();
    for (int i = 0; i < segList.size(); i++) page[27 + i] = (byte) (int) segList.get(i);
    System.arraycopy(body, 0, page, 27 + segList.size(), body.length);
    int crc = oggCrc(page, 0, page.length);
    page[22] = (byte) (crc & 0xff);
    page[23] = (byte) ((crc >>> 8) & 0xff);
    page[24] = (byte) ((crc >>> 16) & 0xff);
    page[25] = (byte) ((crc >>> 24) & 0xff);
    out.write(page);
  }

  void ogg(RandomAccessFile in, DataOutputStream out) throws IOException {
    byte[] bos = readOggPage(in);
    out.write(bos);
    byte[] tagsPage = readOggPage(in);
    int segCount = tagsPage[26] & 0xff;
    int bodyStart = 27 + segCount;
    int bodyLen = tagsPage.length - bodyStart;
    byte[] prefix;
    int off;
    if (bodyLen >= 8 && new String(tagsPage, bodyStart, 8, ISO_8859_1).equals("OpusTags")) {
      prefix = "OpusTags".getBytes(ISO_8859_1);
      off = bodyStart + 8;
    } else if (bodyLen >= 7
        && tagsPage[bodyStart] == 3
        && new String(tagsPage, bodyStart + 1, 6, ISO_8859_1).equals("vorbis")) {
      prefix = new byte[] {3, 'v', 'o', 'r', 'b', 'i', 's'};
      off = bodyStart + 7;
    } else {
      throw new IOException("Unsupported OGG/OPUS metadata header");
    }

    DataInputStream data =
        new DataInputStream(new ByteArrayInputStream(tagsPage, off, tagsPage.length - off));
    byte[] vendor = field(data);
    int count = Integer.reverseBytes(data.readInt());
    Disk.check(count >= 0 && count <= 50000, "Invalid comments");
    List<byte[]> comments = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      byte[] value = field(data);
      String key = new String(value, UTF_8).split("=", 2)[0].toUpperCase(Locale.ROOT);
      if ((title != null && key.equals("TITLE"))
          || (artist != null && key.equals("ARTIST"))
          || (album != null && key.equals("ALBUM"))
          || replaceCategory(key)
          || (lyrics != null && (key.equals("LYRICS") || key.equals("UNSYNCEDLYRICS")))) continue;
      comments.add(value);
    }
    if (title != null) comments.add(("TITLE=" + title).getBytes(UTF_8));
    if (artist != null && !artist.isEmpty()) comments.add(("ARTIST=" + artist).getBytes(UTF_8));
    if (album != null && !album.isEmpty()) comments.add(("ALBUM=" + album).getBytes(UTF_8));
    addCategories(comments);
    if (lyrics != null && !lyrics.isEmpty()) comments.add(("LYRICS=" + lyrics).getBytes(UTF_8));

    ByteArrayOutputStream raw = new ByteArrayOutputStream();
    DataOutputStream body = new DataOutputStream(raw);
    body.write(prefix);
    field(body, vendor);
    body.writeInt(Integer.reverseBytes(comments.size()));
    for (byte[] comment : comments) field(body, comment);
    if (prefix[0] == 3) body.write(1); // Vorbis framing bit
    Disk.check(raw.size() <= 64000, "Comments too large for this OGG/OPUS file");
    writeOggPage(out, tagsPage, raw.toByteArray(), 1);
  }
}
