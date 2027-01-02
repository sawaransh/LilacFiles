package in.sawaransh.lilacfiles;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.CRC32;

/**
 * Pure-Java RAR (.rar) reader and extractor supporting RAR5 and RAR4 archives.
 * Lists & browses all RAR4 and RAR5 archives; extracts stored RAR4/RAR5 entries and
 * RAR5 v50 LZ+Huffman compressed streams without external native libraries.
 */
final class RarArchive {
  private static final byte[] RAR5_MAGIC = {0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00};
  private static final byte[] RAR4_MAGIC = {0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00};
  private static final int MAX_ENTRIES = 50000;
  private static final long MAX_BYTES = 2L * 1024 * 1024 * 1024;

  static final class EntryInfo {
    String name;
    long unpackedSize;
    long packedSize;
    long dataOffset;
    long mtime;
    long crc;
    boolean hasCrc;
    boolean isDir;
    boolean encrypted;
    boolean solid;
    int version; // 50 = RAR5, 40 = RAR4
    int method; // 0 = store, >0 = compressed
    int dictSize;
  }

  static boolean isRar(File f) {
    if (f.getName().toLowerCase(Locale.ROOT).endsWith(".rar")) return true;
    try (InputStream in = new FileInputStream(f)) {
      byte[] h = new byte[8];
      int n = XzStreams.readFully(in, h, 0, 8);
      if (n >= 8 && Arrays.equals(h, RAR5_MAGIC)) return true;
      return n >= 7 && Arrays.equals(Arrays.copyOf(h, 7), RAR4_MAGIC);
    } catch (IOException e) {
      return false;
    }
  }

  static String baseName(File f) {
    String n = f.getName();
    int dot = n.lastIndexOf('.');
    return dot > 0 ? n.substring(0, dot) : n;
  }

  static List<EntryInfo> list(File archive) throws IOException {
    try (RandomAccessFile raf = new RandomAccessFile(archive, "r")) {
      int ver = detectVersion(raf);
      return ver == 5 ? parseRar5(raf) : parseRar4(raf);
    }
  }

  static File extractSingle(File archive, String entryPath, File destFolder) throws IOException {
    List<EntryInfo> entries = list(archive);
    Rar5Unpacker unpacker = null;
    try (RandomAccessFile raf = new RandomAccessFile(archive, "r")) {
      for (EntryInfo e : entries) {
        if (e.isDir) continue;
        boolean match = entryPath.equals(e.name);
        if (!match && !e.solid) continue;
        if (e.encrypted) throw new IOException("Password-protected RAR archives require an external RAR app");
        if (unpacker == null && e.version == 50 && e.method > 0) {
          unpacker = new Rar5Unpacker(e.dictSize);
        }
        if (match) {
          File out = Disk.unique(destFolder, new File(e.name).getName());
          try (OutputStream fout = new BufferedOutputStream(new FileOutputStream(out))) {
            extractEntryTo(raf, e, fout, unpacker);
          } catch (IOException | RuntimeException ex) {
            out.delete();
            throw ex;
          }
          if (e.mtime > 0) out.setLastModified(e.mtime);
          return out;
        } else if (e.solid && e.version == 50 && e.method > 0) {
          // Maintain solid dictionary state up to target entry
          extractEntryTo(raf, e, OutputStream.nullOutputStream(), unpacker);
        }
      }
    }
    throw new IOException("Entry not found in RAR archive");
  }

