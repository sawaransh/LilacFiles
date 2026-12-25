package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.graphics.drawable.ColorDrawable;
import android.os.Environment;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;

/**
 * In-workspace FTP and WebDAV client with saved server connections and smooth
 * breadcrumb + Back folder navigation (zero popup sheet stacking).
 */
final class RemoteBrowser extends BaseAdapter {
  static final class Profile {
    final boolean webdav;
    final String host;
    final int port;
    final String user;
    final String pass;

    Profile(boolean webdav, String host, int port, String user, String pass) {
      this.webdav = webdav;
      this.host = host;
      this.port = port;
      this.user = user == null ? "" : user;
      this.pass = pass == null ? "" : pass;
    }

    String title() {
      return (webdav ? "WebDAV · " : "FTP · ") + host + (!webdav && port != 21 ? ":" + port : "");
    }
  }

  static final class Item {
    final String name;
    final boolean dir;
    final long size;

    Item(String name, boolean dir, long size) {
      this.name = name;
      this.dir = dir;
      this.size = size;
    }
  }

  final Main m;
  WorkspaceScreen screen;
  LinearLayout container;
  Profile activeProfile;
  String currentPath = "/";
  boolean addingNew = false;
  boolean newIsWebDav = false;
  final List<Item> items = new ArrayList<>();
  int requestId;

  RemoteBrowser(Main m) {
    this.m = m;
  }

  void open() {
    new WifiShare(m).open(m.page == 1 ? m.dir : m.root, 2);
  }

  boolean handleBack() {
    if (activeProfile != null) {
      if (!"/".equals(currentPath)) {
        navigateTo(parent(currentPath));
        return true;
      }
      activeProfile = null;
      render();
      return true;
    }
    if (addingNew) {
      addingNew = false;
      render();
      return true;
    }
    return false;
  }

  void mount(WorkspaceScreen ws, LinearLayout host) {
    this.screen = ws;
    this.container = host;
    render();
  }

  private void render() {
    if (container == null) return;
    container.removeAllViews();
    if (activeProfile != null) {
      renderBrowser();
      return;
    }

    ScrollView sc = m.put(container, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 16, 8);
    sc.addView(body);

    List<Profile> saved = loadProfiles();
    if (!addingNew && !saved.isEmpty()) {
      LinearLayout listCard = screen.card(body);
      m.add(listCard, m.one("Saved servers", 16, m.fg, true));
      m.gap(listCard, 8);
      for (int i = 0; i < saved.size(); i++) {
        final int idx = i;
        Profile p = saved.get(i);
        LinearLayout row = m.add(listCard, m.row());
        m.pad(row, 12, 10);
        m.put(row, m.icon(p.webdav ? ic_cloud : ic_folder_shared, m.accent), 22, 22, 0);
        m.gap(row, 12);
        LinearLayout col = m.put(row, m.col(), 0, WRAP, 1);
        m.add(col, m.one(p.title(), 15, m.fg, true));
        m.add(
            col,
            m.one(p.user.isEmpty() ? "Anonymous" : "User: " + p.user, 12, m.sub, false));
        m.button(
            row,
            ic_delete,
            "Forget server",
            () -> {
              saved.remove(idx);
              saveProfiles(saved);
              render();
            });
        m.touch(
            row,
            m.raised,
            16,
            () -> {
              activeProfile = p;
              currentPath = "/";
              render();
            });
        if (i + 1 < saved.size()) m.gap(listCard, 6);
      }
      m.gap(body, 12);
      m.add(
          body,
          m.pill(
              ic_add,
              "Add remote server",
              m.accent,
              m.onAccent,
              () -> {
                addingNew = true;
                render();
              }));
      return;
    }

    // Add Server Form Card
    LinearLayout form = screen.card(body);
    m.add(form, m.one("Connect to remote server", 16, m.fg, true));
    m.gap(form, 10);
    LinearLayout protoHolder = m.add(form, m.col());
    screen.segmentedTabs(
        protoHolder,
        new String[] {"FTP Server", "WebDAV"},
        newIsWebDav ? 1 : 0,
        idx -> {
          newIsWebDav = idx == 1;
          render();
        });
    m.gap(form, 12);
    EditText host =
        screen.inputField(
            form,
            newIsWebDav ? "WebDAV URL (e.g. https://nas.local/dav/)" : "Host or IP (e.g. 192.168.1.10)",
            "",
            false);
    EditText port = null;
    if (!newIsWebDav) {
      m.gap(form, 8);
      port = screen.inputField(form, "Port (default 21)", "21", false);
    }
    m.gap(form, 8);
    EditText user = screen.inputField(form, "Username (optional)", "", false);
    m.gap(form, 8);
    EditText pass = screen.inputField(form, "Password (optional)", "", true);
    m.gap(form, 14);

    final EditText portRef = port;
    LinearLayout btns = m.add(form, m.row());
    if (!saved.isEmpty()) {
      m.put(
          btns,
          m.pill(
              0,
              "Cancel",
              m.raised,
              m.fg,
              () -> {
                addingNew = false;
                render();
              }),
          0,
          WRAP,
          1);
      m.gap(btns, 8);
    }
    m.put(
        btns,
        m.pill(
            ic_arrow_forward,
            "Save & connect",
            m.accent,
            m.onAccent,
            () -> {
              String h = host.getText().toString().trim();
              if (h.isEmpty()) {
                host.setError(newIsWebDav ? "Enter a WebDAV URL" : "Enter a host or IP");
                return;
              }
              int pr = 21;
              if (!newIsWebDav && portRef != null) {
                String ps = portRef.getText().toString().trim();
                if (!ps.isEmpty()) {
                  try {
                    pr = Integer.parseInt(ps);
                  } catch (NumberFormatException ex) {
                    portRef.setError("Invalid port");
                    return;
                  }
                }
              }
              Profile created =
                  new Profile(
                      newIsWebDav,
                      h,
                      pr,
                      user.getText().toString().trim(),
                      pass.getText().toString());
              List<Profile> list = loadProfiles();
              list.add(0, created);
              saveProfiles(list);
              addingNew = false;
              activeProfile = created;
              currentPath = "/";
              m.hideKeyboard();
              render();
            }),
        0,
        WRAP,
        1);
  }

