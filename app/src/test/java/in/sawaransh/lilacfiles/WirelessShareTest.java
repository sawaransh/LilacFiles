package in.sawaransh.lilacfiles;

import static org.junit.Assert.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.junit.*;

public class WirelessShareTest {
  private Path tempDir;

  @Before
  public void setUp() throws Exception {
    tempDir = Files.createTempDirectory("lilac-wireless-test");
  }

  @After
  public void tearDown() throws Exception {
    if (tempDir != null) {
      Files.walk(tempDir)
          .sorted(java.util.Comparator.reverseOrder())
          .forEach(p -> {
            try {
              Files.deleteIfExists(p);
            } catch (IOException ignored) {
            }
          });
    }
  }

  @Test
  public void qrCodeProducesValidFinderAndDarkModule() {
    QrCode q = QrCode.encode("http://192.168.1.42:8080/t/abcd1234/");
    assertTrue("QR version should be >= 2 for URL", q.size >= 25);
    assertEquals(q.size, q.modules.length);
    assertEquals(q.size, q.modules[0].length);
    // Top-left finder corners are dark.
    assertTrue(q.modules[0][0]);
    assertTrue(q.modules[0][6]);
    assertTrue(q.modules[6][0]);
    assertTrue(q.modules[6][6]);
    // Finder center is dark.
    assertTrue(q.modules[3][3]);
    // Dark module is always set at (size - 8, 8).
    assertTrue(q.modules[q.size - 8][8]);
  }

