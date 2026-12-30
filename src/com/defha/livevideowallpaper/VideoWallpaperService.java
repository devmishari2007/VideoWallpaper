package com.defha.livevideowallpaper;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.ExifInterface;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.wallpaper.WallpaperService;
import android.view.Display;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.Toast;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Live wallpaper with two independent slots: home screen and lock screen.
 *
 * Android gives a live wallpaper no official signal for "lock vs home", so
 * one service is assigned to both screens and the engine switches content
 * by lock state: KeyguardManager plus SCREEN_OFF / SCREEN_ON /
 * USER_PRESENT broadcasts. Locked -> lock slot, unlocked -> home slot.
 * Each slot's media list may mix videos and images.
 *
 * Sound discipline (user requirement: never any audio overlap):
 *  - Exactly one audible source at a time. A static owner token means only
 *    one engine instance may make sound; the system-chooser preview engine
 *    is always muted.
 *  - Entering any app (wallpaper hidden) pauses playback for real and
 *    abandons audio focus immediately.
 *  - SCREEN_OFF cuts playback and releases the player immediately, without
 *    waiting for the visibility signal. Locking cuts the home slot's sound
 *    before anything else; lock-slot sound plays only if the user enabled
 *    it explicitly (default off) while the screen is on and visible.
 *  - Switching slot or media fully stops/releases the previous player
 *    before the next one starts.
 *  - While audible, the wallpaper holds AUDIOFOCUS_GAIN_TRANSIENT: other
 *    apps pause instead of mixing, and if another app takes focus (call,
 *    music) the wallpaper mutes until focus returns. Transient (not
 *    permanent) so the other app resumes when the wallpaper goes silent.
 *
 * Gesture on the currently shown slot (ordinary touches do nothing, so
 * the freeze can never trigger by accident):
 *   - steady one-finger long press (~1.5s): freeze on the current frame /
 *     resume from the same spot
 *   - steady two-finger long press (~0.8s): same action, for launchers /
 *     lock screens where a one-finger long press opens their own menu
 */
public class VideoWallpaperService extends WallpaperService {

    // Static single-audible-source guard across engine instances (the real
    // engine, a lock/home engine on some OEMs, the chooser preview, ...).
    private static final Object AUDIO_LOCK = new Object();
    private static int nextEngineId = 1;
    private static int audioOwnerId = 0;

    @Override
    public Engine onCreateEngine() {
        return new VideoEngine();
    }

