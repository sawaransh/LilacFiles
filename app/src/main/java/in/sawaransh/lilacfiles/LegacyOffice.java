package in.sawaransh.lilacfiles;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.TextUtils;
import android.util.Base64;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Pure-Java visual HTML previewers for legacy Microsoft Office OLE2 Compound Files (.doc, .xls, .ppt),
 * Rich Text Format (.rtf), and delimited spreadsheets (.csv, .tsv). Zero external dependencies.
 */
final class LegacyOffice {
  static final int KIND_DOC = 0, KIND_SHEET = 1, KIND_SLIDE = 2;

  static final class Page {
    final String title;
    final String bodyHtml;
    final int kind;

    Page(String title, String bodyHtml, int kind) {
      this.title = title;
      this.bodyHtml = bodyHtml;
      this.kind = kind;
    }
  }

  private static final byte[] OLE_MAGIC = {
    (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1
  };

  static boolean isOle2(byte[] head, int len) {
    if (len < 8) return false;
    for (int i = 0; i < 8; i++) if (head[i] != OLE_MAGIC[i]) return false;
    return true;
  }

  /** Fast OLE2 stream-name sniffer for FileTypeDetector ("doc", "xls", "ppt", "msg", or "ole"). */
  static String sniffOle2(File file) {
    try (InputStream in = new FileInputStream(file)) {
      byte[] data = readBounded(in, 16 * 1024 * 1024);
      if (!isOle2(data, data.length)) return null;
      Cfb cfb = new Cfb(data, true);
      if (cfb.entries.containsKey("worddocument")) return "doc";
      if (cfb.entries.containsKey("workbook") || cfb.entries.containsKey("book")) return "xls";
      if (cfb.entries.containsKey("powerpoint document")) return "ppt";
      for (String k : cfb.entries.keySet()) if (k.startsWith("__substg1.0_")) return "msg";
      return "ole";
    } catch (Exception e) {
      return null;
    }
  }

  static List<Page> parse(InputStream input, String ext, boolean dark) throws IOException {
    byte[] raw = readBounded(input, 48 * 1024 * 1024);
    Disk.check(raw.length > 0, "Empty document");
    if (isOle2(raw, raw.length)) return parseOle2(raw, ext, dark);
    if (startsAscii(raw, "{\\rtf")) return Collections.singletonList(parseRtf(raw, dark));
    if (ext.equals("csv") || ext.equals("tsv")) {
      return Collections.singletonList(parseDelimited(raw, ext.equals("tsv") ? '\t' : 0, dark));
    }
    // Note: some legacy ".xls" or ".doc" exports are actually HTML/XML or TSV disguised with .xls/.doc!
    String head =
        new String(raw, 0, Math.min(raw.length, 512), StandardCharsets.UTF_8)
            .trim()
            .toLowerCase(Locale.ROOT);
    if (head.startsWith("{\\rtf")) return Collections.singletonList(parseRtf(raw, dark));
    if (ext.matches("xls|xlt") && looksText(raw)) {
      return Collections.singletonList(parseDelimited(raw, '\t', dark));
    }
    if (looksText(raw)) {
      String txt = decodeText(raw);
      return Collections.singletonList(
          new Page(
              "Document",
              "<main class='doc'><p>" + esc(txt).replace("\n", "</p><p>") + "</p></main>",
              KIND_DOC));
    }
    throw new IOException("Unsupported legacy document format");
  }

  // ==================== OLE2 Compound File Binary Reader ====================

  private static final class DirEntry {
    final String name;
    final int type;
    final int startSector;
    final long size;

    DirEntry(String name, int type, int startSector, long size) {
      this.name = name;
      this.type = type;
      this.startSector = startSector;
      this.size = size;
    }
  }

  private static final class Cfb {
    final byte[] data;
    final int sectorSize;
    final int miniSectorSize;
    final int miniCutoff;
    final int[] fat;
    int[] miniFat;
    byte[] miniStream;
    final Map<String, DirEntry> entries = new LinkedHashMap<>();

    Cfb(byte[] data, boolean namesOnly) throws IOException {
      this.data = data;
      Disk.check(data.length >= 512 && isOle2(data, data.length), "Not an OLE2 document");
      ByteBuffer hdr = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
      int sectorShift = hdr.getShort(0x1E) & 0xFFFF;
      int miniShift = hdr.getShort(0x20) & 0xFFFF;
      Disk.check(
          (sectorShift == 9 || sectorShift == 12) && miniShift == 6,
          "Unsupported OLE2 sector size");
      sectorSize = 1 << sectorShift;
      miniSectorSize = 1 << miniShift;
      int firstDirSector = hdr.getInt(0x30);
      miniCutoff = hdr.getInt(0x38);
      int firstMiniFatSector = hdr.getInt(0x3C);
      int numMiniFatSectors = hdr.getInt(0x40);
      int firstDifatSector = hdr.getInt(0x44);
      int numDifatSectors = hdr.getInt(0x48);

      List<Integer> fatSectors = new ArrayList<>();
      for (int i = 0; i < 109; i++) {
        int s = hdr.getInt(0x4C + i * 4);
        if (s >= 0) fatSectors.add(s);
      }
      int difat = firstDifatSector;
      int guard = 0;
      while (difat >= 0 && guard++ < Math.min(numDifatSectors + 4, 2048)) {
        int off = sectorOffset(difat);
        if (off < 0) break;
        int slots = sectorSize / 4 - 1;
        for (int i = 0; i < slots; i++) {
          int s = leInt(data, off + i * 4);
          if (s >= 0) fatSectors.add(s);
        }
        difat = leInt(data, off + slots * 4);
      }

      int intsPerSector = sectorSize / 4;
      fat = new int[fatSectors.size() * intsPerSector];
      Arrays.fill(fat, -1);
      for (int i = 0; i < fatSectors.size(); i++) {
        int off = sectorOffset(fatSectors.get(i));
        if (off < 0) continue;
        for (int j = 0; j < intsPerSector; j++) {
          fat[i * intsPerSector + j] = leInt(data, off + j * 4);
        }
      }

      byte[] dirBytes = readChain(firstDirSector, 8 * 1024 * 1024);
      DirEntry root = null;
      for (int off = 0; off + 128 <= dirBytes.length; off += 128) {
        int nameBytes = leShort(dirBytes, off + 64) & 0xFFFF;
        int type = dirBytes[off + 66] & 0xFF;
        if (type == 0 || nameBytes < 2 || nameBytes > 64) continue;
        String name =
            new String(dirBytes, off, nameBytes - 2, StandardCharsets.UTF_16LE).trim();
        int start = leInt(dirBytes, off + 116);
        long sz =
            sectorSize == 512
                ? (leInt(dirBytes, off + 120) & 0xFFFFFFFFL)
                : leLong(dirBytes, off + 120);
        DirEntry e = new DirEntry(name, type, start, sz);
        if (type == 5 && root == null) root = e;
        else entries.putIfAbsent(name.toLowerCase(Locale.ROOT), e);
      }

      if (!namesOnly && root != null && firstMiniFatSector >= 0 && numMiniFatSectors > 0) {
        byte[] mfBytes = readChain(firstMiniFatSector, 4 * 1024 * 1024);
        miniFat = new int[mfBytes.length / 4];
        for (int i = 0; i < miniFat.length; i++) miniFat[i] = leInt(mfBytes, i * 4);
        if (root.startSector >= 0 && root.size > 0) {
          miniStream = readChain(root.startSector, (int) Math.min(root.size, 32 * 1024 * 1024));
        }
      }
    }

    private int sectorOffset(int sector) {
      long off = (sector + 1L) * sectorSize;
      return sector >= 0 && off + sectorSize <= data.length ? (int) off : -1;
    }

    private byte[] readChain(int startSector, int maxBytes) throws IOException {
      if (startSector < 0) return new byte[0];
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      BitSet seen = new BitSet();
      int cur = startSector;
      while (cur >= 0 && cur < fat.length && !seen.get(cur)) {
        seen.set(cur);
        int off = sectorOffset(cur);
        if (off < 0) break;
        int take = Math.min(sectorSize, maxBytes - out.size());
        if (take <= 0) break;
        out.write(data, off, take);
        if (out.size() >= maxBytes) break;
        cur = fat[cur];
      }
      return out.toByteArray();
    }

    byte[] stream(String lowerName) throws IOException {
      DirEntry e = entries.get(lowerName);
      if (e == null || e.size <= 0) return null;
      int target = (int) Math.min(e.size, 32 * 1024 * 1024);
      if (e.size < miniCutoff && miniStream != null && miniFat != null) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(target);
        BitSet seen = new BitSet();
        int cur = e.startSector;
        while (cur >= 0 && cur < miniFat.length && !seen.get(cur) && out.size() < target) {
          seen.set(cur);
          int off = cur * miniSectorSize;
          if (off + miniSectorSize > miniStream.length) break;
          int take = Math.min(miniSectorSize, target - out.size());
          out.write(miniStream, off, take);
          cur = miniFat[cur];
        }
        return out.toByteArray();
      }
      byte[] raw = readChain(e.startSector, target);
      return raw.length == target ? raw : Arrays.copyOf(raw, Math.min(raw.length, target));
    }
  }

