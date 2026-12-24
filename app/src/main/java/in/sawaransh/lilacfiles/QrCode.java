package in.sawaransh.lilacfiles;

import android.graphics.Bitmap;
import android.graphics.Color;
import java.nio.charset.StandardCharsets;

/**
 * Pure-Java QR code encoder (Byte mode, error correction level M, versions 1-10).
 * Zero external dependencies so Lilac stays tiny and F-Droid clean.
 */
final class QrCode {
  private static final int[] EXP = new int[512];
  private static final int[] LOG = new int[256];

  // Level M tables for versions 1..10 (index = version).
  private static final int[] TOTAL_CODEWORDS = {0, 26, 44, 70, 100, 134, 172, 196, 242, 292, 346};
  private static final int[] EC_PER_BLOCK = {0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26};
  private static final int[] BLOCKS_G1 = {0, 1, 1, 1, 2, 2, 4, 4, 2, 3, 4};
  private static final int[] DATA_G1 = {0, 16, 28, 44, 32, 43, 27, 31, 38, 36, 43};
  private static final int[] BLOCKS_G2 = {0, 0, 0, 0, 0, 0, 0, 0, 2, 2, 1};
  private static final int[] DATA_G2 = {0, 0, 0, 0, 0, 0, 0, 0, 39, 37, 44};
  private static final int[][] ALIGN = {
    {},
    {},
    {6, 18},
    {6, 22},
    {6, 26},
    {6, 30},
    {6, 34},
    {6, 22, 38},
    {6, 24, 42},
    {6, 26, 46},
    {6, 28, 50}
  };
  private static final int[] FORMAT_M = {
    0x5412, 0x5125, 0x5E7C, 0x5B4B, 0x45F9, 0x40CE, 0x4F97, 0x4AA0
  };
  private static final int[] VERSION_INFO = {
    0, 0, 0, 0, 0, 0, 0, 0x07C94, 0x085BC, 0x09A99, 0x0A4D3
  };

  static {
    int x = 1;
    for (int i = 0; i < 255; i++) {
      EXP[i] = x;
      LOG[x] = i;
      x <<= 1;
      if ((x & 0x100) != 0) x ^= 0x11D;
    }
    for (int i = 255; i < 512; i++) EXP[i] = EXP[i - 255];
  }

  final int size;
  final boolean[][] modules;

  private QrCode(int size, boolean[][] modules) {
    this.size = size;
    this.modules = modules;
  }

  static QrCode encode(String text) {
    byte[] raw = text.getBytes(StandardCharsets.UTF_8);
    int version = chooseVersion(raw.length);
    int dim = 17 + 4 * version;

    int dataCap = BLOCKS_G1[version] * DATA_G1[version] + BLOCKS_G2[version] * DATA_G2[version];
    byte[] bits = buildDataCodewords(raw, version, dataCap);
    byte[] interleaved = interleaveWithEc(bits, version);

    boolean[][] mat = new boolean[dim][dim];
    boolean[][] func = new boolean[dim][dim];

    drawFinder(mat, func, 0, 0);
    drawFinder(mat, func, dim - 7, 0);
    drawFinder(mat, func, 0, dim - 7);
    drawTiming(mat, func, dim);
    drawAlignments(mat, func, version);
    reserveFormatAndDark(mat, func, dim);
    if (version >= 7) drawVersion(mat, func, dim, version);

    placeData(mat, func, dim, interleaved);

    int bestMask = 0;
    int bestPenalty = Integer.MAX_VALUE;
    boolean[][] best = null;
    for (int mask = 0; mask < 8; mask++) {
      boolean[][] candidate = copy(mat);
      applyMask(candidate, func, dim, mask);
      drawFormat(candidate, dim, mask);
      int p = penalty(candidate, dim);
      if (p < bestPenalty) {
        bestPenalty = p;
        bestMask = mask;
        best = candidate;
      }
    }
    return new QrCode(dim, best);
  }

