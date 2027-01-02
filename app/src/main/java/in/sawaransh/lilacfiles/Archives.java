package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.system.ErrnoException;
import android.system.Os;
import android.text.InputType;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/**
 * Unified Archive & Compression Engine (#80):
 * - Supports browsing & extracting ZIP/JAR/CBZ, TAR, TAR.GZ/TGZ, TAR.XZ/TXZ, TAR.BZ2/TBZ2/TBZ,
 *   7z (including AES-256 encrypted 7z), RAR (RAR5 & RAR4), single-file GZ/XZ/BZ2, and LZIP.
 * - Space-saving In-Place Extraction: disk-backed streaming with progressive tail truncation
 *   (ftruncate / RandomAccessFile.setLength) to reclaim archive disk blocks continuously as
 *   extraction progresses, minimizing peak storage usage on full drives.
 * - Enhanced Archive Creation: ZIP (Fast / Balanced / Maximum), TAR.GZ, TAR.XZ, TAR, and
 *   Encrypted AES-256 (.lzip), with optional removal of originals after verified archiving.
 */
final class Archives {
  private static final long MAX_EXTRACT_BYTES = 2L * 1024 * 1024 * 1024;
  private static final int INPLACE_CHUNK = 2 * 1024 * 1024; // 2 MiB block-reversal unit

  static boolean isBrowsableArchive(File f) {
    if (f == null || !f.isFile()) return false;
    String n = f.getName().toLowerCase(Locale.ROOT);
    if (TarArchive.isTar(f)) return true;
    String ext = Disk.ext(f);
    return ext.matches("zip|jar|war|ear|xpi|7z|rar");
  }

  static boolean isSingleStreamCompressed(File f) {
    if (f == null || !f.isFile() || TarArchive.isTar(f)) return false;
    String ext = Disk.ext(f);
    return ext.equals("gz") || ext.equals("xz") || ext.equals("bz2");
  }

  static boolean isExtractable(File f) {
    return isBrowsableArchive(f)
        || isSingleStreamCompressed(f)
        || EncryptedArchive.isEncrypted(f);
  }

  static String stemName(File f) {
    if (TarArchive.isTar(f)) return TarArchive.baseName(f);
    String n = f.getName();
    int dot = n.lastIndexOf('.');
    return dot > 0 ? n.substring(0, dot) : n;
  }

  /** Interactive hierarchical browser for ZIP, TAR(.GZ/.XZ/.BZ2), 7z, and RAR archives. */
  static void browse(Main m, File f) {
    if (SevenZipArchive.is7z(f) && SevenZipArchive.needsPassword(f)) {
      prompt7zPassword(m, f, false, pw -> browseWithPassword(m, f, "", 0, pw));
      return;
    }
    browseWithPassword(m, f, "", 0, null);
  }

  private static void browseWithPassword(
      Main m, File f, String prefix, int page, char[] password) {
    LinearLayout b = m.sheet(prefix.isEmpty() ? f.getName() : prefix);
    Dialog owner = m.dialog;
    if (!prefix.isEmpty()) {
      int prevSlash = prefix.lastIndexOf('/', prefix.length() - 2);
      String parentPrefix = prevSlash < 0 ? "" : prefix.substring(0, prevSlash + 1);
      m.option(
          b,
          ic_arrow_upward,
          "Parent folder",
          () -> browseWithPassword(m, f, parentPrefix, 0, password));
    } else {
      m.hint(b, formatBadge(f) + "  ·  " + m.size(f.length()));
      m.option(
          b,
          ic_unarchive,
          "Extract here",
          () -> runExtract(m, f, f.getParentFile(), false, password));
      m.option(
          b,
          ic_compress,
          "Extract in place (save space)",
          () -> confirmInPlace(m, f, password));
      m.option(
          b,
          ic_folder_open,
          "Extract to…",
          () ->
              Folders.choose(
                  m, "Extract to", "Extract here", dest -> runExtract(m, f, dest, false, password)));
      m.option(b, ic_open_in_new, "Open with another app", () -> m.external(f, false));
    }

    TextView status = m.add(b, m.label("Reading archive…", 14, m.sub, false));
    m.pad(status, 10, 10);
    m.images.submit(
        () -> {
          try {
            TreeMap<String, EntryNode> level = listLevel(f, prefix, password);
            m.ui.post(
                () -> {
                  if (owner != m.dialog) return;
                  if (level.isEmpty()) {
                    status.setText("Empty archive");
                    return;
                  }
                  int totalPages = (level.size() + 99) / 100;
                  status.setText(
                      level.size()
                          + (level.size() == 1 ? " item" : " items")
                          + (totalPages > 1 ? "  ·  Page " + (page + 1) + " / " + totalPages : ""));
                  if (page > 0) {
                    m.option(
                        b,
                        ic_chevron_left,
                        "Previous page",
                        () -> browseWithPassword(m, f, prefix, page - 1, password));
                  }
                  int i = 0;
                  for (EntryNode node : level.values()) {
                    if (i++ < 100 * page) continue;
                    if (i > 100 * (page + 1)) {
                      m.option(
                          b,
                          ic_chevron_right,
                          "Next page",
                          () -> browseWithPassword(m, f, prefix, page + 1, password));
                      break;
                    }
                    if (node.isDir) {
                      m.option(
                          b,
                          ic_folder_fill,
                          node.displayName,
                          () -> browseWithPassword(m, f, prefix + node.displayName, 0, password));
                    } else {
                      int kind = Disk.fileKind(new File(node.displayName));
                      int icon =
                          node.displayName.toLowerCase(Locale.ROOT).endsWith(".pdf")
                              ? ic_picture_as_pdf_fill
                              : kind >= 0 && kind < m.symbols.length
                                  ? FileIcons.symbol(new File(node.displayName), m.symbols[kind])
                                  : ic_description_fill;
                      String label =
                          node.size >= 0
                              ? node.displayName + "  ·  " + m.size(node.size)
                              : node.displayName;
                      m.option(
                          b,
                          icon,
                          label,
                          () -> showEntrySheet(m, f, prefix, node, password));
                    }
                  }
                });
          } catch (SevenZipArchive.PasswordRequiredException pwReq) {
            m.ui.post(
                () -> {
                  if (owner == m.dialog) {
                    prompt7zPassword(
                        m,
                        f,
                        password != null,
                        pw -> browseWithPassword(m, f, prefix, page, pw));
                  }
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (owner == m.dialog) status.setText(m.error(e));
                });
          }
        });
  }

