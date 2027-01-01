package in.sawaransh.lilacfiles;

import android.graphics.Color;
import android.text.TextUtils;
import in.sawaransh.lilacfiles.OfficeLayout.Node;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Zero-dependency OOXML visual fidelity helpers for Excel (.xlsx) and PowerPoint (.pptx):
 * - Theme, tint, lumMod/lumOff, shade, alpha, and 64-entry indexed color resolution
 * - Custom number format (<numFmt formatCode="...">) evaluation
 * - Inline SVG vector Chart renderer (<c:chart>: column, bar, stacked, line, area, pie, doughnut, scatter)
 * - Inline SVG vector Shape & Connector renderer (<a:prstGeom>, <a:custGeom>, <p:cxnSp>) and CSS gradients
 */
final class OfficeVisuals {
  // Standard 64-color BIFF8 / OOXML indexed palette
  private static final String[] INDEXED_COLORS = {
    "#000000", "#FFFFFF", "#FF0000", "#00FF00", "#0000FF", "#FFFF00", "#FF00FF", "#00FFFF",
    "#000000", "#FFFFFF", "#FF0000", "#00FF00", "#0000FF", "#FFFF00", "#FF00FF", "#00FFFF",
    "#800000", "#008000", "#000080", "#808000", "#800080", "#008080", "#C0C0C0", "#808080",
    "#9999FF", "#993366", "#FFFFCC", "#CCFFFF", "#660066", "#FF8080", "#0066CC", "#CCCCFF",
    "#000080", "#FF00FF", "#FFFF00", "#00FFFF", "#800080", "#800000", "#008080", "#0000FF",
    "#00CCFF", "#CCFFFF", "#CCFFCC", "#FFFF99", "#99CCFF", "#FF99CC", "#CC99FF", "#FFCC99",
    "#3366FF", "#33CCCC", "#99CC00", "#FFCC00", "#FF9900", "#FF6600", "#666699", "#969696",
    "#003366", "#339966", "#003300", "#333300", "#993300", "#993366", "#333399", "#333333"
  };

  // OOXML theme index mapping: 0=lt1, 1=dk1, 2=lt2, 3=dk2, 4..9=accent1..6, 10=hlink, 11=folHlink
  private static final String[] THEME_KEYS = {
    "lt1", "dk1", "lt2", "dk2",
    "accent1", "accent2", "accent3", "accent4", "accent5", "accent6",
    "hlink", "folHlink"
  };

  private static final String[] DEFAULT_ACCENTS = {
    "#4F81BD", "#C0504D", "#9BBB59", "#8064A2", "#4BACC6", "#F79646"
  };

  // ==================== 1. Theme & Color Resolution ====================

  static void parseTheme(Node themeDoc, Map<String, String> colors, Map<String, String> fonts) {
    colors.clear();
    fonts.clear();
    colors.put("lt1", "#FFFFFF");
    colors.put("dk1", "#000000");
    colors.put("lt2", "#EEECE1");
    colors.put("dk2", "#1F497D");
    for (int i = 0; i < 6; i++) colors.put("accent" + (i + 1), DEFAULT_ACCENTS[i]);
    colors.put("hlink", "#0563C1");
    colors.put("folHlink", "#954F72");

    if (themeDoc != Node.NONE) {
      for (Node n : themeDoc.find("clrScheme").children) {
        Node c = n.at(0);
        String hex = rawHex(c.val(), rawHex(c.attr("lastClr"), ""));
        if (!hex.isEmpty()) colors.put(n.tag, hex);
      }
      Node fontScheme = themeDoc.find("fontScheme");
      if (fontScheme != Node.NONE) {
        String major = fontScheme.child("majorFont").child("latin").attr("typeface");
        String minor = fontScheme.child("minorFont").child("latin").attr("typeface");
        if (!major.isEmpty()) fonts.put("major", major);
        if (!minor.isEmpty()) fonts.put("minor", minor);
      }
    }
    colors.putIfAbsent("tx1", colors.get("dk1"));
    colors.putIfAbsent("bg1", colors.get("lt1"));
    colors.putIfAbsent("tx2", colors.get("dk2"));
    colors.putIfAbsent("bg2", colors.get("lt2"));
  }

  static String resolveFontFamily(String typeface, Map<String, String> themeFonts) {
    if (typeface == null || typeface.isEmpty()) return "";
    if (typeface.startsWith("+mj-")) return themeFonts.getOrDefault("major", "sans-serif");
    if (typeface.startsWith("+mn-")) return themeFonts.getOrDefault("minor", "sans-serif");
    return typeface.replace("'", "").replace("\"", "");
  }

  /** Resolves Excel <color rgb/theme/indexed tint="..."/> node into CSS #RRGGBB. */
  static String resolveExcelColor(
      Node colorNode,
      Map<String, String> themeColors,
      List<String> customIndexed,
      String fallback) {
    if (colorNode == Node.NONE) return fallback;
    String base = "";
    String rgb = colorNode.attr("rgb");
    if (!rgb.isEmpty()) {
      base = rawHex(rgb, "");
    } else if (!colorNode.attr("theme").isEmpty()) {
      int idx = colorNode.num("theme", -1);
      if (idx >= 0 && idx < THEME_KEYS.length) {
        base = themeColors.getOrDefault(THEME_KEYS[idx], "");
      }
    } else if (!colorNode.attr("indexed").isEmpty()) {
      int idx = colorNode.num("indexed", -1);
      if (customIndexed != null && idx >= 0 && idx < customIndexed.size()) {
        base = customIndexed.get(idx);
      } else if (idx >= 0 && idx < INDEXED_COLORS.length) {
        base = INDEXED_COLORS[idx];
      }
    }
    if (base.isEmpty()) return fallback;
    String tintStr = colorNode.attr("tint");
    if (!tintStr.isEmpty()) {
      try {
        double tint = Double.parseDouble(tintStr);
        base = applyExcelTint(base, tint);
      } catch (NumberFormatException ignored) {
      }
    }
    return base;
  }

