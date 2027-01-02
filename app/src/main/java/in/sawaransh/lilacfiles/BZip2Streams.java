package in.sawaransh.lilacfiles;

import java.io.*;

/**
 * Pure-Java BZip2 (.bz2, .tar.bz2, .tbz2, .tbz) streaming decompressor.
 * Zero external dependencies. Supports concatenated BZip2 streams.
 */
final class BZip2Streams {
  static boolean isBZip2(File f) {
    String n = f.getName().toLowerCase(java.util.Locale.ROOT);
    if (n.endsWith(".bz2") || n.endsWith(".tbz2") || n.endsWith(".tbz")) return true;
    try (InputStream in = new FileInputStream(f)) {
      return in.read() == 'B' && in.read() == 'Z' && in.read() == 'h';
    } catch (IOException e) {
      return false;
    }
  }

  static InputStream open(InputStream raw) throws IOException {
    return new BZip2InputStream(raw);
  }

  static final class BZip2InputStream extends InputStream {
    private static final int MAX_ALPHA_SIZE = 258;
    private static final int MAX_CODE_LEN = 23;
    private static final int RUNA = 0;
    private static final int RUNB = 1;
    private static final int N_GROUPS = 6;
    private static final int G_SIZE = 50;
    private static final int MAX_SELECTORS = 2 + (900000 / G_SIZE);

    private static final int[] RAND_NUMS = {
      619, 720, 127, 481, 931, 816, 813, 233, 566, 247, 985, 724, 205, 454, 863, 491,
      741, 242, 949, 214, 733, 859, 335, 708, 621, 574, 73, 654, 730, 472, 419, 436,
      278, 496, 867, 210, 399, 680, 480, 51, 878, 465, 811, 169, 869, 675, 611, 697,
      867, 561, 862, 687, 507, 283, 482, 129, 807, 591, 733, 623, 150, 238, 59, 379,
      684, 877, 625, 169, 643, 105, 170, 607, 520, 932, 727, 476, 693, 425, 174, 647,
      73, 122, 335, 530, 442, 853, 695, 249, 445, 515, 909, 545, 703, 919, 874, 474,
      882, 500, 594, 612, 641, 801, 220, 162, 819, 984, 589, 513, 495, 799, 161, 604,
      958, 533, 221, 400, 386, 867, 600, 782, 382, 596, 414, 171, 516, 375, 682, 485,
      911, 276, 98, 553, 163, 354, 666, 933, 424, 341, 533, 870, 227, 730, 475, 186,
      263, 647, 537, 686, 600, 224, 469, 68, 770, 919, 190, 373, 294, 822, 808, 206,
      184, 943, 795, 384, 383, 461, 404, 758, 839, 887, 715, 67, 618, 276, 204, 918,
      873, 777, 604, 560, 951, 160, 578, 722, 79, 804, 96, 409, 713, 940, 652, 934,
      970, 447, 318, 353, 859, 672, 112, 785, 645, 863, 803, 350, 139, 93, 354, 99,
      820, 908, 609, 772, 154, 274, 580, 184, 79, 626, 630, 742, 653, 282, 762, 623,
      680, 81, 927, 626, 789, 125, 411, 521, 938, 300, 821, 78, 343, 175, 128, 250,
      170, 774, 972, 275, 999, 639, 495, 78, 352, 126, 857, 956, 358, 619, 580, 124,
      737, 594, 701, 612, 669, 112, 134, 694, 363, 992, 809, 743, 168, 974, 944, 375,
      748, 52, 600, 747, 642, 182, 862, 81, 344, 805, 988, 739, 511, 655, 814, 334,
      249, 515, 897, 955, 664, 981, 649, 113, 974, 459, 893, 228, 433, 837, 553, 268,
      926, 240, 102, 654, 459, 51, 686, 754, 806, 760, 493, 403, 415, 394, 687, 700,
      946, 670, 656, 610, 738, 392, 760, 799, 887, 653, 978, 321, 576, 617, 626, 502,
      894, 679, 243, 440, 680, 879, 194, 572, 640, 724, 926, 56, 204, 700, 707, 151,
      457, 449, 797, 195, 791, 558, 945, 679, 297, 59, 87, 824, 713, 663, 412, 693,
      342, 606, 134, 108, 571, 364, 631, 212, 174, 643, 304, 329, 343, 97, 430, 751,
      497, 314, 983, 374, 822, 928, 140, 206, 73, 263, 980, 736, 876, 478, 430, 305,
      170, 514, 364, 692, 829, 82, 855, 953, 676, 246, 369, 970, 294, 750, 807, 827,
      150, 790, 288, 923, 804, 378, 215, 828, 592, 281, 565, 555, 710, 82, 896, 831,
      547, 261, 524, 462, 293, 465, 502, 56, 661, 821, 976, 991, 658, 869, 905, 758,
      745, 193, 768, 550, 608, 933, 378, 286, 215, 979, 792, 961, 61, 688, 793, 644,
      986, 403, 106, 366, 905, 644, 372, 567, 466, 434, 645, 210, 389, 550, 919, 135,
      780, 773, 635, 389, 707, 100, 626, 958, 165, 504, 920, 176, 193, 713, 857, 265,
      203, 50, 668, 108, 645, 990, 626, 197, 510, 357, 358, 850, 858, 364, 936, 638
    };

