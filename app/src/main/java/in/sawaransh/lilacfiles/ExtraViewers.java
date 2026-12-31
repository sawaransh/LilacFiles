package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.webkit.WebView;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/**
 * Full-screen zero-dependency readers for Markdown, EPUB, Comic Archives (.cbz), and 3D models (.obj/.stl).
 */
final class ExtraViewers {

  static String markdownToHtml(String md, boolean dark) {
    String bg = dark ? "#17141d" : "#faf8fc";
    String fg = dark ? "#edeaf3" : "#201c29";
    String sub = dark ? "#c9c3d2" : "#625d6b";
    String ac = dark ? "#d5bced" : "#70538f";
    String codeBg = dark ? "#241f2e" : "#efeaf6";

    StringBuilder html = new StringBuilder();
    html.append("<!doctype html><html><head><meta charset='utf-8'>")
        .append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
        .append("<style>body{margin:0;padding:18px 22px 32px;font:15.5px/1.65 system-ui,sans-serif;background:")
        .append(bg).append(";color:").append(fg).append(";word-wrap:break-word}")
        .append("h1,h2,h3,h4{color:").append(ac).append(";margin:1.1em 0 .4em;line-height:1.25}")
        .append("pre{background:").append(codeBg).append(";padding:13px;border-radius:12px;overflow-x:auto}")
        .append("code{font-family:monospace;background:").append(codeBg).append(";padding:2px 6px;border-radius:6px;font-size:13.5px}")
        .append("pre code{padding:0;background:none}")
        .append("blockquote{margin:10px 0;padding:4px 14px;border-left:3px solid ").append(ac).append(";color:").append(sub).append("}")
        .append("hr{border:0;border-top:1px solid ").append(sub).append("44;margin:18px 0}")
        .append("a{color:").append(ac).append("}li{margin:4px 0}</style></head><body>");

    boolean inCode = false;
    boolean inList = false;
    for (String line : md.replace("\r\n", "\n").split("\n", -1)) {
      String trim = line.trim();
      if (trim.startsWith("```")) {
        if (inList) { html.append("</ul>"); inList = false; }
        html.append(inCode ? "</code></pre>" : "<pre><code>");
        inCode = !inCode;
        continue;
      }
      if (inCode) {
        html.append(esc(line)).append('\n');
        continue;
      }
      if (trim.isEmpty()) {
        if (inList) { html.append("</ul>"); inList = false; }
        continue;
      }
      if (trim.matches("[-*_]{3,}")) {
        if (inList) { html.append("</ul>"); inList = false; }
        html.append("<hr>");
      } else if (trim.startsWith("#### ")) {
        html.append("<h4>").append(inlineMd(trim.substring(5))).append("</h4>");
      } else if (trim.startsWith("### ")) {
        html.append("<h3>").append(inlineMd(trim.substring(4))).append("</h3>");
      } else if (trim.startsWith("## ")) {
        html.append("<h2>").append(inlineMd(trim.substring(3))).append("</h2>");
      } else if (trim.startsWith("# ")) {
        html.append("<h1>").append(inlineMd(trim.substring(2))).append("</h1>");
      } else if (trim.startsWith("> ")) {
        html.append("<blockquote>").append(inlineMd(trim.substring(2))).append("</blockquote>");
      } else if (trim.matches("[-*+]\\s+.*")) {
        if (!inList) { html.append("<ul>"); inList = true; }
        html.append("<li>").append(inlineMd(trim.substring(2))).append("</li>");
      } else {
        if (inList) { html.append("</ul>"); inList = false; }
        html.append("<p>").append(inlineMd(line)).append("</p>");
      }
    }
    if (inList) html.append("</ul>");
    if (inCode) html.append("</code></pre>");
    html.append("</body></html>");
    return html.toString();
  }

  private static String inlineMd(String s) {
    String e = esc(s);
    e = e.replaceAll("`([^`]+)`", "<code>$1</code>");
    e = e.replaceAll("\\*\\*([^*]+)\\*\\*", "<strong>$1</strong>");
    e = e.replaceAll("__([^_]+)__", "<strong>$1</strong>");
    e = e.replaceAll("\\*([^*]+)\\*", "<em>$1</em>");
    e = e.replaceAll("\\[([^\\]]+)\\]\\((https?://[^)]+)\\)", "<a href=\"$2\">$1</a>");
    return e;
  }

  private static String esc(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
  }

