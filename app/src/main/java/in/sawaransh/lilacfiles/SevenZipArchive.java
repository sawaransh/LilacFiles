package in.sawaransh.lilacfiles;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.CRC32;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-Java 7z (.7z) archive reader and extractor.
 * Supports Copy, LZMA, LZMA2, Deflate, BZip2, BCJ (x86), Delta, and AES-256-SHA-256 encrypted 7z!
 * Handles both solid and non-solid multi-file archives with path-traversal & size limits.
 */
final class SevenZipArchive {
  static final byte[] MAGIC = {'7', 'z', (byte) 0xBC, (byte) 0xAF, 0x27, 0x1C};
  static final int MAX_ENTRIES = 50000;
  static final long MAX_BYTES = 2L * 1024 * 1024 * 1024;

  public static final class PasswordRequiredException extends IOException {
    PasswordRequiredException(String msg) {
      super(msg);
    }
  }

  static final class EntryInfo {
    String name;
    long size;
    long mtime;
    boolean isDir;
    boolean hasStream = true;
    boolean hasCrc;
    long crc;
    int folderIndex = -1;
  }

  private static final class Coder {
    byte[] id;
    byte[] props;
    long numIn = 1, numOut = 1;
  }

  private static final class Folder {
    Coder[] coders;
    int[] bindIn, bindOut;
    int[] packedIndices;
    long[] unpackSizes;
    boolean hasCrc;
    long crc;

    long finalUnpackSize() {
      if (unpackSizes == null || unpackSizes.length == 0) return 0;
      // Find output stream that is not bound to any input stream
      outer:
      for (int outIdx = 0; outIdx < unpackSizes.length; outIdx++) {
        if (bindOut != null) {
          for (int b : bindOut) if (b == outIdx) continue outer;
        }
        return unpackSizes[outIdx];
      }
      return unpackSizes[unpackSizes.length - 1];
    }
  }

  private static final class ArchiveMeta {
    long packPos;
    long[] packSizes = new long[0];
    Folder[] folders = new Folder[0];
    EntryInfo[] entries = new EntryInfo[0];
    int[] folderFirstFile;
    boolean encryptedHeader;
  }

  static boolean is7z(File f) {
    if (f.getName().toLowerCase(Locale.ROOT).endsWith(".7z")) return true;
    try (InputStream in = new FileInputStream(f)) {
      byte[] h = new byte[6];
      return XzStreams.readFully(in, h, 0, 6) == 6 && Arrays.equals(h, MAGIC);
    } catch (IOException e) {
      return false;
    }
  }

  static String baseName(File f) {
    String n = f.getName();
    int dot = n.lastIndexOf('.');
    return dot > 0 ? n.substring(0, dot) : n;
  }

  static boolean needsPassword(File archive) {
    try {
      ArchiveMeta meta = readMetadata(archive, null);
      if (meta.encryptedHeader) return true;
      for (Folder folder : meta.folders) {
        if (folder != null && folder.coders != null) {
          for (Coder c : folder.coders) {
            if (isAesCoder(c.id)) return true;
          }
        }
      }
      return false;
    } catch (PasswordRequiredException e) {
      return true;
    } catch (IOException e) {
      return false;
    }
  }

  static List<EntryInfo> list(File archive, char[] password) throws IOException {
    ArchiveMeta meta = readMetadata(archive, password);
    return Arrays.asList(meta.entries);
  }

