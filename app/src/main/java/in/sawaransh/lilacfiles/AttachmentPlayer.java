package in.sawaransh.lilacfiles;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.Locale;

/** Resolve opaque attachments without turning an untrusted display name into a local path. */
public final class AttachmentPlayer extends Main {
  int sequence;

  @Override
  void back() {
    finish();
  }

  static boolean audio(String type) {
    return type.startsWith("audio/") || type.matches("application/(x-)?(ogg|flac)");
  }

  static String detect(String type, String name, InputStream stream) throws IOException {
    if (name == null) name = "Attachment";
    type = Documents.type(name, type);
    if (type != null
        && !type.equals("application/octet-stream")
        && !type.equals("*/*")
        && !type.endsWith("/*")) return type;
    File label = new File(name);
    String guessed = Reader.mime(label);
    if (!guessed.equals("application/octet-stream")) return guessed;
    if (Disk.fileKind(label) == 2) return "audio/*";
    if (DocumentActivity.textFile(label)) return "text/plain";
    if (type != null && !type.equals("*/*") && type.endsWith("/*")) return type;
    byte[] buf = new byte[128];
    int count = stream == null ? 0 : stream.read(buf);
    if (count > 0) {
      String magic = new String(buf, 0, count, java.nio.charset.StandardCharsets.ISO_8859_1);
      if (magic.startsWith("fLaC")
          || magic.startsWith("ID3")
          || magic.startsWith("OggS")
          || magic.startsWith("RIFF") && magic.contains("WAVE")
          || count > 1 && buf[0] == -1 && (buf[1] & 224) == 224 && buf[1] != -40) return "audio/*";
      if (magic.startsWith("%PDF-")) return "application/pdf";
      if (magic.startsWith("LILACENC1")) return "application/x-lilac-encrypted";
      if (magic.startsWith("{\\rtf")) return "application/rtf";
      if (LegacyOffice.isOle2(buf, count)) return "application/msword";
      if (magic.startsWith("PK\003\004")) return "application/zip";
      if (magic.startsWith("8BPS")
          || magic.startsWith("II*\0")
          || magic.startsWith("MM\0*")
          || magic.startsWith("FUJIFILM")) return "image/*";
      if (magic.startsWith("ftyp", 4)) {
        if (magic.startsWith("heic", 8)
            || magic.startsWith("mif1", 8)
            || magic.startsWith("avif", 8)) return "image/*";
        return magic.startsWith("M4A", 8) ? "audio/mp4" : "video/mp4";
      }
      if (magic.startsWith("RIFF") && magic.contains("WEBP")
          || magic.startsWith("GIF8")
          || magic.startsWith("PNG", 1)
          || magic.startsWith("BM")
          || count >= 4 && buf[0] == 0 && buf[1] == 0 && (buf[2] == 1 || buf[2] == 2) && buf[3] == 0
          || count > 1 && buf[0] == -1 && buf[1] == -40) return "image/*";
      String trimmed = magic.trim().toLowerCase(Locale.ROOT);
      if (trimmed.startsWith("<svg") || (trimmed.startsWith("<?xml") && trimmed.contains("<svg")))
        return "image/svg+xml";
    }
    return "application/octet-stream";
  }

  @Override
  void receive(Intent intent) {
    int ticket = ++sequence;
    try {
      boolean send = Intent.ACTION_SEND.equals(intent.getAction());
      if (!send && !Intent.ACTION_VIEW.equals(intent.getAction())) {
        finish();
        return;
      }
      String type =
          intent.getType() == null
              ? "application/octet-stream"
              : intent.getType().split(";", 2)[0].toLowerCase(Locale.ROOT);
      Uri uri = send ? intent.getParcelableExtra(Intent.EXTRA_STREAM) : intent.getData();
      if (uri == null
          && send
          && intent.getClipData() != null
          && intent.getClipData().getItemCount() == 1)
        uri = intent.getClipData().getItemAt(0).getUri();
      if (uri == null
          || !"content".equals(uri.getScheme())
          || uri.getAuthority() == null
          || uri.getAuthority().endsWith(getPackageName() + ".read")
          || (intent.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) {
        toast("Open the attachment again from the sending app");
        finish();
        return;
      }
      if (audio(type)) {
        music.receive(intent);
        return;
      }
      final Uri source = uri;
      images.execute(
          () -> {
            String label = source.getLastPathSegment();
            try (Cursor c =
                getContentResolver()
                    .query(source, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
              if (c != null && c.moveToFirst() && !c.isNull(0)) label = c.getString(0);
            } catch (RuntimeException ignored) {
            }
            String name =
                label == null || label.trim().isEmpty()
                    ? "Attachment"
                    : label.replaceAll("[\\p{Cntrl}/\\\\]", "_");
            String resolved = type;
            try {
              resolved = detect(type, name, null);
              if ("application/octet-stream".equals(resolved)) {
                try (InputStream stream = getContentResolver().openInputStream(source)) {
                  resolved = detect(type, name, stream);
                }
              }
            } catch (Exception ignored) {
            }
            String mime = resolved;
            runOnUiThread(
                () -> {
                  if (ticket != sequence || isFinishing() || isDestroyed()) return;
                  if (audio(mime)) {
                    music.receive(intent);
                    return;
                  }
                  try {
                    startActivity(
                        DocumentActivity.screen(this)
                            .setDataAndType(source, mime)
                            .putExtra("name", name.substring(0, Math.min(240, name.length())))
                            .addFlags(
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_ACTIVITY_NEW_DOCUMENT
                                    | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
                  } catch (RuntimeException e) {
                    toast("Couldn’t open attachment");
                  }
                  finish();
                });
          });
    } catch (RuntimeException e) {
      finish();
    }
  }
}
