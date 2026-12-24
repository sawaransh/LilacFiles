package in.sawaransh.lilacfiles;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Pure-Java RFC 959 passive-mode FTP client. Zero external dependencies.
 */
final class FtpClient implements Closeable {
  static final class Entry {
    final String name;
    final boolean dir;
    final long size;

    Entry(String name, boolean dir, long size) {
      this.name = name;
      this.dir = dir;
      this.size = size;
    }
  }

  private final Socket control;
  private final BufferedReader in;
  private final BufferedWriter out;
  private final String host;

  private FtpClient(String host, int port) throws IOException {
    this.host = host;
    control = new Socket();
    control.connect(new InetSocketAddress(host, port), 10000);
    control.setSoTimeout(30000);
    in = new BufferedReader(new InputStreamReader(control.getInputStream(), StandardCharsets.UTF_8));
    out = new BufferedWriter(new OutputStreamWriter(control.getOutputStream(), StandardCharsets.UTF_8));
    String greet = readReply();
    if (!greet.startsWith("220")) throw new IOException("FTP server rejected connection: " + greet);
  }

  static FtpClient connect(String host, int port, String user, String pass) throws IOException {
    FtpClient c = new FtpClient(host, port);
    try {
      String r1 = c.command("USER " + (user == null || user.isEmpty() ? "anonymous" : user));
      if (r1.startsWith("331")) {
        String r2 = c.command("PASS " + (pass == null ? "" : pass));
        if (!r2.startsWith("230")) throw new IOException("FTP login failed: " + r2);
      } else if (!r1.startsWith("230")) {
        throw new IOException("FTP user rejected: " + r1);
      }
      c.command("TYPE I");
      return c;
    } catch (IOException e) {
      c.close();
      throw e;
    }
  }

  String pwd() throws IOException {
    String r = command("PWD");
    int q1 = r.indexOf('"');
    int q2 = q1 >= 0 ? r.indexOf('"', q1 + 1) : -1;
    return (q1 >= 0 && q2 > q1) ? r.substring(q1 + 1, q2) : "/";
  }

  void cwd(String path) throws IOException {
    String r = command("CWD " + path);
    if (!r.startsWith("250")) throw new IOException("Cannot open folder: " + r);
  }

  void mkdir(String name) throws IOException {
    String r = command("MKD " + name);
    if (!r.startsWith("257") && !r.startsWith("250")) throw new IOException("Cannot create folder: " + r);
  }

  void delete(String name) throws IOException {
    String r = command("DELE " + name);
    if (!r.startsWith("250")) throw new IOException("Cannot delete file: " + r);
  }

  void rmdir(String name) throws IOException {
    String r = command("RMD " + name);
    if (!r.startsWith("250")) throw new IOException("Cannot remove folder: " + r);
  }

  List<Entry> list(String path) throws IOException {
    List<Entry> entries = new ArrayList<>();
    try (Socket data = openData()) {
      String r = command(path == null || path.isEmpty() ? "LIST" : "LIST " + path);
      if (!r.startsWith("150") && !r.startsWith("125")) {
        throw new IOException("LIST failed: " + r);
      }
      BufferedReader dr =
          new BufferedReader(new InputStreamReader(data.getInputStream(), StandardCharsets.UTF_8));
      String line;
      while ((line = dr.readLine()) != null) {
        Entry e = parseListLine(line);
        if (e != null && !e.name.equals(".") && !e.name.equals("..")) entries.add(e);
      }
    }
    readReply(); // 226 Transfer complete
    entries.sort(
        (a, b) -> {
          if (a.dir != b.dir) return a.dir ? -1 : 1;
          return a.name.compareToIgnoreCase(b.name);
        });
    return entries;
  }

  void download(String remotePath, OutputStream dest) throws IOException {
    try (Socket data = openData()) {
      String r = command("RETR " + remotePath);
      if (!r.startsWith("150") && !r.startsWith("125")) throw new IOException("Download failed: " + r);
      copy(data.getInputStream(), dest);
    }
    String done = readReply();
    if (!done.startsWith("226") && !done.startsWith("250")) {
      throw new IOException("Download incomplete: " + done);
    }
  }

  void upload(String remotePath, InputStream src) throws IOException {
    try (Socket data = openData()) {
      String r = command("STOR " + remotePath);
      if (!r.startsWith("150") && !r.startsWith("125")) throw new IOException("Upload failed: " + r);
      copy(src, data.getOutputStream());
      data.getOutputStream().flush();
    }
    String done = readReply();
    if (!done.startsWith("226") && !done.startsWith("250")) {
      throw new IOException("Upload incomplete: " + done);
    }
  }

  private Socket openData() throws IOException {
    String epsv = command("EPSV");
    int dataPort = -1;
    if (epsv.startsWith("229")) {
      int p1 = epsv.indexOf("|||");
      int p2 = p1 >= 0 ? epsv.indexOf('|', p1 + 3) : -1;
      if (p1 >= 0 && p2 > p1) {
        dataPort = Integer.parseInt(epsv.substring(p1 + 3, p2));
      }
    }
    if (dataPort < 0) {
      String pasv = command("PASV");
      if (!pasv.startsWith("227")) throw new IOException("Passive mode unsupported: " + pasv);
      int a = pasv.indexOf('(');
      int b = pasv.indexOf(')');
      String[] nums = pasv.substring(a + 1, b).split(",");
      dataPort = Integer.parseInt(nums[4].trim()) * 256 + Integer.parseInt(nums[5].trim());
    }
    Socket s = new Socket();
    s.connect(new InetSocketAddress(host, dataPort), 10000);
    s.setSoTimeout(30000);
    return s;
  }

  private String command(String cmd) throws IOException {
    out.write(cmd + "\r\n");
    out.flush();
    return readReply();
  }

  private String readReply() throws IOException {
    String line = in.readLine();
    if (line == null) throw new EOFException("FTP server closed connection");
    // Handle multi-line replies like "211-Features: ... 211 End".
    if (line.length() >= 4 && line.charAt(3) == '-') {
      String code = line.substring(0, 3) + " ";
      String next;
      while ((next = in.readLine()) != null) {
        line = next;
        if (next.startsWith(code)) break;
      }
    }
    return line;
  }

  private static Entry parseListLine(String line) {
    String s = line.trim();
    if (s.isEmpty()) return null;
    // Standard UNIX ls -l format: drwxr-xr-x 1 owner group 1234 Jan 01 12:00 filename
    if (s.charAt(0) == 'd' || s.charAt(0) == '-' || s.charAt(0) == 'l') {
      boolean dir = s.charAt(0) == 'd';
      String[] parts = s.split("\\s+", 9);
      if (parts.length >= 9) {
        long size = 0;
        try {
          size = Long.parseLong(parts[4]);
        } catch (NumberFormatException ignored) {
        }
        return new Entry(parts[8], dir, dir ? 0 : size);
      }
    }
    return new Entry(s, false, 0);
  }

  private static void copy(InputStream in, OutputStream out) throws IOException {
    byte[] buf = new byte[65536];
    int n;
    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
  }

  @Override
  public void close() {
    try {
      out.write("QUIT\r\n");
      out.flush();
    } catch (IOException ignored) {
    }
    try {
      control.close();
    } catch (IOException ignored) {
    }
  }
}