  static File extractSingle(
      File archive, String entryPath, File destFolder, char[] password) throws IOException {
    ArchiveMeta meta = readMetadata(archive, password);
    String targetName = new File(entryPath).getName();
    File out = Disk.unique(destFolder, targetName);
    boolean found = false;
    try (RandomAccessFile raf = new RandomAccessFile(archive, "r")) {
      long packOffset = 32L + meta.packPos;
      int packedCursor = 0;
      int entryCursor = 0;
      while (entryCursor < meta.entries.length && !meta.entries[entryCursor].hasStream) entryCursor++;

      byte[] buf = new byte[65536];
      for (int fIdx = 0; fIdx < meta.folders.length; fIdx++) {
        Folder folder = meta.folders[fIdx];
        int numStreams = countFolderEntries(meta, fIdx, entryCursor);
        long folderPackedBytes = 0;
        for (int p = 0; p < folder.packedIndices.length; p++) {
          folderPackedBytes += meta.packSizes[packedCursor + p];
        }
        boolean folderContainsTarget = false;
        int scan = entryCursor;
        for (int s = 0; s < numStreams; s++) {
          while (scan < meta.entries.length && !meta.entries[scan].hasStream) scan++;
          if (scan < meta.entries.length && entryPath.equals(meta.entries[scan].name)) {
            folderContainsTarget = true;
          }
          scan++;
        }

        if (folderContainsTarget) {
          try (InputStream folderStream =
              openFolderStream(raf, packOffset, meta.packSizes, packedCursor, folder, password)) {
            for (int s = 0; s < numStreams; s++) {
              while (entryCursor < meta.entries.length && !meta.entries[entryCursor].hasStream)
                entryCursor++;
              EntryInfo e = meta.entries[entryCursor++];
              if (entryPath.equals(e.name)) {
                CRC32 crc = new CRC32();
                try (OutputStream fout = new BufferedOutputStream(new FileOutputStream(out))) {
                  long left = e.size;
                  while (left > 0) {
                    int n = folderStream.read(buf, 0, (int) Math.min(buf.length, left));
                    if (n < 0) throw new EOFException("Unexpected end of 7z stream");
                    Disk.checkpoint(n);
                    crc.update(buf, 0, n);
                    fout.write(buf, 0, n);
                    left -= n;
                  }
                }
                if (e.hasCrc && (crc.getValue() & 0xFFFFFFFFL) != (e.crc & 0xFFFFFFFFL)) {
                  out.delete();
                  throw new IOException("Wrong password or corrupt 7z entry CRC");
                }
                if (e.mtime > 0) out.setLastModified(e.mtime);
                found = true;
                break;
              } else {
                skipStream(folderStream, e.size, buf);
              }
            }
          }
          break;
        } else {
          for (int s = 0; s < numStreams; s++) {
            while (entryCursor < meta.entries.length && !meta.entries[entryCursor].hasStream)
              entryCursor++;
            entryCursor++;
          }
        }
        packOffset += folderPackedBytes;
        packedCursor += folder.packedIndices.length;
      }
    } catch (IOException | RuntimeException err) {
      out.delete();
      throw err;
    }
    if (!found) {
      // Could be an empty 0-byte file without a stream
      for (EntryInfo e : meta.entries) {
        if (!e.isDir && !e.hasStream && entryPath.equals(e.name)) {
          Disk.check(out.createNewFile(), "Cannot create file");
          return out;
        }
      }
      out.delete();
      throw new IOException("Entry not found in 7z archive");
    }
    return out;
  }

  static void extractAll(File archive, File destRoot, char[] password) throws IOException {
    ArchiveMeta meta = readMetadata(archive, password);
    if (!destRoot.exists()) Disk.check(destRoot.mkdirs(), "Cannot create extraction folder");
    File canonicalRoot = destRoot.getCanonicalFile();

    // First create directories and empty 0-byte files
    for (EntryInfo e : meta.entries) {
      String safe = sanitizeEntry(e.name);
      if (safe.isEmpty()) continue;
      File target = resolveSafe(canonicalRoot, safe);
      if (e.isDir) {
        if (!target.exists() && !target.mkdirs())
          throw new IOException("Cannot create folder " + target.getName());
      } else if (!e.hasStream) {
        File p = target.getParentFile();
        if (p != null && !p.exists()) Disk.check(p.mkdirs(), "Cannot create folder");
        if (!target.exists()) Disk.check(target.createNewFile(), "Cannot create file");
        if (e.mtime > 0) target.setLastModified(e.mtime);
      }
    }

    long totalExtracted = 0;
    byte[] buf = new byte[65536];
    try (RandomAccessFile raf = new RandomAccessFile(archive, "r")) {
      long packOffset = 32L + meta.packPos;
      int packedCursor = 0;
      int entryCursor = 0;

      for (int fIdx = 0; fIdx < meta.folders.length; fIdx++) {
        Disk.check(!Thread.currentThread().isInterrupted(), "Operation stopped");
        Folder folder = meta.folders[fIdx];
        int numStreams = countFolderEntries(meta, fIdx, entryCursor);
        long folderPackedBytes = 0;
        for (int p = 0; p < folder.packedIndices.length; p++) {
          folderPackedBytes += meta.packSizes[packedCursor + p];
        }
        if (numStreams > 0) {
          try (InputStream folderStream =
              openFolderStream(raf, packOffset, meta.packSizes, packedCursor, folder, password)) {
            for (int s = 0; s < numStreams; s++) {
              while (entryCursor < meta.entries.length && !meta.entries[entryCursor].hasStream)
                entryCursor++;
              EntryInfo e = meta.entries[entryCursor++];
              String safe = sanitizeEntry(e.name);
              if (safe.isEmpty() || e.isDir) {
                skipStream(folderStream, e.size, buf);
                continue;
              }
              File target = resolveSafe(canonicalRoot, safe);
              File parent = target.getParentFile();
              if (parent != null && !parent.exists())
                Disk.check(parent.mkdirs(), "Cannot create folder");
              if (target.exists()) target = Disk.unique(parent, target.getName());
              CRC32 crc = new CRC32();
              try (OutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
                long left = e.size;
                while (left > 0) {
                  int n = folderStream.read(buf, 0, (int) Math.min(buf.length, left));
                  if (n < 0) throw new EOFException("Unexpected end of 7z stream");
                  totalExtracted += n;
                  Disk.check(totalExtracted <= MAX_BYTES, "Archive exceeds the extraction limit");
                  Disk.checkpoint(n);
                  crc.update(buf, 0, n);
                  out.write(buf, 0, n);
                  left -= n;
                }
              }
              if (e.hasCrc && (crc.getValue() & 0xFFFFFFFFL) != (e.crc & 0xFFFFFFFFL)) {
                target.delete();
                throw new IOException("Wrong password or corrupt 7z entry: " + target.getName());
              }
              if (e.mtime > 0) target.setLastModified(e.mtime);
            }
          }
        }
        packOffset += folderPackedBytes;
        packedCursor += folder.packedIndices.length;
      }
    }
  }

