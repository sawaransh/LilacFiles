package in.sawaransh.lilacfiles;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

/**
 * Zero-dependency pure-Java decoders for image formats Android's built-in ImageDecoder omits:
 * ICO/CUR, TIFF (uncompressed, PackBits, JPEG-in-TIFF), Camera RAW embedded previews
 * (.dng, .cr2, .nef, .arw, .orf, .rw2, .pef, .srw, .raf), Photoshop (.psd), and Netpbm (.ppm/.pgm/.pbm).
 */
final class ImageFormats {
  static final String EXT_REGEX =
      "ico|cur|tif|tiff|dng|cr2|nef|arw|orf|rw2|pef|srw|raf|psd|ppm|pgm|pbm";

  static boolean supportsExt(String ext) {
    return ext != null && ext.matches(EXT_REGEX);
  }

  static final class Decoded {
    final Bitmap bitmap;
    final int origWidth, origHeight;
    final String formatLabel;

    Decoded(Bitmap bitmap, int origWidth, int origHeight, String formatLabel) {
      this.bitmap = bitmap;
      this.origWidth = origWidth;
      this.origHeight = origHeight;
      this.formatLabel = formatLabel;
    }
  }

  static Decoded decode(File file, int maxDim) throws IOException {
    Disk.check(file.length() > 0 && file.length() <= 96L * 1024 * 1024, "Image unavailable");
    try (InputStream in = new FileInputStream(file)) {
      return decode(readBounded(in, 96 * 1024 * 1024), maxDim);
    }
  }

  static Decoded decode(InputStream in, int maxDim) throws IOException {
    return decode(readBounded(in, 64 * 1024 * 1024), maxDim);
  }

  static Decoded decode(byte[] data, int maxDim) throws IOException {
    if (data == null || data.length < 8) return null;
    // 1. ICO / CUR: 00 00 01 00 or 00 00 02 00
    if (data[0] == 0 && data[1] == 0 && (data[2] == 1 || data[2] == 2) && data[3] == 0) {
      Decoded ico = decodeIco(data, maxDim);
      if (ico != null) return ico;
    }
    // 2. Photoshop PSD: "8BPS"
    if (data[0] == '8' && data[1] == 'B' && data[2] == 'P' && data[3] == 'S') {
      Decoded psd = decodePsd(data, maxDim);
      if (psd != null) return psd;
    }
    // 3. Fujifilm RAF: "FUJIFILMCCD-RAW"
    if (data.length > 0x60
        && data[0] == 'F'
        && data[1] == 'U'
        && data[2] == 'J'
        && data[3] == 'I') {
      int jpgOff = beInt(data, 0x54);
      int jpgLen = beInt(data, 0x58);
      if (jpgOff > 0 && jpgLen > 0 && jpgOff + jpgLen <= data.length) {
        Decoded raf = decodeJpegSlice(data, jpgOff, jpgLen, 1, maxDim, "RAW (RAF preview)");
        if (raf != null) return raf;
      }
    }
    // 4. TIFF / DNG / CR2 / NEF / ARW / ORF / RW2: "II" or "MM"
    if ((data[0] == 'I' && data[1] == 'I') || (data[0] == 'M' && data[1] == 'M')) {
      Decoded tiff = decodeTiffOrRaw(data, maxDim);
      if (tiff != null) return tiff;
    }
    // 5. Netpbm: P1..P6
    if (data[0] == 'P' && data[1] >= '1' && data[1] <= '6' && Character.isWhitespace(data[2])) {
      Decoded pnm = decodeNetpbm(data, maxDim);
      if (pnm != null) return pnm;
    }
    // 6. Standard BitmapFactory fallback
    return decodeJpegSlice(data, 0, data.length, 1, maxDim, "Image");
  }

  // ==================== ICO / CUR ====================

