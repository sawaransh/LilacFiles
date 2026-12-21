package in.sawaransh.lilacfiles;

import java.io.*;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.*;

final class Lyrics {
  static final int LIMIT = 65536;
  static final Pattern TIME = Pattern.compile("\\[(\\d{1,3}):([0-5]\\d)(?:[.:](\\d{1,3}))?\\]");
  static final Pattern OFFSET = Pattern.compile("(?i)\\[offset:\\s*([+-]?\\d{1,7})\\]");
  String raw = "";
  final List<String> lines = new ArrayList<>();
  final List<Integer> times = new ArrayList<>();

  Lyrics(String raw) {
    if (raw == null || raw.length() > LIMIT) return;
    this.raw = raw;
    Matcher correction = OFFSET.matcher(raw);
    int offset = correction.find() ? Integer.parseInt(correction.group(1)) : 0;
    TreeMap<Integer, String> sorted = new TreeMap<>();
    int total = 0;
    for (String row : raw.replace("\ufeff", "").split("\\r?\\n|\\r")) {
      row = row.trim();
      Matcher stamp = TIME.matcher(row);
      String text = stamp.replaceAll("").trim();
      if (text.isEmpty() || text.matches("\\[[A-Za-z]+:.*\\]")) continue;
      if (!stamp.reset().find()) {
        lines.add(text);
        continue;
      }
      do {
        total += text.length();
        if (total > LIMIT * 2 || sorted.size() >= 3000) return;
        int ms = (Integer.parseInt(stamp.group(1)) * 60 + Integer.parseInt(stamp.group(2))) * 1000;
        if (stamp.group(3) != null) ms += Integer.parseInt((stamp.group(3) + "00").substring(0, 3));
        sorted.merge(Math.max(0, ms - offset), text, (a, b) -> a.equals(b) ? a : a + "\n" + b);
      } while (stamp.find());
    }
    if (!sorted.isEmpty()) {
      lines.clear();
      times.addAll(sorted.keySet());
      lines.addAll(sorted.values());
    }
  }

  int index(int ms) {
    int n = Collections.binarySearch(times, ms);
    return n >= 0 ? n : -n - 2;
  }

  static String sidecar(File track) {
    String name = track.getName();
    for (String ext : new String[] {".lrc", ".LRC"}) {
      File f =
          new File(
              track.getParentFile(), name.substring(0, Math.max(0, name.lastIndexOf('.'))) + ext);
      try {
        if (!f.isFile() || f.length() > LIMIT) continue;
        Disk.safe(f);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (InputStream in = new FileInputStream(f)) {
          Disk.pump(in, data, LIMIT);
        }
        byte[] bytes = data.toByteArray();
        String text =
            new String(
                bytes,
                bytes.length > 1 && ((bytes[0] & 255) == 255 || (bytes[0] & 255) == 254)
                    ? StandardCharsets.UTF_16
                    : StandardCharsets.UTF_8);
        if (!new Lyrics(text).lines.isEmpty()) return text;
      } catch (IOException | RuntimeException ignored) {
      }
    }
    return null;
  }
}
