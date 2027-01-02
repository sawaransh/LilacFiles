package in.sawaransh.lilacfiles;

import static android.media.MediaMetadataRetriever.*;
import static java.nio.charset.StandardCharsets.*;

import android.graphics.BitmapFactory;
import android.media.*;
import android.util.Xml;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.xmlpull.v1.XmlPullParser;

/** Best-effort, read-only metadata. Run on a worker and keep independent readers isolated. */
final class FileMetadata {
  final Map<String,String> tags = new LinkedHashMap<>();
  final Map<String,String> camera = new LinkedHashMap<>();
  final Map<String,String> technical = new LinkedHashMap<>();
  String header;

  private static void put(Map<String,String> fields, String key, String value) {
    if (value == null || fields.size() >= 40) return;
    value = value.replace('\0', ' ').trim();
    if (value.isEmpty() || value.equalsIgnoreCase("und") || value.equals("<unknown>")) return;
    fields.putIfAbsent(key, value.length() > 4096 ? value.substring(0,4096) + "…" : value);
  }

  void tag(String key, String value) {
    switch (key.toLowerCase(Locale.ROOT).replace("_", "").replace(" ", "")) {
      case "title": case "tit2": put(tags,"Title",value); break;
      case "author": case "creator": put(tags,"Author",value); break;
      case "artist": case "tpe1": put(tags,"Artist",value); break;
      case "albumartist": case "tpe2": put(tags,"Album artist",value); break;
      case "album": case "talb": put(tags,"Album",value); break;
      case "composer": case "tcom": put(tags,"Composer",value); break;
      case "writer": case "text": put(tags,"Writer",value); break;
      case "genre": case "tcon": put(tags,"Genre",value); break;
      case "language": case "tlan": put(tags,"Language",value); break;
      case "tracknumber": case "trck": put(tags,"Track",value); break;
      case "discnumber": case "tpos": put(tags,"Disc",value); break;
      case "year": case "tyer": put(tags,"Year",value); break;
      case "date": case "tdrc": put(tags,"Date",value); break;
      case "originaldate": case "originalyear": case "tdor": case "tory":
        put(tags,"Original date",value); break;
      case "createdate": case "creationtime": case "created": case "creation-date": put(tags,"Created",value); break;
      case "modifydate": case "modified": put(tags,"Last edited",value); break;
      case "description": case "tit3": put(tags,"Description",value); break;
      case "comment": case "comm": put(tags,"Comment",value); break;
      case "copyright": case "tcop": case "rights": put(tags,"Copyright",value); break;
      case "publisher": case "tpub": put(tags,"Publisher",value); break;
      case "subject": put(tags,"Subject",value); break;
      case "keywords": case "keyword": put(tags,"Keywords",value); break;
      case "lastmodifiedby": put(tags,"Last editor",value); break;
      case "creatortool": case "software": case "application": case "generator": put(tags,"Software",value); break;
      case "encodedby": case "tenc": case "encoder": put(tags,"Encoded by",value); break;
      case "pages": put(technical,"Pages",value); break;
      case "slides": put(technical,"Slides",value); break;
      case "words": put(technical,"Words",value); break;
    }
  }

  interface ReaderTask { void run() throws Exception; }

  private void attempt(ReaderTask task) {
    if (Thread.currentThread().isInterrupted()) return;
    try {
      task.run();
    } catch (Exception ignored) {
      // Damaged or unsupported metadata must not hide the rest of the file information.
    }
  }

  static FileMetadata read(File f) {
    return read(f, true, true, true, true);
  }

  static FileMetadata read(File f, boolean dimensions, boolean tracks, boolean tags, boolean header) {
    FileMetadata data = new FileMetadata();
    int kind = Disk.fileKind(f);
    if (kind == 0) {
      if (dimensions) data.attempt(() -> data.image(f));
      if (tags) data.attempt(() -> data.exif(f));
      if (tags && Disk.ext(f).equals("png")) data.attempt(() -> data.png(f));
    } else if (kind == 1 || kind == 2) {
      data.attempt(() -> data.media(f));
      if (tracks) data.attempt(() -> data.tracks(f));
      if (!tags) return data;
      data.attempt(() -> {
        try (FileInputStream in = new FileInputStream(f)) {
          AudioTags.parse(in, data);
        }
      });
      data.attempt(() -> data.mp4(f));
    } else if (tags && kind >= 3 && kind <= 5) {
      if (Disk.ext(f).equals("pdf")) data.attempt(() -> data.pdf(f));
      else data.attempt(() -> data.container(f));
    }
    if (header) data.attempt(() -> {
      FileTypeDetector.Result type = FileTypeDetector.detect(f);
      if (!type.extension.isEmpty())
        data.header = type.label + (type.extensionMatches ? "" : " · expected ." + type.extension);
    });
    return data;
  }