  private static int countFolderEntries(ArchiveMeta meta, int folderIdx, int startEntry) {
    int count = 0;
    for (int i = startEntry; i < meta.entries.length; i++) {
      if (!meta.entries[i].hasStream) continue;
      if (meta.entries[i].folderIndex == folderIdx) count++;
      else if (meta.entries[i].folderIndex > folderIdx) break;
    }
    return count;
  }

  private static ArchiveMeta readMetadata(File archive, char[] password) throws IOException {
    try (RandomAccessFile raf = new RandomAccessFile(archive, "r")) {
      if (raf.length() < 32) throw new IOException("Truncated 7z archive");
      byte[] sig = new byte[6];
      raf.readFully(sig);
      if (!Arrays.equals(sig, MAGIC)) throw new IOException("Not a valid 7z archive");
      raf.skipBytes(2); // major/minor version
      long startHeaderCrc = readLeU32(raf);
      byte[] startHdr = new byte[20];
      raf.readFully(startHdr);
      CRC32 crc = new CRC32();
      crc.update(startHdr);
      if (crc.getValue() != startHeaderCrc) throw new IOException("Corrupt 7z start header");

      ByteBufferReader sh = new ByteBufferReader(startHdr);
      long nextHeaderOffset = sh.readLe64();
      long nextHeaderSize = sh.readLe64();
      long nextHeaderCrc = sh.readLeU32();
      if (nextHeaderSize < 0 || nextHeaderSize > 32 * 1024 * 1024)
        throw new IOException("Invalid 7z header size");

      raf.seek(32L + nextHeaderOffset);
      byte[] nextHdrBytes = new byte[(int) nextHeaderSize];
      raf.readFully(nextHdrBytes);
      crc.reset();
      crc.update(nextHdrBytes);
      if (crc.getValue() != nextHeaderCrc) throw new IOException("Corrupt 7z metadata header");

      ByteBufferReader hr = new ByteBufferReader(nextHdrBytes);
      int nid = hr.readU8();
      if (nid == 0x17) { // kEncodedHeader
        ArchiveMeta encMeta = new ArchiveMeta();
        readStreamsInfo(hr, encMeta);
        if (encMeta.folders.length == 0) throw new IOException("Empty encoded 7z header");
        Folder hdrFolder = encMeta.folders[0];
        for (Coder c : hdrFolder.coders) {
          if (isAesCoder(c.id) && (password == null || password.length == 0)) {
            throw new PasswordRequiredException("Password required for encrypted 7z archive");
          }
        }
        long unpackLen = hdrFolder.finalUnpackSize();
        if (unpackLen < 0 || unpackLen > 32 * 1024 * 1024)
          throw new IOException("7z header exceeds limit");
        byte[] decoded = new byte[(int) unpackLen];
        try (InputStream hs =
            openFolderStream(raf, 32L + encMeta.packPos, encMeta.packSizes, 0, hdrFolder, password)) {
          if (XzStreams.readFully(hs, decoded, 0, decoded.length) != decoded.length)
            throw new IOException("Wrong password or corrupt encoded 7z header");
        } catch (IOException e) {
          if (password != null && password.length > 0)
            throw new IOException("Wrong password or corrupt 7z header");
          throw e;
        }
        hr = new ByteBufferReader(decoded);
        nid = hr.readU8();
      }
      if (nid != 0x01) throw new IOException("Unsupported 7z header ID: 0x" + Integer.toHexString(nid));
      return parseHeader(hr);
    }
  }

  private static ArchiveMeta parseHeader(ByteBufferReader r) throws IOException {
    ArchiveMeta meta = new ArchiveMeta();
    long[][] subUnpackSizes = null;
    boolean[][] subHasCrc = null;
    long[][] subCrcs = null;

    while (true) {
      int id = r.readU8();
      if (id == 0x00) break; // kEnd
      if (id == 0x02) { // kArchiveProperties
        while (r.readU8() != 0x00) {
          long sz = r.read7zUInt64();
          r.skip((int) sz);
        }
      } else if (id == 0x03) { // kAdditionalStreamsInfo
        readStreamsInfo(r, new ArchiveMeta());
      } else if (id == 0x04) { // kMainStreamsInfo
        SubInfo sub = readStreamsInfo(r, meta);
        subUnpackSizes = sub.sizes;
        subHasCrc = sub.hasCrc;
        subCrcs = sub.crcs;
      } else if (id == 0x05) { // kFilesInfo
        readFilesInfo(r, meta, subUnpackSizes, subHasCrc, subCrcs);
      } else {
        throw new IOException("Unexpected 7z header section: 0x" + Integer.toHexString(id));
      }
    }
    return meta;
  }

  private static final class SubInfo {
    long[][] sizes;
    boolean[][] hasCrc;
    long[][] crcs;
  }