  /** Resolves DrawingML fill or color parent (<solidFill>, <fontRef>, <fillRef>, etc.) with modifiers. */
  static String resolveDrawingColor(
      Node container, Map<String, String> themeColors, String phClr, String fallback) {
    if (container == Node.NONE) return fallback;
    Node clr = Node.NONE;
    String base = "";
    if (container.child("srgbClr") != Node.NONE) {
      clr = container.child("srgbClr");
      base = rawHex(clr.val(), "");
    } else if (container.child("sysClr") != Node.NONE) {
      clr = container.child("sysClr");
      base = rawHex(clr.attr("lastClr"), rawHex(clr.val(), "#000000"));
    } else if (container.child("schemeClr") != Node.NONE) {
      clr = container.child("schemeClr");
      String key = clr.val();
      if ("phClr".equals(key) && phClr != null && !phClr.isEmpty()) base = phClr;
      else base = themeColors.getOrDefault(key, "");
    } else if (container.child("prstClr") != Node.NONE) {
      clr = container.child("prstClr");
      base = presetColorHex(clr.val());
    } else if (container.tag.matches("srgbClr|schemeClr|sysClr|prstClr")) {
      return resolveDrawingColorWrap(container, themeColors, phClr, fallback);
    }
    if (base.isEmpty()) return fallback;
    return applyDrawingModifiers(base, clr);
  }

  private static String resolveDrawingColorWrap(
      Node clr, Map<String, String> themeColors, String phClr, String fallback) {
    String base = "";
    if (clr.tag.equals("srgbClr")) base = rawHex(clr.val(), "");
    else if (clr.tag.equals("sysClr")) base = rawHex(clr.attr("lastClr"), "#000000");
    else if (clr.tag.equals("schemeClr")) {
      String key = clr.val();
      base = "phClr".equals(key) && phClr != null ? phClr : themeColors.getOrDefault(key, "");
    } else if (clr.tag.equals("prstClr")) base = presetColorHex(clr.val());
    return base.isEmpty() ? fallback : applyDrawingModifiers(base, clr);
  }

  /** Builds a CSS linear-gradient(...) from DrawingML <gradFill>, or empty string if absent. */
  static String resolveGradientCss(
      Node gradFill, Map<String, String> themeColors, String phClr) {
    if (gradFill == Node.NONE) return "";
    Node gsLst = gradFill.child("gsLst");
    if (gsLst == Node.NONE) return "";
    List<Node> stops = gsLst.all("gs");
    if (stops.size() < 2) return "";
    stops.sort(Comparator.comparingInt(n -> n.num("pos", 0)));
    // OOXML <lin ang="5400000"/>: 0 = left-to-right (CSS 90deg), 5400000 (90°) = top-to-bottom (CSS 180deg)
    double ooxmlDeg = gradFill.child("lin").num("ang", 5400000) / 60000.0;
    int cssDeg = ((int) Math.round(ooxmlDeg + 90)) % 360;
    StringBuilder sb = new StringBuilder("linear-gradient(").append(cssDeg).append("deg");
    for (Node gs : stops) {
      String c = resolveDrawingColor(gs, themeColors, phClr, "#ffffff");
      double pct = Math.max(0.0, Math.min(100.0, gs.num("pos", 0) / 1000.0));
      sb.append(',').append(c).append(' ').append(String.format(Locale.US, "%.1f%%", pct));
    }
    sb.append(')');
    return sb.toString();
  }

