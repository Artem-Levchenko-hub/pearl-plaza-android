package ru.pearl.walk;

import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

/** Receives installation status from Android and opens its confirmation screen. */
public final class UpdateInstallReceiver extends BroadcastReceiver {
    static final String RESULT = "ru.pearl.walk.UPDATE_INSTALL_RESULT";

    @Override public void onReceive(Context context, Intent result) {
        if (!RESULT.equals(result.getAction())) return;
        int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmation = result.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirmation != null) {
                try {
                    context.startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                } catch (ActivityNotFoundException | SecurityException ignored) { }
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS || status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            return;
        }
        Toast.makeText(context, "Установка обновления не завершилась", Toast.LENGTH_LONG).show();
    }
}
