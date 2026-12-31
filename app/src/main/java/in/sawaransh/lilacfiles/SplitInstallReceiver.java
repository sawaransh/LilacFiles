package in.sawaransh.lilacfiles;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

/** Handles PackageInstaller session callbacks for split-APK bundles (.apks/.apkm/.xapk). */
public final class SplitInstallReceiver extends BroadcastReceiver {
  @Override
  public void onReceive(Context context, Intent intent) {
    if (intent == null) return;
    int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
    if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
      Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
      if (confirm != null) {
        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
          context.startActivity(confirm);
        } catch (Exception e) {
          Toast.makeText(context, "Unable to launch package installer prompt", Toast.LENGTH_LONG)
              .show();
        }
      }
      return;
    }
    if (status == PackageInstaller.STATUS_SUCCESS) {
      Toast.makeText(context, "App bundle installed", Toast.LENGTH_SHORT).show();
    } else if (status != PackageInstaller.STATUS_FAILURE_ABORTED) {
      String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
      Toast.makeText(
              context,
              "Install failed" + (msg == null || msg.isEmpty() ? "" : ": " + msg),
              Toast.LENGTH_LONG)
          .show();
    }
  }
}