  static void extractAll(File archive, File destRoot) throws IOException {
    List<EntryInfo> entries = list(archive);
    if (!destRoot.exists()) Disk.check(destRoot.mkdirs(), "Cannot create extraction folder");
    File canonicalRoot = destRoot.getCanonicalFile();

    long totalBytes = 0;
    Rar5Unpacker unpacker = null;
    try (RandomAccessFile raf = new RandomAccessFile(archive, "r")) {
      for (EntryInfo e : entries) {
        Disk.check(!Thread.currentThread().isInterrupted(), "Operation stopped");
        if (e.encrypted)
          throw new IOException("Password-protected RAR archives require an external RAR app");
        String safe = sanitizeEntry(e.name);
        if (safe.isEmpty()) continue;
        File target = new File(canonicalRoot, safe).getCanonicalFile();
        if (!target.toPath().startsWith(canonicalRoot.toPath()))
          throw new IOException("Blocked unsafe path in RAR: " + e.name);
        if (e.isDir) {
          if (!target.exists() && !target.mkdirs())
            throw new IOException("Cannot create folder " + target.getName());
          continue;
        }
        totalBytes += e.unpackedSize;
        Disk.check(totalBytes <= MAX_BYTES, "Archive exceeds the extraction limit");
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) Disk.check(parent.mkdirs(), "Cannot create folder");
        if (target.exists()) target = Disk.unique(parent, target.getName());

        if (e.version == 50 && e.method > 0 && (unpacker == null || unpacker.window.length < e.dictSize)) {
          unpacker = new Rar5Unpacker(e.dictSize);
        }
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
          extractEntryTo(raf, e, out, unpacker);
        } catch (IOException | RuntimeException ex) {
          target.delete();
          throw ex;
        }
        if (e.mtime > 0) target.setLastModified(e.mtime);
      }
    }
  }

  private static void extractEntryTo(
      RandomAccessFile raf, EntryInfo e, OutputStream out, Rar5Unpacker unpacker)
      throws IOException {
    raf.seek(e.dataOffset);
    CRC32 crc = new CRC32();
    if (e.method == 0) {
      byte[] buf = new byte[65536];
      long left = e.unpackedSize;
      while (left > 0) {
        int n = raf.read(buf, 0, (int) Math.min(buf.length, left));
        if (n < 0) throw new EOFException("Unexpected end of RAR file");
        Disk.checkpoint(n);
        crc.update(buf, 0, n);
        out.write(buf, 0, n);
        left -= n;
      }
    } else if (e.version == 50) {
      byte[] packed = new byte[(int) Math.min(e.packedSize, 256 * 1024 * 1024)];
      if (e.packedSize > packed.length)
        throw new IOException("RAR5 entry exceeds built-in memory limit");
      raf.readFully(packed);
      unpacker.unpack(packed, e.unpackedSize, e.solid, out, crc);
    } else {
      throw new IOException(
          "Legacy RAR v3/v4 compression requires an external RAR app (RAR5 and stored RAR4 are supported natively)");
    }
    if (e.hasCrc && (crc.getValue() & 0xFFFFFFFFL) != (e.crc & 0xFFFFFFFFL)) {
      throw new IOException("Corrupt RAR entry CRC: " + e.name);
    }
  }

  private static int detectVersion(RandomAccessFile raf) throws IOException {
    long len = raf.length();
    // Search first 64 KB for SFX or direct RAR signature
    byte[] probe = new byte[(int) Math.min(len, 65536)];
    raf.seek(0);
    raf.readFully(probe);
    for (int i = 0; i <= probe.length - 7; i++) {
      if (probe[i] == 0x52
          && probe[i + 1] == 0x61
          && probe[i + 2] == 0x72
          && probe[i + 3] == 0x21
          && probe[i + 4] == 0x1A
          && probe[i + 5] == 0x07) {
        if (i + 8 <= probe.length && probe[i + 6] == 0x01 && probe[i + 7] == 0x00) {
          raf.seek(i + 8);
          return 5;
        }
        if (probe[i + 6] == 0x00) {
          raf.seek(i + 7);
          return 4;
        }
      }
    }
    throw new IOException("Not a valid RAR archive");
  }

  private static List<EntryInfo> parseRar5(RandomAccessFile raf) throws IOException {
    List<EntryInfo> out = new ArrayList<>();
    long fileLen = raf.length();
    while (raf.getFilePointer() + 7 <= fileLen) {
      long hdrCrc = readLeU32(raf);
      long hdrSize = readVint(raf);
      if (hdrSize <= 0 || hdrSize > 16 * 1024 * 1024 || raf.getFilePointer() + hdrSize > fileLen)
        break;
      byte[] hdr = new byte[(int) hdrSize];
      raf.readFully(hdr);
      VintReader vr = new VintReader(hdr);
      int headerType = (int) vr.readVint();
      int headerFlags = (int) vr.readVint();
      long extraSize = (headerFlags & 0x01) != 0 ? vr.readVint() : 0;
      long dataSize = (headerFlags & 0x02) != 0 ? vr.readVint() : 0;
      long dataStart = raf.getFilePointer();

      if (headerType == 4) { // Archive encryption header
        throw new IOException("Encrypted RAR5 headers require a password in an external RAR app");
      }
      if (headerType == 5) break; // End of archive header
      if (headerType == 2) { // File header
        EntryInfo e = new EntryInfo();
        e.version = 50;
        e.packedSize = dataSize;
        e.dataOffset = dataStart;
        int fileFlags = (int) vr.readVint();
        e.isDir = (fileFlags & 0x01) != 0;
        boolean hasMtime = (fileFlags & 0x02) != 0;
        e.hasCrc = (fileFlags & 0x04) != 0;
        boolean unknownUnpacked = (fileFlags & 0x08) != 0;
        e.unpackedSize = unknownUnpacked ? 0 : vr.readVint();
        vr.readVint(); // attributes
        if (hasMtime) e.mtime = vr.readLeU32() * 1000L;
        if (e.hasCrc) e.crc = vr.readLeU32();
        int compInfo = (int) vr.readVint();
        int algVer = compInfo & 0x3F;
        e.solid = (compInfo & 0x40) != 0;
        e.method = (compInfo >>> 7) & 0x07;
        int dictLog = (compInfo >>> 10) & 0x0F;
        int dictFrac = (compInfo >>> 14) & 0x1F;
        long dictBytes = (128L * 1024L << dictLog) + ((128L * 1024L << dictLog) / 32L) * dictFrac;
        e.dictSize = (int) Math.min(Math.max(131072L, dictBytes), 64L * 1024 * 1024);
        if (algVer != 0 && e.method != 0) e.version = 51; // unsupported future version
        vr.readVint(); // host OS
        int nameLen = (int) vr.readVint();
        byte[] nameBytes = vr.readBytes(nameLen);
        e.name = new String(nameBytes, StandardCharsets.UTF_8).replace('\\', '/');
        if (e.isDir && !e.name.endsWith("/")) e.name += "/";

        if (extraSize > 0 && vr.pos < hdr.length) {
          int extraEnd = hdr.length;
          while (vr.pos < extraEnd) {
            int recSize = (int) vr.readVint();
            int nextRec = vr.pos + recSize;
            if (recSize <= 0 || nextRec > extraEnd) break;
            int recType = (int) vr.readVint();
            if (recType == 0x01) e.encrypted = true; // File encryption record
            vr.pos = nextRec;
          }
        }
        if (out.size() >= MAX_ENTRIES) throw new IOException("RAR archive exceeds entry limit");
        out.add(e);
      }
      raf.seek(dataStart + dataSize);
    }
    return out;
  }

  private static List<EntryInfo> parseRar4(RandomAccessFile raf) throws IOException {
    List<EntryInfo> out = new ArrayList<>();
    long fileLen = raf.length();
    while (raf.getFilePointer() + 7 <= fileLen) {
      long blockStart = raf.getFilePointer();
      raf.readUnsignedShort(); // head CRC
      int headType = raf.readUnsignedByte();
      int headFlags = raf.readUnsignedByte() | (raf.readUnsignedByte() << 8);
      int headSize = raf.readUnsignedByte() | (raf.readUnsignedByte() << 8);
      if (headSize < 7 || blockStart + headSize > fileLen) break;
      if (headType == 0x7B) break; // End of archive

      long addSize = 0;
      if (headType == 0x74) { // File block
        EntryInfo e = new EntryInfo();
        e.version = 40;
        long packLow = readLeU32(raf);
        long unpLow = readLeU32(raf);
        raf.readUnsignedByte(); // host OS
        e.crc = readLeU32(raf);
        e.hasCrc = true;
        long dosTime = readLeU32(raf);
        e.mtime = dosToJavaTime(dosTime);
        int unpVer = raf.readUnsignedByte();
        int method = raf.readUnsignedByte();
        e.method = method == 0x30 ? 0 : (method - 0x30);
        int nameSize = raf.readUnsignedByte() | (raf.readUnsignedByte() << 8);
        readLeU32(raf); // attr

        long packHigh = 0, unpHigh = 0;
        if ((headFlags & 0x0100) != 0) {
          packHigh = readLeU32(raf);
          unpHigh = readLeU32(raf);
        }
        e.packedSize = packLow | (packHigh << 32);
        e.unpackedSize = unpLow | (unpHigh << 32);
        addSize = e.packedSize;
        e.encrypted = (headFlags & 0x04) != 0;
        e.solid = (headFlags & 0x10) != 0;
        e.isDir = (headFlags & 0xE0) == 0xE0;

        int maxName = (int) Math.min(nameSize, Math.max(0, blockStart + headSize - raf.getFilePointer()));
        byte[] nameBytes = new byte[maxName];
        raf.readFully(nameBytes);
        int zeroIdx = -1;
        for (int i = 0; i < nameBytes.length; i++) {
          if (nameBytes[i] == 0) {
            zeroIdx = i;
            break;
          }
        }
        e.name =
            new String(
                    nameBytes,
                    0,
                    zeroIdx >= 0 ? zeroIdx : nameBytes.length,
                    StandardCharsets.UTF_8)
                .replace('\\', '/');
        if (e.isDir && !e.name.endsWith("/")) e.name += "/";
        e.dataOffset = blockStart + headSize;
        if (unpVer >= 50) e.version = 50;
        if (out.size() >= MAX_ENTRIES) throw new IOException("RAR archive exceeds entry limit");
        out.add(e);
      } else if ((headFlags & 0x8000) != 0) {
        addSize = readLeU32(raf);
      }
      raf.seek(blockStart + headSize + addSize);
    }
    return out;
  }

  /** RAR5 v50 LZ + Canonical Huffman stream decompressor. */
  private static final class Rar5Unpacker {
    private static final int NC = 306;
    private static final int DC = 64;
    private static final int LDC = 16;
    private static final int RC = 44;
    private static final int BC = 20;

    final byte[] window;
    final int mask;
    int winPos = 0;
    final int[] oldDist = new int[4];
    int lastLength = 0;

    final HuffTable mainTable = new HuffTable();
    final HuffTable distTable = new HuffTable();
    final HuffTable lowDistTable = new HuffTable();
    final HuffTable repTable = new HuffTable();
    boolean tablesReady = false;

    Rar5Unpacker(int dictSize) {
      int pow2 = Integer.highestOneBit(Math.max(131072, dictSize - 1)) << 1;
      this.window = new byte[pow2];
      this.mask = pow2 - 1;
    }

    void unpack(byte[] packed, long unpackedSize, boolean solid, OutputStream out, CRC32 crc)
        throws IOException {
      if (!solid) {
        winPos = 0;
        Arrays.fill(oldDist, 0);
        lastLength = 0;
        tablesReady = false;
      }
      BitReader br = new BitReader(packed);
      long written = 0;
      int flushedUpTo = winPos;
      byte[] outChunk = new byte[32768];

      while (written < unpackedSize) {
        // Read block header aligned to byte boundary
        br.alignByte();
        if (br.eof()) break;
        int blockFlags = br.readBits(8);
        int blockCheck = br.readBits(8);
        int byteCount = ((blockFlags >>> 3) & 3) + 1;
        if (byteCount == 4) throw new IOException("Corrupt RAR5 block size header");
        int blockBitSize = (blockFlags & 7) + 1;
        int blockBytes = 0;
        int checkXor = 0x5A ^ blockFlags;
        for (int i = 0; i < byteCount; i++) {
          int b = br.readBits(8);
          checkXor ^= b;
          blockBytes |= b << (i * 8);
        }
        if ((checkXor & 0xFF) != blockCheck) throw new IOException("Corrupt RAR5 block checksum");
        long blockEndBit = br.bitPos() + (blockBytes - 1L) * 8L + blockBitSize;
        boolean tablePresent = (blockFlags & 0x80) != 0;
        if (tablePresent) {
          readTables(br);
          tablesReady = true;
        } else if (!tablesReady) {
          throw new IOException("Missing RAR5 Huffman tables");
        }

        while (br.bitPos() < blockEndBit && written < unpackedSize) {
          int sym = mainTable.decode(br);
          if (sym < 256) {
            window[winPos & mask] = (byte) sym;
            winPos++;
            written++;
          } else if (sym >= 262) {
            int length = slotToLength(br, sym - 262);
            int distSlot = distTable.decode(br);
            int distance = 1;
            if (distSlot < 4) {
              distance += distSlot;
            } else {
              int dBits = (distSlot / 2) - 1;
              distance += (2 | (distSlot & 1)) << dBits;
              if (dBits >= 4) {
                if (dBits > 4) distance += br.readBits(dBits - 4) << 4;
                distance += lowDistTable.decode(br);
              } else {
                distance += br.readBits(dBits);
              }
            }
            if (distance > 0x100) {
              length++;
              if (distance > 0x2000) {
                length++;
                if (distance > 0x40000) length++;
              }
            }
            insertOldDist(distance);
            lastLength = length;
            written += copyMatch(distance, length, unpackedSize - written);
          } else if (sym == 256) {
            // RAR5 executable byte filter record — unsupported complex VM/delta filter check
            throw new IOException(
                "This RAR5 archive uses executable filters; please open with an external RAR app");
          } else if (sym == 257) {
            if (lastLength != 0) {
              written += copyMatch(oldDist[0], lastLength, unpackedSize - written);
            }
          } else {
            int idx = sym - 258;
            int distance = oldDist[idx];
            for (int i = idx; i > 0; i--) oldDist[i] = oldDist[i - 1];
            oldDist[0] = distance;
            int lenSlot = repTable.decode(br);
            int length = slotToLength(br, lenSlot);
            lastLength = length;
            written += copyMatch(distance, length, unpackedSize - written);
          }

          if (winPos - flushedUpTo >= outChunk.length) {
            flushedUpTo = flushWindow(flushedUpTo, winPos, outChunk, out, crc);
          }
        }
        br.setBitPos(blockEndBit);
      }
      if (winPos > flushedUpTo) {
        flushWindow(flushedUpTo, winPos, outChunk, out, crc);
      }
    }

    private void insertOldDist(int distance) {
      oldDist[3] = oldDist[2];
      oldDist[2] = oldDist[1];
      oldDist[1] = oldDist[0];
      oldDist[0] = distance;
    }

    private static int slotToLength(BitReader br, int slot) throws IOException {
      int lBits, len;
      if (slot < 8) {
        lBits = 0;
        len = 2 + slot;
      } else {
        lBits = slot / 4 - 1;
        len = 2 + ((4 | (slot & 3)) << lBits);
      }
      if (lBits > 0) len += br.readBits(lBits);
      return len;
    }

    private int copyMatch(int distance, int length, long maxAllowed) {
      int count = (int) Math.min(length, maxAllowed);
      for (int i = 0; i < count; i++) {
        window[winPos & mask] = window[(winPos - distance) & mask];
        winPos++;
      }
      return count;
    }

    private int flushWindow(int from, int to, byte[] tmp, OutputStream out, CRC32 crc)
        throws IOException {
      int cur = from;
      while (cur < to) {
        int step = Math.min(tmp.length, to - cur);
        for (int i = 0; i < step; i++) tmp[i] = window[(cur + i) & mask];
        Disk.checkpoint(step);
        crc.update(tmp, 0, step);
        out.write(tmp, 0, step);
        cur += step;
      }
      return cur;
    }

    private void readTables(BitReader br) throws IOException {
      int[] bitLen = new int[BC];
      for (int i = 0; i < BC; i++) {
        int len = br.readBits(4);
        if (len == 15) {
          int zeroCount = br.readBits(4);
          if (zeroCount == 0) bitLen[i] = 15;
          else {
            zeroCount += 2;
            while (zeroCount-- > 0 && i < BC) bitLen[i++] = 0;
            i--;
          }
        } else bitLen[i] = len;
      }
      HuffTable blTable = new HuffTable();
      blTable.build(bitLen, BC);

      int total = NC + DC + LDC + RC;
      int[] table = new int[total];
      for (int i = 0; i < total; ) {
        int num = blTable.decode(br);
        if (num < 16) {
          table[i++] = num;
        } else if (num < 18) {
          if (i == 0) throw new IOException("Corrupt RAR5 Huffman repeat");
          int n = (num == 16) ? (br.readBits(3) + 3) : (br.readBits(7) + 11);
          int prev = table[i - 1];
          while (n-- > 0 && i < total) table[i++] = prev;
        } else {
          int n = (num == 18) ? (br.readBits(3) + 3) : (br.readBits(7) + 11);
          while (n-- > 0 && i < total) table[i++] = 0;
        }
      }
      mainTable.build(Arrays.copyOfRange(table, 0, NC), NC);
      distTable.build(Arrays.copyOfRange(table, NC, NC + DC), DC);
      lowDistTable.build(Arrays.copyOfRange(table, NC + DC, NC + DC + LDC), LDC);
      repTable.build(Arrays.copyOfRange(table, NC + DC + LDC, total), RC);
    }
  }

  private static final class HuffTable {
    private static final int MAX_BITS = 15;
    final int[] decodeLen = new int[16];
    final int[] decodePos = new int[16];
    int[] decodeNum;

    void build(int[] len, int size) {
      decodeNum = new int[size];
      int[] lenCount = new int[16];
      for (int i = 0; i < size; i++) {
        if (len[i] > 0 && len[i] <= MAX_BITS) lenCount[len[i]]++;
      }
      decodePos[0] = 0;
      decodeLen[0] = 0;
      long upperLimit = 0;
      for (int bits = 1; bits <= MAX_BITS; bits++) {
        upperLimit += lenCount[bits];
        long leftAligned = upperLimit << (16 - bits);
        upperLimit *= 2;
        decodeLen[bits] = (int) leftAligned;
        decodePos[bits] = decodePos[bits - 1] + lenCount[bits - 1];
      }
      int[] copyPos = decodePos.clone();
      for (int i = 0; i < size; i++) {
        int l = len[i];
        if (l > 0 && l <= MAX_BITS) decodeNum[copyPos[l]++] = i;
      }
    }

    int decode(BitReader br) throws IOException {
      int bitField = br.peek16();
      int bits = 1;
      while (bits < MAX_BITS && bitField >= decodeLen[bits]) bits++;
      br.skipBits(bits);
      int dist = (bitField - (bits == 1 ? 0 : decodeLen[bits - 1])) >>> (16 - bits);
      int pos = decodePos[bits] + dist;
      if (pos < 0 || pos >= decodeNum.length) pos = 0;
      return decodeNum[pos];
    }
  }

  private static final class BitReader {
    final byte[] data;
    long bitPos = 0;

    BitReader(byte[] data) {
      this.data = data;
    }

    long bitPos() {
      return bitPos;
    }

    void setBitPos(long pos) {
      this.bitPos = pos;
    }

    boolean eof() {
      return (bitPos >>> 3) >= data.length;
    }

    void alignByte() {
      long rem = bitPos & 7;
      if (rem != 0) bitPos += 8 - rem;
    }

    int peek16() {
      int byteIdx = (int) (bitPos >>> 3);
      int bitOff = (int) (bitPos & 7);
      int b0 = byteIdx < data.length ? (data[byteIdx] & 0xFF) : 0;
      int b1 = byteIdx + 1 < data.length ? (data[byteIdx + 1] & 0xFF) : 0;
      int b2 = byteIdx + 2 < data.length ? (data[byteIdx + 2] & 0xFF) : 0;
      int combined = (b0 << 16) | (b1 << 8) | b2;
      return (combined >>> (8 - bitOff)) & 0xFFFF;
    }

    void skipBits(int n) {
      bitPos += n;
    }

    int readBits(int n) {
      if (n == 0) return 0;
      int res = 0;
      int left = n;
      while (left > 0) {
        int step = Math.min(16, left);
        int val = peek16() >>> (16 - step);
        bitPos += step;
        res = (res << step) | val;
        left -= step;
      }
      return res;
    }
  }

  private static final class VintReader {
    final byte[] buf;
    int pos = 0;

    VintReader(byte[] buf) {
      this.buf = buf;
    }

    long readVint() throws IOException {
      long val = 0;
      for (int i = 0; i < 10; i++) {
        if (pos >= buf.length) throw new EOFException("Truncated RAR5 vint");
        int b = buf[pos++] & 0xFF;
        val |= (long) (b & 0x7F) << (i * 7);
        if ((b & 0x80) == 0) return val;
      }
      throw new IOException("Corrupt RAR5 vint");
    }

    long readLeU32() throws IOException {
      if (pos + 4 > buf.length) throw new EOFException("Truncated RAR5 uint32");
      long b0 = buf[pos++] & 0xFFL,
          b1 = buf[pos++] & 0xFFL,
          b2 = buf[pos++] & 0xFFL,
          b3 = buf[pos++] & 0xFFL;
      return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
    }

    byte[] readBytes(int len) throws IOException {
      if (len < 0 || pos + len > buf.length) throw new EOFException("Truncated RAR5 field");
      byte[] out = Arrays.copyOfRange(buf, pos, pos + len);
      pos += len;
      return out;
    }
  }

  private static long readVint(RandomAccessFile raf) throws IOException {
    long val = 0;
    for (int i = 0; i < 10; i++) {
      int b = raf.read();
      if (b < 0) throw new EOFException("Truncated RAR5 vint");
      val |= (long) (b & 0x7F) << (i * 7);
      if ((b & 0x80) == 0) return val;
    }
    throw new IOException("Corrupt RAR5 vint");
  }

  private static long readLeU32(RandomAccessFile raf) throws IOException {
    long b0 = raf.readUnsignedByte(),
        b1 = raf.readUnsignedByte(),
        b2 = raf.readUnsignedByte(),
        b3 = raf.readUnsignedByte();
    return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
  }

  private static long dosToJavaTime(long dos) {
    int sec = (int) ((dos & 0x1F) * 2);
    int min = (int) ((dos >>> 5) & 0x3F);
    int hr = (int) ((dos >>> 11) & 0x1F);
    int day = (int) ((dos >>> 16) & 0x1F);
    int mon = (int) (((dos >>> 21) & 0x0F) - 1);
    int yr = (int) (((dos >>> 25) & 0x7F) + 1980);
    if (mon < 0 || mon > 11 || day < 1 || day > 31) return 0;
    Calendar cal = Calendar.getInstance();
    cal.set(yr, mon, day, hr, min, sec);
    return cal.getTimeInMillis();
  }

  private static String sanitizeEntry(String raw) throws IOException {
    String s = raw.replace('\\', '/');
    while (s.startsWith("./")) s = s.substring(2);
    while (s.startsWith("/")) s = s.substring(1);
    if (s.equals(".") || s.isEmpty()) return "";
    for (String seg : s.split("/")) {
      if (seg.equals("..")) throw new IOException("Blocked parent path in RAR: " + raw);
      if (seg.equalsIgnoreCase(Disk.BIN)) return "";
    }
    return s;
  }
}
