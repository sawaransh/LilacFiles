package in.sawaransh.lilacfiles;

import android.os.Environment;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile to toggle the LAN FTP server with a single tap. */
public final class QuickFtpTile extends TileService {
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
    if (ShareService.ftpRunning()) {
      ShareService.stopFtp(this);
    } else {
      ShareService.startFtp(this, Environment.getExternalStorageDirectory(), true);
    }
    sync();
  }

  private void sync() {
    Tile t = getQsTile();
    if (t == null) return;
    boolean active = ShareService.ftpRunning();
    t.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
    t.setLabel("FTP Server");
    t.setSubtitle(active ? ":" + ShareService.ftp.getPort() : "Off");
    t.updateTile();
  }
}
