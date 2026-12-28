package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.nsd.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;

/**
 * Unified full-screen Network & Sharing workspace with 3 calm tabs:
 * 1) Browser Share (HTTP + QR code)
 * 2) FTP Server
 * 3) Remote Drives (FTP & WebDAV client via RemoteBrowser)
 */
final class WifiShare {
  final Main m;
  WorkspaceScreen screen;
  File targetFolder;
  int tabIndex = 0;
  boolean allowUploads = false;
  boolean ftpReadOnly = true;
  LinearLayout tabBarHolder, pageHolder;
  private NsdManager nsd;
  private NsdManager.DiscoveryListener discovery;
  private final List<String> peers = new ArrayList<>();
  private RemoteBrowser remote;

  WifiShare(Main m) {
    this.m = m;
  }

  void open(File folder) {
    open(folder, 0);
  }

  void open(File folder, int initialTab) {
    if (!m.all) {
      m.accessInfo();
      return;
    }
    Background.permission(m);
    targetFolder = folder != null && folder.isDirectory() ? folder : m.root;
    tabIndex = initialTab;
    allowUploads = ShareService.httpRunning() && ShareService.http.allowUpload;
    ftpReadOnly = !ShareService.ftpRunning() || ShareService.ftp.readOnly;
    remote = new RemoteBrowser(m);

    screen = new WorkspaceScreen(m, "Network & sharing", this::handleBack);
    LinearLayout topPad = m.add(screen.content, m.col());
    m.pad(topPad, 16, 6);
    tabBarHolder = m.add(topPad, m.col());
    pageHolder = m.put(screen.content, m.col(), MATCH, 0, 1);

    Runnable listener =
        () -> {
          if (screen != null && m.dialog == screen.dialog && tabIndex < 2) renderTab();
        };
    ShareService.listeners.add(listener);
    startDiscovery(listener);
    screen.dialog.setOnDismissListener(
        d -> {
          ShareService.listeners.remove(listener);
          stopDiscovery();
          if (m.dialog == d) m.dialog = null;
        });

    renderTab();
  }

  private void handleBack() {
    if (tabIndex == 2 && remote != null && remote.handleBack()) return;
    screen.close();
  }

  private void renderTab() {
    tabBarHolder.removeAllViews();
    screen.segmentedTabs(
        tabBarHolder,
        new String[] {"Wi-Fi Share", "FTP Server", "Remote Drives"},
        tabIndex,
        idx -> {
          if (idx == tabIndex) return;
          int direction = idx > tabIndex ? 1 : -1;
          tabIndex = idx;
          renderTab();
          Motion.enter(pageHolder, direction * m.dp(16), 0);
        });

    pageHolder.removeAllViews();
    if (tabIndex == 2) {
      remote.mount(screen, pageHolder);
      return;
    }

    ScrollView sc = m.put(pageHolder, new ScrollView(m), MATCH, 0, 1);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout body = m.col();
    m.pad(body, 16, 8);
    sc.addView(body);

    if (ShareService.lastError != null) {
      LinearLayout err = screen.card(body);
      m.add(err, m.label("Error: " + ShareService.lastError, 14, m.accent, true));
      m.gap(body, 10);
    }

    if (tabIndex == 0) renderHttpTab(body);
    else renderFtpTab(body);
  }

  private void renderHttpTab(LinearLayout body) {
    boolean active = ShareService.httpRunning();
    File shared = active && ShareService.httpRoot != null ? ShareService.httpRoot : targetFolder;

    LinearLayout hero = screen.card(body);
    m.add(
        hero,
        m.one(
            active ? "Sharing active on local Wi-Fi" : "Share files to any web browser",
            17,
            active ? m.accent : m.fg,
            true));
    m.gap(hero, 4);
    m.add(
        hero,
        m.label(
            "Folder: "
                + m.title(shared)
                + "\nDevices on the same Wi-Fi or hotspot can browse and download without installing an app.",
            13,
            m.sub,
            false));
    m.gap(hero, 12);

    if (!active) {
      m.put(
          hero,
          m.pill(
              ic_folder_open,
              "Choose folder to share",
              m.raised,
              m.fg,
              () ->
                  Folders.choose(
                      m,
                      "Share folder",
                      "Select folder",
                      picked -> {
                        targetFolder = picked;
                        open(picked, 0);
                      })),
          MATCH,
          WRAP,
          0);
      m.gap(hero, 10);
    }

    m.add(
        hero,
        m.pill(
            active ? ic_block : ic_wifi,
            active ? "Stop Wi-Fi Share" : "Start Wi-Fi Share",
            active ? m.chip : m.accent,
            active ? m.onChip : m.onAccent,
            () -> {
              if (active) ShareService.stopHttp(m);
              else ShareService.startHttp(m, targetFolder, allowUploads);
            }));

    m.gap(body, 10);
    screen.switchRow(
        body,
        ic_upload_file,
        "Allow browser uploads",
        "Let connected browsers upload files into the shared folder",
        active ? ShareService.http.allowUpload : allowUploads,
        on -> {
          allowUploads = on;
          if (ShareService.httpRunning()) ShareService.http.allowUpload = on;
        });

    if (active) {
      String url = ShareService.httpUrl();
      m.gap(body, 12);
      LinearLayout qrCard = screen.card(body);
      qrCard.setGravity(Gravity.CENTER_HORIZONTAL);
      try {
        Bitmap qr = QrCode.encode(url).toBitmap(m.dp(208), Color.BLACK, Color.WHITE);
        ImageView iv = new ImageView(m);
        iv.setImageBitmap(qr);
        iv.setBackground(m.shape(Color.WHITE, 16));
        m.pad(iv, 10, 10);
        iv.setContentDescription("QR code for " + url);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(m.dp(220), m.dp(220));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        qrCard.addView(iv, lp);
      } catch (Exception ignored) {
      }
      m.gap(qrCard, 10);
      TextView linkText = m.add(qrCard, m.label(url, 14, m.fg, true));
      linkText.setGravity(Gravity.CENTER);
      linkText.setTextIsSelectable(true);
      m.gap(qrCard, 12);
      LinearLayout acts = m.add(qrCard, m.row());
      m.put(
          acts,
          m.pill(ic_content_copy, "Copy link", m.chip, m.onChip, () -> m.tools.clip(url)),
          0,
          WRAP,
          1);
      m.gap(acts, 8);
      m.put(
          acts,
          m.pill(
              ic_share,
              "Share",
              m.chip,
              m.onChip,
              () -> {
                Intent send =
                    new Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, url);
                m.startActivity(Intent.createChooser(send, "Share link"));
              }),
          0,
          WRAP,
          1);
    }

