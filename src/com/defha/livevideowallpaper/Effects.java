package com.defha.livevideowallpaper;

import android.content.Context;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;

/**
 * Per-slot photo/video effects (3.1): a preset filter plus brightness /
 * contrast / saturation sliders, combined into one 4x5 colour matrix.
 *
 * The same matrix drives every renderer so the look is identical
 * everywhere: Canvas image drawing (ColorMatrixColorFilter), the
 * in-app preview, and the OpenGL video path in the wallpaper engine
 * (uploaded as a mat4 + offset uniform).
 */
final class Effects {

    static final String[] FILTER_NAMES = {
            "طبيعي", "أبيض وأسود", "دافئ", "بارد",
            "عتيق", "مشبّع", "باهت", "ليلي"
    };

    private Effects() {}

    static boolean isActive(Context c, String slot) {
        return Prefs.getFilter(c, slot) != 0
                || Prefs.getBrightness(c, slot) != 0
                || Prefs.getContrast(c, slot) != 0
                || Prefs.getSaturation(c, slot) != 0;
    }

    /** Combined 4x5 matrix for this slot (identity when neutral). */
    static float[] matrixFor(Context c, String slot) {
        float[] sat = saturationMatrix(
                1f + Prefs.getSaturation(c, slot) / 100f);
        float contrast = 1f + Prefs.getContrast(c, slot) / 100f;
        float brightness = Prefs.getBrightness(c, slot) * 0.9f;
        float t = (1f - contrast) * 127.5f + brightness;
        float[] bc = {
                contrast, 0, 0, 0, t,
                0, contrast, 0, 0, t,
                0, 0, contrast, 0, t,
                0, 0, 0, 1, 0
        };
        float[] preset = presetMatrix(Prefs.getFilter(c, slot));
        // Apply saturation first, then contrast/brightness, then preset.
        return multiply(preset, multiply(bc, sat));
    }

    static ColorMatrixColorFilter colorFilter(Context c, String slot) {
        if (!isActive(c, slot)) return null;
        return new ColorMatrixColorFilter(new ColorMatrix(matrixFor(c, slot)));
    }

    private static float[] presetMatrix(int filter) {
        switch (filter) {
            case 1: // black & white
                return saturationMatrix(0f);
            case 2: // warm
                return new float[]{
                        1.14f, 0.04f, 0, 0, 10,
                        0.02f, 1.03f, 0, 0, 4,
                        0, 0.02f, 0.80f, 0, -8,
                        0, 0, 0, 1, 0};
            case 3: // cold
                return new float[]{
                        0.84f, 0, 0.03f, 0, -6,
                        0, 0.98f, 0.02f, 0, 2,
                        0.04f, 0.05f, 1.16f, 0, 10,
                        0, 0, 0, 1, 0};
            case 4: // sepia / vintage
                return new float[]{
                        0.393f, 0.769f, 0.189f, 0, 8,
                        0.349f, 0.686f, 0.168f, 0, 4,
                        0.272f, 0.534f, 0.131f, 0, 0,
                        0, 0, 0, 1, 0};
            case 5: // saturated / vivid
                return multiply(contrastMatrix(1.08f), saturationMatrix(1.65f));
            case 6: // faded
                return new float[]{
                        0.82f, 0.06f, 0.04f, 0, 26,
                        0.05f, 0.84f, 0.05f, 0, 24,
                        0.04f, 0.06f, 0.82f, 0, 22,
                        0, 0, 0, 1, 0};
            case 7: // night / dimmed with a blue cast
                return new float[]{
                        0.52f, 0.04f, 0.08f, 0, -6,
                        0.03f, 0.58f, 0.09f, 0, -4,
                        0.08f, 0.10f, 0.78f, 0, 2,
                        0, 0, 0, 1, 0};
            default: // natural
                return identity();
        }
    }

    private static float[] identity() {
        return new float[]{
                1, 0, 0, 0, 0,
                0, 1, 0, 0, 0,
                0, 0, 1, 0, 0,
                0, 0, 0, 1, 0};
    }

    private static float[] contrastMatrix(float contrast) {
        float t = (1f - contrast) * 127.5f;
        return new float[]{
                contrast, 0, 0, 0, t,
                0, contrast, 0, 0, t,
                0, 0, contrast, 0, t,
                0, 0, 0, 1, 0};
    }

    private static float[] saturationMatrix(float s) {
        float r = 0.213f, g = 0.715f, b = 0.072f;
        return new float[]{
                r + (1 - r) * s, g - g * s, b - b * s, 0, 0,
                r - r * s, g + (1 - g) * s, b - b * s, 0, 0,
                r - r * s, g - g * s, b + (1 - b) * s, 0, 0,
                0, 0, 0, 1, 0};
    }

    /** 4x5 matrix multiplication: result = a ∘ b (b applied first). */
    private static float[] multiply(float[] a, float[] b) {
        float[] out = new float[20];
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) {
                float sum = 0f;
                for (int k = 0; k < 4; k++) {
                    sum += a[row * 5 + k] * b[k * 5 + col];
                }
                out[row * 5 + col] = sum;
            }
            float offset = a[row * 5 + 4];
            for (int k = 0; k < 4; k++) {
                offset += a[row * 5 + k] * b[k * 5 + 4];
            }
            out[row * 5 + 4] = offset;
        }
        return out;
    }
}