  private static Decoded decodeIco(byte[] data, int maxDim) {
    int count = leShort(data, 4) & 0xFFFF;
    if (count <= 0 || count > 256 || 6 + count * 16 > data.length) return null;
    int bestIdx = -1;
    long bestScore = -1;
    int bestW = 0, bestH = 0;
    for (int i = 0; i < count; i++) {
      int base = 6 + i * 16;
      int w = data[base] & 0xFF;
      int h = data[base + 1] & 0xFF;
      if (w == 0) w = 256;
      if (h == 0) h = 256;
      int bpp = Math.max(8, leShort(data, base + 6) & 0xFFFF);
      int size = leInt(data, base + 8);
      int off = leInt(data, base + 12);
      if (off < 6 || size <= 0 || (long) off + size > data.length) continue;
      long score = (long) w * h * bpp;
      if (score > bestScore) {
        bestScore = score;
        bestIdx = i;
        bestW = w;
        bestH = h;
      }
    }
    if (bestIdx < 0) return null;
    int base = 6 + bestIdx * 16;
    int size = leInt(data, base + 8);
    int off = leInt(data, base + 12);

    // Embedded PNG frame inside ICO
    if (size > 8
        && (data[off] & 0xFF) == 0x89
        && data[off + 1] == 'P'
        && data[off + 2] == 'N'
        && data[off + 3] == 'G') {
      return decodeJpegSlice(data, off, size, 1, maxDim, "ICO (PNG)");
    }

    // DIB frame: prepend 14-byte BMP header and halve biHeight (which includes 1-bit AND mask)
    if (size < 40) return null;
    int biSize = leInt(data, off);
    if (biSize < 40 || biSize > size) return null;
    int biWidth = leInt(data, off + 4);
    int biHeight = leInt(data, off + 8) / 2;
    int biBitCount = leShort(data, off + 14) & 0xFFFF;
    int biClrUsed = leInt(data, off + 32);
    int paletteEntries =
        biBitCount <= 8 ? (biClrUsed > 0 ? biClrUsed : (1 << biBitCount)) : 0;
    int pixelOffset = 14 + biSize + paletteEntries * 4;
    if (biBitCount == 32 && off + pixelOffset - 14 + biWidth * Math.abs(biHeight) * 4 <= off + size) {
      // Direct 32-bit BGRA decode (preserves per-pixel alpha cleanly!)
      int hAbs = Math.abs(biHeight);
      if (biWidth > 0 && hAbs > 0 && biWidth <= 2048 && hAbs <= 2048) {
        int[] pixels = new int[biWidth * hAbs];
        int pBase = off + biSize + paletteEntries * 4;
        for (int y = 0; y < hAbs; y++) {
          int srcRow = biHeight > 0 ? (hAbs - 1 - y) : y;
          int rowOff = pBase + srcRow * biWidth * 4;
          for (int x = 0; x < biWidth; x++) {
            int p = rowOff + x * 4;
            int b = data[p] & 0xFF, g = data[p + 1] & 0xFF, r = data[p + 2] & 0xFF, a = data[p + 3] & 0xFF;
            pixels[y * biWidth + x] = (a << 24) | (r << 16) | (g << 8) | b;
          }
        }
        Bitmap bmp = Bitmap.createBitmap(pixels, biWidth, hAbs, Bitmap.Config.ARGB_8888);
        return new Decoded(bmp, biWidth, hAbs, "ICO");
      }
    }

    byte[] bmpBytes = new byte[14 + size];
    bmpBytes[0] = 'B';
    bmpBytes[1] = 'M';
    putLeInt(bmpBytes, 2, bmpBytes.length);
    putLeInt(bmpBytes, 10, pixelOffset);
    System.arraycopy(data, off, bmpBytes, 14, size);
    putLeInt(bmpBytes, 14 + 8, biHeight);
    // Zero biSizeImage so BitmapFactory ignores the trailing 1-bit AND mask bytes
    putLeInt(bmpBytes, 14 + 20, 0);
    Decoded d = decodeJpegSlice(bmpBytes, 0, bmpBytes.length, 1, maxDim, "ICO");
    return d != null ? d : new Decoded(null, bestW, bestH, "ICO");
  }

  // ==================== TIFF & Camera RAW ====================

  private static final class IfdInfo {
    int width, height;
    int bitsPerSample = 8;
    int compression = 1;
    int photometric = 2;
    int samplesPerPixel = 1;
    int rowsPerStrip = Integer.MAX_VALUE;
    int orientation = 1;
    int jpegOffset, jpegLength;
    int[] stripOffsets;
    int[] stripCounts;
    int[] subIfds;
    int[] colorMap;
    int exifIfd;
    int rw2JpegOff, rw2JpegLen;
  }

