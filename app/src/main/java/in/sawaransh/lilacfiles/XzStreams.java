package in.sawaransh.lilacfiles;

import java.io.*;
import java.util.Arrays;
import java.util.zip.CRC32;

/**
 * Pure-Java XZ (.xz), LZMA2, and classic LZMA1 streaming decoders and XZ encoder.
 * Zero external dependencies. Used for .xz, .tar.xz / .txz, and .7z archives.
 */
final class XzStreams {
  private static final byte[] XZ_MAGIC = {(byte) 0xFD, '7', 'z', 'X', 'Z', 0x00};
  private static final long[] CRC64_TABLE = new long[256];

  static {
    final long poly = 0xC96C5795D7870F42L;
    for (int b = 0; b < 256; b++) {
      long r = b;
      for (int i = 0; i < 8; i++) {
        if ((r & 1L) == 1L) r = (r >>> 1) ^ poly;
        else r >>>= 1;
      }
      CRC64_TABLE[b] = r;
    }
  }

  static long updateCrc64(long crc, byte[] buf, int off, int len) {
    long c = ~crc;
    for (int i = 0; i < len; i++) {
      c = CRC64_TABLE[(int) ((c ^ buf[off + i]) & 0xFF)] ^ (c >>> 8);
    }
    return ~c;
  }

  static boolean isXz(File f) {
    String n = f.getName().toLowerCase(java.util.Locale.ROOT);
    if (n.endsWith(".xz") || n.endsWith(".txz")) return true;
    try (InputStream in = new FileInputStream(f)) {
      byte[] h = new byte[6];
      return readFully(in, h, 0, 6) == 6 && Arrays.equals(h, XZ_MAGIC);
    } catch (IOException e) {
      return false;
    }
  }

  static InputStream openXz(InputStream raw) throws IOException {
    return new XzInputStream(raw);
  }

  static OutputStream createXz(OutputStream raw) throws IOException {
    return new XzOutputStream(raw);
  }

  static InputStream openLzma2(InputStream in, int dictProp) throws IOException {
    return new Lzma2InputStream(in, decodeLzma2DictSize(dictProp));
  }

  static InputStream openLzma1(InputStream in, byte propByte, int dictSize, long unpackSize)
      throws IOException {
    return new Lzma1InputStream(in, propByte, dictSize, unpackSize);
  }

  static int decodeLzma2DictSize(int prop) throws IOException {
    int bits = prop & 0xFF;
    if (bits > 40) throw new IOException("Invalid LZMA2 dictionary property");
    if (bits == 40) return 0x7FFFFFF0;
    long size = (2L | (bits & 1L)) << (bits / 2 + 11);
    return (int) Math.min(size, 64 * 1024 * 1024); // Cap at 64 MiB on mobile
  }

  /** Valid .xz stream encoder using LZMA2 uncompressed chunks + CRC64 integrity check. */
  static final class XzOutputStream extends OutputStream {
    private final OutputStream out;
    private final byte[] chunk = new byte[65536];
    private int chunkPos = 0;
    private long uncompressedSize = 0;
    private long compressedBlockPayload = 0;
    private long blockCrc64 = 0;
    private boolean blockStarted = false;
    private long blockHeaderSize = 0;
    private boolean closed = false;

    XzOutputStream(OutputStream raw) throws IOException {
      this.out = raw;
      // Stream Header: 6-byte magic + 2-byte stream flags (0x00, 0x04 = CRC64) + 4-byte CRC32
      out.write(XZ_MAGIC);
      byte[] flags = {0x00, 0x04};
      out.write(flags);
      writeLe32(out, crc32(flags, 0, 2));
    }

    private void ensureBlockStarted() throws IOException {
      if (blockStarted) return;
      blockStarted = true;
      // Block Header: 1 filter (LZMA2 id=0x21, propsSize=1, dictProp=0x14 => 1 MiB)
      // Total header size = 8 bytes => encoded size byte = (8 / 4) - 1 = 1
      byte[] bh = new byte[8];
      bh[0] = 1; // (1 + 1) * 4 = 8 bytes total including CRC32
      bh[1] = 0x00; // 1 filter, no compressed/uncompressed sizes in header
      bh[2] = 0x21; // Filter ID: LZMA2
      bh[3] = 0x01; // Size of properties = 1
      bh[4] = 0x14; // Dictionary property
      // bh[5..7] = 0x00 padding (wait: 4 bytes CRC32 means 8 bytes total -> 4 bytes data + 4 bytes CRC -> need 12 bytes!)
      bh = new byte[12];
      bh[0] = 2; // (2 + 1) * 4 = 12 bytes total
      bh[1] = 0x00;
      bh[2] = 0x21;
      bh[3] = 0x01;
      bh[4] = 0x14;
      int crc = crc32(bh, 0, 8);
      bh[8] = (byte) crc;
      bh[9] = (byte) (crc >>> 8);
      bh[10] = (byte) (crc >>> 16);
      bh[11] = (byte) (crc >>> 24);
      out.write(bh);
      blockHeaderSize = 12;
    }

    @Override
    public void write(int b) throws IOException {
      chunk[chunkPos++] = (byte) b;
      if (chunkPos == chunk.length) flushChunk();
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
      while (len > 0) {
        int copy = Math.min(len, chunk.length - chunkPos);
        System.arraycopy(b, off, chunk, chunkPos, copy);
        chunkPos += copy;
        off += copy;
        len -= copy;
        if (chunkPos == chunk.length) flushChunk();
      }
    }