  static void showMarkdown(Main m, File f) {
    try {
      byte[] bytes = DocumentActivity.readLocal(f);
      String md = new String(bytes, StandardCharsets.UTF_8);
      WorkspaceScreen ws = new WorkspaceScreen(m, f.getName(), null);
      ws.addHeaderAction(
          ic_edit,
          "Edit source",
          () -> {
            ws.close();
            m.edit(f, false);
          });
      WebView web = new WebView(m);
      web.getSettings().setJavaScriptEnabled(false);
      web.getSettings().setAllowFileAccess(false);
      web.getSettings().setSupportZoom(true);
      web.getSettings().setBuiltInZoomControls(true);
      web.getSettings().setDisplayZoomControls(false);
      web.setBackgroundColor(m.bg);
      web.loadDataWithBaseURL(null, markdownToHtml(md, m.dark), "text/html", "utf-8", null);
      ws.content.addView(web, new LinearLayout.LayoutParams(MATCH, 0, 1));
    } catch (Exception e) {
      m.toast(m.error(e));
    }
  }

  static String svgToHtml(String rawSvg, boolean dark) {
    return svgToHtml(rawSvg, dark ? 0 : 1);
  }

  static String svgToHtml(String rawSvg, int backdropMode) {
    // Defense-in-depth sanitization alongside WebView JavaScript disabled + strict CSP
    String clean =
        rawSvg
            .replaceAll("(?is)<script\\b[^>]*>.*?</script>", "")
            .replaceAll("(?is)<foreignObject\\b[^>]*>.*?</foreignObject>", "")
            .replaceAll("(?i)\\bon[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", "");
    String bgCss;
    if (backdropMode == 2) {
      bgCss =
          "background-color:#222028;background-image:linear-gradient(45deg,#2e2b36 25%,transparent 25%),"
              + "linear-gradient(-45deg,#2e2b36 25%,transparent 25%),linear-gradient(45deg,transparent 75%,#2e2b36 75%),"
              + "linear-gradient(-45deg,transparent 75%,#2e2b36 75%);background-size:20px 20px;"
              + "background-position:0 0,0 10px,10px -10px,-10px 0;";
    } else if (backdropMode == 1) {
      bgCss = "background:#faf8fc;";
    } else {
      bgCss = "background:#17141d;";
    }
    return "<!doctype html><html><head><meta charset='utf-8'>"
        + "<meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; style-src 'unsafe-inline'; img-src data:\">"
        + "<meta name='viewport' content='width=device-width,initial-scale=1,minimum-scale=0.25,maximum-scale=8,user-scalable=yes'>"
        + "<style>html,body{margin:0;padding:0;width:100%;min-height:100vh;"
        + bgCss
        + "display:flex;align-items:center;justify-content:center;box-sizing:border-box}"
        + ".wrap{padding:20px;box-sizing:border-box;display:flex;align-items:center;justify-content:center;width:100%;min-height:100vh}"
        + "svg{max-width:100%;max-height:88vh;width:auto;height:auto;display:block}</style></head>"
        + "<body><div class='wrap'>"
        + clean
        + "</div></body></html>";
  }

  static void showSvg(Main m, File f) {
    try {
      boolean gz = Disk.ext(f).equals("svgz");
      byte[] bytes;
      try (InputStream raw = new FileInputStream(f);
          InputStream in = gz ? new GZIPInputStream(raw) : raw) {
        bytes = DocumentActivity.read(in);
      }
      String svg = new String(bytes, StandardCharsets.UTF_8);
      WorkspaceScreen ws = new WorkspaceScreen(m, f.getName(), null);
      WebView web = new WebView(m);
      web.getSettings().setJavaScriptEnabled(false);
      web.getSettings().setAllowFileAccess(false);
      web.getSettings().setAllowContentAccess(false);
      web.getSettings().setBlockNetworkLoads(true);
      web.getSettings().setSupportZoom(true);
      web.getSettings().setBuiltInZoomControls(true);
      web.getSettings().setDisplayZoomControls(false);
      web.getSettings().setUseWideViewPort(true);
      web.getSettings().setLoadWithOverviewMode(true);
      web.setBackgroundColor(m.bg);
      int[] backdrop = {2}; // Start with subtle checkerboard so dark & white SVGs both pop
      ws.addHeaderAction(
          ic_contrast,
          "Switch background",
          () -> {
            backdrop[0] = (backdrop[0] + 1) % 3;
            web.loadDataWithBaseURL(null, svgToHtml(svg, backdrop[0]), "text/html", "utf-8", null);
          });
      if (!gz && f.length() <= DocumentActivity.LIMIT) {
        ws.addHeaderAction(
            ic_edit,
            "Edit XML",
            () -> {
              ws.close();
              m.edit(f, false);
            });
      }
      ws.addHeaderAction(ic_open_in_new, "Open with", () -> m.external(f, false));
      web.loadDataWithBaseURL(null, svgToHtml(svg, backdrop[0]), "text/html", "utf-8", null);
      ws.content.addView(web, new LinearLayout.LayoutParams(MATCH, 0, 1));
    } catch (Exception e) {
      m.toast(m.error(e));
    }
  }

