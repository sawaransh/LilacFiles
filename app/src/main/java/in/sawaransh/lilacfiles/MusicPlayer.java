package in.sawaransh.lilacfiles;

import static in.sawaransh.lilacfiles.Main.*;
import static in.sawaransh.lilacfiles.R.drawable.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.format.DateUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

final class MusicPlayer {
  final Main m;
  final Runnable changed = this::refresh;
  boolean requested, showLyrics;
  LinearLayout mini;
  TextView miniTitle, miniArtist;
  ImageView miniCover, miniPlay, miniNext;
  Player player;
  SongEditor editor;

  MusicPlayer(Main m) {
    this.m = m;
  }

  void receive(Intent incoming) {
    boolean send = Intent.ACTION_SEND.equals(incoming.getAction());
    if (!send && !Intent.ACTION_VIEW.equals(incoming.getAction())) return;
    try {
      Uri uri = send ? incoming.getParcelableExtra(Intent.EXTRA_STREAM) : incoming.getData();
      if (send
          && uri == null
          && incoming.getClipData() != null
          && incoming.getClipData().getItemCount() == 1)
        uri = incoming.getClipData().getItemAt(0).getUri();
      if (uri == null
          || !"content".equals(uri.getScheme())
          || uri.getAuthority() == null
          || (incoming.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) {
        if (m instanceof AttachmentPlayer) m.finish();
        m.toast("Open the downloaded audio again from the sending app");
        return;
      }
      MusicService s = MusicService.current;
      if (s != null && s.song != null && uri.equals(s.song.uri)) {
        expand();
        return;
      }
      requested = true;
      Intent play =
          new Intent(m, MusicService.class)
              .setData(uri)
              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      m.startForegroundService(play);
    } catch (RuntimeException e) {
      requested = false;
      if (m instanceof AttachmentPlayer) m.finish();
      m.toast("Couldn’t read the shared audio");
    }
  }

  void open(File track) {
    MusicService s = MusicService.current;
    if (s != null && s.song != null && track.equals(s.song.file)) {
      expand();
      return;
    }
    requested = true;
    try {
      m.startForegroundService(new Intent(m, MusicService.class).putExtra("path", track.getPath()));
    } catch (RuntimeException e) {
      requested = false;
      m.toast("Couldn’t start playback");
    }
  }

  void resume() {
    MusicService.listeners.add(changed);
    if (MusicService.SHOW.equals(m.getIntent().getAction())) {
      requested = MusicService.current != null;
      m.getIntent().setAction(null);
    }
    refresh();
  }

  void pause() {
    MusicService.listeners.remove(changed);
    if (player != null) m.ui.removeCallbacks(player);
  }

  void refresh() {
    MusicService s = MusicService.current;
    if (s == null || s.song == null) {
      if (player != null) {
        if (m.dialog == player.sheet || m.dialog == player.owner) m.close();
        player.owner.dismiss();
      }
      if (mini != null && mini.getParent() != null) ((ViewGroup) mini.getParent()).removeView(mini);
      mini = null;
      return;
    }
    if (requested) {
      requested = false;
      expand();
    }
    if (player != null && m.dialog == player.owner) player.update();
    if (m.page != 6 && (mini == null || mini.getParent() != m.footer)) m.updateFooter(false);
    if (mini != null) bindMini(s);
  }

  void expand() {
    MusicService s = MusicService.current;
    if (s == null || s.song == null || m.isDestroyed() || m.isFinishing()) return;
    if (player != null && m.dialog == player.owner) return;
    m.close();
    player = new Player(s);
    player.update();
  }

  private void returnToVideo(MusicService service) {
    if (service != MusicService.current || !service.hasVideo()) return;
    File file = service.song.file;
    if (!m.valid(file) || !file.isFile()) {
      m.toast("Video unavailable");
      return;
    }
    requested = false;
    View source = player != null && m.dialog == player.owner ? player.page : mini;
    Bitmap snapshot = null;
    int[] origin = new int[2];
    if (Motion.enabled() && source != null && source.isShown()
        && source.getWidth() > 0 && source.getHeight() > 0) {
      source.getLocationOnScreen(origin);
      try {
        float scale = Math.min(1f, 960f / Math.max(source.getWidth(), source.getHeight()));
        snapshot = Bitmap.createBitmap(Math.max(1, Math.round(source.getWidth() * scale)),
            Math.max(1, Math.round(source.getHeight() * scale)), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(snapshot);
        canvas.scale(scale, scale);
        source.draw(canvas);
      } catch (RuntimeException | OutOfMemoryError unavailable) {
        snapshot = null;
      }
    }
    int width = source == null ? 0 : source.getWidth();
    int height = source == null ? 0 : source.getHeight();
    m.openBuiltIn(file, null);
    if (snapshot == null || !(m.dialog instanceof MediaStage)) return;
    FrameLayout root = ((MediaStage) m.dialog).root;
    ImageView overlay = new ImageView(m);
    overlay.setScaleType(ImageView.ScaleType.FIT_XY);
    overlay.setImageBitmap(snapshot);
    root.addView(overlay, new FrameLayout.LayoutParams(width, height));
    root.post(() -> {
      if (!root.isAttachedToWindow()) return;
      int[] location = new int[2];
      root.getLocationOnScreen(location);
      overlay.setX(origin[0] - location[0]);
      overlay.setY(origin[1] - location[1]);
      float target = height < root.getHeight() / 2 ? 1.08f : .96f;
      overlay.animate().alpha(0).scaleX(target).scaleY(target)
          .y(overlay.getY() - m.dp(18)).setDuration(245).setInterpolator(Motion.EASE)
          .withEndAction(() -> root.removeView(overlay)).start();
    });
  }

  void mount() {
    mini = null;
    MusicService s = MusicService.current;
    if (s == null || s.song == null || m.page == 6) return;
    mini = m.row();
    m.footer.addView(mini, 0, new LinearLayout.LayoutParams(MATCH, m.dp(62)));
    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) mini.getLayoutParams();
    lp.setMargins(m.dp(14), m.dp(5), m.dp(14), m.dp(4));
    m.pad(mini, 7, 0);
    m.touch(mini, m.raised, 32, this::expand);
    mini.setElevation(m.dp(3));
    miniCover = m.put(mini, m.icon(ic_music_note_fill, m.accent), 46, 46, 0);
    miniCover.setBackground(m.shape(m.chip, 23));
    miniCover.setClipToOutline(true);
    m.gap(mini, 10);
    LinearLayout text = m.put(mini, m.col(), 0, WRAP, 1);
    miniTitle = m.add(text, m.one("", 15, m.fg, true));
    miniArtist = m.add(text, m.one("", 12, m.sub, false));
    miniPlay = m.button(mini, ic_play_arrow, "Play", s::toggle);
    miniNext = m.button(mini, ic_skip_next, "Next track", () -> {
      if (s.hasVideo()) returnToVideo(s);
      else s.skip(1);
    });
    m.button(mini, ic_close, "Stop playback", s::end);
    bindMini(s);
    Motion.enter(mini, 0, m.dp(4));
  }

  void bindMini(MusicService s) {
    boolean video = s.hasVideo();
    miniNext.setImageResource(video ? ic_movie_fill : ic_skip_next);
    miniNext.setContentDescription(video ? "Return to video" : "Next track");
    miniNext.setTooltipText(miniNext.getContentDescription());
    miniTitle.setText(s.song.title);
    miniArtist.setText(s.song.subtitle());
    if (s.song.cover != null) {
      miniCover.clearColorFilter();
      m.pad(miniCover, 0, 0);
      miniCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
      miniCover.setImageBitmap(s.song.cover);
    } else {
      miniCover.setImageResource(ic_music_note_fill);
      m.pad(miniCover, 10, 10);
      miniCover.setColorFilter(m.accent);
    }
    playIcon(miniPlay, s.playing);
  }

  void playIcon(ImageView button, boolean playing) {
    if (button.getTag() != null && button.isActivated() == playing) return;
    button.setTag("play");
    button.setActivated(playing);
    button.setImageResource(playing ? ic_pause : ic_play_arrow);
    button.setContentDescription(playing ? "Pause" : "Play");
    button.setTooltipText(button.getContentDescription());
    Motion.fade(button);
  }

  int tint(Bitmap b) {
    if (m.amoled()) return 0xffd8d8d8;
    if (b == null) return m.accent;
    float[] hsv = new float[3];
    float x = 0, y = 0;
    for (int i = 0; i < 10; i++)
      for (int j = 0; j < 10; j++) {
        Color.colorToHSV(b.getPixel(i * b.getWidth() / 10, j * b.getHeight() / 10), hsv);
        double angle = Math.toRadians(hsv[0]);
        float weight = hsv[1] * hsv[2];
        x += Math.cos(angle) * weight;
        y += Math.sin(angle) * weight;
      }
    if (Math.hypot(x, y) < 4) return m.accent;
    return Color.HSVToColor(
        new float[] {
          (float) (Math.toDegrees(Math.atan2(y, x)) + 360) % 360,
          m.dark ? .34f : .67f,
          m.dark ? 1f : .49f
        });
  }

  final class Player implements Runnable {
    final MusicService s;
    final Dialog owner;
    final LinearLayout page, controls, header;
    final FrameLayout stage;
    final ImageView cover, play, repeat, cloud, videoButton;
    final TextView title, artist, time, end, tab, caption, empty;
    final LyricList lines;
    final PlaybackArt.Wave seek;
    final GradientDrawable gradient;
    Song last;
    Bitmap lastArt;
    int accent;
    android.animation.ValueAnimator fade;
    android.animation.ValueAnimator collapse;
    boolean dragging;
    float startX, startY;

    Player(MusicService service) {
      s = service;
      owner = m.dialog = new Dialog(m, android.R.style.Theme_Material_Light_NoActionBar) {
        @Override public void onBackPressed() { minimize(); }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
          return collapse != null || super.dispatchTouchEvent(event);
        }
      };
      page = m.col();
      gradient =
          new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {m.raised, m.bg});
      page.setBackground(gradient);
      page.setOnApplyWindowInsetsListener(
          (v, w) -> {
            Insets inset =
                w.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            page.setPadding(inset.left, inset.top, inset.right, inset.bottom);
            return w;
          });
      header = m.add(page, m.row());
      m.pad(header, 14, 7);
      m.tonalButton(header, ic_keyboard_arrow_down, "Minimize", this::minimize, false);
      caption = m.put(header, m.one("Now playing", 15, m.fg, true), 0, WRAP, 1);
      caption.setGravity(Gravity.CENTER);
      videoButton = m.tonalButton(header, ic_movie_fill, "Return to video",
          () -> returnToVideo(s), false);
      m.tonalButton(header, ic_more_horiz, "Player options", this::options, false);
      boolean wide =
          m.getResources().getConfiguration().orientation
              == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
      LinearLayout content = m.put(page, wide ? m.row() : m.col(), MATCH, 0, 1);
      stage = m.put(content, new FrameLayout(m), wide ? 0 : MATCH, wide ? MATCH : 0, 1);
      cover = m.icon(ic_music_note_fill, m.accent);
      cover.setClipToOutline(true);
      cover.setElevation(m.dp(6));
      cover.setContentDescription("Show lyrics");
      cover.setOnClickListener(v -> toggleLyrics());
      stage.addView(cover, new FrameLayout.LayoutParams(1, 1, Gravity.CENTER));
      stage.addOnLayoutChangeListener(
          (v, l, t, r, b, ol, ot, or, ob) -> {
            int side =
                Math.max(1, Math.min(m.dp(460), Math.min(r - l - m.dp(48), b - t - m.dp(32))));
            if (cover.getLayoutParams().width != side) {
              cover.setLayoutParams(new FrameLayout.LayoutParams(side, side, Gravity.CENTER));
            }
          });
      lines = new LyricList(m, s);
      stage.addView(lines, new FrameLayout.LayoutParams(MATCH, MATCH));
      empty = m.label("", 16, m.sub, false);
      empty.setGravity(Gravity.CENTER);
      m.pad(empty, 25, 12);
      stage.addView(empty, new FrameLayout.LayoutParams(MATCH, MATCH));
      View.OnTouchListener swipe =
          (v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
              startX = e.getX();
              startY = e.getY();
            }
            float dx = e.getX() - startX, dy = e.getY() - startY;
            if (v == cover && e.getActionMasked() == MotionEvent.ACTION_MOVE && Motion.enabled()) {
              v.setTranslationX(dx * .18f);
              v.setTranslationY(dy * .14f);
              v.setRotation(dx / m.dp(90));
            }
            if (v == cover
                && (e.getActionMasked() == MotionEvent.ACTION_UP
                    || e.getActionMasked() == MotionEvent.ACTION_CANCEL))
              v.animate()
                  .translationX(0)
                  .translationY(0)
                  .rotation(0)
                  .setDuration(225)
                  .setInterpolator(Motion.EASE)
                  .start();
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
              if (Math.abs(dx) > m.dp(65) && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                cancelTouch(v, e);
                s.skip(dx < 0 ? 1 : -1);
                stage.setAlpha(1f);
                Motion.enter(stage, Math.signum(-dx) * m.dp(28), 0);
                return true;
              }
              if (v == cover && Math.abs(dy) > m.dp(72) && Math.abs(dy) > Math.abs(dx)) {
                cancelTouch(v, e);
                if (dy > 0) minimize();
                else toggleLyrics();
                return true;
              }
            }
            return false;
          };
      cover.setOnTouchListener(swipe);
      empty.setOnClickListener(v -> toggleLyrics());
      empty.setOnTouchListener(swipe);
      lines.swipe = swipe;
      ScrollView lower = new ScrollView(m);
      lower.setVerticalScrollBarEnabled(false);
      lower.setFillViewport(true);
      m.put(content, lower, wide ? 0 : MATCH, wide ? MATCH : WRAP, wide ? 1 : 0);
      controls = m.col();
      controls.setGravity(Gravity.CENTER);
      m.pad(controls, wide ? 14 : 24, 12);
      lower.addView(controls);
      title = m.add(controls, m.one("", 26, m.fg, true));
      title.setGravity(Gravity.CENTER);
      m.gap(controls, 5);
      artist = m.add(controls, m.one("", 16, m.sub, false));
      artist.setGravity(Gravity.CENTER);
      title.setOnClickListener(v -> toggleLyrics());
      artist.setOnClickListener(v -> toggleLyrics());
      m.gap(controls, 9);
      seek = m.put(controls, new PlaybackArt.Wave(m, s), MATCH, 44, 0);
      seek.setContentDescription("Playback position");
      m.pad(seek, 10, 0);
      seek.setOnSeekBarChangeListener(
          new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar bar) {
              dragging = true;
            }

            public void onProgressChanged(SeekBar bar, int n, boolean user) {
              if (user) {
                if (!dragging) s.seek(n);
                progress(n);
              }
            }

            public void onStopTrackingTouch(SeekBar bar) {
              dragging = false;
              s.seek(bar.getProgress());
            }
          });
      LinearLayout times = m.add(controls, m.row());
      m.pad(times, 6, 0);
      time = m.put(times, m.one("0:00", 13, m.sub, true), 0, WRAP, 1);
      end = m.put(times, m.one("", 13, m.sub, true), WRAP, WRAP, 0);
      m.gap(controls, 10);
      LinearLayout buttons = m.add(controls, m.row());
      buttons.setGravity(Gravity.CENTER);
      m.button(buttons, ic_replay_10, "Back 10 seconds", () -> s.seek(s.position() - 10000));
      m.put(buttons, new Space(m), 0, 1, 1);
      m.button(buttons, ic_skip_previous, "Previous track", () -> s.skip(-1));
      m.put(buttons, new Space(m), 0, 1, 1);
      play = m.button(buttons, ic_play_arrow, "Play", s::toggle);
      play.getLayoutParams().width = play.getLayoutParams().height = m.dp(74);
      m.pad(play, 17, 17);
      play.setColorFilter(m.onAccent);
      m.put(buttons, new Space(m), 0, 1, 1);
      m.button(buttons, ic_skip_next, "Next track", () -> s.skip(1));
      m.put(buttons, new Space(m), 0, 1, 1);
      m.button(buttons, ic_forward_10, "Forward 10 seconds", () -> s.seek(s.position() + 10000));
      m.gap(controls, wide ? 8 : 22);
      LinearLayout bottom = m.add(controls, m.row());
      repeat =
          m.button(
              bottom,
              ic_repeat,
              "Repeat",
              () -> {
                s.repeat = (s.repeat + 1) % 3;
                m.prefs.edit().putInt("musicRepeat", s.repeat).apply();
                update();
                m.toast(new String[] {"Repeat off", "Repeat folder", "Repeat track"}[s.repeat]);
              });
      m.put(bottom, new Space(m), 0, 1, 1);
      tab = m.put(bottom, m.one("", 15, m.fg, true), WRAP, 48, 0);
      m.pad(tab, 25, 0);
      m.touch(tab, m.chip, 25, this::toggleLyrics);
      Motion.press(tab, .94f);
      m.put(bottom, new Space(m), 0, 1, 1);
      cloud = m.button(bottom, ic_cloud, "Online matching", this::online);
      Window w = owner.getWindow();
      w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
      w.setWindowAnimations(0);
      w.setDecorFitsSystemWindows(false);
      owner.setContentView(page);
      w.setLayout(MATCH, MATCH);
      owner.setOnDismissListener(
          d -> {
            if (collapse != null) {
              collapse.removeAllListeners();
              collapse.cancel();
            }
            m.ui.removeCallbacks(this);
            if (player == this) {
              player = null;
              if (m instanceof AttachmentPlayer
                  && !m.isChangingConfigurations()
                  && !m.isDestroyed()) m.finish();
            }
            if (m.dialog == owner) m.dialog = null;
          });
      owner.show();
      m.systemBars(w);
      Motion.enter(page, 0, m.dp(20));
      if (Build.VERSION.SDK_INT >= 34)
        Motion.predictive(owner.getOnBackInvokedDispatcher(), () -> page, this::minimize);
      else if (Build.VERSION.SDK_INT >= 33)
        owner.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::minimize);
    }

    void minimize() {
      if (collapse != null || m.dialog != owner) return;
      if (!Motion.enabled() || m instanceof AttachmentPlayer || mini == null
          || !mini.isShown() || mini.getHeight() == 0 || page.getHeight() == 0) {
        m.close();
        return;
      }
      // The dialog and footer have separate windows. Match their screen coordinates.
      page.animate().cancel();
      int[] from = new int[2], to = new int[2];
      page.getLocationOnScreen(from);
      mini.getLocationOnScreen(to);
      int width = page.getWidth(), height = page.getHeight();
      int dx = (width - mini.getWidth()) / 2, dy = (height - mini.getHeight()) / 2;
      float startX = page.getTranslationX(), startY = page.getTranslationY();
      collapse = android.animation.ValueAnimator.ofFloat(0, 1);
      Rect bounds = new Rect(0, 0, width, height);
      page.setOutlineProvider(new ViewOutlineProvider() {
        @Override public void getOutline(View v, Outline outline) {
          outline.setRoundRect(bounds, m.dp(31) * collapse.getAnimatedFraction());
        }
      });
      page.setClipToOutline(true);
      collapse.setDuration(310);
      collapse.setInterpolator(new android.view.animation.PathInterpolator(.32f, 0, .18f, 1));
      collapse.addUpdateListener(a -> {
        float t = a.getAnimatedFraction();
        int x = Math.round(dx * t), y = Math.round(dy * t);
        bounds.set(x, y, width - x, height - y);
        page.invalidateOutline();
        page.setTranslationX(startX + (to[0] - from[0] - dx) * t);
        page.setTranslationY(startY + (to[1] - from[1] - dy) * t);
        float content = Math.max(0f, 1 - t * 1.45f);
        for (int i = 0; i < page.getChildCount(); i++) page.getChildAt(i).setAlpha(content);
        page.setAlpha(Math.min(1f, (1 - t) * 3f));
      });
      collapse.addListener(new android.animation.AnimatorListenerAdapter() {
        @Override public void onAnimationEnd(android.animation.Animator animation) {
          if (m.dialog == owner) m.close();
        }
      });
      collapse.start();
    }

    void cancelTouch(View v, MotionEvent e) {
      MotionEvent cancel = MotionEvent.obtain(e);
      cancel.setAction(MotionEvent.ACTION_CANCEL);
      v.onTouchEvent(cancel);
      cancel.recycle();
    }

    Dialog sheet;

    LinearLayout panel(String title) {
      // Keep the playing surface behind the sheet, including during dismissal.
      m.dialog = null;
      LinearLayout content = m.sheet(title);
      Dialog modal = sheet = m.dialog;
      modal.setOnDismissListener(
          d -> {
            if (sheet == modal) sheet = null;
            if (m.isDestroyed() || m.isFinishing() || !owner.isShowing()) return;
            if (m.dialog == null || m.dialog == modal) {
              m.dialog = owner;
              if (MusicService.current == s) update();
              else m.close();
            } else if (m.dialog != owner && m.dialog != sheet) owner.dismiss();
          });
      return content;
    }

    void choice(LinearLayout b, int icon, String name, Runnable r) {
      m.optionRow(
          b,
          icon,
          name,
          () -> {
            m.close();
            m.dialog = owner;
            if (MusicService.current == s) {
              update();
              r.run();
            } else m.close();
          });
    }

    void options() {
      LinearLayout b = panel("Now playing");
      lines.controls(b);
      if (s.song.uri != null) {
        m.hint(b, "This attachment is read-only. Save it to your phone first to edit its tags.");
        choice(b, ic_close, "Stop playback", s::end);
        return;
      }
      choice(
          b,
          ic_edit,
          "Edit track",
          () -> {
            expand();
            if (player != null) {
              editor = new SongEditor(m, s);
              editor.open();
            }
          });
      choice(b, ic_info, "File information", () -> {
        if (s.song != null && s.song.uri == null && s.song.file != null)
          FileInformation.bind(m, m.add(panel("File information"), m.col()), s.song.file);
      });
      choice(b, ic_schedule, "Sync lyrics", () -> new LyricSync(m, s).open());
      choice(b, ic_share, "Share", () -> m.external(s.song.file, true));
      if (Modules.installed(m, Modules.MEDIA)) {
        choice(b, ic_schedule, "Sleep timer", () -> MediaStudio.sleepTimerSheet(m, s));
        choice(b, ic_tune, "Equalizer", () -> MediaStudio.equalizerSheet(m, s));
      }
      choice(
          b,
          ic_open_in_new,
          "Open with",
          () -> {
            s.pause();
            m.external(s.song.file, false);
          });
      choice(b, ic_close, "Stop playback", s::end);
    }

    void online() {
      LinearLayout b = panel("Online matching");
      m.hint(
          b,
          "When lyrics or artwork are missing, Lilac sends the track title and artist to LRCLIB and"
              + " album and artist to MusicBrainz. Cover Art Archive serves the image. Your files"
              + " stay on this device.");
      m.hint(b, "Matches appear in the player. Use Edit track to save them to a supported file.");
      choice(
          b,
          s.enabled() ? ic_cloud_off : ic_cloud,
          s.enabled() ? "Turn off matching" : "Enable automatic matching",
          () -> {
            boolean enable = !s.enabled();
            m.prefs.edit().putBoolean(MusicLookup.PREF, enable).apply();
            s.cancelLookups();
            if (enable && s.song != null) s.lookup();
            expand();
          });
      choice(b, ic_arrow_back, "Back to player", MusicPlayer.this::expand);
    }

    void toggleLyrics() {
      boolean expanding = !showLyrics;
      showLyrics = expanding;
      cover.animate().cancel();
      lines.animate().cancel();
      empty.animate().cancel();
      stage.animate().cancel();

      if (!Motion.enabled()) {
        cover.setAlpha(1f);
        cover.setScaleX(s.playing ? 1f : .94f);
        cover.setScaleY(s.playing ? 1f : .94f);
        cover.setTranslationX(0f);
        cover.setTranslationY(0f);
        cover.setRotation(0f);
        lines.setAlpha(1f);
        lines.setTranslationY(0f);
        empty.setAlpha(1f);
        empty.setTranslationY(0f);
        update();
        return;
      }

      boolean has = s.song != null && !s.song.lyrics.lines.isEmpty();
      View outgoing = expanding ? cover : (has ? lines : empty);
      View incoming = expanding ? (has ? lines : empty) : cover;
      float shift = m.dp(expanding ? 20 : -20);

      // Keep metadata/caption/tab updated immediately while cross-animating the stage views.
      update();
      outgoing.setVisibility(View.VISIBLE);
      incoming.setVisibility(View.VISIBLE);

      outgoing
          .animate()
          .alpha(0f)
          .translationY(-shift * .55f)
          .scaleX(expanding ? .88f : .96f)
          .scaleY(expanding ? .88f : .96f)
          .setDuration(190)
          .setInterpolator(Motion.EASE)
          .withEndAction(
              () -> {
                if (showLyrics == expanding) outgoing.setVisibility(View.GONE);
                outgoing.setAlpha(1f);
                outgoing.setTranslationY(0f);
                outgoing.setTranslationX(0f);
                outgoing.setRotation(0f);
                outgoing.setScaleX(1f);
                outgoing.setScaleY(1f);
              })
          .start();

      incoming.setAlpha(0f);
      incoming.setTranslationY(shift);
      incoming.setScaleX(expanding ? .96f : .90f);
      incoming.setScaleY(expanding ? .96f : .90f);
      incoming
          .animate()
          .alpha(1f)
          .translationY(0f)
          .scaleX(expanding ? 1f : (s.playing ? 1f : .94f))
          .scaleY(expanding ? 1f : (s.playing ? 1f : .94f))
          .setDuration(260)
          .setInterpolator(Motion.EASE)
          .start();
    }

    void update() {
      Song track = s.song;
      videoButton.setVisibility(s.hasVideo() ? View.VISIBLE : View.GONE);
      if (last != track || lastArt != track.cover) {
        int previous = accent;
        last = track;
        lastArt = track.cover;
        accent = tint(track.cover);
        int surface = m.amoled() ? m.bg : m.blend(m.bg, accent, m.dark ? .24f : .19f);
        if (previous != 0 && previous != accent && Motion.enabled()) {
          if (fade != null) fade.cancel();
          fade = android.animation.ValueAnimator.ofArgb(gradient.getColors()[0], surface);
          fade.setDuration(360);
          fade.addUpdateListener(
              a -> gradient.setColors(new int[] {(int) a.getAnimatedValue(), m.bg, m.bg}));
          fade.start();
        } else gradient.setColors(new int[] {surface, m.bg, m.bg});
        cover.setBackground(m.shape(m.blend(m.chip, accent, .2f), 36));
        if (track.cover == null) {
          cover.clearColorFilter();
          m.pad(cover, 0, 0);
          cover.setScaleType(ImageView.ScaleType.FIT_XY);
          cover.setImageDrawable(new PlaybackArt(m));
        } else {
          cover.clearColorFilter();
          m.pad(cover, 0, 0);
          cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
          cover.setImageBitmap(track.cover);
        }
        Motion.fade(cover);
        m.touch(play, accent, 37, s::toggle);
        seek.color = accent;
        seek.rest = m.blend(m.bg, accent, .28f);
      }
      title.setText(track.title);
      artist.setText(track.subtitle());
      boolean has = !track.lyrics.lines.isEmpty();
      caption.setText(
          showLyrics
              ? (has ? track.source + (track.lyrics.times.isEmpty() ? "" : " · Synced") : "Lyrics")
              : "Now playing");
      empty.setText(
          !track.loaded || track.searching
              ? "Looking for lyrics…"
              : track.uri != null
                  ? "No lyrics found for this attachment."
                  : track.artist.isEmpty()
                      ? "Add an artist in Edit track or place a matching .lrc file beside this"
                          + " song."
                      : s.enabled()
                          ? "No matching lyrics found. Add a matching .lrc file beside this song."
                          : "No local lyrics. Tap the cloud to try online matching.");
      lines.display(track.lyrics, accent);
      cover.setVisibility(showLyrics ? View.GONE : View.VISIBLE);
      lines.setVisibility(showLyrics && has ? View.VISIBLE : View.GONE);
      empty.setVisibility(showLyrics && !has ? View.VISIBLE : View.GONE);
      tab.setText(showLyrics ? "Artwork" : "Lyrics");
      tab.setContentDescription(tab.getText());
      repeat.setColorFilter(s.repeat == 0 ? m.sub : accent);
      repeat.setBackground(m.shape(s.repeat == 2 ? m.chip : 0, 24));
      repeat.setStateDescription(new String[] {"Off", "Folder", "Track"}[s.repeat]);
      cloud.setImageResource(s.enabled() ? ic_cloud : ic_cloud_off);
      cloud.setColorFilter(s.enabled() ? accent : m.sub);
      playIcon(play, s.playing);
      cover
          .animate()
          .scaleX(s.playing ? 1 : .94f)
          .scaleY(s.playing ? 1 : .94f)
          .setDuration(330)
          .setInterpolator(Motion.EASE)
          .start();
      seek.invalidate();
      seek.setMax(Math.max(1, s.duration));
      end.setText(DateUtils.formatElapsedTime(s.duration / 1000));
      m.ui.removeCallbacks(this);
      run();
    }

    int shownSecond = -1;

    void progress(int ms) {
      if (shownSecond != ms / 1000) {
        shownSecond = ms / 1000;
        time.setText(DateUtils.formatElapsedTime(shownSecond));
      }
      if (showLyrics) lines.sync(ms);
    }

    public void run() {
      if (m.dialog != owner || m.paused || m.isDestroyed()) return;
      if (!dragging) {
        int ms = s.position();
        seek.setProgress(ms);
        progress(ms);
      }
      m.ui.postDelayed(this, s.playing && Motion.enabled() ? 33 : s.playing ? 100 : 350);
    }
  }
}