  private void renderBrowser() {
    LinearLayout top = m.add(container, m.col());
    m.pad(top, 16, 4);
    LinearLayout bar = m.add(top, m.row());
    bar.setBackground(m.shape(m.panel, 18));
    m.pad(bar, 10, 6);
    m.button(
        bar,
        "/".equals(currentPath) ? ic_close : ic_arrow_upward,
        "/".equals(currentPath) ? "Disconnect" : "Parent folder",
        () -> {
          if ("/".equals(currentPath)) {
            activeProfile = null;
            render();
          } else {
            navigateTo(parent(currentPath));
          }
        });
    m.gap(bar, 6);
    LinearLayout pathInfo = m.put(bar, m.col(), 0, WRAP, 1);
    m.add(pathInfo, m.one(activeProfile.title(), 12, m.accent, true));
    m.add(pathInfo, m.one(currentPath, 14, m.fg, true));
    m.button(bar, ic_refresh, "Refresh", () -> navigateTo(currentPath));

    TextView status = m.add(top, m.one("Connecting…", 13, m.sub, false));
    m.pad(status, 6, 8);

    FastScroll.List list = m.put(container, new FastScroll.List(m), MATCH, 0, 1);
    list.setDivider(null);
    list.setSelector(new ColorDrawable(0));
    list.setPadding(m.dp(14), 0, m.dp(14), m.dp(16));
    list.setClipToPadding(false);
    items.clear();
    list.setAdapter(this);

    final Profile p = activeProfile;
    final String targetPath = currentPath;
    final int ticket = ++requestId;
    m.images.submit(
        () -> {
          try {
            List<Item> loaded = new ArrayList<>();
            if (p.webdav) {
              WebDavClient client = new WebDavClient(p.host, p.user, p.pass);
              for (WebDavClient.Entry e : client.list(targetPath)) {
                loaded.add(new Item(e.name, e.dir, e.size));
              }
            } else {
              try (FtpClient client = FtpClient.connect(p.host, p.port, p.user, p.pass)) {
                if (!"/".equals(targetPath)) client.cwd(targetPath);
                for (FtpClient.Entry e : client.list("")) {
                  loaded.add(new Item(e.name, e.dir, e.size));
                }
              }
            }
            m.ui.post(
                () -> {
                  if (ticket != requestId || screen == null || m.dialog != screen.dialog) return;
                  items.clear();
                  items.addAll(loaded);
                  status.setText(
                      items.isEmpty()
                          ? "Empty remote folder"
                          : items.size() + (items.size() == 1 ? " item" : " items")
                              + "  ·  Tap a file to download to Downloads");
                  notifyDataSetChanged();
                });
          } catch (Exception e) {
            m.ui.post(
                () -> {
                  if (ticket != requestId || screen == null || m.dialog != screen.dialog) return;
                  status.setText("Connection error: " + m.error(e));
                });
          }
        });
  }

