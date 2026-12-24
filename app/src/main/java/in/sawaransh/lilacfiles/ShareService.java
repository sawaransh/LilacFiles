package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.net.nsd.*;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.*;

/** Foreground service hosting optional LAN HTTP and FTP sharing servers plus mDNS discovery. */
public final class ShareService extends Service {
  static final String CHANNEL = "wifi_share";
  static final int NOTICE = 250;
  static final String ACTION_STOP = "in.sawaransh.lilacfiles.STOP_SHARE";
  static final String ACTION_START_HTTP = "in.sawaransh.lilacfiles.START_HTTP";
  static final String ACTION_START_FTP = "in.sawaransh.lilacfiles.START_FTP";
  static final String ACTION_STOP_HTTP = "in.sawaransh.lilacfiles.STOP_HTTP";
  static final String ACTION_STOP_FTP = "in.sawaransh.lilacfiles.STOP_FTP";
  static final String EXTRA_ROOT = "root";
  static final String EXTRA_UPLOAD = "upload";
  static final String EXTRA_READONLY = "readonly";
  static final String SERVICE_TYPE = "_lilacfiles._tcp.";

  static volatile WebShareServer http;
  static volatile FtpServer ftp;
  static volatile File httpRoot, ftpRoot;
  static volatile String lastError;
  static final Set<Runnable> listeners = new HashSet<>();
  static final Handler ui = new Handler(Looper.getMainLooper());

  private NsdManager nsd;
  private NsdManager.RegistrationListener regListener;
  private boolean registered;

  static void notifyChanged() {
    ui.post(
        () -> {
          for (Runnable r : new ArrayList<>(listeners)) r.run();
        });
  }

  static boolean httpRunning() {
    return http != null && http.isRunning();
  }

  static boolean ftpRunning() {
    return ftp != null && ftp.isRunning();
  }

  static boolean anyRunning() {
    return httpRunning() || ftpRunning();
  }

  static String localIp() {
    try {
      Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
      if (ifaces == null) return "127.0.0.1";
      String fallback = null;
      while (ifaces.hasMoreElements()) {
        NetworkInterface nif = ifaces.nextElement();
        if (!nif.isUp() || nif.isLoopback()) continue;
        String name = nif.getName().toLowerCase(Locale.ROOT);
        boolean preferred =
            name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("eth");
        Enumeration<InetAddress> addrs = nif.getInetAddresses();
        while (addrs.hasMoreElements()) {
          InetAddress a = addrs.nextElement();
          if (a instanceof Inet4Address && !a.isLoopbackAddress() && a.isSiteLocalAddress()) {
            if (preferred) return a.getHostAddress();
            if (fallback == null) fallback = a.getHostAddress();
          }
        }
      }
      return fallback != null ? fallback : "127.0.0.1";
    } catch (SocketException e) {
      return "127.0.0.1";
    }
  }

  static String httpUrl() {
    WebShareServer s = http;
    return s != null && s.isRunning() ? s.baseUrl(localIp()) : null;
  }

  static String ftpUrl() {
    FtpServer s = ftp;
    return s != null && s.isRunning() ? "ftp://" + localIp() + ":" + s.getPort() + "/" : null;
  }

  static void startHttp(Context c, File root, boolean allowUpload) {
    Intent i =
        new Intent(c, ShareService.class)
            .setAction(ACTION_START_HTTP)
            .putExtra(EXTRA_ROOT, root.getPath())
            .putExtra(EXTRA_UPLOAD, allowUpload);
    c.startForegroundService(i);
  }

  static void startFtp(Context c, File root, boolean readOnly) {
    Intent i =
        new Intent(c, ShareService.class)
            .setAction(ACTION_START_FTP)
            .putExtra(EXTRA_ROOT, root.getPath())
            .putExtra(EXTRA_READONLY, readOnly);
    c.startForegroundService(i);
  }

  static void stopHttp(Context c) {
    c.startService(new Intent(c, ShareService.class).setAction(ACTION_STOP_HTTP));
  }

  static void stopFtp(Context c) {
    c.startService(new Intent(c, ShareService.class).setAction(ACTION_STOP_FTP));
  }