  private static void showEntrySheet(
      Main m, File archive, String prefix, EntryNode node, char[] password) {
    LinearLayout b = m.sheet(node.displayName);
    m.hint(
        b,
        (node.size >= 0 ? m.size(node.size) + "  ·  " : "")
            + archive.getName()
            + "\nExtracts a copy next to the archive.");
    m.option(
        b,
        ic_open_in_new,
        "Extract & open",
        () -> {
          File[] extracted = new File[1];
          m.transfer(
              "Extracting " + node.displayName,
              () -> {
                extracted[0] =
                    extractSingleEntry(
                        archive, prefix, node.displayName, archive.getParentFile(), password);
                return "Extracted " + extracted[0].getName();
              },
              () -> {
                m.reveal(archive.getParentFile());
                if (extracted[0] != null) m.open(extracted[0]);
              });
        });
    m.option(
        b,
        ic_unarchive,
        "Extract to folder…",
        () ->
            Folders.choose(
                m,
                "Extract entry to",
                "Extract here",
                dest ->
                    m.transfer(
                        "Extracting " + node.displayName,
                        () -> {
                          File out =
                              extractSingleEntry(
                                  archive, prefix, node.displayName, dest, password);
                          return "Extracted " + out.getName();
                        },
                        () -> m.reveal(dest))));
  }

  static void confirmInPlace(Main m, File archive, char[] knownPassword) {
    if (SevenZipArchive.is7z(archive)
        && knownPassword == null
        && SevenZipArchive.needsPassword(archive)) {
      prompt7zPassword(m, archive, false, pw -> confirmInPlace(m, archive, pw));
      return;
    }
    if (EncryptedArchive.isEncrypted(archive) && knownPassword == null) {
      promptLzipPassword(m, archive, true);
      return;
    }
    m.confirm(
        "Extract in place?",
        "Lilac will stream "
            + archive.getName()
            + " directly to disk in this folder while shrinking and freeing the archive's disk"
            + " blocks as extraction progresses.\n\nThis lowers peak storage usage and removes the"
            + " source archive once extraction succeeds.",
        "Extract in place",
        () -> runExtract(m, archive, archive.getParentFile(), true, knownPassword));
  }

  static void extractHere(Main m, File archive) {
    if (EncryptedArchive.isEncrypted(archive)) {
      promptLzipPassword(m, archive, false);
      return;
    }
    if (SevenZipArchive.is7z(archive) && SevenZipArchive.needsPassword(archive)) {
      prompt7zPassword(
          m, archive, false, pw -> runExtract(m, archive, archive.getParentFile(), false, pw));
      return;
    }
    runExtract(m, archive, archive.getParentFile(), false, null);
  }

  static void extractTo(Main m, File archive, File targetParent) {
    if (EncryptedArchive.isEncrypted(archive)) {
      promptLzipPassword(m, archive, false);
      return;
    }
    if (SevenZipArchive.is7z(archive) && SevenZipArchive.needsPassword(archive)) {
      prompt7zPassword(m, archive, false, pw -> runExtract(m, archive, targetParent, false, pw));
      return;
    }
    runExtract(m, archive, targetParent, false, null);
  }

