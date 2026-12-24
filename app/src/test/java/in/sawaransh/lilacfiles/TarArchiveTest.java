package in.sawaransh.lilacfiles;

import static org.junit.Assert.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.*;

public class TarArchiveTest {
  private Path tempDir;

  @Before
  public void setUp() throws Exception {
    tempDir = Files.createTempDirectory("lilac-tar-test").toRealPath();
  }

  @After
  public void tearDown() throws Exception {
    if (tempDir != null) {
      Files.walk(tempDir)
          .sorted(Comparator.reverseOrder())
          .forEach(p -> {
            try {
              Files.deleteIfExists(p);
            } catch (IOException ignored) {
            }
          });
    }
  }

  @Test
  public void createsListsAndExtractsTarAndTarGz() throws Exception {
    File srcDir = tempDir.resolve("src").toFile();
    File nested = new File(srcDir, "docs");
    nested.mkdirs();
    File a = new File(srcDir, "hello.txt");
    File b = new File(nested, "notes.md");
    Files.writeString(a.toPath(), "Hello TAR world!");
    Files.writeString(b.toPath(), "# Nested notes\nLine 2");

    // Plain TAR
    File tar = tempDir.resolve("bundle.tar").toFile();
    TarArchive.create(Collections.singletonList(srcDir), tar, false);
    assertTrue(TarArchive.isTar(tar));
    assertFalse(TarArchive.isGzipped(tar));
    assertEquals("bundle", TarArchive.baseName(tar));

    TreeMap<String, Long> tarEntries = TarArchive.list(tar);
    assertEquals(Long.valueOf(a.length()), tarEntries.get("src/hello.txt"));
    assertEquals(Long.valueOf(b.length()), tarEntries.get("src/docs/notes.md"));

    File outTar = tempDir.resolve("out-tar").toFile();
    TarArchive.extractAll(tar, outTar);
    assertEquals("Hello TAR world!", Files.readString(new File(outTar, "src/hello.txt").toPath()));
    assertEquals("# Nested notes\nLine 2", Files.readString(new File(outTar, "src/docs/notes.md").toPath()));

    // Gzipped TAR (.tar.gz)
    File tgz = tempDir.resolve("bundle.tar.gz").toFile();
    TarArchive.create(Collections.singletonList(srcDir), tgz, true);
    assertTrue(TarArchive.isTar(tgz));
    assertTrue(TarArchive.isGzipped(tgz));
    assertEquals("bundle", TarArchive.baseName(tgz));

    File outTgz = tempDir.resolve("out-tgz").toFile();
    TarArchive.extractAll(tgz, outTgz);
    assertEquals("Hello TAR world!", Files.readString(new File(outTgz, "src/hello.txt").toPath()));
  }

  @Test(expected = IOException.class)
  public void blocksTraversalEntries() throws Exception {
    File evil = tempDir.resolve("evil.tar").toFile();
    try (OutputStream out = new FileOutputStream(evil)) {
      byte[] header = new byte[512];
      byte[] name = "../escape.txt".getBytes(StandardCharsets.UTF_8);
      System.arraycopy(name, 0, header, 0, name.length);
      System.arraycopy("00000000005\0".getBytes(StandardCharsets.US_ASCII), 0, header, 124, 12);
      header[156] = '0';
      out.write(header);
      byte[] payload = new byte[512];
      System.arraycopy("pwned".getBytes(StandardCharsets.UTF_8), 0, payload, 0, 5);
      out.write(payload);
      out.write(new byte[1024]);
    }
    TarArchive.extractAll(evil, tempDir.resolve("dest").toFile());
  }
}
