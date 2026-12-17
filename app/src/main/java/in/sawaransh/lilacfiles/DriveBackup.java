package in.sawaransh.lilacfiles;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

/** Drive is selected through Android's document picker. No account tokens or permanent grants. */
final class DriveBackup {
  final Main m;
  static final int BACKUP = 74, RESTORE = 75;

  DriveBackup(Main m) {
    this.m = m;
  }

  File folder;

  void choose(boolean saving) {
    Folders.choose(
        m,
        saving ? "Back up a folder" : "Restore to",
        saving ? "Back up this folder" : "Restore here",
        !saving,
        dest -> {
          if (saving && dest.equals(m.root)) {
            m.toast("Select a subfolder to back up");
            return;
          }
          if (saving)
            m.confirm(
                "Back up " + m.title(dest) + "?",
                "The unencrypted ZIP includes hidden files in this folder. Secure and Bin are"
                    + " excluded. Limit 2 GiB and 10,000 entries. Choose Drive in the picker.",
                "Choose destination",
                () -> pick(true, dest));
          else pick(false, dest);
        });
  }

  void pick(boolean saving, File dest) {
    folder = dest;
    Intent intent =
        new Intent(saving ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(saving ? "application/zip" : "*/*");
    if (saving)
      intent.putExtra(
          Intent.EXTRA_TITLE,
          "Lilac-Backup-"
              + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date())
              + ".zip");
    try {
      m.startActivityForResult(intent, saving ? BACKUP : RESTORE);
    } catch (ActivityNotFoundException error) {
      m.toast("No Android file picker available");
    }
  }

  static void backup(File location, File archive) throws IOException {
    List<File> items = new ArrayList<>();
    for (File file : Disk.list(location))
      if (!file.getName().equalsIgnoreCase(Disk.BIN)) items.add(file);
    Disk.check(!items.isEmpty(), "Folder is empty");
    Disk.zip(items, archive);
    try (ZipFile z = new ZipFile(archive)) {
      Disk.check(z.size() <= 10000, "Backup exceeds 10,000 entries");
      long remaining = 2147483648L;
      Enumeration<? extends ZipEntry> entries = z.entries();
      while (entries.hasMoreElements()) {
        ZipEntry e = entries.nextElement();
        String[] path = e.getName().split("/");
        Disk.check(path.length < 100, "Folder is too deep to restore");
        for (String part : path)
          Disk.check(
              !part.equalsIgnoreCase(Disk.BIN) && part.equals(part.trim()) && !part.contains("\\"),
              "Unsupported backup name: " + part);
        remaining -= e.getSize();
        Disk.check(remaining >= 0, "Folder exceeds the 2 GiB restore limit");
      }
    }
  }

  boolean result(int code, int status, Intent data) {
    if (code != BACKUP && code != RESTORE) return false;
    File location = folder;
    folder = null;
    if (status != Activity.RESULT_OK || data == null || data.getData() == null) return true;
    Uri uri = data.getData();
    if (!"content".equals(uri.getScheme())) {
      m.toast("Choose a document provider");
      return true;
    }
    boolean save = code == BACKUP;

    if (!m.all
        || location == null
        || !m.valid(location)
        || !location.isDirectory()
        || save && location.equals(m.root)) {
      m.toast("Choose a folder again");
      return true;
    }
    ContentResolver resolver = m.getContentResolver();
    File[] restored = new File[1];
    m.job(
        () -> {
          File stage =
              Files.createTempDirectory(m.getCacheDir().toPath(), "transfer-")
                  .toFile()
                  .getCanonicalFile();
          File archive = new File(stage, "Folder.zip");
          try {
            if (save) {
              backup(location, archive);
              try (InputStream in = new FileInputStream(archive);
                  OutputStream out = resolver.openOutputStream(uri, "w")) {
                Disk.check(out != null, "Destination unavailable");
                Disk.pump(in, out, Long.MAX_VALUE);
              }
              return "Folder ZIP saved to the selected provider";
            }
            try (InputStream in = resolver.openInputStream(uri)) {
              Disk.check(in != null, "Backup unavailable");
              Disk.write(in, archive, 2200000000L);
            }
            restored[0] = Disk.unique(location, "Restored files");
            Disk.unpack(archive, restored[0]);
            return "Restored into " + restored[0].getName();
          } finally {
            archive.delete();
            stage.delete();
          }
        },
        save
            ? null
            : () -> {
              m.openDir(restored[0]);
            });
    return true;
  }
}
