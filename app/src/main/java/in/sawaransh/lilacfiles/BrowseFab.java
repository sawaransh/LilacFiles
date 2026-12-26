package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.view.animation.OvershootInterpolator;
import android.widget.*;
import java.io.File;
import java.util.*;

/**
 * Material 3 Expressive floating '+' action button for the Browse tab with a staggered spring
 * tonal pill menu tailored to the active folder context.
 */
final class BrowseFab {
  final Main m;
  ImageView fab;
  FrameLayout scrim;
  LinearLayout menuCol;
  boolean open, dockHidden;

  BrowseFab(Main m) {
    this.m = m;
  }

  private ViewGroup host() {
    return m.frame != null && m.frame.getParent() instanceof ViewGroup
        ? (ViewGroup) m.frame.getParent()
        : null;
  }

  boolean isOpen() {
    return open;
  }

  void attachIfNeeded() {
    ViewGroup parent = host();
    if (parent == null) return;
    boolean shouldShow = m.all && m.page == 1 && !m.selecting;
    if (!shouldShow) {
      close(false);
      if (fab != null && fab.getVisibility() == View.VISIBLE) {
        if (Motion.enabled()) {
          fab.animate()
              .scaleX(0.5f)
              .scaleY(0.5f)
              .alpha(0f)
              .setDuration(150)
              .setInterpolator(Motion.EASE)
              .withEndAction(
                  () -> {
                    if (fab != null) fab.setVisibility(View.GONE);
                  })
              .start();
        } else {
          fab.setVisibility(View.GONE);
        }
      }
      return;
    }

    if (fab == null || fab.getParent() != parent) {
      if (fab != null && fab.getParent() instanceof ViewGroup) {
        ((ViewGroup) fab.getParent()).removeView(fab);
      }
      fab = new ImageView(m);
      fab.setScaleType(ImageView.ScaleType.CENTER);
      fab.setImageResource(ic_add);
      fab.setContentDescription("Quick actions");
      fab.setTooltipText("Quick actions");
      fab.setElevation(m.dp(4));
      int size = m.dp(56);
      FrameLayout.LayoutParams lp =
          new FrameLayout.LayoutParams(size, size, Gravity.BOTTOM | Gravity.END);
      lp.setMarginEnd(m.dp(18));
      parent.addView(fab, lp);
      fab.setOnClickListener(v -> toggle());
    }
    styleFab(open);
    dockHidden = false;
    syncPosition();

    if (fab.getVisibility() != View.VISIBLE) {
      fab.setVisibility(View.VISIBLE);
      if (Motion.enabled()) {
        fab.setScaleX(0.55f);
        fab.setScaleY(0.55f);
        fab.setAlpha(0f);
        fab.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(240)
            .setInterpolator(new OvershootInterpolator(1.9f))
            .start();
      } else {
        fab.setScaleX(1f);
        fab.setScaleY(1f);
        fab.setAlpha(1f);
      }
    }
  }

