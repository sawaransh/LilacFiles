package in.sawaransh.lilacfiles;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/**
 * Pure-Java WebDAV client supporting PROPFIND (Depth: 1), GET, PUT, MKCOL, and DELETE.
 * Uses only java.net.HttpURLConnection and regex XML parsing so it runs with zero dependencies.
 */
final class WebDavClient {
  static final class Entry {
    final String name;
    final String href;
    final boolean dir;
    final long size;

    Entry(String name, String href, boolean dir, long size) {
      this.name = name;
      this.href = href;
      this.dir = dir;
      this.size = size;
    }
  }

  private static final Pattern RESPONSE_TAG =
      Pattern.compile("<(?:[a-zA-Z0-9_-]+:)?response\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?response>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
  private static final Pattern HREF_TAG =
      Pattern.compile("<(?:[a-zA-Z0-9_-]+:)?href\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?href>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
  private static final Pattern COLLECTION_TAG =
      Pattern.compile("<(?:[a-zA-Z0-9_-]+:)?collection\\s*/?>", Pattern.CASE_INSENSITIVE);
  private static final Pattern LENGTH_TAG =
      Pattern.compile("<(?:[a-zA-Z0-9_-]+:)?getcontentlength\\b[^>]*>\\s*([0-9]+)\\s*</(?:[a-zA-Z0-9_-]+:)?getcontentlength>", Pattern.CASE_INSENSITIVE);

  final String baseUrl;
  final String username;
  final String password;

  WebDavClient(String baseUrl, String username, String password) {
    this.baseUrl = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
    this.username = username == null ? "" : username;
    this.password = password == null ? "" : password;
  }

  List<Entry> list(String path) throws IOException {
    String url = resolveUrl(path, true);
    String body =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
            + "<D:propfind xmlns:D=\"DAV:\"><D:prop>"
            + "<D:resourcetype/><D:getcontentlength/>"
            + "</D:prop></D:propfind>";
    byte[] xmlBytes = body.getBytes(StandardCharsets.UTF_8);

    // HttpURLConnection rejects non-standard verbs on some JDKs, so use raw Socket for PROPFIND.
    RawResponse res = rawRequest("PROPFIND", url, "Depth: 1\r\nContent-Type: application/xml; charset=utf-8\r\n", xmlBytes);
    if (res.status < 200 || res.status >= 300) {
      throw new IOException("WebDAV PROPFIND failed (" + res.status + ")");
    }
    String reqPath = URI.create(url).getPath();
    if (!reqPath.endsWith("/")) reqPath += "/";

    List<Entry> out = new ArrayList<>();
    Matcher rm = RESPONSE_TAG.matcher(new String(res.body, StandardCharsets.UTF_8));
    while (rm.find()) {
      String block = rm.group(1);
      Matcher hm = HREF_TAG.matcher(block);
      if (!hm.find()) continue;
      String rawHref = decodeXml(hm.group(1).trim());
      String hrefPath = extractPath(rawHref);
      String normalized = hrefPath.endsWith("/") ? hrefPath : hrefPath + "/";
      if (normalized.equals(reqPath)) continue; // Skip self entry.
      boolean isDir = COLLECTION_TAG.matcher(block).find() || hrefPath.endsWith("/");
      long size = 0;
      Matcher lm = LENGTH_TAG.matcher(block);
      if (lm.find()) {
        try {
          size = Long.parseLong(lm.group(1));
        } catch (NumberFormatException ignored) {
        }
      }
      String name = extractName(hrefPath);
      if (!name.isEmpty()) out.add(new Entry(name, hrefPath, isDir, isDir ? 0 : size));
    }
    out.sort(
        (a, b) -> {
          if (a.dir != b.dir) return a.dir ? -1 : 1;
          return a.name.compareToIgnoreCase(b.name);
        });
    return out;
  }

  void download(String path, OutputStream dest) throws IOException {
    HttpURLConnection con = open(resolveUrl(path, false), "GET");
    try {
      int code = con.getResponseCode();
      if (code < 200 || code >= 300) throw new IOException("WebDAV GET failed (" + code + ")");
      try (InputStream in = con.getInputStream()) {
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) != -1) dest.write(buf, 0, n);
      }
    } finally {
      con.disconnect();
    }
  }

  void upload(String path, InputStream src, long length) throws IOException {
    HttpURLConnection con = open(resolveUrl(path, false), "PUT");
    con.setDoOutput(true);
    if (length >= 0) con.setFixedLengthStreamingMode(length);
    try {
      try (OutputStream out = con.getOutputStream()) {
        byte[] buf = new byte[65536];
        int n;
        while ((n = src.read(buf)) != -1) out.write(buf, 0, n);
        out.flush();
      }
      int code = con.getResponseCode();
      if (code < 200 || code >= 300) throw new IOException("WebDAV PUT failed (" + code + ")");
    } finally {
      con.disconnect();
    }
  }

