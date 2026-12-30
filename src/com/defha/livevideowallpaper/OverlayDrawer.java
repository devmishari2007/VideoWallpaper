package com.defha.livevideowallpaper;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.text.TextPaint;
import android.text.TextUtils;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Draws the themed overlay that sits on top of the live wallpaper:
 * an optional themed status row (time, signal/wifi shapes, battery)
 * and, on the lock slot, an optional themed clock/date (3.3, replacing
 * the removed lock-screen notification cards). Also draws the floating
 * themed status bar and exposes theme helpers for the full themed
 * notification shade (ShadeView).
 *
 * Honest limits, also explained in the app: Android does not let a
 * normal app hide or restyle the system status bar, its shade, or the
 * system's own notifications — that needs root or the manufacturer's
 * theme engine. Like the famous store apps, we draw our own themed
 * surfaces over the system instead.
 */
final class OverlayDrawer {

    /** Card glass transparency 0..100, set at the start of build(). */
    private static int glassTransparency = 0;

    private OverlayDrawer() {}

    /**
     * Scale a background colour's alpha by the glass transparency
     * slider: 0% keeps the designed alpha, 100% leaves only a faint
     * glass (15% of the designed alpha) so text stays readable.
     */
    static int glassAlpha(int argb, int transparencyPercent) {
        int pct = Math.max(0, Math.min(100, transparencyPercent));
        int alpha = Color.alpha(argb);
        int scaled = Math.round(alpha * (1f - pct / 100f * 0.85f));
        return Color.argb(scaled, Color.red(argb), Color.green(argb),
                Color.blue(argb));
    }

    /** Cache key: rebuild the overlay bitmap only when this changes. */
    static String cacheKey(Context c, String slot, int w, int h) {
        boolean statusRow = Prefs.isStatusRowOn(c);
        boolean lockClock = Prefs.SLOT_LOCK.equals(slot)
                && Prefs.isLockClockOn(c);
        if (!statusRow && !lockClock) return null;
        long minute = System.currentTimeMillis() / 60_000L;
        return slot + "|" + w + "x" + h
                + "|theme" + Prefs.getNotifTheme(c)
                + "|row" + statusRow
                + "|clock" + lockClock
                + "|min" + minute
                + "|bat" + batteryPercent(c)
                + "|transp" + Prefs.getNotifTransparency(c);
    }

    static boolean overlayWanted(Context c, String slot) {
        if (Prefs.isStatusRowOn(c)) return true;
        return Prefs.SLOT_LOCK.equals(slot) && Prefs.isLockClockOn(c);
    }

    /** Full-screen transparent bitmap with the overlay drawn on it. */
    static Bitmap build(Context c, String slot, int w, int h) {
        if (w <= 0 || h <= 0) return null;
        float density = c.getResources().getDisplayMetrics().density;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        int theme = Prefs.getNotifTheme(c);
        glassTransparency = Prefs.getNotifTransparency(c);
        float top = statusBarHeight(c) + 10f * density;

        if (Prefs.isStatusRowOn(c)) {
            top = drawStatusRow(c, canvas, w, top, density, theme);
            top += 14f * density;
        }
        if (Prefs.SLOT_LOCK.equals(slot) && Prefs.isLockClockOn(c)) {
            drawLockClock(canvas, w, Math.max(top, h * 0.14f), density,
                    theme);
        }
        return bmp;
    }