    private class VideoEngine extends Engine
            implements SharedPreferences.OnSharedPreferenceChangeListener {

        /** Steady one-finger hold that toggles the manual freeze. */
        private static final long LONG_PRESS_MS = 1500;
        /** Steady two-finger hold that toggles the manual freeze. */
        private static final long TWO_FINGER_PRESS_MS = 800;

        private final int engineId;
        private final Handler handler = new Handler(Looper.getMainLooper());

        private MediaPlayer player;
        private boolean prepared = false;
        private boolean visible = false;
        private boolean surfaceReady = false;
        private boolean screenOn = true;
        private String slot = Prefs.SLOT_HOME;   // currently displayed slot
        private String playingPath = null;       // video loaded in player
        private String displayedPath = null;     // media currently on screen
        private boolean gradientMode = false;
        private float gradientPhase = 0f;

        private Bitmap cachedBitmap;
        private String cachedBitmapPath;
        private int cachedOriginalW = 0;   // natural size before downsampling
        private int cachedOriginalH = 0;
        private Bitmap cachedBlurBitmap;   // tiny copy, upscaled = blurred bg
        private String cachedBlurPath;

        // Video renders through OpenGL whenever the display mode is
        // "original size", a colour effect is active, the glass
        // dimming transparency is above zero, or the themed overlay
        // (status row / lock clock) must be drawn over it —
        // none of those can be drawn over a MediaPlayer writing
        // straight to the wallpaper surface. playingOriginal means
        // "the current player is on the GL path".
        private OriginalVideoRenderer originalRenderer;
        private boolean playingOriginal = false;

        // Themed overlay bitmap cache (status row + lock clock).
        private Bitmap overlayBitmap;
        private String overlayCacheKey;
        private int overlayVersion = 0;
        private long lastOverlayCheckMs = 0;
        private int lastOverlayNotifVersion = -1;
        private String lastOverlaySlot = null;
        private int lastOverlayTheme = -1;
        private int lastOverlayTransparency = -1;
        private boolean lastOverlayStatusRow = false;

        private final NotificationStore.Listener notificationListener =
                () -> handler.post(this::refreshForOverlayChange);

        /** Keeps the overlay clock/battery fresh while visible. */
        private final Runnable overlayTick = new Runnable() {
            @Override public void run() {
                if (!visible || !surfaceReady || !screenOn) return;
                refreshForOverlayChange();
                handler.postDelayed(this, 30_000L);
            }
        };

        private AudioManager audioManager;
        private AudioFocusRequest focusRequest;
        private boolean focusHeld = false;
        private boolean focusLost = false; // muted because another app has focus

        // Long-press gesture tracking. pressPointers maps pointer id to
        // its start position; any pointer wandering beyond the touch
        // threshold cancels the gesture, as does lifting early.
        private final Map<Integer, float[]> pressPointers = new HashMap<>();
        private boolean pressActive = false;
        private boolean pressFired = false;
        private boolean pressCancelled = false;
        private long pressStartMs = 0;

        VideoEngine() {
            synchronized (AUDIO_LOCK) {
                engineId = nextEngineId++;
            }
        }

        private final AudioManager.OnAudioFocusChangeListener focusListener =
                change -> {
                    if (change == AudioManager.AUDIOFOCUS_GAIN) {
                        focusLost = false;
                        focusHeld = true;
                        applyAudioAndSpeed();
                    } else {
                        // LOSS / LOSS_TRANSIENT / CAN_DUCK: mute immediately
                        // so we never mix with the other app's sound.
                        focusLost = true;
                        if (change == AudioManager.AUDIOFOCUS_LOSS) {
                            focusHeld = false;
                        }
                        applyVolumeOnly(0f);
                    }
                };

        private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                    // Cut sound and playback NOW, do not wait for the
                    // visibility signal (which some OEMs delay). Releasing
                    // the player guarantees silence.
                    screenOn = false;
                    cancelPressGesture();
                    savePosition(slot);
                    stopAndReleasePlayer();
                    silenceAudio();
                    handler.removeCallbacks(gradientRunnable);
                    slot = isPreview() ? determineSlot() : Prefs.SLOT_LOCK;
                    displayedPath = null;
                } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                    screenOn = true;
                    String target = determineSlot();
                    if (!target.equals(slot)) {
                        switchSlot(target);
                    } else if (visible) {
                        if (!Prefs.isPaused(VideoWallpaperService.this, slot)) {
                            maybeAutoSwitch();
                        }
                        showCurrent();
                    }
                } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                    // Device unlocked: cut lock-slot sound first, show home.
                    // The setter preview stays on its requested slot.
                    screenOn = true;
                    switchSlot(isPreview() ? determineSlot() : Prefs.SLOT_HOME);
                }
            }
        };

        /**
         * Fires when a steady hold reaches its duration: one finger for
         * ~1.5s, or two fingers together for ~0.8s. Toggles the manual
         * freeze of the currently shown slot exactly once per press; the
         * finger(s) must lift before it can fire again.
         */
        private final Runnable longPressRunnable = new Runnable() {
            @Override public void run() {
                if (!pressActive || pressFired || pressCancelled) return;
                if (!visible || !screenOn || isPreview()) return;
                if (pressPointers.isEmpty() || pressPointers.size() > 2) return;
                pressFired = true;
                toggleManualPause();
            }
        };

        /** Cancel any pending long press (movement, lift, hide, ...). */
        private void cancelPressGesture() {
            handler.removeCallbacks(longPressRunnable);
            pressActive = false;
            pressFired = false;
            pressCancelled = false;
            pressPointers.clear();
        }

        private final Runnable gradientRunnable = new Runnable() {
            @Override public void run() {
                if (!visible || !surfaceReady || !screenOn || !gradientMode) return;
                if (Prefs.isPaused(VideoWallpaperService.this, slot)) return;
                drawGradient();
                handler.postDelayed(this, 50);
            }
        };

        @Override
        public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            Prefs.ensureMigrated(VideoWallpaperService.this);
            setTouchEventsEnabled(true);
            audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            Prefs.get(VideoWallpaperService.this)
                    .registerOnSharedPreferenceChangeListener(this);
            NotificationStore.addListener(notificationListener);
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            try {
                // These are protected system broadcasts (other apps cannot
                // send them), so EXPORTED is safe and satisfies Android 14.
                if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(screenReceiver, filter,
                            Context.RECEIVER_EXPORTED);
                } else {
                    registerReceiver(screenReceiver, filter);
                }
            } catch (Exception ignored) {}
            slot = determineSlot();
        }

        @Override
        public void onDestroy() {
            try { unregisterReceiver(screenReceiver); } catch (Exception ignored) {}
            Prefs.get(VideoWallpaperService.this)
                    .unregisterOnSharedPreferenceChangeListener(this);
            NotificationStore.removeListener(notificationListener);
            handler.removeCallbacks(overlayTick);
            recycleOverlay();
            handler.removeCallbacks(gradientRunnable);
            cancelPressGesture();
            savePosition(slot);
            stopAndReleasePlayer();
            silenceAudio();
            releaseOriginalRenderer();
            recycleBitmap();
            super.onDestroy();
        }

        @Override
        public void onSurfaceCreated(SurfaceHolder holder) {
            super.onSurfaceCreated(holder);
            surfaceReady = true;
            slot = determineSlot();
            showCurrent();
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int w, int h) {
            super.onSurfaceChanged(holder, format, w, h);
            File cur = Prefs.currentFile(VideoWallpaperService.this, slot);
            if (cur != null && Prefs.isImageFile(cur)) {
                drawImage(cur);
            } else if (cur != null) {
                if (originalRenderer != null) originalRenderer.resize(w, h);
                applyScaling();
            } else if (visible) {
                handler.removeCallbacks(gradientRunnable);
                if (Prefs.isPaused(VideoWallpaperService.this, slot)) {
                    drawGradient();
                } else {
                    handler.post(gradientRunnable);
                }
            }
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            surfaceReady = false;
            handler.removeCallbacks(gradientRunnable);
            cancelPressGesture();
            savePosition(slot);
            stopAndReleasePlayer();
            silenceAudio();
            releaseOriginalRenderer();
            displayedPath = null;
            super.onSurfaceDestroyed(holder);
        }

        @Override
        public void onVisibilityChanged(boolean isVisible) {
            visible = isVisible;
            if (visible) {
                handler.removeCallbacks(overlayTick);
                handler.postDelayed(overlayTick, 30_000L);
                screenOn = true;
                String target = determineSlot();
                if (!target.equals(slot)) {
                    switchSlot(target);
                    return;
                }
                // A manual long-press freeze survives screen off/on: do not
                // auto-switch or resume while the user froze this slot.
                if (!Prefs.isPaused(VideoWallpaperService.this, slot)) {
                    maybeAutoSwitch();
                }
                showCurrent();
            } else {
                // Entering an app: stop playback and sound immediately,
                // a real pause of the player, not just muting.
                handler.removeCallbacks(overlayTick);
                handler.removeCallbacks(gradientRunnable);
                cancelPressGesture();
                savePosition(slot);
                pausePlayer();
                silenceAudio();
            }
        }

        /**
         * Long-press gesture only. Ordinary touches and taps do nothing.
         * A steady one-finger hold of ~1.5s, or a steady two-finger hold
         * of ~0.8s, toggles the manual freeze of the shown slot. Moving
         * beyond the touch threshold, lifting early, or putting down a
         * third finger cancels the gesture until every finger lifts.
         */
        @Override
        public void onTouchEvent(MotionEvent event) {
            super.onTouchEvent(event);
            if (isPreview()) return;
            int action = event.getActionMasked();
            int index = event.getActionIndex();
            switch (action) {
                case MotionEvent.ACTION_DOWN: {
                    cancelPressGesture();
                    pressActive = true;
                    pressStartMs = System.currentTimeMillis();
                    pressPointers.put(event.getPointerId(index), new float[]{
                            event.getX(index), event.getY(index)});
                    handler.postDelayed(longPressRunnable, LONG_PRESS_MS);
                    break;
                }
                case MotionEvent.ACTION_POINTER_DOWN: {
                    if (!pressActive || pressFired || pressCancelled) break;
                    pressPointers.put(event.getPointerId(index), new float[]{
                            event.getX(index), event.getY(index)});
                    handler.removeCallbacks(longPressRunnable);
                    if (pressPointers.size() == 2) {
                        // Two fingers together: shorter hold, and the
                        // launcher/lock-screen long-press menu usually
                        // does not trigger for two fingers.
                        handler.postDelayed(longPressRunnable,
                                TWO_FINGER_PRESS_MS);
                    } else {
                        // Third finger: not our gesture; wait for all up.
                        pressCancelled = true;
                    }
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (!pressActive || pressFired || pressCancelled) break;
                    float slop = ViewConfiguration
                            .get(VideoWallpaperService.this)
                            .getScaledTouchSlop() * 2f;
                    for (int i = 0; i < event.getPointerCount(); i++) {
                        float[] start = pressPointers.get(event.getPointerId(i));
                        if (start == null) continue;
                        float dx = event.getX(i) - start[0];
                        float dy = event.getY(i) - start[1];
                        if (dx * dx + dy * dy > slop * slop) {
                            // Swiping/scrolling: cancel until all lift.
                            handler.removeCallbacks(longPressRunnable);
                            pressCancelled = true;
                            break;
                        }
                    }
                    break;
                }
                case MotionEvent.ACTION_POINTER_UP: {
                    pressPointers.remove(event.getPointerId(index));
                    if (!pressActive || pressFired || pressCancelled) break;
                    handler.removeCallbacks(longPressRunnable);
                    if (pressPointers.size() == 1) {
                        // One of two fingers lifted early: the remaining
                        // finger must still complete the one-finger hold
                        // measured from the original press start.
                        long remaining = pressStartMs + LONG_PRESS_MS
                                - System.currentTimeMillis();
                        if (remaining > 0) {
                            handler.postDelayed(longPressRunnable, remaining);
                        }
                    }
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    cancelPressGesture();
                    break;
                default:
                    break;
            }
        }

        @Override
        public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
            if (key == null) return;
            if (Prefs.KEY_PREVIEW_SLOT.equals(key)) {
                if (isPreview()) {
                    String target = determineSlot();
                    if (!target.equals(slot)) switchSlot(target);
                    else if (surfaceReady) showCurrent();
                }
                return;
            }
            if (key.endsWith(Prefs.S_SAVED_POS) || key.endsWith(Prefs.S_SAVED_PATH)
                    || key.endsWith(Prefs.S_LAST_SWITCH)) {
                return; // bookkeeping written by the engine itself
            }
            if (!surfaceReady) return;
            File cur = Prefs.currentFile(VideoWallpaperService.this, slot);
            String path = cur == null ? null : cur.getAbsolutePath();
            boolean sameMedia = path == null
                    ? displayedPath == null : path.equals(displayedPath);
            if (!sameMedia) {
                // Media for the shown slot changed: previous player is fully
                // released inside showCurrent before the next one starts.
                showCurrent();
                return;
            }
            // Same media: settings may have changed.
            if (cur == null) {
                if (visible && surfaceReady) drawGradient();
            } else if (Prefs.isImageFile(cur)) {
                drawImage(cur); // display mode may have changed
            } else if (cur != null) {
                boolean wantGl = wantGlPath(slot);
                if (wantGl != playingOriginal && player != null) {
                    // Crossing into/out of the GL path (original mode,
                    // effect, dimming or overlay) changes the render
                    // target: reload the player onto the right surface.
                    showCurrent();
                    return;
                }
                applyScaling();
                if (playingOriginal) drawGlFrame();
                applyAudioAndSpeed();
                boolean paused = Prefs.isPaused(VideoWallpaperService.this, slot);
                if (paused) {
                    pausePlayer();
                    silenceAudio();
                } else if (visible && screenOn && prepared && player != null) {
                    try { if (!player.isPlaying()) player.start(); }
                    catch (Exception ignored) {}
                    applyAudioAndSpeed();
                }
            }
        }

        // ---------- Slot switching (home vs lock) ----------

        private boolean isLocked() {
            try {
                KeyguardManager km = (KeyguardManager)
                        getSystemService(Context.KEYGUARD_SERVICE);
                return km != null && (km.isKeyguardLocked() || km.isDeviceLocked());
            } catch (Exception e) {
                return false;
            }
        }

        private String determineSlot() {
            // 3.2: the system setter preview shows the slot whose tab
            // launched it (saved before opening the setter), so tapping
            // "تعيين خلفية القفل" previews the lock media/settings,
            // not the home ones. Preview is always silent.
            if (isPreview()) {
                return Prefs.getPreviewSlot(VideoWallpaperService.this);
            }
            return isLocked() ? Prefs.SLOT_LOCK : Prefs.SLOT_HOME;
        }

        /**
         * Switch the displayed slot. The previous slot's sound is cut and
         * its player fully released before the next slot starts, so the two
         * slots can never be heard together, not even for a moment.
         */
        private void switchSlot(String target) {
            if (target.equals(slot) && displayedPath != null) {
                if (visible) showCurrent();
                return;
            }
            cancelPressGesture();
            savePosition(slot);
            stopAndReleasePlayer();
            silenceAudio();
            handler.removeCallbacks(gradientRunnable);
            slot = target;
            displayedPath = null;
            if (visible && surfaceReady) {
                if (!Prefs.isPaused(VideoWallpaperService.this, slot)) {
                    maybeAutoSwitch();
                }
                showCurrent();
            }
        }

        // ---------- Manual freeze (long press), per slot ----------

        private void toggleManualPause() {
            Context c = VideoWallpaperService.this;
            boolean paused = Prefs.isPaused(c, slot);
            String where = Prefs.SLOT_LOCK.equals(slot)
                    ? "خلفية القفل" : "خلفية الرئيسية";
            if (paused) {
                Prefs.get(c).edit()
                        .putBoolean(Prefs.key(slot, Prefs.S_PAUSED), false).apply();
                toast("استُؤنفت " + where + " ▶");
                showCurrent();
            } else {
                savePosition(slot);
                Prefs.get(c).edit()
                        .putBoolean(Prefs.key(slot, Prefs.S_PAUSED), true).apply();
                toast("أُوقفت " + where + " مؤقتًا ⏸");
                handler.removeCallbacks(gradientRunnable);
                pausePlayer();
                silenceAudio();
                if (gradientMode && visible && surfaceReady) {
                    drawGradient(); // leave one frozen frame on screen
                }
            }
        }

        /** Persist the current playback position for a slot. */
        private void savePosition(String forSlot) {
            if (isPreview()) return; // preview must not move real positions
            if (player == null || !prepared || playingPath == null) return;
            if (!forSlot.equals(slot)) return;
            try {
                int pos = player.getCurrentPosition();
                Prefs.get(VideoWallpaperService.this).edit()
                        .putInt(Prefs.key(forSlot, Prefs.S_SAVED_POS), Math.max(0, pos))
                        .putString(Prefs.key(forSlot, Prefs.S_SAVED_PATH), playingPath)
                        .apply();
            } catch (Exception ignored) {}
        }

        private void toast(String msg) {
            try {
                Toast.makeText(VideoWallpaperService.this, msg,
                        Toast.LENGTH_SHORT).show();
            } catch (Exception ignored) {}
        }

        // ---------- Playlist, per slot ----------

        private void maybeAutoSwitch() {
            if (isPreview()) return; // preview never advances the playlist
            Context c = VideoWallpaperService.this;
            int minutes = Prefs.getAutoMin(c, slot);
            if (minutes <= 0) return;
            if (Prefs.playlistFiles(c, slot).size() < 2) return;
            SharedPreferences sp = Prefs.get(c);
            long last = sp.getLong(Prefs.key(slot, Prefs.S_LAST_SWITCH), 0);
            long now = System.currentTimeMillis();
            if (last == 0) {
                sp.edit().putLong(Prefs.key(slot, Prefs.S_LAST_SWITCH), now).apply();
            } else if (now - last >= minutes * 60_000L) {
                advancePlaylist();
            }
        }

        private void advancePlaylist() {
            Context c = VideoWallpaperService.this;
            List<File> files = Prefs.playlistFiles(c, slot);
            if (files.size() < 2) return;
            int idx = (Prefs.getIndex(c, slot) + 1) % files.size();
            // Switching media clears this slot's manual freeze and starts
            // the next item from its beginning. The preference listener
            // reloads; showCurrent below is a no-op if it already did.
            Prefs.get(c).edit()
                    .putInt(Prefs.key(slot, Prefs.S_INDEX), idx)
                    .putBoolean(Prefs.key(slot, Prefs.S_PAUSED), false)
                    .remove(Prefs.key(slot, Prefs.S_SAVED_POS))
                    .remove(Prefs.key(slot, Prefs.S_SAVED_PATH))
                    .putLong(Prefs.key(slot, Prefs.S_LAST_SWITCH),
                            System.currentTimeMillis())
                    .apply();
            showCurrent();
        }

        // ---------- Showing current slot media ----------

        private void showCurrent() {
            if (!surfaceReady) return;
            Context c = VideoWallpaperService.this;
            File file = Prefs.currentFile(c, slot);
            if (file == null) {
                stopAndReleasePlayer();
                silenceAudio();
                releaseOriginalRenderer();
                displayedPath = null;
                gradientMode = true;
                if (visible && screenOn) {
                    handler.removeCallbacks(gradientRunnable);
                    if (Prefs.isPaused(c, slot)) drawGradient();
                    else handler.post(gradientRunnable);
                }
                return;
            }
            gradientMode = false;
            handler.removeCallbacks(gradientRunnable);
            if (Prefs.isImageFile(file)) {
                stopAndReleasePlayer();
                silenceAudio();
                releaseOriginalRenderer();
                displayedPath = file.getAbsolutePath();
                drawImage(file);
                return;
            }
            // Video.
            String path = file.getAbsolutePath();
            boolean wantGl = wantGlPath(slot);
            if (player != null && path.equals(playingPath)
                    && wantGl == playingOriginal) {
                displayedPath = path;
                applyScaling();
                boolean shouldPlay = visible && screenOn && !Prefs.isPaused(c, slot);
                if (shouldPlay && prepared) {
                    try { player.start(); } catch (Exception ignored) {}
                    applyAudioAndSpeed();
                } else {
                    pausePlayer();
                    silenceAudio();
                }
                return;
            }
            // Different media (or original<->other mode switch): fully
            // stop/release the previous player and its sound before
            // creating the next one. No overlap, ever.
            stopAndReleasePlayer();
            silenceAudio();
            displayedPath = path;
            playingOriginal = false;
            try {
                player = new MediaPlayer();
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build());
                android.view.Surface target = null;
                if (wantGl) {
                    // GL path: original-size layout, colour effect,
                    // glass dimming and/or themed overlay. If GL setup
                    // fails on this device, fall back to the direct
                    // surface (plain display mode, no effect/dimming/
                    // overlay over video).
                    Point size = displaySize();
                    ensureSurfaceSize(size.x, size.y);
                    if (originalRenderer == null) {
                        originalRenderer = new OriginalVideoRenderer();
                    }
                    if (!originalRenderer.isReady()) {
                        originalRenderer.init(
                                getSurfaceHolder().getSurface(),
                                size.x, size.y);
                    }
                    if (originalRenderer.isReady()) {
                        target = originalRenderer.createPlayerSurface(
                                () -> drawGlFrame(), handler);
                    }
                    if (target != null) {
                        playingOriginal = true;
                    } else {
                        releaseOriginalRenderer();
                    }
                } else {
                    releaseOriginalRenderer();
                }
                player.setSurface(target != null
                        ? target : getSurfaceHolder().getSurface());
                player.setDataSource(path);
                player.setLooping(true);
                try { player.setVolume(0f, 0f); } catch (Exception ignored) {}
                playingPath = path;
                final MediaPlayer mp = player;
                final String forSlot = slot;
                player.setOnPreparedListener(preparedPlayer -> {
                    if (player != mp) return; // stale player, already replaced
                    prepared = true;
                    applyScaling();
                    SharedPreferences sp = Prefs.get(c);
                    int pos = 0;
                    if (path.equals(sp.getString(
                            Prefs.key(forSlot, Prefs.S_SAVED_PATH), null))) {
                        pos = sp.getInt(Prefs.key(forSlot, Prefs.S_SAVED_POS), 0);
                    }
                    boolean paused = Prefs.isPaused(c, forSlot);
                    try {
                        if (pos > 0 || paused) {
                            mp.seekTo(pos, MediaPlayer.SEEK_CLOSEST);
                        }
                    } catch (Exception ignored) {}
                    if (visible && screenOn && !paused
                            && forSlot.equals(slot)) {
                        try { mp.start(); } catch (Exception ignored) {}
                        applyAudioAndSpeed();
                    } else {
                        silenceAudio();
                    }
                });
                player.setOnErrorListener((mp2, what, extra) -> {
                    if (player == mp2) {
                        stopAndReleasePlayer();
                        silenceAudio();
                        releaseOriginalRenderer();
                        displayedPath = null;
                        gradientMode = true;
                        if (visible && screenOn
                                && !Prefs.isPaused(c, slot)) {
                            handler.post(gradientRunnable);
                        }
                    }
                    return true;
                });
                player.prepareAsync();
            } catch (Exception e) {
                stopAndReleasePlayer();
                silenceAudio();
                releaseOriginalRenderer();
                displayedPath = null;
                gradientMode = true;
                if (visible && screenOn && !Prefs.isPaused(c, slot)) {
                    handler.post(gradientRunnable);
                }
            }
        }

        // ---------- Audio discipline ----------

        private boolean claimAudioOwnership() {
            if (isPreview()) return false; // chooser preview is always silent
            synchronized (AUDIO_LOCK) {
                if (audioOwnerId == 0 || audioOwnerId == engineId) {
                    audioOwnerId = engineId;
                    return true;
                }
                return false;
            }
        }

        private void releaseAudioOwnership() {
            synchronized (AUDIO_LOCK) {
                if (audioOwnerId == engineId) audioOwnerId = 0;
            }
        }

        /** True only when this engine may actually be heard right now. */
        private boolean mayBeAudible() {
            Context c = VideoWallpaperService.this;
            return visible && screenOn && !isPreview()
                    && !Prefs.isPaused(c, slot)
                    && Prefs.getSound(c, slot)
                    && player != null;
        }

        /**
         * Applies the slot's sound switch + speed to the live player.
         * Sound is heard only when visible, screen on, not frozen, the
         * slot's switch is on, this engine owns audio, and we hold audio
         * focus; in every other case volume is zero and focus is released.
         */
        private void applyAudioAndSpeed() {
            if (player == null) return;
            if (mayBeAudible() && claimAudioOwnership()) {
                requestFocus();
                float vol = focusLost ? 0f : 1f;
                applyVolumeOnly(vol);
            } else {
                applyVolumeOnly(0f);
                abandonFocus();
                releaseAudioOwnership();
            }
            if (!prepared) return;
            try {
                float speed = Prefs.getSpeed(VideoWallpaperService.this, slot);
                player.setPlaybackParams(new PlaybackParams().setSpeed(speed));
            } catch (Exception ignored) {
                // Some codecs reject speed changes; playback continues at 1x.
            }
            // Changing speed must never unfreeze a paused/hidden wallpaper.
            try {
                boolean shouldPlay = visible && screenOn
                        && !Prefs.isPaused(VideoWallpaperService.this, slot);
                if (!shouldPlay && player.isPlaying()) player.pause();
            } catch (Exception ignored) {}
        }

        private void applyVolumeOnly(float vol) {
            if (player == null) return;
            try { player.setVolume(vol, vol); } catch (Exception ignored) {}
        }

        private void requestFocus() {
            if (audioManager == null || focusHeld) return;
            try {
                if (focusRequest == null) {
                    focusRequest = new AudioFocusRequest.Builder(
                            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                                    .build())
                            .setOnAudioFocusChangeListener(focusListener, handler)
                            .setWillPauseWhenDucked(true)
                            .build();
                }
                int result = audioManager.requestAudioFocus(focusRequest);
                if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    focusHeld = true;
                    focusLost = false;
                } else {
                    // e.g. during a call: stay muted rather than mix.
                    focusHeld = false;
                    focusLost = true;
                }
            } catch (Exception ignored) {
                focusLost = true;
            }
        }

        private void abandonFocus() {
            if (audioManager != null && focusRequest != null && focusHeld) {
                try { audioManager.abandonAudioFocusRequest(focusRequest); }
                catch (Exception ignored) {}
            }
            focusHeld = false;
            focusLost = false;
        }

        /** Cut all sound from this engine and give focus/ownership back. */
        private void silenceAudio() {
            applyVolumeOnly(0f);
            abandonFocus();
            releaseAudioOwnership();
        }

        private void pausePlayer() {
            try {
                if (player != null && prepared && player.isPlaying()) {
                    player.pause();
                }
            } catch (Exception ignored) {}
        }

        private void stopAndReleasePlayer() {
            if (player != null) {
                try { player.setVolume(0f, 0f); } catch (Exception ignored) {}
                try { player.stop(); } catch (Exception ignored) {}
                try { player.release(); } catch (Exception ignored) {}
                player = null;
            }
            prepared = false;
            playingPath = null;
            playingOriginal = false;
        }

        private void releaseOriginalRenderer() {
            if (originalRenderer != null) {
                originalRenderer.release();
                originalRenderer = null;
            }
            playingOriginal = false;
        }

        /** True when this slot's video must render through OpenGL. */
        private boolean wantGlPath(String forSlot) {
            Context c = VideoWallpaperService.this;
            return Prefs.getScale(c, forSlot) == Prefs.SCALE_ORIGINAL
                    || Effects.isActive(c, forSlot)
                    || Prefs.getTransparency(c, forSlot) > 0
                    || OverlayDrawer.overlayWanted(c, forSlot);
        }

        /** Current themed overlay bitmap, rebuilt only when it changes. */
        private Bitmap overlayBitmap() {
            // Called per video frame: throttle the (relatively costly)
            // cache-key computation; notification changes bypass it.
            Context c = VideoWallpaperService.this;
            long now = System.currentTimeMillis();
            if (now - lastOverlayCheckMs < 5_000L
                    && NotificationStore.version()
                            == lastOverlayNotifVersion
                    && slot.equals(lastOverlaySlot)
                    && Prefs.getNotifTheme(c) == lastOverlayTheme
                    && Prefs.getNotifTransparency(c)
                            == lastOverlayTransparency
                    && Prefs.isStatusRowOn(c) == lastOverlayStatusRow) {
                return overlayBitmap;
            }
            lastOverlayCheckMs = now;
            lastOverlayNotifVersion = NotificationStore.version();
            lastOverlaySlot = slot;
            lastOverlayTheme = Prefs.getNotifTheme(c);
            lastOverlayTransparency = Prefs.getNotifTransparency(c);
            lastOverlayStatusRow = Prefs.isStatusRowOn(c);
            Point size = displaySize();
            String key = OverlayDrawer.cacheKey(c, slot, size.x, size.y);
            if (key == null) {
                recycleOverlay();
                return null;
            }
            if (!key.equals(overlayCacheKey) || overlayBitmap == null
                    || overlayBitmap.isRecycled()) {
                recycleOverlay();
                overlayBitmap = OverlayDrawer.build(c, slot, size.x, size.y);
                overlayCacheKey = key;
                overlayVersion++;
            }
            return overlayBitmap;
        }

        private void recycleOverlay() {
            if (overlayBitmap != null && !overlayBitmap.isRecycled()) {
                overlayBitmap.recycle();
            }
            overlayBitmap = null;
            overlayCacheKey = null;
        }

        /**
         * Draw the glass dimming layer + themed overlay over a Canvas
         * frame (image / gradient). Video gets the same layers in GL.
         */
        private void drawDimAndOverlay(Canvas canvas) {
            Context c = VideoWallpaperService.this;
            int dimAlpha = Prefs.dimAlphaFor(
                    Prefs.getTransparency(c, slot));
            if (dimAlpha > 0) {
                canvas.drawColor(Color.argb(dimAlpha, 0, 0, 0));
            }
            Bitmap overlay = overlayBitmap();
            if (overlay != null && !overlay.isRecycled()) {
                canvas.drawBitmap(overlay, 0, 0,
                        new Paint(Paint.FILTER_BITMAP_FLAG));
            }
        }

        /**
         * Overlay content changed (notification arrived/removed, clock
         * tick, theme change): redraw whatever is on screen, reloading
         * the video onto the GL path if the overlay just appeared.
         */
        private void refreshForOverlayChange() {
            if (!visible || !surfaceReady || !screenOn) return;
            Context c = VideoWallpaperService.this;
            File cur = Prefs.currentFile(c, slot);
            if (cur == null) {
                drawGradient();
            } else if (Prefs.isImageFile(cur)) {
                drawImage(cur);
            } else if (player != null) {
                if (wantGlPath(slot) != playingOriginal) {
                    showCurrent();
                } else if (playingOriginal) {
                    drawGlFrame();
                }
            }
        }

        /** Draw the latest GL frame (called per video frame). */
        private void drawGlFrame() {
            if (originalRenderer == null || player == null || !prepared) return;
            if (!surfaceReady || !visible || !screenOn) return;
            Context c = VideoWallpaperService.this;
            Point size = displaySize();
            try {
                originalRenderer.draw(player.getVideoWidth(),
                        player.getVideoHeight(), size.x, size.y,
                        Prefs.getScale(c, slot),
                        Effects.isActive(c, slot)
                                ? Effects.matrixFor(c, slot) : null,
                        Prefs.dimAlphaFor(Prefs.getTransparency(c, slot)),
                        overlayBitmap(), overlayVersion);
            } catch (Exception ignored) {}
        }

        private void applyScaling() {
            if (player == null) return;
            int mode = Prefs.getScale(VideoWallpaperService.this, slot);
            try {
                if (playingOriginal && originalRenderer != null) {
                    // GL path handles every display mode itself.
                    Point size = displaySize();
                    ensureSurfaceSize(size.x, size.y);
                    originalRenderer.setBufferSize(
                            player.getVideoWidth(),
                            player.getVideoHeight());
                    drawGlFrame();
                    return;
                }
                switch (mode) {
                    case Prefs.SCALE_ORIGINAL: {
                        {
                            // GL unavailable on this device: documented
                            // fallback, whole video fitted, black bars.
                            Point size = displaySize();
                            ensureSurfaceSize(size.x, size.y);
                            player.setVideoScalingMode(
                                    MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT);
                        }
                        break;
                    }
                    case 1: // fit whole video (letterbox)
                        player.setVideoScalingMode(
                                MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT);
                        break;
                    case 2: { // stretch: size the buffer to the video itself
                        int vw = player.getVideoWidth();
                        int vh = player.getVideoHeight();
                        if (vw > 0 && vh > 0) {
                            getSurfaceHolder().setFixedSize(vw, vh);
                        }
                        player.setVideoScalingMode(
                                MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT);
                        break;
                    }
                    default: // 0 = fill screen with cropping
                        Point size = displaySize();
                        ensureSurfaceSize(size.x, size.y);
                        player.setVideoScalingMode(
                                MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING);
                        break;
                }
            } catch (Exception ignored) {}
        }


        /** Resize the surface buffer only when it actually differs. */
        private void ensureSurfaceSize(int w, int h) {
            if (w <= 0 || h <= 0) return;
            try {
                Rect frame = getSurfaceHolder().getSurfaceFrame();
                if (frame.width() != w || frame.height() != h) {
                    getSurfaceHolder().setFixedSize(w, h);
                }
            } catch (Exception ignored) {}
        }

        private Point displaySize() {
            try {
                WindowManager wm = (WindowManager)
                        getSystemService(Context.WINDOW_SERVICE);
                Display display = wm.getDefaultDisplay();
                Point p = new Point();
                display.getRealSize(p);
                return p;
            } catch (Exception e) {
                return new Point(0, 0);
            }
        }

        // ---------- Image rendering ----------

        private void recycleBitmap() {
            if (cachedBitmap != null) {
                cachedBitmap.recycle();
                cachedBitmap = null;
                cachedBitmapPath = null;
            }
            if (cachedBlurBitmap != null) {
                cachedBlurBitmap.recycle();
                cachedBlurBitmap = null;
                cachedBlurPath = null;
            }
            cachedOriginalW = 0;
            cachedOriginalH = 0;
        }

        /** Tiny copy of the image; drawn full-screen it reads as blurred. */
        private Bitmap blurredCopy(Bitmap bmp, String path) {
            if (cachedBlurBitmap != null && path.equals(cachedBlurPath)
                    && !cachedBlurBitmap.isRecycled()) {
                return cachedBlurBitmap;
            }
            if (cachedBlurBitmap != null) cachedBlurBitmap.recycle();
            cachedBlurBitmap = null;
            cachedBlurPath = null;
            try {
                int tw = 28;
                int th = Math.max(1, (int) (28f * bmp.getHeight()
                        / Math.max(1, bmp.getWidth())));
                cachedBlurBitmap = Bitmap.createScaledBitmap(bmp, tw, th, true);
                cachedBlurPath = path;
                return cachedBlurBitmap;
            } catch (Exception e) {
                return null;
            }
        }

        /** Decode downsampled to roughly screen size, honouring EXIF rotation. */
        private Bitmap loadBitmap(File file) {
            String path = file.getAbsolutePath();
            if (cachedBitmap != null && path.equals(cachedBitmapPath)
                    && !cachedBitmap.isRecycled()) {
                return cachedBitmap;
            }
            recycleBitmap();
            try {
                Point size = displaySize();
                int targetW = Math.max(1, size.x);
                int targetH = Math.max(1, size.y);
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(path, bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
                cachedOriginalW = bounds.outWidth;
                cachedOriginalH = bounds.outHeight;
                int sample = 1;
                while (bounds.outWidth / (sample * 2) >= targetW
                        && bounds.outHeight / (sample * 2) >= targetH) {
                    sample *= 2;
                }
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                Bitmap bmp = BitmapFactory.decodeFile(path, opts);
                if (bmp == null) return null;
                bmp = applyExifRotation(path, bmp);
                cachedBitmap = bmp;
                cachedBitmapPath = path;
                return bmp;
            } catch (OutOfMemoryError | Exception e) {
                return null;
            }
        }

        private Bitmap applyExifRotation(String path, Bitmap bmp) {
            try {
                if (Build.VERSION.SDK_INT < 24) return bmp;
                ExifInterface exif = new ExifInterface(path);
                int orientation = exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL);
                Matrix m = new Matrix();
                switch (orientation) {
                    case ExifInterface.ORIENTATION_ROTATE_90: m.postRotate(90); break;
                    case ExifInterface.ORIENTATION_ROTATE_180: m.postRotate(180); break;
                    case ExifInterface.ORIENTATION_ROTATE_270: m.postRotate(270); break;
                    case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                        m.postScale(-1, 1); break;
                    case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                        m.postScale(1, -1); break;
                    case ExifInterface.ORIENTATION_TRANSPOSE:
                        m.postRotate(90); m.postScale(-1, 1); break;
                    case ExifInterface.ORIENTATION_TRANSVERSE:
                        m.postRotate(270); m.postScale(-1, 1); break;
                    default: return bmp;
                }
                Bitmap rotated = Bitmap.createBitmap(
                        bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
                if (rotated != bmp) bmp.recycle();
                if (rotated.getWidth() != bmp.getWidth()
                        || rotated.getHeight() != bmp.getHeight()) {
                    int t = cachedOriginalW;
                    cachedOriginalW = cachedOriginalH;
                    cachedOriginalH = t;
                }
                return rotated;
            } catch (Exception e) {
                return bmp;
            }
        }

        private void drawImage(File file) {
            if (!surfaceReady) return;
            Bitmap bmp = loadBitmap(file);
            if (bmp == null) {
                // Undecodable image: animated gradient instead of a crash.
                gradientMode = true;
                if (visible && screenOn
                        && !Prefs.isPaused(VideoWallpaperService.this, slot)) {
                    handler.removeCallbacks(gradientRunnable);
                    handler.post(gradientRunnable);
                } else {
                    drawGradient();
                }
                return;
            }
            // Undo any fixed size a stretched video may have set.
            Point size = displaySize();
            ensureSurfaceSize(size.x, size.y);
            SurfaceHolder holder = getSurfaceHolder();
            Canvas canvas = null;
            try {
                canvas = holder.lockCanvas();
                if (canvas == null) return;
                int w = canvas.getWidth(), h = canvas.getHeight();
                canvas.drawColor(Color.BLACK);
                int bw = bmp.getWidth(), bh = bmp.getHeight();
                int mode = Prefs.getScale(VideoWallpaperService.this, slot);
                Rect src = null;
                RectF dst;
                Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
                ColorMatrixColorFilter effect = Effects.colorFilter(
                        VideoWallpaperService.this, slot);
                if (effect != null) paint.setColorFilter(effect);
                if (mode == Prefs.SCALE_ORIGINAL) {
                    // Blurred, darkened copy fills the screen; the sharp
                    // image sits centred at natural size (shrunk only to
                    // fit whole when larger than the screen).
                    Bitmap blur = blurredCopy(bmp, file.getAbsolutePath());
                    if (blur != null) {
                        float bs = Math.max((float) w / blur.getWidth(),
                                (float) h / blur.getHeight());
                        float bw2 = blur.getWidth() * bs;
                        float bh2 = blur.getHeight() * bs;
                        canvas.drawBitmap(blur, null, new RectF(
                                (w - bw2) / 2f, (h - bh2) / 2f,
                                (w + bw2) / 2f, (h + bh2) / 2f), paint);
                        canvas.drawColor(0x66000000);
                    }
                    float natW = cachedOriginalW > 0
                            ? cachedOriginalW : bw;
                    float natH = cachedOriginalH > 0
                            ? cachedOriginalH : bh;
                    float fit = Math.min(w / natW, h / natH);
                    if (fit < 1f) {
                        natW *= fit;
                        natH *= fit;
                    }
                    dst = new RectF((w - natW) / 2f, (h - natH) / 2f,
                            (w + natW) / 2f, (h + natH) / 2f);
                    canvas.drawBitmap(bmp, null, dst, paint);
                    return;
                }
                if (mode == 2) { // stretch
                    dst = new RectF(0, 0, w, h);
                } else if (mode == 1) { // fit whole image
                    float scale = Math.min((float) w / bw, (float) h / bh);
                    float dw = bw * scale, dh = bh * scale;
                    dst = new RectF((w - dw) / 2f, (h - dh) / 2f,
                            (w + dw) / 2f, (h + dh) / 2f);
                } else { // fill with centre crop
                    float scale = Math.max((float) w / bw, (float) h / bh);
                    float sw = w / scale, sh = h / scale;
                    float left = (bw - sw) / 2f, top = (bh - sh) / 2f;
                    src = new Rect((int) left, (int) top,
                            (int) (left + sw), (int) (top + sh));
                    dst = new RectF(0, 0, w, h);
                }
                canvas.drawBitmap(bmp, src, dst, paint);
            } catch (Exception ignored) {
            } finally {
                if (canvas != null) {
                    try { drawDimAndOverlay(canvas); }
                    catch (Exception ignored) {}
                    try { holder.unlockCanvasAndPost(canvas); }
                    catch (Exception ignored) {}
                }
            }
        }

        /** Animated gradient shown for a slot with no media chosen. */
        private void drawGradient() {
            if (!surfaceReady) return;
            Point size = displaySize();
            ensureSurfaceSize(size.x, size.y);
            SurfaceHolder holder = getSurfaceHolder();
            Canvas canvas = null;
            try {
                canvas = holder.lockCanvas();
                if (canvas == null) return;
                int w = canvas.getWidth(), h = canvas.getHeight();
                gradientPhase += 0.01f;
                boolean lock = Prefs.SLOT_LOCK.equals(slot);
                float baseHue = lock ? 265f : 210f;
                int c1 = Color.HSVToColor(new float[]{
                        (baseHue + gradientPhase * 40f) % 360f, 0.75f, 0.45f});
                int c2 = Color.HSVToColor(new float[]{
                        (baseHue + gradientPhase * 40f + 90f) % 360f, 0.8f, 0.25f});
                Paint paint = new Paint();
                paint.setShader(new LinearGradient(0, 0, w, h, c1, c2,
                        Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, w, h, paint);
                Paint circle = new Paint(Paint.ANTI_ALIAS_FLAG);
                circle.setColor(0x33FFFFFF);
                float cx = w * (0.5f + 0.3f * (float) Math.sin(gradientPhase * 2));
                float cy = h * (0.5f + 0.3f * (float) Math.cos(gradientPhase * 1.7));
                canvas.drawCircle(cx, cy, Math.min(w, h) * 0.28f, circle);
                circle.setColor(0x22FFFFFF);
                canvas.drawCircle(w - cx, h - cy, Math.min(w, h) * 0.18f, circle);
            } catch (Exception ignored) {
            } finally {
                if (canvas != null) {
                    try { drawDimAndOverlay(canvas); }
                    catch (Exception ignored) {}
                    try { holder.unlockCanvasAndPost(canvas); }
                    catch (Exception ignored) {}
                }
            }
        }
    }
}