    private final InputStream in;
    private int bsBuff, bsLive;
    private int blockSize100k;
    private boolean blockRandomised;
    private int origPtr;

    private final boolean[] inUse = new boolean[256];
    private final byte[] seqToUnseq = new byte[256];
    private final byte[] selector = new byte[MAX_SELECTORS];
    private final byte[] selectorMtf = new byte[MAX_SELECTORS];
    private final int[] unzftab = new int[256];
    private final int[][] limit = new int[N_GROUPS][MAX_ALPHA_SIZE];
    private final int[][] base = new int[N_GROUPS][MAX_ALPHA_SIZE];
    private final int[][] perm = new int[N_GROUPS][MAX_ALPHA_SIZE];
    private final int[] minLens = new int[N_GROUPS];

    private int[] tt;
    private byte[] ll8;
    private int lastShadow;

    // RLE1 state
    private boolean eof = false;
    private int suCount, suCh2, suChPrev, suI2, suJ2, suRNToGo, suRTPos, suTPos;
    private char suZ;
    private int rlePhase = 0; // 0 = need block, 1 = normal, 2 = repeat
    private final byte[] one = new byte[1];

    BZip2InputStream(InputStream raw) throws IOException {
      this.in = new BufferedInputStream(raw);
      if (!initStream(true)) throw new IOException("Empty BZip2 stream");
      initBlock();
    }

    private boolean initStream(boolean first) throws IOException {
      int m0 = in.read();
      if (m0 == -1) {
        if (first) throw new EOFException("Empty BZip2 file");
        return false;
      }
      int m1 = in.read(), m2 = in.read(), lvl = in.read();
      if (m0 != 'B' || m1 != 'Z' || m2 != 'h' || lvl < '1' || lvl > '9') {
        if (first) throw new IOException("Not a valid BZip2 file");
        return false;
      }
      blockSize100k = lvl - '0';
      int maxN = 100000 * blockSize100k;
      if (ll8 == null || ll8.length < maxN) {
        ll8 = new byte[maxN];
        tt = new int[maxN];
      }
      bsBuff = 0;
      bsLive = 0;
      return true;
    }

    private int bsR(int n) throws IOException {
      while (bsLive < n) {
        int ch = in.read();
        if (ch < 0) throw new EOFException("Unexpected EOF in BZip2 stream");
        bsBuff = (bsBuff << 8) | ch;
        bsLive += 8;
      }
      bsLive -= n;
      return (bsBuff >>> bsLive) & ((1 << n) - 1);
    }

    private boolean bsGetBit() throws IOException {
      return bsR(1) != 0;
    }

    private void initBlock() throws IOException {
      while (true) {
        long magic = ((long) bsR(24) << 24) | bsR(24);
        if (magic == 0x177245385090L) {
          // End of stream magic (sqrt(pi)), skip 32-bit combined CRC and check concatenated stream
          bsR(16);
          bsR(16);
          if (!initStream(false)) {
            eof = true;
            rlePhase = 0;
            return;
          }
          continue;
        }
        if (magic != 0x314159265359L) {
          throw new IOException("Corrupt BZip2 block header");
        }
        bsR(16);
        bsR(16); // block CRC
        blockRandomised = bsGetBit();
        origPtr = bsR(24);
        recvDecodingTables();
        getAndMoveToFrontDecode();
        setupBlock();
        return;
      }
    }

