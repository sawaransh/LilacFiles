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

  static final class Section {
    final String title;
    final String text;
    final String csv;

    Section(String title, String text, String csv) {
      this.title = title;
      this.text = text;
      this.csv = csv;
    }
  }

  private final List<Section> sections = new ArrayList<>();
  private int remaining = MAX_TEXT;

  static String read(InputStream input) throws Exception {
    StringBuilder text = new StringBuilder();
    for (Section section : sections(input)) {
      if (!section.title.equals("Document")) text.append(section.title).append("\n\n");
      text.append(section.text).append("\n\n");
    }
    return text.toString().trim();
  }

  static List<Section> sections(InputStream input) throws Exception {
    OfficePreview view = new OfficePreview();
    Map<String, byte[]> parts = new HashMap<>();
    int left = 8 * 1024 * 1024;
    try (ZipInputStream zip = new ZipInputStream(input)) {
      ZipEntry entry;
      byte[] buf = new byte[16384];
      int entries = 0, total = 0;
      while ((entry = zip.getNextEntry()) != null) {
        String name = entry.getName();
        if (++entries > 3000 || parts.size() > MAX_PARTS)
          throw new IOException("Too many document parts");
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
    if (labels != null) view.sharedStrings(labels);
    List<String> names = new ArrayList<>(parts.keySet());
    names.sort(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder()));
    for (String name : names) {
      Disk.checkpoint(0);
      String number = name.replaceAll("[^0-9]", "");
      if (name.startsWith("xl/")) view.sheet(parts.get(name), number);
      else view.document(parts.get(name), name.startsWith("ppt/") ? "Slide " + number : "Document");
    }
    return view.sections;
  }

  private static XmlPullParser xml(byte[] data) throws Exception {
    XmlPullParser parser = Xml.newPullParser();
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
    parser.setInput(new ByteArrayInputStream(data), null);
    return parser;
  }

  private void sharedStrings(byte[] data) throws Exception {
    XmlPullParser parser = xml(data);
    StringBuilder value = new StringBuilder();
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
      if (parser.getEventType() == XmlPullParser.START_TAG && "t".equals(parser.getName()))
        value.append(parser.nextText());
      if (parser.getEventType() == XmlPullParser.END_TAG && "si".equals(parser.getName())) {
        Disk.check(strings.size() < MAX_TEXT, "Too many shared strings");
        strings.add(value.toString());
        value.setLength(0);
      }
    }
  }

  private void consume(int n) throws IOException {
    remaining -= n;
    Disk.check(remaining >= 0, "Document too large. Try Open with.");
  }

  private void document(byte[] data, String title) throws Exception {
    XmlPullParser parser = xml(data);
    StringBuilder text = new StringBuilder();
    int paragraph = 0, pages = 0;
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
      String tag = parser.getName();
      if (parser.getEventType() == XmlPullParser.START_TAG) {
        if ("page".equals(tag) && parser.getNamespace().contains("drawing")) {
          if (pages > 0) sections.add(new Section(title, text.toString().trim(), null));
          Disk.check(++pages <= MAX_PARTS, "Too many slides");
          title = "Slide " + pages;
          text.setLength(0);
        }
        if ("p".equals(tag) || "h".equals(tag)) paragraph++;
        if ("tab".equals(tag) || "s".equals(tag) || "br".equals(tag) || "line-break".equals(tag)) {
          consume(1);
          text.append("tab".equals(tag) ? '\t' : "s".equals(tag) ? ' ' : '\n');
        }
      } else if (parser.getEventType() == XmlPullParser.TEXT && paragraph > 0) {
        String value = parser.getText();
        if (!parser.isWhitespace() || !value.contains("\n")) {
          consume(value.length());
          text.append(value);
        }
      } else if (parser.getEventType() == XmlPullParser.END_TAG) {
        if ("p".equals(tag) || "h".equals(tag)) {
          paragraph--;
          consume(1);
          text.append('\n');
        } else if ("table-cell".equals(tag) || "tc".equals(tag)) {
          if (text.length() > 0 && text.charAt(text.length() - 1) == '\n')
            text.setLength(text.length() - 1);
          consume(1);
          text.append('\t');
        } else if ("table-row".equals(tag) || "tr".equals(tag)) {
          consume(1);
          text.append('\n');
        }
      }
    }
    sections.add(new Section(title, text.toString().trim(), null));
  }

  private void sheet(byte[] data, String number) throws Exception {
    XmlPullParser parser = xml(data);
    StringBuilder text = new StringBuilder(),
        csv = new StringBuilder(),
        value = new StringBuilder();
    String type = null;
    int column = 0, row = 0;
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
      String tag = parser.getName();
      if (parser.getEventType() == XmlPullParser.START_TAG) {
        if ("row".equals(tag)) {
          String reference = parser.getAttributeValue(null, "r");
          int next = reference == null ? row + 1 : Integer.parseInt(reference);
          Disk.check(next > row && next <= MAX_TEXT, "Unsupported row number");
          while (++row < next) {
            consume(1);
            text.append('\n');
            csv.append("\r\n");
          }
          column = 0;
        } else if ("c".equals(tag)) {
          type = parser.getAttributeValue(null, "t");
          value.setLength(0);
          String ref = parser.getAttributeValue(null, "r");
          int target = 0;
          if (ref != null) {
            for (char c : ref.toCharArray()) {
              if (c < 'A' || c > 'Z') break;
              target = target * 26 + c - 'A' + 1;
              Disk.check(target <= 16384, "Unsupported column");
            }
          }
          if (target == 0) target = column + 1;
          Disk.check(target > column, "Invalid column order");
          for (int i = Math.max(1, column); i < target; i++) {
            consume(1);
            text.append('\t');
            csv.append(',');
          }
          column = target;
        } else if ("v".equals(tag) || "t".equals(tag)) {
          String raw = parser.nextText();
          if ("s".equals(type)) raw = strings.get(Integer.parseInt(raw));
          consume(raw.length());
          value.append(raw);
        }
      } else if (parser.getEventType() == XmlPullParser.END_TAG) {
        if ("c".equals(tag)) {
          consume(1);
          String cell = value.toString();
          text.append(cell);
          // Keep untrusted strings literal when the CSV is opened in a spreadsheet.
          String trimmed = cell.trim();
          if (!trimmed.isEmpty()
              && "=+-@".indexOf(trimmed.charAt(0)) >= 0
              && !trimmed.matches("-[0-9]+([.][0-9]+)?([Ee][+-]?[0-9]+)?")) cell = "'" + cell;
          csv.append('"').append(cell.replace("\"", "\"\"")).append('"');
        } else if ("row".equals(tag)) {
          consume(1);
          text.append('\n');
          csv.append("\r\n");
        }
      }
    }
    sections.add(new Section("Sheet " + number, text.toString(), csv.toString()));
  }
}