  private static SubInfo readStreamsInfo(ByteBufferReader r, ArchiveMeta meta) throws IOException {
    SubInfo sub = new SubInfo();
    while (true) {
      int id = r.readU8();
      if (id == 0x00) break;
      if (id == 0x06) { // kPackInfo
        meta.packPos = r.read7zUInt64();
        int numPackStreams = (int) r.read7zUInt64();
        meta.packSizes = new long[numPackStreams];
        while (true) {
          int pid = r.readU8();
          if (pid == 0x00) break;
          if (pid == 0x09) { // kSize
            for (int i = 0; i < numPackStreams; i++) meta.packSizes[i] = r.read7zUInt64();
          } else if (pid == 0x0A) { // kCRC
            readDigests(r, numPackStreams);
          } else {
            long len = r.read7zUInt64();
            r.skip((int) len);
          }
        }
      } else if (id == 0x07) { // kUnpackInfo
        int uid = r.readU8();
        if (uid != 0x0B) throw new IOException("Expected kFolder in 7z UnpackInfo");
        int numFolders = (int) r.read7zUInt64();
        int external = r.readU8();
        if (external != 0) throw new IOException("External 7z folders unsupported");
        meta.folders = new Folder[numFolders];
        for (int i = 0; i < numFolders; i++) meta.folders[i] = readFolder(r);

        while (true) {
          uid = r.readU8();
          if (uid == 0x00) break;
          if (uid == 0x0C) { // kCodersUnpackSize
            for (Folder f : meta.folders) {
              int totalOut = 0;
              for (Coder c : f.coders) totalOut += (int) c.numOut;
              f.unpackSizes = new long[totalOut];
              for (int j = 0; j < totalOut; j++) f.unpackSizes[j] = r.read7zUInt64();
            }
          } else if (uid == 0x0A) { // kCRC
            long[] crcs = new long[numFolders];
            boolean[] def = readDigests(r, numFolders, crcs);
            for (int i = 0; i < numFolders; i++) {
              meta.folders[i].hasCrc = def[i];
              meta.folders[i].crc = crcs[i];
            }
          } else {
            long len = r.read7zUInt64();
            r.skip((int) len);
          }
        }
      } else if (id == 0x08) { // kSubStreamsInfo
        int numFolders = meta.folders.length;
        int[] numUnpackStreams = new int[numFolders];
        Arrays.fill(numUnpackStreams, 1);
        sub.sizes = new long[numFolders][];
        sub.hasCrc = new boolean[numFolders][];
        sub.crcs = new long[numFolders][];

        while (true) {
          int sid = r.readU8();
          if (sid == 0x00) break;
          if (sid == 0x0D) { // kNumUnpackStream
            for (int i = 0; i < numFolders; i++) numUnpackStreams[i] = (int) r.read7zUInt64();
          } else if (sid == 0x09) { // kSize
            for (int i = 0; i < numFolders; i++) {
              int n = numUnpackStreams[i];
              sub.sizes[i] = new long[n];
              if (n == 0) continue;
              long sum = 0;
              for (int j = 0; j < n - 1; j++) {
                long sz = r.read7zUInt64();
                sub.sizes[i][j] = sz;
                sum += sz;
              }
              sub.sizes[i][n - 1] = Math.max(0, meta.folders[i].finalUnpackSize() - sum);
            }
          } else if (sid == 0x0A) { // kCRC
            int unknownDigests = 0;
            for (int i = 0; i < numFolders; i++) {
              int n = numUnpackStreams[i];
              if (n != 1 || !meta.folders[i].hasCrc) unknownDigests += n;
            }
            long[] rawCrcs = new long[unknownDigests];
            boolean[] rawDef = readDigests(r, unknownDigests, rawCrcs);
            int cur = 0;
            for (int i = 0; i < numFolders; i++) {
              int n = numUnpackStreams[i];
              sub.hasCrc[i] = new boolean[n];
              sub.crcs[i] = new long[n];
              if (n == 1 && meta.folders[i].hasCrc) {
                sub.hasCrc[i][0] = true;
                sub.crcs[i][0] = meta.folders[i].crc;
              } else {
                for (int j = 0; j < n; j++) {
                  sub.hasCrc[i][j] = rawDef[cur];
                  sub.crcs[i][j] = rawCrcs[cur++];
                }
              }
            }
          } else {
            long len = r.read7zUInt64();
            r.skip((int) len);
          }
        }
        for (int i = 0; i < numFolders; i++) {
          if (sub.sizes[i] == null) {
            int n = numUnpackStreams[i];
            sub.sizes[i] = new long[n];
            if (n == 1) sub.sizes[i][0] = meta.folders[i].finalUnpackSize();
          }
          if (sub.hasCrc[i] == null) {
            int n = numUnpackStreams[i];
            sub.hasCrc[i] = new boolean[n];
            sub.crcs[i] = new long[n];
            if (n == 1 && meta.folders[i].hasCrc) {
              sub.hasCrc[i][0] = true;
              sub.crcs[i][0] = meta.folders[i].crc;
            }
          }
        }
      } else {
        throw new IOException("Unknown 7z StreamsInfo ID: 0x" + Integer.toHexString(id));
      }
    }
    if (sub.sizes == null && meta.folders.length > 0) {
      int nf = meta.folders.length;
      sub.sizes = new long[nf][1];
      sub.hasCrc = new boolean[nf][1];
      sub.crcs = new long[nf][1];
      for (int i = 0; i < nf; i++) {
        sub.sizes[i][0] = meta.folders[i].finalUnpackSize();
        sub.hasCrc[i][0] = meta.folders[i].hasCrc;
        sub.crcs[i][0] = meta.folders[i].crc;
      }
    }
    return sub;
  }