  static void showVcard(Main m, File f) {
    try {
      String raw = new String(DocumentActivity.readLocal(f), StandardCharsets.UTF_8);
      List<Map<String, List<String>>> cards = parseIcsOrVcfBlocks(raw, "VCARD");
      Disk.check(!cards.isEmpty(), "No contacts found in vCard");
      WorkspaceScreen ws = new WorkspaceScreen(m, f.getName(), null);
      ws.addHeaderAction(ic_open_in_new, "Import / Open with", () -> m.external(f, false));
      ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
      LinearLayout body = m.col();
      body.setPadding(m.dp(16), m.dp(12), m.dp(16), m.dp(24));
      sc.addView(body);
      m.add(
          body,
          m.one(
              cards.size() + (cards.size() == 1 ? " contact" : " contacts"),
              13,
              m.sub,
              true));
      m.gap(body, 10);
      int shown = 0;
      for (Map<String, List<String>> card : cards) {
        if (++shown > 200) {
          m.hint(body, "Showing first 200 of " + cards.size() + " contacts.");
          break;
        }
        LinearLayout box = m.add(body, m.col());
        box.setBackground(m.shape(m.panel, 22));
        m.pad(box, 16, 14);
        String fn = firstVal(card, "FN");
        if (fn.isEmpty()) fn = firstVal(card, "N").replace(';', ' ').trim();
        if (fn.isEmpty()) fn = "Unnamed Contact";
        m.add(box, m.label(fn, 17, m.fg, true));
        String org = firstVal(card, "ORG").replace(';', ' ').trim();
        String role = firstVal(card, "TITLE");
        if (!org.isEmpty() || !role.isEmpty()) {
          m.gap(box, 2);
          m.add(
              box,
              m.label(
                  org.isEmpty() ? role : (role.isEmpty() ? org : role + " · " + org),
                  13,
                  m.accent,
                  false));
        }
        addFieldRows(m, box, "Phone", card.get("TEL"));
        addFieldRows(m, box, "Email", card.get("EMAIL"));
        addFieldRows(m, box, "Address", card.get("ADR"));
        addFieldRows(m, box, "Website", card.get("URL"));
        addFieldRows(m, box, "Note", card.get("NOTE"));
        m.gap(body, 10);
      }
    } catch (Exception e) {
      m.toast(m.error(e));
    }
  }

  static void showCalendar(Main m, File f) {
    try {
      String raw = new String(DocumentActivity.readLocal(f), StandardCharsets.UTF_8);
      List<Map<String, List<String>>> events = parseIcsOrVcfBlocks(raw, "VEVENT");
      Disk.check(!events.isEmpty(), "No calendar events found");
      WorkspaceScreen ws = new WorkspaceScreen(m, f.getName(), null);
      ws.addHeaderAction(ic_open_in_new, "Add to Calendar / Open with", () -> m.external(f, false));
      ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
      LinearLayout body = m.col();
      body.setPadding(m.dp(16), m.dp(12), m.dp(16), m.dp(24));
      sc.addView(body);
      m.add(
          body,
          m.one(
              events.size() + (events.size() == 1 ? " calendar event" : " calendar events"),
              13,
              m.sub,
              true));
      m.gap(body, 10);
      int shown = 0;
      for (Map<String, List<String>> ev : events) {
        if (++shown > 200) break;
        LinearLayout box = m.add(body, m.col());
        box.setBackground(m.shape(m.panel, 22));
        m.pad(box, 16, 14);
        String summary = firstVal(ev, "SUMMARY");
        m.add(box, m.label(summary.isEmpty() ? "Untitled Event" : summary, 17, m.fg, true));
        String start = formatIcsDate(firstVal(ev, "DTSTART"));
        String end = formatIcsDate(firstVal(ev, "DTEND"));
        if (!start.isEmpty()) {
          m.gap(box, 4);
          m.add(
              box,
              m.label(end.isEmpty() ? start : (start + "  →  " + end), 13, m.accent, true));
        }
        addFieldRows(m, box, "Location", ev.get("LOCATION"));
        addFieldRows(m, box, "Organizer", ev.get("ORGANIZER"));
        addFieldRows(m, box, "Details", ev.get("DESCRIPTION"));
        m.gap(body, 10);
      }
    } catch (Exception e) {
      m.toast(m.error(e));
    }
  }

