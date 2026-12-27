package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.LocaleManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import android.os.LocaleList;
import java.text.DateFormat;
import java.text.NumberFormat;
import java.util.*;

/**
 * Zero-dependency localization helper supporting system default + per-app language override,
 * Android 13+ LocaleManager sync, and locale-aware date/time/number formatting.
 */
final class Locales {
  static final String PREF = "appLocale";
  static final String[] TAGS = {"", "en", "hi", "es", "fr", "de", "pt-BR"};
  static final String[] NATIVE_NAMES = {
    "", "English", "हिन्दी", "Español", "Français", "Deutsch", "Português (Brasil)"
  };

  static String normalizeTag(String tag) {
    if (tag == null || tag.isEmpty()) return "";
    String clean = tag.trim().replace('_', '-');
    for (int i = 1; i < TAGS.length; i++) {
      if (TAGS[i].equalsIgnoreCase(clean)) return TAGS[i];
    }
    return clean;
  }

  static String savedTag(Context c) {
    SharedPreferences prefs = c.getSharedPreferences("lilac", 0);
    return normalizeTag(prefs.getString(PREF, ""));
  }

  static Locale current(Context c) {
    String tag = savedTag(c);
    if (!tag.isEmpty()) return Locale.forLanguageTag(tag);
    LocaleList list = c.getResources().getConfiguration().getLocales();
    return list.isEmpty() ? Locale.getDefault() : list.get(0);
  }

  static Context apply(Context base) {
    String tag = savedTag(base);
    if (tag.isEmpty()) return base;
    Locale locale = Locale.forLanguageTag(tag);
    Locale.setDefault(locale);
    Configuration config = new Configuration(base.getResources().getConfiguration());
    config.setLocale(locale);
    config.setLayoutDirection(locale);
    return base.createConfigurationContext(config);
  }

  static String label(Context c, String tag) {
    if (tag == null || tag.isEmpty()) return c.getString(R.string.language_system);
    String norm = normalizeTag(tag);
    for (int i = 1; i < TAGS.length; i++) {
      if (TAGS[i].equalsIgnoreCase(norm)) return NATIVE_NAMES[i];
    }
    return Locale.forLanguageTag(norm).getDisplayName(current(c));
  }

  static String formatDate(Context c, long millis) {
    return DateFormat.getDateInstance(DateFormat.MEDIUM, current(c)).format(new Date(millis));
  }

  static String formatDateTime(Context c, long millis) {
    return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, current(c))
        .format(new Date(millis));
  }

  static String formatNumber(Context c, long value) {
    return NumberFormat.getIntegerInstance(current(c)).format(value);
  }

  static void set(Main m, String tag) {
    String safe = normalizeTag(tag);
    m.prefs.edit().putString(PREF, safe).apply();
    if (Build.VERSION.SDK_INT >= 33) {
      try {
        LocaleManager lm = m.getSystemService(LocaleManager.class);
        if (lm != null) {
          lm.setApplicationLocales(
              safe.isEmpty() ? LocaleList.getEmptyLocaleList() : LocaleList.forLanguageTags(safe));
        }
      } catch (RuntimeException ignored) {
      }
    }
    m.recreate();
  }

  static void picker(Preferences p) {
    Main m = p.m;
    String active = savedTag(m);
    p.group(m.getString(R.string.language));
    for (int i = 0; i < TAGS.length; i++) {
      String tag = TAGS[i];
      String name = label(m, tag);
      int pos = i == 0 ? 1 : i == TAGS.length - 1 ? 2 : 0;
      p.item(
          tag.equals(active) ? ic_check_circle_fill : ic_radio_button_unchecked,
          name,
          pos,
          () -> {
            if (!tag.equals(active)) set(m, tag);
          });
    }
    m.hint(m.settingsUi.box, m.getString(R.string.language_hint));
  }
}
