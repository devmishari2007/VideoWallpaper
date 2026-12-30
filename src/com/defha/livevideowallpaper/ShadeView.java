package com.defha.livevideowallpaper;

import android.app.NotificationManager;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.database.ContentObserver;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Themed control panel (3.4; the 3.3 shade, redesigned) — the
 * "famous store apps" method: Android does not let a normal app
 * restyle the system's own shade, status bar or notifications (that
 * needs root or the manufacturer's theme engine), so like Power
 * Shade and friends we draw our own themed panel over the system.
 * Since 3.4 it opens from the round floating button (tap), not by
 * pulling the status bar, so the system shade pull stays untouched.
 *
 * Layout, top to bottom, compact and ordered: small clock/date and a
 * real status summary, every system tile in a grid (data, Wi-Fi,
 * Bluetooth, airplane, torch, rotation, do-not-disturb, settings,
 * battery, saver, location, hotspot, sound, display, security,
 * about) plus brightness and device-volume sliders (both a true
 * 0..100), then a drag handle that folds only the details card —
 * the panel opens fully expanded (3.5) — and below it the real
 * notifications as themed cards with room to breathe.
 *
 * Tiles work as far as Android allows: torch and rotation/brightness
 * directly (the latter with the special WRITE_SETTINGS access);
 * data, Wi-Fi, Bluetooth, airplane and do-not-disturb open the
 * official system panels/settings because direct toggling is blocked
 * on modern Android. Tile colours reflect the real state.
 */
final class ShadeView extends FrameLayout {

    interface Callback {
        void onCloseRequested();
    }

    private final Callback callback;
    private final LinearLayout panel;
    // Static so the tile state survives shade close/reopen.
    private static boolean torchOn = false;
    private static String torchCameraId;
    private float downY;
    private boolean swipeTracking = false;
    /** Details section expanded; the panel opens fully expanded with
     *  every tile visible, the handle folds details only (3.5). */
    private boolean expanded;
    private ScrollView notifScroll;
    private AnimatedSlider brightnessSlider;
    private AnimatedSlider volumeSlider;
    private Icons.IconView volumeIcon;
    private ContentObserver settingsObserver;

