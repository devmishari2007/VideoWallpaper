package com.defha.livevideowallpaper;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

/**
 * Optional notification access (enabled by the user in system
 * settings) that feeds the full themed notification shade and the
 * themed status bar's notification icons (3.3). The lock-screen
 * notification cards from 3.1/3.2 were removed at the user's request.
 *
 * This is the same mechanism famous theme/launcher apps use: Android
 * does not let any app restyle the system's own notifications or
 * shade, so the app reads the latest notifications and draws its own
 * themed shade over the system.
 *
 * Privacy: only app label/icon, title, short text, time and the
 * notification's own tap intent are kept, in memory only
 * ({@link NotificationStore}); nothing is saved to disk or sent
 * anywhere. Foreground-service and group-summary notifications are
 * skipped, as are our own.
 */
public class ThemeNotificationListener extends NotificationListenerService {

    private static volatile ThemeNotificationListener instance;

    /** True when the user enabled our listener in system settings. */
    static boolean isEnabled(Context context) {
        try {
            String enabled = Settings.Secure.getString(
                    context.getContentResolver(),
                    "enabled_notification_listeners");
            if (TextUtils.isEmpty(enabled)) return false;
            ComponentName ours = new ComponentName(context,
                    ThemeNotificationListener.class);
            for (String part : enabled.split(":")) {
                ComponentName cn = ComponentName.unflattenFromString(part);
                if (ours.equals(cn)) return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /** Dismiss one notification by key, if the listener is connected. */
    static boolean dismiss(String key) {
        ThemeNotificationListener l = instance;
        if (l == null || key == null) return false;
        try {
            l.cancelNotification(key);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Dismiss every clearable notification ("مسح الكل" in the shade). */
    static boolean clearAll() {
        ThemeNotificationListener l = instance;
        if (l == null) return false;
        try {
            l.cancelAllNotifications();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void onListenerConnected() {
        instance = this;
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active != null) {
                // Oldest first so the store ends newest-first.
                for (int i = active.length - 1; i >= 0; i--) {
                    handlePosted(active[i]);
                }
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onListenerDisconnected() {
        if (instance == this) instance = null;
        NotificationStore.clear();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        handlePosted(sbn);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null) NotificationStore.remove(sbn.getKey());
    }

    private void handlePosted(StatusBarNotification sbn) {
        try {
            if (sbn == null || sbn.getNotification() == null) return;
            Notification n = sbn.getNotification();
            // Our own notifications (the quiet foreground-service one)
            // never appear in the panel or on the button badge.
            if (getPackageName().equals(sbn.getPackageName())) return;
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            if ((n.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0) return;

            Bundle extras = n.extras;
            String title = extras == null ? null
                    : extras.getCharSequence(Notification.EXTRA_TITLE) == null
                    ? null
                    : extras.getCharSequence(Notification.EXTRA_TITLE)
                            .toString().trim();
            CharSequence textCs = extras == null ? null
                    : extras.getCharSequence(Notification.EXTRA_TEXT);
            if (textCs == null && extras != null) {
                textCs = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            }
            String text = textCs == null ? "" : textCs.toString().trim();
            if (TextUtils.isEmpty(title) && TextUtils.isEmpty(text)) return;
            if (text.length() > 140) text = text.substring(0, 140) + "…";

            NotificationStore.put(new NotificationStore.Entry(
                    sbn.getKey(),
                    appLabel(sbn.getPackageName()),
                    TextUtils.isEmpty(title) ? appLabel(sbn.getPackageName())
                            : title,
                    text,
                    sbn.getPostTime(),
                    notificationIcon(n, sbn.getPackageName()),
                    n.contentIntent,
                    sbn.isClearable()));
        } catch (Exception ignored) {
            // A malformed notification must never crash the listener.
        }
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(info);
            if (!TextUtils.isEmpty(label)) return label.toString();
        } catch (Exception ignored) {}
        return pkg;
    }

    private Bitmap notificationIcon(Notification n, String pkg) {
        try {
            Drawable drawable = null;
            Icon small = n.getSmallIcon();
            if (small != null) drawable = small.loadDrawable(this);
            if (drawable == null) {
                drawable = getPackageManager().getApplicationIcon(pkg);
            }
            if (drawable == null) return null;
            int size = 96;
            Bitmap bmp = Bitmap.createBitmap(size, size,
                    Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            drawable.setBounds(0, 0, size, size);
            drawable.draw(canvas);
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }
}
