package com.defha.livevideowallpaper;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shared settings + media storage used by both the UI and the wallpaper
 * engine.
 *
 * Since 3.0 the two slots — {@link #SLOT_HOME} (home screen) and
 * {@link #SLOT_LOCK} (lock screen) — are fully independent: each has its
 * own media files (in its own directory), display mode, sound switch,
 * test-sound switch, speed, auto-switch interval, playlist index and
 * manual-pause state. Nothing chosen for one slot ever changes the
 * other.
 *
 * The old "same as home" lock mode (2.0–2.3) was removed in 3.0 because
 * it made picking media for the home screen appear to apply to both
 * screens. On first run of 3.0, a lock slot that was in that mode gets
 * a one-time independent copy of the home media (files physically
 * copied into the lock directory) and settings; after that there is no
 * link of any kind between the slots.
 */
public final class Prefs {
    public static final String NAME = "settings";

    public static final String SLOT_HOME = "home";
    public static final String SLOT_LOCK = "lock";

    /** Legacy (2.0–2.3) "lock mirrors home" flag; read only by migration. */
    private static final String KEY_LOCK_SAME_LEGACY = "lock_same";
    private static final String KEY_LOCK_EVER_CUSTOM_LEGACY = "lock_ever_custom";
    private static final String KEY_MIGRATED_V2 = "migrated_v2";
    private static final String KEY_MIGRATED_V3 = "migrated_v3";

    // App-wide theme keys.
    /** Notification theme: 0 glass, 1 dark, 2 colourful, 3 night glass. */
    public static final String KEY_NOTIF_THEME = "notif_theme";
    /** Confirmation-sound theme inside the app: 0 soft, 1 clear, 2 none. */
    public static final String KEY_SOUND_THEME = "sound_theme";
    /** Themed status row drawn over the wallpaper (default off). */
    public static final String KEY_STATUS_ROW = "status_row";
    /** Shade/card glass transparency 0..100 (0 = as designed). */
    public static final String KEY_NOTIF_TRANSPARENCY = "notif_transparency";
    /** Slot the system-chooser preview engine should show (3.2). */
    public static final String KEY_PREVIEW_SLOT = "preview_slot";
    /** Floating themed status bar over the system bar (3.2, default off). */
    public static final String KEY_STATUS_BAR_OVERLAY = "status_bar_overlay";
    /** Themed control panel opened from the floating button (3.4). */
    public static final String KEY_SHADE = "notification_shade";
    /** Themed clock/date drawn on the lock wallpaper (3.3). */
    public static final String KEY_LOCK_CLOCK = "lock_clock";
    /** Floating round button that opens the control panel (3.4). */
    public static final String KEY_FLOAT_BUTTON = "float_button";
    /** Saved floating-button position (px, -1 = default edge). */
    public static final String KEY_FLOAT_X = "float_x";
    public static final String KEY_FLOAT_Y = "float_y";
    /** Temporarily hidden by long-press until shown from the app. */
    public static final String KEY_FLOAT_HIDDEN = "float_hidden";
    /** Floating-button transparency 0..100 (0 = fully opaque, 3.5). */
    public static final String KEY_FLOAT_TRANSPARENCY = "float_transparency";
    /** Floating-button diameter in dp, 44..72 (3.5). */
    public static final String KEY_FLOAT_SIZE = "float_size";
    /** Floating-button glyph: 0 sliders, 1 grid, 2 star, 3 dot (3.5). */
    public static final String KEY_FLOAT_ICON = "float_icon";
    /** Light haptic tick when the panel opens/closes (3.5). */
    public static final String KEY_FLOAT_VIBRATE = "float_vibrate";
    /** Panel details section expanded; opens expanded by default (3.5). */
    public static final String KEY_PANEL_EXPANDED = "panel_expanded";
    /** Legacy (2.2/2.3) global test-sound switch; migrated per slot in 3.0. */
    private static final String KEY_TEST_SOUND_LEGACY = "test_sound";

    public static final int SCALE_FILL = 0;
    public static final int SCALE_FIT = 1;
    public static final int SCALE_STRETCH = 2;
    /** Natural size, centred, over a blurred copy of the same media. */
    public static final int SCALE_ORIGINAL = 3;

    // Per-slot key suffixes; full key = slot + "_" + suffix.
    public static final String S_FILES = "files";         // newline-separated file names
    public static final String S_NAMES = "names";         // newline-separated display names
    public static final String S_INDEX = "index";
    public static final String S_SCALE = "scale";         // 0=fill 1=fit 2=stretch 3=original
    public static final String S_SOUND = "sound";
    public static final String S_TEST_SOUND = "test_sound"; // preview test sound, per slot
    public static final String S_SPEED = "speed";         // float
    public static final String S_AUTO_MIN = "auto_min";   // 0=off
    public static final String S_LAST_SWITCH = "last_switch";
    // Manual freeze via long press, per slot, persisted so the frozen frame
    // survives screen off/on and engine/surface recreation.
    public static final String S_PAUSED = "manual_paused";
    public static final String S_SAVED_POS = "saved_pos";     // ms within saved path
    public static final String S_SAVED_PATH = "saved_path";
    // Photo/video effects per slot (3.1): preset filter + sliders.
    public static final String S_FILTER = "filter";         // 0..7, see Effects
    public static final String S_BRIGHTNESS = "brightness"; // -100..100
    public static final String S_CONTRAST = "contrast";     // -100..100
    public static final String S_SATURATION = "saturation"; // -100..100
    /** Glass dimming over this slot's wallpaper, 0..100 percent. */
    public static final String S_TRANSPARENCY = "transparency";

    private Prefs() {}

    public static SharedPreferences get(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static String key(String slot, String suffix) {
        return slot + "_" + suffix;
    }

    /** Each slot owns its directory; home keeps the 1.1 directory name. */
    public static File mediaDir(Context c, String slot) {
        File d = new File(c.getFilesDir(),
                SLOT_LOCK.equals(slot) ? "media_lock" : "videos");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** One-time migrations: 1.1 → home slot, then 2.x "same as home" → copy. */
    public static void ensureMigrated(Context c) {
        SharedPreferences sp = get(c);
        if (!sp.getBoolean(KEY_MIGRATED_V2, false)) {
            SharedPreferences.Editor e = sp.edit();
            String[][] map = {
                    {"files", S_FILES}, {"names", S_NAMES}, {"index", S_INDEX},
                    {"scale", S_SCALE}, {"auto_min", S_AUTO_MIN},
                    {"last_switch", S_LAST_SWITCH}, {"manual_paused", S_PAUSED},
                    {"saved_pos", S_SAVED_POS}, {"saved_path", S_SAVED_PATH},
            };
            for (String[] pair : map) {
                String oldKey = pair[0];
                String newKey = key(SLOT_HOME, pair[1]);
                if (!sp.contains(oldKey) || sp.contains(newKey)) continue;
                Object v = sp.getAll().get(oldKey);
                if (v instanceof String) e.putString(newKey, (String) v);
                else if (v instanceof Integer) e.putInt(newKey, (Integer) v);
                else if (v instanceof Long) e.putLong(newKey, (Long) v);
                else if (v instanceof Boolean) e.putBoolean(newKey, (Boolean) v);
            }
            if (sp.contains("sound") && !sp.contains(key(SLOT_HOME, S_SOUND))) {
                e.putBoolean(key(SLOT_HOME, S_SOUND), sp.getBoolean("sound", true));
            }
            if (sp.contains("speed") && !sp.contains(key(SLOT_HOME, S_SPEED))) {
                e.putFloat(key(SLOT_HOME, S_SPEED), sp.getFloat("speed", 1f));
            }
            e.putBoolean(KEY_MIGRATED_V2, true);
            e.apply();
        }
        ensureMigratedV3(c);
    }

    /**
     * 3.0: abolish "same as home". If the lock slot was mirroring home,
     * give it a one-time physically independent copy of the home media
     * and display settings, then delete every trace of the link. The
     * lock sound switch keeps its own value (default OFF), so locking
     * the phone still cuts the sound unless the user enabled it.
     */
    private static void ensureMigratedV3(Context c) {
        SharedPreferences sp = get(c);
        if (sp.getBoolean(KEY_MIGRATED_V3, false)) return;
        SharedPreferences.Editor e = sp.edit();

        boolean lockWasSame = sp.getBoolean(KEY_LOCK_SAME_LEGACY, true);
        if (lockWasSame) {
            // Copy home media files into the lock directory under new
            // names, so clearing/replacing one slot can never touch the
            // other's files.
            List<String> homeFiles = split(
                    sp.getString(key(SLOT_HOME, S_FILES), ""));
            List<String> copied = new ArrayList<>();
            File homeDir = mediaDir(c, SLOT_HOME);
            File lockDir = mediaDir(c, SLOT_LOCK);
            for (String name : homeFiles) {
                File src = new File(homeDir, name);
                if (!src.exists() || src.length() == 0) continue;
                String copyName = "copy_" + name;
                File dest = new File(lockDir, copyName);
                if (dest.exists() && dest.length() == src.length()) {
                    copied.add(copyName);
                } else if (copyFile(src, dest)) {
                    copied.add(copyName);
                }
            }
            if (copied.isEmpty()) {
                e.remove(key(SLOT_LOCK, S_FILES));
                e.remove(key(SLOT_LOCK, S_NAMES));
            } else {
                e.putString(key(SLOT_LOCK, S_FILES), join(copied));
                e.putString(key(SLOT_LOCK, S_NAMES),
                        sp.getString(key(SLOT_HOME, S_NAMES), ""));
            }
            e.putInt(key(SLOT_LOCK, S_SCALE),
                    sp.getInt(key(SLOT_HOME, S_SCALE), 0));
            e.putFloat(key(SLOT_LOCK, S_SPEED),
                    sp.getFloat(key(SLOT_HOME, S_SPEED), 1f));
            e.putInt(key(SLOT_LOCK, S_AUTO_MIN),
                    sp.getInt(key(SLOT_HOME, S_AUTO_MIN), 0));
            int idx = sp.getInt(key(SLOT_LOCK, S_INDEX), 0);
            if (idx < 0 || idx >= copied.size()) idx = 0;
            e.putInt(key(SLOT_LOCK, S_INDEX), idx);
            // Remap a saved frozen-frame path to the copied file.
            String saved = sp.getString(key(SLOT_LOCK, S_SAVED_PATH), null);
            if (saved != null) {
                String base = new File(saved).getName();
                String remapped = null;
                for (String copyName : copied) {
                    if (copyName.equals("copy_" + base)) {
                        remapped = new File(lockDir, copyName).getAbsolutePath();
                        break;
                    }
                }
                if (remapped != null) {
                    e.putString(key(SLOT_LOCK, S_SAVED_PATH), remapped);
                } else {
                    e.remove(key(SLOT_LOCK, S_SAVED_PATH));
                    e.remove(key(SLOT_LOCK, S_SAVED_POS));
                    e.putBoolean(key(SLOT_LOCK, S_PAUSED), false);
                }
            }
        }

        // Test sound becomes per-slot; seed both from the old global one.
        if (sp.contains(KEY_TEST_SOUND_LEGACY)) {
            boolean old = sp.getBoolean(KEY_TEST_SOUND_LEGACY, false);
            if (!sp.contains(key(SLOT_HOME, S_TEST_SOUND))) {
                e.putBoolean(key(SLOT_HOME, S_TEST_SOUND), old);
            }
            if (!sp.contains(key(SLOT_LOCK, S_TEST_SOUND))) {
                e.putBoolean(key(SLOT_LOCK, S_TEST_SOUND), old);
            }
            e.remove(KEY_TEST_SOUND_LEGACY);
        }

        e.remove(KEY_LOCK_SAME_LEGACY);
        e.remove(KEY_LOCK_EVER_CUSTOM_LEGACY);
        e.putBoolean(KEY_MIGRATED_V3, true);
        e.apply();
    }

    private static boolean copyFile(File src, File dest) {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            return dest.length() == src.length() && dest.length() > 0;
        } catch (Exception ex) {
            dest.delete();
            return false;
        }
    }

    // ---------- Per-slot settings (always the slot itself, no fallback) ----------

    public static int getScale(Context c, String slot) {
        int v = get(c).getInt(key(slot, S_SCALE), 0);
        return (v < 0 || v > SCALE_ORIGINAL) ? 0 : v;
    }

    public static int getNotifTheme(Context c) {
        int v = get(c).getInt(KEY_NOTIF_THEME, 0);
        return (v < 0 || v > 3) ? 0 : v;
    }

    public static int getSoundTheme(Context c) {
        int v = get(c).getInt(KEY_SOUND_THEME, 0);
        return (v < 0 || v > 2) ? 0 : v;
    }

    public static boolean isStatusRowOn(Context c) {
        return get(c).getBoolean(KEY_STATUS_ROW, false);
    }

    public static boolean isStatusBarOverlayOn(Context c) {
        return get(c).getBoolean(KEY_STATUS_BAR_OVERLAY, false);
    }

    public static boolean isShadeOn(Context c) {
        return get(c).getBoolean(KEY_SHADE, false);
    }

    public static boolean isLockClockOn(Context c) {
        return get(c).getBoolean(KEY_LOCK_CLOCK, false);
    }

    public static boolean isFloatButtonOn(Context c) {
        return get(c).getBoolean(KEY_FLOAT_BUTTON, false);
    }

    public static boolean isFloatButtonHidden(Context c) {
        return get(c).getBoolean(KEY_FLOAT_HIDDEN, false);
    }

    public static int getFloatTransparency(Context c) {
        int v = get(c).getInt(KEY_FLOAT_TRANSPARENCY, 0);
        return Math.max(0, Math.min(100, v));
    }

    public static int getFloatSizeDp(Context c) {
        int v = get(c).getInt(KEY_FLOAT_SIZE, 56);
        return Math.max(44, Math.min(72, v));
    }

    public static int getFloatIcon(Context c) {
        int v = get(c).getInt(KEY_FLOAT_ICON, 0);
        return (v < 0 || v > 3) ? 0 : v;
    }

    public static boolean isFloatVibrateOn(Context c) {
        return get(c).getBoolean(KEY_FLOAT_VIBRATE, true);
    }

    public static boolean isPanelExpanded(Context c) {
        return get(c).getBoolean(KEY_PANEL_EXPANDED, true);
    }

    /** Slot requested for the system setter preview; home by default. */
    public static String getPreviewSlot(Context c) {
        return SLOT_LOCK.equals(get(c).getString(KEY_PREVIEW_SLOT, SLOT_HOME))
                ? SLOT_LOCK : SLOT_HOME;
    }

    /** Save synchronously so the preview engine reads the right slot. */
    public static void setPreviewSlot(Context c, String slot) {
        get(c).edit().putString(KEY_PREVIEW_SLOT,
                SLOT_LOCK.equals(slot) ? SLOT_LOCK : SLOT_HOME).commit();
    }

    public static int getFilter(Context c, String slot) {
        int v = get(c).getInt(key(slot, S_FILTER), 0);
        return (v < 0 || v >= Effects.FILTER_NAMES.length) ? 0 : v;
    }

    private static int clampSlider(int v) {
        return Math.max(-100, Math.min(100, v));
    }

    public static int getBrightness(Context c, String slot) {
        return clampSlider(get(c).getInt(key(slot, S_BRIGHTNESS), 0));
    }

    public static int getContrast(Context c, String slot) {
        return clampSlider(get(c).getInt(key(slot, S_CONTRAST), 0));
    }

    public static int getSaturation(Context c, String slot) {
        return clampSlider(get(c).getInt(key(slot, S_SATURATION), 0));
    }

    public static int getNotifTransparency(Context c) {
        int v = get(c).getInt(KEY_NOTIF_TRANSPARENCY, 0);
        return Math.max(0, Math.min(100, v));
    }

    public static int getTransparency(Context c, String slot) {
        int v = get(c).getInt(key(slot, S_TRANSPARENCY), 0);
        return Math.max(0, Math.min(100, v));
    }

    /**
     * Alpha (0..255) of the glass dimming layer for a transparency
     * percentage: 0% is fully clear, 100% dims to a strong glass that
     * still lets the wallpaper show through (85% black at most).
     */
    public static int dimAlphaFor(int transparencyPercent) {
        int pct = Math.max(0, Math.min(100, transparencyPercent));
        return Math.round(pct / 100f * 0.85f * 255f);
    }

    public static boolean isTestSoundOn(Context c, String slot) {
        return get(c).getBoolean(key(slot, S_TEST_SOUND), false);
    }

    /**
     * Home sound defaults ON (the user asked for video sound). Lock sound
     * defaults OFF as its own explicit opt-in, so locking the phone cuts
     * the sound unless the user enabled lock sound themselves.
     */
    public static boolean getSound(Context c, String slot) {
        if (SLOT_LOCK.equals(slot)) {
            return get(c).getBoolean(key(SLOT_LOCK, S_SOUND), false);
        }
        return get(c).getBoolean(key(SLOT_HOME, S_SOUND), true);
    }

    public static float getSpeed(Context c, String slot) {
        float v = get(c).getFloat(key(slot, S_SPEED), 1f);
        return v <= 0f ? 1f : v;
    }

    public static int getAutoMin(Context c, String slot) {
        return get(c).getInt(key(slot, S_AUTO_MIN), 0);
    }

    public static boolean isPaused(Context c, String slot) {
        return get(c).getBoolean(key(slot, S_PAUSED), false);
    }

    public static int getIndex(Context c, String slot) {
        return get(c).getInt(key(slot, S_INDEX), 0);
    }

    // ---------- Media lists ----------

    public static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        for (String p : s.split("\n")) if (!p.isEmpty()) out.add(p);
        return out;
    }

    public static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String i : items) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(i.replace('\n', ' '));
        }
        return sb.toString();
    }

    /** Existing media files belonging to this slot only. */
    public static List<File> playlistFiles(Context c, String slot) {
        List<File> out = new ArrayList<>();
        for (String name : split(get(c).getString(key(slot, S_FILES), ""))) {
            File f = new File(mediaDir(c, slot), name);
            if (f.exists() && f.length() > 0) out.add(f);
        }
        return out;
    }

    public static List<String> playlistNames(Context c, String slot) {
        return split(get(c).getString(key(slot, S_NAMES), ""));
    }

    public static File currentFile(Context c, String slot) {
        List<File> files = playlistFiles(c, slot);
        if (files.isEmpty()) return null;
        int idx = getIndex(c, slot);
        if (idx < 0 || idx >= files.size()) idx = 0;
        return files.get(idx);
    }

    public static boolean isImageFile(File f) {
        if (f == null) return false;
        String n = f.getName().toLowerCase(Locale.US);
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")
                || n.endsWith(".webp") || n.endsWith(".gif")
                || n.endsWith(".bmp") || n.endsWith(".heic")
                || n.endsWith(".heif") || n.endsWith(".avif");
    }

    public static boolean isVideoFile(File f) {
        return f != null && !isImageFile(f);
    }
}
