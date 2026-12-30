package in.sawaransh.lilacfiles;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Privileged shell engine supporting BOTH:
 * 1. Persistent Root (`su --mount-master` / `su`) session — single superuser prompt, zero toast spam
 * 2. Shizuku (`IShizukuService` uid 0 or 2000) — works on non-rooted Android devices with Shizuku
 *
 * Powers restricted folder browsing (Android/data, Android/obb), file write-back on edit,
 * and reversible Android DocumentsUI override.
 */
final class RootAccess {
  static final String[] DOCUMENTS_UI_PACKAGES = {
    "com.google.android.documentsui", "com.android.documentsui"
  };

  static final class Entry {
    final String name;
    final String path;
    final boolean dir;
    final long size;
    final long modifiedMs;

    Entry(String name, String path, boolean dir, long size, long modifiedMs) {
      this.name = name;
      this.path = path;
      this.dir = dir;
      this.size = size;
      this.modifiedMs = modifiedMs;
    }
  }

  static final class CmdResult {
    final int code;
    final String stdout;
    final String stderr;

    CmdResult(int code, String stdout, String stderr) {
      this.code = code;
      this.stdout = stdout;
      this.stderr = stderr;
    }

    boolean ok() {
      return code == 0;
    }
  }

  interface Runner {
    CmdResult exec(String script) throws IOException;
  }

  static final int BACKEND_NONE = 0;
  static final int BACKEND_ROOT = 1;
  static final int BACKEND_SHIZUKU = 2;

  private static final Object SHELL_LOCK = new Object();
  private static Process suProcess;
  private static BufferedWriter suIn;
  private static BufferedReader suOut;
  private static volatile Context appContext;
  private static volatile int activeBackend = BACKEND_NONE;
  private static final Runner DEFAULT_RUNNER = RootAccess::execPrivileged;
  static volatile Runner runner = DEFAULT_RUNNER;

  static void init(Context c) {
    if (c != null) appContext = c.getApplicationContext();
  }

  static int backend() {
    return activeBackend;
  }

  static String backendLabel() {
    return activeBackend == BACKEND_SHIZUKU ? "Shizuku" : "Root";
  }

  static boolean isRestrictedAndroidDir(File volumeRoot, File target) {
    if (volumeRoot == null || target == null) return false;
    String base = volumeRoot.getPath();
    String path = target.getPath();
    if (!path.startsWith(base)) return false;
    String rel = path.substring(base.length());
    while (rel.startsWith("/")) rel = rel.substring(1);
    return rel.equals("Android/data")
        || rel.startsWith("Android/data/")
        || rel.equals("Android/obb")
        || rel.startsWith("Android/obb/");
  }

  static String quote(String s) {
    return "'" + s.replace("'", "'\\''") + "'";
  }

  static boolean requestRoot() {
    try {
      CmdResult r = runner == DEFAULT_RUNNER ? execPersistentSu("id") : runner.exec("id");
      if (r.ok() && r.stdout.contains("uid=0")) {
        activeBackend = BACKEND_ROOT;
        return true;
      }
      return false;
    } catch (Exception e) {
      return false;
    }
  }

  static boolean ensureShizuku(Context c) {
    init(c);
    if (runner != DEFAULT_RUNNER) {
      try {
        CmdResult r = runner.exec("id");
        if (r.ok() && (r.stdout.contains("uid=0") || r.stdout.contains("uid=2000"))) {
          activeBackend = BACKEND_SHIZUKU;
          return true;
        }
      } catch (Exception ignored) {
      }
      return false;
    }
    if (!ShizukuBridge.isRunning(c)) return false;
    if (ShizukuBridge.hasPermission(c)) {
      activeBackend = BACKEND_SHIZUKU;
      return true;
    }
    ShizukuBridge.requestPermission(c, 7301);
    return false;
  }

  static boolean ensureAny(Context c) {
    init(c);
    if (activeBackend == BACKEND_SHIZUKU && c != null && ShizukuBridge.hasPermission(c)) return true;
    if (activeBackend == BACKEND_ROOT && isPersistentSuAlive()) return true;
    if (c != null && ShizukuBridge.isRunning(c)) {
      if (ShizukuBridge.hasPermission(c)) {
        activeBackend = BACKEND_SHIZUKU;
        return true;
      }
      ShizukuBridge.requestPermission(c, 7301);
      return false;
    }
    return requestRoot();
  }