  void mkdir(String path) throws IOException {
    RawResponse res = rawRequest("MKCOL", resolveUrl(path, true), "", new byte[0]);
    if (res.status < 200 || res.status >= 300) {
      throw new IOException("WebDAV MKCOL failed (" + res.status + ")");
    }
  }

  void delete(String path) throws IOException {
    RawResponse res = rawRequest("DELETE", resolveUrl(path, false), "", new byte[0]);
    if (res.status < 200 || res.status >= 300) {
      throw new IOException("WebDAV DELETE failed (" + res.status + ")");
    }
  }

  private String resolveUrl(String path, boolean dir) {
    if (path == null || path.isEmpty() || path.equals("/")) return baseUrl;
    String p = path.startsWith("/") ? path.substring(1) : path;
    String joined = baseUrl + p;
    return dir && !joined.endsWith("/") ? joined + "/" : joined;
  }

  private HttpURLConnection open(String url, String method) throws IOException {
    HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
    con.setRequestMethod(method);
    con.setConnectTimeout(10000);
    con.setReadTimeout(30000);
    String auth = authHeader();
    if (auth != null) con.setRequestProperty("Authorization", auth);
    return con;
  }

  private String authHeader() {
    if (username.isEmpty() && password.isEmpty()) return null;
    String creds = username + ":" + password;
    return "Basic " + Base64.getEncoder().encodeToString(creds.getBytes(StandardCharsets.UTF_8));
  }

  private RawResponse rawRequest(String method, String urlStr, String extraHeaders, byte[] body)
      throws IOException {
    URI uri = URI.create(urlStr);
    String host = uri.getHost();
    int port = uri.getPort();
    boolean tls = "https".equalsIgnoreCase(uri.getScheme());
    if (port < 0) port = tls ? 443 : 80;
    String target = uri.getRawPath();
    if (target == null || target.isEmpty()) target = "/";
    if (uri.getRawQuery() != null) target += "?" + uri.getRawQuery();

    Socket socket;
    if (tls) {
      socket = javax.net.ssl.SSLSocketFactory.getDefault().createSocket(host, port);
    } else {
      socket = new Socket();
      socket.connect(new InetSocketAddress(host, port), 10000);
    }
    try (Socket s = socket) {
      s.setSoTimeout(30000);
      StringBuilder req = new StringBuilder();
      req.append(method).append(' ').append(target).append(" HTTP/1.1\r\n");
      req.append("Host: ").append(host).append(port == (tls ? 443 : 80) ? "" : ":" + port).append("\r\n");
      String auth = authHeader();
      if (auth != null) req.append("Authorization: ").append(auth).append("\r\n");
      req.append(extraHeaders);
      if (body.length > 0) req.append("Content-Length: ").append(body.length).append("\r\n");
      req.append("Connection: close\r\n\r\n");

      OutputStream out = s.getOutputStream();
      out.write(req.toString().getBytes(StandardCharsets.ISO_8859_1));
      if (body.length > 0) out.write(body);
      out.flush();

      byte[] raw = s.getInputStream().readAllBytes();
      int sep = indexOfHeaderEnd(raw);
      String head = new String(raw, 0, sep < 0 ? raw.length : sep, StandardCharsets.ISO_8859_1);
      int firstLineEnd = head.indexOf("\r\n");
      String statusLine = firstLineEnd < 0 ? head : head.substring(0, firstLineEnd);
      String[] sp = statusLine.split(" ");
      int status = sp.length >= 2 ? Integer.parseInt(sp[1]) : 500;
      byte[] respBody = sep < 0 ? new byte[0] : Arrays.copyOfRange(raw, sep + 4, raw.length);
      return new RawResponse(status, respBody);
    }
  }

  private static int indexOfHeaderEnd(byte[] b) {
    for (int i = 0; i <= b.length - 4; i++) {
      if (b[i] == '\r' && b[i + 1] == '\n' && b[i + 2] == '\r' && b[i + 3] == '\n') return i;
    }
    return -1;
  }

  private static String extractPath(String href) {
    try {
      if (href.startsWith("http://") || href.startsWith("https://")) {
        return URI.create(href).getPath();
      }
      return URLDecoder.decode(href, StandardCharsets.UTF_8.name());
    } catch (Exception e) {
      return href;
    }
  }

  private static String extractName(String path) {
    String s = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    int idx = s.lastIndexOf('/');
    return idx >= 0 ? s.substring(idx + 1) : s;
  }

  private static String decodeXml(String s) {
    return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"");
  }

  private static final class RawResponse {
    final int status;
    final byte[] body;

    RawResponse(int status, byte[] body) {
      this.status = status;
      this.body = body;
    }
  }
}