    ShadeView(Context context, Callback callback) {
        super(context);
        this.callback = callback;
        setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        addView(panel, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        expanded = Prefs.isPanelExpanded(context);
        rebuild();
    }

    // ---------- show / hide animation ----------

    void animateOpen() {
        panel.setTranslationY(-getHeight() > 0 ? -getHeight() : -2000f);
        panel.post(() -> panel.animate()
                .translationY(0f)
                .setDuration(320)
                .setInterpolator(new DecelerateInterpolator())
                .start());
    }

    void animateClose(Runnable after) {
        panel.animate()
                .translationY(-Math.max(getHeight(), 1))
                .setDuration(260)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(after)
                .start();
    }

    /** Swipe up anywhere on the header/background closes the shade. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downY = event.getY();
                swipeTracking = true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (swipeTracking && downY - event.getY() > dp(140)
                        && event.getY() < dp(200)) {
                    swipeTracking = false;
                    callback.onCloseRequested();
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                swipeTracking = false;
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(event);
    }

    // ---------- content ----------

    void rebuild() {
        int savedScrollY = notifScroll != null
                ? notifScroll.getScrollY() : 0;
        Context c = getContext();
        int theme = Prefs.getNotifTheme(c);
        int transparency = Prefs.getNotifTransparency(c);
        int[] colors = OverlayDrawer.themeColors(theme);
        panel.removeAllViews();
        panel.setBackground(shadeBackground(theme, transparency));
        int pad = dp(18);
        panel.setPadding(pad, OverlayDrawer.statusBarHeight(c) + dp(10),
                pad, dp(14));

        // Compact header: small clock/date + real status + close.
        Date now = new Date();
        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout headerTexts = new LinearLayout(c);
        headerTexts.setOrientation(LinearLayout.VERTICAL);
        headerTexts.setLayoutParams(new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout clockRow = new LinearLayout(c);
        clockRow.setOrientation(LinearLayout.HORIZONTAL);
        clockRow.setGravity(Gravity.CENTER_VERTICAL);
        clockRow.addView(text(new SimpleDateFormat("h:mm",
                Locale.getDefault()).format(now), 30, colors[1], true));
        TextView date = text(new SimpleDateFormat("EEEE، d MMMM",
                new Locale("ar")).format(now), 13, colors[2], false);
        LinearLayout.LayoutParams dateLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        dateLp.setMarginStart(dp(10));
        date.setLayoutParams(dateLp);
        clockRow.addView(date);
        headerTexts.addView(clockRow);
        OverlayDrawer.NetInfo net = OverlayDrawer.netInfo(c);
        int battery = OverlayDrawer.batteryPercent(c);
        StringBuilder status = new StringBuilder();
        status.append(net.wifi ? "واي فاي متصل"
                : net.cellular ? "شبكة جوال"
                : net.connected ? "متصل" : "لا اتصال");
        if (net.bars >= 0) status.append(" • إشارة ")
                .append(net.bars).append("/4");
        if (battery >= 0) status.append("  •  البطارية ").append(battery)
                .append("%");
        headerTexts.addView(text(status.toString(), 12.5f, colors[3],
                false));
        header.addView(headerTexts);
        FrameLayout closeBtn = new FrameLayout(c);
        closeBtn.setContentDescription("إغلاق اللوحة");
        Icons.IconView closeIcon =
                new Icons.IconView(c, Icons.CLOSE, colors[1]);
        FrameLayout.LayoutParams closeIconLp =
                new FrameLayout.LayoutParams(dp(20), dp(20));
        closeIconLp.gravity = Gravity.CENTER;
        closeBtn.addView(closeIcon, closeIconLp);
        GradientDrawable closeBg = new GradientDrawable();
        closeBg.setShape(GradientDrawable.OVAL);
        closeBg.setColor(OverlayDrawer.glassAlpha(
                theme == 0 ? 0xCCFFFFFF : colors[0], transparency));
        if (colors[4] != 0) closeBg.setStroke(Math.max(1, dp(1)),
                colors[4]);
        closeBtn.setBackground(closeBg);
        closeBtn.setLayoutParams(new LinearLayout.LayoutParams(
                dp(40), dp(40)));
        closeBtn.setOnClickListener(v -> callback.onCloseRequested());
        header.addView(closeBtn);
        panel.addView(header);

        // Most important system tiles first, four across.
        LinearLayout tiles = new LinearLayout(c);
        tiles.setOrientation(LinearLayout.VERTICAL);
        tiles.setLayoutParams(lp(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, 14));
        LinearLayout row1 = tileRow();
        row1.addView(tile(Icons.DATA, "البيانات", net.cellular && net.connected,
                v -> {
                    callback.onCloseRequested();
                    openSystemPanel(
                            Settings.Panel.ACTION_INTERNET_CONNECTIVITY,
                            Settings.ACTION_WIRELESS_SETTINGS);
                }));
        row1.addView(tile(Icons.WIFI, "الواي فاي", wifiOn(), v -> {
            callback.onCloseRequested();
            openSystemPanel(Settings.Panel.ACTION_WIFI,
                    Settings.ACTION_WIFI_SETTINGS);
        }));
        row1.addView(tile(Icons.BLUETOOTH, "البلوتوث", bluetoothOn(), v -> {
            callback.onCloseRequested();
            openSettings(Settings.ACTION_BLUETOOTH_SETTINGS);
        }));
        row1.addView(tile(Icons.AIRPLANE, "الطيران", airplaneOn(), v -> {
            callback.onCloseRequested();
            openSettings(Settings.ACTION_AIRPLANE_MODE_SETTINGS);
        }));
        tiles.addView(row1);
        LinearLayout row2 = tileRow();
        row2.addView(tile(Icons.TORCH, "المصباح", torchOn, v -> toggleTorch()));
        row2.addView(tile(Icons.ROTATION, "التدوير", rotationOn(),
                v -> toggleRotation()));
        row2.addView(tile(Icons.DND, "عدم الإزعاج", dndOn(), v -> {
            callback.onCloseRequested();
            openSettings("android.settings.ZEN_MODE_SETTINGS",
                    Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
        }));
        row2.addView(tile(Icons.SETTINGS, "الإعدادات", false, v -> {
            callback.onCloseRequested();
            openSettings(Settings.ACTION_SETTINGS);
        }));
        tiles.addView(row2);
        panel.addView(tiles);

        // Brightness + device volume sliders, both a true 0..100:
        // brightness 0 is the system's minimum, volume 0 is mute.
        panel.addView(sliderCard(theme, transparency, colors, true));
        panel.addView(sliderCard(theme, transparency, colors, false));
        if (!Settings.System.canWrite(c)) {
            Button writeBtn = smallButton(
                    "السماح بتعديل السطوع والتدوير", theme);
            writeBtn.setLayoutParams(lp(LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT, 8));
            writeBtn.setOnClickListener(v -> openWriteSettings());
            panel.addView(writeBtn);
        }

        // Drag handle: pull down for the rest, pull up to fold.
        panel.addView(buildHandle(theme, colors));

        {
            LinearLayout extra = new LinearLayout(c);
            extra.setOrientation(LinearLayout.VERTICAL);
            LinearLayout row3 = tileRow();
            row3.addView(tile(Icons.BATTERY,
                    battery >= 0 ? "البطارية " + battery + "%"
                            : "البطارية",
                    battery >= 0 && battery <= 20, v -> {
                        callback.onCloseRequested();
                        openSettings("android.settings.BATTERY_SETTINGS",
                                Settings.ACTION_SETTINGS);
                    }));
            row3.addView(tile(Icons.BATTERY_SAVER, "التوفير", batterySaverOn(), v -> {
                callback.onCloseRequested();
                openSettings(
                        "android.settings.BATTERY_SAVER_SETTINGS",
                        Settings.ACTION_SETTINGS);
            }));
            row3.addView(tile(Icons.LOCATION, "الموقع", locationOn(), v -> {
                callback.onCloseRequested();
                openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
            }));
            row3.addView(tile(Icons.HOTSPOT, "نقطة اتصال", false, v -> {
                callback.onCloseRequested();
                openSettings("android.settings.TETHER_SETTINGS",
                        Settings.ACTION_WIRELESS_SETTINGS);
            }));
            extra.addView(row3);
            LinearLayout row4 = tileRow();
            row4.addView(tile(Icons.VOLUME, "الصوت", false, v -> {
                callback.onCloseRequested();
                openSettings(Settings.ACTION_SOUND_SETTINGS);
            }));
            row4.addView(tile(Icons.DISPLAY, "العرض", false, v -> {
                callback.onCloseRequested();
                openSettings(Settings.ACTION_DISPLAY_SETTINGS);
            }));
            row4.addView(tile(Icons.SECURITY, "الأمان", false, v -> {
                callback.onCloseRequested();
                openSettings(Settings.ACTION_SECURITY_SETTINGS);
            }));
            row4.addView(tile(Icons.INFO, "حول الهاتف", false, v -> {
                callback.onCloseRequested();
                openSettings(Settings.ACTION_DEVICE_INFO_SETTINGS);
            }));
            extra.addView(row4);

            LinearLayout detail = expanded
                    ? glassCard(theme, transparency) : null;
            if (detail != null) {
            detail.setPadding(dp(14), dp(10), dp(14), dp(10));
            StringBuilder detailText = new StringBuilder();
            detailText.append("الشبكة: ").append(net.wifi ? "واي فاي"
                    : net.cellular ? "بيانات جوال"
                    : net.ethernet ? "إيثرنت"
                    : net.connected ? "متصل" : "لا اتصال");
            if (net.bars >= 0) {
                detailText.append(" • إشارة ").append(net.bars)
                        .append("/4");
            }
            if (battery >= 0) {
                detailText.append("\nالبطارية: ").append(battery)
                        .append("%")
                        .append(batterySaverOn() ? " • التوفير يعمل" : "");
            }
            detailText.append("\nالسطوع: ")
                    .append(currentBrightnessPercent()).append("%")
                    .append(autoBrightnessOn() ? " • تلقائي" : " • يدوي");
            detail.addView(text(detailText.toString(), 13, colors[2],
                    false));
            detail.setLayoutParams(lp(LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT, 10));
            extra.addView(detail);
            }
            panel.addView(extra);
        }

        // Notifications below, with room to breathe.
        LinearLayout notifHeader = new LinearLayout(c);
        notifHeader.setOrientation(LinearLayout.HORIZONTAL);
        notifHeader.setGravity(Gravity.CENTER_VERTICAL);
        notifHeader.setLayoutParams(lp(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, 16));
        TextView notifTitle = text("الإشعارات", 17, colors[1], true);
        notifTitle.setLayoutParams(new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f));
        notifHeader.addView(notifTitle);
        List<NotificationStore.Entry> entries = NotificationStore.snapshot();
        boolean anyClearable = false;
        for (NotificationStore.Entry e : entries) {
            if (e.clearable) { anyClearable = true; break; }
        }
        if (anyClearable) {
            Button clear = smallButton("مسح الكل", theme);
            clear.setOnClickListener(v -> {
                if (ThemeNotificationListener.clearAll()) {
                    NotificationStore.removeClearable();
                    rebuild();
                } else {
                    toast("تعذّر مسح الإشعارات — تأكد أن وصول "
                            + "الإشعارات مفعّل");
                }
            });
            notifHeader.addView(clear);
        }
        panel.addView(notifHeader);

        ScrollView scroll = new ScrollView(c);
        notifScroll = scroll;
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(8), 0, dp(8));
        scroll.addView(list);
        panel.addView(scroll);

        if (!ThemeNotificationListener.isEnabled(c)) {
            LinearLayout card = glassCard(theme, transparency);
            card.setPadding(dp(16), dp(14), dp(16), dp(14));
            card.addView(text("وصول الإشعارات غير مفعّل", 15,
                    colors[1], true));
            TextView explain = text(
                    "فعّله لتظهر إشعاراتك الحقيقية هنا بالثيم. "
                            + "بياناتك في ذاكرة الجهاز فقط.",
                    13, colors[2], false);
            explain.setLayoutParams(lp(LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT, 6));
            card.addView(explain);
            Button enable = smallButton("تفعيل وصول الإشعارات", theme);
            enable.setLayoutParams(lp(LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT, 10));
            enable.setOnClickListener(v -> {
                callback.onCloseRequested();
                openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            });
            card.addView(enable);
            list.addView(card);
        } else if (entries.isEmpty()) {
            TextView empty = text("لا إشعارات جديدة", 15, colors[2],
                    false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(24), 0, dp(24));
            list.addView(empty);
        } else {
            for (NotificationStore.Entry entry : entries) {
                list.addView(notificationCard(entry, theme, transparency,
                        colors));
            }
        }
        if (savedScrollY > 0) {
            scroll.post(() -> scroll.scrollTo(0, savedScrollY));
        }
    }

    /**
     * Drag handle between the tiles and the notifications: pull down
     * to expand the rest (extra tiles + details), pull up to fold.
     * A tap toggles too.
     */
    private View buildHandle(int theme, int[] colors) {
        Context c = getContext();
        LinearLayout handle = new LinearLayout(c);
        handle.setOrientation(LinearLayout.VERTICAL);
        handle.setGravity(Gravity.CENTER);
        handle.setPadding(0, dp(8), 0, dp(2));
        handle.setContentDescription(expanded
                ? "طي التفاصيل" : "إظهار التفاصيل");
        Icons.IconView chevron = new Icons.IconView(c,
                expanded ? Icons.CHEVRON_UP : Icons.CHEVRON_DOWN,
                colors[3]);
        chevron.setLayoutParams(new LinearLayout.LayoutParams(
                dp(22), dp(22)));
        handle.addView(chevron);
        View pill = new View(c);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dp(3));
        pillBg.setColor(colors[3]);
        pill.setBackground(pillBg);
        pill.setLayoutParams(new LinearLayout.LayoutParams(dp(52), dp(5)));
        handle.addView(pill);
        TextView hint = text(expanded
                        ? "اسحب لأعلى لطي التفاصيل"
                        : "اسحب لأسفل لإظهار التفاصيل",
                11.5f, colors[3], false);
        hint.setGravity(Gravity.CENTER);
        hint.setLayoutParams(lp(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, 4));
        handle.addView(hint);
        handle.setLayoutParams(lp(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, 8));
        final float[] startY = new float[1];
        final boolean[] dragged = new boolean[1];
        handle.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startY[0] = event.getRawY();
                    dragged[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dy = event.getRawY() - startY[0];
                    if (Math.abs(dy) > dp(36)) {
                        dragged[0] = true;
                        boolean want = dy > 0;
                        if (want != expanded) {
                            setExpanded(want);
                        }
                        startY[0] = event.getRawY();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (!dragged[0]) {
                        setExpanded(!expanded);
                    }
                    return true;
                default:
                    return true;
            }
        });
        return handle;
    }

    private boolean dndOn() {
        try {
            NotificationManager nm = (NotificationManager) getContext()
                    .getSystemService(Context.NOTIFICATION_SERVICE);
            return nm != null && nm.getCurrentInterruptionFilter()
                    != NotificationManager.INTERRUPTION_FILTER_ALL
                    && nm.getCurrentInterruptionFilter()
                    != NotificationManager.INTERRUPTION_FILTER_UNKNOWN;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean batterySaverOn() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager)
                    getContext().getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isPowerSaveMode();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean locationOn() {
        try {
            android.location.LocationManager lm =
                    (android.location.LocationManager) getContext()
                            .getSystemService(Context.LOCATION_SERVICE);
            return lm != null && lm.isLocationEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean autoBrightnessOn() {
        try {
            return Settings.System.getInt(
                    getContext().getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
        } catch (Exception e) {
            return false;
        }
    }


    private View notificationCard(NotificationStore.Entry entry, int theme,
                                  int transparency, int[] colors) {
        Context c = getContext();
        LinearLayout card = glassCard(theme, transparency);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setLayoutParams(lp(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, 10));

        ImageView icon = new ImageView(c);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(42), dp(42)));
        GradientDrawable tileBg = new GradientDrawable();
        tileBg.setColor(theme == 3 ? 0xFF3D2A6E : 0xFFF2F2F7);
        tileBg.setCornerRadius(dp(12));
        icon.setBackground(tileBg);
        icon.setPadding(dp(6), dp(6), dp(6), dp(6));
        if (entry.icon != null && !entry.icon.isRecycled()) {
            icon.setImageBitmap(entry.icon);
        }
        card.addView(icon);

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        textsLp.setMarginStart(dp(12));
        texts.setLayoutParams(textsLp);
        LinearLayout titleRow = new LinearLayout(c);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(entry.title, 15, colors[1], true);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(title);
        titleRow.addView(text(OverlayDrawer.relativeTime(entry.postTime),
                11, colors[3], false));
        texts.addView(titleRow);
        if (!entry.text.isEmpty()) {
            TextView body = text(entry.text, 13.5f, colors[2], false);
            body.setMaxLines(2);
            body.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(body);
        }
        texts.addView(text(entry.appLabel, 11, colors[3], false));
        card.addView(texts);

        if (entry.clearable) {
            FrameLayout dismiss = new FrameLayout(c);
            dismiss.setContentDescription("إلغاء هذا الإشعار");
            Icons.IconView dismissIcon =
                    new Icons.IconView(c, Icons.CLOSE, colors[3]);
            FrameLayout.LayoutParams dismissIconLp =
                    new FrameLayout.LayoutParams(dp(18), dp(18));
            dismissIconLp.gravity = Gravity.CENTER;
            dismiss.addView(dismissIcon, dismissIconLp);
            dismiss.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(36), dp(36)));
            dismiss.setOnClickListener(v -> {
                ThemeNotificationListener.dismiss(entry.key);
                NotificationStore.remove(entry.key);
                rebuild();
            });
            card.addView(dismiss);
        }

        card.setOnClickListener(v -> {
            boolean opened = false;
            if (entry.contentIntent != null) {
                try {
                    entry.contentIntent.send();
                    opened = true;
                } catch (Exception ignored) {}
            }
            if (opened) callback.onCloseRequested();
        });
        return card;
    }

    private void setExpanded(boolean value) {
        expanded = value;
        Prefs.get(getContext()).edit()
                .putBoolean(Prefs.KEY_PANEL_EXPANDED, value).apply();
        rebuild();
    }

    /** One slider card: brightness (true) or device media volume. */
    private View sliderCard(int theme, int transparency, int[] colors,
                            boolean brightness) {
        Context c = getContext();
        LinearLayout card = glassCard(theme, transparency);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(4), dp(14), dp(4));
        Icons.IconView icon = new Icons.IconView(c,
                brightness ? Icons.BRIGHTNESS
                        : currentVolumePercent() == 0
                                ? Icons.VOLUME_OFF : Icons.VOLUME,
                colors[1]);
        icon.setLayoutParams(new LinearLayout.LayoutParams(
                dp(24), dp(24)));
        card.addView(icon);
        AnimatedSlider slider = new AnimatedSlider(c, 0, 100,
                brightness ? currentBrightnessPercent()
                        : currentVolumePercent(), "%");
        slider.setContentDescription(
                brightness ? "سطوع الشاشة" : "صوت الجهاز");
        slider.setLayoutParams(new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f));
        slider.setListener((value, fromUser) -> {
            if (!fromUser) return;
            if (brightness) {
                setBrightness(value);
            } else {
                setVolumePercent(value);
                icon.setIcon(value == 0
                        ? Icons.VOLUME_OFF : Icons.VOLUME);
            }
        });
        card.addView(slider);
        card.setLayoutParams(lp(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, 10));
        if (brightness) {
            brightnessSlider = slider;
        } else {
            volumeSlider = slider;
            volumeIcon = icon;
        }
        return card;
    }

    private AudioManager audioManager() {
        return (AudioManager) getContext()
                .getSystemService(Context.AUDIO_SERVICE);
    }

    private int currentVolumePercent() {
        try {
            AudioManager am = audioManager();
            if (am == null) return 0;
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            return max <= 0 ? 0
                    : Math.round(cur * 100f / max);
        } catch (Exception e) {
            return 0;
        }
    }

    private void setVolumePercent(int percent) {
        try {
            AudioManager am = audioManager();
            if (am == null) return;
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int target = Math.round(
                    Math.max(0, Math.min(100, percent)) * max / 100f);
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
        } catch (Exception ignored) {}
    }

    /** Reflect external brightness/volume changes while open. */
    void syncSliders() {
        if (brightnessSlider != null) {
            brightnessSlider.setValueSilently(
                    currentBrightnessPercent());
        }
        if (volumeSlider != null) {
            int volume = currentVolumePercent();
            volumeSlider.setValueSilently(volume);
            if (volumeIcon != null) {
                volumeIcon.setIcon(volume == 0
                        ? Icons.VOLUME_OFF : Icons.VOLUME);
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncSliders();
        if (settingsObserver == null) {
            settingsObserver = new ContentObserver(
                    new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange) {
                    syncSliders();
                }
            };
            try {
                getContext().getContentResolver()
                        .registerContentObserver(
                                Settings.System.CONTENT_URI, true,
                                settingsObserver);
            } catch (Exception ignored) {}
        }
    }

    // ---------- quick tiles actions ----------

    private void toggleTorch() {
        try {
            CameraManager cm = (CameraManager) getContext()
                    .getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return;
            if (torchCameraId == null) {
                for (String id : cm.getCameraIdList()) {
                    CameraCharacteristics chars =
                            cm.getCameraCharacteristics(id);
                    Boolean flash = chars.get(
                            CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    if (flash != null && flash) {
                        torchCameraId = id;
                        break;
                    }
                }
            }
            if (torchCameraId == null) {
                toast("هذا الهاتف بلا مصباح فلاش");
                return;
            }
            torchOn = !torchOn;
            cm.setTorchMode(torchCameraId, torchOn);
            rebuild();
        } catch (CameraAccessException | RuntimeException e) {
            torchOn = false;
            toast("تعذّر تشغيل المصباح الآن");
        }
    }

    private boolean rotationOn() {
        try {
            return Settings.System.getInt(getContext().getContentResolver(),
                    Settings.System.ACCELEROMETER_ROTATION, 0) == 1;
        } catch (Exception e) {
            return false;
        }
    }

    private void toggleRotation() {
        Context c = getContext();
        if (!Settings.System.canWrite(c)) {
            toast("اسمح بتعديل إعدادات النظام ليعمل التدوير والسطوع "
                    + "مباشرة من الستارة");
            openWriteSettings();
            return;
        }
        try {
            Settings.System.putInt(c.getContentResolver(),
                    Settings.System.ACCELEROMETER_ROTATION,
                    rotationOn() ? 0 : 1);
            rebuild();
        } catch (Exception e) {
            toast("تعذّر تغيير التدوير التلقائي");
        }
    }

    private int currentBrightnessPercent() {
        try {
            int value = Settings.System.getInt(
                    getContext().getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, 128);
            if (value <= 1) return 0;
            return Math.max(0, Math.min(100,
                    Math.round(value * 100f / 255f)));
        } catch (Exception e) {
            return 50;
        }
    }

    private boolean brightnessPermissionAsked = false;

    private void setBrightness(int percent) {
        Context c = getContext();
        if (!Settings.System.canWrite(c)) {
            if (!brightnessPermissionAsked) {
                brightnessPermissionAsked = true;
                toast("اسمح بتعديل إعدادات النظام ليعمل السطوع "
                        + "مباشرة من الستارة");
                openWriteSettings();
            }
            return;
        }
        try {
            Settings.System.putInt(c.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(c.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS,
                    Math.max(0, Math.min(255,
                            Math.round(percent * 255f / 100f))));
        } catch (Exception ignored) {}
    }

    private void openWriteSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:" + getContext().getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            callback.onCloseRequested();
        } catch (Exception e) {
            openSettings(Settings.ACTION_MANAGE_WRITE_SETTINGS);
        }
    }

    private boolean wifiOn() {
        try {
            WifiManager wm = (WifiManager) getContext()
                    .getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            return wm != null && wm.isWifiEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean bluetoothOn() {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            return adapter != null && adapter.isEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean airplaneOn() {
        try {
            return Settings.Global.getInt(getContext().getContentResolver(),
                    Settings.Global.AIRPLANE_MODE_ON, 0) == 1;
        } catch (Exception e) {
            return false;
        }
    }

    private void openSystemPanel(String panelAction, String fallbackAction) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                Intent intent = new Intent(panelAction);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(intent);
                return;
            } catch (Exception ignored) {}
        }
        openSettings(fallbackAction);
    }

    private void openSettings(String action, String fallbackAction) {
        try {
            Intent intent = new Intent(action);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
        } catch (Exception e) {
            openSettings(fallbackAction);
        }
    }

    private void openSettings(String action) {
        try {
            Intent intent = new Intent(action);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
        } catch (Exception e) {
            toast("تعذّر فتح هذه الشاشة على هذا الهاتف");
        }
    }

    // ---------- small building blocks ----------

    private LinearLayout tileRow() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(lp(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, 10));
        return row;
    }

    private View tile(int icon, String label, boolean active,
                      OnClickListener click) {
        Context c = getContext();
        int theme = Prefs.getNotifTheme(c);
        int[] colors = OverlayDrawer.themeColors(theme);
        LinearLayout tile = new LinearLayout(c);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(4), dp(11), dp(4), dp(9));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(24));
        if (active) {
            bg.setColor(theme == 3 ? 0xFF7D5CFF : 0xFF007AFF);
        } else {
            bg.setColor(OverlayDrawer.glassAlpha(
                    theme == 0 ? 0xCCFFFFFF : colors[0],
                    Prefs.getNotifTransparency(c)));
            if (colors[4] != 0) {
                bg.setStroke(Math.max(1, dp(1)), colors[4]);
            }
        }
        tile.setBackground(bg);
        LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        tileLp.setMarginStart(dp(4));
        tileLp.setMarginEnd(dp(4));
        tile.setLayoutParams(tileLp);
        Icons.IconView iconView = new Icons.IconView(c, icon,
                active ? Color.WHITE : colors[1]);
        iconView.setLayoutParams(new LinearLayout.LayoutParams(
                dp(27), dp(27)));
        tile.addView(iconView);
        TextView labelText = text(label, 11.5f,
                active ? Color.WHITE : colors[1], true);
        labelText.setGravity(Gravity.CENTER);
        labelText.setLayoutParams(lp(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, 6));
        tile.addView(labelText);
        tile.setContentDescription(label + (active ? "، مفعّل" : ""));
        tile.setFocusable(true);
        tile.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(0.95f).scaleY(0.95f)
                            .setDuration(90).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f)
                            .setDuration(120).start();
                    break;
                default:
                    break;
            }
            return false;
        });
        tile.setOnClickListener(click);
        return tile;
    }

    private LinearLayout glassCard(int theme, int transparency) {
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg;
        switch (theme) {
            case 1:
                bg = rounded(OverlayDrawer.glassAlpha(0xE61C1C1E,
                        transparency), 20);
                break;
            case 2:
                bg = new GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{
                                OverlayDrawer.glassAlpha(0xF234C759,
                                        transparency),
                                OverlayDrawer.glassAlpha(0xF20A84FF,
                                        transparency)});
                bg.setCornerRadius(dp(20));
                break;
            case 3:
                bg = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{
                                OverlayDrawer.glassAlpha(0xCC2A1B4D,
                                        transparency),
                                OverlayDrawer.glassAlpha(0xCC141428,
                                        transparency)});
                bg.setCornerRadius(dp(20));
                bg.setStroke(Math.max(1, dp(1)), 0xFF7D5CFF);
                break;
            default:
                bg = rounded(OverlayDrawer.glassAlpha(0xE6FFFFFF,
                        transparency), 20);
                break;
        }
        card.setBackground(bg);
        return card;
    }

    private GradientDrawable shadeBackground(int theme, int transparency) {
        GradientDrawable bg;
        switch (theme) {
            case 1:
                bg = new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{OverlayDrawer.coverAlpha(0xF21C1C1E,
                                transparency),
                                OverlayDrawer.coverAlpha(0xF2000000,
                                        transparency)});
                break;
            case 2:
                bg = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{OverlayDrawer.coverAlpha(0xF20A84FF,
                                transparency),
                                OverlayDrawer.coverAlpha(0xF25E5CE6,
                                        transparency),
                                OverlayDrawer.coverAlpha(0xF2BF5AF2,
                                        transparency)});
                break;
            case 3:
                bg = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{OverlayDrawer.coverAlpha(0xF22A1B4D,
                                transparency),
                                OverlayDrawer.coverAlpha(0xF20D0D1F,
                                        transparency)});
                break;
            default:
                bg = new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{OverlayDrawer.coverAlpha(0xF2EAF3FF,
                                transparency),
                                OverlayDrawer.coverAlpha(0xF2DCE9FF,
                                        transparency)});
                break;
        }
        return bg;
    }

    private Button smallButton(String label, int theme) {
        Button button = new Button(getContext());
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        int[] colors = OverlayDrawer.themeColors(theme);
        button.setTextColor(theme == 0 ? 0xFF007AFF : colors[1]);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        bg.setColor(OverlayDrawer.glassAlpha(
                theme == 0 ? 0xE6FFFFFF : colors[0],
                Prefs.getNotifTransparency(getContext())));
        if (colors[4] != 0) bg.setStroke(Math.max(1, dp(1)), colors[4]);
        button.setBackground(bg);
        button.setPadding(dp(16), dp(8), dp(16), dp(8));
        return button;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private TextView text(String s, float sizeSp, int color, boolean bold) {
        TextView tv = new TextView(getContext());
        tv.setText(s);
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int topMarginDp) {
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(w, h);
        params.topMargin = dp(topMarginDp);
        return params;
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String message) {
        Toast.makeText(getContext(), message, Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (settingsObserver != null) {
            try {
                getContext().getContentResolver()
                        .unregisterContentObserver(settingsObserver);
            } catch (Exception ignored) {}
            settingsObserver = null;
        }
        super.onDetachedFromWindow();
    }
}