  Bitmap toBitmap(int pixelSize, int darkColor, int lightColor) {
    int quiet = 3;
    int total = size + quiet * 2;
    int scale = Math.max(1, pixelSize / total);
    int out = total * scale;
    Bitmap bmp = Bitmap.createBitmap(out, out, Bitmap.Config.ARGB_8888);
    int[] row = new int[out];
    for (int y = 0; y < out; y++) {
      int my = y / scale - quiet;
      for (int x = 0; x < out; x++) {
        int mx = x / scale - quiet;
        boolean dark = my >= 0 && my < size && mx >= 0 && mx < size && modules[my][mx];
        row[x] = dark ? darkColor : lightColor;
      }
      bmp.setPixels(row, 0, out, 0, y, out, 1);
    }
    return bmp;
  }

  Bitmap toBitmap(int pixelSize) {
    return toBitmap(pixelSize, Color.BLACK, Color.WHITE);
  }

  private static int chooseVersion(int len) {
    for (int v = 1; v <= 10; v++) {
      int dataCap = BLOCKS_G1[v] * DATA_G1[v] + BLOCKS_G2[v] * DATA_G2[v];
      int headerBits = 4 + (v <= 9 ? 8 : 16);
      int capacityBytes = (dataCap * 8 - headerBits) / 8;
      if (len <= capacityBytes) return v;
    }
    throw new IllegalArgumentException("Text too long for QR version 10 (max ~213 bytes)");
  }

  private static byte[] buildDataCodewords(byte[] raw, int version, int dataCap) {
    int totalBits = dataCap * 8;
    int[] bitBuf = new int[(totalBits + 7) / 8];
    int pos = 0;
    pos = writeBits(bitBuf, pos, 0b0100, 4); // Byte mode
    pos = writeBits(bitBuf, pos, raw.length, version <= 9 ? 8 : 16);
    for (byte b : raw) pos = writeBits(bitBuf, pos, b & 0xFF, 8);
    int term = Math.min(4, totalBits - pos);
    pos = writeBits(bitBuf, pos, 0, term);
    if (pos % 8 != 0) pos = writeBits(bitBuf, pos, 0, 8 - (pos % 8));
    int bytePos = pos / 8;
    int pad = 0xEC;
    while (bytePos < dataCap) {
      bitBuf[bytePos++] = pad;
      pad = pad == 0xEC ? 0x11 : 0xEC;
    }
    byte[] out = new byte[dataCap];
    for (int i = 0; i < dataCap; i++) out[i] = (byte) bitBuf[i];
    return out;
  }

  private static int writeBits(int[] buf, int pos, int value, int count) {
    for (int i = count - 1; i >= 0; i--) {
      int bit = (value >>> i) & 1;
      buf[pos >>> 3] |= bit << (7 - (pos & 7));
      pos++;
    }
    return pos;
  }

  private static byte[] interleaveWithEc(byte[] data, int version) {
    int g1 = BLOCKS_G1[version], d1 = DATA_G1[version];
    int g2 = BLOCKS_G2[version], d2 = DATA_G2[version];
    int ecLen = EC_PER_BLOCK[version];
    int blocks = g1 + g2;
    byte[][] dataBlocks = new byte[blocks][];
    byte[][] ecBlocks = new byte[blocks][];
    int offset = 0;
    for (int i = 0; i < blocks; i++) {
      int len = i < g1 ? d1 : d2;
      byte[] block = new byte[len];
      System.arraycopy(data, offset, block, 0, len);
      offset += len;
      dataBlocks[i] = block;
      ecBlocks[i] = rsEncode(block, ecLen);
    }
    byte[] out = new byte[TOTAL_CODEWORDS[version]];
    int k = 0;
    int maxData = Math.max(d1, d2);
    for (int c = 0; c < maxData; c++) {
      for (int i = 0; i < blocks; i++) {
        if (c < dataBlocks[i].length) out[k++] = dataBlocks[i][c];
      }
    }
    for (int c = 0; c < ecLen; c++) {
      for (int i = 0; i < blocks; i++) out[k++] = ecBlocks[i][c];
    }
    return out;
  }