  static void stopAll(Context c) {
    c.startService(new Intent(c, ShareService.class).setAction(ACTION_STOP));
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  @Override
  public void onCreate() {
    super.onCreate();
    getSystemService(NotificationManager.class)
        .createNotificationChannel(
            new NotificationChannel(CHANNEL, "Wireless file sharing", NotificationManager.IMPORTANCE_LOW));
    nsd = getSystemService(NsdManager.class);
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    String action = intent == null ? ACTION_STOP : intent.getAction();
    if (action == null) action = ACTION_STOP;
    lastError = null;
    try {
      switch (action) {
        case ACTION_START_HTTP: {
          String path = intent.getStringExtra(EXTRA_ROOT);
          File root = path == null ? Environment.getExternalStorageDirectory() : new File(path);
          boolean upload = intent.getBooleanExtra(EXTRA_UPLOAD, false);
          if (http != null) http.stop();
          WebShareServer srv = new WebShareServer(root, null, upload);
          srv.start(8080);
          http = srv;
          httpRoot = root;
          registerNsd(srv.getPort());
          updateForeground();
          break;
        }
        case ACTION_START_FTP: {
          String path = intent.getStringExtra(EXTRA_ROOT);
          File root = path == null ? Environment.getExternalStorageDirectory() : new File(path);
          boolean readOnly = intent.getBooleanExtra(EXTRA_READONLY, true);
          if (ftp != null) ftp.stop();
          FtpServer srv = new FtpServer(root, "lilac", null, readOnly);
          srv.start(2121);
          ftp = srv;
          ftpRoot = root;
          updateForeground();
          break;
        }
        case ACTION_STOP_HTTP:
          stopHttpServer();
          maybeStopService();
          break;
        case ACTION_STOP_FTP:
          stopFtpServer();
          maybeStopService();
          break;
        default:
          stopHttpServer();
          stopFtpServer();
          stopForeground(STOP_FOREGROUND_REMOVE);
          stopSelf();
          break;
      }
    } catch (Exception e) {
      lastError = e.getMessage() == null ? "Unable to start sharing" : e.getMessage();
      maybeStopService();
    }
    notifyChanged();
    return START_NOT_STICKY;
  }

  private void stopHttpServer() {
    unregisterNsd();
    if (http != null) {
      http.stop();
      http = null;
    }
    httpRoot = null;
  }

  private void stopFtpServer() {
    if (ftp != null) {
      ftp.stop();
      ftp = null;
    }
    ftpRoot = null;
  }

  private void maybeStopService() {
    if (!anyRunning()) {
      stopForeground(STOP_FOREGROUND_REMOVE);
      stopSelf();
    } else {
      updateForeground();
    }
  }

  private void updateForeground() {
    Intent open = new Intent(this, Main.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
    PendingIntent openPi =
        PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    Intent stop = new Intent(this, ShareService.class).setAction(ACTION_STOP);
    PendingIntent stopPi =
        PendingIntent.getService(this, 2, stop, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

    String title = "Wireless sharing active";
    String detail;
    if (httpRunning() && ftpRunning()) detail = "HTTP :" + http.getPort() + "  ·  FTP :" + ftp.getPort();
    else if (httpRunning()) detail = httpUrl();
    else if (ftpRunning()) detail = ftpUrl();
    else detail = "Starting…";

    Notification n =
        new Notification.Builder(this, CHANNEL)
            .setSmallIcon(ic_wifi)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(new Notification.Action.Builder(null, "Stop", stopPi).build())
            .build();
    startForeground(NOTICE, n);
  }

  private void registerNsd(int port) {
    unregisterNsd();
    if (nsd == null) return;
    try {
      NsdServiceInfo info = new NsdServiceInfo();
      info.setServiceName("Lilac Files (" + Build.MODEL + ")");
      info.setServiceType(SERVICE_TYPE);
      info.setPort(port);
      regListener =
          new NsdManager.RegistrationListener() {
            @Override
            public void onServiceRegistered(NsdServiceInfo serviceInfo) {
              registered = true;
            }

            @Override
            public void onRegistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {
              registered = false;
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo serviceInfo) {
              registered = false;
            }

            @Override
            public void onUnregistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {}
          };
      nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, regListener);
    } catch (RuntimeException ignored) {
    }
  }

  private void unregisterNsd() {
    if (nsd != null && regListener != null && registered) {
      try {
        nsd.unregisterService(regListener);
      } catch (RuntimeException ignored) {
      }
    }
    registered = false;
    regListener = null;
  }

  @Override
  public void onDestroy() {
    stopHttpServer();
    stopFtpServer();
    notifyChanged();
    super.onDestroy();
  }
}