  private static List<Page> parseOle2(byte[] raw, String ext, boolean dark) throws IOException {
    Cfb cfb = new Cfb(raw, false);
    if (cfb.entries.containsKey("workbook") || cfb.entries.containsKey("book")) {
      byte[] wb = cfb.stream("workbook");
      if (wb == null) wb = cfb.stream("book");
      Disk.check(wb != null, "Workbook stream missing");
      return parseXls(wb);
    }
    if (cfb.entries.containsKey("powerpoint document")) {
      return parsePpt(cfb.stream("powerpoint document"), cfb.stream("pictures"));
    }
    if (cfb.entries.containsKey("worddocument")) {
      return Collections.singletonList(parseDoc(cfb));
    }
    throw new IOException("Unrecognized OLE2 container");
  }

  // ==================== Legacy Word (.doc) ====================

  private static Page parseDoc(Cfb cfb) throws IOException {
    byte[] word = cfb.stream("worddocument");
    Disk.check(word != null && word.length >= 64, "Invalid Word stream");
    String text = extractDocPieceTable(cfb, word);
    if (text == null || text.trim().isEmpty()) text = extractDocFallback(word);
    Disk.check(!text.trim().isEmpty(), "No readable text found in .doc file");

    StringBuilder html = new StringBuilder("<main class='doc'>");
    List<List<String>> tableRows = new ArrayList<>();
    List<String> currentCells = new ArrayList<>();
    StringBuilder para = new StringBuilder();
    boolean inFieldCode = false;

    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == 0x13) {
        inFieldCode = true;
        continue;
      }
      if (c == 0x14) {
        inFieldCode = false;
        continue;
      }
      if (c == 0x15) {
        inFieldCode = false;
        continue;
      }
      if (inFieldCode) continue;

      if (c == 0x07) {
        // Word table cell / row terminator
        String cell = para.toString().trim();
        para.setLength(0);
        if (i + 1 < text.length() && text.charAt(i + 1) == 0x07) {
          if (!cell.isEmpty() || !currentCells.isEmpty()) currentCells.add(cell);
          if (!currentCells.isEmpty()) tableRows.add(new ArrayList<>(currentCells));
          currentCells.clear();
          i++;
        } else {
          currentCells.add(cell);
        }
        continue;
      }

      if (!currentCells.isEmpty() && (c == '\r' || c == '\n')) {
        // End of row in some Word 97 tables
        if (para.length() > 0) {
          para.append(' ');
          continue;
        }
      }

