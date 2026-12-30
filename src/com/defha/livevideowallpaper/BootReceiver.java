package com.defha.livevideowallpaper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Restarts the optional themed overlays (status bar, floating
 * button, control panel) after reboot, only if the user had
 * enabled any and overlay permission is still granted.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            StatusBarOverlayService.startIfEnabled(context);
        }
    }
}