    /**
     * Big themed clock + Arabic date on the lock wallpaper (3.3),
     * replacing the deleted lock notification cards.
     */
    private static void drawLockClock(Canvas canvas, int w, float top,
                                      float density, int theme) {
        int[] colors = themeColors(theme);
        Date now = new Date();
        String date = new SimpleDateFormat("EEEE، d MMMM",
                new Locale("ar")).format(now);
        String time = new SimpleDateFormat("h:mm", Locale.getDefault())
                .format(now);

        TextPaint datePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        datePaint.setColor(colors[1]);
        datePaint.setTextSize(19f * density);
        datePaint.setTypeface(Typeface.DEFAULT_BOLD);
        datePaint.setTextAlign(Paint.Align.CENTER);
        datePaint.setShadowLayer(6f * density, 0, 2f * density, 0x66000000);
        Paint.FontMetrics dfm = datePaint.getFontMetrics();
        float dateBaseline = top - dfm.ascent;
        canvas.drawText(date, w / 2f, dateBaseline, datePaint);

        TextPaint timePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        timePaint.setColor(colors[1]);
        timePaint.setTextSize(84f * density);
        timePaint.setTypeface(Typeface.DEFAULT_BOLD);
        timePaint.setTextAlign(Paint.Align.CENTER);
        timePaint.setShadowLayer(10f * density, 0, 3f * density, 0x66000000);
        Paint.FontMetrics tfm = timePaint.getFontMetrics();
        canvas.drawText(time, w / 2f,
                dateBaseline + 8f * density - tfm.ascent, timePaint);

        if (colors[4] != 0) {
            Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
            accent.setColor(colors[4]);
            float lineW = 64f * density;
            float lineY = dateBaseline + 8f * density
                    + (tfm.descent - tfm.ascent) + 14f * density;
            canvas.drawRoundRect(new RectF(w / 2f - lineW / 2f, lineY,
                            w / 2f + lineW / 2f, lineY + 4f * density),
                    2f * density, 2f * density, accent);
        }
    }

    static int statusBarHeight(Context c) {
        try {
            int id = c.getResources().getIdentifier(
                    "status_bar_height", "dimen", "android");
            if (id > 0) {
                return c.getResources().getDimensionPixelSize(id);
            }
        } catch (Exception ignored) {}
        return (int) (24 * c.getResources().getDisplayMetrics().density);
    }

