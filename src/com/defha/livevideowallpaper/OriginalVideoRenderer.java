package com.defha.livevideowallpaper;

import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.opengl.GLUtils;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * OpenGL renderer for the wallpaper engine (3.1). Originally built for
 * the "original size" display mode; now also used whenever a colour
 * effect, the glass-dimming transparency layer, or the themed overlay
 * (status row / lock clock) is active, because those cannot be
 * drawn over a MediaPlayer writing straight to the wallpaper surface.
 * MediaPlayer renders into a SurfaceTexture; each frame is drawn on
 * the wallpaper surface:
 *
 *   1. a full-screen, centre-cropped, blurred and darkened copy, so the
 *      area around the video is filled with the video itself instead of
 *      empty black bars, and
 *   2. the sharp video centred at its natural pixel size relative to the
 *      device screen (shrunk only as much as needed to fit whole when it
 *      is larger than the screen, aspect always preserved).
 *
 * All methods must be called on the same thread (the engine's main
 * thread). If EGL/GL setup fails, {@link #init} returns false and the
 * engine falls back to plain fit-with-black-bars for this mode.
 */
final class OriginalVideoRenderer {

    interface FrameListener {
        void onFrameAvailable();
    }

    private static final String VERTEX_SHADER =
            "attribute vec4 aPosition;\n"
            + "attribute vec2 aTexCoord;\n"
            + "uniform mat4 uTexMatrix;\n"
            + "uniform vec2 uUvScale;\n"
            + "uniform vec2 uUvOffset;\n"
            + "varying vec2 vTexCoord;\n"
            + "void main() {\n"
            + "  gl_Position = aPosition;\n"
            + "  vec2 uv = aTexCoord * uUvScale + uUvOffset;\n"
            + "  vTexCoord = (uTexMatrix * vec4(uv, 0.0, 1.0)).xy;\n"
            + "}\n";

    private static final String FRAGMENT_SHADER =
            "#extension GL_OES_EGL_image_external : require\n"
            + "precision mediump float;\n"
            + "varying vec2 vTexCoord;\n"
            + "uniform samplerExternalOES uTexture;\n"
            + "uniform vec2 uBlurStep;\n"
            + "uniform float uBrightness;\n"
            + "uniform mat4 uColorMatrix;\n"
            + "uniform vec3 uColorOffset;\n"
            + "void main() {\n"
            + "  vec4 c = texture2D(uTexture, vTexCoord);\n"
            + "  if (uBlurStep.x > 0.0 || uBlurStep.y > 0.0) {\n"
            + "    vec2 s = uBlurStep;\n"
            + "    c += texture2D(uTexture, vTexCoord + vec2( s.x, 0.0));\n"
            + "    c += texture2D(uTexture, vTexCoord + vec2(-s.x, 0.0));\n"
            + "    c += texture2D(uTexture, vTexCoord + vec2(0.0,  s.y));\n"
            + "    c += texture2D(uTexture, vTexCoord + vec2(0.0, -s.y));\n"
            + "    c += texture2D(uTexture, vTexCoord + vec2( s.x,  s.y));\n"
            + "    c += texture2D(uTexture, vTexCoord + vec2(-s.x,  s.y));\n"
            + "    c += texture2D(uTexture, vTexCoord + vec2( s.x, -s.y));\n"
            + "    c += texture2D(uTexture, vTexCoord + vec2(-s.x, -s.y));\n"
            + "    c += texture2D(uTexture, vTexCoord + vec2( 2.0*s.x, 0.0));\n"
            + "    c += texture2D(uTexture, vTexCoord + vec2(-2.0*s.x, 0.0));\n"
            + "    c += texture2D(uTexture, vTexCoord + vec2(0.0,  2.0*s.y));\n"
            + "    c += texture2D(uTexture, vTexCoord + vec2(0.0, -2.0*s.y));\n"
            + "    c /= 13.0;\n"
            + "  }\n"
            + "  vec3 rgb = c.rgb * uBrightness;\n"
            + "  rgb = (uColorMatrix * vec4(rgb, 1.0)).rgb\n"
            + "        + uColorOffset / 255.0;\n"
            + "  gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);\n"
            + "}\n";

    private static final String OVERLAY_VERTEX_SHADER =
            "attribute vec4 aPosition;\n"
            + "attribute vec2 aTexCoord;\n"
            + "varying vec2 vTexCoord;\n"
            + "void main() {\n"
            + "  gl_Position = aPosition;\n"
            + "  vTexCoord = aTexCoord;\n"
            + "}\n";

    private static final String OVERLAY_FRAGMENT_SHADER =
            "precision mediump float;\n"
            + "varying vec2 vTexCoord;\n"
            + "uniform sampler2D uOverlay;\n"
            + "uniform vec4 uSolidColor;\n"
            + "uniform float uUseTexture;\n"
            + "void main() {\n"
            + "  if (uUseTexture > 0.5) {\n"
            + "    gl_FragColor = texture2D(uOverlay, vTexCoord);\n"
            + "  } else {\n"
            + "    gl_FragColor = uSolidColor;\n"
            + "  }\n"
            + "}\n";

    private EGLDisplay eglDisplay = EGL14.EGL_NO_DISPLAY;
    private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
    private int program = 0;
    private int textureId = 0;
    private SurfaceTexture surfaceTexture;
    private Surface playerSurface;
    private boolean ready = false;
    private boolean framePending = false;

    private int aPosition, aTexCoord;
    private int uTexMatrix, uUvScale, uUvOffset, uBlurStep, uBrightness;
    private int uColorMatrix, uColorOffset;

    private int overlayProgram = 0;
    private int oPosition, oTexCoord, oOverlay, oSolidColor, oUseTexture;
    private int overlayTextureId = 0;
    private int overlayUploadedVersion = -1;

    private final float[] texMatrix = new float[16];

    /** Set up EGL on the wallpaper surface. Returns false on any failure. */
    boolean init(Surface windowSurface, int width, int height) {
        release();
        try {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false;
            int[] version = new int[2];
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                return false;
            }
            int[] configAttribs = {
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] numConfigs = new int[1];
            if (!EGL14.eglChooseConfig(eglDisplay, configAttribs, 0,
                    configs, 0, 1, numConfigs, 0) || numConfigs[0] == 0) {
                return false;
            }
            int[] contextAttribs = {
                    EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE
            };
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0],
                    EGL14.EGL_NO_CONTEXT, contextAttribs, 0);
            if (eglContext == EGL14.EGL_NO_CONTEXT) return false;
            int[] surfaceAttribs = {EGL14.EGL_NONE};
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0],
                    windowSurface, surfaceAttribs, 0);
            if (eglSurface == EGL14.EGL_NO_SURFACE) return false;
            if (!makeCurrent()) return false;

            program = buildProgram();
            if (program == 0) return false;
            aPosition = GLES20.glGetAttribLocation(program, "aPosition");
            aTexCoord = GLES20.glGetAttribLocation(program, "aTexCoord");
            uTexMatrix = GLES20.glGetUniformLocation(program, "uTexMatrix");
            uUvScale = GLES20.glGetUniformLocation(program, "uUvScale");
            uUvOffset = GLES20.glGetUniformLocation(program, "uUvOffset");
            uBlurStep = GLES20.glGetUniformLocation(program, "uBlurStep");
            uBrightness = GLES20.glGetUniformLocation(program, "uBrightness");
            uColorMatrix = GLES20.glGetUniformLocation(program, "uColorMatrix");
            uColorOffset = GLES20.glGetUniformLocation(program, "uColorOffset");
            overlayProgram = buildProgram(OVERLAY_VERTEX_SHADER,
                    OVERLAY_FRAGMENT_SHADER);
            if (overlayProgram != 0) {
                oPosition = GLES20.glGetAttribLocation(
                        overlayProgram, "aPosition");
                oTexCoord = GLES20.glGetAttribLocation(
                        overlayProgram, "aTexCoord");
                oOverlay = GLES20.glGetUniformLocation(
                        overlayProgram, "uOverlay");
                oSolidColor = GLES20.glGetUniformLocation(
                        overlayProgram, "uSolidColor");
                oUseTexture = GLES20.glGetUniformLocation(
                        overlayProgram, "uUseTexture");
            }
            GLES20.glViewport(0, 0, Math.max(1, width), Math.max(1, height));
            ready = true;
            return true;
        } catch (Exception e) {
            release();
            return false;
        }
    }

    boolean isReady() {
        return ready;
    }

    /**
     * Create a fresh SurfaceTexture + Surface for a new MediaPlayer.
     * A new texture per player avoids stale producer connections when the
     * engine switches slot/media. Returns null on failure.
     */
    Surface createPlayerSurface(FrameListener listener, Handler handler) {
        if (!ready || !makeCurrent()) return null;
        releasePlayerSurface();
        try {
            int[] textures = new int[1];
            GLES20.glGenTextures(1, textures, 0);
            textureId = textures[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            surfaceTexture = new SurfaceTexture(textureId);
            framePending = false;
            surfaceTexture.setOnFrameAvailableListener(st -> {
                framePending = true;
                if (listener != null) listener.onFrameAvailable();
            }, handler);
            playerSurface = new Surface(surfaceTexture);
            return playerSurface;
        } catch (Exception e) {
            releasePlayerSurface();
            return null;
        }
    }

    void setBufferSize(int width, int height) {
        if (surfaceTexture != null && width > 0 && height > 0) {
            try { surfaceTexture.setDefaultBufferSize(width, height); }
            catch (Exception ignored) {}
        }
    }

    void resize(int width, int height) {
        if (ready && makeCurrent()) {
            GLES20.glViewport(0, 0, Math.max(1, width), Math.max(1, height));
        }
    }

    /**
     * Draw the latest frame for a display mode, with the slot's colour
     * effect matrix, glass-dimming alpha (0..255) and themed overlay
     * bitmap applied as final layers. Safe to call when no new frame
     * arrived (redraws the last frame, which is what a frozen
     * wallpaper needs after surface changes).
     *
     * @param mode Prefs.SCALE_* display mode
     * @param colorMatrix 4x5 effect matrix, or null for identity
     * @param dimAlpha glass dimming alpha 0..255 (0 = clear)
     * @param overlay themed overlay bitmap, or null
     * @param overlayVersion bump to re-upload the overlay texture
     */
    void draw(int videoW, int videoH, int screenW, int screenH,
              int mode, float[] colorMatrix, int dimAlpha,
              Bitmap overlay, int overlayVersion) {
        if (!ready || surfaceTexture == null || videoW <= 0 || videoH <= 0
                || screenW <= 0 || screenH <= 0) {
            return;
        }
        if (!makeCurrent()) return;
        try {
            if (framePending) {
                surfaceTexture.updateTexImage();
                framePending = false;
            }
            surfaceTexture.getTransformMatrix(texMatrix);

            GLES20.glViewport(0, 0, screenW, screenH);
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            GLES20.glDisable(GLES20.GL_BLEND);
            GLES20.glUseProgram(program);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId);
            GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, texMatrix, 0);
            uploadColorMatrix(colorMatrix);

            float videoAspect = (float) videoW / videoH;
            float screenAspect = (float) screenW / screenH;
            float cropUvX = 1f, cropUvY = 1f;
            if (videoAspect > screenAspect) {
                cropUvX = screenAspect / videoAspect;
            } else {
                cropUvY = videoAspect / screenAspect;
            }

            switch (mode) {
                case Prefs.SCALE_ORIGINAL: {
                    // Blurred background, sharp natural-size foreground.
                    drawQuad(1f, 1f, cropUvX, cropUvY,
                            (1f - cropUvX) / 2f, (1f - cropUvY) / 2f,
                            0.018f, 0.018f * screenAspect, 0.5f);
                    float dispW = videoW, dispH = videoH;
                    float fit = Math.min(screenW / dispW, screenH / dispH);
                    if (fit < 1f) {
                        dispW *= fit;
                        dispH *= fit;
                    }
                    drawQuad(dispW / screenW, dispH / screenH,
                            1f, 1f, 0f, 0f, 0f, 0f, 1f);
                    break;
                }
                case Prefs.SCALE_FIT: {
                    // Whole video fitted over its blurred copy.
                    drawQuad(1f, 1f, cropUvX, cropUvY,
                            (1f - cropUvX) / 2f, (1f - cropUvY) / 2f,
                            0.018f, 0.018f * screenAspect, 0.5f);
                    float fit = Math.min((float) screenW / videoW,
                            (float) screenH / videoH);
                    drawQuad(videoW * fit / screenW,
                            videoH * fit / screenH,
                            1f, 1f, 0f, 0f, 0f, 0f, 1f);
                    break;
                }
                case Prefs.SCALE_STRETCH:
                    drawQuad(1f, 1f, 1f, 1f, 0f, 0f, 0f, 0f, 1f);
                    break;
                default: // SCALE_FILL: full screen, centre-cropped
                    drawQuad(1f, 1f, cropUvX, cropUvY,
                            (1f - cropUvX) / 2f, (1f - cropUvY) / 2f,
                            0f, 0f, 1f);
                    break;
            }

            // Glass dimming, then the themed overlay, as final layers.
            if (dimAlpha > 0) {
                drawSolidOverlay(0f, 0f, 0f, dimAlpha / 255f);
            }
            if (overlay != null && !overlay.isRecycled()) {
                drawBitmapOverlay(overlay, overlayVersion);
            }

            EGL14.eglSwapBuffers(eglDisplay, eglSurface);
        } catch (Exception ignored) {
            // A single bad frame must never crash the wallpaper.
        }
    }

    private void uploadColorMatrix(float[] m) {
        // GLSL mat4 is column-major; our 4x5 matrix is row-major.
        float[] gl = new float[16];
        if (m == null || m.length < 20) {
            gl[0] = gl[5] = gl[10] = gl[15] = 1f;
            GLES20.glUniformMatrix4fv(uColorMatrix, 1, false, gl, 0);
            GLES20.glUniform3f(uColorOffset, 0f, 0f, 0f);
            return;
        }
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) {
                gl[col * 4 + row] = m[row * 5 + col];
            }
        }
        GLES20.glUniformMatrix4fv(uColorMatrix, 1, false, gl, 0);
        GLES20.glUniform3f(uColorOffset, m[4], m[9], m[14]);
    }

    private FloatBuffer quadBuffer(boolean flipY) {
        float v0 = flipY ? 1f : 0f;
        float v1 = flipY ? 0f : 1f;
        float[] vertices = {
                -1f, -1f, 0f, v0,
                 1f, -1f, 1f, v0,
                -1f,  1f, 0f, v1,
                 1f,  1f, 1f, v1,
        };
        FloatBuffer buffer = ByteBuffer
                .allocateDirect(vertices.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        buffer.put(vertices).position(0);
        return buffer;
    }

    private void drawSolidOverlay(float r, float g, float b, float a) {
        if (overlayProgram == 0) return;
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA,
                GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(overlayProgram);
        GLES20.glUniform1f(oUseTexture, 0f);
        GLES20.glUniform4f(oSolidColor, r, g, b, a);
        bindOverlayQuad(false);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        unbindOverlayQuad();
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    private void drawBitmapOverlay(Bitmap overlay, int version) {
        if (overlayProgram == 0) return;
        if (overlayTextureId == 0) {
            int[] textures = new int[1];
            GLES20.glGenTextures(1, textures, 0);
            overlayTextureId = textures[0];
            overlayUploadedVersion = -1;
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId);
        if (version != overlayUploadedVersion) {
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                    GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                    GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                    GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                    GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, overlay, 0);
            overlayUploadedVersion = version;
        }
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA,
                GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(overlayProgram);
        GLES20.glUniform1f(oUseTexture, 1f);
        GLES20.glUniform1i(oOverlay, 1);
        bindOverlayQuad(true);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        unbindOverlayQuad();
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
    }

    private void bindOverlayQuad(boolean flipY) {
        FloatBuffer buffer = quadBuffer(flipY);
        buffer.position(0);
        GLES20.glVertexAttribPointer(oPosition, 2, GLES20.GL_FLOAT,
                false, 16, buffer);
        GLES20.glEnableVertexAttribArray(oPosition);
        buffer.position(2);
        GLES20.glVertexAttribPointer(oTexCoord, 2, GLES20.GL_FLOAT,
                false, 16, buffer);
        GLES20.glEnableVertexAttribArray(oTexCoord);
    }

    private void unbindOverlayQuad() {
        GLES20.glDisableVertexAttribArray(oPosition);
        GLES20.glDisableVertexAttribArray(oTexCoord);
    }

    private void drawQuad(float halfW, float halfH,
                          float uvScaleX, float uvScaleY,
                          float uvOffsetX, float uvOffsetY,
                          float blurX, float blurY, float brightness) {
        float[] vertices = {
                -halfW, -halfH, 0f, 0f,
                 halfW, -halfH, 1f, 0f,
                -halfW,  halfH, 0f, 1f,
                 halfW,  halfH, 1f, 1f,
        };
        FloatBuffer buffer = ByteBuffer
                .allocateDirect(vertices.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        buffer.put(vertices).position(0);

        GLES20.glUniform2f(uUvScale, uvScaleX, uvScaleY);
        GLES20.glUniform2f(uUvOffset, uvOffsetX, uvOffsetY);
        GLES20.glUniform2f(uBlurStep, blurX, blurY);
        GLES20.glUniform1f(uBrightness, brightness);

        buffer.position(0);
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT,
                false, 16, buffer);
        GLES20.glEnableVertexAttribArray(aPosition);
        buffer.position(2);
        GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT,
                false, 16, buffer);
        GLES20.glEnableVertexAttribArray(aTexCoord);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        GLES20.glDisableVertexAttribArray(aPosition);
        GLES20.glDisableVertexAttribArray(aTexCoord);
    }

    private int buildProgram() {
        return buildProgram(VERTEX_SHADER, FRAGMENT_SHADER);
    }

    private int buildProgram(String vertexSource, String fragmentSource) {
        int vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource);
        int fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource);
        if (vertex == 0 || fragment == 0) return 0;
        int prog = GLES20.glCreateProgram();
        GLES20.glAttachShader(prog, vertex);
        GLES20.glAttachShader(prog, fragment);
        GLES20.glLinkProgram(prog);
        int[] status = new int[1];
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0);
        GLES20.glDeleteShader(vertex);
        GLES20.glDeleteShader(fragment);
        if (status[0] == 0) {
            GLES20.glDeleteProgram(prog);
            return 0;
        }
        return prog;
    }

    private int compileShader(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            GLES20.glDeleteShader(shader);
            return 0;
        }
        return shader;
    }

    private boolean makeCurrent() {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY
                || eglContext == EGL14.EGL_NO_CONTEXT
                || eglSurface == EGL14.EGL_NO_SURFACE) {
            return false;
        }
        return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface,
                eglContext);
    }

    private void releasePlayerSurface() {
        if (playerSurface != null) {
            try { playerSurface.release(); } catch (Exception ignored) {}
            playerSurface = null;
        }
        if (surfaceTexture != null) {
            try {
                surfaceTexture.setOnFrameAvailableListener(null);
                surfaceTexture.release();
            } catch (Exception ignored) {}
            surfaceTexture = null;
        }
        if (textureId != 0 && makeCurrent()) {
            try {
                GLES20.glDeleteTextures(1, new int[]{textureId}, 0);
            } catch (Exception ignored) {}
            textureId = 0;
        }
        framePending = false;
    }

    /** Release everything; the holder surface returns to Canvas/direct use. */
    void release() {
        ready = false;
        releasePlayerSurface();
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            try {
                if (makeCurrent()) {
                    if (program != 0) GLES20.glDeleteProgram(program);
                    if (overlayProgram != 0) {
                        GLES20.glDeleteProgram(overlayProgram);
                    }
                    if (overlayTextureId != 0) {
                        GLES20.glDeleteTextures(1,
                                new int[]{overlayTextureId}, 0);
                    }
                }
                overlayProgram = 0;
                overlayTextureId = 0;
                overlayUploadedVersion = -1;
            } catch (Exception ignored) {}
            program = 0;
            try {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            } catch (Exception ignored) {}
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                try { EGL14.eglDestroySurface(eglDisplay, eglSurface); }
                catch (Exception ignored) {}
                eglSurface = EGL14.EGL_NO_SURFACE;
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                try { EGL14.eglDestroyContext(eglDisplay, eglContext); }
                catch (Exception ignored) {}
                eglContext = EGL14.EGL_NO_CONTEXT;
            }
            try { EGL14.eglTerminate(eglDisplay); } catch (Exception ignored) {}
            eglDisplay = EGL14.EGL_NO_DISPLAY;
        }
    }
}