  private static Folder readFolder(ByteBufferReader r) throws IOException {
    Folder f = new Folder();
    int numCoders = (int) r.read7zUInt64();
    if (numCoders <= 0 || numCoders > 16) throw new IOException("Invalid 7z coder count");
    f.coders = new Coder[numCoders];
    int totalIn = 0, totalOut = 0;
    for (int i = 0; i < numCoders; i++) {
      Coder c = new Coder();
      int mainByte = r.readU8();
      int idSize = mainByte & 0x0F;
      c.id = r.readBytes(idSize);
      if ((mainByte & 0x10) != 0) {
        c.numIn = r.read7zUInt64();
        c.numOut = r.read7zUInt64();
      }
      if ((mainByte & 0x20) != 0) {
        int propLen = (int) r.read7zUInt64();
        c.props = r.readBytes(propLen);
      } else {
        c.props = new byte[0];
      }
      totalIn += (int) c.numIn;
      totalOut += (int) c.numOut;
      f.coders[i] = c;
    }
    int numBindPairs = totalOut - 1;
    f.bindIn = new int[numBindPairs];
    f.bindOut = new int[numBindPairs];
    for (int i = 0; i < numBindPairs; i++) {
      f.bindIn[i] = (int) r.read7zUInt64();
      f.bindOut[i] = (int) r.read7zUInt64();
    }
    int numPacked = totalIn - numBindPairs;
    f.packedIndices = new int[numPacked];
    if (numPacked == 1) {
      for (int inIdx = 0; inIdx < totalIn; inIdx++) {
        boolean bound = false;
        for (int b : f.bindIn) if (b == inIdx) bound = true;
        if (!bound) {
          f.packedIndices[0] = inIdx;
          break;
        }
      }
    } else {
      for (int i = 0; i < numPacked; i++) f.packedIndices[i] = (int) r.read7zUInt64();
    }
    return f;
  }

  private static void readFilesInfo(
      ByteBufferReader r,
      ArchiveMeta meta,
      long[][] subSizes,
      boolean[][] subHasCrc,
      long[][] subCrcs)
      throws IOException {
    int numFiles = (int) r.read7zUInt64();
    if (numFiles < 0 || numFiles > MAX_ENTRIES)
      throw new IOException("7z archive exceeds entry limit");
    meta.entries = new EntryInfo[numFiles];
    for (int i = 0; i < numFiles; i++) {
      meta.entries[i] = new EntryInfo();
      meta.entries[i].name = "file_" + i;
    }
    boolean[] isEmptyStream = null;
    boolean[] isEmptyFile = null;
    boolean[] isAnti = null;

    while (true) {
      int propType = r.readU8();
      if (propType == 0x00) break;
      int size = (int) r.read7zUInt64();
      int endPos = r.pos + size;
      if (propType == 0x0E) { // kEmptyStream
        isEmptyStream = r.readBits(numFiles);
      } else if (propType == 0x0F) { // kEmptyFile
        int emptyCount = countTrue(isEmptyStream);
        isEmptyFile = r.readBits(emptyCount);
      } else if (propType == 0x10) { // kAnti
        int emptyCount = countTrue(isEmptyStream);
        isAnti = r.readBits(emptyCount);
      } else if (propType == 0x11) { // kName (UTF-16LE null-terminated)
        int ext = r.readU8();
        if (ext != 0) throw new IOException("External 7z filenames unsupported");
        for (int i = 0; i < numFiles && r.pos < endPos; i++) {
          StringBuilder sb = new StringBuilder();
          while (r.pos + 1 < endPos) {
            int ch = r.readU8() | (r.readU8() << 8);
            if (ch == 0) break;
            sb.append((char) ch);
          }
          meta.entries[i].name = sb.toString().replace('\\', '/');
        }
      } else if (propType == 0x14) { // kMTime (Windows FILETIME: 100ns intervals since 1601-01-01)
        boolean[] defined = r.readAllOrBits(numFiles);
        int ext = r.readU8();
        if (ext == 0) {
          for (int i = 0; i < numFiles; i++) {
            if (defined[i]) {
              long ft = r.readLe64();
              long unixMs = (ft / 10000L) - 11644473600000L;
              if (unixMs > 0) meta.entries[i].mtime = unixMs;
            }
          }
        }
      } else if (propType == 0x15) { // kWinAttributes
        boolean[] defined = r.readAllOrBits(numFiles);
        int ext = r.readU8();
        if (ext == 0) {
          for (int i = 0; i < numFiles; i++) {
            if (defined[i]) {
              long attr = r.readLeU32();
              if ((attr & 0x10L) != 0) meta.entries[i].isDir = true;
            }
          }
        }
      }
      r.pos = endPos;
    }

    int emptyIdx = 0;
    for (int i = 0; i < numFiles; i++) {
      EntryInfo e = meta.entries[i];
      if (isEmptyStream != null && isEmptyStream[i]) {
        e.hasStream = false;
        e.size = 0;
        boolean emptyFile = isEmptyFile != null && emptyIdx < isEmptyFile.length && isEmptyFile[emptyIdx];
        boolean anti = isAnti != null && emptyIdx < isAnti.length && isAnti[emptyIdx];
        emptyIdx++;
        if (!emptyFile && !anti) e.isDir = true;
      } else {
        e.hasStream = true;
      }
      if (e.isDir && !e.name.endsWith("/")) e.name = e.name + "/";
    }

    // Assign folder indices, unpack sizes, and CRCs to entries with streams
    int fIdx = 0, sIdx = 0;
    for (int i = 0; i < numFiles; i++) {
      EntryInfo e = meta.entries[i];
      if (!e.hasStream) continue;
      while (subSizes != null && fIdx < subSizes.length && sIdx >= subSizes[fIdx].length) {
        fIdx++;
        sIdx = 0;
      }
      if (subSizes != null && fIdx < subSizes.length) {
        e.folderIndex = fIdx;
        e.size = subSizes[fIdx][sIdx];
        if (subHasCrc != null && subHasCrc[fIdx] != null) {
          e.hasCrc = subHasCrc[fIdx][sIdx];
          e.crc = subCrcs[fIdx][sIdx];
        }
        sIdx++;
      }
    }
  }