    m.gap(body, 12);
    LinearLayout peerCard = screen.card(body);
    m.add(peerCard, m.one("Nearby Lilac devices", 15, m.fg, true));
    m.gap(peerCard, 4);
    if (peers.isEmpty()) {
      m.add(
          peerCard,
          m.label("Listening on local Wi-Fi for other devices sharing with Lilac…", 13, m.sub, false));
    } else {
      for (String p : new ArrayList<>(peers)) {
        m.add(peerCard, m.label("• " + p, 14, m.accent, true));
      }
    }
  }

  private void renderFtpTab(LinearLayout body) {
    boolean active = ShareService.ftpRunning();
    File shared = active && ShareService.ftpRoot != null ? ShareService.ftpRoot : targetFolder;

    LinearLayout hero = screen.card(body);
    m.add(
        hero,
        m.one(
            active ? "FTP server running" : "Local FTP server",
            17,
            active ? m.accent : m.fg,
            true));
    m.gap(hero, 4);
    m.add(
        hero,
        m.label(
            "Folder: "
                + m.title(shared)
                + "\nConnect from FileZilla, Cyberduck, Windows Explorer, macOS Finder, or another phone.",
            13,
            m.sub,
            false));
    m.gap(hero, 12);

    if (!active) {
      m.put(
          hero,
          m.pill(
              ic_folder_open,
              "Choose folder to share",
              m.raised,
              m.fg,
              () ->
                  Folders.choose(
                      m,
                      "FTP folder",
                      "Select folder",
                      picked -> {
                        targetFolder = picked;
                        open(picked, 1);
                      })),
          MATCH,
          WRAP,
          0);
      m.gap(hero, 10);
    }

    m.add(
        hero,
        m.pill(
            active ? ic_block : ic_folder_shared,
            active ? "Stop FTP Server" : "Start FTP Server",
            active ? m.chip : m.accent,
            active ? m.onChip : m.onAccent,
            () -> {
              if (active) ShareService.stopFtp(m);
              else ShareService.startFtp(m, targetFolder, ftpReadOnly);
            }));

    m.gap(body, 10);
    screen.switchRow(
        body,
        ic_lock_fill,
        "Read-only access",
        "Prevent connected FTP clients from modifying or deleting files",
        active ? ShareService.ftp.readOnly : ftpReadOnly,
        on -> {
          ftpReadOnly = on;
          if (ShareService.ftpRunning()) ShareService.ftp.readOnly = on;
        });

    if (active) {
      String url = ShareService.ftpUrl();
      FtpServer s = ShareService.ftp;
      m.gap(body, 12);
      LinearLayout creds = screen.card(body);
      m.add(creds, m.one("Connection details", 15, m.accent, true));
      m.gap(creds, 8);
      TextView details =
          m.add(
              creds,
              m.label(
                  "Address:  " + url + "\nUsername:  " + s.username + "\nPassword:  " + s.password,
                  15,
                  m.fg,
                  true));
      details.setLineSpacing(m.dp(4), 1);
      details.setTextIsSelectable(true);
      m.gap(creds, 12);
      LinearLayout acts = m.add(creds, m.row());
      m.put(
          acts,
          m.pill(ic_content_copy, "Copy address", m.chip, m.onChip, () -> m.tools.clip(url)),
          0,
          WRAP,
          1);
      m.gap(acts, 8);
      m.put(
          acts,
          m.pill(ic_content_copy, "Copy password", m.chip, m.onChip, () -> m.tools.clip(s.password)),
          0,
          WRAP,
          1);
    }
  }

  private void startDiscovery(Runnable refresh) {
    stopDiscovery();
    peers.clear();
    nsd = m.getSystemService(NsdManager.class);
    if (nsd == null) return;
    discovery =
        new NsdManager.DiscoveryListener() {
          public void onStartDiscoveryFailed(String t, int e) {}

          public void onStopDiscoveryFailed(String t, int e) {}

          public void onDiscoveryStarted(String t) {}

          public void onDiscoveryStopped(String t) {}

          public void onServiceFound(NsdServiceInfo info) {
            String name = info.getServiceName();
            if (name != null && !peers.contains(name)) {
              peers.add(name);
              m.ui.post(refresh);
            }
          }

          public void onServiceLost(NsdServiceInfo info) {
            String name = info.getServiceName();
            if (name != null && peers.remove(name)) {
              m.ui.post(refresh);
            }
          }
        };
    try {
      nsd.discoverServices(ShareService.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery);
    } catch (RuntimeException ignored) {
    }
  }

  private void stopDiscovery() {
    if (nsd != null && discovery != null) {
      try {
        nsd.stopServiceDiscovery(discovery);
      } catch (RuntimeException ignored) {
      }
    }
    discovery = null;
  }
}