  private static void runExtract(
      Main m, File archive, File parentFolder, boolean inPlace, char[] password) {
    File[] revealTarget = {parentFolder};
    String label =
        inPlace ? "Extracting in place" : "Extracting " + formatBadge(archive);
    m.transfer(
        label,
        () -> {
          Disk.safe(archive);
          Disk.safe(parentFolder);
          if (isSingleStreamCompressed(archive)) {
            File out = decompressSingleStream(archive, parentFolder, inPlace);
            revealTarget[0] = parentFolder;
            return (inPlace ? "Extracted in place: " : "Decompressed ") + out.getName();
          }
          if (EncryptedArchive.isEncrypted(archive)) {
            File dest = Disk.unique(parentFolder, stemName(archive));
            EncryptedArchive.extractAll(archive, dest, password);
            if (inPlace) shrinkAndDelete(archive);
            revealTarget[0] = dest;
            return "Decrypted to " + dest.getName();
          }
          if (TarArchive.isTar(archive)) {
            SmartDest dest = chooseSmartTargetDir(archive, parentFolder, listAllPaths(archive, password));
            if (inPlace) {
              extractTarInPlace(archive, dest.targetDir, dest.mergeExisting);
            } else {
              try (InputStream in = TarArchive.openStream(archive)) {
                TarArchive.extractStream(in, dest.targetDir, dest.mergeExisting);
              }
            }
            revealTarget[0] = dest.revealDir;
            return (inPlace ? "Extracted in place to " : "Extracted to ") + dest.revealDir.getName();
          }
          if (SevenZipArchive.is7z(archive)) {
            SmartDest dest = chooseSmartTargetDir(archive, parentFolder, listAllPaths(archive, password));
            SevenZipArchive.extractAll(archive, dest.targetDir, password);
            if (inPlace) shrinkAndDelete(archive);
            revealTarget[0] = dest.revealDir;
            return (inPlace ? "Extracted in place to " : "Extracted to ") + dest.revealDir.getName();
          }
          if (RarArchive.isRar(archive)) {
            SmartDest dest = chooseSmartTargetDir(archive, parentFolder, listAllPaths(archive, null));
            RarArchive.extractAll(archive, dest.targetDir);
            if (inPlace) shrinkAndDelete(archive);
            revealTarget[0] = dest.revealDir;
            return (inPlace ? "Extracted in place to " : "Extracted to ") + dest.revealDir.getName();
          }
          // ZIP / JAR / CBZ
          SmartDest dest = chooseSmartTargetDir(archive, parentFolder, listAllPaths(archive, null));
          if (inPlace) {
            extractZipInPlace(archive, dest.targetDir, dest.mergeExisting);
          } else {
            if (dest.mergeExisting) unpackZipMerging(archive, dest.targetDir);
            else Disk.unpack(archive, dest.targetDir);
          }
          revealTarget[0] = dest.revealDir;
          return (inPlace ? "Extracted in place to " : "Extracted to ") + dest.revealDir.getName();
        },
        () -> m.reveal(revealTarget[0]));
  }

  private static final class SmartDest {
    final File targetDir;
    final File revealDir;
    final boolean mergeExisting;

    SmartDest(File targetDir, File revealDir, boolean mergeExisting) {
      this.targetDir = targetDir;
      this.revealDir = revealDir;
      this.mergeExisting = mergeExisting;
    }
  }

  /**
   * Smart folder choice: if the archive already wraps everything inside a single top-level folder
   * (e.g. "MyProject/...") and that folder doesn't collide in parentFolder, extract directly into
   * parentFolder so we don't create "MyProject/MyProject/...". Otherwise create a clean subfolder.
   */
  private static SmartDest chooseSmartTargetDir(
      File archive, File parentFolder, List<String> paths) throws IOException {
    String singleRootDir = null;
    boolean multipleRoots = false;
    int fileEntriesAtRoot = 0;
    for (String raw : paths) {
      String p = raw.replace('\\', '/');
      while (p.startsWith("./")) p = p.substring(2);
      while (p.startsWith("/")) p = p.substring(1);
      if (p.isEmpty()) continue;
      int slash = p.indexOf('/');
      if (slash < 0) {
        fileEntriesAtRoot++;
        if (singleRootDir != null || fileEntriesAtRoot > 1) {
          multipleRoots = true;
          break;
        }
      } else {
        String top = p.substring(0, slash);
        if (fileEntriesAtRoot > 0) {
          multipleRoots = true;
          break;
        }
        if (singleRootDir == null) singleRootDir = top;
        else if (!singleRootDir.equals(top)) {
          multipleRoots = true;
          break;
        }
      }
    }
    if (!multipleRoots && singleRootDir != null && !singleRootDir.equals(".") && !singleRootDir.equals("..")) {
      File candidate = new File(parentFolder, singleRootDir);
      if (!candidate.exists()) {
        return new SmartDest(parentFolder, candidate, true);
      }
    }
    File sub = Disk.unique(parentFolder, stemName(archive));
    return new SmartDest(sub, sub, false);
  }

  private static List<String> listAllPaths(File archive, char[] password) throws IOException {
    List<String> out = new ArrayList<>();
    if (TarArchive.isTar(archive)) {
      out.addAll(TarArchive.list(archive).keySet());
    } else if (SevenZipArchive.is7z(archive)) {
      for (SevenZipArchive.EntryInfo e : SevenZipArchive.list(archive, password)) out.add(e.name);
    } else if (RarArchive.isRar(archive)) {
      for (RarArchive.EntryInfo e : RarArchive.list(archive)) out.add(e.name);
    } else {
      try (ZipFile zf = new ZipFile(archive)) {
        Enumeration<? extends ZipEntry> en = zf.entries();
        int c = 0;
        while (en.hasMoreElements() && ++c <= 50000) out.add(en.nextElement().getName());
      }
    }
    return out;
  }