  private static Decoded decodeTiffOrRaw(byte[] data, int maxDim) {
    ByteOrder order = data[0] == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN;
    ByteBuffer buf = ByteBuffer.wrap(data).order(order);
    int magic = buf.getShort(2) & 0xFFFF;
    // 42 = standard TIFF/DNG/CR2/NEF/ARW, 0x4F52 / 0x5352 = Olympus ORF, 0x0055 = Panasonic RW2
    if (magic != 42 && magic != 0x4F52 && magic != 0x5352 && magic != 0x0055) return null;

    int firstIfd = buf.getInt(4);
    List<IfdInfo> all = new ArrayList<>();
    BitSet visited = new BitSet();
    Deque<Integer> queue = new ArrayDeque<>();
    if (firstIfd >= 8 && firstIfd < data.length) queue.add(firstIfd);

    int orientation = 1;
    while (!queue.isEmpty() && all.size() < 32) {
      int off = queue.poll();
      if (off < 8 || off + 2 > data.length || visited.get(off)) continue;
      visited.set(off);
      IfdInfo info = readIfd(buf, data, off, queue);
      if (info.orientation > 1 && orientation == 1) orientation = info.orientation;
      all.add(info);
    }

    // 1. Prefer the largest embedded JPEG preview (used by DNG, CR2, NEF, ARW, RW2, and JPEG-in-TIFF)
    int bestJpgOff = 0, bestJpgLen = 0;
    for (IfdInfo info : all) {
      if (info.rw2JpegOff > 0 && info.rw2JpegLen > bestJpgLen) {
        bestJpgOff = info.rw2JpegOff;
        bestJpgLen = info.rw2JpegLen;
      }
      if (info.jpegOffset > 0 && info.jpegLength > bestJpgLen) {
        bestJpgOff = info.jpegOffset;
        bestJpgLen = info.jpegLength;
      }
      if ((info.compression == 6 || info.compression == 7)
          && info.stripOffsets != null
          && info.stripCounts != null
          && info.stripOffsets.length == 1
          && info.stripCounts[0] > bestJpgLen) {
        bestJpgOff = info.stripOffsets[0];
        bestJpgLen = info.stripCounts[0];
      }
    }
    if (bestJpgOff > 0 && bestJpgLen > 0 && (long) bestJpgOff + bestJpgLen <= data.length) {
      Decoded d = decodeJpegSlice(data, bestJpgOff, bestJpgLen, orientation, maxDim, "TIFF / RAW");
      if (d != null) return d;
    }

    // 2. Decode largest raster TIFF IFD (Uncompressed = 1 or PackBits = 32773)
    IfdInfo raster = null;
    for (IfdInfo info : all) {
      if ((info.compression == 1 || info.compression == 32773)
          && info.width > 0
          && info.height > 0
          && info.stripOffsets != null
          && (raster == null || (long) info.width * info.height > (long) raster.width * raster.height)) {
        raster = info;
      }
    }
    if (raster != null) {
      Decoded d = decodeTiffRaster(data, raster, orientation, maxDim);
      if (d != null) return d;
    }

    // 3. Fallback: scan for largest valid embedded JPEG stream inside RAW container
    Decoded scanned = scanLargestEmbeddedJpeg(data, orientation, maxDim);
    return scanned;
  }

  private static IfdInfo readIfd(
      ByteBuffer buf, byte[] data, int off, Deque<Integer> queue) {
    IfdInfo info = new IfdInfo();
    int entries = buf.getShort(off) & 0xFFFF;
    if (entries > 512 || off + 2 + entries * 12 > data.length) return info;
    for (int i = 0; i < entries; i++) {
      int eOff = off + 2 + i * 12;
      int tag = buf.getShort(eOff) & 0xFFFF;
      int type = buf.getShort(eOff + 2) & 0xFFFF;
      int count = buf.getInt(eOff + 4);
      if (count <= 0 || count > 1_000_000) continue;
      int valOff = eOff + 8;
      switch (tag) {
        case 0x0100:
          info.width = tiffInt(buf, type, count, valOff);
          break;
        case 0x0101:
          info.height = tiffInt(buf, type, count, valOff);
          break;
        case 0x0102: {
          int[] bps = tiffIntArray(buf, data.length, type, Math.min(count, 8), valOff);
          if (bps != null && bps.length > 0) info.bitsPerSample = bps[0];
          break;
        }
        case 0x0103:
          info.compression = tiffInt(buf, type, count, valOff);
          break;
        case 0x0106:
          info.photometric = tiffInt(buf, type, count, valOff);
          break;
        case 0x0111:
          info.stripOffsets = tiffIntArray(buf, data.length, type, Math.min(count, 65536), valOff);
          break;
        case 0x0112:
          info.orientation = tiffInt(buf, type, count, valOff);
          break;
        case 0x0115:
          info.samplesPerPixel = tiffInt(buf, type, count, valOff);
          break;
        case 0x0116:
          info.rowsPerStrip = tiffInt(buf, type, count, valOff);
          break;
        case 0x0117:
          info.stripCounts = tiffIntArray(buf, data.length, type, Math.min(count, 65536), valOff);
          break;
        case 0x0140:
          info.colorMap = tiffIntArray(buf, data.length, type, Math.min(count, 4096), valOff);
          break;
        case 0x014A: { // SubIFDs
          info.subIfds = tiffIntArray(buf, data.length, type, Math.min(count, 16), valOff);
          if (info.subIfds != null) for (int sub : info.subIfds) queue.add(sub);
          break;
        }
        case 0x0201:
          info.jpegOffset = tiffInt(buf, type, count, valOff);
          break;
        case 0x0202:
          info.jpegLength = tiffInt(buf, type, count, valOff);
          break;
        case 0x8769: { // ExifIFD
          info.exifIfd = tiffInt(buf, type, count, valOff);
          if (info.exifIfd > 0) queue.add(info.exifIfd);
          break;
        }
        case 0x002E: { // Panasonic RW2 JpgFromRaw byte slice!
          int pOff = buf.getInt(valOff);
          if (count > 256 && pOff > 0 && (long) pOff + count <= data.length) {
            info.rw2JpegOff = pOff;
            info.rw2JpegLen = count;
          }
          break;
        }
      }
    }
    int nextPos = off + 2 + entries * 12;
    if (nextPos + 4 <= data.length) {
      int nextIfd = buf.getInt(nextPos);
      if (nextIfd > 0 && nextIfd < data.length) queue.add(nextIfd);
    }
    return info;
  }

