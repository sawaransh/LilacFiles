package in.sawaransh.lilacfiles;

import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import moe.shizuku.api.BinderContainer;

/**
 * Zero-dependency Shizuku IPC bridge speaking directly to moe.shizuku.server.IShizukuService,
 * moe.shizuku.server.IShizukuApplication, and moe.shizuku.server.IRemoteProcess over Binder.
 */
public final class ShizukuBridge {
  private static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
  private static final String EXTRA_BINDER = "moe.shizuku.privileged.api.intent.extra.BINDER";
  private static final String DESC_SERVICE = "moe.shizuku.server.IShizukuService";
  private static final String DESC_APP = "moe.shizuku.server.IShizukuApplication";
  private static final String DESC_PROCESS = "moe.shizuku.server.IRemoteProcess";

  private static final int TX_GET_VERSION = IBinder.FIRST_CALL_TRANSACTION + 2;
  private static final int TX_GET_UID = IBinder.FIRST_CALL_TRANSACTION + 3;
  private static final int TX_NEW_PROCESS = IBinder.FIRST_CALL_TRANSACTION + 7;
  private static final int TX_REQUEST_PERMISSION = IBinder.FIRST_CALL_TRANSACTION + 14;
  private static final int TX_CHECK_SELF_PERMISSION = IBinder.FIRST_CALL_TRANSACTION + 15;
  private static final int TX_ATTACH_APPLICATION_V11 = IBinder.FIRST_CALL_TRANSACTION + 13;
  private static final int TX_ATTACH_APPLICATION_V13 = IBinder.FIRST_CALL_TRANSACTION + 17;

  private static final int TX_APP_BIND = IBinder.FIRST_CALL_TRANSACTION + 1;
  private static final int TX_APP_PERMISSION_RESULT = IBinder.FIRST_CALL_TRANSACTION + 2;

  private static final int TX_PROC_INPUT = IBinder.FIRST_CALL_TRANSACTION + 1;
  private static final int TX_PROC_ERROR = IBinder.FIRST_CALL_TRANSACTION + 2;
  private static final int TX_PROC_WAIT_FOR = IBinder.FIRST_CALL_TRANSACTION + 3;
  private static final int TX_PROC_DESTROY = IBinder.FIRST_CALL_TRANSACTION + 5;

  private static volatile IBinder serviceBinder;
  private static volatile boolean attached;
  private static volatile boolean permissionGranted;
  private static volatile int serverUid = -1;
  private static volatile int serverVersion = -1;

