package in.sawaransh.lilacfiles;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import java.io.File;

/** F-Droid handles installations. Keep user-initiated project and feedback links. */
final class Updates {
  static final boolean STORE = true;
  static final String REPO = "sawaransh/LilacFiles";
  final File verified = null;
  private final Main m;

  Updates(Main m) {
    this.m = m;
  }

  void resume() {}
  void check(boolean manual) {}
  void controls(Preferences page) {}
  void releases() {}

  void browse(String path) {
    try {
      m.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/" + REPO + path)));
    } catch (ActivityNotFoundException e) {
      m.toast("No browser available");
    }
  }
}
