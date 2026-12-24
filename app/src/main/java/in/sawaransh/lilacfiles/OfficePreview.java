package in.sawaransh.lilacfiles;

import android.util.Xml;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.xmlpull.v1.XmlPullParser;

/** Bounded text view of Office Open XML. No links, macros, styles or formulas are executed. */
final class OfficePreview {
  private static final int MAX_PARTS = 160, MAX_TEXT = 100000;
  private final List<String> strings = new ArrayList<>();
  private final StringBuilder result = new StringBuilder();

  static String read(InputStream input) throws Exception {
    OfficePreview view = new OfficePreview();
    Map<String, byte[]> parts = new HashMap<>();
    int left = 8 * 1024 * 1024;
    try (ZipInputStream zip = new ZipInputStream(input)) {
      ZipEntry entry;
      byte[] buf = new byte[16384];
      int entries = 0, total = 0;
      while ((entry = zip.getNextEntry()) != null) {
        String name = entry.getName();
        if (++entries > 3000 || parts.size() > MAX_PARTS) break;
        boolean relevant =
            name.matches(
                "content[.]xml|word/document[.]xml|ppt/slides/slide[0-9]{1,6}[.]xml|xl/sharedStrings[.]xml|xl/worksheets/sheet[0-9]{1,6}[.]xml");
        ByteArrayOutputStream bytes = relevant ? new ByteArrayOutputStream() : null;
        int n;
        while ((n = zip.read(buf)) != -1) {
          if (Thread.interrupted() || (total += n) > 48 * 1024 * 1024)
            throw new IOException("Document too large for a preview");
          if (relevant) {
            if ((left -= n) < 0) throw new IOException("Document too large for a preview");
            bytes.write(buf, 0, n);
          }
        }
        if (relevant) parts.put(name, bytes.toByteArray());
      }
    }
    byte[] labels = parts.remove("xl/sharedStrings.xml");
    if (labels != null) view.parse(labels, true);
    List<String> names = new ArrayList<>(parts.keySet());
    names.sort(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder()));
    for (String name : names) {
      if (view.result.length() >= MAX_TEXT) break;
      if (!name.startsWith("word/") && !name.equals("content.xml")) {
        String number = name.replaceAll("[^0-9]", "");
        view.result
            .append(name.startsWith("xl/") ? "Sheet " : "Slide ")
            .append(number)
            .append("\n\n");
      }
      view.parse(parts.get(name), false);
      view.result.append("\n");
    }
    if (view.result.length() >= MAX_TEXT || names.size() >= MAX_PARTS)
      view.result.append("\nPreview limited");
    return view.result.toString().trim();
  }

  void parse(byte[] data, boolean shared) throws Exception {
    XmlPullParser parser = Xml.newPullParser();
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
    parser.setInput(new ByteArrayInputStream(data), null);
    StringBuilder cell = new StringBuilder();
    boolean index = false;
    for (int event = parser.next();
        event != XmlPullParser.END_DOCUMENT && result.length() < MAX_TEXT;
        event = parser.next()) {
      String tag = parser.getName();
      if (event == XmlPullParser.START_TAG) {
        if ("c".equals(tag)) index = "s".equals(parser.getAttributeValue(null, "t"));
        if ("t".equals(tag) || "v".equals(tag) || "p".equals(tag) || "h".equals(tag)) {
          String value = "p".equals(tag) || "h".equals(tag) ? "" : parser.nextText();
          if ("p".equals(tag) || "h".equals(tag)) {
            if (result.length() > 0 && result.charAt(result.length() - 1) != '\n') result.append('\n');
          } else {
            if (index && "v".equals(tag)) {
              int i = Integer.parseInt(value);
              value = i >= 0 && i < strings.size() ? strings.get(i) : "";
            }
          if (shared) cell.append(value);
          else result.append(value, 0, Math.min(MAX_TEXT - result.length(), value.length()));
          }
        }
      } else if (event == XmlPullParser.END_TAG) {
        if ("si".equals(tag) && shared) {
          if (strings.size() >= MAX_TEXT) throw new IOException("Too many values");
          strings.add(cell.toString());
          cell.setLength(0);
        }
        if ("c".equals(tag)) result.append("\t");
        if ("p".equals(tag) || "row".equals(tag) || "br".equals(tag)) result.append("\n");
      }
    }
  }
}