  private void image(File f) {
    BitmapFactory.Options opts = new BitmapFactory.Options();
    opts.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(f.getPath(), opts);
    if (opts.outWidth > 0 && opts.outHeight > 0)
      technical.put("Dimensions", opts.outWidth + " × " + opts.outHeight + " px");
    if (opts.outColorSpace != null) put(technical,"Color space",opts.outColorSpace.getName());
  }

  private void exif(File f) throws IOException {
    ExifInterface e = new ExifInterface(f.getPath());
    byte[] packet = e.getAttributeBytes(ExifInterface.TAG_XMP);
    if (packet != null && packet.length <= 262144)
      attempt(() -> xml(packet,packet.length));
    tag("Original date", e.getAttribute("DateTimeOriginal"));
    tag("Artist", e.getAttribute("Artist"));
    tag("Description", e.getAttribute("ImageDescription"));
    tag("Comment", e.getAttribute("UserComment"));
    tag("Copyright", e.getAttribute("Copyright"));
    tag("Software", e.getAttribute("Software"));
    String[][] keys = {{"Make","Manufacturer"},{"Model","Model"},{"LensModel","Lens"},
        {"DateTimeDigitized","Digitized"},{"PhotographicSensitivity","ISO"},{"ISOSpeedRatings","ISO"},
        {"WhiteBalance","White balance"},{"Flash","Flash"},{"Orientation","Orientation"}};
    for (String[] key : keys) {
      String v = e.getAttribute(key[0]);
      if (v == null) continue;
      if (key[0].equals("Flash")) v = (e.getAttributeInt("Flash",0) & 1) == 1 ? "Fired" : "Off";
      if (key[0].equals("WhiteBalance")) v = v.equals("0") ? "Auto" : "Manual";
      if (key[0].equals("Orientation")) {
        String[] names = {"","Normal","Mirrored","180°","Flipped","Transposed","90°","Transverse","270°"};
        int i = e.getAttributeInt("Orientation",0);
        if (i < 1 || i >= names.length) continue;
        v = names[i];
      }
      put(camera,key[1],v);
    }
    double aperture = e.getAttributeDouble("FNumber",0);
    double seconds = e.getAttributeDouble("ExposureTime",0);
    double lens = e.getAttributeDouble("FocalLength",0);
    if (aperture > 0) camera.put("Aperture","ƒ/" + aperture);
    if (seconds > 0) camera.put("Exposure", (seconds < .5 ? "1/" + Math.round(1/seconds) : seconds) + " s");
    if (lens > 0) camera.put("Focal length",lens + " mm");
    float[] gps = new float[2];
    if (e.getLatLong(gps)) camera.put("Coordinates",String.format(Locale.ROOT,"%.6f, %.6f",gps[0],gps[1]));
  }

  private void media(File f) throws IOException {
    try (MediaMetadataRetriever r = new MediaMetadataRetriever()) {
      r.setDataSource(f.getPath());
      int[] fields = {METADATA_KEY_TITLE, METADATA_KEY_ARTIST, METADATA_KEY_AUTHOR, METADATA_KEY_ALBUM,
          METADATA_KEY_ALBUMARTIST, METADATA_KEY_COMPOSER, METADATA_KEY_WRITER, METADATA_KEY_GENRE,
          METADATA_KEY_DATE, METADATA_KEY_YEAR, METADATA_KEY_CD_TRACK_NUMBER, METADATA_KEY_DISC_NUMBER};
      String[] labels = {"Title","Artist","Author","Album","Album artist","Composer","Writer",
          "Genre","Date","Year","Track","Disc"};
      for (int i = 0; i < fields.length; i++) put(tags,labels[i],r.extractMetadata(fields[i]));
      String w = r.extractMetadata(METADATA_KEY_VIDEO_WIDTH), h = r.extractMetadata(METADATA_KEY_VIDEO_HEIGHT);
      if (w != null && h != null) technical.put("Dimensions",w + " × " + h + " px");
      put(technical,"Coordinates",r.extractMetadata(METADATA_KEY_LOCATION));
      String duration = r.extractMetadata(METADATA_KEY_DURATION);
      if (duration != null) {
        long s = Long.parseLong(duration) / 1000;
        technical.put("Duration",String.format(Locale.ROOT,"%d:%02d:%02d",s/3600,s/60%60,s%60));
      }
      String rate = r.extractMetadata(METADATA_KEY_BITRATE);
      if (rate != null) technical.put("Bit rate",Long.parseLong(rate)/1000 + " kb/s");
    }
  }