  /**
   * Space-saving in-place ZIP extraction (#80):
   * 1) Reads Central Directory at the end of the ZIP file and validates all entry paths.
   * 2) Sorts entries in DESCENDING local-header offset order (from end of file toward offset 0).
   * 3) Immediately truncates off the Central Directory tail.
   * 4) Streams each entry directly from disk to destination file with CRC32 verification,
   *    calling ftruncate / setLength(entry.localHeaderOffset) right after each entry finishes!
   * 5) Deletes the 0-byte archive stub when complete.
   */
  static void extractZipInPlace(File archive, File destDir, boolean mergeExisting)
      throws IOException {
    if (!destDir.exists()) Disk.check(destDir.mkdirs(), "Cannot create extraction folder");
    File canonicalRoot = destDir.getCanonicalFile();

    List<ZipTailEntry> records = readZipCentralDirectory(archive);
    // Validate every path upfront BEFORE modifying the source archive
    for (ZipTailEntry rec : records) {
      String name = rec.name;
      Disk.check(
          !name.startsWith("/") && !name.contains("\\") && name.split("/").length < 100,
          "Unsafe archive path: " + name);
      if (rec.method != ZipEntry.STORED && rec.method != ZipEntry.DEFLATED) {
        throw new IOException("Unsupported ZIP compression method (" + rec.method + ")");
      }
      File f = canonicalRoot;
      for (String part : name.split("/")) {
        if (!part.isEmpty()) f = Disk.child(f, part);
      }
      Disk.check(f.equals(canonicalRoot) || Disk.inside(canonicalRoot, f), "Invalid ZIP path");
    }

    // Create directories first
    for (ZipTailEntry rec : records) {
      if (rec.isDir) {
        File dir = resolveZipPath(canonicalRoot, rec.name);
        if (!dir.exists() && !dir.mkdirs())
          throw new IOException("Cannot create folder " + dir.getName());
      }
    }

    // Sort file entries by localHeaderOffset DESCENDING so tail truncation shrinks continuously!
    List<ZipTailEntry> files = new ArrayList<>();
    for (ZipTailEntry r : records) if (!r.isDir) files.add(r);
    files.sort((a, b) -> Long.compare(b.localOffset, a.localOffset));

    long totalExtracted = 0;
    byte[] buf = new byte[65536];
    try (RandomAccessFile raf = new RandomAccessFile(archive, "rw")) {
      // Truncate off the Central Directory tail right away if entries exist before it
      if (!files.isEmpty()) {
        ZipTailEntry last = files.get(0);
        long maxNeeded = estimateLocalEntryEnd(raf, last);
        if (maxNeeded > 0 && maxNeeded < raf.length()) {
          truncateFile(raf, maxNeeded);
        }
      }

      for (ZipTailEntry rec : files) {
        Disk.check(!Thread.currentThread().isInterrupted(), "Operation stopped");
        long dataStart = readLocalHeaderDataStart(raf, rec.localOffset);
        File out = resolveZipPath(canonicalRoot, rec.name);
        File parent = out.getParentFile();
        if (parent != null && !parent.exists()) Disk.check(parent.mkdirs(), "Cannot create folder");
        if (mergeExisting && out.exists()) out = Disk.unique(parent, out.getName());

        InputStream raw = new BoundedRafStream(raf, dataStart, rec.compSize);
        InputStream src =
            rec.method == ZipEntry.DEFLATED
                ? new InflaterInputStream(new ZeroPadStream(raw), new Inflater(true))
                : raw;

        CRC32 crc = new CRC32();
        long entryBytes = 0;
        try (OutputStream fout = new BufferedOutputStream(new FileOutputStream(out))) {
          int n;
          while ((n = src.read(buf)) != -1) {
            if (rec.uncompSize >= 0 && entryBytes + n > rec.uncompSize) {
              n = (int) (rec.uncompSize - entryBytes);
              if (n <= 0) break;
            }
            entryBytes += n;
            totalExtracted += n;
            Disk.check(totalExtracted <= MAX_EXTRACT_BYTES, "Archive exceeds the extraction limit");
            Disk.checkpoint(n);
            crc.update(buf, 0, n);
            fout.write(buf, 0, n);
          }
        }
        if (entryBytes != rec.uncompSize
            || (crc.getValue() & 0xFFFFFFFFL) != (rec.crc & 0xFFFFFFFFL)) {
          out.delete();
          throw new IOException("Corrupt ZIP entry CRC: " + rec.name);
        }
        if (rec.mtime > 0) out.setLastModified(rec.mtime);

        // Immediately release disk blocks occupied by this entry!
        truncateFile(raf, rec.localOffset);
      }
      truncateFile(raf, 0);
    }
    archive.delete();
  }

  /**
   * Space-saving in-place extraction for sequential TAR(.GZ/.XZ/.BZ2) archives:
   * Pre-validates listing, reverses 2 MiB disk blocks in-place (0 extra disk space),
   * then streams forward while calling ftruncate after every 2 MiB consumed!
   */
  private static void extractTarInPlace(File archive, File destDir, boolean mergeExisting)
      throws IOException {
    int comp = TarArchive.detectCompression(archive);
    // Quick validation that header opens cleanly before modifying archive blocks
    try (InputStream check = TarArchive.openStream(archive)) {
      byte[] probe = new byte[512];
      XzStreams.readFully(check, probe, 0, 512);
    }
    try (TailShrinkingInputStream raw = new TailShrinkingInputStream(archive);
        InputStream tarStream = TarArchive.wrapDecompressor(new BufferedInputStream(raw), comp)) {
      TarArchive.extractStream(tarStream, destDir, mergeExisting);
      raw.consumeAllAndTruncate();
    }
    archive.delete();
  }