    private void flushChunk() throws IOException {
      if (chunkPos == 0) return;
      ensureBlockStarted();
      // LZMA2 uncompressed chunk: control 0x01 (dict reset on first) or 0x02, 2-byte (len - 1) big-endian
      int ctrl = uncompressedSize == 0 ? 0x01 : 0x02;
      int u = chunkPos - 1;
      out.write(ctrl);
      out.write((u >>> 8) & 0xFF);
      out.write(u & 0xFF);
      out.write(chunk, 0, chunkPos);
      blockCrc64 = updateCrc64(blockCrc64, chunk, 0, chunkPos);
      uncompressedSize += chunkPos;
      compressedBlockPayload += 3 + chunkPos;
      chunkPos = 0;
    }

    @Override
    public void close() throws IOException {
      if (closed) return;
      closed = true;
      flushChunk();
      ByteArrayOutputStream indexBuf = new ByteArrayOutputStream();
      indexBuf.write(0x00); // Index indicator
      if (blockStarted) {
        // End of LZMA2 stream marker: 0x00
        out.write(0x00);
        compressedBlockPayload += 1;
        int pad = (int) ((4 - (compressedBlockPayload & 3)) & 3);
        for (int i = 0; i < pad; i++) out.write(0x00);
        writeLe64(out, blockCrc64);
        long unpaddedSize = blockHeaderSize + compressedBlockPayload + 8;
        writeVli(indexBuf, 1); // 1 record
        writeVli(indexBuf, unpaddedSize);
        writeVli(indexBuf, uncompressedSize);
      } else {
        writeVli(indexBuf, 0); // 0 records
      }
      while ((indexBuf.size() & 3) != 0) indexBuf.write(0x00);
      byte[] idxBytes = indexBuf.toByteArray();
      out.write(idxBytes);
      writeLe32(out, crc32(idxBytes, 0, idxBytes.length));
      long indexTotalSize = idxBytes.length + 4L;
      long backwardSizeWords = (indexTotalSize / 4) - 1;

      // Stream Footer: 4-byte CRC32 + 4-byte Backward Size + 2-byte Stream Flags + 'Y', 'Z'
      byte[] footerBody = new byte[6];
      footerBody[0] = (byte) backwardSizeWords;
      footerBody[1] = (byte) (backwardSizeWords >>> 8);
      footerBody[2] = (byte) (backwardSizeWords >>> 16);
      footerBody[3] = (byte) (backwardSizeWords >>> 24);
      footerBody[4] = 0x00;
      footerBody[5] = 0x04; // CRC64
      writeLe32(out, crc32(footerBody, 0, 6));
      out.write(footerBody);
      out.write('Y');
      out.write('Z');
      out.flush();
      out.close();
    }
  }

  /** Streaming XZ container decoder supporting LZMA2, BCJ x86/ARM, and Delta filters. */
  private static final class XzInputStream extends InputStream {
    private final PushbackInputStream in;
    private InputStream blockStream;
    private int checkSize;
    private boolean eof = false;
    private final byte[] one = new byte[1];

    XzInputStream(InputStream raw) throws IOException {
      this.in = new PushbackInputStream(new BufferedInputStream(raw), 16);
      readStreamHeader(true);
    }

    private boolean readStreamHeader(boolean first) throws IOException {
      byte[] h = new byte[12];
      int firstByte = in.read();
      while (!first && firstByte == 0x00) {
        // Stream padding between concatenated .xz streams (multiples of 4 zero bytes)
        for (int i = 0; i < 3; i++) {
          if (in.read() != 0x00) throw new IOException("Invalid XZ stream padding");
        }
        firstByte = in.read();
      }
      if (firstByte == -1) {
        if (first) throw new EOFException("Empty XZ stream");
        return false;
      }
      h[0] = (byte) firstByte;
      if (readFully(in, h, 1, 11) != 11) throw new EOFException("Truncated XZ header");
      for (int i = 0; i < 6; i++) {
        if (h[i] != XZ_MAGIC[i]) throw new IOException("Not a valid XZ file");
      }
      if (h[6] != 0 || (h[7] & 0xF0) != 0) throw new IOException("Unsupported XZ stream flags");
      int checkType = h[7] & 0x0F;
      checkSize = checkType == 0 ? 0 : (4 << ((checkType - 1) / 3));
      return true;
    }

    @Override
    public int read() throws IOException {
      return read(one, 0, 1) == -1 ? -1 : (one[0] & 0xFF);
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (eof) return -1;
      if (len == 0) return 0;
      while (true) {
        if (blockStream != null) {
          int n = blockStream.read(b, off, len);
          if (n > 0) return n;
          finishBlock();
          blockStream = null;
        }
        int hdrSizeByte = in.read();
        if (hdrSizeByte == -1) throw new EOFException("Unexpected end of XZ stream");
        if (hdrSizeByte == 0x00) {
          // Index + Stream Footer
          skipIndexAndFooter();
          if (!readStreamHeader(false)) {
            eof = true;
            return -1;
          }
          continue;
        }
        startBlock(hdrSizeByte);
      }
    }

    private CountedInputStream currentRawBlock;

