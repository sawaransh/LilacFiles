package in.sawaransh.lilacfiles;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/**
 * Pure-Java USTAR/POSIX TAR and TAR.GZ (.tgz) reader, extractor, and creator.
 * Zero external dependencies. Enforces path-traversal rejection and extraction caps.
 */
final class TarArchive {
  static final int BLOCK = 512;
  static final int MAX_ENTRIES = 10000;
  static final long MAX_BYTES = 2L * 1024 * 1024 * 1024; // 2 GiB

  static boolean isTar(File f) {
    String n = f.getName().toLowerCase(Locale.ROOT);
    return n.endsWith(".tar") || n.endsWith(".tgz") || n.endsWith(".tar.gz");
  }

  static boolean isGzipped(File f) {
    String n = f.getName().toLowerCase(Locale.ROOT);
    if (n.endsWith(".tgz") || n.endsWith(".tar.gz")) return true;
    try (InputStream in = new FileInputStream(f)) {
      return in.read() == 0x1F && in.read() == 0x8B;
    } catch (IOException e) {
      return false;
    }
  }

  static String baseName(File f) {
    String n = f.getName();
    String low = n.toLowerCase(Locale.ROOT);
    if (low.endsWith(".tar.gz")) return n.substring(0, n.length() - 7);
    int dot = n.lastIndexOf('.');
    return dot > 0 ? n.substring(0, dot) : n;
  }

  static InputStream openStream(File archive) throws IOException {
    InputStream raw = new BufferedInputStream(new FileInputStream(archive));
    if (isGzipped(archive)) return new GZIPInputStream(raw);
    return raw;
  }

  static TreeMap<String, Long> list(File archive) throws IOException {
    TreeMap<String, Long> entries = new TreeMap<>();
    byte[] header = new byte[BLOCK];
    String gnuLongName = null;
    try (InputStream in = openStream(archive)) {
      int count = 0;
      while (readFully(in, header, BLOCK) == BLOCK) {
        if (isZeroBlock(header)) break;
        byte type = header[156];
        long size = parseOctal(header, 124, 12);
        if (size < 0 || size > MAX_BYTES) throw new IOException("Invalid entry size in archive");
        if (type == 'L') {
          byte[] nameBytes = readExactBytes(in, (int) Math.min(size, 4096));
          skipPadding(in, size);
          gnuLongName = trimNull(nameBytes, 0, nameBytes.length);
          continue;
        }
        String name = gnuLongName != null ? gnuLongName : parseName(header);
        gnuLongName = null;
        if (type == '5' || name.endsWith("/")) {
          if (!name.endsWith("/")) name = name + "/";
          entries.put(name, 0L);
        } else if (type == '0' || type == 0) {
          entries.put(name, size);
        }
        if (++count > MAX_ENTRIES) throw new IOException("Too many entries in archive");
        skipBytes(in, size);
        skipPadding(in, size);
      }
    }
    return entries;
  }