  private static InputStream openFolderStream(
      RandomAccessFile raf,
      long packOffset,
      long[] packSizes,
      int packedStart,
      Folder folder,
      char[] password)
      throws IOException {
    if (folder.packedIndices.length != 1)
      throw new IOException("Multi-stream BCJ2 7z folders require external 7z unpacker");
    long packLen = packSizes[packedStart];
    InputStream stream = new BoundedRafInputStream(raf, packOffset, packLen);

    // Follow coder chain in order from packed input stream to final output
    // Build execution order by tracing which coder consumes the unbound input stream
    int numCoders = folder.coders.length;
    int currentInStream = folder.packedIndices[0];
    boolean[] used = new boolean[numCoders];
    for (int step = 0; step < numCoders; step++) {
      int coderIdx = -1;
      int inBase = 0, outBase = 0;
      for (int c = 0; c < numCoders; c++) {
        int nIn = (int) folder.coders[c].numIn;
        int nOut = (int) folder.coders[c].numOut;
        if (!used[c] && currentInStream >= inBase && currentInStream < inBase + nIn) {
          coderIdx = c;
          break;
        }
        inBase += nIn;
        outBase += nOut;
      }
      if (coderIdx < 0) throw new IOException("Invalid 7z coder chain");
      used[coderIdx] = true;
      Coder coder = folder.coders[coderIdx];
      long unpackSize =
          folder.unpackSizes != null && outBase < folder.unpackSizes.length
              ? folder.unpackSizes[outBase]
              : -1;
      stream = wrapCoder(stream, coder, unpackSize, password);

      // Find which input stream outBase binds to for the next filter
      int nextIn = -1;
      if (folder.bindOut != null) {
        for (int b = 0; b < folder.bindOut.length; b++) {
          if (folder.bindOut[b] == outBase) {
            nextIn = folder.bindIn[b];
            break;
          }
        }
      }
      if (nextIn < 0) break;
      currentInStream = nextIn;
    }
    return stream;
  }

