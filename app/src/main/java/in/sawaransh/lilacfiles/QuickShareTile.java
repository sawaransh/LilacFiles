package in.sawaransh.lilacfiles;

import android.os.Environment;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile to toggle Wi-Fi browser file sharing with a single tap. */
public final class QuickShareTile extends TileService {
  private final Runnable listener = this::sync;

  @Override
  public void onStartListening() {
    super.onStartListening();
    ShareService.listeners.add(listener);
    sync();
  }

  @Override
  public void onStopListening() {
    ShareService.listeners.remove(listener);
    super.onStopListening();
  }

  @Override
  public void onClick() {
    super.onClick();
    if (ShareService.httpRunning()) {
      ShareService.stopHttp(this);
    } else {
      ShareService.startHttp(this, Environment.getExternalStorageDirectory(), false);
    }
    sync();
  }

  private void sync() {
    Tile t = getQsTile();
    if (t == null) return;
    boolean active = ShareService.httpRunning();
    t.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
    t.setLabel("Wi-Fi Share");
    t.setSubtitle(active ? ":" + ShareService.http.getPort() : "Off");
    t.updateTile();
  }
}