  private static final Binder appCallback =
      new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
          if (code == TX_APP_BIND) {
            data.enforceInterface(DESC_APP);
            if (data.readInt() != 0) {
              Bundle b = Bundle.CREATOR.createFromParcel(data);
              serverUid = b.getInt("shizuku:attach-reply-uid", -1);
              serverVersion = b.getInt("shizuku:attach-reply-version", -1);
              permissionGranted = b.getBoolean("shizuku:attach-reply-permission-granted", false);
            }
            return true;
          }
          if (code == TX_APP_PERMISSION_RESULT) {
            data.enforceInterface(DESC_APP);
            data.readInt(); // requestCode
            if (data.readInt() != 0) {
              Bundle b = Bundle.CREATOR.createFromParcel(data);
              permissionGranted = b.getBoolean("shizuku:request-permission-reply-allowed", false);
            }
            return true;
          }
          return super.onTransact(code, data, reply, flags);
        }
      };

  static void receiveBinder(Context c, IBinder binder) {
    if (binder == null || !binder.pingBinder()) return;
    serviceBinder = binder;
    attached = false;
    try {
      binder.linkToDeath(
          () -> {
            if (serviceBinder == binder) {
              serviceBinder = null;
              attached = false;
              permissionGranted = false;
              serverUid = -1;
              serverVersion = -1;
            }
          },
          0);
    } catch (Throwable ignored) {
    }
    if (c != null) ensureAttached(c, binder);
  }

  static boolean isInstalled(Context c) {
    try {
      c.getPackageManager().getPackageInfo(SHIZUKU_PKG, 0);
      return true;
    } catch (PackageManager.NameNotFoundException e) {
      return false;
    }
  }

  static IBinder getBinder(Context c) {
    IBinder b = serviceBinder;
    if (b != null && b.pingBinder()) {
      ensureAttached(c, b);
      return b;
    }
    return null;
  }

  private static synchronized void ensureAttached(Context c, IBinder b) {
    if (attached || c == null || b == null) return;
    if (attachV13(c.getPackageName(), b) || attachV11(c.getPackageName(), b)) {
      attached = true;
    }
  }

  private static boolean attachV13(String pkg, IBinder b) {
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_SERVICE);
      data.writeStrongBinder(appCallback);
      Bundle args = new Bundle();
      args.putInt("shizuku:attach-api-version", 13);
      args.putString("shizuku:attach-package-name", pkg);
      data.writeInt(1);
      args.writeToParcel(data, 0);
      boolean ok = b.transact(TX_ATTACH_APPLICATION_V13, data, reply, 0);
      reply.readException();
      return ok;
    } catch (Throwable e) {
      return false;
    } finally {
      data.recycle();
      reply.recycle();
    }
  }

  private static boolean attachV11(String pkg, IBinder b) {
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_SERVICE);
      data.writeStrongBinder(appCallback);
      data.writeString(pkg);
      boolean ok = b.transact(TX_ATTACH_APPLICATION_V11, data, reply, 0);
      reply.readException();
      return ok;
    } catch (Throwable e) {
      return false;
    } finally {
      data.recycle();
      reply.recycle();
    }
  }

  static boolean isRunning(Context c) {
    IBinder b = getBinder(c);
    if (b == null) return false;
    if (serverVersion >= 11) return true;
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_SERVICE);
      b.transact(TX_GET_VERSION, data, reply, 0);
      reply.readException();
      serverVersion = reply.readInt();
      return serverVersion >= 11;
    } catch (Throwable e) {
      return false;
    } finally {
      data.recycle();
      reply.recycle();
    }
  }

  static int getUid(Context c) {
    IBinder b = getBinder(c);
    if (b == null) return -1;
    if (serverUid >= 0) return serverUid;
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_SERVICE);
      b.transact(TX_GET_UID, data, reply, 0);
      reply.readException();
      serverUid = reply.readInt();
      return serverUid;
    } catch (Throwable e) {
      return -1;
    } finally {
      data.recycle();
      reply.recycle();
    }
  }

  static boolean hasPermission(Context c) {
    IBinder b = getBinder(c);
    if (b == null) return false;
    if (permissionGranted) return true;
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_SERVICE);
      b.transact(TX_CHECK_SELF_PERMISSION, data, reply, 0);
      reply.readException();
      permissionGranted = reply.readInt() != 0;
      return permissionGranted;
    } catch (Throwable e) {
      return false;
    } finally {
      data.recycle();
      reply.recycle();
    }
  }

  static boolean requestPermission(Context c, int requestCode) {
    IBinder b = getBinder(c);
    if (b == null) return false;
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_SERVICE);
      data.writeInt(requestCode);
      b.transact(TX_REQUEST_PERMISSION, data, reply, 0);
      reply.readException();
      return true;
    } catch (Throwable e) {
      return false;
    } finally {
      data.recycle();
      reply.recycle();
    }
  }

  static RootAccess.CmdResult exec(Context c, String script) throws IOException {
    IBinder b = getBinder(c);
    if (b == null) throw new IOException("Shizuku service is not running");
    IBinder proc = newProcess(b, new String[] {"sh", "-c", script});
    if (proc == null) throw new IOException("Failed to start Shizuku shell process");
    try {
      ParcelFileDescriptor inPfd = readPfd(proc, TX_PROC_INPUT);
      ParcelFileDescriptor errPfd = readPfd(proc, TX_PROC_ERROR);
      String stdout = inPfd != null ? readAll(inPfd) : "";
      String stderr = errPfd != null ? readAll(errPfd) : "";
      int code = waitFor(proc);
      return new RootAccess.CmdResult(code, stdout, stderr);
    } finally {
      destroy(proc);
    }
  }

  private static IBinder newProcess(IBinder service, String[] cmd) throws IOException {
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_SERVICE);
      data.writeStringArray(cmd);
      data.writeStringArray(null);
      data.writeString(null);
      service.transact(TX_NEW_PROCESS, data, reply, 0);
      reply.readException();
      return reply.readStrongBinder();
    } catch (RemoteException e) {
      throw new IOException("Shizuku RPC failed: " + e.getMessage(), e);
    } finally {
      data.recycle();
      reply.recycle();
    }
  }

  private static ParcelFileDescriptor readPfd(IBinder proc, int tx) {
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_PROCESS);
      proc.transact(tx, data, reply, 0);
      reply.readException();
      if (reply.readInt() != 0) {
        return ParcelFileDescriptor.CREATOR.createFromParcel(reply);
      }
      return null;
    } catch (Throwable e) {
      return null;
    } finally {
      data.recycle();
      reply.recycle();
    }
  }

  private static int waitFor(IBinder proc) {
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_PROCESS);
      proc.transact(TX_PROC_WAIT_FOR, data, reply, 0);
      reply.readException();
      return reply.readInt();
    } catch (Throwable e) {
      return -1;
    } finally {
      data.recycle();
      reply.recycle();
    }
  }

  private static void destroy(IBinder proc) {
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_PROCESS);
      proc.transact(TX_PROC_DESTROY, data, reply, 0);
    } catch (Throwable ignored) {
    } finally {
      data.recycle();
      reply.recycle();
    }
  }

  private static String readAll(ParcelFileDescriptor pfd) {
    StringBuilder sb = new StringBuilder();
    try (ParcelFileDescriptor auto = pfd;
        BufferedReader br =
            new BufferedReader(
                new InputStreamReader(
                    new ParcelFileDescriptor.AutoCloseInputStream(auto),
                    StandardCharsets.UTF_8))) {
      String line;
      while ((line = br.readLine()) != null) sb.append(line).append('\n');
    } catch (IOException ignored) {
    }
    return sb.toString();
  }

  /**
   * Receives incoming Shizuku binder via ContentProvider.call("sendBinder") just like
   * rikka.shizuku.ShizukuProvider, using Shizuku's wire-compatible moe.shizuku.api.BinderContainer.
   */
  public static final class ReceiverProvider extends ContentProvider {
    @Override
    public boolean onCreate() {
      return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
      if ("sendBinder".equals(method) && extras != null) {
        extras.setClassLoader(BinderContainer.class.getClassLoader());
        BinderContainer container = extras.getParcelable(EXTRA_BINDER);
        if (container != null && container.binder != null) {
          receiveBinder(getContext(), container.binder);
        }
        return new Bundle();
      }
      if ("getBinder".equals(method)) {
        Bundle out = new Bundle();
        if (serviceBinder != null && serviceBinder.pingBinder()) {
          out.putParcelable(EXTRA_BINDER, new BinderContainer(serviceBinder));
        }
        return out;
      }
      return null;
    }

    @Override
    public android.database.Cursor query(
        Uri u, String[] p, String s, String[] a, String o) {
      return null;
    }

    @Override
    public String getType(Uri u) {
      return null;
    }

    @Override
    public Uri insert(Uri u, ContentValues v) {
      return null;
    }

    @Override
    public int delete(Uri u, String s, String[] a) {
      return 0;
    }

    @Override
    public int update(Uri u, ContentValues v, String s, String[] a) {
      return 0;
    }
  }
}