    private void startBlock(int hdrSizeByte) throws IOException {
      int totalHdrSize = (hdrSizeByte + 1) * 4;
      byte[] hdr = new byte[totalHdrSize];
      hdr[0] = (byte) hdrSizeByte;
      if (readFully(in, hdr, 1, totalHdrSize - 1) != totalHdrSize - 1)
        throw new EOFException("Truncated XZ block header");
      ByteArrayInputStream hb = new ByteArrayInputStream(hdr, 1, totalHdrSize - 5);
      int flags = hb.read();
      int numFilters = (flags & 0x03) + 1;
      if ((flags & 0x3C) != 0) throw new IOException("Unsupported XZ block flags");
      if ((flags & 0x40) != 0) readVli(hb); // Compressed size
      if ((flags & 0x80) != 0) readVli(hb); // Uncompressed size

      long[] filterIds = new long[numFilters];
      byte[][] filterProps = new byte[numFilters][];
      for (int i = 0; i < numFilters; i++) {
        filterIds[i] = readVli(hb);
        int propLen = (int) readVli(hb);
        if (propLen < 0 || propLen > 64) throw new IOException("Invalid XZ filter properties");
        filterProps[i] = new byte[propLen];
        if (propLen > 0 && readFully(hb, filterProps[i], 0, propLen) != propLen)
          throw new IOException("Truncated XZ filter properties");
      }

      currentRawBlock = new CountedInputStream(in);
      // Last filter must be LZMA2 (0x21)
      if (filterIds[numFilters - 1] != 0x21L || filterProps[numFilters - 1].length != 1)
        throw new IOException("Unsupported XZ coder (expected LZMA2)");
      InputStream chain =
          new Lzma2InputStream(
              currentRawBlock, decodeLzma2DictSize(filterProps[numFilters - 1][0] & 0xFF));
      for (int i = numFilters - 2; i >= 0; i--) {
        long fid = filterIds[i];
        byte[] fp = filterProps[i];
        if (fid == 0x03L) { // Delta
          int dist = fp.length == 1 ? ((fp[0] & 0xFF) + 1) : 1;
          chain = new DeltaFilterInputStream(chain, dist);
        } else if (fid == 0x04L) { // x86 BCJ
          int startOff = fp.length == 4 ? readLe32(fp, 0) : 0;
          chain = new BcjX86InputStream(chain, startOff);
        } else if (fid >= 0x05L && fid <= 0x0AL) {
          // ARM/ARM64/Thumb/PowerPC/IA64/SPARC BCJ: pass-through or ARM BCJ
          int startOff = fp.length == 4 ? readLe32(fp, 0) : 0;
          if (fid == 0x07L) chain = new BcjArmInputStream(chain, startOff);
          else if (fid == 0x0AL) chain = new BcjArm64InputStream(chain, startOff);
        } else {
          throw new IOException("Unsupported XZ filter: 0x" + Long.toHexString(fid));
        }
      }
      blockStream = chain;
    }

    private void finishBlock() throws IOException {
      long used = currentRawBlock.count;
      int pad = (int) ((4 - (used & 3)) & 3);
      for (int i = 0; i < pad; i++) {
        int b = in.read();
        if (b != 0) throw new IOException("Corrupt XZ block padding");
      }
      skipExact(in, checkSize);
    }

    private void skipIndexAndFooter() throws IOException {
      CountedInputStream idx = new CountedInputStream(in);
      long records = readVli(idx);
      for (long i = 0; i < records; i++) {
        readVli(idx);
        readVli(idx);
      }
      // +1 for the leading 0x00 index indicator byte already read
      long totalIdx = 1 + idx.count;
      int pad = (int) ((4 - (totalIdx & 3)) & 3);
      skipExact(in, pad + 4); // padding + Index CRC32
      byte[] footer = new byte[12];
      if (readFully(in, footer, 0, 12) != 12 || footer[10] != 'Y' || footer[11] != 'Z')
        throw new IOException("Invalid XZ stream footer");
    }

    @Override
    public void close() throws IOException {
      in.close();
    }
  }

  /** LZMA2 chunked decoder (used by both XZ and 7z). */
  static final class Lzma2InputStream extends InputStream {
    private final InputStream in;
    private final CyclicDict dict;
    private final RangeDecoder rc = new RangeDecoder();
    private LzmaCore decoder;
    private int uncompressedLeft = 0;
    private boolean isLzmaChunk = false;
    private boolean needProps = true;
    private boolean eof = false;
    private final byte[] one = new byte[1];

    Lzma2InputStream(InputStream in, int dictSize) {
      this.in = in;
      this.dict = new CyclicDict(Math.max(4096, dictSize));
    }

    @Override
    public int read() throws IOException {
      return read(one, 0, 1) == -1 ? -1 : (one[0] & 0xFF);
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (eof) return -1;
      if (len == 0) return 0;
      int total = 0;
      while (total < len) {
        if (uncompressedLeft == 0) {
          if (!nextChunk()) {
            eof = true;
            return total == 0 ? -1 : total;
          }
        }
        int step = Math.min(len - total, uncompressedLeft);
        if (!isLzmaChunk) {
          int n = dict.copyUncompressed(in, step);
          uncompressedLeft -= n;
          int flushed = dict.flush(b, off + total);
          total += flushed;
        } else {
          dict.setLimit(step);
          decoder.decode();
          int produced = dict.flush(b, off + total);
          uncompressedLeft -= produced;
          total += produced;
        }
      }
      return total;
    }