  private static String applyExcelTint(String hex, double tint) {
    int rgb = parseHexRgb(hex);
    float[] hsl = new float[3];
    rgbToHsl((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, hsl);
    if (tint < 0) hsl[2] = (float) (hsl[2] * (1.0 + tint));
    else hsl[2] = (float) (hsl[2] * (1.0 - tint) + tint);
    hsl[2] = Math.max(0f, Math.min(1f, hsl[2]));
    return hslToHex(hsl);
  }

  private static String applyDrawingModifiers(String baseHex, Node clr) {
    if (clr == Node.NONE || clr.children.isEmpty()) return baseHex;
    int rgb = parseHexRgb(baseHex);
    int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
    float[] hsl = new float[3];
    rgbToHsl(r, g, b, hsl);

    int lumMod = clr.child("lumMod").num("val", -1);
    int lumOff = clr.child("lumOff").num("val", -1);
    int satMod = clr.child("satMod").num("val", -1);
    if (lumMod >= 0) hsl[2] *= (lumMod / 100000f);
    if (lumOff >= 0) hsl[2] += (lumOff / 100000f);
    if (satMod >= 0) hsl[1] = Math.min(1f, hsl[1] * (satMod / 100000f));
    if (lumMod >= 0 || lumOff >= 0 || satMod >= 0) {
      hsl[2] = Math.max(0f, Math.min(1f, hsl[2]));
      int modRgb = hslToRgbInt(hsl);
      r = (modRgb >> 16) & 255;
      g = (modRgb >> 8) & 255;
      b = modRgb & 255;
    }

    int tint = clr.child("tint").num("val", -1);
    if (tint >= 0) {
      float t = Math.max(0f, Math.min(1f, tint / 100000f));
      r = Math.round(r * t + 255 * (1f - t));
      g = Math.round(g * t + 255 * (1f - t));
      b = Math.round(b * t + 255 * (1f - t));
    }
    int shade = clr.child("shade").num("val", -1);
    if (shade >= 0) {
      float s = Math.max(0f, Math.min(1f, shade / 100000f));
      r = Math.round(r * s);
      g = Math.round(g * s);
      b = Math.round(b * s);
    }
    r = Math.max(0, Math.min(255, r));
    g = Math.max(0, Math.min(255, g));
    b = Math.max(0, Math.min(255, b));

    int alpha = clr.child("alpha").num("val", 100000);
    if (alpha >= 0 && alpha < 99500) {
      return String.format(Locale.US, "rgba(%d,%d,%d,%.3f)", r, g, b, alpha / 100000.0);
    }
    return String.format(Locale.ROOT, "#%02X%02X%02X", r, g, b);
  }

  private static String presetColorHex(String name) {
    if (name == null || name.isEmpty()) return "";
    switch (name.toLowerCase(Locale.ROOT)) {
      case "black":
        return "#000000";
      case "white":
        return "#FFFFFF";
      case "red":
        return "#FF0000";
      case "green":
        return "#008000";
      case "blue":
        return "#0000FF";
      case "yellow":
        return "#FFFF00";
      case "orange":
        return "#FFA500";
      case "purple":
        return "#800080";
      case "gray":
      case "grey":
        return "#808080";
      case "ltgray":
      case "lightgray":
        return "#D3D3D3";
      case "dkgray":
      case "darkgray":
        return "#A9A9A9";
      case "navy":
        return "#000080";
      case "teal":
        return "#008080";
      default:
        try {
          int c = Color.parseColor(name);
          return String.format(Locale.ROOT, "#%06X", c & 0xFFFFFF);
        } catch (Exception e) {
          return "";
        }
    }
  }

  static String rawHex(String value, String fallback) {
    return value != null && value.matches("(?i)([0-9a-f]{2})?[0-9a-f]{6}")
        ? "#" + value.substring(value.length() - 6)
        : fallback;
  }

  private static int parseHexRgb(String hex) {
    if (hex == null || !hex.startsWith("#") || hex.length() < 7) return 0;
    try {
      return Integer.parseInt(hex.substring(1, 7), 16);
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private static void rgbToHsl(int r, int g, int b, float[] hsl) {
    float rf = r / 255f, gf = g / 255f, bf = b / 255f;
    float max = Math.max(rf, Math.max(gf, bf)), min = Math.min(rf, Math.min(gf, bf));
    float l = (max + min) / 2f, h = 0f, s = 0f;
    if (max != min) {
      float d = max - min;
      s = l > 0.5f ? d / (2f - max - min) : d / (max + min);
      if (max == rf) h = (gf - bf) / d + (gf < bf ? 6f : 0f);
      else if (max == gf) h = (bf - rf) / d + 2f;
      else h = (rf - gf) / d + 4f;
      h /= 6f;
    }
    hsl[0] = h;
    hsl[1] = s;
    hsl[2] = l;
  }

  private static int hslToRgbInt(float[] hsl) {
    float h = hsl[0], s = hsl[1], l = hsl[2];
    float r, g, b;
    if (s == 0f) {
      r = g = b = l;
    } else {
      float q = l < 0.5f ? l * (1f + s) : l + s - l * s;
      float p = 2f * l - q;
      r = hue2rgb(p, q, h + 1f / 3f);
      g = hue2rgb(p, q, h);
      b = hue2rgb(p, q, h - 1f / 3f);
    }
    return (Math.round(r * 255) << 16) | (Math.round(g * 255) << 8) | Math.round(b * 255);
  }

  private static String hslToHex(float[] hsl) {
    return String.format(Locale.ROOT, "#%06X", hslToRgbInt(hsl) & 0xFFFFFF);
  }

  private static float hue2rgb(float p, float q, float t) {
    if (t < 0f) t += 1f;
    if (t > 1f) t -= 1f;
    if (t < 1f / 6f) return p + (q - p) * 6f * t;
    if (t < 1f / 2f) return q;
    if (t < 2f / 3f) return p + (q - p) * (2f / 3f - t) * 6f;
    return p;
  }

  // ==================== 2. Excel Border & Number Format Helpers ====================

  static String excelBorderCss(
      Node borderSide, Map<String, String> themeColors, List<String> customIndexed) {
    if (borderSide == Node.NONE) return "";
    String st = borderSide.attr("style");
    if (st.isEmpty() || "none".equals(st)) return "";
    String col = resolveExcelColor(borderSide.child("color"), themeColors, customIndexed, "#8e8c99");
    switch (st) {
      case "medium":
      case "mediumDashed":
        return "2px " + (st.contains("Dashed") ? "dashed " : "solid ") + col;
      case "thick":
        return "3px solid " + col;
      case "double":
        return "3px double " + col;
      case "dashed":
      case " slantDashDot":
        return "1px dashed " + col;
      case "dotted":
      case "hair":
        return "1px dotted " + col;
      default:
        return "1px solid " + col;
    }
  }

  static String formatExcelNumber(String rawVal, int numFmtId, String fmtCode) {
    if (rawVal == null || rawVal.isEmpty()) return "";
    double v;
    try {
      v = Double.parseDouble(rawVal);
    } catch (NumberFormatException e) {
      return rawVal;
    }

    // Standard built-in formats
    if (fmtCode == null || fmtCode.isEmpty()) {
      switch (numFmtId) {
        case 0:
          return cleanGeneralDouble(v);
        case 1:
          return String.format(Locale.US, "%.0f", v);
        case 2:
          return String.format(Locale.US, "%.2f", v);
        case 3:
          return String.format(Locale.US, "%,.0f", v);
        case 4:
          return String.format(Locale.US, "%,.2f", v);
        case 5:
        case 7:
          return (v < 0 ? "-$" : "$") + String.format(Locale.US, "%,.0f", Math.abs(v));
        case 6:
        case 8:
          return (v < 0 ? "-$" : "$") + String.format(Locale.US, "%,.2f", Math.abs(v));
        case 9:
          return String.format(Locale.US, "%.0f%%", v * 100);
        case 10:
          return String.format(Locale.US, "%.2f%%", v * 100);
        case 11:
          return String.format(Locale.US, "%.2E", v);
        case 14:
        case 15:
        case 16:
        case 17:
        case 22:
          return excelSerialDate(v, numFmtId == 15 ? "d-MMM-yy" : numFmtId == 16 ? "d-MMM" : numFmtId == 17 ? "MMM-yy" : "yyyy-MM-dd");
        case 18:
        case 19:
        case 20:
        case 21:
          return excelSerialTime(v);
        case 37:
        case 38:
          return v < 0
              ? "(" + String.format(Locale.US, "%,.0f", Math.abs(v)) + ")"
              : String.format(Locale.US, "%,.0f", v);
        case 39:
        case 40:
          return v < 0
              ? "(" + String.format(Locale.US, "%,.2f", Math.abs(v)) + ")"
              : String.format(Locale.US, "%,.2f", v);
        default:
          return cleanGeneralDouble(v);
      }
    }

    // Custom formatCode parser (first section for positive/zero, second section if negative)
    String[] sections = fmtCode.split(";");
    String active = (v < 0 && sections.length >= 2) ? sections[1] : sections[0];
    // Strip color tags like [Red], locale tags like [$-409], and layout padding _x / *x
    String cleaned =
        active
            .replaceAll("\\[[^\\]]*\\]", "")
            .replaceAll("_.|\\*.", "")
            .replace("\\", "");
    String lower = cleaned.toLowerCase(Locale.ROOT);
    if ((lower.contains("yy") || lower.contains("dd") || lower.contains("mmm"))
        && !lower.contains("#")
        && !lower.contains("0.0")) {
      String pattern =
          lower.contains("mmm") ? "d MMM yyyy" : "yyyy-MM-dd";
      return excelSerialDate(v, pattern);
    }
    if ((lower.contains("h:mm") || lower.contains("hh:mm")) && !lower.contains("#")) {
      return excelSerialTime(v);
    }

    boolean pct = cleaned.contains("%");
    double scaled = pct ? v * 100.0 : (v < 0 && sections.length >= 2 ? Math.abs(v) : v);
    String currency = "";
    for (String sym : new String[] {"$", "€", "£", "₹", "¥"}) {
      if (cleaned.contains(sym)) {
        currency = sym;
        break;
      }
    }
    boolean parens = cleaned.contains("(") && cleaned.contains(")") && v < 0;
    boolean grouping = cleaned.contains(",");
    int decimals = 0;
    int dot = cleaned.indexOf('.');
    if (dot >= 0) {
      for (int i = dot + 1; i < cleaned.length(); i++) {
        char c = cleaned.charAt(i);
        if (c == '0' || c == '#') decimals++;
        else break;
      }
    }
    // Trailing comma scaling (e.g. "#,##0," scales by 1,000)
    String trimmedNum = cleaned.replaceAll("[^0#.,]", "");
    while (trimmedNum.endsWith(",")) {
      scaled /= 1000.0;
      trimmedNum = trimmedNum.substring(0, trimmedNum.length() - 1);
    }

    StringBuilder pat = new StringBuilder(grouping ? "#,##0" : "0");
    if (decimals > 0) {
      pat.append('.');
      for (int i = 0; i < Math.min(8, decimals); i++) pat.append('0');
    }
    DecimalFormat df = new DecimalFormat(pat.toString(), DecimalFormatSymbols.getInstance(Locale.US));
    String numStr = df.format(parens ? Math.abs(scaled) : scaled);
    String res = currency + numStr + (pct ? "%" : "");
    return parens ? "(" + res + ")" : res;
  }

  private static String cleanGeneralDouble(double v) {
    if (Double.isNaN(v) || Double.isInfinite(v)) return String.valueOf(v);
    if (v == Math.rint(v) && Math.abs(v) < 1e15) return Long.toString((long) v);
    String s = String.format(Locale.US, "%.6f", v);
    int dot = s.indexOf('.');
    if (dot > 0) {
      int end = s.length();
      while (end > dot + 1 && s.charAt(end - 1) == '0') end--;
      if (end == dot + 1) end = dot;
      s = s.substring(0, end);
    }
    return s;
  }

  private static String excelSerialDate(double v, String pattern) {
    try {
      LocalDate d = LocalDate.of(1899, 12, 30).plusDays((long) v);
      return d.format(DateTimeFormatter.ofPattern(pattern, Locale.US));
    } catch (Exception e) {
      return cleanGeneralDouble(v);
    }
  }

  private static String excelSerialTime(double v) {
    double frac = v - Math.floor(v);
    int totalSec = (int) Math.round(frac * 86400.0) % 86400;
    int hh = totalSec / 3600;
    int mm = (totalSec % 3600) / 60;
    int ss = totalSec % 60;
    return ss > 0
        ? String.format(Locale.US, "%02d:%02d:%02d", hh, mm, ss)
        : String.format(Locale.US, "%02d:%02d", hh, mm);
  }

  // ==================== 3. Inline SVG OOXML Chart Renderer ====================

  private static final class ChartSeries {
    String name = "";
    String color = "";
    final List<String> cats = new ArrayList<>();
    final List<Double> vals = new ArrayList<>();
    final List<Double> xVals = new ArrayList<>();
  }

  static String renderChartSvg(
      Node chartSpace, Map<String, String> themeColors, int boxW, int boxH) {
    if (chartSpace == Node.NONE) return "";
    Node chart = chartSpace.child("chart");
    if (chart == Node.NONE) chart = chartSpace;
    Node plotArea = chart.child("plotArea");
    if (plotArea == Node.NONE) return "";

    String title = extractChartTitle(chart.child("title"));
    String chartKind = "col";
    boolean horizontalBar = false;
    boolean stacked = false;
    List<ChartSeries> allSeries = new ArrayList<>();

    for (Node child : plotArea.children) {
      String t = child.tag;
      if (t.matches("barChart|bar3DChart|lineChart|line3DChart|areaChart|area3DChart|pieChart|pie3DChart|doughnutChart|scatterChart|radarChart")) {
        if (t.startsWith("bar")) {
          horizontalBar = "bar".equals(child.child("barDir").val());
          String grp = child.child("grouping").val();
          stacked = grp.contains("stacked") || grp.contains("Stacked");
          chartKind = horizontalBar ? "bar" : "col";
        } else if (t.startsWith("line") || t.startsWith("radar")) {
          chartKind = "line";
        } else if (t.startsWith("area")) {
          chartKind = "area";
        } else if (t.startsWith("pie") || t.startsWith("doughnut")) {
          chartKind = t.startsWith("doughnut") ? "doughnut" : "pie";
        } else if (t.startsWith("scatter")) {
          chartKind = "scatter";
        }
        for (Node ser : child.all("ser")) {
          ChartSeries cs = parseSeries(ser, allSeries.size(), themeColors);
          if (!cs.vals.isEmpty()) allSeries.add(cs);
        }
      }
    }

    int vw = Math.max(260, boxW);
    int vh = Math.max(170, boxH);
    StringBuilder svg = new StringBuilder();
    svg.append("<svg viewBox='0 0 ")
        .append(vw)
        .append(' ')
        .append(vh)
        .append("' style='width:100%;height:100%;display:block;background:#ffffff;border:1px solid #e2e0ea;border-radius:8px;box-sizing:border-box;font-family:system-ui,sans-serif'>");

    if (allSeries.isEmpty()) {
      svg.append("<text x='")
          .append(vw / 2)
          .append("' y='")
          .append(vh / 2)
          .append("' text-anchor='middle' fill='#6e6a7c' font-size='13'>")
          .append(esc(title.isEmpty() ? "Chart" : title))
          .append("</text></svg>");
      return svg.toString();
    }

    int topPad = 14;
    if (!title.isEmpty()) {
      svg.append("<text x='")
          .append(vw / 2)
          .append("' y='22' text-anchor='middle' fill='#1f1c29' font-size='14' font-weight='600'>")
          .append(esc(clip(title, 54)))
          .append("</text>");
      topPad = 34;
    }

    boolean showLegend =
        allSeries.size() > 1
            || chartKind.equals("pie")
            || chartKind.equals("doughnut")
            || !allSeries.get(0).name.isEmpty();
    int botPad = showLegend ? 46 : 26;

    if (chartKind.equals("pie") || chartKind.equals("doughnut")) {
      renderPieSvg(svg, allSeries.get(0), themeColors, vw, vh, topPad, chartKind.equals("doughnut"));
      svg.append("</svg>");
      return svg.toString();
    }

    int leftPad = horizontalBar ? 74 : 48;
    int rightPad = 16;
    float plotX = leftPad, plotY = topPad;
    float plotW = Math.max(60, vw - leftPad - rightPad);
    float plotH = Math.max(50, vh - topPad - botPad);

    List<String> cats = allSeries.get(0).cats;
    int pointCount = 0;
    double minVal = 0, maxVal = 0;
    for (ChartSeries s : allSeries) {
      pointCount = Math.max(pointCount, s.vals.size());
      for (double v : s.vals) {
        minVal = Math.min(minVal, v);
        maxVal = Math.max(maxVal, v);
      }
    }
    if (stacked) {
      maxVal = 0;
      for (int i = 0; i < pointCount; i++) {
        double sum = 0;
        for (ChartSeries s : allSeries) if (i < s.vals.size() && s.vals.get(i) > 0) sum += s.vals.get(i);
        maxVal = Math.max(maxVal, sum);
      }
    }
    if (maxVal <= minVal) maxVal = minVal + 10;
    double niceMax = niceCeiling(maxVal);
    double niceMin = minVal < 0 ? -niceCeiling(-minVal) : 0;
    double span = Math.max(1e-6, niceMax - niceMin);

    // Gridlines & Value Axis labels
    int ticks = 4;
    for (int t = 0; t <= ticks; t++) {
      double val = niceMin + (span * t) / ticks;
      if (horizontalBar) {
        float gx = (float) (plotX + ((val - niceMin) / span) * plotW);
        svg.append("<line x1='").append(gx).append("' y1='").append(plotY)
            .append("' x2='").append(gx).append("' y2='").append(plotY + plotH)
            .append("' stroke='#eceaf2' stroke-width='1'/>");
        svg.append("<text x='").append(gx).append("' y='").append(plotY + plotH + 13)
            .append("' text-anchor='middle' fill='#6e6a7c' font-size='10'>")
            .append(esc(shortNum(val))).append("</text>");
      } else {
        float gy = (float) (plotY + plotH - ((val - niceMin) / span) * plotH);
        svg.append("<line x1='").append(plotX).append("' y1='").append(gy)
            .append("' x2='").append(plotX + plotW).append("' y2='").append(gy)
            .append("' stroke='#eceaf2' stroke-width='1'/>");
        svg.append("<text x='").append(plotX - 6).append("' y='").append(gy + 3.5f)
            .append("' text-anchor='end' fill='#6e6a7c' font-size='10'>")
            .append(esc(shortNum(val))).append("</text>");
      }
    }

    float zeroY = (float) (plotY + plotH - ((0 - niceMin) / span) * plotH);
    float zeroX = (float) (plotX + ((0 - niceMin) / span) * plotW);

    // Category labels
    int labelStep = Math.max(1, pointCount / 8);
    for (int i = 0; i < pointCount; i += labelStep) {
      String cat = i < cats.size() ? clip(cats.get(i), 12) : String.valueOf(i + 1);
      if (horizontalBar) {
        float cy = plotY + (i + 0.5f) * (plotH / Math.max(1, pointCount));
        svg.append("<text x='").append(plotX - 6).append("' y='").append(cy + 3.5f)
            .append("' text-anchor='end' fill='#524e60' font-size='10'>")
            .append(esc(cat)).append("</text>");
      } else {
        float cx = plotX + (i + 0.5f) * (plotW / Math.max(1, pointCount));
        svg.append("<text x='").append(cx).append("' y='").append(plotY + plotH + 14)
            .append("' text-anchor='middle' fill='#524e60' font-size='10'>")
            .append(esc(cat)).append("</text>");
      }
    }

    // Plot series
    if (chartKind.equals("col") || chartKind.equals("bar")) {
      float groupSlot = (horizontalBar ? plotH : plotW) / Math.max(1, pointCount);
      float groupFill = groupSlot * 0.68f;
      float barThick = stacked ? groupFill : (groupFill / allSeries.size());
      double[] stackAcc = new double[pointCount];

      for (int sIdx = 0; sIdx < allSeries.size(); sIdx++) {
        ChartSeries s = allSeries.get(sIdx);
        for (int i = 0; i < s.vals.size(); i++) {
          double v = s.vals.get(i);
          double baseV = stacked && v >= 0 ? stackAcc[i] : 0;
          double topV = baseV + v;
          if (stacked && v >= 0) stackAcc[i] = topV;

          if (horizontalBar) {
            float y = plotY + i * groupSlot + (groupSlot - groupFill) / 2f + (stacked ? 0 : sIdx * barThick);
            float x0 = (float) (plotX + ((Math.min(baseV, topV) - niceMin) / span) * plotW);
            float x1 = (float) (plotX + ((Math.max(baseV, topV) - niceMin) / span) * plotW);
            svg.append("<rect x='").append(x0).append("' y='").append(y)
                .append("' width='").append(Math.max(1.5f, x1 - x0))
                .append("' height='").append(Math.max(2f, barThick - 1f))
                .append("' rx='2' fill='").append(s.color).append("'/>");
          } else {
            float x = plotX + i * groupSlot + (groupSlot - groupFill) / 2f + (stacked ? 0 : sIdx * barThick);
            float y1 = (float) (plotY + plotH - ((Math.min(baseV, topV) - niceMin) / span) * plotH);
            float y0 = (float) (plotY + plotH - ((Math.max(baseV, topV) - niceMin) / span) * plotH);
            svg.append("<rect x='").append(x).append("' y='").append(y0)
                .append("' width='").append(Math.max(2f, barThick - 1f))
                .append("' height='").append(Math.max(1.5f, y1 - y0))
                .append("' rx='2' fill='").append(s.color).append("'/>");
          }
        }
      }
    } else {
      // Line / Area / Scatter
      double minX = 0, maxX = Math.max(1, pointCount - 1);
      if (chartKind.equals("scatter")) {
        minX = Double.MAX_VALUE;
        maxX = -Double.MAX_VALUE;
        for (ChartSeries s : allSeries) {
          for (double xv : s.xVals) {
            minX = Math.min(minX, xv);
            maxX = Math.max(maxX, xv);
          }
        }
        if (maxX <= minX) {
          minX = 0;
          maxX = Math.max(1, pointCount);
        }
      }
      for (ChartSeries s : allSeries) {
        if (s.vals.isEmpty()) continue;
        StringBuilder pts = new StringBuilder();
        float firstX = 0, lastX = 0;
        for (int i = 0; i < s.vals.size(); i++) {
          float px;
          if (chartKind.equals("scatter") && i < s.xVals.size()) {
            px = (float) (plotX + ((s.xVals.get(i) - minX) / Math.max(1e-6, maxX - minX)) * plotW);
          } else {
            px = plotX + (s.vals.size() == 1 ? plotW / 2f : (i * plotW / (s.vals.size() - 1f)));
          }
          float py = (float) (plotY + plotH - ((s.vals.get(i) - niceMin) / span) * plotH);
          if (i == 0) firstX = px;
          lastX = px;
          if (pts.length() > 0) pts.append(' ');
          pts.append(String.format(Locale.US, "%.1f,%.1f", px, py));
        }
        if (chartKind.equals("area")) {
          svg.append("<polygon points='")
              .append(String.format(Locale.US, "%.1f,%.1f ", firstX, zeroY))
              .append(pts)
              .append(String.format(Locale.US, " %.1f,%.1f", lastX, zeroY))
              .append("' fill='").append(s.color).append("' fill-opacity='0.24'/>");
        }
        if (!chartKind.equals("scatter")) {
          svg.append("<polyline fill='none' stroke='").append(s.color)
              .append("' stroke-width='2.4' stroke-linecap='round' stroke-linejoin='round' points='")
              .append(pts).append("'/>");
        }
        if (s.vals.size() <= 24 || chartKind.equals("scatter")) {
          for (int i = 0; i < s.vals.size(); i++) {
            float px =
                chartKind.equals("scatter") && i < s.xVals.size()
                    ? (float) (plotX + ((s.xVals.get(i) - minX) / Math.max(1e-6, maxX - minX)) * plotW)
                    : (plotX + (s.vals.size() == 1 ? plotW / 2f : (i * plotW / (s.vals.size() - 1f))));
            float py = (float) (plotY + plotH - ((s.vals.get(i) - niceMin) / span) * plotH);
            svg.append("<circle cx='").append(px).append("' cy='").append(py)
                .append("' r='3.2' fill='").append(s.color).append("' stroke='#fff' stroke-width='1'/>");
          }
        }
      }
    }

    // Legend row at bottom
    if (showLegend) {
      float lx = 16f, ly = vh - 10f;
      for (int i = 0; i < Math.min(6, allSeries.size()); i++) {
        ChartSeries s = allSeries.get(i);
        String nm = s.name.isEmpty() ? "Series " + (i + 1) : clip(s.name, 16);
        svg.append("<rect x='").append(lx).append("' y='").append(ly - 8)
            .append("' width='9' height='9' rx='2' fill='").append(s.color).append("'/>");
        svg.append("<text x='").append(lx + 13).append("' y='").append(ly)
            .append("' fill='#3f3b4d' font-size='10.5'>").append(esc(nm)).append("</text>");
        lx += 24 + nm.length() * 6.2f;
        if (lx > vw - 60) break;
      }
    }
    svg.append("</svg>");
    return svg.toString();
  }

  private static void renderPieSvg(
      StringBuilder svg,
      ChartSeries s,
      Map<String, String> themeColors,
      int vw,
      int vh,
      int topPad,
      boolean doughnut) {
    double total = 0;
    for (double v : s.vals) if (v > 0) total += v;
    if (total <= 0) return;

    float availH = vh - topPad - 16;
    float cx = vw * 0.36f;
    float cy = topPad + availH / 2f;
    float r = Math.max(28f, Math.min(vw * 0.28f, availH * 0.43f));
    double angle = -Math.PI / 2.0;

    for (int i = 0; i < s.vals.size(); i++) {
      double v = s.vals.get(i);
      if (v <= 0) continue;
      double sweep = (v / total) * Math.PI * 2.0;
      String sliceColor =
          themeColors.getOrDefault(
              "accent" + ((i % 6) + 1), DEFAULT_ACCENTS[i % DEFAULT_ACCENTS.length]);
      if (sweep >= Math.PI * 1.999) {
        svg.append("<circle cx='").append(cx).append("' cy='").append(cy)
            .append("' r='").append(r).append("' fill='").append(sliceColor).append("'/>");
      } else {
        float x1 = (float) (cx + r * Math.cos(angle));
        float y1 = (float) (cy + r * Math.sin(angle));
        float x2 = (float) (cx + r * Math.cos(angle + sweep));
        float y2 = (float) (cy + r * Math.sin(angle + sweep));
        int large = sweep > Math.PI ? 1 : 0;
        svg.append("<path d='M ").append(cx).append(' ').append(cy)
            .append(" L ").append(x1).append(' ').append(y1)
            .append(" A ").append(r).append(' ').append(r).append(" 0 ").append(large).append(" 1 ")
            .append(x2).append(' ').append(y2).append(" Z' fill='").append(sliceColor)
            .append("' stroke='#ffffff' stroke-width='1.5'/>");
      }
      angle += sweep;
    }
    if (doughnut) {
      svg.append("<circle cx='").append(cx).append("' cy='").append(cy)
          .append("' r='").append(r * 0.52f).append("' fill='#ffffff'/>");
    }

    // Right-hand slice legend with percentages
    float lx = vw * 0.68f;
    float ly = topPad + 18f;
    for (int i = 0; i < Math.min(8, s.vals.size()) && ly < vh - 10; i++) {
      double v = s.vals.get(i);
      if (v <= 0) continue;
      String sliceColor =
          themeColors.getOrDefault(
              "accent" + ((i % 6) + 1), DEFAULT_ACCENTS[i % DEFAULT_ACCENTS.length]);
      String cat = i < s.cats.size() ? clip(s.cats.get(i), 14) : ("Item " + (i + 1));
      String pct = String.format(Locale.US, " %.0f%%", (v / total) * 100.0);
      svg.append("<rect x='").append(lx).append("' y='").append(ly - 8)
          .append("' width='9' height='9' rx='2' fill='").append(sliceColor).append("'/>");
      svg.append("<text x='").append(lx + 13).append("' y='").append(ly)
          .append("' fill='#3f3b4d' font-size='10.5'>").append(esc(cat + pct)).append("</text>");
      ly += 17f;
    }
  }

  private static ChartSeries parseSeries(
      Node ser, int idx, Map<String, String> themeColors) {
    ChartSeries cs = new ChartSeries();
    Node tx = ser.child("tx");
    cs.name = tx.find("v").text.trim();
    if (cs.name.isEmpty()) cs.name = tx.flatText().trim();

    String fallbackAccent =
        themeColors.getOrDefault("accent" + ((idx % 6) + 1), DEFAULT_ACCENTS[idx % 6]);
    cs.color = resolveDrawingColor(ser.child("spPr").child("solidFill"), themeColors, null, fallbackAccent);

    Node cat = ser.child("cat");
    if (cat == Node.NONE) cat = ser.child("xVal");
    readCachedStrings(cat, cs.cats);
    if (ser.child("xVal") != Node.NONE) readCachedDoubles(ser.child("xVal"), cs.xVals);

    Node val = ser.child("val");
    if (val == Node.NONE) val = ser.child("yVal");
    readCachedDoubles(val, cs.vals);
    return cs;
  }

  private static void readCachedStrings(Node parent, List<String> out) {
    if (parent == Node.NONE) return;
    Node cache = parent.find("strCache");
    if (cache == Node.NONE) cache = parent.find("numCache");
    if (cache == Node.NONE) cache = parent.find("multiLvlStrCache");
    if (cache == Node.NONE) return;
    Map<Integer, String> indexed = new TreeMap<>();
    for (Node pt : cache.all("pt")) {
      indexed.put(pt.num("idx", indexed.size()), pt.child("v").text);
    }
    if (indexed.isEmpty()) {
      for (Node lvl : cache.all("lvl")) {
        for (Node pt : lvl.all("pt")) {
          indexed.putIfAbsent(pt.num("idx", indexed.size()), pt.child("v").text);
        }
      }
    }
    int max = indexed.isEmpty() ? -1 : Collections.max(indexed.keySet());
    for (int i = 0; i <= Math.min(200, max); i++) out.add(indexed.getOrDefault(i, ""));
  }

  private static void readCachedDoubles(Node parent, List<Double> out) {
    if (parent == Node.NONE) return;
    Node cache = parent.find("numCache");
    if (cache == Node.NONE) return;
    Map<Integer, Double> indexed = new TreeMap<>();
    for (Node pt : cache.all("pt")) {
      try {
        indexed.put(pt.num("idx", indexed.size()), Double.parseDouble(pt.child("v").text.trim()));
      } catch (NumberFormatException ignored) {
      }
    }
    int max = indexed.isEmpty() ? -1 : Collections.max(indexed.keySet());
    for (int i = 0; i <= Math.min(200, max); i++) out.add(indexed.getOrDefault(i, 0.0));
  }

  private static String extractChartTitle(Node titleNode) {
    if (titleNode == Node.NONE) return "";
    StringBuilder sb = new StringBuilder();
    for (Node p : titleNode.find("rich").all("p")) {
      if (sb.length() > 0) sb.append(' ');
      sb.append(p.content());
    }
    if (sb.length() == 0) sb.append(titleNode.find("v").text);
    return sb.toString().trim();
  }

  private static double niceCeiling(double v) {
    if (v <= 0) return 10;
    double exp = Math.pow(10, Math.floor(Math.log10(v)));
    double f = v / exp;
    double nice = f <= 1 ? 1 : f <= 2 ? 2 : f <= 2.5 ? 2.5 : f <= 5 ? 5 : 10;
    return nice * exp;
  }

  private static String shortNum(double v) {
    double a = Math.abs(v);
    if (a >= 1_000_000_000) return String.format(Locale.US, "%.1fB", v / 1e9).replace(".0B", "B");
    if (a >= 1_000_000) return String.format(Locale.US, "%.1fM", v / 1e6).replace(".0M", "M");
    if (a >= 10_000) return String.format(Locale.US, "%.1fk", v / 1e3).replace(".0k", "k");
    if (v == Math.rint(v)) return Long.toString((long) v);
    return String.format(Locale.US, "%.1f", v);
  }

  // ==================== 4. Vector Shape & Connector SVG Renderer ====================

  static String renderShapeBackdropSvg(
      Node sp,
      Node props,
      double wPx,
      double hPx,
      String fillColor,
      String strokeColor,
      double strokeWidthPx,
      boolean flipH,
      boolean flipV) {
    boolean isConnector = sp.tag.equals("cxnSp");
    String prst = props.child("prstGeom").attr("prst");
    Node custGeom = props.child("custGeom");

    if (isConnector || prst.equals("line") || prst.startsWith("straightConnector") || prst.startsWith("bentConnector") || prst.startsWith("curvedConnector")) {
      String stroke = strokeColor.isEmpty() ? (fillColor.equals("transparent") ? "#555555" : fillColor) : strokeColor;
      double sw = Math.max(1.5, strokeWidthPx);
      double x1 = flipH ? wPx : 0, x2 = flipH ? 0 : wPx;
      double y1 = flipV ? hPx : 0, y2 = flipV ? 0 : hPx;
      double vw = Math.max(4, wPx), vh = Math.max(4, hPx);
      if (wPx < 2) x1 = x2 = vw / 2;
      if (hPx < 2) y1 = y2 = vh / 2;
      boolean arrowEnd = !props.child("ln").child("tailEnd").attr("type").matches("|none");
      String markerId = "arw" + Math.abs((int) (wPx * 31 + hPx * 17));
      StringBuilder svg = new StringBuilder();
      svg.append("<svg viewBox='0 0 ").append(vw).append(' ').append(vh)
          .append("' style='position:absolute;left:0;top:0;width:100%;height:100%;overflow:visible;pointer-events:none'>");
      if (arrowEnd) {
        svg.append("<defs><marker id='").append(markerId)
            .append("' viewBox='0 0 10 10' refX='8' refY='5' markerWidth='6' markerHeight='6' orient='auto-start-reverse'><path d='M 0 1 L 10 5 L 0 9 z' fill='")
            .append(stroke).append("'/></marker></defs>");
      }
      svg.append("<line x1='").append(x1).append("' y1='").append(y1)
          .append("' x2='").append(x2).append("' y2='").append(y2)
          .append("' stroke='").append(stroke).append("' stroke-width='").append(sw).append("'");
      if (arrowEnd) svg.append(" marker-end='url(#").append(markerId).append(")'");
      svg.append("/></svg>");
      return svg.toString();
    }

    if (custGeom != Node.NONE) {
      Node pathLst = custGeom.child("pathLst");
      StringBuilder paths = new StringBuilder();
      for (Node path : pathLst.all("path")) {
        double pw = Math.max(1, path.num("w", (int) Math.max(1, wPx * 9525)));
        double ph = Math.max(1, path.num("h", (int) Math.max(1, hPx * 9525)));
        StringBuilder d = new StringBuilder();
        for (Node cmd : path.children) {
          if (cmd.tag.equals("moveTo")) {
            Node pt = cmd.child("pt");
            d.append("M ").append(pt.num("x", 0) * 1000.0 / pw).append(' ').append(pt.num("y", 0) * 1000.0 / ph).append(' ');
          } else if (cmd.tag.equals("lnTo")) {
            Node pt = cmd.child("pt");
            d.append("L ").append(pt.num("x", 0) * 1000.0 / pw).append(' ').append(pt.num("y", 0) * 1000.0 / ph).append(' ');
          } else if (cmd.tag.equals("cubicBezTo") && cmd.children.size() >= 3) {
            d.append("C ");
            for (int i = 0; i < 3; i++) {
              Node pt = cmd.at(i);
              d.append(pt.num("x", 0) * 1000.0 / pw).append(' ').append(pt.num("y", 0) * 1000.0 / ph).append(' ');
            }
          } else if (cmd.tag.equals("quadBezTo") && cmd.children.size() >= 2) {
            d.append("Q ");
            for (int i = 0; i < 2; i++) {
              Node pt = cmd.at(i);
              d.append(pt.num("x", 0) * 1000.0 / pw).append(' ').append(pt.num("y", 0) * 1000.0 / ph).append(' ');
            }
          } else if (cmd.tag.equals("close")) {
            d.append("Z ");
          }
        }
        if (d.length() > 0) {
          String fillAttr = "none".equals(path.attr("fill")) ? "none" : (fillColor.equals("transparent") ? "none" : fillColor);
          String strokeAttr = "false".equals(path.attr("stroke")) || strokeColor.isEmpty() ? "none" : strokeColor;
          paths.append("<path d='").append(d).append("' fill='").append(fillAttr)
              .append("' stroke='").append(strokeAttr)
              .append("' stroke-width='").append(Math.max(1, strokeWidthPx * 1000.0 / Math.max(20, Math.min(wPx, hPx))))
              .append("' vector-effect='non-scaling-stroke'/>");
        }
      }
      if (paths.length() > 0) {
        return "<svg viewBox='0 0 1000 1000' preserveAspectRatio='none' style='position:absolute;left:0;top:0;width:100%;height:100%;pointer-events:none'>"
            + paths
            + "</svg>";
      }
    }

    String poly = presetPolygonPoints(prst);
    if (poly != null) {
      String fillAttr = fillColor.equals("transparent") ? "none" : fillColor;
      String strokeAttr = strokeColor.isEmpty() ? "none" : strokeColor;
      return "<svg viewBox='0 0 100 100' preserveAspectRatio='none' style='position:absolute;left:0;top:0;width:100%;height:100%;pointer-events:none'>"
          + "<polygon points='"
          + poly
          + "' fill='"
          + fillAttr
          + "' stroke='"
          + strokeAttr
          + "' stroke-width='"
          + Math.max(1.2, strokeWidthPx)
          + "' vector-effect='non-scaling-stroke'/></svg>";
    }
    return null;
  }

  private static String presetPolygonPoints(String prst) {
    if (prst == null || prst.isEmpty()) return null;
    switch (prst) {
      case "triangle":
      case "flowChartExtract":
        return "50,0 100,100 0,100";
      case "rtTriangle":
        return "0,0 100,100 0,100";
      case "diamond":
      case "flowChartDecision":
        return "50,0 100,50 50,100 0,50";
      case "parallelogram":
      case "flowChartInputOutput":
        return "20,0 100,0 80,100 0,100";
      case "trapezoid":
        return "18,0 82,0 100,100 0,100";
      case "pentagon":
        return "50,0 100,38 82,100 18,100 0,38";
      case "hexagon":
      case "flowChartPreparation":
        return "22,0 78,0 100,50 78,100 22,100 0,50";
      case "octagon":
        return "29,0 71,0 100,29 100,71 71,100 29,100 0,71 0,29";
      case "chevron":
        return "0,0 75,0 100,50 75,100 0,100 25,50";
      case "homePlate":
        return "0,0 78,0 100,50 78,100 0,100";
      case "rightArrow":
        return "0,26 68,26 68,0 100,50 68,100 68,74 0,74";
      case "leftArrow":
        return "100,26 32,26 32,0 0,50 32,100 32,74 100,74";
      case "upArrow":
        return "26,100 26,32 0,32 50,0 100,32 74,32 74,100";
      case "downArrow":
        return "26,0 26,68 0,68 50,100 100,68 74,68 74,0";
      case "star5":
        return "50,0 61,35 98,35 68,57 79,91 50,70 21,91 32,57 2,35 39,35";
      case "plus":
      case "mathPlus":
        return "35,0 65,0 65,35 100,35 100,65 65,65 65,100 35,100 35,65 0,65 0,35 35,35";
      default:
        return null;
    }
  }

  private static String clip(String s, int max) {
    if (s == null) return "";
    return s.length() <= max ? s : s.substring(0, max - 1) + "…";
  }

  private static String esc(String s) {
    if (s == null || s.isEmpty()) return "";
    try {
      String e = TextUtils.htmlEncode(s);
      if (e != null) return e;
    } catch (Throwable ignored) {
    }
    return s.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;");
  }
}