  @Test(expected = IllegalArgumentException.class)
  public void qrCodeRejectsOversizedPayload() {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < 300; i++) sb.append('x');
    QrCode.encode(sb.toString());
  }

  @Test
  public void webShareServesDownloadsRangesBlocksTraversalAndHandlesUploads() throws Exception {
    File root = tempDir.resolve("share").toFile();
    root.mkdirs();
    File secret = tempDir.resolve("secret.txt").toFile();
    Files.writeString(secret.toPath(), "TOP_SECRET");
    File hello = new File(root, "hello.txt");
    Files.writeString(hello.toPath(), "Hello Lilac!");
    File bin = new File(root, Disk.BIN);
    bin.mkdirs();
    Files.writeString(new File(bin, "trashed.txt").toPath(), "gone");

    WebShareServer srv = new WebShareServer(root, "tok12345", false);
    int port = srv.start(0);
    try {
      // Missing token -> 403
      HttpResponse r403 = http("GET", "127.0.0.1", port, "/api/list?path=/", null, null);
      assertEquals(403, r403.status);

      // Listing skips .LilacBin
      HttpResponse list =
          http("GET", "127.0.0.1", port, "/t/tok12345/api/list?path=/", null, null);
      assertEquals(200, list.status);
      assertTrue(list.body.contains("hello.txt"));
      assertFalse(list.body.contains(Disk.BIN));

      // Full download
      HttpResponse dl =
          http("GET", "127.0.0.1", port, "/t/tok12345/files/hello.txt", null, null);
      assertEquals(200, dl.status);
      assertEquals("Hello Lilac!", dl.body);

      // Range download
      HttpResponse part =
          http("GET", "127.0.0.1", port, "/t/tok12345/files/hello.txt", "Range: bytes=6-10\r\n", null);
      assertEquals(206, part.status);
      assertEquals("Lilac", part.body);

      // Path traversal blocked
      HttpResponse trav =
          http("GET", "127.0.0.1", port, "/t/tok12345/files/../secret.txt", null, null);
      assertTrue("Expected 403 or 404, got " + trav.status, trav.status == 403 || trav.status == 404);

      // Upload blocked when disabled
      HttpResponse upDenied =
          http(
              "POST",
              "127.0.0.1",
              port,
              "/t/tok12345/api/upload?path=/",
              "X-Filename: note.txt\r\n",
              "abc");
      assertEquals(403, upDenied.status);

      // Enable uploads and verify round-trip
      srv.allowUpload = true;
      HttpResponse upOk =
          http(
              "POST",
              "127.0.0.1",
              port,
              "/t/tok12345/api/upload?path=/",
              "X-Filename: note.txt\r\n",
              "Uploaded OK");
      assertEquals(201, upOk.status);
      assertEquals("Uploaded OK", Files.readString(new File(root, "note.txt").toPath()));
    } finally {
      srv.stop();
    }
  }

  @Test
  public void ftpServerAuthenticatesListsTransfersAndRespectsReadOnly() throws Exception {
    File root = tempDir.resolve("ftp").toFile();
    root.mkdirs();
    File sample = new File(root, "data.txt");
    Files.writeString(sample.toPath(), "FTP_PAYLOAD");

    FtpServer srv = new FtpServer(root, "lilac", "secret", true);
    int port = srv.start(0);
    try (Socket ctrl = new Socket("127.0.0.1", port);
        BufferedReader in =
            new BufferedReader(new InputStreamReader(ctrl.getInputStream(), StandardCharsets.UTF_8));
        BufferedWriter out =
            new BufferedWriter(new OutputStreamWriter(ctrl.getOutputStream(), StandardCharsets.UTF_8))) {
      assertTrue(in.readLine().startsWith("220"));

      // Wrong password rejected
      send(out, "USER lilac");
      assertTrue(in.readLine().startsWith("331"));
      send(out, "PASS wrong");
      assertTrue(in.readLine().startsWith("530"));

      // Valid login
      send(out, "USER lilac");
      assertTrue(in.readLine().startsWith("331"));
      send(out, "PASS secret");
      assertTrue(in.readLine().startsWith("230"));

      // PWD & SIZE
      send(out, "PWD");
      assertTrue(in.readLine().contains("\"/\""));
      send(out, "SIZE data.txt");
      assertEquals("213 11", in.readLine());

      // Read-only blocks MKD
      send(out, "MKD blocked");
      assertTrue(in.readLine().startsWith("550"));

      // EPSV + RETR
      send(out, "EPSV");
      String epsv = in.readLine();
      assertTrue(epsv.startsWith("229"));
      int dataPort = Integer.parseInt(epsv.split("\\|")[3]);
      send(out, "RETR data.txt");
      assertTrue(in.readLine().startsWith("150"));
      try (Socket data = new Socket("127.0.0.1", dataPort)) {
        String payload = new String(data.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals("FTP_PAYLOAD", payload);
      }
      assertTrue(in.readLine().startsWith("226"));

      // Traversal rejected
      send(out, "SIZE ../outside.txt");
      assertTrue(in.readLine().startsWith("550"));

      send(out, "QUIT");
      assertTrue(in.readLine().startsWith("221"));
    } finally {
      srv.stop();
    }
  }

  private static void send(BufferedWriter out, String cmd) throws IOException {
    out.write(cmd + "\r\n");
    out.flush();
  }

  private static final class HttpResponse {
    final int status;
    final String body;

    HttpResponse(int status, String body) {
      this.status = status;
      this.body = body;
    }
  }

  private static HttpResponse http(
      String method, String host, int port, String path, String extraHeaders, String body)
      throws IOException {
    try (Socket s = new Socket(host, port)) {
      s.setSoTimeout(5000);
      byte[] bodyBytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
      StringBuilder req = new StringBuilder();
      req.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
      req.append("Host: ").append(host).append(':').append(port).append("\r\n");
      if (extraHeaders != null) req.append(extraHeaders);
      if (bodyBytes.length > 0) req.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
      req.append("Connection: close\r\n\r\n");
      OutputStream out = s.getOutputStream();
      out.write(req.toString().getBytes(StandardCharsets.ISO_8859_1));
      if (bodyBytes.length > 0) out.write(bodyBytes);
      out.flush();

      byte[] raw = s.getInputStream().readAllBytes();
      String text = new String(raw, StandardCharsets.UTF_8);
      int split = text.indexOf("\r\n\r\n");
      String head = split < 0 ? text : text.substring(0, split);
      String resBody = split < 0 ? "" : text.substring(split + 4);
      int status = Integer.parseInt(head.split(" ")[1]);
      return new HttpResponse(status, resBody);
    }
  }
}