    private void recvDecodingTables() throws IOException {
      int inUse16 = 0;
      for (int i = 0; i < 16; i++) if (bsGetBit()) inUse16 |= 1 << i;
      for (int i = 0; i < 256; i++) inUse[i] = false;
      for (int i = 0; i < 16; i++) {
        if ((inUse16 & (1 << i)) != 0) {
          int i16 = i * 16;
          for (int j = 0; j < 16; j++) if (bsGetBit()) inUse[i16 + j] = true;
        }
      }
      int nInUse = 0;
      for (int i = 0; i < 256; i++) {
        if (inUse[i]) seqToUnseq[nInUse++] = (byte) i;
      }
      int alphaSize = nInUse + 2;
      int nGroups = bsR(3);
      int nSelectors = bsR(15);
      if (nGroups < 2 || nGroups > 6 || nSelectors < 1)
        throw new IOException("Corrupt BZip2 Huffman tables");
      for (int i = 0; i < nSelectors; i++) {
        int j = 0;
        while (bsGetBit()) j++;
        if (i < MAX_SELECTORS) selectorMtf[i] = (byte) j;
      }
      int selCount = Math.min(nSelectors, MAX_SELECTORS);
      byte[] pos = new byte[N_GROUPS];
      for (byte v = 0; v < nGroups; v++) pos[v] = v;
      for (int i = 0; i < selCount; i++) {
        int v = selectorMtf[i] & 0xFF;
        if (v >= nGroups) throw new IOException("Corrupt BZip2 selector");
        byte tmp = pos[v];
        while (v > 0) {
          pos[v] = pos[v - 1];
          v--;
        }
        pos[0] = tmp;
        selector[i] = tmp;
      }
      char[][] len = new char[N_GROUPS][MAX_ALPHA_SIZE];
      for (int t = 0; t < nGroups; t++) {
        int curr = bsR(5);
        for (int i = 0; i < alphaSize; i++) {
          while (bsGetBit()) curr += bsGetBit() ? -1 : 1;
          if (curr < 1 || curr > 20) throw new IOException("Corrupt BZip2 code length");
          len[t][i] = (char) curr;
        }
      }
      for (int t = 0; t < nGroups; t++) {
        int minLen = 32, maxLen = 0;
        for (int i = 0; i < alphaSize; i++) {
          if (len[t][i] > maxLen) maxLen = len[t][i];
          if (len[t][i] < minLen) minLen = len[t][i];
        }
        hbCreateDecodeTables(limit[t], base[t], perm[t], len[t], minLen, maxLen, alphaSize);
        minLens[t] = minLen;
      }
    }

    private static void hbCreateDecodeTables(
        int[] limit, int[] base, int[] perm, char[] length, int minLen, int maxLen, int alphaSize) {
      for (int i = minLen, pp = 0; i <= maxLen; i++) {
        for (int j = 0; j < alphaSize; j++) {
          if (length[j] == i) perm[pp++] = j;
        }
      }
      for (int i = 0; i < MAX_CODE_LEN; i++) {
        base[i] = 0;
        limit[i] = 0;
      }
      for (int i = 0; i < alphaSize; i++) base[length[i] + 1]++;
      for (int i = 1; i < MAX_CODE_LEN; i++) base[i] += base[i - 1];
      int vec = 0;
      for (int i = minLen; i <= maxLen; i++) {
        vec += base[i + 1] - base[i];
        limit[i] = vec - 1;
        vec <<= 1;
      }
      for (int i = minLen + 1; i <= maxLen; i++) {
        base[i] = ((limit[i - 1] + 1) << 1) - base[i];
      }
    }

