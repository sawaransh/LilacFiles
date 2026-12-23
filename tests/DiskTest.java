package in.sawaransh.lilacfiles;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

public class DiskTest {
  interface Op {
    void run() throws IOException;
  }

  static int count;

  static void reject(Op op) throws Exception {
    try {
      op.run();
      throw new AssertionError("Operation unexpectedly succeeded");
    } catch (IOException expected) {
      count++;
    }
  }

  public static void main(String[] args) throws Exception {
    File root = Files.createTempDirectory("lilac-test").toRealPath().toFile();
    try {
      for (String s : new String[] {"..", ".", "", "a/b", "../escape", ".LilacBin", "a\\b"})
        reject(() -> Disk.child(root, s));
      File a = Disk.child(root, "Notes");
      assert a.mkdir();
      File n = new File(a, "a.txt");
      Files.writeString(n.toPath(), "hello");
      reject(() -> Disk.transfer(a, new File(a, "sub"), false));
      reject(() -> Disk.transfer(n, n, true));
      File b = new File(root, "Copy");
      Disk.transfer(a, b, false);
      assert Files.readString(new File(b, "a.txt").toPath()).equals("hello");
      File c = new File(root, "Moved");
      Disk.transfer(b, c, true);
      assert !b.exists() && c.isDirectory();
      reject(() -> Disk.transfer(a, c, true));
      assert Disk.unique(a, "a.txt").getName().equals("a (1).txt");
      File card = new File(root, "Card");
      File empty = new File(card, "nested/empty");
      assert empty.mkdirs();
      File doc = new File(card, "nested/.notes");
      Files.writeString(doc.toPath(), "original");
      File target = new File(root, "Internal");
      Disk.monitor.set(bytes -> {
        if (bytes > 0) throw new IOException("Cancelled");
      });
      try {
        reject(() -> Disk.moveAcrossDrives(card, target));
      } finally {
        Disk.monitor.remove();
      }
      assert !target.exists() && empty.isDirectory();
      assert Files.readString(doc.toPath()).equals("original");
      reject(() -> Disk.moveAcrossDrives(card, c));
      assert doc.exists() && c.isDirectory();
      Disk.moveAcrossDrives(card, target);
      assert !card.exists() && new File(target, "nested/empty").isDirectory();
      assert Files.readString(new File(target, "nested/.notes").toPath()).equals("original");
      File z = new File(root, "a.zip");
      Disk.zip(List.of(a), z);
      File u = new File(root, "extracted");
      Disk.unpack(z, u);
      assert Files.readString(new File(u, "Notes/a.txt").toPath()).equals("hello");
      File gz = Disk.gzip(n, false);
      File plain = Disk.gzip(gz, true);
      assert Files.readString(plain.toPath()).equals("hello") && !plain.equals(n);
      File bad = new File(root, "bad.zip");
      try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(bad))) {
        out.putNextEntry(new ZipEntry("../outside"));
        out.write(2);
        out.closeEntry();
      }
      File x = new File(root, "x");
      reject(() -> Disk.unpack(bad, x));
      assert !x.exists() && !new File(root, "outside").exists();
      reject(() -> Disk.write(new ByteArrayInputStream(new byte[50]), x, 16));
      assert !x.exists();
      File link = new File(root, "link");
      Files.createSymbolicLink(link.toPath(), n.toPath());
      reject(() -> Disk.erase(link));
      Files.delete(link.toPath());
      assert n.exists();
      System.out.println(
          "Copy, move, duplicate naming, GZIP and ZIP round trip passed. Rejected "
              + count
              + " invalid operations.");
    } finally {
      Disk.erase(root);
    }
  }
}
