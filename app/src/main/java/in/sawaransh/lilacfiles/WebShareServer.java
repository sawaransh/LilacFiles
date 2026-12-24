package in.sawaransh.lilacfiles;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

/**
 * Lightweight zero-dependency HTTP/1.1 LAN file sharing server.
 * All requests are scoped under /t/<token>/ and strictly jailed inside root.
 */
final class WebShareServer {
  private static final String TOKEN_CHARS = "abcdefghjkmnpqrstuvwxyz23456789";
  private static final long MAX_UPLOAD_BYTES = 2L * 1024 * 1024 * 1024;
  private static final Map<String, String> MIME = new HashMap<>();

  static {
    MIME.put("html", "text/html; charset=utf-8");
    MIME.put("htm", "text/html; charset=utf-8");
    MIME.put("css", "text/css; charset=utf-8");
    MIME.put("js", "application/javascript; charset=utf-8");
    MIME.put("json", "application/json; charset=utf-8");
    MIME.put("txt", "text/plain; charset=utf-8");
    MIME.put("md", "text/plain; charset=utf-8");
    MIME.put("xml", "application/xml; charset=utf-8");
    MIME.put("csv", "text/csv; charset=utf-8");
    MIME.put("pdf", "application/pdf");
    MIME.put("png", "image/png");
    MIME.put("jpg", "image/jpeg");
    MIME.put("jpeg", "image/jpeg");
    MIME.put("gif", "image/gif");
    MIME.put("webp", "image/webp");
    MIME.put("svg", "image/svg+xml");
    MIME.put("mp3", "audio/mpeg");
    MIME.put("flac", "audio/flac");
    MIME.put("wav", "audio/wav");
    MIME.put("ogg", "audio/ogg");
    MIME.put("m4a", "audio/mp4");
    MIME.put("mp4", "video/mp4");
    MIME.put("webm", "video/webm");
    MIME.put("mkv", "video/x-matroska");
    MIME.put("zip", "application/zip");
    MIME.put("tar", "application/x-tar");
    MIME.put("gz", "application/gzip");
    MIME.put("apk", "application/vnd.android.package-archive");
  }

  final File root;
  final String token;
  volatile boolean allowUpload;
  private ServerSocket server;
  private ExecutorService pool;
  private volatile boolean running;
  private int boundPort;

  WebShareServer(File root, String token, boolean allowUpload) throws IOException {
    this.root = root.getCanonicalFile();
    this.token = token == null || token.isEmpty() ? newToken() : token;
    this.allowUpload = allowUpload;
  }

  static String newToken() {
    SecureRandom r = new SecureRandom();
    StringBuilder sb = new StringBuilder(8);
    for (int i = 0; i < 8; i++) sb.append(TOKEN_CHARS.charAt(r.nextInt(TOKEN_CHARS.length())));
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
            2, 12, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(64),
            r -> {
              Thread t = new Thread(r, "lilac-webshare");
              t.setDaemon(true);
              return t;
            },
            new ThreadPoolExecutor.AbortPolicy());
    Thread accept =
        new Thread(
            () -> {
              while (running) {
                try {
                  Socket s = server.accept();
                  s.setSoTimeout(30000);
                  pool.execute(() -> handle(s));
                } catch (RejectedExecutionException ignored) {
                  // Too many concurrent clients.
                } catch (IOException ignored) {
                  if (!running) break;
                }
              }
            },
            "lilac-webshare-accept");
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

  String baseUrl(String host) {
    return "http://" + host + ":" + boundPort + "/t/" + token + "/";
  }

