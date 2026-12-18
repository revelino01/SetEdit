package io.github.muntashirakon.setedit.autoset;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Runs interval rules when their alarm fires, and sets the alarms up again after a reboot or update. */
public class IntervalReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (!IntervalScheduler.ACTION_RUN.equals(action) && !Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        PendingResult result = goAsync();
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                IntervalScheduler.runNow(app);
            } finally {
                result.finish();
            }
        }, "AutoSetInterval").start();
    }
}