  private static InputStream wrapCoder(
      InputStream in, Coder coder, long unpackSize, char[] password) throws IOException {
    byte[] id = coder.id;
    byte[] props = coder.props;
    // Copy: 0x00
    if (id.length == 1 && id[0] == 0x00) {
      return unpackSize >= 0 ? new LimitedInputStream(in, unpackSize) : in;
    }
    // LZMA2: 0x21
    if (id.length == 1 && id[0] == 0x21) {
      int dictProp = props.length >= 1 ? (props[0] & 0xFF) : 20;
      InputStream s = XzStreams.openLzma2(in, dictProp);
      return unpackSize >= 0 ? new LimitedInputStream(s, unpackSize) : s;
    }
    // LZMA1: 0x03, 0x01, 0x01
    if (id.length == 3 && id[0] == 0x03 && id[1] == 0x01 && id[2] == 0x01) {
      if (props.length < 5) throw new IOException("Truncated 7z LZMA properties");
      int dictSize =
          (props[1] & 0xFF)
              | ((props[2] & 0xFF) << 8)
              | ((props[3] & 0xFF) << 16)
              | ((props[4] & 0xFF) << 24);
      if (dictSize < 0) dictSize = 64 * 1024 * 1024;
      return XzStreams.openLzma1(in, props[0], dictSize, unpackSize);
    }
    // Deflate: 0x04, 0x01, 0x08
    if (id.length == 3 && id[0] == 0x04 && id[1] == 0x01 && id[2] == 0x08) {
      InputStream s = new InflaterInputStream(new ZeroDummyByteInputStream(in), new Inflater(true));
      return unpackSize >= 0 ? new LimitedInputStream(s, unpackSize) : s;
    }
    // BZip2: 0x04, 0x02, 0x02
    if (id.length == 3 && id[0] == 0x04 && id[1] == 0x02 && id[2] == 0x02) {
      InputStream s = BZip2Streams.open(in);
      return unpackSize >= 0 ? new LimitedInputStream(s, unpackSize) : s;
    }
    // BCJ x86: 0x03, 0x03, 0x01, 0x03
    if (id.length == 4 && id[0] == 0x03 && id[1] == 0x03 && id[2] == 0x01 && id[3] == 0x03) {
      return new XzStreams.BcjX86InputStream(in, 0);
    }
    // Delta: 0x03
    if (id.length == 1 && id[0] == 0x03) {
      int dist = props.length >= 1 ? ((props[0] & 0xFF) + 1) : 1;
      return new XzStreams.DeltaFilterInputStream(in, dist);
    }
    // 7z AES-256 + SHA-256: 0x06, 0xF1, 0x07, 0x01
    if (isAesCoder(id)) {
      if (password == null || password.length == 0)
        throw new PasswordRequiredException("Password required for encrypted 7z archive");
      return wrap7zAes(in, props, unpackSize, password);
    }
    StringBuilder hex = new StringBuilder();
    for (byte b : id) hex.append(String.format(Locale.ROOT, "%02X", b & 0xFF));
    throw new IOException("Unsupported 7z compression method: " + hex);
  }

  private static boolean isAesCoder(byte[] id) {
    return id != null
        && id.length == 4
        && (id[0] & 0xFF) == 0x06
        && (id[1] & 0xFF) == 0xF1
        && (id[2] & 0xFF) == 0x07
        && (id[3] & 0xFF) == 0x01;
  }