    private boolean nextChunk() throws IOException {
      int control = in.read();
      if (control == -1) throw new EOFException("Unexpected end of LZMA2 stream");
      if (control == 0x00) return false; // End marker
      if (control >= 0x80) {
        isLzmaChunk = true;
        uncompressedLeft = ((control & 0x1F) << 16) + readBe16(in) + 1;
        int compressedSize = readBe16(in) + 1;
        if (control >= 0xC0) {
          needProps = false;
          readProps();
        } else if (needProps) {
          throw new IOException("Missing LZMA2 properties");
        } else if (control >= 0xA0 && decoder != null) {
          decoder.reset();
        }
        if (control >= 0xE0) dict.reset();
        rc.prepareChunk(in, compressedSize);
      } else if (control == 0x01 || control == 0x02) {
        isLzmaChunk = false;
        uncompressedLeft = readBe16(in) + 1;
        if (control == 0x01) dict.reset();
      } else {
        throw new IOException("Invalid LZMA2 control byte: 0x" + Integer.toHexString(control));
      }
      return true;
    }

    private void readProps() throws IOException {
      int props = in.read();
      if (props < 0 || props >= 9 * 5 * 5) throw new IOException("Invalid LZMA2 properties");
      int lc = props % 9;
      props /= 9;
      int lp = props % 5;
      int pb = props / 5;
      if (lc + lp > 4) throw new IOException("Invalid LZMA2 lc+lp");
      decoder = new LzmaCore(dict, rc, lc, lp, pb);
    }
  }

  /** Classic LZMA1 stream decoder (used by 7z Method 03 01 01). */
  static final class Lzma1InputStream extends InputStream {
    private final CyclicDict dict;
    private final LzmaCore decoder;
    private long remaining;
    private boolean eof = false;
    private final byte[] one = new byte[1];

    Lzma1InputStream(InputStream in, byte propByte, int dictSize, long unpackSize)
        throws IOException {
      int props = propByte & 0xFF;
      if (props >= 9 * 5 * 5) throw new IOException("Invalid LZMA properties");
      int lc = props % 9;
      props /= 9;
      int lp = props % 5;
      int pb = props / 5;
      this.dict = new CyclicDict(Math.max(4096, Math.min(dictSize, 64 * 1024 * 1024)));
      RangeDecoder rc = new RangeDecoder();
      rc.prepareStream(in);
      this.decoder = new LzmaCore(dict, rc, lc, lp, pb);
      this.remaining = unpackSize;
    }

    @Override
    public int read() throws IOException {
      return read(one, 0, 1) == -1 ? -1 : (one[0] & 0xFF);
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (eof || (remaining == 0)) return -1;
      if (len == 0) return 0;
      int total = 0;
      while (total < len && (remaining < 0 || remaining > 0)) {
        int want =
            remaining < 0 ? (len - total) : (int) Math.min(len - total, remaining);
        dict.setLimit(want);
        boolean endMarker = decoder.decode();
        int produced = dict.flush(b, off + total);
        total += produced;
        if (remaining > 0) remaining -= produced;
        if (endMarker || (produced == 0 && endMarker)) {
          eof = true;
          break;
        }
      }
      return total == 0 ? -1 : total;
    }
  }

  private static final class CyclicDict {
    final byte[] buf;
    final int size;
    int start = 0, pos = 0, full = 0, limit = 0;
    int pendingLen = 0, pendingDist = 0;

    CyclicDict(int size) {
      this.size = size;
      this.buf = new byte[size];
    }

    void reset() {
      start = 0;
      pos = 0;
      full = 0;
      limit = 0;
      pendingLen = 0;
    }

    void setLimit(int maxMore) {
      limit = Math.min(size, pos + maxMore);
      if (pendingLen > 0) repeatPending();
    }

    boolean hasSpace() {
      return pos < limit;
    }

    int getByte(int dist) throws IOException {
      if (dist < 0 || dist >= full) throw new IOException("Corrupt LZMA dictionary distance");
      int idx = pos - dist - 1;
      if (idx < 0) idx += size;
      return buf[idx] & 0xFF;
    }

    void putByte(byte b) {
      buf[pos++] = b;
      if (full < pos) full = pos;
    }

    void repeat(int dist, int len) throws IOException {
      if (dist < 0 || dist >= full) throw new IOException("Corrupt LZMA match distance");
      int left = Math.min(limit - pos, len);
      pendingLen = len - left;
      pendingDist = dist;
      int back = pos - dist - 1;
      if (back < 0) back += size;
      while (left-- > 0) {
        buf[pos++] = buf[back++];
        if (back == size) back = 0;
        if (full < pos) full = pos;
      }
    }

    private void repeatPending() {
      int len = pendingLen;
      if (len > 0) {
        int left = Math.min(limit - pos, len);
        pendingLen = len - left;
        int back = pos - pendingDist - 1;
        if (back < 0) back += size;
        while (left-- > 0) {
          buf[pos++] = buf[back++];
          if (back == size) back = 0;
          if (full < pos) full = pos;
        }
      }
    }

    int copyUncompressed(InputStream in, int maxLen) throws IOException {
      int avail = Math.min(size - pos, maxLen);
      int n = readFully(in, buf, pos, avail);
      if (n <= 0) throw new EOFException("Unexpected EOF in LZMA2 uncompressed chunk");
      pos += n;
      if (full < pos) full = pos;
      return n;
    }

    int flush(byte[] out, int outOff) {
      int count = pos - start;
      if (pos == size) pos = 0;
      System.arraycopy(buf, start, out, outOff, count);
      start = pos;
      return count;
    }
  }

  private static final class RangeDecoder {
    private static final int TOP_MASK = 0xFF000000;
    private static final int BIT_MODEL_TOTAL = 2048;
    private static final int MOVE_BITS = 5;