  private static int gfMul(int a, int b) {
    return (a == 0 || b == 0) ? 0 : EXP[LOG[a] + LOG[b]];
  }

  private static byte[] rsEncode(byte[] data, int degree) {
    int[] gen = new int[degree + 1];
    gen[0] = 1;
    for (int i = 0; i < degree; i++) {
      int factor = EXP[i];
      for (int j = i; j >= 0; j--) {
        gen[j + 1] ^= gen[j];
        gen[j] = gfMul(gen[j], factor);
      }
    }
    int[] rem = new int[degree];
    for (byte b : data) {
      int factor = (b & 0xFF) ^ rem[0];
      System.arraycopy(rem, 1, rem, 0, degree - 1);
      rem[degree - 1] = 0;
      for (int j = 0; j < degree; j++) rem[j] ^= gfMul(gen[degree - 1 - j], factor);
    }
    byte[] ec = new byte[degree];
    for (int i = 0; i < degree; i++) ec[i] = (byte) rem[i];
    return ec;
  }

  private static void drawFinder(boolean[][] m, boolean[][] f, int x, int y) {
    for (int dy = -1; dy <= 7; dy++) {
      for (int dx = -1; dx <= 7; dx++) {
        int px = x + dx, py = y + dy;
        if (px < 0 || py < 0 || px >= m.length || py >= m.length) continue;
        f[py][px] = true;
        int dist = Math.max(Math.abs(dx - 3), Math.abs(dy - 3));
        m[py][px] = dx >= 0 && dx <= 6 && dy >= 0 && dy <= 6 && dist != 2;
      }
    }
  }

  private static void drawTiming(boolean[][] m, boolean[][] f, int dim) {
    for (int i = 8; i < dim - 8; i++) {
      boolean dark = (i & 1) == 0;
      m[6][i] = dark;
      f[6][i] = true;
      m[i][6] = dark;
      f[i][6] = true;
    }
  }

  private static void drawAlignments(boolean[][] m, boolean[][] f, int version) {
    int[] coords = ALIGN[version];
    int last = coords.length - 1;
    for (int i = 0; i < coords.length; i++) {
      for (int j = 0; j < coords.length; j++) {
        if ((i == 0 && j == 0) || (i == 0 && j == last) || (i == last && j == 0)) continue;
        int cx = coords[j], cy = coords[i];
        for (int dy = -2; dy <= 2; dy++) {
          for (int dx = -2; dx <= 2; dx++) {
            int dist = Math.max(Math.abs(dx), Math.abs(dy));
            m[cy + dy][cx + dx] = dist != 1;
            f[cy + dy][cx + dx] = true;
          }
        }
      }
    }
  }

  private static void reserveFormatAndDark(boolean[][] m, boolean[][] f, int dim) {
    for (int i = 0; i <= 8; i++) {
      if (i < dim) {
        f[8][i] = true;
        f[i][8] = true;
      }
    }
    for (int i = dim - 8; i < dim; i++) f[8][i] = true;
    for (int i = dim - 7; i < dim; i++) f[i][8] = true;
    m[dim - 8][8] = true;
    f[dim - 8][8] = true;
  }

  private static void drawVersion(boolean[][] m, boolean[][] f, int dim, int version) {
    int info = VERSION_INFO[version];
    for (int i = 0; i < 18; i++) {
      boolean bit = ((info >>> i) & 1) != 0;
      int a = dim - 11 + (i % 3);
      int b = i / 3;
      m[a][b] = bit;
      f[a][b] = true;
      m[b][a] = bit;
      f[b][a] = true;
    }
  }

