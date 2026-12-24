package in.sawaransh.lilacfiles;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/**
 * Lightweight zero-dependency RFC 959 passive-mode FTP server.
 * Jailed strictly inside root with optional read-only mode.
 */
final class FtpServer {
  private static final String PASS_CHARS = "abcdefghjkmnpqrstuvwxyz23456789";

  final File root;
  final String username;
  final String password;
  volatile boolean readOnly;
  private ServerSocket server;
  private ExecutorService pool;
  private volatile boolean running;
  private int boundPort;

  FtpServer(File root, String username, String password, boolean readOnly) throws IOException {
    this.root = root.getCanonicalFile();
    this.username = username == null || username.isEmpty() ? "lilac" : username;
    this.password = password == null || password.isEmpty() ? newPassword() : password;
    this.readOnly = readOnly;
  }

  static String newPassword() {
    SecureRandom r = new SecureRandom();
    StringBuilder sb = new StringBuilder(6);
    for (int i = 0; i < 6; i++) sb.append(PASS_CHARS.charAt(r.nextInt(PASS_CHARS.length())));
    return sb.toString();
  }

  synchronized int start(int preferredPort) throws IOException {
    if (running) return boundPort;
    try {
      server = new ServerSocket();
      server.setReuseAddress(true);
      server.bind(new InetSocketAddress(preferredPort));
    } catch (IOException e) {
      server = new ServerSocket(0);
    }
    boundPort = server.getLocalPort();
    running = true;
    pool =
        new ThreadPoolExecutor(
            1, 8, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(32),
            r -> {
              Thread t = new Thread(r, "lilac-ftp");
              t.setDaemon(true);
              return t;
            });
    Thread accept =
        new Thread(
            () -> {
              while (running) {
                try {
                  Socket s = server.accept();
                  s.setSoTimeout(60000);
                  pool.execute(() -> new Session(s).run());
                } catch (IOException ignored) {
                  if (!running) break;
                }
              }
            },
            "lilac-ftp-accept");
    accept.setDaemon(true);
    accept.start();
    return boundPort;
  }

  synchronized void stop() {
    running = false;
    try {
      if (server != null) server.close();
    } catch (IOException ignored) {
    }
    server = null;
    if (pool != null) {
      pool.shutdownNow();
      pool = null;
    }
  }

  boolean isRunning() {
    return running;
  }

  int getPort() {
    return boundPort;
  }

  private final class Session {
    final Socket control;
    BufferedReader in;
    BufferedWriter out;
    ServerSocket passive;
    File cwd = root;
    String pendingUser;
    boolean authed;
    File renameFrom;

    Session(Socket s) {
      this.control = s;
    }

