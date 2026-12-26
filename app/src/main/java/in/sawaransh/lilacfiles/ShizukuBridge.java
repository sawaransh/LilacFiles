package in.sawaransh.lilacfiles;

import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import rikka.shizuku.BinderContainer;

/**
 * Zero-dependency Shizuku IPC bridge speaking directly to moe.shizuku.server.IShizukuService
 * and moe.shizuku.server.IRemoteProcess over Android Binder.
 */
public final class ShizukuBridge {
  private static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
  private static final String SHIZUKU_AUTHORITY = "moe.shizuku.privileged.api.shizuku";
  private static final String EXTRA_BINDER = "moe.shizuku.privileged.api.intent.extra.BINDER";
  private static final String DESC_SERVICE = "moe.shizuku.server.IShizukuService";
  private static final String DESC_PROCESS = "moe.shizuku.server.IRemoteProcess";

  private static final int TX_GET_VERSION = IBinder.FIRST_CALL_TRANSACTION + 2;
  private static final int TX_GET_UID = IBinder.FIRST_CALL_TRANSACTION + 3;
  private static final int TX_NEW_PROCESS = IBinder.FIRST_CALL_TRANSACTION + 7;
  private static final int TX_REQUEST_PERMISSION = IBinder.FIRST_CALL_TRANSACTION + 14;
  private static final int TX_CHECK_SELF_PERMISSION = IBinder.FIRST_CALL_TRANSACTION + 15;
  private static final int TX_ATTACH_APPLICATION = IBinder.FIRST_CALL_TRANSACTION + 17;

  private static final int TX_PROC_OUTPUT = IBinder.FIRST_CALL_TRANSACTION + 0;
  private static final int TX_PROC_INPUT = IBinder.FIRST_CALL_TRANSACTION + 1;
  private static final int TX_PROC_ERROR = IBinder.FIRST_CALL_TRANSACTION + 2;
  private static final int TX_PROC_WAIT_FOR = IBinder.FIRST_CALL_TRANSACTION + 3;
  private static final int TX_PROC_DESTROY = IBinder.FIRST_CALL_TRANSACTION + 5;

  private static volatile IBinder serviceBinder;
  private static volatile boolean attached;

  private static final Binder appCallback =
      new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
          if (code == IBinder.FIRST_CALL_TRANSACTION + 2
              || code == IBinder.FIRST_CALL_TRANSACTION + 3) {
            return true;
          }
          return super.onTransact(code, data, reply, flags);
        }
      };

  static void receiveBinder(IBinder binder) {
    if (binder != null && binder.pingBinder()) {
      serviceBinder = binder;
      attached = false;
    }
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
    try {
      Bundle reply =
          c.getContentResolver()
              .call(Uri.parse("content://" + SHIZUKU_AUTHORITY), "getBinder", null, new Bundle());
      if (reply != null) {
        reply.setClassLoader(BinderContainer.class.getClassLoader());
        BinderContainer container = reply.getParcelable(EXTRA_BINDER);
        if (container != null && container.binder != null && container.binder.pingBinder()) {
          serviceBinder = container.binder;
          attached = false;
          ensureAttached(c, serviceBinder);
          return serviceBinder;
        }
      }
    } catch (Throwable ignored) {
    }
    return null;
  }

  private static void ensureAttached(Context c, IBinder b) {
    if (attached) return;
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_SERVICE);
      data.writeStrongBinder(appCallback);
      Bundle args = new Bundle();
      args.putString("shizuku:attach-api-package-name", c.getPackageName());
      args.putInt("shizuku:attach-api-version", 13);
      data.writeInt(1);
      args.writeToParcel(data, 0);
      b.transact(TX_ATTACH_APPLICATION, data, reply, 0);
      reply.readException();
      attached = true;
    } catch (Throwable ignored) {
    } finally {
      data.recycle();
      reply.recycle();
    }
  }

  static boolean isRunning(Context c) {
    IBinder b = getBinder(c);
    if (b == null) return false;
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_SERVICE);
      b.transact(TX_GET_VERSION, data, reply, 0);
      reply.readException();
      return reply.readInt() >= 11;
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
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_SERVICE);
      b.transact(TX_GET_UID, data, reply, 0);
      reply.readException();
      return reply.readInt();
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
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try {
      data.writeInterfaceToken(DESC_SERVICE);
      b.transact(TX_CHECK_SELF_PERMISSION, data, reply, 0);
      reply.readException();
      return reply.readInt() != 0;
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
   * rikka.shizuku.ShizukuProvider, with zero external dependencies.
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
          receiveBinder(container.binder);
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