    private void getAndMoveToFrontDecode() throws IOException {
      int limitLast = 100000 * blockSize100k;
      int nInUse = 0;
      for (int i = 0; i < 256; i++) {
        unzftab[i] = 0;
        if (inUse[i]) nInUse++;
      }
      int eob = nInUse + 1;
      byte[] yy = new byte[256];
      for (int i = 0; i < nInUse; i++) yy[i] = (byte) i;

      int groupNo = 0;
      int groupPos = G_SIZE - 1;
      int zt = selector[0] & 0xFF;
      int zn = minLens[zt];
      int zvec = bsR(zn);
      while (zvec > limit[zt][zn]) {
        zn++;
        zvec = (zvec << 1) | bsR(1);
      }
      int nextSym = perm[zt][zvec - base[zt][zn]];

      int last = -1;
      while (nextSym != eob) {
        if (nextSym == RUNA || nextSym == RUNB) {
          int s = -1;
          for (int n = 1; true; n <<= 1) {
            if (nextSym == RUNA) s += n;
            else if (nextSym == RUNB) s += n << 1;
            else break;
            if (groupPos == 0) {
              groupPos = G_SIZE - 1;
              zt = selector[++groupNo] & 0xFF;
            } else groupPos--;
            zn = minLens[zt];
            zvec = bsR(zn);
            while (zvec > limit[zt][zn]) {
              zn++;
              zvec = (zvec << 1) | bsR(1);
            }
            nextSym = perm[zt][zvec - base[zt][zn]];
          }
          byte ch = seqToUnseq[yy[0] & 0xFF];
          unzftab[ch & 0xFF] += s + 1;
          while (s-- >= 0) {
            if (++last >= limitLast) throw new IOException("BZip2 block overflow");
            ll8[last] = ch;
          }
        } else {
          if (++last >= limitLast) throw new IOException("BZip2 block overflow");
          int symIdx = nextSym - 1;
          byte tmp = yy[symIdx];
          System.arraycopy(yy, 0, yy, 1, symIdx);
          yy[0] = tmp;
          byte ch = seqToUnseq[tmp & 0xFF];
          unzftab[ch & 0xFF]++;
          ll8[last] = ch;

          if (groupPos == 0) {
            groupPos = G_SIZE - 1;
            zt = selector[++groupNo] & 0xFF;
          } else groupPos--;
          zn = minLens[zt];
          zvec = bsR(zn);
          while (zvec > limit[zt][zn]) {
            zn++;
            zvec = (zvec << 1) | bsR(1);
          }
          nextSym = perm[zt][zvec - base[zt][zn]];
        }
      }
      lastShadow = last;
    }

    private void setupBlock() throws IOException {
      if (lastShadow < 0) {
        initBlock();
        return;
      }
      int[] cftab = new int[257];
      cftab[0] = 0;
      for (int i = 1; i <= 256; i++) cftab[i] = cftab[i - 1] + unzftab[i - 1];
      for (int i = 0, last = lastShadow; i <= last; i++) {
        int ch = ll8[i] & 0xFF;
        tt[cftab[ch]++] = i;
      }
      if (origPtr < 0 || origPtr >= tt.length) throw new IOException("Corrupt BZip2 BWT pointer");
      suTPos = tt[origPtr];
      suCount = 0;
      suI2 = 0;
      suCh2 = 256;
      if (blockRandomised) {
        suRNToGo = 0;
        suRTPos = 0;
      }
      rlePhase = 1;
    }

    @Override
    public int read() throws IOException {
      return read(one, 0, 1) == -1 ? -1 : (one[0] & 0xFF);
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (eof) return -1;
      if (len == 0) return 0;
      int pos = 0;
      while (pos < len && !eof) {
        int c = nextDecodedByte();
        if (c < 0) break;
        b[off + pos++] = (byte) c;
      }
      return pos == 0 && eof ? -1 : pos;
    }

    private int nextDecodedByte() throws IOException {
      while (!eof) {
        if (rlePhase == 2) {
          if (suJ2 < suZ) {
            suJ2++;
            return suCh2;
          }
          rlePhase = 1;
          suCount = 0;
          continue;
        }
        if (suI2 > lastShadow) {
          initBlock();
          continue;
        }
        suChPrev = suCh2;
        int ch = ll8[suTPos] & 0xFF;
        suTPos = tt[suTPos];
        if (blockRandomised) {
          if (suRNToGo == 0) {
            suRNToGo = RAND_NUMS[suRTPos] - 1;
            if (++suRTPos == 512) suRTPos = 0;
          } else {
            suRNToGo--;
          }
          ch ^= (suRNToGo == 1) ? 1 : 0;
        }
        suCh2 = ch;
        suI2++;
        if (suCh2 != suChPrev) {
          suCount = 1;
          return suCh2;
        }
        if (++suCount == 4) {
          if (suI2 > lastShadow) {
            suCount = 0;
            return suCh2;
          }
          suZ = (char) (ll8[suTPos] & 0xFF);
          suTPos = tt[suTPos];
          if (blockRandomised) {
            if (suRNToGo == 0) {
              suRNToGo = RAND_NUMS[suRTPos] - 1;
              if (++suRTPos == 512) suRTPos = 0;
            } else suRNToGo--;
            suZ ^= (suRNToGo == 1) ? 1 : 0;
          }
          suI2++;
          suJ2 = 0;
          rlePhase = 2;
          return suCh2;
        }
        return suCh2;
      }
      return -1;
    }

    @Override
    public void close() throws IOException {
      in.close();
    }
  }
}