  static void extractAll(File archive, File dest) throws IOException {
    Disk.check(!dest.exists(), "Extraction folder already exists");
    Disk.check(dest.mkdirs(), "Cannot create extraction folder");
    File canonicalRoot = dest.getCanonicalFile();
    byte[] header = new byte[BLOCK];
    byte[] buf = new byte[65536];
    String gnuLongName = null;
    int count = 0;
    long total = 0;

    try (InputStream in = openStream(archive)) {
      while (readFully(in, header, BLOCK) == BLOCK) {
        Disk.check(!Thread.currentThread().isInterrupted(), "Operation stopped");
        if (isZeroBlock(header)) break;
        byte type = header[156];
        long size = parseOctal(header, 124, 12);
        Disk.check(size >= 0 && size <= MAX_BYTES, "Invalid entry size in archive");
        if (type == 'L') {
          byte[] nameBytes = readExactBytes(in, (int) Math.min(size, 4096));
          skipPadding(in, size);
          gnuLongName = trimNull(nameBytes, 0, nameBytes.length);
          continue;
        }
        String rawName = gnuLongName != null ? gnuLongName : parseName(header);
        gnuLongName = null;
        if (++count > MAX_ENTRIES) throw new IOException("Archive exceeds the entry limit");

        // Skip symlinks, hard links, devices, pax headers, etc.
        if (type != '0' && type != 0 && type != '5') {
          skipBytes(in, size);
          skipPadding(in, size);
          continue;
        }

        String safeName = sanitizeEntry(rawName);
        if (safeName.isEmpty()) {
          skipBytes(in, size);
          skipPadding(in, size);
          continue;
        }
        File target = new File(canonicalRoot, safeName);
        File targetCanonical = target.getCanonicalFile();
        if (!targetCanonical.toPath().startsWith(canonicalRoot.toPath())) {
          throw new IOException("Blocked unsafe path in archive: " + rawName);
        }

        if (type == '5' || rawName.endsWith("/")) {
          if (!targetCanonical.exists() && !targetCanonical.mkdirs()) {
            throw new IOException("Cannot create folder " + targetCanonical.getName());
          }
          skipBytes(in, size);
          skipPadding(in, size);
        } else {
          File parent = targetCanonical.getParentFile();
          if (parent != null && !parent.exists()) Disk.check(parent.mkdirs(), "Cannot create folder");
          try (OutputStream out = new FileOutputStream(targetCanonical)) {
            long left = size;
            while (left > 0) {
              int n = in.read(buf, 0, (int) Math.min(buf.length, left));
              if (n == -1) throw new EOFException("Unexpected end of TAR archive");
              total += n;
              Disk.check(total <= MAX_BYTES, "Archive exceeds the extraction limit");
              Disk.checkpoint(n);
              out.write(buf, 0, n);
              left -= n;
            }
          }
          skipPadding(in, size);
        }
      }
    }
  }

  static void create(List<File> sources, File dest, boolean gzip) throws IOException {
    Disk.safe(dest);
    Disk.check(dest.createNewFile(), "Name already taken");
    try (OutputStream raw = new BufferedOutputStream(new FileOutputStream(dest));
        OutputStream out = gzip ? new GZIPOutputStream(raw) : raw) {
      byte[] buf = new byte[65536];
      for (File src : sources) {
        writeRecursive(out, src, src.getName(), buf);
      }
      // Two 512-byte zero blocks terminate a TAR stream.
      out.write(new byte[BLOCK * 2]);
    } catch (IOException e) {
      dest.delete();
      throw e;
    }
  }