  static void showCertificate(Main m, File f) {
    try (InputStream in = new FileInputStream(f)) {
      java.security.cert.CertificateFactory cf =
          java.security.cert.CertificateFactory.getInstance("X.509");
      Collection<? extends java.security.cert.Certificate> certs = cf.generateCertificates(in);
      Disk.check(!certs.isEmpty(), "No X.509 certificates found");
      WorkspaceScreen ws = new WorkspaceScreen(m, f.getName(), null);
      if (f.length() <= DocumentActivity.LIMIT) {
        ws.addHeaderAction(
            ic_code,
            "View raw file",
            () -> {
              ws.close();
              m.edit(f, false);
            });
      }
      ws.addHeaderAction(ic_open_in_new, "Open with", () -> m.external(f, false));
      ScrollView sc = m.put(ws.content, new ScrollView(m), MATCH, 0, 1);
      LinearLayout body = m.col();
      body.setPadding(m.dp(16), m.dp(12), m.dp(16), m.dp(24));
      sc.addView(body);
      int idx = 0;
      for (java.security.cert.Certificate cert : certs) {
        idx++;
        LinearLayout box = m.add(body, m.col());
        box.setBackground(m.shape(m.panel, 22));
        m.pad(box, 16, 14);
        if (cert instanceof java.security.cert.X509Certificate) {
          java.security.cert.X509Certificate x = (java.security.cert.X509Certificate) cert;
          boolean validNow = true;
          try {
            x.checkValidity();
          } catch (Exception expired) {
            validNow = false;
          }
          m.add(
              box,
              m.label(
                  "Certificate " + idx + (validNow ? "  ·  Valid" : "  ·  Expired / Not yet valid"),
                  16,
                  validNow ? m.accent : m.fg,
                  true));
          addKvRow(m, box, "Subject", x.getSubjectX500Principal().getName());
          addKvRow(m, box, "Issuer", x.getIssuerX500Principal().getName());
          addKvRow(m, box, "Valid from", String.valueOf(x.getNotBefore()));
          addKvRow(m, box, "Valid until", String.valueOf(x.getNotAfter()));
          addKvRow(m, box, "Serial number", x.getSerialNumber().toString(16).toUpperCase(Locale.ROOT));
          addKvRow(m, box, "Signature", x.getSigAlgName());
          addKvRow(m, box, "Public key", x.getPublicKey().getAlgorithm());
          java.security.MessageDigest sha256 =
              java.security.MessageDigest.getInstance("SHA-256");
          byte[] digest = sha256.digest(x.getEncoded());
          StringBuilder fp = new StringBuilder();
          for (int i = 0; i < digest.length; i++) {
            if (i > 0) fp.append(':');
            fp.append(String.format(Locale.ROOT, "%02X", digest[i]));
          }
          addKvRow(m, box, "SHA-256", fp.toString());
        } else {
          m.add(box, m.label(cert.getType(), 15, m.fg, true));
        }
        m.gap(body, 12);
      }
    } catch (Exception e) {
      // Some .pem files hold SSH/private keys rather than X.509 certificates; fall back to inspector/editor
      if (f.length() <= DocumentActivity.LIMIT && FileTypeDetector.isLikelyText(f)) {
        m.edit(f, false);
      } else {
        UniversalInspector.show(m, f);
      }
    }
  }

  private static void addFieldRows(Main m, LinearLayout box, String label, List<String> vals) {
    if (vals == null || vals.isEmpty()) return;
    for (String v : vals) {
      String clean = v.replace("\\n", "\n").replace("\\,", ",").replace(';', ' ').trim();
      if (!clean.isEmpty()) addKvRow(m, box, label, clean);
    }
  }

  private static void addKvRow(Main m, LinearLayout box, String key, String val) {
    if (val == null || val.isEmpty()) return;
    m.gap(box, 8);
    m.add(box, m.one(key, 11, m.sub, true));
    TextView tv = m.add(box, m.label(val, 14, m.fg, false));
    tv.setTextIsSelectable(true);
  }

  private static String firstVal(Map<String, List<String>> map, String key) {
    List<String> list = map.get(key);
    return list == null || list.isEmpty() ? "" : list.get(0).trim();
  }

  private static String formatIcsDate(String raw) {
    if (raw == null || raw.length() < 8) return raw == null ? "" : raw;
    String s = raw.trim();
    if (s.length() >= 8 && s.substring(0, 8).matches("\\d{8}")) {
      String date = s.substring(0, 4) + "-" + s.substring(4, 6) + "-" + s.substring(6, 8);
      if (s.length() >= 13 && s.charAt(8) == 'T' && s.substring(9, 13).matches("\\d{4}")) {
        return date + " " + s.substring(9, 11) + ":" + s.substring(11, 13) + (s.endsWith("Z") ? " UTC" : "");
      }
      return date;
    }
    return s;
  }

