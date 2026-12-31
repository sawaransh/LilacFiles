package in.sawaransh.lilacfiles;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.zip.*;

final class Disk {
  static final String BIN = ".LilacBin";

  static String ext(File f) {
    String s = f.getName();
    int p = s.lastIndexOf('.');
    return p <= 0 ? "" : s.substring(p + 1).toLowerCase(Locale.ROOT);
  }

  private static final Map<String, Integer> KINDS = new HashMap<>();

  static {
    String[] groups = {
      "jpg jpeg jpe jfif heic heif png webp gif avif bmp ico cur tif tiff dng cr2 nef arw orf rw2 pef srw raf psd ppm pgm pbm",
      "mp4 mov webm mkv avi 3gp m4v ogv",
      "mp3 wav flac opus ogg oga aac m4a mid midi",
      "pdf doc dot docx docm dotx dotm ppt pps pot pptx pptm ppsx ppsm potx potm xls xlt xlsx xlsm xltx xltm md mdx markdown csv tsv rtf txt odt ott ods ots odp otp epub json jsonc xml html htm xhtml svg svgz vcf ics pem crt cer der",
      "zip jar tar rar gz tgz 7z bz2 tbz2 xz txz zst cbz lzip",
      "apk apks apkm xapk"
    };
    for (int i = 0; i < groups.length; i++)
      for (String extension : groups[i].split(" ")) KINDS.put(extension, i);
  }

  static int kind(File f) {
    return f.isDirectory() ? -1 : fileKind(f);
  }

  static int fileKind(File f) {
    return KINDS.getOrDefault(ext(f), 6);
  }

  static boolean inside(File base, File f) throws IOException {
    return f.getCanonicalFile().toPath().startsWith(base.getCanonicalFile().toPath());
  }

  static void check(boolean ok, String msg) throws IOException {
    if (!ok) throw new IOException(msg);
  }

  static void safe(File f) throws IOException {
    check(
        !Files.isSymbolicLink(f.toPath()) && f.getCanonicalFile().equals(f.getAbsoluteFile()),
        "Links and indirect paths are unsupported");
  }

  static File child(File dir, String name) throws IOException {
    name = name.trim();
    check(
        !name.isEmpty()
            && !name.equals(".")
            && !name.equals("..")
            && !name.equalsIgnoreCase(BIN)
            && !name.contains("/")
            && !name.contains("\\")
            && name.indexOf(0) < 0,
        "Choose a valid name");
    safe(dir);
    File out = new File(dir, name);
    safe(out);
    return out;
  }

  static File unique(File parent, String name) throws IOException {
    File dest = child(parent, name);
    int dot = name.lastIndexOf('.');
    if (dot <= 0) dot = name.length();
    for (int i = 1; dest.exists(); i++) {
      check(i < 10000, "Too many copies");
      dest = child(parent, name.substring(0, dot) + " (" + i + ")" + name.substring(dot));
    }
    return dest;
  }

  static File[] list(File dir) throws IOException {
    safe(dir);
    File[] items = dir.listFiles();
    check(items != null, "Cannot read " + dir.getName());
    return items;
  }

  interface Monitor {
    void step(int bytes) throws IOException;

    default void progress(int count, int total) {}
  }

  static final ThreadLocal<Monitor> monitor = new ThreadLocal<>();

  static void checkpoint(int n) throws IOException {
    Monitor target = monitor.get();
    if (target != null) target.step(n);
  }

  static long pump(InputStream in, OutputStream out, long limit) throws IOException {
    byte[] buf = new byte[65536];
    int n;
    long total = 0;
    while ((n = in.read(buf)) != -1) {
      check(!Thread.currentThread().isInterrupted(), "Operation stopped");
      total += n;
      check(total <= limit, "Archive exceeds the extraction limit");
      checkpoint(n);
      out.write(buf, 0, n);
    }
    return total;
  }

  static void write(InputStream input, File dest, long max) throws IOException {
    safe(dest);
    check(dest.createNewFile(), "Name already taken");
    try (OutputStream out = new FileOutputStream(dest)) {
      pump(input, out, max);
    } catch (IOException | RuntimeException e) {
      dest.delete();
      throw e;
    }
  }