  private static void writeRecursive(OutputStream out, File f, String entryName, byte[] buf)
      throws IOException {
    Disk.safe(f);
    Disk.check(!Thread.currentThread().isInterrupted(), "Operation stopped");
    if (f.isDirectory()) {
      String dirName = entryName.endsWith("/") ? entryName : entryName + "/";
      writeHeader(out, dirName, 0, f.lastModified() / 1000, (byte) '5');
      File[] children = Disk.list(f);
      Arrays.sort(children, Comparator.comparing(File::getName));
      for (File child : children) {
        writeRecursive(out, child, dirName + child.getName(), buf);
      }
    } else if (f.isFile()) {
      long size = f.length();
      writeHeader(out, entryName, size, f.lastModified() / 1000, (byte) '0');
      try (InputStream in = new FileInputStream(f)) {
        long written = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
          Disk.checkpoint(n);
          out.write(buf, 0, n);
          written += n;
        }
        int rem = (int) (written % BLOCK);
        if (rem != 0) out.write(new byte[BLOCK - rem]);
      }
    }
  }

  private static void writeHeader(
      OutputStream out, String name, long size, long mtimeSeconds, byte type) throws IOException {
    byte[] rawName = name.getBytes(StandardCharsets.UTF_8);
    if (rawName.length > 100) {
      // Write GNU LongLink header ('L') for paths exceeding 100 bytes.
      byte[] longNamePayload = Arrays.copyOf(rawName, rawName.length + 1);
      writeRawHeader(out, "././@LongLink", longNamePayload.length, 0, (byte) 'L');
      out.write(longNamePayload);
      int rem = longNamePayload.length % BLOCK;
      if (rem != 0) out.write(new byte[BLOCK - rem]);
      rawName = Arrays.copyOf(rawName, 100);
    }
    writeRawHeader(out, new String(rawName, StandardCharsets.UTF_8), size, mtimeSeconds, type);
  }

  private static void writeRawHeader(
      OutputStream out, String name, long size, long mtimeSeconds, byte type) throws IOException {
    byte[] h = new byte[BLOCK];
    byte[] nb = name.getBytes(StandardCharsets.UTF_8);
    System.arraycopy(nb, 0, h, 0, Math.min(nb.length, 100));
    writeOctal(h, 100, 8, type == '5' ? 0755 : 0644);
    writeOctal(h, 108, 8, 0);
    writeOctal(h, 116, 8, 0);
    writeOctal(h, 124, 12, size);
    writeOctal(h, 136, 12, Math.max(0, mtimeSeconds));
    Arrays.fill(h, 148, 156, (byte) ' ');
    h[156] = type;
    System.arraycopy("ustar".getBytes(StandardCharsets.US_ASCII), 0, h, 257, 5);
    h[262] = 0;
    h[263] = '0';
    h[264] = '0';
    int sum = 0;
    for (byte b : h) sum += (b & 0xFF);
    String chk = String.format(Locale.ROOT, "%06o\0 ", sum);
    byte[] cb = chk.getBytes(StandardCharsets.US_ASCII);
    System.arraycopy(cb, 0, h, 148, Math.min(cb.length, 8));
    out.write(h);
  }

  private static void writeOctal(byte[] h, int off, int len, long value) {
    String fmt = String.format(Locale.ROOT, "%0" + (len - 1) + "o\0", value);
    byte[] b = fmt.getBytes(StandardCharsets.US_ASCII);
    System.arraycopy(b, 0, h, off, Math.min(b.length, len));
  }

  private static String sanitizeEntry(String raw) throws IOException {
    String s = raw.replace('\\', '/');
    while (s.startsWith("./")) s = s.substring(2);
    while (s.startsWith("/")) throw new IOException("Blocked absolute path in archive: " + raw);
    if (s.equals(".") || s.isEmpty()) return "";
    for (String seg : s.split("/")) {
      if (seg.equals("..")) throw new IOException("Blocked parent path in archive: " + raw);
      if (seg.equalsIgnoreCase(Disk.BIN)) return "";
    }
    return s;
  }

  private static String parseName(byte[] header) {
    String name = trimNull(header, 0, 100);
    String prefix = trimNull(header, 345, 155);
    return prefix.isEmpty() ? name : prefix + "/" + name;
  }

  private static String trimNull(byte[] buf, int off, int len) {
    int end = off;
    int max = off + len;
    while (end < max && buf[end] != 0) end++;
    return new String(buf, off, end - off, StandardCharsets.UTF_8);
  }

  private static long parseOctal(byte[] buf, int off, int len) {
    long val = 0;
    int end = off + len;
    for (int i = off; i < end; i++) {
      int b = buf[i] & 0xFF;
      if (b == 0 || b == ' ') {
        if (val == 0) continue;
        break;
      }
      if (b < '0' || b > '7') return -1;
      val = (val << 3) | (b - '0');
    }
    return val;
  }

  private static boolean isZeroBlock(byte[] buf) {
    for (byte b : buf) if (b != 0) return false;
    return true;
  }

  private static int readFully(InputStream in, byte[] buf, int len) throws IOException {
    int total = 0;
    while (total < len) {
      int n = in.read(buf, total, len - total);
      if (n == -1) return total;
      total += n;
    }
    return total;
  }

  private static byte[] readExactBytes(InputStream in, int len) throws IOException {
    byte[] out = new byte[len];
    readFully(in, out, len);
    return out;
  }

  private static void skipBytes(InputStream in, long count) throws IOException {
    long left = count;
    byte[] sink = new byte[8192];
    while (left > 0) {
      long skipped = in.skip(left);
      if (skipped > 0) {
        left -= skipped;
      } else {
        int n = in.read(sink, 0, (int) Math.min(sink.length, left));
        if (n == -1) break;
        left -= n;
      }
    }
  }

  private static void skipPadding(InputStream in, long size) throws IOException {
    int rem = (int) (size % BLOCK);
    if (rem != 0) skipBytes(in, BLOCK - rem);
  }
}