      if (c == '\r' || c == '\n' || c == 0x0C) {
        if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
        if (!tableRows.isEmpty()) {
          flushDocTable(html, tableRows);
          tableRows.clear();
        }
        flushDocParagraph(html, para);
        if (c == 0x0C) html.append("<hr class='page-break'>");
      } else if (c == 0x0B) {
        para.append('\n');
      } else if (c == '\t') {
        para.append("    ");
      } else if (c >= 0x20) {
        para.append(c);
      }
    }
    if (!currentCells.isEmpty()) tableRows.add(currentCells);
    if (!tableRows.isEmpty()) flushDocTable(html, tableRows);
    flushDocParagraph(html, para);
    html.append("</main>");
    return new Page("Document", html.toString(), KIND_DOC);
  }

  private static void flushDocParagraph(StringBuilder html, StringBuilder para) {
    String p = para.toString().trim();
    para.setLength(0);
    if (p.isEmpty()) return;
    boolean heading = p.length() < 90 && !p.endsWith(".") && Character.isUpperCase(p.charAt(0)) && !p.contains("  ");
    if (heading && p.equals(p.toUpperCase(Locale.ROOT)) && p.length() >= 3) {
      html.append("<h2>").append(esc(p)).append("</h2>");
    } else {
      html.append("<p>").append(esc(p).replace("\n", "<br>")).append("</p>");
    }
  }

  private static void flushDocTable(StringBuilder html, List<List<String>> rows) {
    int cols = 1;
    for (List<String> r : rows) cols = Math.max(cols, r.size());
    html.append("<div class='table-wrap'><table>");
    for (List<String> r : rows) {
      html.append("<tr>");
      for (int c = 0; c < cols; c++) {
        html.append("<td>").append(c < r.size() ? esc(r.get(c)) : "").append("</td>");
      }
      html.append("</tr>");
    }
    html.append("</table></div>");
  }

  private static String extractDocPieceTable(Cfb cfb, byte[] word) {
    try {
      int flags = leShort(word, 0x0A) & 0xFFFF;
      if ((flags & 0x0100) != 0) return null; // Encrypted Word document
      String tblName = (flags & 0x0200) != 0 ? "1table" : "0table";
      byte[] tbl = cfb.stream(tblName);
      if (tbl == null || word.length < 0x01AA) return null;
      int fcClx = leInt(word, 0x01A2);
      int lcbClx = leInt(word, 0x01A6);
      if (fcClx < 0 || lcbClx <= 0 || fcClx + lcbClx > tbl.length) return null;

      int pos = fcClx;
      int end = fcClx + lcbClx;
      while (pos < end && (tbl[pos] & 0xFF) == 0x01) {
        if (pos + 3 > end) return null;
        int cbGrpprl = leShort(tbl, pos + 1) & 0xFFFF;
        pos += 3 + cbGrpprl;
      }
      if (pos + 5 > end || (tbl[pos] & 0xFF) != 0x02) return null;
      int plcLen = leInt(tbl, pos + 1);
      pos += 5;
      if (plcLen < 16 || pos + plcLen > end) return null;

      // PlcPcd: (n + 1) 4-byte CPs followed by n 8-byte PCDs => 4*(n+1) + 8*n = plcLen => 12*n = plcLen - 4
      int n = (plcLen - 4) / 12;
      if (n <= 0 || n > 100000) return null;
      int pcdBase = pos + (n + 1) * 4;
      Charset cp1252 = charsetOrLatin1("windows-1252");
      StringBuilder sb = new StringBuilder();
      int ccpText = leInt(word, 0x004C);
      if (ccpText <= 0) ccpText = Integer.MAX_VALUE;

      for (int i = 0; i < n && sb.length() < ccpText && sb.length() < 2_000_000; i++) {
        int cpStart = leInt(tbl, pos + i * 4);
        int cpEnd = leInt(tbl, pos + (i + 1) * 4);
        int chars = cpEnd - cpStart;
        if (chars <= 0 || chars > 2_000_000) continue;
        if (cpStart >= ccpText) break;
        chars = Math.min(chars, ccpText - cpStart);

        int fcRaw = leInt(tbl, pcdBase + i * 8 + 2);
        boolean compressed = (fcRaw & 0x40000000) != 0;
        int fc = fcRaw & 0x3FFFFFFF;
        if (compressed) {
          int byteOff = fc / 2;
          int byteLen = Math.min(chars, word.length - byteOff);
          if (byteOff >= 0 && byteLen > 0) {
            sb.append(new String(word, byteOff, byteLen, cp1252));
          }
        } else {
          int byteLen = Math.min(chars * 2, word.length - fc);
          if (fc >= 0 && byteLen > 1) {
            sb.append(new String(word, fc, byteLen & ~1, StandardCharsets.UTF_16LE));
          }
        }
      }
      return sb.toString();
    } catch (Exception e) {
      return null;
    }
  }

  private static String extractDocFallback(byte[] word) {
    int fcMin = word.length >= 0x20 ? leInt(word, 0x18) : 512;
    int fcMac = word.length >= 0x20 ? leInt(word, 0x1C) : word.length;
    if (fcMin < 256 || fcMin >= word.length) fcMin = Math.min(512, word.length);
    if (fcMac <= fcMin || fcMac > word.length) fcMac = word.length;
    int len = Math.min(fcMac - fcMin, 2 * 1024 * 1024);
    int nulls = 0;
    for (int i = fcMin; i < fcMin + Math.min(len, 2048); i++) if (word[i] == 0) nulls++;
    if (nulls > Math.min(len, 2048) / 4) {
      return new String(word, fcMin, len & ~1, StandardCharsets.UTF_16LE);
    }
    return new String(word, fcMin, len, charsetOrLatin1("windows-1252"));
  }

  // ==================== Legacy Excel (.xls BIFF8 / BIFF5) ====================

  private static final class BiffSheet {
    final String name;
    final int offset;
    final int hidden;

    BiffSheet(String name, int offset, int hidden) {
      this.name = name;
      this.offset = offset;
      this.hidden = hidden;
    }
  }

  private static List<Page> parseXls(byte[] wb) throws IOException {
    List<BiffSheet> sheets = new ArrayList<>();
    List<String> sst = new ArrayList<>();
    int pos = 0;
    boolean biff8 = true;
    // First pass: workbook globals (BOF version, BOUNDSHEETs, SST + CONTINUEs)
    while (pos + 4 <= wb.length) {
      int id = leShort(wb, pos) & 0xFFFF;
      int len = leShort(wb, pos + 2) & 0xFFFF;
      pos += 4;
      if (pos + len > wb.length) break;
      if (id == 0x0809 && len >= 4) {
        int ver = leShort(wb, pos) & 0xFFFF;
        int dt = leShort(wb, pos + 2) & 0xFFFF;
        if (dt == 0x0005) biff8 = ver >= 0x0600;
        else if (!sheets.isEmpty()) break; // Reached first worksheet BOF
      } else if (id == 0x0085 && len >= 7) {
        int bofOff = leInt(wb, pos);
        int hs = wb[pos + 4] & 0x03;
        int sheetType = wb[pos + 5] & 0xFF;
        if (sheetType == 0) { // Worksheet
          String name;
          if (biff8 && pos + 8 <= wb.length) {
            int cch = wb[pos + 6] & 0xFF;
            boolean wide = (wb[pos + 7] & 0x01) != 0;
            int bytes = wide ? cch * 2 : cch;
            name =
                pos + 8 + bytes <= wb.length
                    ? new String(
                        wb,
                        pos + 8,
                        bytes,
                        wide ? StandardCharsets.UTF_16LE : StandardCharsets.ISO_8859_1)
                    : "Sheet " + (sheets.size() + 1);
          } else {
            int cch = wb[pos + 6] & 0xFF;
            name =
                pos + 7 + cch <= wb.length
                    ? new String(wb, pos + 7, cch, charsetOrLatin1("windows-1252"))
                    : "Sheet " + (sheets.size() + 1);
          }
          sheets.add(new BiffSheet(name, bofOff, hs));
        }
      } else if (id == 0x00FC) {
        // SST can span multiple CONTINUE (0x003C) records
        List<byte[]> chunks = new ArrayList<>();
        chunks.add(Arrays.copyOfRange(wb, pos, pos + len));
        int nextPos = pos + len;
        while (nextPos + 4 <= wb.length && (leShort(wb, nextPos) & 0xFFFF) == 0x003C) {
          int cLen = leShort(wb, nextPos + 2) & 0xFFFF;
          nextPos += 4;
          if (nextPos + cLen > wb.length) break;
          chunks.add(Arrays.copyOfRange(wb, nextPos, nextPos + cLen));
          nextPos += cLen;
        }
        parseSst(chunks, sst);
        pos = nextPos;
        continue;
      } else if (id == 0x000A) {
        break; // EOF of workbook globals
      }
      pos += len;
    }

    if (sheets.isEmpty()) sheets.add(new BiffSheet("Sheet 1", 0, 0));
    List<Page> pages = new ArrayList<>();
    for (BiffSheet s : sheets) {
      if (s.hidden != 0 && sheets.size() > 1) continue;
      Page p = parseXlsWorksheet(wb, s.offset, s.name, sst, biff8);
      if (p != null) pages.add(p);
    }
    Disk.check(!pages.isEmpty(), "No readable worksheets in .xls file");
    return pages;
  }

  private static void parseSst(List<byte[]> chunks, List<String> sst) {
    if (chunks.isEmpty() || chunks.get(0).length < 8) return;
    int unique = leInt(chunks.get(0), 4);
    if (unique <= 0) return;
    unique = Math.min(unique, 200000);
    int chunkIdx = 0;
    int off = 8;
    for (int i = 0; i < unique && chunkIdx < chunks.size(); i++) {
      byte[] cur = chunks.get(chunkIdx);
      if (off + 3 > cur.length) {
        chunkIdx++;
        off = 0;
        if (chunkIdx >= chunks.size()) break;
        cur = chunks.get(chunkIdx);
        if (cur.length < 3) break;
      }
      int cch = leShort(cur, off) & 0xFFFF;
      int flags = cur[off + 2] & 0xFF;
      off += 3;
      boolean wide = (flags & 0x01) != 0;
      boolean ext = (flags & 0x04) != 0;
      boolean rich = (flags & 0x08) != 0;
      int richRuns = 0;
      int extSize = 0;
      if (rich) {
        if (off + 2 <= cur.length) {
          richRuns = leShort(cur, off) & 0xFFFF;
          off += 2;
        }
      }
      if (ext) {
        if (off + 4 <= cur.length) {
          extSize = leInt(cur, off);
          off += 4;
        }
      }
      StringBuilder sb = new StringBuilder(cch);
      int rem = cch;
      while (rem > 0 && chunkIdx < chunks.size()) {
        cur = chunks.get(chunkIdx);
        if (off >= cur.length) {
          chunkIdx++;
          off = 0;
          if (chunkIdx >= chunks.size()) break;
          cur = chunks.get(chunkIdx);
          if (cur.length == 0) break;
          // First byte of CONTINUE inside string characters specifies new wide flag!
          wide = (cur[0] & 0x01) != 0;
          off = 1;
        }
        int step = wide ? 2 : 1;
        int availChars = (cur.length - off) / step;
        int take = Math.min(rem, availChars);
        if (take <= 0) {
          chunkIdx++;
          off = 0;
          continue;
        }
        sb.append(
            new String(
                cur,
                off,
                take * step,
                wide ? StandardCharsets.UTF_16LE : StandardCharsets.ISO_8859_1));
        off += take * step;
        rem -= take;
      }
      sst.add(sb.toString());
      // Skip rich text formatting runs + phonetic extension bytes across CONTINUEs
      int skip = richRuns * 4 + Math.max(0, extSize);
      while (skip > 0 && chunkIdx < chunks.size()) {
        cur = chunks.get(chunkIdx);
        int avail = cur.length - off;
        if (avail >= skip) {
          off += skip;
          skip = 0;
        } else {
          skip -= Math.max(0, avail);
          chunkIdx++;
          off = 0;
        }
      }
    }
  }

  private static Page parseXlsWorksheet(
      byte[] wb, int startOff, String title, List<String> sst, boolean biff8) throws IOException {
    if (startOff < 0 || startOff + 4 > wb.length) return null;
    Map<Integer, Map<Integer, String>> grid = new TreeMap<>();
    Map<String, String> merges = new HashMap<>();
    int maxRow = 0, maxCol = 0;
    int pos = startOff;
    int bofDepth = 0;
    int lastFormulaRow = -1, lastFormulaCol = -1;
    Charset cp1252 = charsetOrLatin1("windows-1252");

    while (pos + 4 <= wb.length) {
      int id = leShort(wb, pos) & 0xFFFF;
      int len = leShort(wb, pos + 2) & 0xFFFF;
      pos += 4;
      if (pos + len > wb.length) break;

      if (id == 0x0809 || id == 0x0409 || id == 0x0209) {
        bofDepth++;
      } else if (id == 0x000A) {
        bofDepth--;
        if (bofDepth <= 0) break;
      } else if (bofDepth == 1) {
        switch (id) {
          case 0x00FD: // LABELSST
            if (len >= 10) {
              int r = leShort(wb, pos) & 0xFFFF;
              int c = leShort(wb, pos + 2) & 0xFFFF;
              int idx = leInt(wb, pos + 6);
              if (idx >= 0 && idx < sst.size()) putCell(grid, r, c, sst.get(idx));
              maxRow = Math.max(maxRow, r + 1);
              maxCol = Math.max(maxCol, c + 1);
            }
            break;
          case 0x0204: // LABEL
          case 0x00D6: // RSTRING
            if (len >= 8) {
              int r = leShort(wb, pos) & 0xFFFF;
              int c = leShort(wb, pos + 2) & 0xFFFF;
              int cch = leShort(wb, pos + 6) & 0xFFFF;
              String val;
              if (biff8 && len >= 9) {
                boolean wide = (wb[pos + 8] & 0x01) != 0;
                int bytes = Math.min(len - 9, wide ? cch * 2 : cch);
                val =
                    bytes > 0
                        ? new String(
                            wb,
                            pos + 9,
                            bytes,
                            wide ? StandardCharsets.UTF_16LE : StandardCharsets.ISO_8859_1)
                        : "";
              } else {
                int bytes = Math.min(len - 8, cch);
                val = bytes > 0 ? new String(wb, pos + 8, bytes, cp1252) : "";
              }
              putCell(grid, r, c, val);
              maxRow = Math.max(maxRow, r + 1);
              maxCol = Math.max(maxCol, c + 1);
            }
            break;
          case 0x0203: // NUMBER
            if (len >= 14) {
              int r = leShort(wb, pos) & 0xFFFF;
              int c = leShort(wb, pos + 2) & 0xFFFF;
              double v = Double.longBitsToDouble(leLong(wb, pos + 6));
              putCell(grid, r, c, fmtNum(v));
              maxRow = Math.max(maxRow, r + 1);
              maxCol = Math.max(maxCol, c + 1);
            }
            break;
          case 0x027E: // RK
            if (len >= 10) {
              int r = leShort(wb, pos) & 0xFFFF;
              int c = leShort(wb, pos + 2) & 0xFFFF;
              putCell(grid, r, c, fmtNum(decodeRk(leInt(wb, pos + 6))));
              maxRow = Math.max(maxRow, r + 1);
              maxCol = Math.max(maxCol, c + 1);
            }
            break;
          case 0x00BD: // MULRK
            if (len >= 10) {
              int r = leShort(wb, pos) & 0xFFFF;
              int firstCol = leShort(wb, pos + 2) & 0xFFFF;
              int lastCol = leShort(wb, pos + len - 2) & 0xFFFF;
              int count = Math.min(lastCol - firstCol + 1, (len - 6) / 6);
              for (int i = 0; i < count; i++) {
                double v = decodeRk(leInt(wb, pos + 4 + i * 6 + 2));
                putCell(grid, r, firstCol + i, fmtNum(v));
              }
              maxRow = Math.max(maxRow, r + 1);
              maxCol = Math.max(maxCol, firstCol + Math.max(0, count));
            }
            break;
          case 0x0205: // BOOLERR
            if (len >= 8) {
              int r = leShort(wb, pos) & 0xFFFF;
              int c = leShort(wb, pos + 2) & 0xFFFF;
              boolean isErr = (wb[pos + 7] & 0xFF) != 0;
              int b = wb[pos + 6] & 0xFF;
              putCell(grid, r, c, isErr ? "#ERR!" : (b != 0 ? "TRUE" : "FALSE"));
              maxRow = Math.max(maxRow, r + 1);
              maxCol = Math.max(maxCol, c + 1);
            }
            break;
          case 0x0006: // FORMULA
            if (len >= 14) {
              int r = leShort(wb, pos) & 0xFFFF;
              int c = leShort(wb, pos + 2) & 0xFFFF;
              lastFormulaRow = -1;
              if ((wb[pos + 12] & 0xFF) == 0xFF && (wb[pos + 13] & 0xFF) == 0xFF) {
                int kind = wb[pos + 6] & 0xFF;
                if (kind == 0) {
                  lastFormulaRow = r;
                  lastFormulaCol = c;
                } else if (kind == 1) {
                  putCell(grid, r, c, wb[pos + 8] != 0 ? "TRUE" : "FALSE");
                } else if (kind == 2) {
                  putCell(grid, r, c, "#ERR!");
                }
              } else {
                double v = Double.longBitsToDouble(leLong(wb, pos + 6));
                putCell(grid, r, c, fmtNum(v));
              }
              maxRow = Math.max(maxRow, r + 1);
              maxCol = Math.max(maxCol, c + 1);
            }
            break;
          case 0x0207: // STRING (cached string result of preceding FORMULA)
            if (lastFormulaRow >= 0 && len >= 3) {
              int cch = leShort(wb, pos) & 0xFFFF;
              boolean wide = biff8 && (wb[pos + 2] & 0x01) != 0;
              int off = biff8 ? 3 : 2;
              int bytes = Math.min(len - off, wide ? cch * 2 : cch);
              if (bytes > 0) {
                putCell(
                    grid,
                    lastFormulaRow,
                    lastFormulaCol,
                    new String(
                        wb,
                        pos + off,
                        bytes,
                        wide ? StandardCharsets.UTF_16LE : cp1252));
              }
              lastFormulaRow = -1;
            }
            break;
          case 0x00E5: // MERGECELLS
            if (len >= 2) {
              int count = leShort(wb, pos) & 0xFFFF;
              for (int i = 0; i < count && 2 + (i + 1) * 8 <= len; i++) {
                int base = pos + 2 + i * 8;
                int r1 = leShort(wb, base) & 0xFFFF;
                int r2 = leShort(wb, base + 2) & 0xFFFF;
                int c1 = leShort(wb, base + 4) & 0xFFFF;
                int c2 = leShort(wb, base + 6) & 0xFFFF;
                if (r2 >= r1 && c2 >= c1 && (r2 - r1 + 1) * (c2 - c1 + 1) <= 1024) {
                  for (int r = r1; r <= r2; r++) {
                    for (int c = c1; c <= c2; c++) merges.put(r + ":" + c, "");
                  }
                  merges.put(
                      r1 + ":" + c1,
                      " colspan=" + (c2 - c1 + 1) + " rowspan=" + (r2 - r1 + 1));
                }
              }
            }
            break;
        }
      }
      pos += len;
    }

    return new Page(title, renderGridHtml(grid, merges, maxRow, maxCol), KIND_SHEET);
  }

  private static void putCell(
      Map<Integer, Map<Integer, String>> grid, int r, int c, String val) {
    if (r < 0 || c < 0 || r >= 50000 || c >= 256) return;
    grid.computeIfAbsent(r, k -> new HashMap<>()).put(c, val);
  }

  private static double decodeRk(int rk) {
    double v;
    if ((rk & 0x02) != 0) {
      v = rk >> 2;
    } else {
      v = Double.longBitsToDouble(((long) (rk & ~3)) << 32);
    }
    return (rk & 0x01) != 0 ? v / 100.0 : v;
  }

  private static String fmtNum(double v) {
    if (Double.isNaN(v) || Double.isInfinite(v)) return String.valueOf(v);
    if (v == Math.rint(v) && Math.abs(v) < 1e15) return Long.toString((long) v);
    String s = String.format(Locale.US, "%.6f", v);
    int dot = s.indexOf('.');
    if (dot > 0) {
      int end = s.length();
      while (end > dot + 1 && s.charAt(end - 1) == '0') end--;
      if (end == dot + 1) end = dot;
      s = s.substring(0, end);
    }
    return s;
  }

  static String renderGridHtml(
      Map<Integer, Map<Integer, String>> grid,
      Map<String, String> merges,
      int maxRow,
      int maxCol) {
    int rows = Math.min(Math.max(1, maxRow), 2500);
    int cols = Math.min(Math.max(1, maxCol), 128);
    StringBuilder out = new StringBuilder();
    out.append("<table class='sheet'><thead><tr><th></th>");
    for (int c = 0; c < cols; c++) out.append("<th>").append(colLabel(c + 1)).append("</th>");
    out.append("</tr></thead><tbody>");
    for (int r = 0; r < rows; r++) {
      Map<Integer, String> row = grid.get(r);
      out.append("<tr><th>").append(r + 1).append("</th>");
      for (int c = 0; c < cols; c++) {
        String span = merges == null ? null : merges.get(r + ":" + c);
        if ("".equals(span)) continue;
        String val = row == null ? null : row.get(c);
        boolean num = isNumericText(val);
        out.append("<td")
            .append(span == null ? "" : span)
            .append(num ? " class='num'>" : ">")
            .append(val == null ? "" : esc(val))
            .append("</td>");
      }
      out.append("</tr>");
    }
    out.append("</tbody></table>");
    if (maxRow > rows || maxCol > cols) {
      out.append("<div class='sheet-note'>Showing ")
          .append(rows)
          .append(" of ")
          .append(maxRow)
          .append(" rows</div>");
    }
    return out.toString();
  }

  private static boolean isNumericText(String s) {
    if (s == null || s.isEmpty()) return false;
    int start = (s.charAt(0) == '-' || s.charAt(0) == '+') ? 1 : 0;
    if (start == s.length()) return false;
    boolean digit = false;
    for (int i = start; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (ch >= '0' && ch <= '9') digit = true;
      else if (ch != '.' && ch != ',' && ch != '%') return false;
    }
    return digit;
  }

  static String colLabel(int col) {
    StringBuilder sb = new StringBuilder();
    while (col > 0) {
      col--;
      sb.insert(0, (char) ('A' + (col % 26)));
      col /= 26;
    }
    return sb.toString();
  }

  // ==================== Legacy PowerPoint (.ppt) ====================

  private static final class SlideDraft {
    String title = "";
    final List<String> lines = new ArrayList<>();
    String imageDataUri;
  }

  private static List<Page> parsePpt(byte[] doc, byte[] pics) throws IOException {
    Disk.check(doc != null && doc.length >= 8, "PowerPoint stream missing");
    List<String> blips = extractPptPictures(pics);
    List<SlideDraft> slides = new ArrayList<>();
    // Parse both SlideListWithText (0x0FF0) and individual Slide (0x03EE) containers
    collectPptRecords(doc, 0, doc.length, slides, null);
    if (slides.isEmpty()) {
      SlideDraft single = new SlideDraft();
      collectAllPptText(doc, 0, doc.length, single);
      if (!single.title.isEmpty() || !single.lines.isEmpty()) slides.add(single);
    }
    // Distribute extracted picture BLIPs across slides if available and not exceeding slide count
    if (!blips.isEmpty() && slides.isEmpty()) {
      for (int i = 0; i < blips.size(); i++) {
        SlideDraft d = new SlideDraft();
        d.imageDataUri = blips.get(i);
        slides.add(d);
      }
    } else if (blips.size() == slides.size()) {
      for (int i = 0; i < slides.size(); i++) slides.get(i).imageDataUri = blips.get(i);
    }

    Disk.check(!slides.isEmpty(), "No readable slides in .ppt file");
    List<Page> pages = new ArrayList<>(slides.size());
    for (int i = 0; i < slides.size(); i++) {
      SlideDraft s = slides.get(i);
      StringBuilder html = new StringBuilder();
      html.append(
          "<div class='slide-stage'><main class='legacy-slide' style='width:960px;min-height:540px'>");
      if (!s.title.isEmpty()) {
        html.append("<h1>").append(esc(s.title)).append("</h1>");
      }
      if (s.imageDataUri != null) {
        html.append("<img class='slide-img' src='").append(s.imageDataUri).append("'>");
      }
      if (!s.lines.isEmpty()) {
        html.append("<ul>");
        for (String line : s.lines) {
          html.append("<li>").append(esc(line)).append("</li>");
        }
        html.append("</ul>");
      }
      if (s.title.isEmpty() && s.lines.isEmpty() && s.imageDataUri == null) {
        html.append("<p class='muted'>Slide ").append(i + 1).append("</p>");
      }
      html.append("</main></div>");
      String label = s.title.isEmpty() ? "Slide " + (i + 1) : "Slide " + (i + 1) + " · " + s.title;
      if (label.length() > 48) label = label.substring(0, 47) + "…";
      pages.add(new Page(label, html.toString(), KIND_SLIDE));
    }
    return pages;
  }

  private static void collectPptRecords(
      byte[] buf, int start, int end, List<SlideDraft> slides, SlideDraft active) {
    int pos = start;
    int textKind = -1;
    Charset cp1252 = charsetOrLatin1("windows-1252");
    while (pos + 8 <= end) {
      int verInst = leShort(buf, pos) & 0xFFFF;
      int recVer = verInst & 0x0F;
      int recInst = verInst >>> 4;
      int recType = leShort(buf, pos + 2) & 0xFFFF;
      long recLenL = leInt(buf, pos + 4) & 0xFFFFFFFFL;
      pos += 8;
      if (recLenL > end - pos) break;
      int recLen = (int) recLenL;

      if (recType == 0x0FF0 && recVer == 0x0F) {
        // SlideListWithText: instance 0 is slides (1 is masters, 2 is notes)
        if (recInst == 0) {
          parseSlideListWithText(buf, pos, pos + recLen, slides, cp1252);
        }
      } else if (recType == 0x03EE && recVer == 0x0F) {
        // Slide container (used when text is stored directly on shapes rather than SlideListWithText)
        SlideDraft d = new SlideDraft();
        collectAllPptText(buf, pos, pos + recLen, d);
        if (!d.title.isEmpty() || !d.lines.isEmpty()) {
          // Avoid duplicating if SlideListWithText already captured identical title
          boolean dup = false;
          for (SlideDraft existing : slides) {
            if (!d.title.isEmpty() && d.title.equals(existing.title)) {
              dup = true;
              break;
            }
          }
          if (!dup) slides.add(d);
        }
      } else if (recVer == 0x0F && recType != 0x03F8) {
        // Recurse into Document / Main containers (skip MainMaster 0x03F8)
        collectPptRecords(buf, pos, pos + recLen, slides, active);
      } else if (active != null) {
        if (recType == 0x0F9F && recLen >= 4) textKind = leInt(buf, pos);
        else if (recType == 0x0FA0)
          addPptText(active, new String(buf, pos, recLen & ~1, StandardCharsets.UTF_16LE), textKind);
        else if (recType == 0x0FA8)
          addPptText(active, new String(buf, pos, recLen, cp1252), textKind);
      }
      pos += recLen;
    }
  }

  private static void parseSlideListWithText(
      byte[] buf, int start, int end, List<SlideDraft> slides, Charset cp1252) {
    int pos = start;
    SlideDraft cur = null;
    int textKind = -1;
    while (pos + 8 <= end) {
      int recType = leShort(buf, pos + 2) & 0xFFFF;
      long recLenL = leInt(buf, pos + 4) & 0xFFFFFFFFL;
      pos += 8;
      if (recLenL > end - pos) break;
      int recLen = (int) recLenL;
      if (recType == 0x03F3) { // SlidePersistAtom starts a new slide entry
        cur = new SlideDraft();
        slides.add(cur);
        textKind = -1;
      } else if (cur != null) {
        if (recType == 0x0F9F && recLen >= 4) {
          textKind = leInt(buf, pos);
        } else if (recType == 0x0FA0) {
          addPptText(cur, new String(buf, pos, recLen & ~1, StandardCharsets.UTF_16LE), textKind);
        } else if (recType == 0x0FA8) {
          addPptText(cur, new String(buf, pos, recLen, cp1252), textKind);
        }
      }
      pos += recLen;
    }
  }

  private static void collectAllPptText(byte[] buf, int start, int end, SlideDraft out) {
    int pos = start;
    int textKind = -1;
    Charset cp1252 = charsetOrLatin1("windows-1252");
    while (pos + 8 <= end) {
      int verInst = leShort(buf, pos) & 0xFFFF;
      int recVer = verInst & 0x0F;
      int recType = leShort(buf, pos + 2) & 0xFFFF;
      long recLenL = leInt(buf, pos + 4) & 0xFFFFFFFFL;
      pos += 8;
      if (recLenL > end - pos) break;
      int recLen = (int) recLenL;
      if (recVer == 0x0F) {
        collectAllPptText(buf, pos, pos + recLen, out);
      } else if (recType == 0x0F9F && recLen >= 4) {
        textKind = leInt(buf, pos);
      } else if (recType == 0x0FA0) {
        addPptText(out, new String(buf, pos, recLen & ~1, StandardCharsets.UTF_16LE), textKind);
      } else if (recType == 0x0FA8) {
        addPptText(out, new String(buf, pos, recLen, cp1252), textKind);
      }
      pos += recLen;
    }
  }

  private static void addPptText(SlideDraft d, String raw, int textKind) {
    for (String part : raw.replace('\u000B', '\n').replace('\r', '\n').split("\n")) {
      String line = part.trim();
      if (line.isEmpty() || line.equals("*")) continue;
      boolean isTitle = (textKind == 0 || textKind == 6) && d.title.isEmpty();
      if (isTitle || (d.title.isEmpty() && d.lines.isEmpty() && line.length() <= 100)) {
        d.title = line;
      } else {
        d.lines.add(line);
      }
    }
  }

  private static List<String> extractPptPictures(byte[] pics) {
    List<String> out = new ArrayList<>();
    if (pics == null || pics.length < 25) return out;
    int pos = 0;
    int totalBytes = 0;
    while (pos + 8 <= pics.length && out.size() < 40 && totalBytes < 4 * 1024 * 1024) {
      int verInst = leShort(pics, pos) & 0xFFFF;
      int recInst = verInst >>> 4;
      int recType = leShort(pics, pos + 2) & 0xFFFF;
      long recLenL = leInt(pics, pos + 4) & 0xFFFFFFFFL;
      pos += 8;
      if (recLenL <= 17 || recLenL > pics.length - pos) break;
      int recLen = (int) recLenL;
      // OfficeArtBlipJPEG (0xF01D) or OfficeArtBlipPNG (0xF01E)
      if (recType == 0xF01D || recType == 0xF01E) {
        boolean twoUids = (recType == 0xF01D && (recInst == 0x46B || recInst == 0x6E3))
            || (recType == 0xF01E && recInst == 0x6E1);
        int hdr = (twoUids ? 32 : 16) + 1;
        if (recLen > hdr && recLen <= 6 * 1024 * 1024) {
          String uri = encodeScaledBitmap(pics, pos + hdr, recLen - hdr);
          if (uri != null) {
            out.add(uri);
            totalBytes += uri.length();
          }
        }
      }
      pos += recLen;
    }
    return out;
  }

  private static String encodeScaledBitmap(byte[] data, int off, int len) {
    try {
      BitmapFactory.Options o = new BitmapFactory.Options();
      o.inJustDecodeBounds = true;
      BitmapFactory.decodeByteArray(data, off, len, o);
      if (o.outWidth <= 0 || o.outHeight <= 0) return null;
      o.inJustDecodeBounds = false;
      o.inSampleSize = 1;
      while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 1280) o.inSampleSize *= 2;
      Bitmap bmp = BitmapFactory.decodeByteArray(data, off, len, o);
      if (bmp == null) return null;
      ByteArrayOutputStream bos = new ByteArrayOutputStream();
      boolean alpha = bmp.hasAlpha();
      try {
        bmp.compress(alpha ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 85, bos);
      } finally {
        bmp.recycle();
      }
      return "data:image/"
          + (alpha ? "png" : "jpeg")
          + ";base64,"
          + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
    } catch (Throwable t) {
      return null;
    }
  }

  // ==================== Rich Text Format (.rtf) ====================

  private static final class RtfState implements Cloneable {
    boolean bold, italic, underline, skip;
    int fontSize = 24; // half-points
    int uc = 1;
    String align = "left";

    @Override
    protected RtfState clone() {
      try {
        return (RtfState) super.clone();
      } catch (CloneNotSupportedException e) {
        return new RtfState();
      }
    }
  }

  private static Page parseRtf(byte[] raw, boolean dark) {
    String src = new String(raw, StandardCharsets.ISO_8859_1);
    Deque<RtfState> stack = new ArrayDeque<>();
    RtfState st = new RtfState();
    Charset ansi = charsetOrLatin1("windows-1252");

    StringBuilder html = new StringBuilder("<main class='doc'>");
    StringBuilder para = new StringBuilder();
    boolean spanOpen = false;
    RtfState activeSpan = new RtfState();

    int n = src.length();
    int i = 0;
    while (i < n && html.length() < 4 * 1024 * 1024) {
      char c = src.charAt(i);
      if (c == '{') {
        stack.push(st.clone());
        i++;
        if (i + 1 < n && src.charAt(i) == '\\' && src.charAt(i + 1) == '*') {
          st.skip = true;
          i += 2;
        }
      } else if (c == '}') {
        if (!stack.isEmpty()) st = stack.pop();
        i++;
      } else if (c == '\\') {
        i++;
        if (i >= n) break;
        char next = src.charAt(i);
        if (next == '\\' || next == '{' || next == '}') {
          if (!st.skip) {
            spanOpen = syncRtfSpan(para, spanOpen, activeSpan, st);
            para.append(esc(String.valueOf(next)));
          }
          i++;
        } else if (next == '\'') {
          // Hex byte escape \'hh
          if (i + 2 < n) {
            try {
              int b = Integer.parseInt(src.substring(i + 1, i + 3), 16);
              if (!st.skip) {
                spanOpen = syncRtfSpan(para, spanOpen, activeSpan, st);
                para.append(esc(new String(new byte[] {(byte) b}, ansi)));
              }
            } catch (NumberFormatException ignored) {
            }
            i += 3;
          } else i++;
        } else if (next == '~') {
          if (!st.skip) para.append("&nbsp;");
          i++;
        } else if (next == '_') {
          if (!st.skip) para.append('-');
          i++;
        } else if (next == '\r' || next == '\n') {
          if (!st.skip) {
            if (spanOpen) {
              para.append("</span>");
              spanOpen = false;
            }
            flushRtfPara(html, para, st.align);
          }
          i++;
        } else if (Character.isLetter(next)) {
          int start = i;
          while (i < n && Character.isLetter(src.charAt(i))) i++;
          String word = src.substring(start, i);
          boolean hasParam = false;
          int param = 0;
          int sign = 1;
          if (i < n && (src.charAt(i) == '-' || Character.isDigit(src.charAt(i)))) {
            hasParam = true;
            if (src.charAt(i) == '-') {
              sign = -1;
              i++;
            }
            int pStart = i;
            while (i < n && Character.isDigit(src.charAt(i))) i++;
            if (i > pStart) {
              try {
                param = sign * Integer.parseInt(src.substring(pStart, i));
              } catch (NumberFormatException ignored) {
              }
            }
          }
          if (i < n && src.charAt(i) == ' ') i++;

          switch (word) {
            case "fonttbl":
            case "colortbl":
            case "stylesheet":
            case "info":
            case "pict":
            case "object":
            case "header":
            case "footer":
              st.skip = true;
              break;
            case "ansicpg":
              if (hasParam && param > 0) ansi = charsetOrLatin1("windows-" + param);
              break;
            case "uc":
              if (hasParam && param >= 0 && param <= 8) st.uc = param;
              break;
            case "u":
              if (hasParam && !st.skip) {
                int code = param < 0 ? param + 65536 : param;
                spanOpen = syncRtfSpan(para, spanOpen, activeSpan, st);
                para.append(esc(String.valueOf((char) code)));
              }
              // Skip st.uc fallback ANSI characters
              for (int k = 0; k < st.uc && i < n; k++) {
                if (src.charAt(i) == '\\' && i + 3 < n && src.charAt(i + 1) == '\'') i += 4;
                else if (src.charAt(i) != '{' && src.charAt(i) != '}') i++;
              }
              break;
            case "b":
              st.bold = !hasParam || param != 0;
              break;
            case "i":
              st.italic = !hasParam || param != 0;
              break;
            case "ul":
              st.underline = !hasParam || param != 0;
              break;
            case "ulnone":
              st.underline = false;
              break;
            case "plain":
              st.bold = st.italic = st.underline = false;
              st.fontSize = 24;
              break;
            case "pard":
              st.align = "left";
              break;
            case "qc":
              st.align = "center";
              break;
            case "qr":
              st.align = "right";
              break;
            case "qj":
              st.align = "justify";
              break;
            case "ql":
              st.align = "left";
              break;
            case "fs":
              if (hasParam && param >= 10 && param <= 180) st.fontSize = param;
              break;
            case "par":
            case "sect":
            case "page":
              if (!st.skip) {
                if (spanOpen) {
                  para.append("</span>");
                  spanOpen = false;
                }
                flushRtfPara(html, para, st.align);
              }
              break;
            case "line":
              if (!st.skip) para.append("<br>");
              break;
            case "tab":
            case "cell":
              if (!st.skip) para.append("&emsp;");
              break;
            case "row":
              if (!st.skip) {
                if (spanOpen) {
                  para.append("</span>");
                  spanOpen = false;
                }
                flushRtfPara(html, para, st.align);
              }
              break;
            case "bullet":
              if (!st.skip) para.append("• ");
              break;
            case "endash":
              if (!st.skip) para.append("–");
              break;
            case "emdash":
              if (!st.skip) para.append("—");
              break;
            case "lquote":
              if (!st.skip) para.append("‘");
              break;
            case "rquote":
              if (!st.skip) para.append("’");
              break;
            case "ldblquote":
              if (!st.skip) para.append("“");
              break;
            case "rdblquote":
              if (!st.skip) para.append("”");
              break;
          }
        } else {
          i++;
        }
      } else if (c == '\r' || c == '\n') {
        i++;
      } else {
        if (!st.skip) {
          spanOpen = syncRtfSpan(para, spanOpen, activeSpan, st);
          para.append(esc(String.valueOf(c)));
        }
        i++;
      }
    }
    if (spanOpen) para.append("</span>");
    flushRtfPara(html, para, st.align);
    html.append("</main>");
    return new Page("Document", html.toString(), KIND_DOC);
  }

  private static boolean syncRtfSpan(
      StringBuilder para, boolean open, RtfState cur, RtfState want) {
    if (open
        && cur.bold == want.bold
        && cur.italic == want.italic
        && cur.underline == want.underline
        && cur.fontSize == want.fontSize) return true;
    if (open) para.append("</span>");
    cur.bold = want.bold;
    cur.italic = want.italic;
    cur.underline = want.underline;
    cur.fontSize = want.fontSize;
    if (!want.bold && !want.italic && !want.underline && want.fontSize == 24) return false;
    para.append("<span style='");
    if (want.bold) para.append("font-weight:bold;");
    if (want.italic) para.append("font-style:italic;");
    if (want.underline) para.append("text-decoration:underline;");
    if (want.fontSize != 24) para.append("font-size:").append(want.fontSize / 2.0).append("pt;");
    para.append("'>");
    return true;
  }

  private static void flushRtfPara(StringBuilder html, StringBuilder para, String align) {
    if (para.length() == 0) return;
    html.append("<p style='text-align:").append(align).append("'>").append(para).append("</p>");
    para.setLength(0);
  }

  // ==================== CSV / TSV Interactive Table ====================

  private static Page parseDelimited(byte[] raw, char forcedDelim, boolean dark) {
    String text = decodeText(raw);
    if (!text.isEmpty() && text.charAt(0) == '\uFEFF') text = text.substring(1);
    char delim = forcedDelim != 0 ? forcedDelim : detectDelimiter(text);
    Map<Integer, Map<Integer, String>> grid = new TreeMap<>();
    int row = 0, col = 0, maxCol = 1;
    StringBuilder cell = new StringBuilder();
    boolean inQuotes = false;
    int n = text.length();

    for (int i = 0; i < n && row < 2500; i++) {
      char c = text.charAt(i);
      if (inQuotes) {
        if (c == '"') {
          if (i + 1 < n && text.charAt(i + 1) == '"') {
            cell.append('"');
            i++;
          } else {
            inQuotes = false;
          }
        } else {
          cell.append(c);
        }
      } else if (c == '"' && cell.length() == 0) {
        inQuotes = true;
      } else if (c == delim) {
        putCell(grid, row, col++, cell.toString());
        cell.setLength(0);
        maxCol = Math.max(maxCol, col);
      } else if (c == '\r' || c == '\n') {
        if (c == '\r' && i + 1 < n && text.charAt(i + 1) == '\n') i++;
        if (col > 0 || cell.length() > 0) {
          putCell(grid, row, col++, cell.toString());
          cell.setLength(0);
          maxCol = Math.max(maxCol, col);
          row++;
          col = 0;
        }
      } else {
        cell.append(c);
      }
    }
    if ((col > 0 || cell.length() > 0) && row < 2500) {
      putCell(grid, row, col++, cell.toString());
      maxCol = Math.max(maxCol, col);
      row++;
    }
    return new Page(
        delim == '\t' ? "TSV Table" : "CSV Table",
        renderGridHtml(grid, null, Math.max(1, row), maxCol),
        KIND_SHEET);
  }

  private static char detectDelimiter(String text) {
    int end = text.indexOf('\n');
    String line = end >= 0 ? text.substring(0, end) : text;
    int commas = 0, tabs = 0, semis = 0;
    boolean q = false;
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (c == '"') q = !q;
      else if (!q) {
        if (c == ',') commas++;
        else if (c == '\t') tabs++;
        else if (c == ';') semis++;
      }
    }
    if (tabs > commas && tabs >= semis) return '\t';
    if (semis > commas) return ';';
    return ',';
  }

  // ==================== Helpers ====================

  private static byte[] readBounded(InputStream in, int max) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[32768];
    int r;
    while ((r = in.read(buf)) != -1) {
      Disk.check(out.size() + r <= max, "Document too large to preview");
      out.write(buf, 0, r);
    }
    return out.toByteArray();
  }

  private static boolean startsAscii(byte[] raw, String prefix) {
    if (raw.length < prefix.length()) return false;
    for (int i = 0; i < prefix.length(); i++) {
      if ((raw[i] & 0xFF) != prefix.charAt(i)) return false;
    }
    return true;
  }

  private static boolean looksText(byte[] raw) {
    int check = Math.min(raw.length, 1024);
    if (check >= 2
        && (((raw[0] & 0xFF) == 0xFF && (raw[1] & 0xFF) == 0xFE)
            || ((raw[0] & 0xFF) == 0xFE && (raw[1] & 0xFF) == 0xFF))) return true;
    int bad = 0;
    for (int i = 0; i < check; i++) {
      int b = raw[i] & 0xFF;
      if (b == 0) return false;
      if (b < 0x09 || (b > 0x0D && b < 0x20)) bad++;
    }
    return bad * 10 <= check;
  }

  private static String decodeText(byte[] raw) {
    if (raw.length >= 2 && (raw[0] & 0xFF) == 0xFF && (raw[1] & 0xFF) == 0xFE) {
      return new String(raw, 2, (raw.length - 2) & ~1, StandardCharsets.UTF_16LE);
    }
    if (raw.length >= 2 && (raw[0] & 0xFF) == 0xFE && (raw[1] & 0xFF) == 0xFF) {
      return new String(raw, 2, (raw.length - 2) & ~1, StandardCharsets.UTF_16BE);
    }
    try {
      return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString();
    } catch (Exception e) {
      return new String(raw, charsetOrLatin1("windows-1252"));
    }
  }

  private static Charset charsetOrLatin1(String name) {
    try {
      return Charset.forName(name);
    } catch (Exception e) {
      return StandardCharsets.ISO_8859_1;
    }
  }

  private static String esc(String s) {
    if (s == null || s.isEmpty()) return "";
    // Safe on both Android runtime and pure JVM unit tests (TextUtils may be stubbed in JVM tests)
    try {
      String e = TextUtils.htmlEncode(s);
      if (e != null) return e;
    } catch (Throwable ignored) {
    }
    return s.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;");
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

  private static long leLong(byte[] b, int o) {
    return (leInt(b, o) & 0xFFFFFFFFL) | (((long) leInt(b, o + 4)) << 32);
  }
}