  private static boolean isPersistentSuAlive() {
    synchronized (SHELL_LOCK) {
      return suProcess != null && suProcess.isAlive() && suIn != null && suOut != null;
    }
  }

  static void closeSession() {
    synchronized (SHELL_LOCK) {
      if (suProcess != null) {
        try {
          if (suIn != null) {
            suIn.write("exit\n");
            suIn.flush();
          }
        } catch (IOException ignored) {
        }
        suProcess.destroyForcibly();
      }
      suProcess = null;
      suIn = null;
      suOut = null;
    }
  }

  private static CmdResult execPrivileged(String script) throws IOException {
    if (activeBackend == BACKEND_SHIZUKU && appContext != null && ShizukuBridge.hasPermission(appContext)) {
      return ShizukuBridge.exec(appContext, script);
    }
    try {
      CmdResult r = execPersistentSu(script);
      if (r.ok() || activeBackend == BACKEND_ROOT) return r;
    } catch (IOException rootErr) {
      if (appContext != null && ShizukuBridge.isRunning(appContext) && ShizukuBridge.hasPermission(appContext)) {
        activeBackend = BACKEND_SHIZUKU;
        return ShizukuBridge.exec(appContext, script);
      }
      throw rootErr;
    }
    if (appContext != null && ShizukuBridge.isRunning(appContext) && ShizukuBridge.hasPermission(appContext)) {
      activeBackend = BACKEND_SHIZUKU;
      return ShizukuBridge.exec(appContext, script);
    }
    return execPersistentSu(script);
  }

  /**
   * Keeps ONE persistent interactive `su --mount-master` (falling back to `su`) process alive
   * across commands so Magisk/KernelSU only prompts & toasts once per app session.
   */
  private static CmdResult execPersistentSu(String script) throws IOException {
    synchronized (SHELL_LOCK) {
      if (!isPersistentSuAlive()) {
        startPersistentSu();
      }
      String marker = "__LILAC_END_" + UUID.randomUUID().toString().replace("-", "") + "__";
      try {
        suIn.write(script);
        suIn.write("\nprintf '\\n" + marker + ":%d\\n' $?\n");
        suIn.flush();

        StringBuilder out = new StringBuilder();
        String line;
        int exitCode = -1;
        while ((line = suOut.readLine()) != null) {
          if (line.startsWith(marker + ":")) {
            exitCode = (int) parseLong(line.substring(marker.length() + 1));
            break;
          }
          if (out.length() > 0) out.append('\n');
          out.append(line);
        }
        if (exitCode == -1) {
          closeSession();
          throw new IOException("Root shell terminated unexpectedly");
        }
        return new CmdResult(exitCode, out.toString(), "");
      } catch (IOException e) {
        closeSession();
        throw e;
      }
    }
  }

  private static void startPersistentSu() throws IOException {
    IOException lastErr = null;
    for (String[] cmd : new String[][] {{"su", "--mount-master"}, {"su"}}) {
      try {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        BufferedWriter in =
            new BufferedWriter(new OutputStreamWriter(p.getOutputStream(), StandardCharsets.UTF_8));
        BufferedReader out =
            new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
        String probe = "__LILAC_READY_" + System.nanoTime() + "__";
        in.write("id && echo " + probe + "\n");
        in.flush();
        String line;
        boolean ok = false;
        while ((line = out.readLine()) != null) {
          if (line.contains("uid=0")) ok = true;
          if (line.contains(probe)) break;
        }
        if (ok && p.isAlive()) {
          suProcess = p;
          suIn = in;
          suOut = out;
          activeBackend = BACKEND_ROOT;
          return;
        }
        p.destroyForcibly();
      } catch (IOException e) {
        lastErr = e;
      }
    }
    throw lastErr != null ? lastErr : new IOException("Root (su) unavailable");
  }