    static int batteryPercent(Context c) {
        try {
            Intent intent = c.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (intent == null) return -1;
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level < 0 || scale <= 0) return -1;
            return Math.round(level * 100f / scale);
        } catch (Exception e) {
            return -1;
        }
    }

    static int[] themeColors(int theme) {
        // bg, title, body, when, stroke (0 = none)
        switch (theme) {
            case 1: return new int[]{0xE61C1C1E, Color.WHITE, 0xFFD1D1D6,
                    0xFF8E8E93, 0};
            case 2: return new int[]{0xF20A84FF, Color.WHITE, 0xF2FFFFFF,
                    0xD9FFFFFF, 0};
            case 3: return new int[]{0xCC1D1438, 0xFFF5F0FF, 0xFFCFC4F5,
                    0xFF9D8FE0, 0xFF7D5CFF};
            default: return new int[]{0xE6FFFFFF, 0xFF000000, 0xFF3C3C43,
                    0xFF8E8E93, 0};
        }
    }

    private static float drawStatusRow(Context c, Canvas canvas, int w,
                                       float top, float density, int theme) {
        int[] colors = themeColors(theme);
        float margin = 16f * density;
        float rowH = 44f * density;
        RectF pill = new RectF(margin, top, w - margin, top + rowH);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (theme == 2) {
            bg.setShader(new LinearGradient(pill.left, pill.top,
                    pill.right, pill.bottom,
                    glassAlpha(0xF234C759, glassTransparency),
                    glassAlpha(0xF20A84FF, glassTransparency),
                    Shader.TileMode.CLAMP));
        } else if (theme == 3) {
            bg.setShader(new LinearGradient(pill.left, pill.top,
                    pill.right, pill.bottom,
                    glassAlpha(0xCC2A1B4D, glassTransparency),
                    glassAlpha(0xCC141428, glassTransparency),
                    Shader.TileMode.CLAMP));
        } else {
            bg.setColor(glassAlpha(colors[0], glassTransparency));
        }
        canvas.drawRoundRect(pill, rowH / 2f, rowH / 2f, bg);
        if (colors[4] != 0) {
            Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(1f, density));
            stroke.setColor(colors[4]);
            canvas.drawRoundRect(pill, rowH / 2f, rowH / 2f, stroke);
        }

        float cy = top + rowH / 2f;
        int fg = colors[1];

        // Time (real) at the start side (right in RTL).
        String time = new SimpleDateFormat("h:mm", Locale.getDefault())
                .format(new Date());
        TextPaint timePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        timePaint.setColor(fg);
        timePaint.setTextSize(17f * density);
        timePaint.setTypeface(Typeface.DEFAULT_BOLD);
        timePaint.setTextAlign(Paint.Align.RIGHT);
        Paint.FontMetrics fm = timePaint.getFontMetrics();
        canvas.drawText(time, w - margin - 18f * density,
                cy - (fm.ascent + fm.descent) / 2f, timePaint);

        // Icons at the end side (left): battery (real), wifi + signal
        // shapes (decorative; see class doc).
        float x = margin + 18f * density;
        x = drawBattery(canvas, x, cy, density, fg, batteryPercent(c));
        x += 10f * density;
        x = drawWifi(canvas, x, cy, density, fg);
        x += 10f * density;
        drawSignal(canvas, x, cy, density, fg);
        return top + rowH;
    }

    static float drawBattery(Canvas canvas, float x, float cy,
                                     float density, int fg, int percent) {
        float bw = 26f * density, bh = 13f * density;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.4f * density);
        paint.setColor(fg);
        RectF body = new RectF(x, cy - bh / 2f, x + bw, cy + bh / 2f);
        canvas.drawRoundRect(body, 4f * density, 4f * density, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawRect(x + bw + 1.5f * density, cy - 3f * density,
                x + bw + 4f * density, cy + 3f * density, paint);
        if (percent >= 0) {
            float fill = (bw - 4f * density) * Math.min(100, percent) / 100f;
            if (fill > 0) {
                canvas.drawRoundRect(new RectF(x + 2f * density,
                                cy - bh / 2f + 2f * density,
                                x + 2f * density + fill,
                                cy + bh / 2f - 2f * density),
                        2.5f * density, 2.5f * density, paint);
            }
            TextPaint pct = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            pct.setColor(fg);
            pct.setTextSize(11f * density);
            pct.setTypeface(Typeface.DEFAULT_BOLD);
            Paint.FontMetrics fm = pct.getFontMetrics();
            canvas.drawText(percent + "%", x + bw + 8f * density,
                    cy - (fm.ascent + fm.descent) / 2f, pct);
            return x + bw + 8f * density + pct.measureText(percent + "%");
        }
        return x + bw + 4f * density;
    }

    private static float drawWifi(Canvas canvas, float x, float cy,
                                  float density, int fg) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f * density);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(fg);
        float cx = x + 9f * density;
        float baseY = cy + 6f * density;
        for (int i = 0; i < 3; i++) {
            float r = (5f + i * 5f) * density;
            RectF arc = new RectF(cx - r, baseY - r, cx + r, baseY + r);
            canvas.drawArc(arc, 225f, 90f, false, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, baseY, 1.8f * density, paint);
        return x + 18f * density;
    }

    private static void drawSignal(Canvas canvas, float x, float cy,
                                   float density, int fg) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(fg);
        float barW = 3.4f * density;
        float gap = 2f * density;
        float baseY = cy + 7f * density;
        for (int i = 0; i < 4; i++) {
            float barH = (5f + i * 3.4f) * density;
            float left = x + i * (barW + gap);
            canvas.drawRoundRect(new RectF(left, baseY - barH,
                            left + barW, baseY),
                    barW / 2f, barW / 2f, paint);
        }
    }

    // ---------- Floating status bar (3.2, drawn over the system bar) ----------

    /** Real connection summary without dangerous permissions. */
    static final class NetInfo {
        boolean wifi;
        boolean cellular;
        boolean ethernet;
        boolean connected;
        int bars = -1; // 0..4, -1 unknown
    }

    static NetInfo netInfo(Context c) {
        NetInfo info = new NetInfo();
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return info;
            Network network = cm.getActiveNetwork();
            if (network == null) return info;
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            if (caps == null) return info;
            info.connected = caps.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_INTERNET);
            info.wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            info.cellular = caps.hasTransport(
                    NetworkCapabilities.TRANSPORT_CELLULAR);
            info.ethernet = caps.hasTransport(
                    NetworkCapabilities.TRANSPORT_ETHERNET);
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                int strength = caps.getSignalStrength();
                if (strength != Integer.MIN_VALUE) {
                    if (info.wifi) {
                        // RSSI dBm, roughly -30 (excellent) .. -90 (weak).
                        info.bars = strength >= -50 ? 4
                                : strength >= -60 ? 3
                                : strength >= -70 ? 2
                                : strength >= -82 ? 1 : 0;
                    } else if (info.cellular) {
                        // dBm, roughly -50 (excellent) .. -120 (weak).
                        info.bars = strength >= -75 ? 4
                                : strength >= -85 ? 3
                                : strength >= -95 ? 2
                                : strength >= -110 ? 1 : 0;
                    }
                }
            }
        } catch (Exception ignored) {}
        return info;
    }

    static int coverAlpha(int argb, int transparencyPercent) {
        int scaled = glassAlpha(argb, transparencyPercent);
        // The floating bar must actually cover the system bar beneath
        // it, so its background never goes below ~78% opacity even at
        // maximum glass transparency.
        int alpha = Math.max(200, Color.alpha(scaled));
        return Color.argb(alpha, Color.red(scaled), Color.green(scaled),
                Color.blue(scaled));
    }

    /**
     * Draw the floating themed status bar into a canvas of height h
     * (the system status-bar height). Time and battery are real, the
     * network/wifi icons reflect the real connection type and signal
     * strength when Android reports it, and current notification icons
     * come from NotificationStore when notification access is on.
     */
    static void drawFloatingStatusBar(Context c, Canvas canvas, int w, int h) {
        if (w <= 0 || h <= 0) return;
        float density = c.getResources().getDisplayMetrics().density;
        int theme = Prefs.getNotifTheme(c);
        int transparency = Prefs.getNotifTransparency(c);
        int[] colors = themeColors(theme);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (theme == 2) {
            bg.setShader(new LinearGradient(0, 0, w, h,
                    coverAlpha(0xF234C759, transparency),
                    coverAlpha(0xF20A84FF, transparency),
                    Shader.TileMode.CLAMP));
        } else if (theme == 3) {
            bg.setShader(new LinearGradient(0, 0, w, h,
                    coverAlpha(0xF22A1B4D, transparency),
                    coverAlpha(0xF2141428, transparency),
                    Shader.TileMode.CLAMP));
        } else {
            bg.setColor(coverAlpha(colors[0], transparency));
        }
        canvas.drawRect(0, 0, w, h, bg);
        if (colors[4] != 0) {
            Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
            line.setColor(colors[4]);
            canvas.drawRect(0, h - Math.max(1f, density), w, h, line);
        }
        float cy = h / 2f;
        int fg = colors[1];
        float margin = 16f * density;

        // Time at the start side (right in RTL).
        String time = new SimpleDateFormat("h:mm", Locale.getDefault())
                .format(new Date());
        TextPaint timePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        timePaint.setColor(fg);
        timePaint.setTextSize(Math.min(16f * density, h * 0.58f));
        timePaint.setTypeface(Typeface.DEFAULT_BOLD);
        timePaint.setTextAlign(Paint.Align.RIGHT);
        Paint.FontMetrics fm = timePaint.getFontMetrics();
        float timeRight = w - margin;
        canvas.drawText(time, timeRight, cy - (fm.ascent + fm.descent) / 2f,
                timePaint);

        // Current notification icons next to the time.
        float iconX = timeRight - timePaint.measureText(time)
                - 12f * density;
        float iconSize = Math.min(18f * density, h * 0.62f);
        List<NotificationStore.Entry> entries = NotificationStore.snapshot();
        for (int i = 0; i < entries.size() && i < 4; i++) {
            Bitmap icon = entries.get(i).icon;
            if (icon == null || icon.isRecycled()) continue;
            iconX -= iconSize;
            canvas.drawBitmap(icon, null, new RectF(iconX,
                    cy - iconSize / 2f, iconX + iconSize,
                    cy + iconSize / 2f),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            iconX -= 6f * density;
        }

        // End side (left): battery, then wifi/cellular with real state.
        float x = margin;
        x = drawBattery(canvas, x, cy, density, fg, batteryPercent(c));
        x += 10f * density;
        NetInfo net = netInfo(c);
        if (net.wifi) {
            x = drawWifiBars(canvas, x, cy, density, fg, net.bars);
            x += 8f * density;
        }
        if (net.cellular || (!net.wifi && !net.ethernet)) {
            x = drawSignalBars(canvas, x, cy, density, fg,
                    net.cellular ? net.bars : 0);
            x += 6f * density;
        }
        if (!net.connected) {
            Paint cross = new Paint(Paint.ANTI_ALIAS_FLAG);
            cross.setColor(fg);
            cross.setStrokeWidth(2f * density);
            cross.setStrokeCap(Paint.Cap.ROUND);
            float r = 4.5f * density;
            canvas.drawLine(x, cy - r, x + 2 * r, cy + r, cross);
            canvas.drawLine(x + 2 * r, cy - r, x, cy + r, cross);
        }
    }

    static float drawWifiBars(Canvas canvas, float x, float cy,
                                      float density, int fg, int bars) {
        int lit = bars < 0 ? 3 : Math.max(0, Math.min(4, bars));
        float cx = x + 9f * density;
        float baseY = cy + 6f * density;
        for (int i = 0; i < 3; i++) {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f * density);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(fg);
            paint.setAlpha(i < lit ? 255 : 70);
            float r = (5f + i * 5f) * density;
            canvas.drawArc(new RectF(cx - r, baseY - r, cx + r, baseY + r),
                    225f, 90f, false, paint);
        }
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(fg);
        dot.setAlpha(lit > 0 ? 255 : 70);
        canvas.drawCircle(cx, baseY, 1.8f * density, dot);
        return x + 18f * density;
    }

    static float drawSignalBars(Canvas canvas, float x, float cy,
                                        float density, int fg, int bars) {
        int lit = bars < 0 ? 4 : Math.max(0, Math.min(4, bars));
        float barW = 3.4f * density;
        float gap = 2f * density;
        float baseY = cy + 7f * density;
        for (int i = 0; i < 4; i++) {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(fg);
            paint.setAlpha(i < lit ? 255 : 70);
            float barH = (5f + i * 3.4f) * density;
            float left = x + i * (barW + gap);
            canvas.drawRoundRect(new RectF(left, baseY - barH,
                            left + barW, baseY),
                    barW / 2f, barW / 2f, paint);
        }
        return x + 4 * barW + 3 * gap;
    }

    static String relativeTime(long postTime) {
        long diffMin = Math.max(0,
                (System.currentTimeMillis() - postTime) / 60_000L);
        if (diffMin < 1) return "الآن";
        if (diffMin == 1) return "قبل دقيقة";
        if (diffMin == 2) return "قبل دقيقتين";
        if (diffMin < 60) return "قبل " + diffMin + " دقيقة";
        long hours = diffMin / 60;
        if (hours == 1) return "قبل ساعة";
        if (hours == 2) return "قبل ساعتين";
        return "قبل " + hours + " ساعة";
    }

}
