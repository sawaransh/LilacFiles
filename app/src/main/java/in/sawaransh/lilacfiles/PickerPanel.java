package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Small transient choices that leave the underlying editor and its state intact. */
final class PickerPanel extends Dialog {
  final Main m;
  final LinearLayout box;

  PickerPanel(Main m, String title) {
    super(m);
    this.m = m;
    requestWindowFeature(Window.FEATURE_NO_TITLE);
    ScrollView scroll = new ScrollView(m);
    scroll.setBackground(m.shape(m.panel, 26));
    scroll.setClipToOutline(true);
    box = m.col();
    scroll.addView(box);
    m.pad(box, 18, 16);
    m.add(box, m.label(title, 17, m.fg, true));
    m.gap(box, 10);
    setContentView(scroll);
    getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    setCanceledOnTouchOutside(true);
  }

  @Override public void show() {
    super.show();
    int width = m.getWindowManager().getCurrentWindowMetrics().getBounds().width();
    getWindow().setLayout(Math.min(m.dp(324), Math.max(1, width - m.dp(32))), WRAP);
    Motion.enter(box, 0, m.dp(10));
  }
}