    private byte[] chunkBuf = new byte[65536];
    private int chunkPos, chunkEnd;
    private InputStream streamIn;
    private int range = 0;
    private int code = 0;

    void prepareChunk(InputStream in, int len) throws IOException {
      streamIn = null;
      if (chunkBuf.length < len) chunkBuf = new byte[len];
      if (readFully(in, chunkBuf, 0, len) != len)
        throw new EOFException("Truncated LZMA2 compressed chunk");
      if (chunkBuf[0] != 0x00) throw new IOException("Corrupt LZMA2 range coder header");
      chunkPos = 1;
      chunkEnd = len;
      code =
          ((chunkBuf[1] & 0xFF) << 24)
              | ((chunkBuf[2] & 0xFF) << 16)
              | ((chunkBuf[3] & 0xFF) << 8)
              | (chunkBuf[4] & 0xFF);
      chunkPos = 5;
      range = 0xFFFFFFFF;
    }

    void prepareStream(InputStream in) throws IOException {
      streamIn = in;
      int first = in.read();
      if (first != 0x00) throw new IOException("Corrupt LZMA range coder header");
      code = 0;
      for (int i = 0; i < 4; i++) {
        int b = in.read();
        if (b < 0) throw new EOFException("Truncated LZMA header");
        code = (code << 8) | b;
      }
      range = 0xFFFFFFFF;
    }

    private int nextByte() throws IOException {
      if (streamIn != null) {
        int b = streamIn.read();
        return b < 0 ? 0 : b;
      }
      if (chunkPos >= chunkEnd) throw new IOException("LZMA2 chunk overrun");
      return chunkBuf[chunkPos++] & 0xFF;
    }

    void normalize() throws IOException {
      if ((range & TOP_MASK) == 0) {
        code = (code << 8) | nextByte();
        range <<= 8;
      }
    }

    int decodeBit(short[] probs, int index) throws IOException {
      normalize();
      int prob = probs[index];
      int bound = (range >>> 11) * prob;
      if ((code ^ 0x80000000) < (bound ^ 0x80000000)) {
        range = bound;
        probs[index] = (short) (prob + ((BIT_MODEL_TOTAL - prob) >>> MOVE_BITS));
        return 0;
      } else {
        range -= bound;
        code -= bound;
        probs[index] = (short) (prob - (prob >>> MOVE_BITS));
        return 1;
      }
    }

    int decodeBitTree(short[] probs) throws IOException {
      int symbol = 1;
      do {
        symbol = (symbol << 1) | decodeBit(probs, symbol);
      } while (symbol < probs.length);
      return symbol - probs.length;
    }

    int decodeReverseBitTree(short[] probs) throws IOException {
      int symbol = 1, i = 0, result = 0;
      do {
        int bit = decodeBit(probs, symbol);
        symbol = (symbol << 1) | bit;
        result |= bit << i++;
      } while (symbol < probs.length);
      return result;
    }

    int decodeDirectBits(int count) throws IOException {
      int result = 0;
      do {
        normalize();
        range >>>= 1;
        int t = (code - range) >>> 31;
        code -= range & (t - 1);
        result = (result << 1) | (1 - t);
      } while (--count != 0);
      return result;
    }

    static void initProbs(short[] probs) {
      Arrays.fill(probs, (short) 1024);
    }
  }

  private static final class LzmaCore {
    private final CyclicDict dict;
    private final RangeDecoder rc;
    private final int lc, literalPosMask, posMask;
    private int state = 0;
    private final int[] reps = new int[4];

    private final short[][] isMatch = new short[12][16];
    private final short[] isRep = new short[12];
    private final short[] isRep0 = new short[12];
    private final short[] isRep1 = new short[12];
    private final short[] isRep2 = new short[12];
    private final short[][] isRep0Long = new short[12][16];
    private final short[][] distSlots = new short[4][64];
    private final short[][] distSpecial = {
      new short[2], new short[2], new short[4], new short[4], new short[8],
      new short[8], new short[16], new short[16], new short[32], new short[32]
    };
    private final short[] distAlign = new short[16];
    private final short[][] literals;
    private final LenDecoder matchLen = new LenDecoder();
    private final LenDecoder repLen = new LenDecoder();

    LzmaCore(CyclicDict dict, RangeDecoder rc, int lc, int lp, int pb) {
      this.dict = dict;
      this.rc = rc;
      this.lc = lc;
      this.literalPosMask = (1 << lp) - 1;
      this.posMask = (1 << pb) - 1;
      this.literals = new short[1 << (lc + lp)][0x300];
      reset();
    }

    void reset() {
      state = 0;
      Arrays.fill(reps, 0);
      for (short[] a : isMatch) RangeDecoder.initProbs(a);
      RangeDecoder.initProbs(isRep);
      RangeDecoder.initProbs(isRep0);
      RangeDecoder.initProbs(isRep1);
      RangeDecoder.initProbs(isRep2);
      for (short[] a : isRep0Long) RangeDecoder.initProbs(a);
      for (short[] a : distSlots) RangeDecoder.initProbs(a);
      for (short[] a : distSpecial) RangeDecoder.initProbs(a);
      RangeDecoder.initProbs(distAlign);
      for (short[] a : literals) RangeDecoder.initProbs(a);
      matchLen.reset();
      repLen.reset();
    }

