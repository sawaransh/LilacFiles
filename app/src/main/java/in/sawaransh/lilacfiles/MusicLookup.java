package in.sawaransh.lilacfiles;

import android.graphics.Bitmap;
import android.net.Uri;
import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

final class MusicLookup {
  static final String PREF = "musicLookup";
  String text;
  Bitmap cover;
  static long lastRequest;

  static byte[] get(String url, int limit) throws IOException {
    for (int i = 0; i < 6; i++) {
      if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
      URL target = new URL(url);
      String host = target.getHost();
      if (!target.getProtocol().equals("https")
          || !(host.equals("lrclib.net")
              || host.equals("musicbrainz.org")
              || host.equals("coverartarchive.org")
              || host.equals("archive.org")
              || host.endsWith(".archive.org"))) throw new IOException();
      HttpURLConnection http = (HttpURLConnection) target.openConnection();
      try {
        http.setConnectTimeout(5500);
        http.setReadTimeout(7500);
        http.setRequestProperty(
            "User-Agent", "LilacFiles/1.17.2 ( https://github.com/sawaransh/LilacFiles )");
        http.setInstanceFollowRedirects(false);
        int code = http.getResponseCode();
        if (code >= 300 && code < 400) {
          url = new URL(target, http.getHeaderField("Location")).toString();
          continue;
        }
        if (code != 200 || http.getContentLengthLong() > limit) throw new IOException();
        try (InputStream in = http.getInputStream();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
          Disk.pump(in, bytes, limit);
          return bytes.toByteArray();
        }
      } finally {
        http.disconnect();
      }
    }
    throw new IOException();
  }

  static String json(String url) throws IOException {
    return new String(get(url, 1024 * 1024), StandardCharsets.UTF_8);
  }

  static String match(JSONArray hits, Song song, int seconds) throws JSONException {
    String best = null;
    int rank = -1;
    for (int i = 0; i < hits.length(); i++) {
      JSONObject h = hits.getJSONObject(i);
      if (!song.title.equalsIgnoreCase(h.optString("trackName"))
          || !song.artist.equalsIgnoreCase(h.optString("artistName"))) continue;
      double delta = Math.abs(seconds - h.optDouble("duration", 0));
      if (seconds > 0 && delta > 4) continue;
      String synced = h.optString("syncedLyrics", "");
      String plain = h.optString("plainLyrics", "");
      boolean timed = !synced.isEmpty() && !synced.equals("null");
      String value = timed ? synced : plain;
      if (value.equals("null") || value.isEmpty() || value.length() > Lyrics.LIMIT) continue;
      int score =
          (timed ? 8 : 0)
              + (song.album.equalsIgnoreCase(h.optString("albumName")) ? 4 : 0)
              + (delta < 2 ? 1 : 0);
      if (score > rank) {
        rank = score;
        best = value;
      }
    }
    return best;
  }

  void lyrics(Song song, int seconds) {
    try {
      String url =
          "https://lrclib.net/api/search?track_name="
              + Uri.encode(song.title)
              + "&artist_name="
              + Uri.encode(song.artist);
      text = match(new JSONArray(json(url)), song, seconds);
    } catch (Exception ignored) {
    }
  }

  static String quoted(String s) {
    return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  void artwork(Song song) {
    try {
      synchronized (MusicLookup.class) {
        long delay = 1100 - (SystemClock.elapsedRealtime() - lastRequest);
        if (delay > 0) Thread.sleep(delay);
        lastRequest = SystemClock.elapsedRealtime();
      }
      String query = "releasegroup:" + quoted(song.album) + " AND artist:" + quoted(song.artist);
      JSONArray albums =
          new JSONObject(
                  json(
                      "https://musicbrainz.org/ws/2/release-group/?fmt=json&limit=5&query="
                          + Uri.encode(query)))
              .getJSONArray("release-groups");
      for (int i = 0; i < albums.length(); i++) {
        JSONObject album = albums.getJSONObject(i);
        if (!song.album.equalsIgnoreCase(album.optString("title"))) continue;
        String id = java.util.UUID.fromString(album.getString("id")).toString();
        cover =
            AudioTags.decode(
                get(
                    "https://coverartarchive.org/release-group/" + id + "/front-500",
                    4 * 1024 * 1024));
        return;
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Exception ignored) {
    }
  }
}