    void run() {
      try (Socket s = control) {
        in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        out = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));
        reply(220, "Lilac Files FTP ready");
        String line;
        while (running && (line = in.readLine()) != null) {
          int sp = line.indexOf(' ');
          String cmd = (sp < 0 ? line : line.substring(0, sp)).toUpperCase(Locale.ROOT);
          String arg = sp < 0 ? "" : line.substring(sp + 1);
          if (!dispatch(cmd, arg)) break;
        }
      } catch (IOException ignored) {
      } finally {
        closePassive();
      }
    }

    boolean dispatch(String cmd, String arg) throws IOException {
      switch (cmd) {
        case "USER":
          pendingUser = arg.trim();
          authed = false;
          reply(331, "Password required");
          return true;
        case "PASS":
          if (pendingUser != null && secureEquals(pendingUser, username) && secureEquals(arg, password)) {
            authed = true;
            reply(230, "Logged in");
          } else {
            authed = false;
            reply(530, "Login incorrect");
          }
          return true;
        case "SYST":
          reply(215, "UNIX Type: L8");
          return true;
        case "FEAT":
          out.write("211-Features:\r\n UTF8\r\n SIZE\r\n MDTM\r\n EPSV\r\n PASV\r\n211 End\r\n");
          out.flush();
          return true;
        case "OPTS":
          reply(200, "OK");
          return true;
        case "NOOP":
          reply(200, "OK");
          return true;
        case "QUIT":
          reply(221, "Bye");
          return false;
        default:
          break;
      }
      if (!authed) {
        reply(530, "Please login with USER and PASS");
        return true;
      }
      switch (cmd) {
        case "TYPE":
          reply(200, "Type set to " + arg);
          return true;
        case "PWD":
        case "XPWD":
          reply(257, "\"" + relative(cwd) + "\" is current directory");
          return true;
        case "CWD":
        case "XCWD": {
          File target = resolve(arg);
          if (target != null && target.isDirectory()) {
            cwd = target;
            reply(250, "Directory changed");
          } else reply(550, "Directory not found");
          return true;
        }
        case "CDUP": {
          if (!cwd.equals(root)) {
            File parent = cwd.getParentFile();
            if (parent != null && parent.getCanonicalFile().toPath().startsWith(root.toPath()))
              cwd = parent.getCanonicalFile();
          }
          reply(250, "Directory changed");
          return true;
        }
        case "PASV":
          openPassive(false);
          return true;
        case "EPSV":
          openPassive(true);
          return true;
        case "LIST":
        case "NLST":
          sendListing(arg, cmd.equals("LIST"));
          return true;
        case "SIZE": {
          File f = resolve(arg);
          if (f != null && f.isFile()) reply(213, String.valueOf(f.length()));
          else reply(550, "File not found");
          return true;
        }
        case "MDTM": {
          File f = resolve(arg);
          if (f != null && f.exists()) {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);
            fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
            reply(213, fmt.format(new Date(f.lastModified())));
          } else reply(550, "File not found");
          return true;
        }
        case "RETR":
          retrieve(arg);
          return true;
        case "STOR":
          store(arg);
          return true;
        case "MKD":
        case "XMKD":
          if (readOnly) {
            reply(550, "Read-only mode");
          } else {
            File d = resolve(arg);
            if (d != null && d.mkdirs()) reply(257, "\"" + relative(d) + "\" created");
            else reply(550, "Cannot create directory");
          }
          return true;
        case "DELE":
          if (readOnly) {
            reply(550, "Read-only mode");
          } else {
            File f = resolve(arg);
            if (f != null && f.isFile() && f.delete()) reply(250, "Deleted");
            else reply(550, "Cannot delete file");
          }
          return true;
        case "RMD":
        case "XRMD":
          if (readOnly) {
            reply(550, "Read-only mode");
          } else {
            File d = resolve(arg);
            if (d != null && d.isDirectory() && !d.equals(root) && d.delete()) reply(250, "Removed");
            else reply(550, "Cannot remove directory");
          }
          return true;
        case "RNFR":
          if (readOnly) reply(550, "Read-only mode");
          else {
            File f = resolve(arg);
            if (f != null && f.exists() && !f.equals(root)) {
              renameFrom = f;
              reply(350, "Ready for destination name");
            } else reply(550, "File not found");
          }
          return true;
        case "RNTO":
          if (readOnly || renameFrom == null) reply(550, "Rename not allowed");
          else {
            File to = resolve(arg);
            boolean ok = to != null && !to.exists() && renameFrom.renameTo(to);
            renameFrom = null;
            reply(ok ? 250 : 550, ok ? "Renamed" : "Rename failed");
          }
          return true;
        default:
          reply(502, "Command not implemented");
          return true;
      }
    }

    void openPassive(boolean extended) throws IOException {
      closePassive();
      passive = new ServerSocket(0, 1, control.getLocalAddress());
      passive.setSoTimeout(30000);
      int p = passive.getLocalPort();
      if (extended) {
        reply(229, "Entering Extended Passive Mode (|||" + p + "|)");
      } else {
        byte[] ip = control.getLocalAddress().getAddress();
        if (ip.length != 4) ip = new byte[] {127, 0, 0, 1};
        reply(
            227,
            String.format(
                Locale.US,
                "Entering Passive Mode (%d,%d,%d,%d,%d,%d)",
                ip[0] & 255,
                ip[1] & 255,
                ip[2] & 255,
                ip[3] & 255,
                p >>> 8,
                p & 255));
      }
    }

    void closePassive() {
      if (passive != null) {
        try {
          passive.close();
        } catch (IOException ignored) {
        }
        passive = null;
      }
    }

    Socket acceptData() throws IOException {
      if (passive == null) {
        reply(425, "Use PASV or EPSV first");
        return null;
      }
      try {
        Socket data = passive.accept();
        data.setSoTimeout(30000);
        return data;
      } finally {
        closePassive();
      }
    }

    void sendListing(String arg, boolean detailed) throws IOException {
      String trimmed = arg.trim();
      if (trimmed.startsWith("-")) trimmed = "";
      File dir = trimmed.isEmpty() ? cwd : resolve(trimmed);
      if (dir == null || !dir.isDirectory()) {
        reply(550, "Directory not found");
        return;
      }
      File[] files = dir.listFiles();
      if (files == null) {
        reply(550, "Cannot list directory");
        return;
      }
      reply(150, "Opening data connection");
      SimpleDateFormat df = new SimpleDateFormat("MMM dd HH:mm", Locale.US);
      try (Socket data = acceptData()) {
        if (data == null) return;
        BufferedWriter w =
            new BufferedWriter(new OutputStreamWriter(data.getOutputStream(), StandardCharsets.UTF_8));
        for (File f : files) {
          if (f.getName().equalsIgnoreCase(Disk.BIN) || Files.isSymbolicLink(f.toPath())) continue;
          if (detailed) {
            String perm = f.isDirectory() ? "drwxr-xr-x" : "-rw-r--r--";
            w.write(
                String.format(
                    Locale.US,
                    "%s 1 lilac lilac %12d %s %s\r\n",
                    perm,
                    f.isDirectory() ? 0 : f.length(),
                    df.format(new Date(f.lastModified())),
                    f.getName()));
          } else {
            w.write(f.getName() + "\r\n");
          }
        }
        w.flush();
      }
      reply(226, "Transfer complete");
    }

    void retrieve(String arg) throws IOException {
      File f = resolve(arg);
      if (f == null || !f.isFile()) {
        reply(550, "File not found");
        return;
      }
      reply(150, "Opening data connection");
      try (Socket data = acceptData()) {
        if (data == null) return;
        try (InputStream fis = new FileInputStream(f);
            OutputStream dos = data.getOutputStream()) {
          byte[] buf = new byte[65536];
          int n;
          while ((n = fis.read(buf)) != -1) dos.write(buf, 0, n);
          dos.flush();
        }
      }
      reply(226, "Transfer complete");
    }

    void store(String arg) throws IOException {
      if (readOnly) {
        reply(550, "Read-only mode");
        return;
      }
      File f = resolve(arg);
      if (f == null || f.getName().equalsIgnoreCase(Disk.BIN)) {
        reply(550, "Invalid path");
        return;
      }
      reply(150, "Opening data connection");
      try (Socket data = acceptData()) {
        if (data == null) return;
        try (InputStream dis = data.getInputStream();
            OutputStream fos = new FileOutputStream(f)) {
          byte[] buf = new byte[65536];
          int n;
          while ((n = dis.read(buf)) != -1) fos.write(buf, 0, n);
        }
      }
      reply(226, "Transfer complete");
    }

    File resolve(String arg) throws IOException {
      if (arg == null) return null;
      arg = arg.trim();
      if (arg.isEmpty() || arg.indexOf(0) >= 0) return null;
      File base = arg.startsWith("/") ? root : cwd;
      String rel = arg.startsWith("/") ? arg.substring(1) : arg;
      File candidate = rel.isEmpty() ? base : new File(base, rel);
      if (Files.isSymbolicLink(candidate.toPath())) return null;
      File canonical = candidate.getCanonicalFile();
      if (!canonical.toPath().startsWith(root.toPath())) return null;
      return canonical;
    }

    String relative(File canonical) {
      String b = root.getPath();
      String p = canonical.getPath();
      if (p.equals(b)) return "/";
      return p.substring(b.length()).replace('\\', '/');
    }

    void reply(int code, String msg) throws IOException {
      out.write(code + " " + msg + "\r\n");
      out.flush();
    }
  }

  private static boolean secureEquals(String a, String b) {
    return MessageDigest.isEqual(
        a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
  }
}