  /** Space-saving single-stream (.gz, .xz, .bz2) decompression (normal or in-place). */
  static File decompressSingleStream(File archive, File parentFolder, boolean inPlace)
      throws IOException {
    String ext = Disk.ext(archive);
    String outName = stemName(archive);
    if (outName.equals(archive.getName())) outName = archive.getName() + ".out";
    File out = Disk.unique(parentFolder, outName);

    if (inPlace) {
      // Probe stream header before block-reversing
      try (InputStream probe = openSingleDecompressor(new BufferedInputStream(new FileInputStream(archive)), ext)) {
        probe.read();
      }
      try (TailShrinkingInputStream raw = new TailShrinkingInputStream(archive);
          InputStream dec = openSingleDecompressor(new BufferedInputStream(raw), ext)) {
        Disk.write(dec, out, MAX_EXTRACT_BYTES);
        raw.consumeAllAndTruncate();
      }
      archive.delete();
    } else {
      try (InputStream raw = new BufferedInputStream(new FileInputStream(archive));
          InputStream dec = openSingleDecompressor(raw, ext)) {
        Disk.write(dec, out, MAX_EXTRACT_BYTES);
      }
    }
    return out;
  }

  private static InputStream openSingleDecompressor(InputStream raw, String ext)
      throws IOException {
    if (ext.equals("xz")) return XzStreams.openXz(raw);
    if (ext.equals("bz2")) return BZip2Streams.open(raw);
    return new GZIPInputStream(raw);
  }

  /**
   * Reverses a file's 2 MiB blocks in-place on disk using 0 extra disk bytes, then streams
   * sequentially while calling ftruncate (setLength) every 2 MiB to return blocks to the OS!
   */
  static final class TailShrinkingInputStream extends InputStream {
    private final RandomAccessFile raf;
    private final byte[] tailRemainder;
    private final byte[] currentBlock = new byte[INPLACE_CHUNK];
    private int fullBlocksRemaining;
    private int blockPos = 0, blockLen = 0;
    private int tailPos = 0;
    private final byte[] one = new byte[1];

    TailShrinkingInputStream(File file) throws IOException {
      this.raf = new RandomAccessFile(file, "rw");
      long size = raf.length();
      int numFull = (int) (size / INPLACE_CHUNK);
      int rem = (int) (size % INPLACE_CHUNK);
      this.tailRemainder = new byte[rem];
      if (rem > 0) {
        raf.seek((long) numFull * INPLACE_CHUNK);
        raf.readFully(tailRemainder);
        truncateFile(raf, (long) numFull * INPLACE_CHUNK);
      }
      // Swap block k and block (numFull - 1 - k) in place using 0 extra disk space
      if (numFull > 1) {
        byte[] bufA = new byte[INPLACE_CHUNK];
        byte[] bufB = new byte[INPLACE_CHUNK];
        for (int i = 0, j = numFull - 1; i < j; i++, j--) {
          Disk.check(!Thread.currentThread().isInterrupted(), "Operation stopped");
          long offA = (long) i * INPLACE_CHUNK;
          long offB = (long) j * INPLACE_CHUNK;
          raf.seek(offA);
          raf.readFully(bufA);
          raf.seek(offB);
          raf.readFully(bufB);
          raf.seek(offA);
          raf.write(bufB);
          raf.seek(offB);
          raf.write(bufA);
        }
      }
      this.fullBlocksRemaining = numFull;
    }

    @Override
    public int read() throws IOException {
      return read(one, 0, 1) == -1 ? -1 : (one[0] & 0xFF);
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (len == 0) return 0;
      if (blockPos < blockLen) {
        int copy = Math.min(len, blockLen - blockPos);
        System.arraycopy(currentBlock, blockPos, b, off, copy);
        blockPos += copy;
        return copy;
      }
      if (fullBlocksRemaining > 0) {
        fullBlocksRemaining--;
        long tailBlockOffset = (long) fullBlocksRemaining * INPLACE_CHUNK;
        raf.seek(tailBlockOffset);
        raf.readFully(currentBlock, 0, INPLACE_CHUNK);
        // Immediately shrink file on disk by 2 MiB!
        truncateFile(raf, tailBlockOffset);
        blockPos = 0;
        blockLen = INPLACE_CHUNK;
        int copy = Math.min(len, blockLen);
        System.arraycopy(currentBlock, 0, b, off, copy);
        blockPos += copy;
        return copy;
      }
      if (tailPos < tailRemainder.length) {
        int copy = Math.min(len, tailRemainder.length - tailPos);
        System.arraycopy(tailRemainder, tailPos, b, off, copy);
        tailPos += copy;
        return copy;
      }
      return -1;
    }

    void consumeAllAndTruncate() throws IOException {
      truncateFile(raf, 0);
    }

    @Override
    public void close() throws IOException {
      raf.close();
    }
  }

  private static void shrinkAndDelete(File f) {
    try (RandomAccessFile raf = new RandomAccessFile(f, "rw")) {
      truncateFile(raf, 0);
    } catch (IOException ignored) {
    }
    f.delete();
  }

  private static void truncateFile(RandomAccessFile raf, long newLen) throws IOException {
    try {
      Os.ftruncate(raf.getFD(), newLen);
    } catch (ErrnoException | RuntimeException e) {
      raf.setLength(newLen);
    }
  }