    /** Returns true if an LZMA1 end-of-stream marker (dist == 0xFFFFFFFF) was encountered. */
    boolean decode() throws IOException {
      while (dict.hasSpace()) {
        int posState = dict.pos & posMask;
        if (rc.decodeBit(isMatch[state], posState) == 0) {
          decodeLiteral();
        } else {
          int len;
          if (rc.decodeBit(isRep, state) == 0) {
            len = decodeMatch(posState);
            if (len < 0) {
              rc.normalize();
              return true; // LZMA1 EOS marker
            }
          } else {
            len = decodeRepMatch(posState);
          }
          dict.repeat(reps[0], len);
        }
      }
      rc.normalize();
      return false;
    }

    private void decodeLiteral() throws IOException {
      int prevByte = dict.full == 0 ? 0 : dict.getByte(0);
      int subIdx = (prevByte >>> (8 - lc)) + ((dict.pos & literalPosMask) << lc);
      short[] probs = literals[subIdx];
      int symbol = 1;
      if (state >= 7) {
        int matchByte = dict.getByte(reps[0]);
        do {
          int matchBit = (matchByte >>> 7) & 1;
          matchByte <<= 1;
          int bit = rc.decodeBit(probs, ((1 + matchBit) << 8) + symbol);
          symbol = (symbol << 1) | bit;
          if (matchBit != bit) break;
        } while (symbol < 0x100);
      }
      while (symbol < 0x100) {
        symbol = (symbol << 1) | rc.decodeBit(probs, symbol);
      }
      dict.putByte((byte) symbol);
      state = state <= 3 ? 0 : state <= 9 ? state - 3 : state - 6;
    }

    private int decodeMatch(int posState) throws IOException {
      state = state < 7 ? 7 : 10;
      reps[3] = reps[2];
      reps[2] = reps[1];
      reps[1] = reps[0];
      int len = matchLen.decode(rc, posState);
      int distSlot = rc.decodeBitTree(distSlots[len < 6 ? len - 2 : 3]);
      if (distSlot < 4) {
        reps[0] = distSlot;
      } else {
        int limit = (distSlot >>> 1) - 1;
        reps[0] = (2 | (distSlot & 1)) << limit;
        if (distSlot < 14) {
          reps[0] |= rc.decodeReverseBitTree(distSpecial[distSlot - 4]);
        } else {
          reps[0] |= rc.decodeDirectBits(limit - 4) << 4;
          reps[0] |= rc.decodeReverseBitTree(distAlign);
          if (reps[0] == -1) return -1; // EOS marker 0xFFFFFFFF
        }
      }
      return len;
    }

    private int decodeRepMatch(int posState) throws IOException {
      if (rc.decodeBit(isRep0, state) == 0) {
        if (rc.decodeBit(isRep0Long[state], posState) == 0) {
          state = state < 7 ? 9 : 11;
          return 1;
        }
      } else {
        int tmp;
        if (rc.decodeBit(isRep1, state) == 0) {
          tmp = reps[1];
        } else {
          if (rc.decodeBit(isRep2, state) == 0) {
            tmp = reps[2];
          } else {
            tmp = reps[3];
            reps[3] = reps[2];
          }
          reps[2] = reps[1];
        }
        reps[1] = reps[0];
        reps[0] = tmp;
      }
      state = state < 7 ? 8 : 11;
      return repLen.decode(rc, posState);
    }

    private static final class LenDecoder {
      final short[] choice = new short[2];
      final short[][] low = new short[16][8];
      final short[][] mid = new short[16][8];
      final short[] high = new short[256];

      void reset() {
        RangeDecoder.initProbs(choice);
        for (short[] a : low) RangeDecoder.initProbs(a);
        for (short[] a : mid) RangeDecoder.initProbs(a);
        RangeDecoder.initProbs(high);
      }

      int decode(RangeDecoder rc, int posState) throws IOException {
        if (rc.decodeBit(choice, 0) == 0) return 2 + rc.decodeBitTree(low[posState]);
        if (rc.decodeBit(choice, 1) == 0) return 10 + rc.decodeBitTree(mid[posState]);
        return 18 + rc.decodeBitTree(high);
      }
    }
  }

  /** XZ / 7z Delta byte filter. */
  static final class DeltaFilterInputStream extends InputStream {
    private final InputStream in;
    private final int distance;
    private final byte[] history = new byte[256];
    private int pos = 0;
    private final byte[] one = new byte[1];

    DeltaFilterInputStream(InputStream in, int distance) {
      this.in = in;
      this.distance = Math.max(1, Math.min(256, distance));
    }

    @Override
    public int read() throws IOException {
      return read(one, 0, 1) == -1 ? -1 : (one[0] & 0xFF);
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      int n = in.read(b, off, len);
      if (n <= 0) return n;
      for (int i = 0; i < n; i++) {
        byte val = (byte) (b[off + i] + history[(pos + distance) & 0xFF]);
        history[pos-- & 0xFF] = val;
        b[off + i] = val;
      }
      return n;
    }

    @Override
    public void close() throws IOException {
      in.close();
    }
  }

  /** XZ / 7z x86 BCJ (CALL/JMP E8/E9 relative address conversion) filter. */
  static final class BcjX86InputStream extends InputStream {
    private static final boolean[] MASK_TO_ALLOWED = {
      true, true, true, false, true, false, false, false
    };
    private static final int[] MASK_TO_BIT_NUM = {0, 1, 2, 2, 3, 3, 3, 3};
    private final InputStream in;
    private final byte[] buf = new byte[4096];
    private int readOff = 0, filteredEnd = 0, totalEnd = 0;
    private int pos, prevMask = 0;
    private boolean inputEof = false;
    private final byte[] one = new byte[1];

