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
      web.setBackgroundColor(m.bg);
      web.loadDataWithBaseURL(null, markdownToHtml(md, m.dark), "text/html", "utf-8", null);
      ws.content.addView(web, new LinearLayout.LayoutParams(MATCH, 0, 1));
    } catch (Exception e) {
      m.toast(m.error(e));
    }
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
    ImageView iv = new ImageView(m);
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
                          if (m.dialog == ws.dialog && cur[0] == i) iv.setImageBitmap(bmp);
                        });
                  }
                } catch (Exception ignored) {
                }
              });
        };

    iv.setOnClickListener(
        v -> {
          if (cur[0] + 1 < pages.size()) {
            cur[0]++;
            loadPage.run();
          }
        });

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