  private void styleFab(boolean active) {
    if (fab == null) return;
    int bg = active ? m.dockMotion.surface() : m.dockMotion.highlight;
    int ink = active ? m.fg : m.dockMotion.onHighlight;
    int radius = active ? 28 : 17;
    GradientDrawable shape = m.shape(bg, radius);
    fab.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x30ffffff : 0x20000000),
            shape,
            m.shape(Color.WHITE, radius)));
    fab.setColorFilter(ink);
    m.pad(fab, 15, 15);
  }

  void syncPosition() {
    if (fab == null || m.footer == null || m.frame == null) return;
    int inset = m.frame.getPaddingBottom();
    int footerH = Math.max(m.dp(68), m.footer.getHeight());
    int gap = m.dock == null || m.dockMotion.fixed == 1 ? m.dp(14) : m.dp(8);
    float baseOffset = -inset - footerH - gap;
    float targetY = dockHidden && !open ? m.dp(80) : baseOffset;
    fab.setTranslationY(targetY);
    if (menuCol != null && menuCol.getLayoutParams() instanceof FrameLayout.LayoutParams) {
      FrameLayout.LayoutParams mlp = (FrameLayout.LayoutParams) menuCol.getLayoutParams();
      int bottom = inset + footerH + gap + m.dp(66);
      if (mlp.bottomMargin != bottom) {
        mlp.bottomMargin = bottom;
        menuCol.setLayoutParams(mlp);
      }
    }
  }

  void onDockHidden(boolean hide) {
    dockHidden = hide;
    if (fab == null || fab.getVisibility() != View.VISIBLE || open) return;
    int inset = m.frame.getPaddingBottom();
    int footerH = Math.max(m.dp(68), m.footer.getHeight());
    int gap = m.dock == null || m.dockMotion.fixed == 1 ? m.dp(14) : m.dp(8);
    float baseOffset = -inset - footerH - gap;
    float target = hide ? m.dp(80) : baseOffset;
    fab.animate().cancel();
    if (Motion.enabled() && fab.isLaidOut()) {
      fab.animate()
          .translationY(target)
          .alpha(hide ? 0f : 1f)
          .scaleX(hide ? 0.75f : 1f)
          .scaleY(hide ? 0.75f : 1f)
          .setDuration(hide ? 165 : 220)
          .setInterpolator(hide ? Motion.EASE : new OvershootInterpolator(1.4f))
          .start();
    } else {
      fab.setTranslationY(target);
      fab.setAlpha(hide ? 0f : 1f);
    }
  }

  void toggle() {
    if (open) close(true);
    else open();
  }

  private void open() {
    ViewGroup parent = host();
    if (parent == null || fab == null || open) return;
    open = true;
    m.dockMotion.show();
    fab.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    styleFab(true);

    if (Motion.enabled()) {
      fab.animate()
          .rotation(45f)
          .scaleX(1.06f)
          .scaleY(1.06f)
          .setDuration(240)
          .setInterpolator(new OvershootInterpolator(2.2f))
          .withEndAction(
              () -> {
                if (fab != null) fab.animate().scaleX(1f).scaleY(1f).setDuration(110).start();
              })
          .start();
    } else {
      fab.setRotation(45f);
    }

    scrim = new FrameLayout(m);
    scrim.setBackgroundColor(m.amoled() ? 0x62000000 : m.dark ? 0x560e0917 : 0x360e0917);
    scrim.setElevation(m.dp(4));
    scrim.setClipChildren(false);
    scrim.setClipToPadding(false);
    scrim.setClickable(true);
    scrim.setOnClickListener(v -> close(true));

    menuCol = m.col();
    menuCol.setGravity(Gravity.END);
    menuCol.setClipChildren(false);
    menuCol.setClipToPadding(false);
    menuCol.setPadding(m.dp(12), m.dp(8), 0, m.dp(4));
    int inset = m.frame != null ? m.frame.getPaddingBottom() : 0;
    int footerH = m.footer != null ? Math.max(m.dp(68), m.footer.getHeight()) : m.dp(68);
    int gap = m.dock == null || m.dockMotion.fixed == 1 ? m.dp(14) : m.dp(8);
    FrameLayout.LayoutParams mlp =
        new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | Gravity.END);
    mlp.setMarginEnd(m.dp(18));
    mlp.bottomMargin = inset + footerH + gap + m.dp(66);
    scrim.addView(menuCol, mlp);

    File targetDir = m.valid(m.dir) && m.dir.isDirectory() ? m.dir : m.root;
    List<ActionItem> actions = buildContextualActions(targetDir);
    for (int i = 0; i < actions.size(); i++) {
      ActionItem item = actions.get(i);
      LinearLayout pill = buildSpeedDialItem(item);
      LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(WRAP, WRAP);
      itemLp.gravity = Gravity.END;
      if (i < actions.size() - 1) itemLp.bottomMargin = m.dp(8);
      menuCol.addView(pill, itemLp);

      if (Motion.enabled()) {
        int delay = (actions.size() - 1 - i) * 28;
        pill.setAlpha(0f);
        pill.setTranslationY(m.dp(20));
        pill.setScaleX(0.84f);
        pill.setScaleY(0.84f);
        pill.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(delay)
            .setDuration(230)
            .setInterpolator(new OvershootInterpolator(1.65f))
            .start();
      }
    }

    parent.addView(scrim, new FrameLayout.LayoutParams(MATCH, MATCH));
    // Keep FAB above scrim so tapping '×' closes cleanly
    fab.bringToFront();
    syncPosition();

    if (Motion.enabled()) {
      scrim.setAlpha(0f);
      scrim.animate().alpha(1f).setDuration(180).setInterpolator(Motion.EASE).start();
    }
  }

  void close(boolean animate) {
    if (!open && scrim == null) return;
    open = false;
    styleFab(false);
    if (fab != null) {
      fab.animate().cancel();
      if (animate && Motion.enabled()) {
        fab.animate()
            .rotation(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(210)
            .setInterpolator(new OvershootInterpolator(1.8f))
            .start();
      } else {
        fab.setRotation(0f);
      }
    }
    FrameLayout oldScrim = scrim;
    scrim = null;
    menuCol = null;
    if (oldScrim == null) return;
    ViewGroup parent = (ViewGroup) oldScrim.getParent();
    if (parent == null) return;
    if (animate && Motion.enabled()) {
      oldScrim
          .animate()
          .alpha(0f)
          .translationY(m.dp(8))
          .setDuration(150)
          .setInterpolator(Motion.EASE)
          .withEndAction(() -> parent.removeView(oldScrim))
          .start();
    } else {
      parent.removeView(oldScrim);
    }
  }

  private LinearLayout buildSpeedDialItem(ActionItem item) {
    LinearLayout row = m.row();
    row.setGravity(Gravity.CENTER_VERTICAL);
    int bgCol = item.primary ? m.dockMotion.highlight : m.chip;
    int inkCol = item.primary ? m.dockMotion.onHighlight : m.onChip;
    row.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(m.dark ? 0x30ffffff : 0x20000000),
            m.shape(bgCol, 26),
            m.shape(Color.WHITE, 26)));
    row.setElevation(m.dp(3));
    row.setMinimumHeight(m.dp(48));
    m.pad(row, 18, 12);

    m.put(row, m.icon(item.icon, inkCol), 20, 20, 0);
    m.gap(row, 11);
    TextView label = m.one(item.label, 14, inkCol, true);
    m.put(row, label, WRAP, WRAP, 0);
    row.setContentDescription(item.label);
    Motion.press(row, .96f);

    row.setOnClickListener(
        v -> {
          v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
          close(true);
          item.run.run();
        });
    return row;
  }

  private List<ActionItem> buildContextualActions(File dir) {
    List<ActionItem> list = new ArrayList<>();
    boolean atRoot = m.volumes.atRoot(dir);

    if (!atRoot && Modules.installed(m, Modules.COMPARE)) {
      list.add(
          new ActionItem(
              ic_compare_arrows,
              "Compare folder",
              false,
              () -> FolderCompare.open(m, dir)));
    }
    if (Modules.installed(m, Modules.CONNECT)) {
      list.add(
          new ActionItem(
              ic_wifi,
              "Share over Wi-Fi",
              false,
              () -> new WifiShare(m).open(dir)));
    }
    if (!atRoot) {
      list.add(
          new ActionItem(
              ic_folder_zip_fill,
              "Archive this folder",
              false,
              () -> m.compress(Collections.singletonList(dir))));
    }
    if (!m.navx.dual() && m.navx.pref("tabs", true)) {
      list.add(
          new ActionItem(
              ic_tab,
              "New tab here",
              false,
              () -> m.navx.newTab(dir)));
    }
    list.add(
        new ActionItem(
            ic_upload_file,
            "Import files",
            false,
            () -> m.pick(dir)));
    list.add(
        new ActionItem(
            ic_note_add,
            "New text file",
            false,
            () ->
                m.ask(
                    "New text file",
                    "Note.txt",
                    name -> {
                      try {
                        m.edit(Disk.child(dir, name), true);
                      } catch (Exception e) {
                        m.toast(m.error(e));
                      }
                    })));
    list.add(
        new ActionItem(
            ic_create_new_folder,
            "New folder",
            true,
            () -> m.create(dir)));
    return list;
  }

  private static final class ActionItem {
    final int icon;
    final String label;
    final boolean primary;
    final Runnable run;

    ActionItem(int icon, String label, boolean primary, Runnable run) {
      this.icon = icon;
      this.label = label;
      this.primary = primary;
      this.run = run;
    }
  }
}