  static List<Entry> list(String dirPath, boolean showHidden) throws IOException {
    String q = quote(dirPath);
    String alt =
        dirPath.startsWith("/storage/emulated/0")
            ? quote("/data/media/0" + dirPath.substring("/storage/emulated/0".length()))
            : q;
    String script =
        "D="
            + q
            + "; [ -d \"$D\" ] && ls \"$D\" >/dev/null 2>&1 || D="
            + alt
            + "; cd \"$D\" || exit 2; "
            + "for f in * .*; do "
            + "[ \"$f\" = '.' ] || [ \"$f\" = '..' ] && continue; "
            + "[ -e \"$f\" ] || [ -L \"$f\" ] || continue; "
            + "if [ -d \"$f\" ]; then t=D; else t=F; fi; "
            + "s=$(stat -c '%s\t%Y' \"$f\" 2>/dev/null || toybox stat -c '%s\t%Y' \"$f\" 2>/dev/null || echo '0\t0'); "
            + "printf '%s\t%s\t%s\\n' \"$t\" \"$s\" \"$f\"; "
            + "done";
    CmdResult res = runner.exec(script);
    if (!res.ok()) {
      throw new IOException(
          res.stderr.trim().isEmpty()
              ? "Privileged access failed (code " + res.code + ")"
              : res.stderr.trim());
    }
    List<Entry> out = new ArrayList<>();
    String base = dirPath.endsWith("/") ? dirPath.substring(0, dirPath.length() - 1) : dirPath;
    for (String line : res.stdout.split("\n")) {
      if (line.isEmpty()) continue;
      String[] parts = line.split("\t", 4);
      if (parts.length < 4) continue;
      boolean isDir = "D".equals(parts[0]);
      long size = parseLong(parts[1]);
      long mtime = parseLong(parts[2]) * 1000L;
      String name = parts[3];
      if (name.isEmpty() || (!showHidden && name.startsWith("."))) continue;
      out.add(new Entry(name, base + "/" + name, isDir, size, mtime));
    }
    out.sort(
        Comparator.<Entry>comparingInt(e -> e.dir ? 0 : 1)
            .thenComparing(e -> e.name, String.CASE_INSENSITIVE_ORDER));
    return out;
  }

  static boolean copyOut(String rootSrc, File dst) throws IOException {
    File parent = dst.getParentFile();
    if (parent != null && !parent.exists()) parent.mkdirs();
    String cmd =
        "cp -rf "
            + quote(rootSrc)
            + " "
            + quote(dst.getAbsolutePath())
            + " && chmod -R a+r "
            + quote(dst.getAbsolutePath());
    return runner.exec(cmd).ok();
  }

  static boolean copyIn(File src, String rootDstPath) throws IOException {
    String cmd = "cp -rf " + quote(src.getAbsolutePath()) + " " + quote(rootDstPath);
    return runner.exec(cmd).ok();
  }

  static boolean mkdir(String path) throws IOException {
    return runner.exec("mkdir -p " + quote(path)).ok();
  }

  static boolean rename(String oldPath, String newPath) throws IOException {
    return runner.exec("mv " + quote(oldPath) + " " + quote(newPath)).ok();
  }

  static boolean delete(String path) throws IOException {
    return runner.exec("rm -rf " + quote(path)).ok();
  }

  /**
   * Reversibly disables/re-enables Android's stock DocumentsUI via Root or Shizuku so all
   * ACTION_OPEN_DOCUMENT / CREATE_DOCUMENT / OPEN_DOCUMENT_TREE intents route to Lilac Files.
   */
  static boolean setDocumentsUiOverride(Context c, boolean override) throws IOException {
    init(c);
    StringBuilder sb = new StringBuilder();
    sb.append("ok=0; ");
    for (String pkg : DOCUMENTS_UI_PACKAGES) {
      String verb = override ? "pm disable-user --user 0 " : "pm enable --user 0 ";
      sb.append("if pm path ").append(pkg).append(" >/dev/null 2>&1; then ")
          .append(verb).append(pkg).append(" && ok=1; fi; ");
    }
    sb.append("test $ok -eq 1");
    return runner.exec(sb.toString()).ok();
  }

  static boolean togglePicker(Context c, String pkg, boolean enable) throws IOException {
    for (String stock : DOCUMENTS_UI_PACKAGES) {
      if (stock.equals(pkg) && ensureAny(c))
        return runner.exec("pm " + (enable ? "enable" : "disable-user") + " --user 0 " + stock).ok();
    }
    return false;
  }

  static boolean isDocumentsUiDisabled(Context c) {
    boolean installed = false;
    try {
      for (String pkg : DOCUMENTS_UI_PACKAGES) {
        try {
          android.content.pm.ApplicationInfo ai = c.getPackageManager().getApplicationInfo(
              pkg, android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS);
          installed = true;
          if (ai.enabled) return false;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
        }
      }
      return installed;
    } catch (Exception e) {
      return false;
    }
  }

  private static long parseLong(String s) {
    try {
      return Long.parseLong(s.trim());
    } catch (NumberFormatException e) {
      return 0L;
    }
  }
}