  private static void placeData(boolean[][] m, boolean[][] f, int dim, byte[] data) {
    int bitIndex = 0;
    int totalBits = data.length * 8;
    for (int right = dim - 1; right >= 1; right -= 2) {
      if (right == 6) right = 5;
      for (int vert = 0; vert < dim; vert++) {
        for (int j = 0; j < 2; j++) {
          int x = right - j;
          boolean upward = ((right + 1) & 2) == 0;
          int y = upward ? dim - 1 - vert : vert;
          if (!f[y][x] && bitIndex < totalBits) {
            m[y][x] = ((data[bitIndex >>> 3] >>> (7 - (bitIndex & 7))) & 1) != 0;
            bitIndex++;
          }
        }
      }
    }
  }

  private static void applyMask(boolean[][] m, boolean[][] f, int dim, int mask) {
    for (int y = 0; y < dim; y++) {
      for (int x = 0; x < dim; x++) {
        if (f[y][x]) continue;
        boolean flip;
        switch (mask) {
          case 0:
            flip = (x + y) % 2 == 0;
            break;
          case 1:
            flip = y % 2 == 0;
            break;
          case 2:
            flip = x % 3 == 0;
            break;
          case 3:
            flip = (x + y) % 3 == 0;
            break;
          case 4:
            flip = (y / 2 + x / 3) % 2 == 0;
            break;
          case 5:
            flip = (x * y) % 2 + (x * y) % 3 == 0;
            break;
          case 6:
            flip = ((x * y) % 2 + (x * y) % 3) % 2 == 0;
            break;
          default:
            flip = ((x + y) % 2 + (x * y) % 3) % 2 == 0;
            break;
        }
        if (flip) m[y][x] = !m[y][x];
      }
    }
  }

  private static void drawFormat(boolean[][] m, int dim, int mask) {
    int data = FORMAT_M[mask];
    for (int i = 0; i <= 5; i++) m[8][i] = ((data >>> i) & 1) != 0;
    m[8][7] = ((data >>> 6) & 1) != 0;
    m[8][8] = ((data >>> 7) & 1) != 0;
    m[7][8] = ((data >>> 8) & 1) != 0;
    for (int i = 9; i < 15; i++) m[14 - i][8] = ((data >>> i) & 1) != 0;
    for (int i = 0; i < 8; i++) m[dim - 1 - i][8] = ((data >>> i) & 1) != 0;
    for (int i = 8; i < 15; i++) m[8][dim - 15 + i] = ((data >>> i) & 1) != 0;
  }

  private static boolean[][] copy(boolean[][] src) {
    boolean[][] out = new boolean[src.length][];
    for (int i = 0; i < src.length; i++) out[i] = src[i].clone();
    return out;
  }

  private static int penalty(boolean[][] m, int dim) {
    int score = 0;
    // Rule 1: horizontal/vertical runs of >= 5.
    for (int y = 0; y < dim; y++) {
      int run = 1;
      for (int x = 1; x < dim; x++) {
        if (m[y][x] == m[y][x - 1]) {
          run++;
          if (run == 5) score += 3;
          else if (run > 5) score++;
        } else run = 1;
      }
    }
    for (int x = 0; x < dim; x++) {
      int run = 1;
      for (int y = 1; y < dim; y++) {
        if (m[y][x] == m[y - 1][x]) {
          run++;
          if (run == 5) score += 3;
          else if (run > 5) score++;
        } else run = 1;
      }
    }
    // Rule 2: 2x2 blocks.
    for (int y = 0; y < dim - 1; y++) {
      for (int x = 0; x < dim - 1; x++) {
        boolean c = m[y][x];
        if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) score += 3;
      }
    }
    // Rule 4: dark ratio balance.
    int dark = 0;
    for (boolean[] row : m) for (boolean c : row) if (c) dark++;
    int total = dim * dim;
    int pct = Math.abs(dark * 100 / total - 50);
    score += (pct / 5) * 10;
    return score;
  }
}
