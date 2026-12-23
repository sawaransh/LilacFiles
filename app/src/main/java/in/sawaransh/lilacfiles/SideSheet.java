package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.MATCH;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;

/** An end-aligned surface that leaves the start edge free for the sidebar and outside taps. */
final class SideSheet {
  static boolean landscape(Activity activity) {
    Configuration c = activity.getResources().getConfiguration();
    return c.screenWidthDp > c.screenHeightDp;
  }

  static int direction(View view) {
    return view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -1 : 1;
  }

  static void attach(Activity activity, FrameLayout host, View panel, int color) {
    float density = activity.getResources().getDisplayMetrics().density;
    int width = activity.getWindowManager().getCurrentWindowMetrics().getBounds().width();
    int space = Math.round(56 * density);
    if (activity instanceof Main) {
      Main m = (Main) activity;
      if (m.side.wide()) space = Math.max(space, m.dp(m.side.width()) + m.side.startInset);
    }
    int size = Math.min(Math.round(440 * density), Math.max(width / 2, width - space));
    boolean rtl = direction(activity.getWindow().getDecorView()) < 0;
    float r = 26 * density;
    GradientDrawable surface = new GradientDrawable();
    surface.setColor(color);
    surface.setCornerRadii(
        rtl ? new float[] {0, 0, r, r, r, r, 0, 0} : new float[] {r, r, 0, 0, 0, 0, r, r});
    panel.setBackground(surface);
    panel.setClipToOutline(true);
    panel.setClickable(true);
    panel.setElevation(8 * density);
    int left = panel.getPaddingLeft(),
        top = panel.getPaddingTop(),
        right = panel.getPaddingRight(),
        bottom = panel.getPaddingBottom();
    panel.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          Insets bars =
              insets.getInsetsIgnoringVisibility(
                  WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
          v.setPadding(
              left + (rtl ? bars.left : 0),
              top + bars.top,
              right + (rtl ? 0 : bars.right),
              bottom + Math.max(bars.bottom, keyboard));
          return insets;
        });
    host.addView(panel, new FrameLayout.LayoutParams(size, MATCH, Gravity.END));
    panel.addOnLayoutChangeListener(
        new View.OnLayoutChangeListener() {
          @Override
          public void onLayoutChange(
              View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
            v.removeOnLayoutChangeListener(this);
            Motion.enter(v, direction(v) * v.getWidth(), 0);
          }
        });
  }

  // Reuse the existing popup actions, including checkable items, over a document or cloud dialog.
  static void overflow(
      Activity activity, View anchor, PopupMenu popup, String title, int bg, int fg, int chip) {
    if (!landscape(activity)) {
      popup.show();
      return;
    }
    int pad = Math.round(16 * activity.getResources().getDisplayMetrics().density);
    FrameLayout host = new FrameLayout(activity);
    ScrollView sheet = new ScrollView(activity);
    LinearLayout body = new LinearLayout(activity);
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(pad, pad, pad, pad);
    sheet.addView(body);
    attach(activity, host, sheet, bg);
    Dialog dialog =
        new Dialog(activity, android.R.style.Theme_Material_NoActionBar) {
          @Override
          public void cancel() {
            exit(sheet, super::cancel);
          }
        };
    host.setOnClickListener(v -> dialog.cancel());
    LinearLayout header = new LinearLayout(activity);
    header.setGravity(Gravity.CENTER_VERTICAL);
    TextView heading = new TextView(activity);
    heading.setText(title);
    heading.setTextColor(fg);
    heading.setTextSize(21);
    heading.setTypeface(Typeface.DEFAULT_BOLD);
    heading.setMaxLines(2);
    heading.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
    heading.setPaddingRelative(pad, 0, 0, 0);
    header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
    ImageButton close = new ImageButton(activity);
    close.setContentDescription("Close");
    close.setImageResource(R.drawable.ic_close);
    close.setColorFilter(fg);
    close.setBackground(new RippleDrawable(ColorStateList.valueOf(chip), null, null));
    close.setOnClickListener(v -> dialog.cancel());
    header.addView(close, 3 * pad, 3 * pad);
    body.addView(header);
    Menu actions = popup.getMenu();
    for (int i = 0; i < actions.size(); i++) {
      MenuItem item = actions.getItem(i);
      TextView row = new TextView(activity);
      row.setText(item.getTitle());
      row.setTextColor(fg);
      row.setTextSize(16);
      row.setPadding(pad, pad, pad, pad);
      row.setMinHeight(pad * 3);
      row.setGravity(Gravity.CENTER_VERTICAL);
      row.setBackground(
          new RippleDrawable(ColorStateList.valueOf(chip), null, new ColorDrawable(Color.WHITE)));
      if (item.isCheckable()) {
        row.setStateDescription(item.isChecked() ? "On" : "Off");
        if (item.isChecked()) {
          android.graphics.drawable.Drawable check =
              activity.getDrawable(R.drawable.ic_check).mutate();
          check.setTint(fg);
          row.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, check, null);
        }
      }
      row.setOnClickListener(
          v -> {
            dialog.dismiss();
            actions.performIdentifierAction(item.getItemId(), 0);
          });
      body.addView(row);
    }
    View.OnAttachStateChangeListener listener =
        new View.OnAttachStateChangeListener() {
          public void onViewAttachedToWindow(View v) {}

          public void onViewDetachedFromWindow(View v) {
            dialog.dismiss();
          }
        };
    anchor.addOnAttachStateChangeListener(listener);
    dialog.setOnDismissListener(d -> anchor.removeOnAttachStateChangeListener(listener));
    // DocumentActivity keeps unsaved text across rotations. Dismiss its transient menu
    // when the window changes shape so a landscape panel never covers a portrait editor.
    host.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) -> {
          if (or > ol && r - l != or - ol) dialog.dismiss();
        });
    dialog.setContentView(host);
    Window window = dialog.getWindow();
    window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    window.setLayout(MATCH, MATCH);
    window.setDecorFitsSystemWindows(false);
    window.setWindowAnimations(0);
    window.setNavigationBarContrastEnforced(false);
    host.setBackgroundColor(0x78000000);
    dialog.show();
    int light =
        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    window
        .getInsetsController()
        .setSystemBarsAppearance(Color.luminance(bg) > .5 ? light : 0, light);
  }

  static void exit(View panel, Runnable finish) {
    if (!Motion.enabled() || !panel.isLaidOut()) {
      finish.run();
      return;
    }
    panel
        .animate()
        .translationX(direction(panel) * panel.getWidth())
        .setInterpolator(Motion.EASE)
        .setDuration(180)
        .withEndAction(finish)
        .start();
  }
}
