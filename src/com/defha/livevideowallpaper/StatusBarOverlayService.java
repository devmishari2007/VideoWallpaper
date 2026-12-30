package com.defha.livevideowallpaper;

import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.graphics.drawable.GradientDrawable;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Optional themed overlays (3.4): floating status bar, round floating
 * button, and the control panel (themed shade) it opens.
 *
 * Android does not let any app restyle the system status bar or its
 * shade (that needs root or the manufacturer's theme engine), so like
 * the famous store apps this service draws its own themed pieces over
 * the system with the "draw over other apps" permission:
 *  - a themed bar over the system status bar (never touchable, so the
 *    system shade pull still passes through — since 3.4 the panel is
 *    opened from the floating button, not by pulling the bar);
 *  - a draggable round floating button (snaps to the nearest edge,
 *    remembers its place, fades when idle, long-press hides it until
 *    shown again from Themes) whose tap opens/closes the panel;
 *  - the full themed control panel (ShadeView): quick tiles on top,
 *    a drag handle that expands extra tiles/details, and the real
 *    notifications below with room to breathe.
 *
 * Honest limits (also in the UI/README): drawing OVER the system, not
 * modifying it; overlays may not appear on the lock screen on some
 * phones and can cover full-screen apps — every piece has its own
 * switch in Themes and stops immediately.
 */
public class StatusBarOverlayService extends Service
        implements SharedPreferences.OnSharedPreferenceChangeListener {

    private static final String CHANNEL_ID = "overlay_quiet";
    private static final int NOTIFICATION_ID = 3201;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private WindowManager windowManager;
    private View barView;
    private WindowManager.LayoutParams barParams;
    private ShadeView shadeView;
    private View floatMenuView;
    private long lastShadeMinute = -1;
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean receiverRegistered = false;

    // Floating button state.
    private FrameLayout floatView;
    private TextView floatBadge;
    private WindowManager.LayoutParams floatParams;
    private float downRawX, downRawY;
    private int downParamX, downParamY;
    private boolean floatDragging = false;
    private boolean floatLongPressed = false;
    private final Runnable longPressRunnable = this::showFloatMenu;
    private final Runnable idleRunnable = () -> {
        if (floatView != null) {
            floatView.animate().alpha(floatBaseAlpha() * 0.55f)
                    .scaleX(0.88f).scaleY(0.88f)
                    .setDuration(450).start();
        }
    };

    private final NotificationStore.Listener notificationListener =
            () -> handler.post(() -> {
                updateFloatBadge();
                refreshShade();
            });

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };

    /** Refresh clock/battery at least every 20s while running. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            handler.postDelayed(this, 20_000L);
        }
    };

    static boolean canDraw(Context c) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
    }

    private static boolean anyEnabled(Context c) {
        return Prefs.isStatusBarOverlayOn(c) || Prefs.isShadeOn(c)
                || Prefs.isFloatButtonOn(c);
    }

    /** Start if the user enabled bar/panel/button and granted overlay. */
    static void startIfEnabled(Context c) {
        if (!anyEnabled(c) || !canDraw(c)) return;
        try {
            Intent intent = new Intent(c, StatusBarOverlayService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                c.startForegroundService(intent);
            } else {
                c.startService(intent);
            }
        } catch (Exception ignored) {
            // Background-start restrictions on some OEMs; the switches
            // in Themes can start it again from the foreground.
        }
    }

    static void stop(Context c) {
        try {
            c.stopService(new Intent(c, StatusBarOverlayService.class));
        } catch (Exception ignored) {}
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!anyEnabled(this) || !canDraw(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startAsForeground();
        syncOverlays();
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 20_000L);
        return START_STICKY;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        Prefs.get(this).registerOnSharedPreferenceChangeListener(this);
        NotificationStore.addListener(notificationListener);
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_TIME_TICK);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(stateReceiver, filter,
                        Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(stateReceiver, filter);
            }
            receiverRegistered = true;
        } catch (Exception ignored) {}
        registerNetworkCallback();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(tick);
        handler.removeCallbacks(idleRunnable);
        handler.removeCallbacks(longPressRunnable);
        NotificationStore.removeListener(notificationListener);
        Prefs.get(this).unregisterOnSharedPreferenceChangeListener(this);
        if (receiverRegistered) {
            try { unregisterReceiver(stateReceiver); }
            catch (Exception ignored) {}
            receiverRegistered = false;
        }
        unregisterNetworkCallback();
        removeFloatMenu();
        removeShade(false);
        removeFloatButton();
        removeBar();
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (barView != null && barParams != null && windowManager != null) {
            barParams.height = OverlayDrawer.statusBarHeight(this);
            try {
                windowManager.updateViewLayout(barView, barParams);
            } catch (Exception ignored) {}
        }
        clampFloatToScreen(true);
        removeFloatMenu();
        if (shadeView != null) shadeView.rebuild();
        refresh();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
        if (key == null) return;
        if (Prefs.KEY_STATUS_BAR_OVERLAY.equals(key)
                || Prefs.KEY_SHADE.equals(key)
                || Prefs.KEY_FLOAT_BUTTON.equals(key)
                || Prefs.KEY_FLOAT_HIDDEN.equals(key)) {
            if (!anyEnabled(this)) {
                stopSelf();
                return;
            }
            syncOverlays();
            if (!Prefs.isShadeOn(this) && !Prefs.isFloatButtonOn(this)) {
                removeShade(true);
            }
            return;
        }
        if (Prefs.KEY_NOTIF_THEME.equals(key)
                || Prefs.KEY_NOTIF_TRANSPARENCY.equals(key)) {
            refresh();
            styleFloatButton();
            if (shadeView != null) shadeView.rebuild();
            return;
        }
        if (Prefs.KEY_FLOAT_TRANSPARENCY.equals(key)
                || Prefs.KEY_FLOAT_ICON.equals(key)) {
            styleFloatButton();
            wakeFloat();
            return;
        }
        if (Prefs.KEY_FLOAT_SIZE.equals(key)) {
            resizeFloatButton();
        }
    }

    /** Show/hide bar and floating button to match the switches. */
    private void syncOverlays() {
        if (Prefs.isStatusBarOverlayOn(this)) {
            showBar();
        } else {
            removeBar();
        }
        if (Prefs.isFloatButtonOn(this)
                && !Prefs.isFloatButtonHidden(this)) {
            showFloatButton();
        } else {
            removeFloatButton();
        }
        refresh();
    }

    private void startAsForeground() {
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && nm != null) {
                // Quietest channel Android allows for a foreground
                // service: no sound, no badge, collapsed in the shade.
                // A fresh id because channel importance cannot be
                // lowered after creation on the user's device.
                nm.deleteNotificationChannel("status_bar_overlay");
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID, "الزر العائم",
                        NotificationManager.IMPORTANCE_MIN);
                channel.setDescription(
                        "يبقي الزر العائم ولوحة التحكم ظاهرين");
                channel.setShowBadge(false);
                channel.setSound(null, null);
                channel.enableLights(false);
                channel.enableVibration(false);
                nm.createNotificationChannel(channel);
            }
            Intent open = new Intent(this, MainActivity.class);
            PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL_ID)
                    : new Notification.Builder(this);
            Notification notification = builder
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("الزر العائم يعمل")
                    .setContentIntent(pending)
                    .setOngoing(true)
                    .setShowWhen(false)
                    .setCategory(Notification.CATEGORY_SERVICE)
                    .setVisibility(Notification.VISIBILITY_SECRET)
                    .build();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (Exception ignored) {
            // If foreground promotion fails the overlays may still show
            // while the process lives; never crash over it.
        }
    }

    // ---------- Themed status bar (never touchable since 3.4) ----------

    private void showBar() {
        if (barView != null) {
            refresh();
            return;
        }
        if (windowManager == null || !canDraw(this)) return;
        barView = new View(this) {
            @Override protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                OverlayDrawer.drawFloatingStatusBar(
                        StatusBarOverlayService.this, canvas,
                        getWidth(), getHeight());
            }
        };
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        barParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                OverlayDrawer.statusBarHeight(this),
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        barParams.gravity = Gravity.TOP | Gravity.START;
        barParams.x = 0;
        barParams.y = 0;
        try {
            windowManager.addView(barView, barParams);
        } catch (Exception e) {
            barView = null;
            barParams = null;
        }
    }

    private void removeBar() {
        if (barView != null && windowManager != null) {
            try { windowManager.removeView(barView); }
            catch (Exception ignored) {}
        }
        barView = null;
        barParams = null;
    }

    // ---------- Floating round button (3.4) ----------

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private int screenW() {
        return getResources().getDisplayMetrics().widthPixels;
    }

    private int screenH() {
        return getResources().getDisplayMetrics().heightPixels;
    }

    private void showFloatButton() {
        if (floatView != null) {
            styleFloatButton();
            updateFloatBadge();
            return;
        }
        if (windowManager == null || !canDraw(this)) return;
        int size = dp(Prefs.getFloatSizeDp(this));
        floatView = new FrameLayout(this);
        floatView.setContentDescription("زر لوحة التحكم");
        Icons.IconView icon = new Icons.IconView(this,
                floatIconGlyph(), floatIconColor());
        icon.setTag("icon");
        int iconPad = Math.round(size * 0.24f);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT);
        iconLp.setMargins(iconPad, iconPad, iconPad, iconPad);
        floatView.addView(icon, iconLp);
        floatBadge = new TextView(this);
        floatBadge.setTextSize(10);
        floatBadge.setTypeface(Typeface.DEFAULT_BOLD);
        floatBadge.setTextColor(Color.WHITE);
        floatBadge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(0xFFFF3B30);
        floatBadge.setBackground(badgeBg);
        FrameLayout.LayoutParams badgeLp =
                new FrameLayout.LayoutParams(dp(20), dp(20));
        badgeLp.gravity = Gravity.TOP | Gravity.END;
        floatView.addView(floatBadge, badgeLp);
        floatView.setElevation(dp(6));

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        floatParams = new WindowManager.LayoutParams(size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        floatParams.gravity = Gravity.TOP | Gravity.START;
        SharedPreferences sp = Prefs.get(this);
        int savedX = sp.getInt(Prefs.KEY_FLOAT_X, -1);
        int savedY = sp.getInt(Prefs.KEY_FLOAT_Y, -1);
        floatParams.x = savedX >= 0 ? savedX : screenW() - size - dp(10);
        floatParams.y = savedY >= 0 ? savedY
                : Math.round(screenH() * 0.42f);
        clampFloatParams();
        floatView.setOnTouchListener(this::onFloatTouch);
        try {
            windowManager.addView(floatView, floatParams);
        } catch (Exception e) {
            floatView = null;
            floatParams = null;
            return;
        }
        styleFloatButton();
        updateFloatBadge();
        wakeFloat();
    }

    private float floatBaseAlpha() {
        // Transparency slider: 0% opaque, 100% leaves 25% visibility
        // so the button can always still be found and tapped.
        return 1f - Prefs.getFloatTransparency(this) / 100f * 0.75f;
    }

    private int floatIconGlyph() {
        switch (Prefs.getFloatIcon(this)) {
            case 1: return Icons.GRID;
            case 2: return Icons.STAR;
            case 3: return Icons.DOT;
            default: return Icons.SLIDERS;
        }
    }

    private int floatIconColor() {
        return Prefs.getNotifTheme(this) == 0
                ? 0xFF007AFF : Color.WHITE;
    }

    private void resizeFloatButton() {
        if (floatView == null || floatParams == null) return;
        int size = dp(Prefs.getFloatSizeDp(this));
        floatParams.width = size;
        floatParams.height = size;
        View icon = floatView.findViewWithTag("icon");
        if (icon != null && icon.getLayoutParams()
                instanceof FrameLayout.LayoutParams) {
            int pad = Math.round(size * 0.24f);
            ((FrameLayout.LayoutParams) icon.getLayoutParams())
                    .setMargins(pad, pad, pad, pad);
            icon.requestLayout();
        }
        clampFloatParams();
        updateFloatLayout();
        saveFloatPosition();
    }

    private void styleFloatButton() {
        if (floatView == null) return;
        floatView.setAlpha(floatBaseAlpha());
        View icon = floatView.findViewWithTag("icon");
        if (icon instanceof Icons.IconView) {
            ((Icons.IconView) icon).setIcon(floatIconGlyph());
            ((Icons.IconView) icon).setColor(floatIconColor());
        }
        int theme = Prefs.getNotifTheme(this);
        int transparency = Prefs.getNotifTransparency(this);
        GradientDrawable bg;
        switch (theme) {
            case 1:
                bg = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{OverlayDrawer.coverAlpha(0xF22C2C2E,
                                transparency),
                                OverlayDrawer.coverAlpha(0xF2000000,
                                        transparency)});
                break;
            case 2:
                bg = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{OverlayDrawer.coverAlpha(0xF20A84FF,
                                transparency),
                                OverlayDrawer.coverAlpha(0xF2BF5AF2,
                                        transparency)});
                break;
            case 3:
                bg = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{OverlayDrawer.coverAlpha(0xF23D2A6E,
                                transparency),
                                OverlayDrawer.coverAlpha(0xF2141428,
                                        transparency)});
                bg.setStroke(Math.max(1, dp(1)), 0xFF7D5CFF);
                break;
            default:
                bg = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{OverlayDrawer.coverAlpha(0xF2FFFFFF,
                                transparency),
                                OverlayDrawer.coverAlpha(0xF2DCE9FF,
                                        transparency)});
                bg.setStroke(Math.max(1, dp(1)), 0xFFD6E4F5);
                break;
        }
        bg.setShape(GradientDrawable.OVAL);
        floatView.setBackground(bg);
    }

    private void updateFloatBadge() {
        if (floatBadge == null) return;
        int count = NotificationStore.size();
        floatBadge.setText(count > 9 ? "9+" : String.valueOf(count));
        floatBadge.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
    }

    private void wakeFloat() {
        if (floatView == null) return;
        handler.removeCallbacks(idleRunnable);
        floatView.animate().alpha(floatBaseAlpha())
                .scaleX(1f).scaleY(1f)
                .setDuration(200).start();
        handler.postDelayed(idleRunnable, 4000L);
    }

    private boolean onFloatTouch(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                downParamX = floatParams.x;
                downParamY = floatParams.y;
                floatDragging = false;
                floatLongPressed = false;
                wakeFloat();
                handler.removeCallbacks(longPressRunnable);
                handler.postDelayed(longPressRunnable, 650L);
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = event.getRawX() - downRawX;
                float dy = event.getRawY() - downRawY;
                if (!floatDragging
                        && Math.hypot(dx, dy) > dp(8)) {
                    floatDragging = true;
                    handler.removeCallbacks(longPressRunnable);
                }
                if (floatDragging) {
                    floatParams.x = downParamX + Math.round(dx);
                    floatParams.y = downParamY + Math.round(dy);
                    clampFloatParams();
                    updateFloatLayout();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(longPressRunnable);
                if (floatLongPressed) {
                    // Already hidden; nothing more to do.
                } else if (floatDragging) {
                    snapFloatToEdge();
                } else if (event.getActionMasked()
                        == MotionEvent.ACTION_UP) {
                    toggleShade();
                }
                floatDragging = false;
                wakeFloat();
                return true;
            default:
                return true;
        }
    }

    private void clampFloatParams() {
        if (floatParams == null) return;
        int size = dp(Prefs.getFloatSizeDp(this));
        floatParams.x = Math.max(0, Math.min(screenW() - size,
                floatParams.x));
        floatParams.y = Math.max(0, Math.min(screenH() - size,
                floatParams.y));
    }

    private void clampFloatToScreen(boolean save) {
        if (floatView == null || floatParams == null) return;
        clampFloatParams();
        updateFloatLayout();
        if (save) saveFloatPosition();
    }

    private void updateFloatLayout() {
        if (floatView == null || floatParams == null
                || windowManager == null) return;
        try {
            windowManager.updateViewLayout(floatView, floatParams);
        } catch (Exception ignored) {}
    }

    /** Glide to the nearest screen edge and remember the place. */
    private void snapFloatToEdge() {
        if (floatParams == null) return;
        int size = dp(Prefs.getFloatSizeDp(this));
        int targetX = floatParams.x + size / 2 < screenW() / 2
                ? dp(6) : screenW() - size - dp(6);
        ValueAnimator animator = ValueAnimator.ofInt(
                floatParams.x, targetX);
        animator.setDuration(220);
        animator.addUpdateListener(a -> {
            floatParams.x = (Integer) a.getAnimatedValue();
            updateFloatLayout();
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                saveFloatPosition();
            }
        });
        animator.start();
        saveFloatPosition();
    }

    private void saveFloatPosition() {
        if (floatParams == null) return;
        Prefs.get(this).edit()
                .putInt(Prefs.KEY_FLOAT_X, floatParams.x)
                .putInt(Prefs.KEY_FLOAT_Y, floatParams.y)
                .apply();
    }

    /**
     * Long-press opens a small menu (hide for now / open the app /
     * button settings) instead of hiding with no explanation (3.5).
     */
    private void showFloatMenu() {
        floatLongPressed = true;
        saveFloatPosition();
        vibrateTick(24);
        if (windowManager == null || floatMenuView != null) return;
        FrameLayout catcher = new FrameLayout(this);
        catcher.setOnClickListener(v -> removeFloatMenu());

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setCornerRadius(dp(20));
        int theme = Prefs.getNotifTheme(this);
        int[] colors = OverlayDrawer.themeColors(theme);
        cardBg.setColor(OverlayDrawer.coverAlpha(
                theme == 0 ? 0xF8FFFFFF : colors[0],
                Prefs.getNotifTransparency(this)));
        if (colors[4] != 0) {
            cardBg.setStroke(Math.max(1, dp(1)), colors[4]);
        }
        card.setBackground(cardBg);
        card.setElevation(dp(8));
        card.addView(menuRow(Icons.EYE_OFF, "إخفاء مؤقتًا", colors, () -> {
            removeFloatMenu();
            Prefs.get(this).edit()
                    .putBoolean(Prefs.KEY_FLOAT_HIDDEN, true).apply();
            removeShade(true);
            Toast.makeText(this,
                    "أُخفي الزر — أظهره من الثيمات في التطبيق",
                    Toast.LENGTH_SHORT).show();
        }));
        card.addView(menuRow(Icons.GRID, "فتح التطبيق", colors, () -> {
            removeFloatMenu();
            openApp(false);
        }));
        card.addView(menuRow(Icons.SLIDERS, "إعدادات الزر", colors, () -> {
            removeFloatMenu();
            openApp(true);
        }));

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                dp(210), FrameLayout.LayoutParams.WRAP_CONTENT);
        int size = dp(Prefs.getFloatSizeDp(this));
        boolean nearLeft = floatParams != null
                && floatParams.x + size / 2 < screenW() / 2;
        cardLp.gravity = Gravity.TOP
                | (nearLeft ? Gravity.START : Gravity.END);
        cardLp.setMargins(dp(10),
                floatParams != null
                        ? Math.max(dp(10), Math.min(
                                floatParams.y + size + dp(8),
                                screenH() - dp(220)))
                        : dp(80),
                dp(10), dp(10));
        catcher.addView(card, cardLp);

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams params =
                new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        type,
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams
                                        .FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        try {
            windowManager.addView(catcher, params);
            floatMenuView = catcher;
        } catch (Exception e) {
            floatMenuView = null;
        }
    }

    private View menuRow(int icon, String label, int[] colors,
                         Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(11), dp(12), dp(11));
        row.setContentDescription(label);
        Icons.IconView iconView = new Icons.IconView(this, icon,
                colors[1]);
        iconView.setLayoutParams(new LinearLayout.LayoutParams(
                dp(22), dp(22)));
        row.addView(iconView);
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextSize(15);
        text.setTextColor(colors[1]);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textLp.setMarginStart(dp(12));
        text.setLayoutParams(textLp);
        row.addView(text);
        row.setOnClickListener(v -> action.run());
        return row;
    }

    private void removeFloatMenu() {
        if (floatMenuView != null && windowManager != null) {
            try { windowManager.removeView(floatMenuView); }
            catch (Exception ignored) {}
        }
        floatMenuView = null;
    }

    private void openApp(boolean buttonSettings) {
        try {
            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            if (buttonSettings) {
                intent.putExtra("open_themes", true);
            }
            startActivity(intent);
            removeShade(true);
        } catch (Exception ignored) {}
    }

    private void vibrateTick(long millis) {
        if (!Prefs.isFloatVibrateOn(this)) return;
        try {
            Vibrator vibrator = (Vibrator)
                    getSystemService(VIBRATOR_SERVICE);
            if (vibrator == null || !vibrator.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(VibrationEffect.createOneShot(
                        millis, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(millis);
            }
        } catch (Exception ignored) {}
    }

    private void removeFloatButton() {
        removeFloatMenu();
        handler.removeCallbacks(idleRunnable);
        handler.removeCallbacks(longPressRunnable);
        if (floatView != null && windowManager != null) {
            try { windowManager.removeView(floatView); }
            catch (Exception ignored) {}
        }
        floatView = null;
        floatBadge = null;
        floatParams = null;
    }

    /** Keep the button tappable above the open panel. */
    private void bringFloatToFront() {
        if (floatView == null || floatParams == null
                || windowManager == null) return;
        try {
            windowManager.removeView(floatView);
            windowManager.addView(floatView, floatParams);
            wakeFloat();
        } catch (Exception ignored) {}
    }

    // ---------- Control panel (themed shade) ----------

    private void toggleShade() {
        if (shadeView != null) {
            vibrateTick(12);
            removeShade(true);
        } else {
            vibrateTick(18);
            showShade();
        }
    }

    private void showShade() {
        if (windowManager == null || !canDraw(this)) return;
        if (shadeView != null) {
            shadeView.rebuild();
            return;
        }
        shadeView = new ShadeView(this, () -> removeShade(true));
        shadeView.setFocusable(true);
        shadeView.setFocusableInTouchMode(true);
        shadeView.setOnKeyListener((view, keyCode, event) -> {
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK
                    && event.getAction()
                            == android.view.KeyEvent.ACTION_UP) {
                removeShade(true);
                return true;
            }
            return false;
        });
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams params =
                new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        type,
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        try {
            windowManager.addView(shadeView, params);
            shadeView.requestFocus();
            lastShadeMinute = System.currentTimeMillis() / 60_000L;
            shadeView.animateOpen();
            bringFloatToFront();
        } catch (Exception e) {
            shadeView = null;
        }
    }

    private void removeShade(boolean animate) {
        if (shadeView == null) return;
        ShadeView view = shadeView;
        shadeView = null;
        Runnable remove = () -> {
            if (windowManager != null) {
                try { windowManager.removeView(view); }
                catch (Exception ignored) {}
            }
        };
        if (animate) {
            view.animateClose(remove);
        } else {
            remove.run();
        }
    }

    private void refresh() {
        if (barView != null) barView.invalidate();
        if (shadeView != null) {
            shadeView.syncSliders();
            long minute = System.currentTimeMillis() / 60_000L;
            if (minute != lastShadeMinute) {
                lastShadeMinute = minute;
                shadeView.rebuild();
            }
        }
    }

    /** Notification changes rebuild the open panel immediately. */
    private void refreshShade() {
        refresh();
        if (shadeView != null) shadeView.rebuild();
    }

    private void registerNetworkCallback() {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return;
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    handler.post(StatusBarOverlayService.this::refresh);
                }

                @Override public void onLost(Network network) {
                    handler.post(StatusBarOverlayService.this::refresh);
                }

                @Override public void onCapabilitiesChanged(
                        Network network, NetworkCapabilities caps) {
                    handler.post(StatusBarOverlayService.this::refresh);
                }
            };
            cm.registerNetworkCallback(new NetworkRequest.Builder().build(),
                    networkCallback);
        } catch (Exception ignored) {
            networkCallback = null;
        }
    }

    private void unregisterNetworkCallback() {
        if (networkCallback == null) return;
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    getSystemService(CONNECTIVITY_SERVICE);
            if (cm != null) cm.unregisterNetworkCallback(networkCallback);
        } catch (Exception ignored) {}
        networkCallback = null;
    }
}
