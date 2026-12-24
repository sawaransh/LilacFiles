package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.Dialog;
import android.content.*;
import android.graphics.Bitmap;
import android.net.nsd.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;

/** Bottom-sheet controller for HTTP browser sharing, QR code, FTP server, and LAN discovery. */
final class WifiShare {
  final Main m;
  private NsdManager nsd;
  private NsdManager.DiscoveryListener discovery;
  private final List<String> peers = new ArrayList<>();

  WifiShare(Main m) {
    this.m = m;
  }

  void open(File folder) {
    File target = folder != null && folder.isDirectory() ? folder : m.root;
    if (!m.all) {
      m.accessInfo();
      return;
    }
    Background.permission(m);
    LinearLayout box = m.sheet("Wireless sharing");
    Dialog owner = m.dialog;
    LinearLayout dynamic = m.add(box, m.col());

    Runnable rebuild =
        new Runnable() {
          @Override
          public void run() {
            if (m.dialog != owner || m.isDestroyed()) return;
            dynamic.removeAllViews();
            if (ShareService.lastError != null) {
              m.hint(dynamic, "Error: " + ShareService.lastError);
            }

            // --- HTTP Browser Sharing ---
            m.add(dynamic, m.one("Browser sharing (HTTP)", 16, m.fg, true));
            if (ShareService.httpRunning()) {
              String url = ShareService.httpUrl();
              m.hint(dynamic, "Open on the same Wi-Fi or scan the QR code.\nSharing: " + m.title(ShareService.httpRoot));
              try {
                Bitmap qr = QrCode.encode(url).toBitmap(m.dp(200));
                ImageView iv = new ImageView(m);
                iv.setImageBitmap(qr);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setContentDescription("QR code for " + url);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(m.dp(200), m.dp(200));
                lp.gravity = Gravity.CENTER_HORIZONTAL;
                lp.topMargin = m.dp(10);
                lp.bottomMargin = m.dp(10);
                dynamic.addView(iv, lp);
              } catch (Exception ignored) {
              }
              m.hint(dynamic, url);
              m.option(dynamic, ic_content_copy, "Copy link", () -> m.tools.clip(url));
              m.option(
                  dynamic,
                  ic_share,
                  "Share link",
                  () -> {
                    Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url);
                    m.startActivity(Intent.createChooser(send, "Share link"));
                  });
              m.option(
                  dynamic,
                  ic_upload_file,
                  ShareService.http.allowUpload ? "Disable browser uploads" : "Allow browser uploads",
                  () -> {
                    ShareService.http.allowUpload = !ShareService.http.allowUpload;
                    run();
                  });
              m.option(dynamic, ic_block, "Stop browser sharing", () -> ShareService.stopHttp(m));
            } else {
              m.hint(dynamic, "Share " + m.title(target) + " to any phone or computer browser over Wi-Fi.");
              m.option(
                  dynamic,
                  ic_wifi,
                  "Start browser sharing (read-only)",
                  () -> ShareService.startHttp(m, target, false));
              m.option(
                  dynamic,
                  ic_upload_file,
                  "Start browser sharing (allow uploads)",
                  () -> ShareService.startHttp(m, target, true));
            }

            m.gap(dynamic, 14);

            // --- FTP Server ---
            m.add(dynamic, m.one("FTP server", 16, m.fg, true));
            if (ShareService.ftpRunning()) {
              String url = ShareService.ftpUrl();
              FtpServer s = ShareService.ftp;
              m.hint(
                  dynamic,
                  url
                      + "\nUser: "
                      + s.username
                      + "  ·  Password: "
                      + s.password
                      + (s.readOnly ? "  ·  Read-only" : "  ·  Read & write"));
              m.option(dynamic, ic_content_copy, "Copy FTP address", () -> m.tools.clip(url));
              m.option(
                  dynamic,
                  ic_content_copy,
                  "Copy password",
                  () -> m.tools.clip(s.password));
              m.option(dynamic, ic_block, "Stop FTP server", () -> ShareService.stopFtp(m));
            } else {
              m.hint(dynamic, "Connect from FileZilla, Cyberduck, or another file manager.");
              m.option(
                  dynamic,
                  ic_folder_shared,
                  "Start FTP server (read-only)",
                  () -> ShareService.startFtp(m, target, true));
              m.option(
                  dynamic,
                  ic_swap_horiz,
                  "Start FTP server (read & write)",
                  () -> ShareService.startFtp(m, target, false));
            }

            m.gap(dynamic, 14);

            // --- Nearby Devices (NSD) ---
            m.add(dynamic, m.one("Nearby devices", 16, m.fg, true));
            if (peers.isEmpty()) {
              m.hint(dynamic, "Searching your local network for other Lilac Files devices…");
            } else {
              for (String p : new ArrayList<>(peers)) {
                m.hint(dynamic, "• " + p);
              }
            }
          }
        };

    ShareService.listeners.add(rebuild);
    startDiscovery(owner, rebuild);
    owner.setOnDismissListener(
        d -> {
          ShareService.listeners.remove(rebuild);
          stopDiscovery();
        });
    rebuild.run();
  }

  private void startDiscovery(Dialog owner, Runnable refresh) {
    stopDiscovery();
    peers.clear();
    nsd = m.getSystemService(NsdManager.class);
    if (nsd == null) return;
    discovery =
        new NsdManager.DiscoveryListener() {
          @Override
          public void onStartDiscoveryFailed(String serviceType, int errorCode) {}

          @Override
          public void onStopDiscoveryFailed(String serviceType, int errorCode) {}

          @Override
          public void onDiscoveryStarted(String serviceType) {}

          @Override
          public void onDiscoveryStopped(String serviceType) {}

          @Override
          public void onServiceFound(NsdServiceInfo serviceInfo) {
            String name = serviceInfo.getServiceName();
            if (name != null && !peers.contains(name)) {
              peers.add(name);
              m.ui.post(
                  () -> {
                    if (m.dialog == owner) refresh.run();
                  });
            }
          }

          @Override
          public void onServiceLost(NsdServiceInfo serviceInfo) {
            String name = serviceInfo.getServiceName();
            if (name != null && peers.remove(name)) {
              m.ui.post(
                  () -> {
                    if (m.dialog == owner) refresh.run();
                  });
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
