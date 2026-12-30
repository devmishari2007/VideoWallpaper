package com.defha.livevideowallpaper;

import android.app.PendingIntent;
import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;

/**
 * In-memory-only store of the latest notifications, fed by
 * {@link ThemeNotificationListener} and read by the themed status bar
 * (icons) and the full themed notification shade (3.3). The old
 * lock-screen notification cards were removed in 3.3 at the user's
 * request; nothing is drawn over the lock wallpaper anymore.
 *
 * Privacy: entries live only in this process's memory. Nothing is
 * written to disk, nothing leaves the device, and only what is needed
 * to draw the shade is kept (app label/icon, title, short text, time,
 * and the notification's own tap PendingIntent). When the listener is
 * disabled in system settings the store is cleared.
 */
final class NotificationStore {

    static final class Entry {
        final String key;
        final String appLabel;
        final String title;
        final String text;
        final long postTime;
        final Bitmap icon; // small, may be null
        final PendingIntent contentIntent; // tap target, may be null
        final boolean clearable;

        Entry(String key, String appLabel, String title, String text,
              long postTime, Bitmap icon, PendingIntent contentIntent,
              boolean clearable) {
            this.key = key;
            this.appLabel = appLabel;
            this.title = title;
            this.text = text;
            this.postTime = postTime;
            this.icon = icon;
            this.contentIntent = contentIntent;
            this.clearable = clearable;
        }
    }

    interface Listener {
        void onNotificationsChanged();
    }

    private static final int MAX_ENTRIES = 30;
    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static final List<Listener> LISTENERS = new ArrayList<>();
    private static int version = 0;

    private NotificationStore() {}

    static synchronized void addListener(Listener listener) {
        if (listener != null && !LISTENERS.contains(listener)) {
            LISTENERS.add(listener);
        }
    }

    static synchronized void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    static synchronized List<Entry> snapshot() {
        return new ArrayList<>(ENTRIES);
    }

    static synchronized int version() {
        return version;
    }

    static synchronized int size() {
        return ENTRIES.size();
    }

    static void put(Entry entry) {
        List<Listener> listeners;
        synchronized (NotificationStore.class) {
            ENTRIES.removeIf(e -> e.key.equals(entry.key));
            ENTRIES.add(0, entry);
            while (ENTRIES.size() > MAX_ENTRIES) {
                ENTRIES.remove(ENTRIES.size() - 1);
            }
            version++;
            listeners = new ArrayList<>(LISTENERS);
        }
        for (Listener l : listeners) l.onNotificationsChanged();
    }

    static void remove(String key) {
        List<Listener> listeners;
        synchronized (NotificationStore.class) {
            boolean changed = ENTRIES.removeIf(e -> e.key.equals(key));
            if (!changed) return;
            version++;
            listeners = new ArrayList<>(LISTENERS);
        }
        for (Listener l : listeners) l.onNotificationsChanged();
    }

    /** Remove only clearable entries (shade "مسح الكل"). */
    static void removeClearable() {
        List<Listener> listeners;
        synchronized (NotificationStore.class) {
            boolean changed = ENTRIES.removeIf(e -> e.clearable);
            if (!changed) return;
            version++;
            listeners = new ArrayList<>(LISTENERS);
        }
        for (Listener l : listeners) l.onNotificationsChanged();
    }

    static void clear() {
        List<Listener> listeners;
        synchronized (NotificationStore.class) {
            if (ENTRIES.isEmpty()) return;
            ENTRIES.clear();
            version++;
            listeners = new ArrayList<>(LISTENERS);
        }
        for (Listener l : listeners) l.onNotificationsChanged();
    }
}
