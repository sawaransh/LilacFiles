package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;
import java.io.File;
import java.util.Locale;
import java.util.concurrent.Future;

/** Display-only classification. File actions and MIME routing still use the original file. */
final class FileIcons {
  static int symbol(File file, int fallback) {
    String name = file.getName().toLowerCase(Locale.ROOT);
    switch (name) {
      case "makefile":
      case "dockerfile":
      case "rakefile":
      case "gradlew":
        return ic_code;
      case ".bashrc":
      case ".zshrc":
      case ".profile":
      case ".bash_profile":
      case ".gitignore":
      case ".gitattributes":
      case ".editorconfig":
      case ".npmrc":
        return ic_tune;
    }
    if (name.startsWith(".env.") || name.indexOf('.') < 0) return ic_tune;
    switch (Disk.ext(file)) {
      case "apk":
      case "apks":
      case "apkm":
      case "xapk":
        return ic_android;
      case "svg":
      case "svgz":
      case "ico":
      case "cur":
      case "tif":
      case "tiff":
      case "psd":
      case "cr2":
      case "nef":
      case "arw":
      case "orf":
      case "rw2":
      case "raf":
        return ic_image_fill;
      case "pem":
      case "crt":
      case "cer":
      case "der":
        return ic_enhanced_encryption;
      case "txt":
      case "text":
      case "log":
      case "nfo":
        return ic_article_fill;
      case "htm":
      case "html":
      case "xhtml":
      case "css":
      case "scss":
      case "sass":
      case "less":
      case "md":
      case "mdx":
      case "markdown":
        return ic_web_file;
      case "py":
      case "pyw":
      case "sh":
      case "bash":
      case "zsh":
      case "fish":
      case "ps1":
      case "bat":
      case "cmd":
      case "kt":
      case "kts":
      case "java":
      case "js":
      case "jsx":
      case "mjs":
      case "cjs":
      case "ts":
      case "tsx":
      case "php":
      case "rb":
      case "rs":
      case "go":
      case "swift":
      case "dart":
      case "c":
      case "cpp":
      case "cc":
      case "cxx":
      case "h":
      case "hpp":
      case "cs":
      case "lua":
      case "sql":
      case "pl":
      case "r":
      case "scala":
      case "gradle":
      case "vue":
      case "svelte":
      case "groovy":
      case "asm":
        return ic_code;
      case "pdf":
        return ic_picture_as_pdf_fill;
      case "doc":
      case "dot":
      case "docx":
      case "docm":
      case "dotx":
      case "dotm":
      case "odt":
      case "ott":
      case "rtf":
      case "ppt":
      case "pps":
      case "pot":
      case "pptx":
      case "pptm":
      case "ppsx":
      case "ppsm":
      case "potx":
      case "potm":
      case "xls":
      case "xlt":
      case "xlsx":
      case "xlsm":
      case "xltx":
      case "xltm":
      case "ods":
      case "ots":
      case "odp":
      case "otp":
      case "csv":
      case "tsv":
      case "vcf":
      case "ics":
      case "epub":
        return ic_description_fill;
      case "conf":
      case "cfg":
      case "config":
      case "ini":
      case "json":
      case "jsonc":
      case "yaml":
      case "yml":
      case "toml":
      case "xml":
      case "env":
      case "properties":
      case "prefs":
      case "rc":
      case "plist":
        return ic_tune;
      default:
        return fallback;
    }
  }

  // Resolve resources directly from this archive, even when the app isn't installed.
  static Bitmap archiveIcon(Main m, File file) throws Exception {
    if (Disk.ext(file).matches("apks|apkm|xapk")) {
      File tmp = null;
      try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
        java.util.zip.ZipEntry base = zip.getEntry("base.apk");
        if (base == null) {
          java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zip.entries();
          while (en.hasMoreElements()) {
            java.util.zip.ZipEntry e = en.nextElement();
            if (!e.isDirectory() && e.getName().toLowerCase(Locale.ROOT).endsWith(".apk")) {
              base = e;
              if (e.getName().toLowerCase(Locale.ROOT).contains("base")) break;
            }
          }
        }
        if (base == null || base.getSize() > 120L * 1024 * 1024) return null;
        tmp = File.createTempFile("apk-icon-", ".apk", m.getCacheDir());
        try (java.io.InputStream in = zip.getInputStream(base);
            java.io.OutputStream out = new java.io.FileOutputStream(tmp)) {
          Disk.pump(in, out, 120L * 1024 * 1024);
        }
        return decodeSingleApkIcon(m, tmp.getAbsolutePath());
      } finally {
        if (tmp != null) tmp.delete();
      }
    }
    return decodeSingleApkIcon(m, file.getAbsolutePath());
  }

  private static Bitmap decodeSingleApkIcon(Main m, String path) throws Exception {
    PackageManager pm = m.getPackageManager();
    PackageInfo info = pm.getPackageArchiveInfo(path, 0);
    if (info == null || info.applicationInfo == null) return null;
    ApplicationInfo app = info.applicationInfo;
    if (app.icon == 0) return null;
    app.sourceDir = app.publicSourceDir = path;
    Drawable icon = pm.getResourcesForApplication(app).getDrawable(app.icon, null);
    int size = Math.min(256, m.dp(70));
    Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
    icon.setBounds(0, 0, size, size);
    icon.draw(new Canvas(bitmap));
    return bitmap;
  }

  static Future<?> apk(Main m, ImageView image, File file, long modified, long length) {
    String key = "apk:" + file.getPath() + ":" + modified + ":" + length;
    image.setTag(key);
    Runnable bind =
        () -> {
          if (!key.equals(image.getTag()) || m.isDestroyed()) return;
          Bitmap icon = m.cache.get(key);
          if (icon == null) return;
          image.clearColorFilter();
          image.setBackground(null);
          m.pad(image, 3, 3);
          image.setImageBitmap(icon);
        };
    if (m.cache.get(key) != null) {
      bind.run();
      return null;
    }
    boolean browsing = m.page != 0;
    return m.thumbs.submit(
        () -> {
          try {
            Bitmap bitmap = m.cache.get(key);
            if (bitmap == null && browsing) bitmap = m.previews.get(key);
            boolean fresh = bitmap == null;
            if (fresh) bitmap = archiveIcon(m, file);
            if (bitmap == null || m.isDestroyed()) return;
            m.cache.put(key, bitmap);
            m.ui.post(bind);
            if (fresh && browsing) m.previews.save(m.getCacheDir(), key, bitmap);
          } catch (Exception | OutOfMemoryError ignored) {
            // Keep the neutral Android symbol for corrupt, incomplete or inaccessible packages.
          }
        });
  }
}
