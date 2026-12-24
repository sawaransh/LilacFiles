package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.os.Environment;
import android.text.InputType;
import android.widget.*;
import java.io.*;
import java.util.*;

/** Sheet-based client UI for connecting to and browsing FTP and WebDAV servers. */
final class RemoteBrowser {
  final Main m;

  RemoteBrowser(Main m) {
    this.m = m;
  }

  void open() {
    LinearLayout box = m.sheet("Remote servers");
    m.hint(box, "Connect to an FTP or WebDAV server on your network.");
    m.option(box, ic_folder_shared, "Connect to FTP server", () -> form(false));
    m.option(box, ic_cloud, "Connect to WebDAV server", () -> form(true));
    m.gap(box, 6);
    m.hint(
        box,
        "SFTP (SSH) and SMB / Windows drives are planned as optional add-on plugins under"
            + " Settings → Advanced.");
  }

  private void form(boolean webdav) {
    LinearLayout box = m.sheet(webdav ? "Connect to WebDAV" : "Connect to FTP");
    EditText host = field(box, webdav ? "https://nas.local/dav/" : "192.168.1.10", false);
    EditText port = webdav ? null : field(box, "Port (default 21)", false);
    EditText user = field(box, "Username (optional)", false);
    EditText pass = field(box, "Password (optional)", true);
    m.gap(box, 10);
    m.add(
        box,
        m.pill(
            ic_arrow_forward,
            "Connect",
            m.accent,
            m.onAccent,
            () -> {
              String h = host.getText().toString().trim();
              if (h.isEmpty()) {
                host.setError(webdav ? "Enter a WebDAV URL" : "Enter a host or IP");
                return;
              }
              String u = user.getText().toString().trim();
              String p = pass.getText().toString();
              if (webdav) {
                browseWebDav(new WebDavClient(h, u, p), "/");
              } else {
                int pr = 21;
                String ps = port.getText().toString().trim();
                if (!ps.isEmpty()) {
                  try {
                    pr = Integer.parseInt(ps);
                  } catch (NumberFormatException e) {
                    port.setError("Invalid port");
                    return;
                  }
                }
                browseFtp(h, pr, u, p, "/");
              }
            }));
  }

  private EditText field(LinearLayout box, String hint, boolean secret) {
    EditText e = new EditText(m);
    e.setHint(hint);
    e.setTextColor(m.fg);
    e.setHintTextColor(m.sub);
    e.setSingleLine(true);
    if (secret) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    m.add(box, e);
    return e;
  }

  private void browseFtp(String host, int port, String user, String pass, String path) {
    LinearLayout box = m.sheet("FTP: " + path);
    Dialog owner = m.dialog;
    if (!path.equals("/")) {
      m.option(box, ic_arrow_upward, "Parent folder", () -> browseFtp(host, port, user, pass, parent(path)));
    }
    TextView status = m.add(box, m.label("Connecting…", 14, m.sub, false));
    m.images.submit(
        () -> {
          try (FtpClient client = FtpClient.connect(host, port, user, pass)) {
            if (!path.equals("/")) client.cwd(path);
            List<FtpClient.Entry> entries = client.list("");
            m.ui.post(
                () -> {
                  if (m.dialog != owner) return;
                  box.removeView(status);
                  if (entries.isEmpty()) {
                    m.hint(box, "Empty folder");
                    return;
                  }
                  for (FtpClient.Entry e : entries) {
                    String next = join(path, e.name);
                    m.option(
                        box,
                        e.dir ? ic_folder_open : ic_download,
                        e.dir ? e.name : e.name + "  ·  " + m.size(e.size),
                        () -> {
                          if (e.dir) browseFtp(host, port, user, pass, next);
                          else downloadFtp(host, port, user, pass, next, e.name);
                        });
                  }
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (m.dialog == owner) status.setText("Error: " + m.error(e));
                });
          }
        });
  }

  private void downloadFtp(String host, int port, String user, String pass, String remote, String name) {
    m.transfer(
        "Downloading " + name,
        () -> {
          File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
          File dest = Disk.unique(dl, name);
          try (FtpClient c = FtpClient.connect(host, port, user, pass);
              OutputStream out = new FileOutputStream(dest)) {
            c.download(remote, out);
          }
          return "Saved " + dest.getName() + " to Downloads";
        },
        null);
  }

  private void browseWebDav(WebDavClient client, String path) {
    LinearLayout box = m.sheet("WebDAV: " + path);
    Dialog owner = m.dialog;
    if (!path.equals("/")) {
      m.option(box, ic_arrow_upward, "Parent folder", () -> browseWebDav(client, parent(path)));
    }
    TextView status = m.add(box, m.label("Loading…", 14, m.sub, false));
    m.images.submit(
        () -> {
          try {
            List<WebDavClient.Entry> entries = client.list(path);
            m.ui.post(
                () -> {
                  if (m.dialog != owner) return;
                  box.removeView(status);
                  if (entries.isEmpty()) {
                    m.hint(box, "Empty folder");
                    return;
                  }
                  for (WebDavClient.Entry e : entries) {
                    String next = join(path, e.name);
                    m.option(
                        box,
                        e.dir ? ic_folder_open : ic_download,
                        e.dir ? e.name : e.name + "  ·  " + m.size(e.size),
                        () -> {
                          if (e.dir) browseWebDav(client, next);
                          else downloadWebDav(client, next, e.name);
                        });
                  }
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (m.dialog == owner) status.setText("Error: " + m.error(e));
                });
          }
        });
  }

  private void downloadWebDav(WebDavClient client, String remote, String name) {
    m.transfer(
        "Downloading " + name,
        () -> {
          File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
          File dest = Disk.unique(dl, name);
          try (OutputStream out = new FileOutputStream(dest)) {
            client.download(remote, out);
          }
          return "Saved " + dest.getName() + " to Downloads";
        },
        null);
  }

  private static String join(String base, String name) {
    return base.endsWith("/") ? base + name : base + "/" + name;
  }

  private static String parent(String path) {
    String s = path.endsWith("/") && path.length() > 1 ? path.substring(0, path.length() - 1) : path;
    int idx = s.lastIndexOf('/');
    return idx <= 0 ? "/" : s.substring(0, idx);
  }
}