  private static InputStream wrap7zAes(
      InputStream in, byte[] props, long unpackSize, char[] password) throws IOException {
    if (props.length < 2) throw new IOException("Corrupt 7z AES properties");
    int b0 = props[0] & 0xFF;
    int numCyclesPower = b0 & 0x3F;
    if ((b0 & 0xC0) == 0) throw new IOException("Missing 7z AES IV");
    int b1 = props[1] & 0xFF;
    int saltSize = ((b0 >>> 7) & 1) + (b1 >>> 4);
    int ivSize = ((b0 >>> 6) & 1) + (b1 & 0x0F);
    if (2 + saltSize + ivSize > props.length) throw new IOException("Truncated 7z AES salt/IV");
    byte[] salt = Arrays.copyOfRange(props, 2, 2 + saltSize);
    byte[] iv = new byte[16];
    System.arraycopy(props, 2 + saltSize, iv, 0, Math.min(16, ivSize));

    byte[] pwBytes = new String(password).getBytes(StandardCharsets.UTF_16LE);
    byte[] keyBytes;
    try {
      MessageDigest sha = MessageDigest.getInstance("SHA-256");
      if (numCyclesPower == 0x3F) {
        keyBytes = new byte[32];
        System.arraycopy(salt, 0, keyBytes, 0, Math.min(salt.length, 32));
        System.arraycopy(
            pwBytes,
            0,
            keyBytes,
            Math.min(salt.length, 32),
            Math.min(pwBytes.length, Math.max(0, 32 - salt.length)));
      } else {
        if (numCyclesPower > 22) throw new IOException("Excessive 7z PBKDF iterations");
        long rounds = 1L << numCyclesPower;
        byte[] counter = new byte[8];
        for (long i = 0; i < rounds; i++) {
          sha.update(salt);
          sha.update(pwBytes);
          sha.update(counter);
          for (int c = 0; c < 8; c++) {
            if (++counter[c] != 0) break;
          }
        }
        keyBytes = sha.digest();
      }
      Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new IvParameterSpec(iv));
      InputStream cis = new CipherInputStream(in, cipher);
      return unpackSize >= 0 ? new LimitedInputStream(cis, unpackSize) : cis;
    } catch (Exception e) {
      throw new IOException("Cannot initialize 7z AES decryption", e);
    }
  }

  private static boolean[] readDigests(ByteBufferReader r, int count) throws IOException {
    return readDigests(r, count, new long[count]);
  }

  private static boolean[] readDigests(ByteBufferReader r, int count, long[] crcs)
      throws IOException {
    boolean[] defined = r.readAllOrBits(count);
    for (int i = 0; i < count; i++) {
      if (defined[i]) crcs[i] = r.readLeU32();
    }
    return defined;
  }

  private static int countTrue(boolean[] bits) {
    if (bits == null) return 0;
    int c = 0;
    for (boolean b : bits) if (b) c++;
    return c;
  }

  private static void skipStream(InputStream in, long bytes, byte[] buf) throws IOException {
    long left = bytes;
    while (left > 0) {
      int n = in.read(buf, 0, (int) Math.min(buf.length, left));
      if (n < 0) throw new EOFException("Unexpected end of 7z stream");
      Disk.checkpoint(n);
      left -= n;
    }
  }

  private static String sanitizeEntry(String raw) throws IOException {
    String s = raw.replace('\\', '/');
    while (s.startsWith("./")) s = s.substring(2);
    while (s.startsWith("/")) s = s.substring(1);
    if (s.equals(".") || s.isEmpty()) return "";
    for (String seg : s.split("/")) {
      if (seg.equals("..")) throw new IOException("Blocked unsafe parent path in 7z: " + raw);
      if (seg.equalsIgnoreCase(Disk.BIN)) return "";
    }
    return s;
  }

  private static File resolveSafe(File canonicalRoot, String safePath) throws IOException {
    File target = new File(canonicalRoot, safePath).getCanonicalFile();
    if (!target.toPath().startsWith(canonicalRoot.toPath()))
      throw new IOException("Blocked unsafe path in 7z: " + safePath);
    return target;
  }

  private static long readLeU32(RandomAccessFile raf) throws IOException {
    long b0 = raf.readUnsignedByte(),
        b1 = raf.readUnsignedByte(),
        b2 = raf.readUnsignedByte(),
        b3 = raf.readUnsignedByte();
    return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
  }

  private static final class ByteBufferReader {
    final byte[] buf;
    int pos = 0;

    ByteBufferReader(byte[] buf) {
      this.buf = buf;
    }

    int readU8() throws IOException {
      if (pos >= buf.length) throw new EOFException("Truncated 7z header");
      return buf[pos++] & 0xFF;
    }

    byte[] readBytes(int n) throws IOException {
      if (n < 0 || pos + n > buf.length) throw new EOFException("Truncated 7z header bytes");
      byte[] out = Arrays.copyOfRange(buf, pos, pos + n);
      pos += n;
      return out;
    }

    void skip(int n) throws IOException {
      if (n < 0 || pos + n > buf.length) throw new EOFException("Truncated 7z header skip");
      pos += n;
    }

    long readLeU32() throws IOException {
      long b0 = readU8(), b1 = readU8(), b2 = readU8(), b3 = readU8();
      return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
    }

    long readLe64() throws IOException {
      long lo = readLeU32(), hi = readLeU32();
      return lo | (hi << 32);
    }

    long read7zUInt64() throws IOException {
      int first = readU8();
      int mask = 0x80;
      long value = 0;
      for (int i = 0; i < 8; i++) {
        if ((first & mask) == 0) {
          long high = first & (mask - 1);
          return value | (high << (8 * i));
        }
        value |= (long) readU8() << (8 * i);
        mask >>>= 1;
      }
      return value;
    }

    boolean[] readAllOrBits(int count) throws IOException {
      int all = readU8();
      if (all != 0) {
        boolean[] out = new boolean[count];
        Arrays.fill(out, true);
        return out;
      }
      return readBits(count);
    }

    boolean[] readBits(int count) throws IOException {
      boolean[] out = new boolean[count];
      int mask = 0, cur = 0;
      for (int i = 0; i < count; i++) {
        if (mask == 0) {
          cur = readU8();
          mask = 0x80;
        }
        out[i] = (cur & mask) != 0;
        mask >>>= 1;
      }
      return out;
    }
  }

  private static final class BoundedRafInputStream extends InputStream {
    private final RandomAccessFile raf;
    private long pos;
    private long remaining;

    BoundedRafInputStream(RandomAccessFile raf, long startOffset, long length) {
      this.raf = raf;
      this.pos = startOffset;
      this.remaining = length;
    }

    @Override
    public int read() throws IOException {
      if (remaining <= 0) return -1;
      raf.seek(pos);
      int b = raf.read();
      if (b >= 0) {
        pos++;
        remaining--;
      }
      return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (remaining <= 0) return -1;
      if (len == 0) return 0;
      raf.seek(pos);
      int n = raf.read(b, off, (int) Math.min(len, remaining));
      if (n > 0) {
        pos += n;
        remaining -= n;
      }
      return n;
    }
  }

  private static final class LimitedInputStream extends InputStream {
    private final InputStream in;
    private long remaining;

    LimitedInputStream(InputStream in, long limit) {
      this.in = in;
      this.remaining = limit;
    }

    @Override
    public int read() throws IOException {
      if (remaining <= 0) return -1;
      int b = in.read();
      if (b >= 0) remaining--;
      return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (remaining <= 0) return -1;
      if (len == 0) return 0;
      int n = in.read(b, off, (int) Math.min(len, remaining));
      if (n > 0) remaining -= n;
      return n;
    }

    @Override
    public void close() throws IOException {
      in.close();
    }
  }

  private static final class ZeroDummyByteInputStream extends InputStream {
    private final InputStream in;
    private boolean dummyAdded = false;

    ZeroDummyByteInputStream(InputStream in) {
      this.in = in;
    }

    @Override
    public int read() throws IOException {
      int b = in.read();
      if (b == -1 && !dummyAdded) {
        dummyAdded = true;
        return 0;
      }
      return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      int n = in.read(b, off, len);
      if (n == -1 && !dummyAdded && len > 0) {
        dummyAdded = true;
        b[off] = 0;
        return 1;
      }
      return n;
    }
  }
}