  private void tracks(File f) throws IOException {
    MediaExtractor extractor = new MediaExtractor();
    try {
      extractor.setDataSource(f.getPath());
      for (int i = 0; i < Math.min(16,extractor.getTrackCount()); i++) {
        MediaFormat track = extractor.getTrackFormat(i);
        String mime = track.getString(MediaFormat.KEY_MIME);
        if (mime == null || (!mime.startsWith("video/") && !mime.startsWith("audio/"))) continue;
        put(technical,mime.startsWith("audio/") ? "Audio" : "Video",mime);
        tag("Language",track.getString(MediaFormat.KEY_LANGUAGE));
        String[] keys = {"frame-rate","sample-rate","channel-count","rotation-degrees"};
        String[] names = {"Frame rate","Sample rate","Channels","Rotation"};
        String[] units = {" fps"," Hz","","°"};
        for (int j = 0; j < keys.length; j++)
          if (track.containsKey(keys[j])) put(technical,names[j],track.getNumber(keys[j]) + units[j]);
      }
    } finally {
      extractor.release();
    }
  }

  private void png(File f) throws IOException {
    try (RandomAccessFile in = new RandomAccessFile(f,"r")) {
      if (in.readLong() != 0x89504e470d0a1a0aL) return;
      for (int i = 0; i < 512; i++) {
        int size = in.readInt(), type = in.readInt();
        long end = in.getFilePointer() + size + 4;
        if (size < 0 || end > in.length() || type == 0x49454e44) break;
        if (size <= 65536 && (type == 0x74455874 || type == 0x69545874)) {
          byte[] bytes = new byte[size];
          in.readFully(bytes);
          boolean international = type == 0x69545874;
          String text = new String(bytes,international ? UTF_8 : ISO_8859_1);
          int sep = text.indexOf(0), start = sep + 1;
          if (international && start + 2 < size && bytes[start] == 0) {
            start = text.indexOf(0,start+2) + 1;
            if (start > 0) start = text.indexOf(0,start) + 1;
          } else if (international) start = 0;
          if (sep > 0 && start > 0) tag(text.substring(0,sep),text.substring(start));
        }
        in.seek(end);
      }
    }
  }

  private void mp4(File f) throws IOException {
    try (RandomAccessFile in = new RandomAccessFile(f,"r")) {
      if (in.length() < 12) return;
      in.seek(4);
      if (in.readInt() != 0x66747970) return;
      in.seek(0);
      boxes(in,in.length(),0,"");
    }
  }

  private int budget = 1024;
  private void boxes(RandomAccessFile in, long end, int depth, String parent) throws IOException {
    if (depth > 6) return;
    while (--budget > 0 && end - in.getFilePointer() >= 8) {
      long pos = in.getFilePointer(), size = Integer.toUnsignedLong(in.readInt());
      String type = new String(new byte[]{in.readByte(),in.readByte(),in.readByte(),in.readByte()},ISO_8859_1);
      if (size == 1) size = in.readLong();
      if (size < in.getFilePointer()-pos || size > end-pos) break;
      long next = pos + size;
      if (type.equals("data") && next-in.getFilePointer() > 8 && next-in.getFilePointer() <= 65544) {
        int encoding = in.readInt();
        in.skipBytes(4);
        if (encoding == 1 || encoding == 2) {
          byte[] bytes = new byte[(int)(next-in.getFilePointer())];
          in.readFully(bytes);
          String value = new String(bytes,encoding == 1 ? UTF_8 : UTF_16BE);
          switch (parent) {
            case "©cmt": tag("Comment",value); break;
            case "desc": case "ldes": tag("Description",value); break;
            case "©day": tag("Original date",value); break;
            case "©too": tag("Encoder",value); break;
            case "cprt": case "©cpy": tag("Copyright",value); break;
            case "©nam": tag("Title",value); break;
            case "©ART": tag("Artist",value); break;
            case "©gen": tag("Genre",value); break;
          }
        }
      } else if (parent.equals("ilst") || type.equals("moov") || type.equals("udta")
          || type.equals("meta") || type.equals("ilst")) {
        if (type.equals("meta")) in.skipBytes(4);
        boxes(in,next,depth+1,type);
      }
      in.seek(next);
    }
  }