  private void navigateTo(String nextPath) {
    currentPath = nextPath;
    render();
  }

  @Override
  public int getCount() {
    return items.size();
  }

  @Override
  public Item getItem(int pos) {
    return items.get(pos);
  }

  @Override
  public long getItemId(int pos) {
    return pos;
  }

  @Override
  public View getView(int pos, View convertView, ViewGroup parent) {
    LinearLayout row = m.row();
    m.pad(row, 14, 12);
    Item item = getItem(pos);
    m.put(row, m.icon(item.dir ? ic_folder_fill : ic_download, m.accent), 22, 22, 0);
    m.gap(row, 14);
    LinearLayout col = m.put(row, m.col(), 0, WRAP, 1);
    m.add(col, m.one(item.name, 15, m.fg, true));
    if (!item.dir) m.add(col, m.one(m.size(item.size), 12, m.sub, false));
    else m.put(row, m.icon(ic_chevron_right, m.sub), 18, 18, 0);

    String remotePath = join(currentPath, item.name);
    Profile prof = activeProfile;
    m.touch(
        row,
        m.panel,
        18,
        () -> {
          if (item.dir) navigateTo(remotePath);
          else downloadFile(prof, remotePath, item.name);
        });
    row.setLayoutParams(new AbsListView.LayoutParams(MATCH, WRAP));
    return row;
  }

  private void downloadFile(Profile p, String remotePath, String name) {
    screen.close();
    m.transfer(
        "Downloading " + name,
        () -> {
          File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
          File dest = Disk.unique(dl, name);
          if (p.webdav) {
            WebDavClient client = new WebDavClient(p.host, p.user, p.pass);
            try (OutputStream out = new FileOutputStream(dest)) {
              client.download(remotePath, out);
            }
          } else {
            try (FtpClient c = FtpClient.connect(p.host, p.port, p.user, p.pass);
                OutputStream out = new FileOutputStream(dest)) {
              c.download(remotePath, out);
            }
          }
          return "Saved " + dest.getName() + " to Downloads";
        },
        null);
  }

  private List<Profile> loadProfiles() {
    List<Profile> out = new ArrayList<>();
    try {
      JSONArray arr = new JSONArray(m.prefs.getString("remoteServers", "[]"));
      for (int i = 0; i < arr.length(); i++) {
        JSONObject o = arr.getJSONObject(i);
        out.add(
            new Profile(
                o.optBoolean("dav", false),
                o.getString("host"),
                o.optInt("port", 21),
                o.optString("user", ""),
                o.optString("pass", "")));
      }
    } catch (Exception ignored) {
    }
    return out;
  }

  private void saveProfiles(List<Profile> list) {
    JSONArray arr = new JSONArray();
    for (int i = 0; i < Math.min(list.size(), 15); i++) {
      Profile p = list.get(i);
      try {
        arr.put(
            new JSONObject()
                .put("dav", p.webdav)
                .put("host", p.host)
                .put("port", p.port)
                .put("user", p.user)
                .put("pass", p.pass));
      } catch (JSONException ignored) {
      }
    }
    m.prefs.edit().putString("remoteServers", arr.toString()).apply();
  }

  private static String join(String base, String name) {
    return base.endsWith("/") ? base + name : base + "/" + name;
  }

  private static String parent(String path) {
    String s =
        path.endsWith("/") && path.length() > 1 ? path.substring(0, path.length() - 1) : path;
    int idx = s.lastIndexOf('/');
    return idx <= 0 ? "/" : s.substring(0, idx);
  }
}