  /** ZIP creation with selectable compression level (0=Store/Fast, 6=Balanced, 9=Maximum). */
  static void createZip(List<File> files, File dest, int level) throws IOException {
    Disk.safe(dest);
    for (File f : files) Disk.check(!Disk.inside(f, dest), "Archive cannot contain itself");
    Disk.check(dest.createNewFile(), "File already exists");
    try (ZipOutputStream z =
        new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(dest)))) {
      z.setLevel(Math.max(0, Math.min(9, level)));
      for (File f : files) Disk.add(z, f, "");
    } catch (IOException | RuntimeException e) {
      dest.delete();
      throw e;
    }
  }

  private static File extractSingleEntry(
      File archive, String prefix, String name, File destFolder, char[] password)
      throws IOException {
    String fullPath = prefix + name;
    if (TarArchive.isTar(archive)) {
      return TarArchive.extractSingle(archive, fullPath, destFolder);
    }
    if (SevenZipArchive.is7z(archive)) {
      return SevenZipArchive.extractSingle(archive, fullPath, destFolder, password);
    }
    if (RarArchive.isRar(archive)) {
      return RarArchive.extractSingle(archive, fullPath, destFolder);
    }
    return Disk.extractEntry(archive, prefix, name, destFolder, MAX_EXTRACT_BYTES);
  }

  private static final class EntryNode {
    final String displayName;
    final boolean isDir;
    final long size;

    EntryNode(String displayName, boolean isDir, long size) {
      this.displayName = displayName;
      this.isDir = isDir;
      this.size = size;
    }
  }

  private static TreeMap<String, EntryNode> listLevel(File f, String prefix, char[] password)
      throws IOException {
    TreeMap<String, EntryNode> level = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    if (TarArchive.isTar(f)) {
      for (Map.Entry<String, Long> e : TarArchive.list(f).entrySet()) {
        addPathToLevel(level, prefix, e.getKey(), e.getKey().endsWith("/"), e.getValue());
      }
    } else if (SevenZipArchive.is7z(f)) {
      for (SevenZipArchive.EntryInfo e : SevenZipArchive.list(f, password)) {
        addPathToLevel(level, prefix, e.name, e.isDir, e.size);
      }
    } else if (RarArchive.isRar(f)) {
      for (RarArchive.EntryInfo e : RarArchive.list(f)) {
        addPathToLevel(level, prefix, e.name, e.isDir, e.unpackedSize);
      }
    } else {
      try (ZipFile z = new ZipFile(f)) {
        Enumeration<? extends ZipEntry> en = z.entries();
        int count = 0;
        while (en.hasMoreElements()) {
          Disk.check(++count <= 100000, "Too many entries to display");
          ZipEntry entry = en.nextElement();
          addPathToLevel(
              level, prefix, entry.getName(), entry.isDirectory(), entry.getSize());
        }
      }
    }
    return level;
  }

  private static void addPathToLevel(
      TreeMap<String, EntryNode> level, String prefix, String rawName, boolean isDir, long size) {
    String clean = rawName.replace('\\', '/');
    while (clean.startsWith("./")) clean = clean.substring(2);
    while (clean.startsWith("/")) clean = clean.substring(1);
    if (!clean.startsWith(prefix) || clean.equals(prefix)) return;
    String sub = clean.substring(prefix.length());
    int slash = sub.indexOf('/');
    if (slash < 0) {
      if (isDir) level.put(sub + "/", new EntryNode(sub + "/", true, -1));
      else level.put(sub, new EntryNode(sub, false, size));
    } else {
      String dirName = sub.substring(0, slash + 1);
      level.putIfAbsent(dirName, new EntryNode(dirName, true, -1));
    }
  }

  private static void unpackZipMerging(File archive, File dest) throws IOException {
    Disk.safe(archive);
    if (!dest.exists()) Disk.check(dest.mkdirs(), "Cannot create extraction folder");
    File canonicalRoot = dest.getCanonicalFile();
    try (ZipFile z = new ZipFile(archive)) {
      Disk.check(z.size() <= 50000, "Too many ZIP entries");
      long left = MAX_EXTRACT_BYTES;
      Enumeration<? extends ZipEntry> items = z.entries();
      while (items.hasMoreElements()) {
        Disk.checkpoint(0);
        ZipEntry e = items.nextElement();
        String name = e.getName();
        Disk.check(
            !name.startsWith("/") && !name.contains("\\") && name.split("/").length < 100,
            "Unsafe archive path");
        File file = canonicalRoot;
        for (String part : name.split("/")) {
          if (!part.isEmpty()) file = Disk.child(file, part);
        }
        Disk.check(file.equals(canonicalRoot) || Disk.inside(canonicalRoot, file), "Invalid ZIP path");
        if (e.isDirectory()) {
          if (!file.exists() && !file.mkdirs())
            throw new IOException("Cannot create folder " + file.getName());
        } else {
          File p = file.getParentFile();
          if (p != null && !p.exists()) Disk.check(p.mkdirs(), "Invalid folder in ZIP");
          if (file.exists()) file = Disk.unique(p, file.getName());
          try (CheckedInputStream in = new CheckedInputStream(z.getInputStream(e), new CRC32())) {
            Disk.write(in, file, left);
            left -= file.length();
            if (e.getCrc() >= 0
                && (in.getChecksum().getValue() != e.getCrc()
                    || (e.getSize() >= 0 && file.length() != e.getSize()))) {
              file.delete();
              throw new IOException("Corrupt ZIP entry");
            }
          }
          if (e.getTime() > 0) file.setLastModified(e.getTime());
        }
      }
    }
  }

  private static String formatBadge(File f) {
    String low = f.getName().toLowerCase(Locale.ROOT);
    if (low.endsWith(".tar.gz") || low.endsWith(".tgz")) return "TAR.GZ archive";
    if (low.endsWith(".tar.xz") || low.endsWith(".txz")) return "TAR.XZ archive";
    if (low.endsWith(".tar.bz2") || low.endsWith(".tbz2") || low.endsWith(".tbz"))
      return "TAR.BZ2 archive";
    if (low.endsWith(".tar")) return "TAR archive";
    if (low.endsWith(".7z")) return "7z archive";
    if (low.endsWith(".rar")) return "RAR archive";
    if (low.endsWith(".lzip")) return "Encrypted AES-256 archive";
    return Disk.ext(f).toUpperCase(Locale.ROOT) + " archive";
  }

  private static void prompt7zPassword(
      Main m, File f, boolean wrong, java.util.function.Consumer<char[]> onPassword) {
    LinearLayout b = m.sheet("Encrypted 7z archive");
    m.hint(
        b,
        wrong
            ? "Incorrect password. Try again."
            : "Enter the password to open " + f.getName());
    EditText pw = m.put(b, new EditText(m), MATCH, 48, 0);
    pw.setHint("7z password");
    pw.setTextColor(m.fg);
    pw.setHintTextColor(m.sub);
    pw.setTextSize(15);
    pw.setBackground(m.shape(m.raised, 18));
    m.pad(pw, 14, 0);
    pw.setSingleLine(true);
    pw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    m.gap(b, 12);
    m.add(
        b,
        m.pill(
            ic_lock_fill,
            "Unlock archive",
            m.accent,
            m.onAccent,
            () -> {
              char[] chars = pw.getText().toString().toCharArray();
              if (chars.length == 0) {
                pw.setError("Enter password");
                return;
              }
              m.close();
              onPassword.accept(chars);
            }));
  }

  private static void promptLzipPassword(Main m, File f, boolean inPlace) {
    LinearLayout b = m.sheet("Decrypt archive");
    m.hint(
        b,
        "Enter the password for "
            + f.getName()
            + (inPlace ? "\nIn-place mode removes the encrypted file once extraction succeeds." : ""));
    EditText pw = m.put(b, new EditText(m), MATCH, 48, 0);
    pw.setHint("Password");
    pw.setTextColor(m.fg);
    pw.setHintTextColor(m.sub);
    pw.setTextSize(15);
    pw.setBackground(m.shape(m.raised, 18));
    m.pad(pw, 14, 0);
    pw.setSingleLine(true);
    pw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    m.gap(b, 12);
    m.add(
        b,
        m.pill(
            ic_unarchive,
            inPlace ? "Decrypt & extract in place" : "Decrypt & extract",
            m.accent,
            m.onAccent,
            () -> {
              char[] chars = pw.getText().toString().toCharArray();
              if (chars.length == 0) {
                pw.setError("Enter password");
                return;
              }
              m.close();
              runExtract(m, f, f.getParentFile(), inPlace, chars);
            }));
  }

  // --- Central Directory ZIP parser for reverse-offset in-place extraction ---

  private static final class ZipTailEntry {
    String name;
    int method;
    long crc;
    long compSize;
    long uncompSize;
    long localOffset;
    long mtime;
    boolean isDir;
  }

  private static File resolveZipPath(File canonicalRoot, String name) throws IOException {
    File f = canonicalRoot;
    for (String part : name.split("/")) {
      if (!part.isEmpty()) f = Disk.child(f, part);
    }
    return f;
  }

  private static long readLocalHeaderDataStart(RandomAccessFile raf, long localOff)
      throws IOException {
    raf.seek(localOff);
    byte[] lh = new byte[30];
    raf.readFully(lh);
    if (readLe32(lh, 0) != 0x04034B50L) throw new IOException("Corrupt ZIP local header");
    int flags = readLe16(lh, 6);
    if ((flags & 0x01) != 0) throw new IOException("Encrypted ZIP entries are not supported");
    int nameLen = readLe16(lh, 26);
    int extraLen = readLe16(lh, 28);
    return localOff + 30L + nameLen + extraLen;
  }

  private static long estimateLocalEntryEnd(RandomAccessFile raf, ZipTailEntry last)
      throws IOException {
    long dataStart = readLocalHeaderDataStart(raf, last.localOffset);
    // Add +24 bytes allowance in case of trailing data descriptor
    return dataStart + last.compSize + 24L;
  }

  private static List<ZipTailEntry> readZipCentralDirectory(File archive) throws IOException {
    try (RandomAccessFile raf = new RandomAccessFile(archive, "r")) {
      long len = raf.length();
      if (len < 22) throw new IOException("Not a valid ZIP archive");
      int searchLen = (int) Math.min(len, 65536 + 22);
      byte[] tail = new byte[searchLen];
      raf.seek(len - searchLen);
      raf.readFully(tail);

      int eocd = -1;
      for (int i = searchLen - 22; i >= 0; i--) {
        if (tail[i] == 0x50
            && tail[i + 1] == 0x4B
            && tail[i + 2] == 0x05
            && tail[i + 3] == 0x06) {
          eocd = i;
          break;
        }
      }
      if (eocd < 0) throw new IOException("ZIP central directory not found");

      long totalEntries = readLe16(tail, eocd + 10);
      long cdSize = readLe32(tail, eocd + 12);
      long cdOffset = readLe32(tail, eocd + 16);

      // Check ZIP64 EOCD locator right before EOCD
      if (cdOffset == 0xFFFFFFFFL || cdSize == 0xFFFFFFFFL || totalEntries == 0xFFFFL) {
        long eocdAbs = (len - searchLen) + eocd;
        if (eocdAbs >= 20) {
          raf.seek(eocdAbs - 20);
          byte[] loc = new byte[20];
          raf.readFully(loc);
          if (readLe32(loc, 0) == 0x07064B50L) {
            long z64Off = readLe64(loc, 8);
            raf.seek(z64Off);
            byte[] z64 = new byte[56];
            raf.readFully(z64);
            if (readLe32(z64, 0) == 0x06064B50L) {
              totalEntries = readLe64(z64, 32);
              cdSize = readLe64(z64, 40);
              cdOffset = readLe64(z64, 48);
            }
          }
        }
      }

      Disk.check(totalEntries <= 50000, "Too many ZIP entries");
      Disk.check(cdSize <= 64 * 1024 * 1024, "ZIP directory too large");
      byte[] cd = new byte[(int) cdSize];
      raf.seek(cdOffset);
      raf.readFully(cd);

      List<ZipTailEntry> list = new ArrayList<>((int) totalEntries);
      int pos = 0;
      while (pos + 46 <= cd.length && list.size() < totalEntries) {
        if (readLe32(cd, pos) != 0x02014B50L) throw new IOException("Corrupt ZIP central record");
        int flags = readLe16(cd, pos + 8);
        if ((flags & 0x01) != 0) throw new IOException("Encrypted ZIP entries are not supported");
        ZipTailEntry e = new ZipTailEntry();
        e.method = readLe16(cd, pos + 10);
        long dosTime = readLe32(cd, pos + 12);
        e.mtime = dosToJava(dosTime);
        e.crc = readLe32(cd, pos + 16);
        e.compSize = readLe32(cd, pos + 20);
        e.uncompSize = readLe32(cd, pos + 24);
        int nameLen = readLe16(cd, pos + 28);
        int extraLen = readLe16(cd, pos + 30);
        int commentLen = readLe16(cd, pos + 32);
        e.localOffset = readLe32(cd, pos + 42);
        e.name = new String(cd, pos + 46, nameLen, StandardCharsets.UTF_8);
        e.isDir = e.name.endsWith("/");

        if (extraLen > 0
            && (e.uncompSize == 0xFFFFFFFFL
                || e.compSize == 0xFFFFFFFFL
                || e.localOffset == 0xFFFFFFFFL)) {
          int ep = pos + 46 + nameLen;
          int eEnd = Math.min(cd.length, ep + extraLen);
          while (ep + 4 <= eEnd) {
            int tag = readLe16(cd, ep);
            int sz = readLe16(cd, ep + 2);
            if (tag == 0x0001) { // ZIP64 extra field
              int zp = ep + 4;
              if (e.uncompSize == 0xFFFFFFFFL && zp + 8 <= ep + 4 + sz) {
                e.uncompSize = readLe64(cd, zp);
                zp += 8;
              }
              if (e.compSize == 0xFFFFFFFFL && zp + 8 <= ep + 4 + sz) {
                e.compSize = readLe64(cd, zp);
                zp += 8;
              }
              if (e.localOffset == 0xFFFFFFFFL && zp + 8 <= ep + 4 + sz) {
                e.localOffset = readLe64(cd, zp);
              }
              break;
            }
            ep += 4 + sz;
          }
        }
        list.add(e);
        pos += 46 + nameLen + extraLen + commentLen;
      }
      return list;
    }
  }

  private static int readLe16(byte[] b, int off) {
    return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
  }

  private static long readLe32(byte[] b, int off) {
    return (b[off] & 0xFFL)
        | ((b[off + 1] & 0xFFL) << 8)
        | ((b[off + 2] & 0xFFL) << 16)
        | ((b[off + 3] & 0xFFL) << 24);
  }

  private static long readLe64(byte[] b, int off) {
    return readLe32(b, off) | (readLe32(b, off + 4) << 32);
  }

  private static long dosToJava(long dos) {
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

  private static final class BoundedRafStream extends InputStream {
    private final RandomAccessFile raf;
    private long pos;
    private long left;

    BoundedRafStream(RandomAccessFile raf, long start, long len) {
      this.raf = raf;
      this.pos = start;
      this.left = len;
    }

    @Override
    public int read() throws IOException {
      if (left <= 0) return -1;
      raf.seek(pos);
      int v = raf.read();
      if (v >= 0) {
        pos++;
        left--;
      }
      return v;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (left <= 0) return -1;
      if (len == 0) return 0;
      raf.seek(pos);
      int n = raf.read(b, off, (int) Math.min(len, left));
      if (n > 0) {
        pos += n;
        left -= n;
      }
      return n;
    }
  }

  private static final class ZeroPadStream extends InputStream {
    private final InputStream in;
    private boolean padded = false;

    ZeroPadStream(InputStream in) {
      this.in = in;
    }

    @Override
    public int read() throws IOException {
      int v = in.read();
      if (v == -1 && !padded) {
        padded = true;
        return 0;
      }
      return v;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      int n = in.read(b, off, len);
      if (n == -1 && !padded && len > 0) {
        padded = true;
        b[off] = 0;
        return 1;
      }
      return n;
    }
  }
}