  private static int tiffTypeSize(int type) {
    switch (type) {
      case 1:
      case 2:
      case 6:
      case 7:
        return 1;
      case 3:
      case 8:
        return 2;
      case 4:
      case 9:
      case 11:
      case 13:
        return 4;
      default:
        return 0;
    }
  }

  private static int tiffInt(ByteBuffer buf, int type, int count, int valOff) {
    if (type == 3) return buf.getShort(valOff) & 0xFFFF;
    if (type == 4 || type == 13) return buf.getInt(valOff);
    if (type == 1) return buf.get(valOff) & 0xFF;
    return 0;
  }

  private static int[] tiffIntArray(
      ByteBuffer buf, int limit, int type, int count, int valOff) {
    int unit = tiffTypeSize(type);
    if (unit == 0 || count <= 0) return null;
    int total = count * unit;
    int src = total <= 4 ? valOff : buf.getInt(valOff);
    if (src < 0 || (long) src + total > limit) return null;
    int[] out = new int[count];
    for (int i = 0; i < count; i++) {
      int p = src + i * unit;
      out[i] =
          unit == 1
              ? (buf.get(p) & 0xFF)
              : unit == 2 ? (buf.getShort(p) & 0xFFFF) : buf.getInt(p);
    }
    return out;
  }