  private static List<Map<String, List<String>>> parseIcsOrVcfBlocks(String raw, String blockTag) {
    String unfolded = raw.replace("\r\n", "\n").replaceAll("\n[ \t]", "");
    // Also merge Quoted-Printable soft line breaks (=\n)
    unfolded = unfolded.replace("=\n", "");
    List<Map<String, List<String>>> out = new ArrayList<>();
    Map<String, List<String>> cur = null;
    String begin = "BEGIN:" + blockTag;
    String end = "END:" + blockTag;
    for (String line : unfolded.split("\n")) {
      String t = line.trim();
      if (t.equalsIgnoreCase(begin)) {
        cur = new LinkedHashMap<>();
      } else if (t.equalsIgnoreCase(end)) {
        if (cur != null) out.add(cur);
        cur = null;
      } else if (cur != null) {
        int colon = t.indexOf(':');
        if (colon <= 0) continue;
        String left = t.substring(0, colon);
        String value = t.substring(colon + 1);
        String[] parts = left.split(";");
        String prop = parts[0].toUpperCase(Locale.ROOT);
        if (left.toUpperCase(Locale.ROOT).contains("ENCODING=QUOTED-PRINTABLE")) {
          value = decodeQuotedPrintable(value);
        }
        if (prop.equals("ORGANIZER") && value.toLowerCase(Locale.ROOT).startsWith("mailto:")) {
          value = value.substring(7);
        }
        cur.computeIfAbsent(prop, k -> new ArrayList<>()).add(value);
      }
    }
    return out;
  }