  private void handle(Socket socket) {
    try (Socket s = socket;
        BufferedInputStream in = new BufferedInputStream(s.getInputStream());
        OutputStream out = new BufferedOutputStream(s.getOutputStream())) {
      String requestLine = readLine(in, 8192);
      if (requestLine == null || requestLine.isEmpty()) return;
      String[] parts = requestLine.split(" ");
      if (parts.length < 2) {
        sendText(out, 400, "Bad Request", "Bad Request");
        return;
      }
      String method = parts[0].toUpperCase(Locale.ROOT);
      String rawTarget = parts[1];

      Map<String, String> headers = new HashMap<>();
      String line;
      int headerCount = 0;
      while ((line = readLine(in, 8192)) != null && !line.isEmpty()) {
        if (++headerCount > 100) {
          sendText(out, 431, "Request Header Fields Too Large", "Too many headers");
          return;
        }
        int colon = line.indexOf(':');
        if (colon > 0) {
          headers.put(
              line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
              line.substring(colon + 1).trim());
        }
      }

      String pathPart = rawTarget;
      String queryPart = "";
      int q = rawTarget.indexOf('?');
      if (q >= 0) {
        pathPart = rawTarget.substring(0, q);
        queryPart = rawTarget.substring(q + 1);
      }

      String prefix = "/t/" + token;
      if (!pathPart.startsWith(prefix + "/") && !pathPart.equals(prefix)) {
        sendText(out, 403, "Forbidden", "Access denied. Scan the QR code from Lilac Files.");
        return;
      }
      // Constant-time re-check against the exact token segment.
      String givenToken = pathPart.substring(3, Math.min(pathPart.length(), 3 + token.length()));
      if (!MessageDigest.isEqual(
          givenToken.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
        sendText(out, 403, "Forbidden", "Invalid share token.");
        return;
      }

      String subPath = pathPart.length() <= prefix.length() ? "/" : pathPart.substring(prefix.length());
      Map<String, String> query = parseQuery(queryPart);

      if (subPath.equals("/api/list") && method.equals("GET")) {
        handleList(out, query.getOrDefault("path", "/"));
      } else if (subPath.equals("/api/upload") && (method.equals("POST") || method.equals("PUT"))) {
        handleUpload(in, out, headers, query);
      } else if (subPath.startsWith("/files/") && (method.equals("GET") || method.equals("HEAD"))) {
        String rel = decode(subPath.substring("/files/".length()));
        handleDownload(out, headers, rel, method.equals("HEAD"), query.containsKey("dl"));
      } else if (subPath.equals("/") && method.equals("GET")) {
        byte[] html = pageHtml(allowUpload).getBytes(StandardCharsets.UTF_8);
        sendBytes(out, 200, "OK", "text/html; charset=utf-8", html);
      } else {
        sendText(out, 404, "Not Found", "Not found");
      }
      out.flush();
      try {
        s.shutdownOutput();
      } catch (IOException ignored) {
      }
    } catch (Exception ignored) {
    }
  }

  private void handleList(OutputStream out, String relPath) throws IOException {
    File dir = resolveSafe(relPath);
    if (dir == null || !dir.isDirectory()) {
      sendText(out, 404, "Not Found", "Folder not found");
      return;
    }
    File[] children = dir.listFiles();
    if (children == null) {
      sendText(out, 403, "Forbidden", "Cannot read folder");
      return;
    }
    Arrays.sort(
        children,
        (a, b) -> {
          if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
          return a.getName().compareToIgnoreCase(b.getName());
        });
    String cleanRel = relativePath(dir);
    StringBuilder json = new StringBuilder();
    json.append("{\"path\":").append(jsonStr(cleanRel))
        .append(",\"canUpload\":").append(allowUpload)
        .append(",\"items\":[");
    boolean first = true;
    for (File f : children) {
      if (f.getName().equalsIgnoreCase(Disk.BIN)) continue;
      if (Files.isSymbolicLink(f.toPath())) continue;
      if (!first) json.append(',');
      first = false;
      String childRel = cleanRel.equals("/") ? f.getName() : cleanRel.substring(1) + "/" + f.getName();
      json.append("{\"name\":").append(jsonStr(f.getName()))
          .append(",\"path\":").append(jsonStr("/" + childRel))
          .append(",\"dir\":").append(f.isDirectory())
          .append(",\"size\":").append(f.isDirectory() ? 0 : f.length())
          .append(",\"mtime\":").append(f.lastModified())
          .append('}');
    }
    json.append("]}");
    sendBytes(
        out,
        200,
        "OK",
        "application/json; charset=utf-8",
        json.toString().getBytes(StandardCharsets.UTF_8));
  }

  private void handleDownload(
      OutputStream out, Map<String, String> headers, String rel, boolean headOnly, boolean forceDl)
      throws IOException {
    File f = resolveSafe(rel);
    if (f == null || !f.isFile()) {
      sendText(out, 404, "Not Found", "File not found");
      return;
    }
    long len = f.length();
    long start = 0, end = len - 1;
    boolean partial = false;
    String range = headers.get("range");
    if (range != null && range.startsWith("bytes=") && len > 0) {
      String spec = range.substring(6).trim();
      int comma = spec.indexOf(',');
      if (comma >= 0) spec = spec.substring(0, comma).trim();
      int dash = spec.indexOf('-');
      if (dash >= 0) {
        try {
          String a = spec.substring(0, dash).trim();
          String b = spec.substring(dash + 1).trim();
          if (a.isEmpty() && !b.isEmpty()) {
            long suffix = Long.parseLong(b);
            start = Math.max(0, len - suffix);
          } else if (!a.isEmpty()) {
            start = Long.parseLong(a);
            if (!b.isEmpty()) end = Math.min(len - 1, Long.parseLong(b));
          }
          if (start >= 0 && start <= end && start < len) partial = true;
        } catch (NumberFormatException ignored) {
          partial = false;
        }
      }
      if (!partial) {
        String hdr =
            "HTTP/1.1 416 Range Not Satisfiable\r\n"
                + "Content-Range: bytes */" + len + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(hdr.getBytes(StandardCharsets.US_ASCII));
        out.flush();
        return;
      }
    }
    long count = len == 0 ? 0 : (end - start + 1);
    String ext = Disk.ext(f);
    String mime = MIME.getOrDefault(ext, "application/octet-stream");
    String safeName = f.getName().replace("\"", "").replace("\r", "").replace("\n", "");
    StringBuilder h = new StringBuilder();
    h.append(partial ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n");
    h.append("Content-Type: ").append(mime).append("\r\n");
    h.append("Content-Length: ").append(count).append("\r\n");
    h.append("Accept-Ranges: bytes\r\n");
    h.append("X-Content-Type-Options: nosniff\r\n");
    h.append("Content-Disposition: ")
        .append(forceDl ? "attachment" : "inline")
        .append("; filename=\"")
        .append(safeName)
        .append("\"\r\n");
    if (partial) {
      h.append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(len).append("\r\n");
    }
    h.append("Connection: close\r\n\r\n");
    out.write(h.toString().getBytes(StandardCharsets.ISO_8859_1));
    if (!headOnly && count > 0) {
      try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
        raf.seek(start);
        byte[] buf = new byte[65536];
        long left = count;
        while (left > 0) {
          int read = raf.read(buf, 0, (int) Math.min(buf.length, left));
          if (read == -1) break;
          out.write(buf, 0, read);
          left -= read;
        }
      }
    }
    out.flush();
  }

  private void handleUpload(
      InputStream in, OutputStream out, Map<String, String> headers, Map<String, String> query)
      throws IOException {
    if (!allowUpload) {
      long len;
      try {
        len = Long.parseLong(headers.getOrDefault("content-length", "0"));
      } catch (NumberFormatException e) {
        len = 0;
      }
      if (len > 0 && len <= 65536) {
        byte[] sink = new byte[4096];
        long left = len;
        while (left > 0) {
          int n = in.read(sink, 0, (int) Math.min(sink.length, left));
          if (n == -1) break;
          left -= n;
        }
      }
      sendText(out, 403, "Forbidden", "Uploads are disabled on this device.");
      return;
    }
    File dir = resolveSafe(query.getOrDefault("path", "/"));
    if (dir == null || !dir.isDirectory()) {
      sendText(out, 404, "Not Found", "Target folder not found");
      return;
    }
    String rawName = headers.getOrDefault("x-filename", query.getOrDefault("name", ""));
    rawName = decode(rawName).trim();
    if (rawName.isEmpty()
        || rawName.contains("/")
        || rawName.contains("\\")
        || rawName.equals(".")
        || rawName.equals("..")
        || rawName.equalsIgnoreCase(Disk.BIN)
        || rawName.indexOf(0) >= 0) {
      sendText(out, 400, "Bad Request", "Invalid filename");
      return;
    }
    long contentLength;
    try {
      contentLength = Long.parseLong(headers.getOrDefault("content-length", "-1"));
    } catch (NumberFormatException e) {
      contentLength = -1;
    }
    if (contentLength < 0 || contentLength > MAX_UPLOAD_BYTES) {
      sendText(out, 411, "Length Required", "Provide a valid Content-Length");
      return;
    }
    File dest = Disk.unique(dir, rawName);
    try (OutputStream fout = new FileOutputStream(dest)) {
      byte[] buf = new byte[65536];
      long left = contentLength;
      while (left > 0) {
        int n = in.read(buf, 0, (int) Math.min(buf.length, left));
        if (n == -1) break;
        fout.write(buf, 0, n);
        left -= n;
      }
      if (left != 0) {
        fout.close();
        dest.delete();
        sendText(out, 400, "Bad Request", "Incomplete upload");
        return;
      }
    } catch (IOException e) {
      dest.delete();
      throw e;
    }
    byte[] body = ("{\"saved\":" + jsonStr(dest.getName()) + "}").getBytes(StandardCharsets.UTF_8);
    sendBytes(out, 201, "Created", "application/json; charset=utf-8", body);
  }

  private File resolveSafe(String relPath) throws IOException {
    if (relPath == null || relPath.isEmpty()) relPath = "/";
    if (relPath.indexOf(0) >= 0 || relPath.contains("\\")) return null;
    while (relPath.startsWith("/")) relPath = relPath.substring(1);
    File candidate = relPath.isEmpty() ? root : new File(root, relPath);
    if (Files.isSymbolicLink(candidate.toPath())) return null;
    File canonical = candidate.getCanonicalFile();
    if (!canonical.toPath().startsWith(root.toPath())) return null;
    return canonical;
  }

  private String relativePath(File canonical) {
    String base = root.getPath();
    String p = canonical.getPath();
    if (p.equals(base)) return "/";
    return p.substring(base.length()).replace('\\', '/');
  }

  private static String readLine(InputStream in, int max) throws IOException {
    ByteArrayOutputStream buf = new ByteArrayOutputStream();
    int b;
    while ((b = in.read()) != -1) {
      if (b == '\n') break;
      if (b != '\r') {
        if (buf.size() >= max) throw new IOException("Header line too long");
        buf.write(b);
      }
    }
    if (b == -1 && buf.size() == 0) return null;
    return new String(buf.toByteArray(), StandardCharsets.ISO_8859_1);
  }

  private static Map<String, String> parseQuery(String q) {
    Map<String, String> out = new HashMap<>();
    if (q == null || q.isEmpty()) return out;
    for (String pair : q.split("&")) {
      int eq = pair.indexOf('=');
      if (eq < 0) out.put(decode(pair), "");
      else out.put(decode(pair.substring(0, eq)), decode(pair.substring(eq + 1)));
    }
    return out;
  }

  private static String decode(String s) {
    try {
      return URLDecoder.decode(s, StandardCharsets.UTF_8.name());
    } catch (Exception e) {
      return s;
    }
  }

  private static String jsonStr(String s) {
    StringBuilder out = new StringBuilder(s.length() + 2).append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '"' || c == '\\') out.append('\\').append(c);
      else if (c == '\n') out.append("\\n");
      else if (c == '\r') out.append("\\r");
      else if (c == '\t') out.append("\\t");
      else if (c < 0x20) out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
      else out.append(c);
    }
    return out.append('"').toString();
  }

  private static void sendText(OutputStream out, int code, String reason, String body)
      throws IOException {
    sendBytes(
        out, code, reason, "text/plain; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
  }

  private static void sendBytes(
      OutputStream out, int code, String reason, String mime, byte[] body) throws IOException {
    String h =
        "HTTP/1.1 " + code + " " + reason + "\r\n"
            + "Content-Type: " + mime + "\r\n"
            + "Content-Length: " + body.length + "\r\n"
            + "X-Content-Type-Options: nosniff\r\n"
            + "Cache-Control: no-store\r\n"
            + "Connection: close\r\n\r\n";
    out.write(h.getBytes(StandardCharsets.US_ASCII));
    out.write(body);
    out.flush();
  }

  private static String pageHtml(boolean uploadEnabled) {
    return "<!doctype html><html lang='en'><head><meta charset='utf-8'>"
        + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
        + "<title>Lilac Files</title>"
        + "<style>"
        + ":root{--bg:#f6f3fa;--card:#fff;--fg:#1e1926;--sub:#6c6378;--ac:#7b52ab;--ln:#e4dcf0}"
        + "@media(prefers-color-scheme:dark){:root{--bg:#15111b;--card:#211b2a;--fg:#f1ebf8;--sub:#b0a3c4;--ac:#c7a4ff;--ln:#342b42}}"
        + "*{box-sizing:border-box}body{margin:0;font:15px/1.4 system-ui,sans-serif;background:var(--bg);color:var(--fg)}"
        + "header{padding:16px 20px;border-bottom:1px solid var(--ln);background:var(--card);display:flex;align-items:center;gap:12px;flex-wrap:wrap}"
        + "h1{margin:0;font-size:18px;font-weight:700;color:var(--ac)}"
        + "#path{font-size:13px;color:var(--sub);flex:1;word-break:break-all}"
        + "button,label.btn{background:var(--ac);color:#fff;border:0;border-radius:10px;padding:8px 14px;font-weight:600;cursor:pointer;font-size:13px}"
        + "@media(prefers-color-scheme:dark){button,label.btn{color:#15111b}}"
        + "main{max-width:860px;margin:16px auto;padding:0 16px}"
        + ".list{background:var(--card);border:1px solid var(--ln);border-radius:16px;overflow:hidden}"
        + ".row{display:flex;align-items:center;gap:12px;padding:12px 16px;border-bottom:1px solid var(--ln);text-decoration:none;color:inherit}"
        + ".row:last-child{border-bottom:0}.row:hover{background:color-mix(in srgb,var(--ac) 8%,transparent)}"
        + ".nm{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-weight:500}"
        + ".sz{font-size:12px;color:var(--sub)}"
        + ".dl{font-size:12px;color:var(--ac);text-decoration:none;padding:4px 8px;border-radius:6px}"
        + "#msg{margin:10px 0;font-size:13px;color:var(--sub)}"
        + "</style></head><body>"
        + "<header><h1>Lilac Files</h1><div id='path'>/</div>"
        + (uploadEnabled
            ? "<label class='btn'>Upload<input id='up' type='file' multiple hidden></label>"
            : "")
        + "</header><main><div id='msg'></div><div id='list' class='list'></div></main>"
        + "<script>"
        + "let cur='/';const fmt=b=>b<1024?b+' B':b<1048576?(b/1024).toFixed(1)+' KB':b<1073741824?(b/1048576).toFixed(1)+' MB':(b/1073741824).toFixed(2)+' GB';"
        + "async function load(p){cur=p;document.getElementById('path').textContent=p;"
        + "const r=await fetch('api/list?path='+encodeURIComponent(p));"
        + "if(!r.ok){document.getElementById('msg').textContent='Unable to open folder';return;}"
        + "const d=await r.json();const el=document.getElementById('list');el.innerHTML='';"
        + "if(p!=='/'){const par=p.split('/').slice(0,-1).join('/')||'/';"
        + "const a=document.createElement('a');a.className='row';a.href='#';a.innerHTML='<span class=nm>.. Parent folder</span>';"
        + "a.onclick=e=>{e.preventDefault();load(par);};el.appendChild(a);}"
        + "if(!d.items.length){el.innerHTML+='<div class=row><span class=sz>Empty folder</span></div>';return;}"
        + "for(const i of d.items){const row=document.createElement('div');row.className='row';"
        + "const link=document.createElement('a');link.className='nm';link.style.color='inherit';link.style.textDecoration='none';"
        + "if(i.dir){link.href='#';link.textContent='[DIR] '+i.name;link.onclick=e=>{e.preventDefault();load(i.path);};row.appendChild(link);}"
        + "else{const url='files'+i.path.split('/').map(encodeURIComponent).join('/');"
        + "link.href=url;link.textContent=i.name;row.appendChild(link);"
        + "const sz=document.createElement('span');sz.className='sz';sz.textContent=fmt(i.size);row.appendChild(sz);"
        + "const dl=document.createElement('a');dl.className='dl';dl.href=url+'?dl=1';dl.textContent='Download';row.appendChild(dl);}"
        + "el.appendChild(row);}}"
        + "const up=document.getElementById('up');"
        + "if(up)up.onchange=async()=>{const msg=document.getElementById('msg');"
        + "for(const f of up.files){msg.textContent='Uploading '+f.name+'…';"
        + "const r=await fetch('api/upload?path='+encodeURIComponent(cur),{method:'POST',headers:{'X-Filename':encodeURIComponent(f.name)},body:f});"
        + "msg.textContent=r.ok?'Uploaded '+f.name:'Upload failed: '+r.status;}up.value='';load(cur);};"
        + "load('/');"
        + "</script></body></html>";
  }
}
