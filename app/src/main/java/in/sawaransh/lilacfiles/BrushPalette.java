package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.R.drawable.ic_check;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import java.util.function.IntConsumer;

final class BrushPalette {
  static final int DEFAULT = 0xffff5b35;
  private static final int[] COLORS = {
    DEFAULT, 0xffffffff, 0xff111111, 0xffff5252, 0xffffd740,
    0xff69f0ae, 0xff40c4ff, 0xffb388ff, 0xffff80ab
  };
  private static final String[] NAMES = {
    "Orange", "White", "Black", "Red", "Yellow", "Mint", "Blue", "Purple", "Pink"
  };

  static String name(int color) {
    for (int i = 0; i < COLORS.length; i++) if (COLORS[i] == color) return NAMES[i];
    return "";
  }

  static void show(Main m, int current, IntConsumer select) {
    PickerPanel picker = new PickerPanel(m, "Brush color");
    for (int i = 0; i < COLORS.length; i += 3) {
      LinearLayout row = m.add(picker.box, m.row());
      row.setGravity(Gravity.CENTER);
      if (i > 0) m.gap(picker.box, 8);
      for (int j = i; j < i + 3; j++) {
        if (j > i) m.gap(row, 8);
        int color = COLORS[j];
        ImageView dot = m.put(row, new ImageView(m), 0, 48, 1);
        GradientDrawable fill = m.shape(color, 24);
        fill.setStroke(m.dp(1), m.line);
        dot.setBackground(fill);
        dot.setContentDescription(NAMES[j]);
        dot.setSelected(color == current);
        if (color == current) {
          dot.setImageResource(ic_check);
          dot.setColorFilter(Color.luminance(color) > .18f ? Color.BLACK : Color.WHITE);
          m.pad(dot, 10, 10);
        }
        dot.setOnClickListener(v -> {
          picker.dismiss();
          select.accept(color);
        });
        Motion.press(dot, .93f);
      }
    }
    picker.show();
  }
}