  private static Decoded decodeTiffRaster(
      byte[] data, IfdInfo info, int orientation, int maxDim) {
    int w = info.width, h = info.height;
    if (w <= 0 || h <= 0 || w > 24000 || h > 24000) return null;
    int spp = Math.max(1, info.samplesPerPixel);
    int bps = info.bitsPerSample;
    if (bps != 1 && bps != 8 && bps != 16) return null;

    int step = 1;
    while (Math.max(w, h) / step > maxDim) step *= 2;
    int outW = Math.max(1, w / step);
    int outH = Math.max(1, h / step);
    int[] pixels = new int[outW * outH];

    int bytesPerRow =
        bps == 1 ? ((w + 7) / 8) : (w * spp * (bps / 8));
    int rps = info.rowsPerStrip <= 0 || info.rowsPerStrip > h ? h : info.rowsPerStrip;
    boolean bigEndian = data[0] == 'M';

    for (int s = 0; s < info.stripOffsets.length; s++) {
      int startRow = s * rps;
      if (startRow >= h) break;
      int stripRows = Math.min(rps, h - startRow);
      int off = info.stripOffsets[s];
      int count =
          info.stripCounts != null && s < info.stripCounts.length
              ? info.stripCounts[s]
              : stripRows * bytesPerRow;
      if (off < 0 || count <= 0 || (long) off + count > data.length) continue;

      byte[] rawStrip;
      int baseOff;
      if (info.compression == 32773) {
        rawStrip = unpackPackBits(data, off, count, stripRows * bytesPerRow);
        baseOff = 0;
      } else {
        rawStrip = data;
        baseOff = off;
      }

      for (int r = 0; r < stripRows; r++) {
        int globalY = startRow + r;
        if (globalY % step != 0) continue;
        int outY = globalY / step;
        if (outY >= outH) break;
        int rowStart = baseOff + r * bytesPerRow;
        if (rowStart + bytesPerRow > rawStrip.length) break;

        for (int outX = 0; outX < outW; outX++) {
          int x = outX * step;
          int argb;
          if (bps == 1) {
            int bit = (rawStrip[rowStart + (x >> 3)] >> (7 - (x & 7))) & 1;
            int v = (info.photometric == 0 ? (bit == 0 ? 255 : 0) : (bit != 0 ? 255 : 0));
            argb = 0xFF000000 | (v << 16) | (v << 8) | v;
          } else {
            int pxOff = rowStart + x * spp * (bps / 8);
            if (spp >= 3) {
              int rC = sample8(rawStrip, pxOff, bps, bigEndian);
              int gC = sample8(rawStrip, pxOff + (bps / 8), bps, bigEndian);
              int bC = sample8(rawStrip, pxOff + 2 * (bps / 8), bps, bigEndian);
              int aC = spp >= 4 ? sample8(rawStrip, pxOff + 3 * (bps / 8), bps, bigEndian) : 255;
              argb = (aC << 24) | (rC << 16) | (gC << 8) | bC;
            } else {
              int gC = sample8(rawStrip, pxOff, bps, bigEndian);
              if (info.photometric == 3 && info.colorMap != null && info.colorMap.length >= 768) {
                int idx = gC & 0xFF;
                int rC = (info.colorMap[idx] >> 8) & 0xFF;
                int grC = (info.colorMap[256 + idx] >> 8) & 0xFF;
                int bC = (info.colorMap[512 + idx] >> 8) & 0xFF;
                argb = 0xFF000000 | (rC << 16) | (grC << 8) | bC;
              } else {
                if (info.photometric == 0) gC = 255 - gC;
                argb = 0xFF000000 | (gC << 16) | (gC << 8) | gC;
              }
            }
          }
          pixels[outY * outW + outX] = argb;
        }
      }
    }
    Bitmap bmp = Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888);
    bmp = orient(bmp, orientation);
    return new Decoded(bmp, w, h, "TIFF");
  }

  private static int sample8(byte[] buf, int off, int bps, boolean bigEndian) {
    if (bps == 8) return buf[off] & 0xFF;
    return bigEndian ? (buf[off] & 0xFF) : (buf[off + 1] & 0xFF);
  }

  private static byte[] unpackPackBits(byte[] src, int off, int len, int expected) {
    byte[] out = new byte[expected];
    int p = off, end = off + len, o = 0;
    while (p < end && o < expected) {
      int n = src[p++];
      if (n >= 0) {
        int count = Math.min(n + 1, Math.min(end - p, expected - o));
        System.arraycopy(src, p, out, o, count);
        p += count;
        o += count;
      } else if (n != -128 && p < end) {
        int count = Math.min(1 - n, expected - o);
        byte val = src[p++];
        for (int i = 0; i < count; i++) out[o++] = val;
      }
    }
    return out;
  }

  private static Decoded scanLargestEmbeddedJpeg(byte[] data, int orientation, int maxDim) {
    int bestOff = -1, bestLen = 0;
    for (int i = 16; i + 16 < data.length; i++) {
      if ((data[i] & 0xFF) == 0xFF
          && (data[i + 1] & 0xFF) == 0xD8
          && (data[i + 2] & 0xFF) == 0xFF
          && ((data[i + 3] & 0xFF) == 0xDB
              || (data[i + 3] & 0xFF) == 0xE0
              || (data[i + 3] & 0xFF) == 0xE1)) {
        // Walk JPEG markers cleanly to find matching EOI (FF D9)
        int eoi = findJpegEnd(data, i);
        if (eoi > i + 4096) {
          int len = eoi - i;
          if (len > bestLen) {
            bestOff = i;
            bestLen = len;
          }
          i = eoi - 1;
        }
      }
    }
    if (bestOff > 0 && bestLen > 0) {
      return decodeJpegSlice(data, bestOff, bestLen, orientation, maxDim, "RAW Preview");
    }
    return null;
  }

  private static int findJpegEnd(byte[] data, int start) {
    int p = start + 2;
    while (p + 2 <= data.length) {
      if ((data[p] & 0xFF) != 0xFF) {
        p++;
        continue;
      }
      while (p < data.length && (data[p] & 0xFF) == 0xFF) p++;
      if (p >= data.length) break;
      int marker = data[p++] & 0xFF;
      if (marker == 0xD9) return p;
      if (marker == 0xDA) { // Start of Scan: scan entropy stream until unstuffed FF D9
        while (p + 1 < data.length) {
          if ((data[p] & 0xFF) == 0xFF) {
            int m2 = data[p + 1] & 0xFF;
            if (m2 == 0xD9) return p + 2;
          }
          p++;
        }
        return data.length;
      }
      if (marker == 0x00 || (marker >= 0xD0 && marker <= 0xD8)) continue;
      if (p + 2 > data.length) break;
      int segLen = ((data[p] & 0xFF) << 8) | (data[p + 1] & 0xFF);
      if (segLen < 2) break;
      p += segLen;
    }
    return -1;
  }

  // ==================== Adobe Photoshop (.psd) ====================

  private static Decoded decodePsd(byte[] data, int maxDim) {
    if (data.length < 34) return null;
    int version = beShort(data, 4) & 0xFFFF;
    if (version != 1 && version != 2) return null;
    int channels = beShort(data, 12) & 0xFFFF;
    int height = beInt(data, 14);
    int width = beInt(data, 18);
    int depth = beShort(data, 22) & 0xFFFF;
    int colorMode = beShort(data, 24) & 0xFFFF;
    if (width <= 0 || height <= 0 || width > 30000 || height > 30000) return null;

    int pos = 26;
    if (pos + 4 > data.length) return null;
    int colorLen = beInt(data, pos);
    pos += 4 + Math.max(0, colorLen);
    if (pos + 4 > data.length) return null;

    int resLen = beInt(data, pos);
    pos += 4;
    int resEnd = Math.min(data.length, pos + Math.max(0, resLen));
    Decoded thumbFallback = extractPsdThumbnail(data, pos, resEnd, width, height, maxDim);
    pos = resEnd;

    // Attempt full composite decode when 8-bit RGB (mode=3) or Grayscale (mode=1)
    if (depth == 8 && (colorMode == 3 || colorMode == 1) && channels >= (colorMode == 3 ? 3 : 1)) {
      if (version == 1 && pos + 4 <= data.length) {
        long layerLen = beInt(data, pos) & 0xFFFFFFFFL;
        pos += 4 + layerLen;
      } else if (version == 2 && pos + 8 <= data.length) {
        long layerLen = ((long) beInt(data, pos) << 32) | (beInt(data, pos + 4) & 0xFFFFFFFFL);
        pos += 8 + layerLen;
      }
      if (pos > 0 && pos + 2 < data.length) {
        int comp = beShort(data, pos) & 0xFFFF;
        pos += 2;
        Decoded full = decodePsdComposite(data, pos, width, height, channels, colorMode, comp, maxDim, version == 2);
        if (full != null) return full;
      }
    }
    return thumbFallback;
  }

  private static Decoded extractPsdThumbnail(
      byte[] data, int pos, int end, int origW, int origH, int maxDim) {
    while (pos + 12 <= end) {
      if (data[pos] != '8' || data[pos + 1] != 'B' || data[pos + 2] != 'I' || data[pos + 3] != 'M')
        break;
      int resId = beShort(data, pos + 4) & 0xFFFF;
      int nameLen = data[pos + 6] & 0xFF;
      int paddedName = ((nameLen + 1 + 1) & ~1);
      int sizePos = pos + 6 + paddedName;
      if (sizePos + 4 > end) break;
      int blockSize = beInt(data, sizePos);
      int blockStart = sizePos + 4;
      if (blockSize < 0 || blockStart + blockSize > end) break;
      if ((resId == 0x040C || resId == 0x0409) && blockSize > 28) {
        int fmt = beInt(data, blockStart);
        if (fmt == 1) { // kJpegRGB
          Bitmap bmp = decodeSampled(data, blockStart + 28, blockSize - 28, maxDim);
          if (bmp != null) return new Decoded(bmp, origW, origH, "PSD");
        }
      }
      pos = blockStart + ((blockSize + 1) & ~1);
    }
    return null;
  }

  private static Decoded decodePsdComposite(
      byte[] data,
      int pos,
      int width,
      int height,
      int channels,
      int colorMode,
      int comp,
      int maxDim,
      boolean psb) {
    if (comp != 0 && comp != 1) return null;
    int useCh = Math.min(channels, colorMode == 3 ? (channels >= 4 ? 4 : 3) : 1);
    int step = 1;
    while (Math.max(width, height) / step > maxDim) step *= 2;
    int outW = Math.max(1, width / step);
    int outH = Math.max(1, height / step);
    int[] pixels = new int[outW * outH];
    for (int i = 0; i < pixels.length; i++) pixels[i] = 0xFF000000;

    if (comp == 0) {
      long planeSize = (long) width * height;
      if (pos + planeSize * useCh > data.length) return null;
      for (int ch = 0; ch < useCh; ch++) {
        int chBase = (int) (pos + ch * planeSize);
        for (int oy = 0; oy < outH; oy++) {
          int rowOff = chBase + (oy * step) * width;
          for (int ox = 0; ox < outW; ox++) {
            int v = data[rowOff + ox * step] & 0xFF;
            pixels[oy * outW + ox] = applyChannel(pixels[oy * outW + ox], ch, v, colorMode);
          }
        }
      }
    } else {
      // PackBits RLE: row byte-count table for (channels * height) scanlines
      int countBytes = psb ? 4 : 2;
      long tableBytes = (long) channels * height * countBytes;
      if (pos + tableBytes > data.length) return null;
      int streamPos = (int) (pos + tableBytes);
      byte[] rowBuf = new byte[width];
      for (int ch = 0; ch < channels; ch++) {
        for (int y = 0; y < height; y++) {
          int idx = ch * height + y;
          int rowLen =
              psb
                  ? beInt(data, pos + idx * 4)
                  : (beShort(data, pos + idx * 2) & 0xFFFF);
          if (rowLen < 0 || streamPos + rowLen > data.length) return null;
          if (ch < useCh && y % step == 0 && (y / step) < outH) {
            unpackPackBitsInto(data, streamPos, rowLen, rowBuf);
            int oy = y / step;
            for (int ox = 0; ox < outW; ox++) {
              int v = rowBuf[ox * step] & 0xFF;
              pixels[oy * outW + ox] = applyChannel(pixels[oy * outW + ox], ch, v, colorMode);
            }
          }
          streamPos += rowLen;
        }
      }
    }
    return new Decoded(
        Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888), width, height, "PSD");
  }

  private static int applyChannel(int px, int ch, int v, int colorMode) {
    if (colorMode == 1) return 0xFF000000 | (v << 16) | (v << 8) | v;
    switch (ch) {
      case 0:
        return (px & 0xFF00FFFF) | (v << 16);
      case 1:
        return (px & 0xFFFF00FF) | (v << 8);
      case 2:
        return (px & 0xFFFFFF00) | v;
      case 3:
        return (px & 0x00FFFFFF) | (v << 24);
      default:
        return px;
    }
  }

  private static void unpackPackBitsInto(byte[] src, int off, int len, byte[] dst) {
    int p = off, end = off + len, o = 0, expected = dst.length;
    while (p < end && o < expected) {
      int n = src[p++];
      if (n >= 0) {
        int c = Math.min(n + 1, Math.min(end - p, expected - o));
        System.arraycopy(src, p, dst, o, c);
        p += c;
        o += c;
      } else if (n != -128 && p < end) {
        int c = Math.min(1 - n, expected - o);
        byte val = src[p++];
        for (int i = 0; i < c; i++) dst[o++] = val;
      }
    }
  }

  // ==================== Netpbm (P1..P6: PBM, PGM, PPM) ====================

  private static Decoded decodeNetpbm(byte[] data, int maxDim) {
    int kind = data[1] - '0';
    int[] cur = {2};
    int w = nextPnmTokenInt(data, cur);
    int h = nextPnmTokenInt(data, cur);
    int maxVal = (kind == 1 || kind == 4) ? 1 : nextPnmTokenInt(data, cur);
    if (w <= 0 || h <= 0 || w > 16384 || h > 16384 || maxVal <= 0) return null;
    // Skip exactly one single whitespace byte before binary raster
    if (cur[0] < data.length && Character.isWhitespace(data[cur[0]])) cur[0]++;

    int step = 1;
    while (Math.max(w, h) / step > maxDim) step *= 2;
    int outW = Math.max(1, w / step);
    int outH = Math.max(1, h / step);
    int[] pixels = new int[outW * outH];
    int p = cur[0];

    if (kind == 6) {
      int bps = maxVal > 255 ? 2 : 1;
      int rowBytes = w * 3 * bps;
      for (int oy = 0; oy < outH; oy++) {
        int rowStart = p + (oy * step) * rowBytes;
        if (rowStart + rowBytes > data.length) break;
        for (int ox = 0; ox < outW; ox++) {
          int off = rowStart + (ox * step) * 3 * bps;
          int r = data[off] & 0xFF, g = data[off + bps] & 0xFF, b = data[off + 2 * bps] & 0xFF;
          pixels[oy * outW + ox] = 0xFF000000 | (r << 16) | (g << 8) | b;
        }
      }
    } else if (kind == 5) {
      int bps = maxVal > 255 ? 2 : 1;
      for (int oy = 0; oy < outH; oy++) {
        int rowStart = p + (oy * step) * w * bps;
        if (rowStart + w * bps > data.length) break;
        for (int ox = 0; ox < outW; ox++) {
          int v = data[rowStart + (ox * step) * bps] & 0xFF;
          pixels[oy * outW + ox] = 0xFF000000 | (v << 16) | (v << 8) | v;
        }
      }
    } else if (kind == 4) {
      int rowBytes = (w + 7) / 8;
      for (int oy = 0; oy < outH; oy++) {
        int rowStart = p + (oy * step) * rowBytes;
        if (rowStart + rowBytes > data.length) break;
        for (int ox = 0; ox < outW; ox++) {
          int x = ox * step;
          int bit = (data[rowStart + (x >> 3)] >> (7 - (x & 7))) & 1;
          int v = bit == 0 ? 255 : 0;
          pixels[oy * outW + ox] = 0xFF000000 | (v << 16) | (v << 8) | v;
        }
      }
    } else {
      for (int y = 0; y < h; y++) {
        for (int x = 0; x < w; x++) {
          int argb;
          if (kind == 3) {
            int r = nextPnmTokenInt(data, cur) * 255 / maxVal;
            int g = nextPnmTokenInt(data, cur) * 255 / maxVal;
            int b = nextPnmTokenInt(data, cur) * 255 / maxVal;
            argb = 0xFF000000 | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
          } else if (kind == 2) {
            int v = (nextPnmTokenInt(data, cur) * 255 / maxVal) & 0xFF;
            argb = 0xFF000000 | (v << 16) | (v << 8) | v;
          } else {
            int v = nextPnmTokenInt(data, cur) == 0 ? 255 : 0;
            argb = 0xFF000000 | (v << 16) | (v << 8) | v;
          }
          if (y % step == 0 && x % step == 0 && (y / step) < outH && (x / step) < outW) {
            pixels[(y / step) * outW + (x / step)] = argb;
          }
        }
      }
    }
    return new Decoded(
        Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888), w, h, "Netpbm");
  }

  private static int nextPnmTokenInt(byte[] data, int[] pos) {
    int i = pos[0], n = data.length;
    while (i < n) {
      char c = (char) (data[i] & 0xFF);
      if (c == '#') {
        while (i < n && data[i] != '\n' && data[i] != '\r') i++;
      } else if (Character.isWhitespace(c)) {
        i++;
      } else break;
    }
    int val = 0;
    boolean any = false;
    while (i < n) {
      int d = (data[i] & 0xFF) - '0';
      if (d < 0 || d > 9) break;
      val = val * 10 + d;
      any = true;
      i++;
    }
    pos[0] = i;
    return any ? val : -1;
  }

  // ==================== Shared Helpers ====================

  private static Decoded decodeJpegSlice(
      byte[] data, int off, int len, int orientation, int maxDim, String label) {
    BitmapFactory.Options bounds = new BitmapFactory.Options();
    bounds.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(data, off, len, bounds);
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
    Bitmap bmp = decodeSampled(data, off, len, maxDim);
    if (bmp == null) return null;
    bmp = orient(bmp, orientation);
    int w = (orientation >= 5 && orientation <= 8) ? bounds.outHeight : bounds.outWidth;
    int h = (orientation >= 5 && orientation <= 8) ? bounds.outWidth : bounds.outHeight;
    return new Decoded(bmp, w, h, label);
  }

  private static Bitmap decodeSampled(byte[] data, int off, int len, int maxDim) {
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(data, off, len, o);
    if (o.outWidth <= 0 || o.outHeight <= 0) return null;
    o.inJustDecodeBounds = false;
    o.inSampleSize = 1;
    while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > maxDim) o.inSampleSize *= 2;
    return BitmapFactory.decodeByteArray(data, off, len, o);
  }

  private static Bitmap orient(Bitmap bmp, int orientation) {
    if (bmp == null || orientation <= 1 || orientation > 8) return bmp;
    Matrix m = new Matrix();
    switch (orientation) {
      case 2:
        m.setScale(-1, 1);
        break;
      case 3:
        m.setRotate(180);
        break;
      case 4:
        m.setScale(1, -1);
        break;
      case 5:
        m.setRotate(90);
        m.postScale(-1, 1);
        break;
      case 6:
        m.setRotate(90);
        break;
      case 7:
        m.setRotate(270);
        m.postScale(-1, 1);
        break;
      case 8:
        m.setRotate(270);
        break;
    }
    Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
    if (rotated != bmp) bmp.recycle();
    return rotated;
  }

  private static byte[] readBounded(InputStream in, int max) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[65536];
    int n;
    while ((n = in.read(buf)) != -1) {
      Disk.check(out.size() + n <= max, "Image exceeds preview limit");
      out.write(buf, 0, n);
    }
    return out.toByteArray();
  }

  private static short leShort(byte[] b, int o) {
    return (short) ((b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8));
  }

  private static int leInt(byte[] b, int o) {
    return (b[o] & 0xFF)
        | ((b[o + 1] & 0xFF) << 8)
        | ((b[o + 2] & 0xFF) << 16)
        | ((b[o + 3] & 0xFF) << 24);
  }

  private static void putLeInt(byte[] b, int o, int v) {
    b[o] = (byte) (v & 0xFF);
    b[o + 1] = (byte) ((v >>> 8) & 0xFF);
    b[o + 2] = (byte) ((v >>> 16) & 0xFF);
    b[o + 3] = (byte) ((v >>> 24) & 0xFF);
  }

  private static short beShort(byte[] b, int o) {
    return (short) (((b[o] & 0xFF) << 8) | (b[o + 1] & 0xFF));
  }

  private static int beInt(byte[] b, int o) {
    return ((b[o] & 0xFF) << 24)
        | ((b[o + 1] & 0xFF) << 16)
        | ((b[o + 2] & 0xFF) << 8)
        | (b[o + 3] & 0xFF);
  }
}