  private void container(File f) throws Exception {
    try (FileInputStream input = new FileInputStream(f)) {
      if (input.read() != 'P' || input.read() != 'K') return;
    }
    try (ZipFile zip = new ZipFile(f)) {
      technical.put("Entries",String.valueOf(zip.size()));
      tag("Comment",zip.getComment());
      for (String path : new String[]{"docProps/core.xml","docProps/app.xml","meta.xml"}) {
        ZipEntry entry = zip.getEntry(path);
        if (entry == null || entry.getSize() > 262144) continue;
        try (InputStream in = zip.getInputStream(entry)) {
          byte[] bytes = new byte[262145];
          int n = 0, count;
          while (n < bytes.length && (count = in.read(bytes,n,bytes.length-n)) > 0) n += count;
          if (n == bytes.length) continue;
          xml(bytes,n);
        }
      }
    }
  }

  private void xml(byte[] bytes, int n) throws Exception {
    XmlPullParser parser = Xml.newPullParser();
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);
    parser.setInput(new ByteArrayInputStream(bytes,0,n), null);
    String[] keys = new String[64];
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < 4096; i++) {
      int event = parser.nextToken(), depth = parser.getDepth();
      if (event == XmlPullParser.END_DOCUMENT || event == XmlPullParser.DOCDECL || depth >= keys.length) break;
      if (event == XmlPullParser.START_TAG) {
        text.setLength(0);
        String key = parser.getName();
        keys[depth] = depth > 0 && (key.equals("Alt") || key.equals("Seq") || key.equals("Bag")
            || key.equals("li")) ? keys[depth-1] : key;
        for (int j = 0; j < parser.getAttributeCount(); j++)
          tag(parser.getAttributeName(j),parser.getAttributeValue(j));
      } else if (event == XmlPullParser.END_TAG) {
        if (keys[depth] != null) tag(keys[depth],text.toString());
        text.setLength(0);
      } else if (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT
          || event == XmlPullParser.ENTITY_REF) {
        if (text.length() < 4096 && parser.getText() != null) text.append(parser.getText());
      }
    }
  }

  // Only read plain XMP and an explicitly referenced Info dictionary, never page contents.
  private void pdf(File f) throws Exception {
    try (RandomAccessFile in = new RandomAccessFile(f,"r")) {
      if (in.readInt() != 0x25504446) return;
      byte[] chunk = new byte[(int)Math.min(262144,in.length())];
      in.seek(0);
      in.readFully(chunk);
      String start = new String(chunk,ISO_8859_1);
      in.seek(in.length()-chunk.length);
      in.readFully(chunk);
      String tail = new String(chunk,ISO_8859_1);
      for (String part : new String[]{tail,start}) {
        int from = part.indexOf("<x:xmpmeta"), to = part.indexOf("</x:xmpmeta>",from);
        if (from >= 0 && to > from) {
          byte[] packet = part.substring(from,to+12).getBytes(ISO_8859_1);
          attempt(() -> xml(packet,packet.length));
          break;
        }
      }
      if (tail.contains("/Encrypt")) return;
      java.util.regex.Matcher ref = java.util.regex.Pattern.compile(
          "/Info\\s+(\\d{1,10})\\s+(\\d{1,6})\\s+R").matcher(tail);
      String object = null;
      while (ref.find()) object = ref.group(1) + " " + ref.group(2) + " obj";
      if (object == null) return;
      for (String part : new String[]{tail,start}) {
        int pos = part.lastIndexOf(object);
        if (pos < 0 || (pos > 0 && !Character.isWhitespace(part.charAt(pos-1)))) continue;
        int end = part.indexOf("endobj",pos);
        if (end < 0 || end-pos > 65536) continue;
        java.util.regex.Matcher fields = java.util.regex.Pattern.compile(
            "/(Title|Author|Subject|Keywords|Creator|Producer)\\s*\\(([^()]{1,4096})\\)")
            .matcher(part.substring(pos,end));
        while (fields.find()) {
          String key = fields.group(1), value = fields.group(2);
          if (value.startsWith("\u00fe\u00ff")) value = new String(value.getBytes(ISO_8859_1),UTF_16);
          if (key.equals("Creator") || key.equals("Producer")) put(tags,key,value);
          else tag(key,value);
        }
        break;
      }
    }
  }
}