    BcjX86InputStream(InputStream in, int startOffset) {
      this.in = in;
      this.pos = startOffset + 5;
    }

    @Override
    public int read() throws IOException {
      return read(one, 0, 1) == -1 ? -1 : (one[0] & 0xFF);
    }

    @Override
    public int read(byte[] out, int off, int len) throws IOException {
      if (len == 0) return 0;
      while (readOff == filteredEnd) {
        if (inputEof && totalEnd == filteredEnd) return -1;
        refill();
      }
      int copy = Math.min(len, filteredEnd - readOff);
      System.arraycopy(buf, readOff, out, off, copy);
      readOff += copy;
      return copy;
    }

    private void refill() throws IOException {
      int rem = totalEnd - readOff;
      if (rem > 0 && readOff > 0) System.arraycopy(buf, readOff, buf, 0, rem);
      readOff = 0;
      totalEnd = rem;
      while (!inputEof && totalEnd < buf.length) {
        int n = in.read(buf, totalEnd, buf.length - totalEnd);
        if (n < 0) inputEof = true;
        else totalEnd += n;
      }
      filteredEnd = filterX86(buf, 0, totalEnd);
      if (inputEof) filteredEnd = totalEnd;
    }

    private int filterX86(byte[] b, int off, int len) {
      if (len <= 5) return 0;
      int end = off + len - 5;
      int prevPos = off - 1;
      int i;
      for (i = off; i <= end; i++) {
        if ((b[i] & 0xFE) != 0xE8) continue;
        prevPos = i - prevPos;
        if ((prevPos & ~3) != 0) {
          prevMask = 0;
        } else {
          prevMask = (prevMask << (prevPos - 1)) & 7;
          if (prevMask != 0) {
            byte check = b[i + 4 - MASK_TO_BIT_NUM[prevMask]];
            if (!MASK_TO_ALLOWED[prevMask] || test86MsByte(check)) {
              prevPos = i;
              prevMask = (prevMask << 1) | 1;
              continue;
            }
          }
        }
        prevPos = i;
        if (test86MsByte(b[i + 4])) {
          int src =
              (b[i + 1] & 0xFF)
                  | ((b[i + 2] & 0xFF) << 8)
                  | ((b[i + 3] & 0xFF) << 16)
                  | ((b[i + 4] & 0xFF) << 24);
          int dest;
          while (true) {
            dest = src - (pos + (i - off));
            if (prevMask == 0) break;
            int idx = MASK_TO_BIT_NUM[prevMask] * 8;
            if (!test86MsByte((byte) (dest >>> (24 - idx)))) break;
            src = dest ^ ((1 << (32 - idx)) - 1);
          }
          b[i + 1] = (byte) dest;
          b[i + 2] = (byte) (dest >>> 8);
          b[i + 3] = (byte) (dest >>> 16);
          b[i + 4] = (byte) (~(((dest >>> 24) & 1) - 1));
          i += 4;
        } else {
          prevMask = (prevMask << 1) | 1;
        }
      }
      prevPos = i - prevPos;
      prevMask = ((prevPos & ~3) != 0) ? 0 : prevMask << (prevPos - 1);
      int processed = i - off;
      pos += processed;
      return processed;
    }

    private static boolean test86MsByte(byte b) {
      int v = b & 0xFF;
      return v == 0x00 || v == 0xFF;
    }

    @Override
    public void close() throws IOException {
      in.close();
    }
  }

  private static final class BcjArmInputStream extends InputStream {
    private final InputStream in;
    private final byte[] buf = new byte[4096];
    private int readOff = 0, filteredEnd = 0, totalEnd = 0, pos;
    private boolean eof = false;
    private final byte[] one = new byte[1];

    BcjArmInputStream(InputStream in, int startOffset) {
      this.in = in;
      this.pos = startOffset + 8;
    }

    @Override
    public int read() throws IOException {
      return read(one, 0, 1) == -1 ? -1 : (one[0] & 0xFF);
    }

    @Override
    public int read(byte[] out, int off, int len) throws IOException {
      if (len == 0) return 0;
      while (readOff == filteredEnd) {
        if (eof && totalEnd == filteredEnd) return -1;
        int rem = totalEnd - readOff;
        if (rem > 0 && readOff > 0) System.arraycopy(buf, readOff, buf, 0, rem);
        readOff = 0;
        totalEnd = rem;
        while (!eof && totalEnd < buf.length) {
          int n = in.read(buf, totalEnd, buf.length - totalEnd);
          if (n < 0) eof = true;
          else totalEnd += n;
        }
        int aligned = totalEnd & ~3;
        for (int i = 0; i < aligned; i += 4) {
          if ((buf[i + 3] & 0xFF) == 0xEB) {
            int src =
                ((buf[i + 2] & 0xFF) << 16)
                    | ((buf[i + 1] & 0xFF) << 8)
                    | (buf[i] & 0xFF);
            src <<= 2;
            int dest = (src - (pos + i)) >>> 2;
            buf[i] = (byte) dest;
            buf[i + 1] = (byte) (dest >>> 8);
            buf[i + 2] = (byte) (dest >>> 16);
          }
        }
        pos += aligned;
        filteredEnd = eof ? totalEnd : aligned;
      }
      int copy = Math.min(len, filteredEnd - readOff);
      System.arraycopy(buf, readOff, out, off, copy);
      readOff += copy;
      return copy;
    }

    @Override
    public void close() throws IOException {
      in.close();
    }
  }