  private static String decodeQuotedPrintable(String s) {
    ByteArrayOutputStream bos = new ByteArrayOutputStream();
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '=' && i + 2 < s.length()) {
        try {
          bos.write(Integer.parseInt(s.substring(i + 1, i + 3), 16));
          i += 2;
          continue;
        } catch (NumberFormatException ignored) {
        }
      }
      bos.write((byte) c);
    }
    return new String(bos.toByteArray(), StandardCharsets.UTF_8);
  }

  static void showEpub(Main m, File f) {
    WorkspaceScreen ws = new WorkspaceScreen(m, f.getName(), null);
    ws.addHeaderAction(
        ic_folder_zip,
        "Browse archive",
        () -> {
          ws.close();
          m.viewers.archive(f, "");
        });
    TextView loading = m.add(ws.content, m.label("Opening book…", 15, m.sub, false));
    m.pad(loading, 20, 20);

    m.images.submit(
        () -> {
          try (ZipFile zip = new ZipFile(f)) {
            List<String> chapters = readEpubSpine(zip);
            Disk.check(!chapters.isEmpty(), "No readable chapters found in EPUB");
            m.ui.post(
                () -> {
                  if (m.dialog != ws.dialog) return;
                  ws.content.removeAllViews();
                  WebView web = new WebView(m);
                  web.getSettings().setJavaScriptEnabled(false);
                  web.getSettings().setAllowFileAccess(false);
                  web.getSettings().setSupportZoom(true);
                  web.getSettings().setBuiltInZoomControls(true);
                  web.getSettings().setDisplayZoomControls(false);
                  web.setBackgroundColor(m.bg);
                  ws.content.addView(web, new LinearLayout.LayoutParams(MATCH, 0, 1));

                  LinearLayout bar = m.add(ws.content, m.row());
                  bar.setBackgroundColor(m.panel);
                  m.pad(bar, 12, 8);
                  int[] cur = {0};
                  TextView counter = m.label("", 14, m.fg, true);
                  counter.setGravity(Gravity.CENTER);

                  Runnable loadChapter =
                      () -> {
                        int i = cur[0];
                        counter.setText("Chapter " + (i + 1) + " / " + chapters.size());
                        try (ZipFile z = new ZipFile(f)) {
                          ZipEntry entry = z.getEntry(chapters.get(i));
                          if (entry != null) {
                            String raw =
                                new String(z.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
                            String style =
                                "<style>body{background:" + (m.dark ? "#17141d" : "#faf8fc")
                                    + ";color:" + (m.dark ? "#edeaf3" : "#201c29")
                                    + ";font:17px/1.7 serif;padding:18px 22px 36px;max-width:680px;margin:0 auto}"
                                    + "img{max-width:100%;height:auto}a{color:"
                                    + (m.dark ? "#d5bced" : "#70538f") + "}</style>";
                            web.loadDataWithBaseURL(null, style + raw, "text/html", "utf-8", null);
                          }
                        } catch (Exception ex) {
                          m.toast(m.error(ex));
                        }
                      };

                  m.put(
                      bar,
                      m.pill(
                          ic_chevron_left,
                          "Previous",
                          m.chip,
                          m.onChip,
                          () -> {
                            if (cur[0] > 0) {
                              cur[0]--;
                              loadChapter.run();
                            }
                          }),
                      WRAP,
                      WRAP,
                      0);
                  m.put(bar, counter, 0, WRAP, 1);
                  m.put(
                      bar,
                      m.pill(
                          ic_chevron_right,
                          "Next",
                          m.chip,
                          m.onChip,
                          () -> {
                            if (cur[0] + 1 < chapters.size()) {
                              cur[0]++;
                              loadChapter.run();
                            }
                          }),
                      WRAP,
                      WRAP,
                      0);
                  loadChapter.run();
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (m.dialog == ws.dialog) loading.setText(m.error(e));
                });
          }
        });
  }

  private static List<String> readEpubSpine(ZipFile zip) throws IOException {
    List<String> out = new ArrayList<>();
    ZipEntry container = zip.getEntry("META-INF/container.xml");
    String opfPath = null;
    if (container != null) {
      String xml = new String(zip.getInputStream(container).readAllBytes(), StandardCharsets.UTF_8);
      Matcher match = Pattern.compile("full-path=\"([^\"]+)\"").matcher(xml);
      if (match.find()) opfPath = match.group(1);
    }
    if (opfPath != null && zip.getEntry(opfPath) != null) {
      String dir = opfPath.contains("/") ? opfPath.substring(0, opfPath.lastIndexOf('/') + 1) : "";
      String opf = new String(zip.getInputStream(zip.getEntry(opfPath)).readAllBytes(), StandardCharsets.UTF_8);
      Map<String, String> manifest = new HashMap<>();
      Matcher item = Pattern.compile("<item\\b([^>]+)/?>").matcher(opf);
      while (item.find()) {
        String attrs = item.group(1);
        Matcher idM = Pattern.compile("id=\"([^\"]+)\"").matcher(attrs);
        Matcher hrefM = Pattern.compile("href=\"([^\"]+)\"").matcher(attrs);
        if (idM.find() && hrefM.find()) manifest.put(idM.group(1), dir + hrefM.group(1));
      }
      Matcher ref = Pattern.compile("<itemref\\b[^>]*idref=\"([^\"]+)\"").matcher(opf);
      while (ref.find()) {
        String path = manifest.get(ref.group(1));
        if (path != null && zip.getEntry(path) != null) out.add(path);
      }
    }
    if (out.isEmpty()) {
      Enumeration<? extends ZipEntry> en = zip.entries();
      while (en.hasMoreElements()) {
        String n = en.nextElement().getName();
        if (n.toLowerCase(Locale.ROOT).matches(".*\\.(xhtml|html|htm)$")) out.add(n);
      }
      out.sort(String.CASE_INSENSITIVE_ORDER);
    }
    return out;
  }

  static void showComic(Main m, File f) {
    List<String> pages = new ArrayList<>();
    try (ZipFile zip = new ZipFile(f)) {
      Enumeration<? extends ZipEntry> en = zip.entries();
      while (en.hasMoreElements()) {
        ZipEntry e = en.nextElement();
        if (!e.isDirectory()
            && e.getName().toLowerCase(Locale.ROOT).matches(".*\\.(jpg|jpeg|png|webp|gif)$")) {
          pages.add(e.getName());
        }
      }
    } catch (Exception e) {
      m.toast(m.error(e));
      return;
    }
    pages.sort(String.CASE_INSENSITIVE_ORDER);
    if (pages.isEmpty()) {
      m.toast("No image pages found in comic archive");
      return;
    }

    WorkspaceScreen ws = new WorkspaceScreen(m, f.getName(), null);
    Builtins.Zoom iv = m.viewers.new Zoom();
    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
    iv.setBackgroundColor(m.amoled() || m.dark ? Color.BLACK : m.bg);
    ws.content.addView(iv, new LinearLayout.LayoutParams(MATCH, 0, 1));

    LinearLayout bar = m.add(ws.content, m.row());
    bar.setBackgroundColor(m.panel);
    m.pad(bar, 12, 8);
    int[] cur = {0};
    TextView counter = m.label("", 14, m.fg, true);
    counter.setGravity(Gravity.CENTER);

    Runnable loadPage =
        () -> {
          int i = cur[0];
          counter.setText("Page " + (i + 1) + " / " + pages.size());
          m.images.submit(
              () -> {
                try (ZipFile zip = new ZipFile(f)) {
                  ZipEntry e = zip.getEntry(pages.get(i));
                  if (e != null) {
                    byte[] data = zip.getInputStream(e).readAllBytes();
                    Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length);
                    m.ui.post(
                        () -> {
                          if (m.dialog == ws.dialog && cur[0] == i) {
                            iv.reset();
                            iv.setImageBitmap(bmp);
                          }
                        });
                  }
                } catch (Exception ignored) {
                }
              });
        };

    iv.prev =
        () -> {
          if (cur[0] > 0) {
            cur[0]--;
            loadPage.run();
          }
        };
    iv.next =
        () -> {
          if (cur[0] + 1 < pages.size()) {
            cur[0]++;
            loadPage.run();
          }
        };

    m.put(
        bar,
        m.pill(
            ic_chevron_left,
            "Prev",
            m.chip,
            m.onChip,
            () -> {
              if (cur[0] > 0) {
                cur[0]--;
                loadPage.run();
              }
            }),
        WRAP,
        WRAP,
        0);
    m.put(bar, counter, 0, WRAP, 1);
    m.put(
        bar,
        m.pill(
            ic_chevron_right,
            "Next",
            m.chip,
            m.onChip,
            () -> {
              if (cur[0] + 1 < pages.size()) {
                cur[0]++;
                loadPage.run();
              }
            }),
        WRAP,
        WRAP,
        0);
    loadPage.run();
  }

  static void show3dModel(Main m, File f) {
    WorkspaceScreen ws = new WorkspaceScreen(m, f.getName(), null);
    TextView status = m.add(ws.content, m.label("Loading 3D mesh…", 14, m.sub, false));
    m.pad(status, 20, 20);
    m.images.submit(
        () -> {
          try {
            Mesh3D mesh = Disk.ext(f).equals("stl") ? loadStl(f) : loadObj(f);
            m.ui.post(
                () -> {
                  if (m.dialog != ws.dialog) return;
                  ws.content.removeAllViews();
                  ModelView view = new ModelView(m, mesh, m.accent, m.bg);
                  ws.addHeaderAction(
                      ic_refresh,
                      "Reset rotation",
                      () -> {
                        view.rx = 0.4f;
                        view.ry = 0.6f;
                        view.zoom = 1f;
                        view.invalidate();
                      });
                  ws.content.addView(view, new LinearLayout.LayoutParams(MATCH, 0, 1));
                  LinearLayout foot = m.add(ws.content, m.row());
                  foot.setBackgroundColor(m.panel);
                  m.pad(foot, 16, 10);
                  m.put(
                      foot,
                      m.one(
                          mesh.verts.length / 3 + " vertices  ·  " + mesh.edges.length / 2 + " edges  ·  Drag to rotate",
                          13,
                          m.sub,
                          false),
                      0,
                      WRAP,
                      1);
                  m.button(foot, ic_zoom_out, "Zoom out", () -> { view.zoom = Math.max(0.4f, view.zoom * 0.8f); view.invalidate(); });
                  m.button(foot, ic_zoom_in, "Zoom in", () -> { view.zoom = Math.min(3.5f, view.zoom * 1.25f); view.invalidate(); });
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (m.dialog == ws.dialog) status.setText(m.error(e));
                });
          }
        });
  }

  private static final class Mesh3D {
    final float[] verts;
    final int[] edges;

    Mesh3D(float[] verts, int[] edges) {
      this.verts = verts;
      this.edges = edges;
    }
  }

  private static Mesh3D loadObj(File f) throws IOException {
    List<Float> vs = new ArrayList<>();
    List<Integer> es = new ArrayList<>();
    try (BufferedReader r = new BufferedReader(new FileReader(f))) {
      String line;
      while ((line = r.readLine()) != null) {
        String s = line.trim();
        if (s.startsWith("v ")) {
          String[] p = s.split("\\s+");
          if (p.length >= 4) {
            vs.add(Float.parseFloat(p[1]));
            vs.add(Float.parseFloat(p[2]));
            vs.add(Float.parseFloat(p[3]));
          }
        } else if (s.startsWith("f ") && es.size() < 40000) {
          String[] p = s.split("\\s+");
          int[] idx = new int[p.length - 1];
          for (int i = 1; i < p.length; i++) {
            idx[i - 1] = Integer.parseInt(p[i].split("/")[0]) - 1;
          }
          for (int i = 0; i < idx.length; i++) {
            int a = idx[i], b = idx[(i + 1) % idx.length];
            if (a >= 0 && b >= 0 && a * 3 + 2 < vs.size() && b * 3 + 2 < vs.size()) {
              es.add(a);
              es.add(b);
            }
          }
        }
      }
    }
    return normalize(vs, es);
  }

  private static Mesh3D loadStl(File f) throws IOException {
    byte[] raw = DocumentActivity.readLocal(f);
    List<Float> vs = new ArrayList<>();
    List<Integer> es = new ArrayList<>();
    if (raw.length >= 84) {
      ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
      int tris = bb.getInt(80);
      if (tris > 0 && 84L + tris * 50L == raw.length) {
        int cap = Math.min(tris, 8000);
        bb.position(84);
        for (int i = 0; i < cap; i++) {
          bb.getFloat(); bb.getFloat(); bb.getFloat();
          int base = vs.size() / 3;
          for (int v = 0; v < 3; v++) {
            vs.add(bb.getFloat()); vs.add(bb.getFloat()); vs.add(bb.getFloat());
          }
          bb.getShort();
          es.add(base); es.add(base + 1);
          es.add(base + 1); es.add(base + 2);
          es.add(base + 2); es.add(base);
        }
        return normalize(vs, es);
      }
    }
    throw new IOException("Unsupported or binary STL too large (max 2 MB)");
  }

  private static Mesh3D normalize(List<Float> vs, List<Integer> es) throws IOException {
    Disk.check(vs.size() >= 9 && !es.isEmpty(), "No 3D geometry found");
    float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
    float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
    for (int i = 0; i < vs.size(); i += 3) {
      float x = vs.get(i), y = vs.get(i + 1), z = vs.get(i + 2);
      minX = Math.min(minX, x); maxX = Math.max(maxX, x);
      minY = Math.min(minY, y); maxY = Math.max(maxY, y);
      minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z);
    }
    float cx = (minX + maxX) / 2f, cy = (minY + maxY) / 2f, cz = (minZ + maxZ) / 2f;
    float span = Math.max(0.0001f, Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)));
    float[] verts = new float[vs.size()];
    for (int i = 0; i < vs.size(); i += 3) {
      verts[i] = (vs.get(i) - cx) * 2f / span;
      verts[i + 1] = (vs.get(i + 1) - cy) * 2f / span;
      verts[i + 2] = (vs.get(i + 2) - cz) * 2f / span;
    }
    int[] edges = new int[es.size()];
    for (int i = 0; i < es.size(); i++) edges[i] = es.get(i);
    return new Mesh3D(verts, edges);
  }

  private static final class ModelView extends View {
    final Mesh3D mesh;
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    float rx = 0.4f, ry = 0.6f, zoom = 1f, lastX, lastY;

    ModelView(Context c, Mesh3D mesh, int stroke, int bg) {
      super(c);
      this.mesh = mesh;
      setBackgroundColor(bg);
      paint.setColor(stroke);
      paint.setStrokeWidth(2.2f);
    }

    @Override
    protected void onDraw(Canvas c) {
      super.onDraw(c);
      float w = getWidth(), h = getHeight();
      float scale = Math.min(w, h) * 0.42f * zoom;
      float cx = w / 2f, cy = h / 2f;
      float sinX = (float) Math.sin(rx), cosX = (float) Math.cos(rx);
      float sinY = (float) Math.sin(ry), cosY = (float) Math.cos(ry);

      int vCount = mesh.verts.length / 3;
      float[] px = new float[vCount];
      float[] py = new float[vCount];
      for (int i = 0; i < vCount; i++) {
        float x = mesh.verts[i * 3], y = mesh.verts[i * 3 + 1], z = mesh.verts[i * 3 + 2];
        float x1 = x * cosY - z * sinY;
        float z1 = x * sinY + z * cosY;
        float y2 = y * cosX - z1 * sinX;
        float z2 = y * sinX + z1 * cosX;
        float persp = 3.2f / Math.max(0.4f, 3.2f + z2);
        px[i] = cx + x1 * scale * persp;
        py[i] = cy - y2 * scale * persp;
      }
      for (int i = 0; i < mesh.edges.length; i += 2) {
        int a = mesh.edges[i], b = mesh.edges[i + 1];
        c.drawLine(px[a], py[a], px[b], py[b], paint);
      }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
        getParent().requestDisallowInterceptTouchEvent(true);
        lastX = e.getX(); lastY = e.getY();
      } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
        ry += (e.getX() - lastX) * 0.012f;
        rx += (e.getY() - lastY) * 0.012f;
        lastX = e.getX(); lastY = e.getY();
        invalidate();
      }
      return true;
    }
  }
}