  static void erase(File f) throws IOException {
    safe(f);
    // Walk deep trees without consuming the Java call stack or following links.
    Files.walkFileTree(
        f.toPath(),
        new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
          @Override
          public java.nio.file.FileVisitResult visitFile(
              java.nio.file.Path path, java.nio.file.attribute.BasicFileAttributes attrs)
              throws IOException {
            check(!attrs.isSymbolicLink(), "Links are unsupported");
            Files.delete(path);
            return java.nio.file.FileVisitResult.CONTINUE;
          }

          @Override
          public java.nio.file.FileVisitResult postVisitDirectory(
              java.nio.file.Path path, IOException error) throws IOException {
            if (error != null) throw error;
            Files.delete(path);
            return java.nio.file.FileVisitResult.CONTINUE;
          }
        });
  }

  private static final class MovedEntry {
    final File source, target;
    final BasicFileAttributes original, copy;

    MovedEntry(File source, File target, BasicFileAttributes original) throws IOException {
      this.source = source;
      this.target = target;
      this.original = original;
      copy =
          Files.readAttributes(
              target.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }

    void verify() throws IOException {
      unchanged(source, original);
      unchanged(target, copy);
    }

    static void unchanged(File file, BasicFileAttributes expected) throws IOException {
      safe(file);
      BasicFileAttributes now =
          Files.readAttributes(file.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      check(
          Objects.equals(expected.fileKey(), now.fileKey())
              && now.isRegularFile()
              && now.size() == expected.size()
              && now.lastModifiedTime().equals(expected.lastModifiedTime()),
          "File changed during move: " + file.getName());
    }
  }

  // Finish the entire copy before committing any source removals. Never recursively
  // erase the source, since another app may add files while the transfer runs.
  static void moveAcrossDrives(File src, File dest) throws IOException {
    safe(src);
    safe(dest);
    check(!inside(src, dest), "Choose a location outside this folder");
    List<File> created = new ArrayList<>();
    List<File> directories = new ArrayList<>();
    List<MovedEntry> files = new ArrayList<>();
    try {
      Files.walkFileTree(
          src.toPath(),
          new SimpleFileVisitor<Path>() {
            File target(Path path) throws IOException {
              checkpoint(0);
              safe(path.toFile());
              File out = dest.toPath().resolve(src.toPath().relativize(path)).toFile();
              safe(out);
              return out;
            }

            @Override
            public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attrs)
                throws IOException {
              File out = target(path);
              check(out.mkdir(), "Cannot create " + out.getName());
              created.add(out);
              directories.add(path.toFile());
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path path, BasicFileAttributes attrs)
                throws IOException {
              File out = target(path);
              check(attrs.isRegularFile(), "Unsupported file");
              check(out.createNewFile(), "Name already taken");
              created.add(out);
              try (InputStream in = new FileInputStream(path.toFile());
                  FileOutputStream stream = new FileOutputStream(out)) {
                check(pump(in, stream, Long.MAX_VALUE) == attrs.size(), "Source size changed");
                stream.getFD().sync();
              }
              check(out.length() == attrs.size(), "Incomplete copy");
              out.setLastModified(attrs.lastModifiedTime().toMillis());
              files.add(new MovedEntry(path.toFile(), out, attrs));
              return FileVisitResult.CONTINUE;
            }
          });
      for (MovedEntry entry : files) {
        checkpoint(0);
        entry.verify();
      }
      checkpoint(0);
    } catch (IOException | RuntimeException failure) {
      for (int i = created.size() - 1; i >= 0; i--) created.get(i).delete();
      throw failure;
    }

    // After the first removal the destination may contain the only remaining copy.
    try {
      for (MovedEntry entry : files) {
        entry.verify();
        Files.delete(entry.source.toPath());
      }
      for (int i = directories.size() - 1; i >= 0; i--) {
        File dir = directories.get(i);
        safe(dir);
        check(dir.isDirectory(), "Folder changed");
        Files.delete(dir.toPath());
      }
    } catch (IOException | RuntimeException failure) {
      throw new IOException(
          "Copied to " + dest + ". Some originals could not be removed.", failure);
    }
  }

  static void transfer(File src, File dest, boolean moving) throws IOException {
    checkpoint(0);
    safe(src);
    safe(dest);
    check(!inside(src, dest), "Choose a location outside this folder");
    check(!dest.exists(), "Destination already exists");
    if (moving) {
      check(src.renameTo(dest), "Move failed. Check folder permissions.");
      return;
    }
    if (src.isDirectory()) {
      check(dest.mkdir(), "Cannot create folder");
      try {
        for (File f : list(src))
          if (!f.getName().equals(BIN)) transfer(f, child(dest, f.getName()), false);
      } catch (IOException | RuntimeException e) {
        erase(dest);
        throw e;
      }
    } else {
      check(src.isFile(), "Unsupported file");
      try (InputStream in = new FileInputStream(src)) {
        write(in, dest, Long.MAX_VALUE);
      }
    }
    dest.setLastModified(src.lastModified());
  }

  static void add(ZipOutputStream z, File f, String prefix) throws IOException {
    safe(f);
    checkpoint(0);
    String key = prefix + f.getName();
    if (f.isDirectory()) {
      z.putNextEntry(new ZipEntry(key + "/"));
      z.closeEntry();
      for (File file : list(f)) if (!file.getName().equalsIgnoreCase(BIN)) add(z, file, key + "/");
    } else {
      z.putNextEntry(new ZipEntry(key));
      try (InputStream in = new FileInputStream(f)) {
        pump(in, z, Long.MAX_VALUE);
      }
      z.closeEntry();
    }
  }

  static void zip(List<File> files, File dest) throws IOException {
    safe(dest);
    for (File f : files) check(!inside(f, dest), "Archive cannot contain itself");
    check(dest.createNewFile(), "File already exists");
    try (ZipOutputStream z =
        new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(dest)))) {
      for (File f : files) add(z, f, "");
    } catch (IOException | RuntimeException e) {
      dest.delete();
      throw e;
    }
  }

  static File gzip(File input, boolean decode) throws IOException {
    safe(input);
    check(input.isFile(), "Choose a file");
    String name = input.getName();
    File target =
        unique(
            input.getParentFile(),
            decode
                ? name.substring(0, name.lastIndexOf('.'))
                    + (ext(input).equals("tgz") ? ".tar" : "")
                : name + ".gz");
    try (InputStream raw = new BufferedInputStream(new FileInputStream(input))) {
      if (decode) {
        try (GZIPInputStream in = new GZIPInputStream(raw)) {
          write(in, target, 2147483648L);
        }
      } else {
        check(target.createNewFile(), "File exists");
        try (GZIPOutputStream out =
            new GZIPOutputStream(new BufferedOutputStream(new FileOutputStream(target)))) {
          pump(raw, out, Long.MAX_VALUE);
        } catch (IOException | RuntimeException fail) {
          target.delete();
          throw fail;
        }
      }
    }
    return target;
  }

  static File extractEntry(File archive, String prefix, String name, File folder, long limit)
      throws IOException {
    safe(archive);
    File out = unique(folder, name);
    try (ZipFile zip = new ZipFile(archive)) {
      ZipEntry entry = zip.getEntry(prefix + name);
      check(entry != null && !entry.isDirectory(), "Entry unavailable");
      check(entry.getSize() <= limit, "Entry exceeds the size limit");
      try (CheckedInputStream in = new CheckedInputStream(zip.getInputStream(entry), new CRC32())) {
        write(in, out, limit);
        if (out.length() != entry.getSize() || in.getChecksum().getValue() != entry.getCrc()) {
          out.delete();
          throw new IOException("Corrupt ZIP entry");
        }
      }
    }
    return out;
  }

  static void unpack(File archive, File dest) throws IOException {
    safe(archive);
    safe(dest);
    try (ZipFile z = new ZipFile(archive)) {
      check(z.size() <= 10000, "Too many ZIP entries");
      check(dest.mkdir(), "Cannot create extraction folder");
      long left = 2147483648L;
      try {
        Enumeration<? extends ZipEntry> items = z.entries();
        while (items.hasMoreElements()) {
          checkpoint(0);
          ZipEntry e = items.nextElement();
          String name = e.getName();
          check(
              !name.startsWith("/") && !name.contains("\\") && name.split("/").length < 100,
              "Unsafe archive path");
          File file = dest;
          for (String part : name.split("/")) file = child(file, part);
          check(!file.equals(dest) && inside(dest, file), "Invalid ZIP path");
          File p = e.isDirectory() ? file : file.getParentFile();
          check(p.isDirectory() || p.mkdirs(), "Invalid folder in ZIP");
          if (!e.isDirectory()) {
            try (CheckedInputStream in = new CheckedInputStream(z.getInputStream(e), new CRC32())) {
              write(in, file, left);
              left -= file.length();
              check(
                  in.getChecksum().getValue() == e.getCrc() && file.length() == e.getSize(),
                  "Corrupt ZIP entry");
            }
          }
        }
      } catch (IOException | RuntimeException e) {
        erase(dest);
        throw e;
      }
    }
  }
}