  private static final class BcjArm64InputStream extends InputStream {
    private final InputStream in;
    private final byte[] buf = new byte[4096];
    private int readOff = 0, filteredEnd = 0, totalEnd = 0, pos;
    private boolean eof = false;
    private final byte[] one = new byte[1];

    BcjArm64InputStream(InputStream in, int startOffset) {
      this.in = in;
      this.pos = startOffset;
    }

    @Override
    public int read() throws IOException {
      return read(one, 0, 1) == -1 ? -1 : (one[0] & 0xFF);
    }

    @Override
    public int read(byte[] out, int off, int len) throws IOException {
      if (len == 0) return 0;
      while (readOff == filteredEnd) {
        if (eof && totalEnd == filteredEnd) return -1;
        int rem = totalEnd - readOff;
        if (rem > 0 && readOff > 0) System.arraycopy(buf, readOff, buf, 0, rem);
        readOff = 0;
        totalEnd = rem;
        while (!eof && totalEnd < buf.length) {
          int n = in.read(buf, totalEnd, buf.length - totalEnd);
          if (n < 0) eof = true;
          else totalEnd += n;
        }
        int aligned = totalEnd & ~3;
        for (int i = 0; i < aligned; i += 4) {
          int pc = pos + i;
          int instr = readLe32(buf, i);
          if ((instr >>> 26) == 0x25) { // BL
            int src = instr;
            instr = 0x94000000 | ((src - (pc >>> 2)) & 0x03FFFFFF);
            buf[i] = (byte) instr;
            buf[i + 1] = (byte) (instr >>> 8);
            buf[i + 2] = (byte) (instr >>> 16);
            buf[i + 3] = (byte) (instr >>> 24);
          } else if ((instr & 0x9F000000) == 0x90000000) { // ADRP
            int src = ((instr >>> 29) & 3) | ((instr >>> 3) & 0x001FFFFC);
            if (((src + 0x00020000) & 0x001C0000) == 0) {
              int dest = src - (pc >>> 12);
              instr &= 0x9000001F;
              instr |= (dest & 3) << 29;
              instr |= (dest & 0x0003FFFC) << 3;
              instr |= (0 - (dest & 0x00020000)) & 0x00E00000;
              buf[i] = (byte) instr;
              buf[i + 1] = (byte) (instr >>> 8);
              buf[i + 2] = (byte) (instr >>> 16);
              buf[i + 3] = (byte) (instr >>> 24);
            }
          }
        }
        pos += aligned;
        filteredEnd = eof ? totalEnd : aligned;
      }
      int copy = Math.min(len, filteredEnd - readOff);
      System.arraycopy(buf, readOff, out, off, copy);
      readOff += copy;
      return copy;
    }

    @Override
    public void close() throws IOException {
      in.close();
    }
  }

  private static final class CountedInputStream extends InputStream {
    final InputStream in;
    long count = 0;

    CountedInputStream(InputStream in) {
      this.in = in;
    }

    @Override
    public int read() throws IOException {
      int b = in.read();
      if (b >= 0) count++;
      return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      int n = in.read(b, off, len);
      if (n > 0) count += n;
      return n;
    }
  }

  private static long readVli(InputStream in) throws IOException {
    long num = 0;
    for (int i = 0; i < 9; i++) {
      int b = in.read();
      if (b < 0) throw new EOFException("Truncated XZ VLI");
      num |= (long) (b & 0x7F) << (i * 7);
      if ((b & 0x80) == 0) return num;
    }
    throw new IOException("Corrupt XZ VLI");
  }

  private static void writeVli(OutputStream out, long num) throws IOException {
    while (num >= 0x80L) {
      out.write((int) ((num & 0x7F) | 0x80));
      num >>>= 7;
    }
    out.write((int) num);
  }

  private static int readBe16(InputStream in) throws IOException {
    int hi = in.read(), lo = in.read();
    if ((hi | lo) < 0) throw new EOFException("Truncated LZMA2 length");
    return (hi << 8) | lo;
  }

  private static int readLe32(byte[] b, int off) {
    return (b[off] & 0xFF)
        | ((b[off + 1] & 0xFF) << 8)
        | ((b[off + 2] & 0xFF) << 16)
        | ((b[off + 3] & 0xFF) << 24);
  }

  private static void writeLe32(OutputStream out, int v) throws IOException {
    out.write(v & 0xFF);
    out.write((v >>> 8) & 0xFF);
    out.write((v >>> 16) & 0xFF);
    out.write((v >>> 24) & 0xFF);
  }

  private static void writeLe64(OutputStream out, long v) throws IOException {
    for (int i = 0; i < 8; i++) out.write((int) ((v >>> (i * 8)) & 0xFF));
  }

  private static int crc32(byte[] b, int off, int len) {
    CRC32 c = new CRC32();
    c.update(b, off, len);
    return (int) c.getValue();
  }

  static int readFully(InputStream in, byte[] buf, int off, int len) throws IOException {
    int total = 0;
    while (total < len) {
      int n = in.read(buf, off + total, len - total);
      if (n < 0) break;
      total += n;
    }
    return total;
  }

  private static void skipExact(InputStream in, int len) throws IOException {
    byte[] tmp = new byte[Math.min(256, Math.max(1, len))];
    int left = len;
    while (left > 0) {
      int n = in.read(tmp, 0, Math.min(tmp.length, left));
      if (n < 0) throw new EOFException("Truncated XZ block tail");
      left -= n;
    }
  }
}
