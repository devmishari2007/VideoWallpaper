package com.defha.livevideowallpaper;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Clean vector icons drawn in code in the Material Symbols spirit:
 * one 24-unit grid, one stroke weight, round caps/joins, filled
 * silhouettes only where the real glyph is filled. Used for the
 * control-panel tiles, the floating button, sliders and the app UI
 * so no emoji ever stands in for an interface icon (3.5).
 */
final class Icons {

    static final int DATA = 0;
    static final int WIFI = 1;
    static final int BLUETOOTH = 2;
    static final int AIRPLANE = 3;
    static final int TORCH = 4;
    static final int ROTATION = 5;
    static final int DND = 6;
    static final int SETTINGS = 7;
    static final int BATTERY = 8;
    static final int BATTERY_SAVER = 9;
    static final int LOCATION = 10;
    static final int HOTSPOT = 11;
    static final int VOLUME = 12;
    static final int VOLUME_OFF = 13;
    static final int DISPLAY = 14;
    static final int SECURITY = 15;
    static final int INFO = 16;
    static final int BRIGHTNESS = 17;
    static final int CLOSE = 18;
    static final int CHEVRON_DOWN = 19;
    static final int CHEVRON_UP = 20;
    static final int SLIDERS = 21;
    static final int GRID = 22;
    static final int STAR = 23;
    static final int DOT = 24;
    static final int SIGNAL = 25;
    static final int CHECK = 26;
    static final int MESSAGE = 27;
    static final int CAMERA = 28;
    static final int IMAGE = 29;
    static final int VIDEO = 30;
    static final int EYE_OFF = 31;
    static final int EYE = 32;
    static final int VIBRATE = 33;

    private Icons() {}

    /** A small view that renders one icon in one colour. */
    static final class IconView extends View {
        private int icon;
        private int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        IconView(Context context, int icon, int color) {
            super(context);
            this.icon = icon;
            this.color = color;
            setImportantForAccessibility(
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setIcon(int icon) {
            this.icon = icon;
            invalidate();
        }

        void setColor(int color) {
            this.color = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight());
            if (size <= 0) return;
            float left = (getWidth() - size) / 2f;
            float top = (getHeight() - size) / 2f;
            Icons.draw(canvas, icon, left, top, size, color, paint);
        }
    }

    /**
     * Draw {@code icon} inside the square (left, top, size) in
     * {@code color}. Coordinates below are on a 24-unit grid scaled
     * to the square, like Material Symbols.
     */
    static void draw(Canvas canvas, int icon, float left, float top,
                     float size, int color, Paint paint) {
        float u = size / 24f;
        paint.reset();
        paint.setAntiAlias(true);
        paint.setColor(color);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(1.9f * u);
        paint.setStyle(Paint.Style.STROKE);

        canvas.save();
        canvas.translate(left, top);
        canvas.scale(u, u);
        Path p = new Path();
        switch (icon) {
            case DATA:
            case SIGNAL: {
                paint.setStyle(Paint.Style.FILL);
                float[] heights = {4f, 7f, 10f, 13f};
                for (int i = 0; i < 4; i++) {
                    float x = 4f + i * 4.4f;
                    canvas.drawRoundRect(new RectF(x, 19f - heights[i],
                            x + 2.8f, 19f), 1f, 1f, paint);
                }
                break;
            }
            case WIFI: {
                float cx = 12f, baseY = 17.5f;
                float[] radii = {4.5f, 8f, 11.5f};
                for (float r : radii) {
                    canvas.drawArc(new RectF(cx - r, baseY - r, cx + r,
                            baseY + r), 225f, 90f, false, paint);
                }
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(cx, baseY, 1.6f, paint);
                break;
            }
            case BLUETOOTH: {
                p.moveTo(7f, 8f);
                p.lineTo(17f, 16f);
                p.lineTo(12f, 20.5f);
                p.lineTo(12f, 3.5f);
                p.lineTo(17f, 8f);
                p.lineTo(7f, 16f);
                canvas.drawPath(p, paint);
                break;
            }
            case AIRPLANE: {
                paint.setStyle(Paint.Style.FILL);
                p.moveTo(21.5f, 15.5f);
                p.lineTo(13f, 10.5f);
                p.lineTo(13f, 4.6f);
                p.cubicTo(13f, 3.2f, 11f, 3.2f, 11f, 4.6f);
                p.lineTo(11f, 10.5f);
                p.lineTo(2.5f, 15.5f);
                p.lineTo(2.5f, 17.6f);
                p.lineTo(11f, 15.4f);
                p.lineTo(11f, 19.4f);
                p.lineTo(8.6f, 21f);
                p.lineTo(8.6f, 22.4f);
                p.lineTo(12f, 21.6f);
                p.lineTo(15.4f, 22.4f);
                p.lineTo(15.4f, 21f);
                p.lineTo(13f, 19.4f);
                p.lineTo(13f, 15.4f);
                p.lineTo(21.5f, 17.6f);
                p.close();
                canvas.drawPath(p, paint);
                break;
            }
            case TORCH: {
                p.moveTo(9f, 3f);
                p.lineTo(15f, 3f);
                p.lineTo(14.2f, 8f);
                p.lineTo(9.8f, 8f);
                p.close();
                canvas.drawPath(p, paint);
                canvas.drawRoundRect(new RectF(9.8f, 8f, 14.2f, 20.5f),
                        1.6f, 1.6f, paint);
                canvas.drawLine(9.8f, 12f, 14.2f, 12f, paint);
                break;
            }
            case ROTATION: {
                canvas.drawArc(new RectF(4.5f, 4.5f, 19.5f, 19.5f),
                        -60f, 250f, false, paint);
                p.moveTo(19.8f, 3.8f);
                p.lineTo(19.6f, 8.6f);
                p.lineTo(15f, 7.4f);
                canvas.drawPath(p, paint);
                break;
            }
            case DND: {
                p.setFillType(Path.FillType.EVEN_ODD);
                p.addCircle(11f, 12f, 8f, Path.Direction.CW);
                p.addCircle(15.5f, 9f, 6.5f, Path.Direction.CW);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawPath(p, paint);
                break;
            }
            case SETTINGS: {
                canvas.drawCircle(12f, 12f, 3.2f, paint);
                for (int i = 0; i < 8; i++) {
                    double a = Math.toRadians(i * 45f);
                    float x1 = 12f + (float) Math.cos(a) * 6.4f;
                    float y1 = 12f + (float) Math.sin(a) * 6.4f;
                    float x2 = 12f + (float) Math.cos(a) * 9.2f;
                    float y2 = 12f + (float) Math.sin(a) * 9.2f;
                    paint.setStrokeWidth(2.6f);
                    canvas.drawLine(x1, y1, x2, y2, paint);
                }
                break;
            }
            case BATTERY: {
                canvas.drawRoundRect(new RectF(3f, 8f, 18.5f, 16f),
                        2.4f, 2.4f, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(new RectF(19.8f, 10.4f, 21.6f, 13.6f),
                        1f, 1f, paint);
                canvas.drawRoundRect(new RectF(5f, 10f, 14.5f, 14f),
                        1.2f, 1.2f, paint);
                break;
            }
            case BATTERY_SAVER: {
                canvas.drawRoundRect(new RectF(3f, 8f, 18.5f, 16f),
                        2.4f, 2.4f, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(new RectF(19.8f, 10.4f, 21.6f, 13.6f),
                        1f, 1f, paint);
                p.moveTo(11.6f, 9.4f);
                p.lineTo(8.6f, 12.8f);
                p.lineTo(11f, 12.8f);
                p.lineTo(10.2f, 15.4f);
                p.lineTo(13.4f, 11.8f);
                p.lineTo(11f, 11.8f);
                p.close();
                canvas.drawPath(p, paint);
                break;
            }
            case LOCATION: {
                p.moveTo(12f, 21.5f);
                p.cubicTo(12f, 21.5f, 5.5f, 15.8f, 5.5f, 10.2f);
                p.cubicTo(5.5f, 6.4f, 8.4f, 3.5f, 12f, 3.5f);
                p.cubicTo(15.6f, 3.5f, 18.5f, 6.4f, 18.5f, 10.2f);
                p.cubicTo(18.5f, 15.8f, 12f, 21.5f, 12f, 21.5f);
                p.close();
                canvas.drawPath(p, paint);
                canvas.drawCircle(12f, 10.2f, 2.6f, paint);
                break;
            }
            case HOTSPOT: {
                canvas.drawCircle(12f, 12f, 2f, paint);
                float[] radii = {5.5f, 9f};
                for (float r : radii) {
                    canvas.drawArc(new RectF(12f - r, 12f - r, 12f + r,
                            12f + r), 135f, 90f, false, paint);
                    canvas.drawArc(new RectF(12f - r, 12f - r, 12f + r,
                            12f + r), -45f, 90f, false, paint);
                }
                break;
            }
            case VOLUME:
            case VOLUME_OFF: {
                paint.setStyle(Paint.Style.FILL);
                p.moveTo(4f, 9.5f);
                p.lineTo(8f, 9.5f);
                p.lineTo(13.5f, 5f);
                p.lineTo(13.5f, 19f);
                p.lineTo(8f, 14.5f);
                p.lineTo(4f, 14.5f);
                p.close();
                canvas.drawPath(p, paint);
                paint.setStyle(Paint.Style.STROKE);
                if (icon == VOLUME) {
                    canvas.drawArc(new RectF(12.5f, 8f, 20.5f, 16f),
                            -55f, 110f, false, paint);
                    canvas.drawArc(new RectF(10.5f, 5.5f, 23f, 18.5f),
                            -55f, 110f, false, paint);
                } else {
                    canvas.drawLine(16.5f, 9.5f, 21f, 14.5f, paint);
                    canvas.drawLine(21f, 9.5f, 16.5f, 14.5f, paint);
                }
                break;
            }
            case DISPLAY: {
                canvas.drawRoundRect(new RectF(3.5f, 5f, 20.5f, 16.5f),
                        2f, 2f, paint);
                canvas.drawLine(12f, 16.5f, 12f, 19.5f, paint);
                canvas.drawLine(8f, 20.5f, 16f, 20.5f, paint);
                break;
            }
            case SECURITY: {
                canvas.drawRoundRect(new RectF(5.5f, 10.5f, 18.5f, 20.5f),
                        2.4f, 2.4f, paint);
                canvas.drawArc(new RectF(8f, 3.5f, 16f, 13f),
                        180f, 180f, false, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(12f, 15.5f, 1.7f, paint);
                break;
            }
            case INFO: {
                canvas.drawCircle(12f, 12f, 8.5f, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(12f, 8f, 1.5f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.4f);
                canvas.drawLine(12f, 11.5f, 12f, 16.5f, paint);
                break;
            }
            case BRIGHTNESS: {
                canvas.drawCircle(12f, 12f, 4f, paint);
                for (int i = 0; i < 8; i++) {
                    double a = Math.toRadians(i * 45f);
                    float x1 = 12f + (float) Math.cos(a) * 6.8f;
                    float y1 = 12f + (float) Math.sin(a) * 6.8f;
                    float x2 = 12f + (float) Math.cos(a) * 9.4f;
                    float y2 = 12f + (float) Math.sin(a) * 9.4f;
                    canvas.drawLine(x1, y1, x2, y2, paint);
                }
                break;
            }
            case CLOSE: {
                canvas.drawLine(6f, 6f, 18f, 18f, paint);
                canvas.drawLine(18f, 6f, 6f, 18f, paint);
                break;
            }
            case CHEVRON_DOWN: {
                p.moveTo(5.5f, 9f);
                p.lineTo(12f, 15.5f);
                p.lineTo(18.5f, 9f);
                canvas.drawPath(p, paint);
                break;
            }
            case CHEVRON_UP: {
                p.moveTo(5.5f, 15f);
                p.lineTo(12f, 8.5f);
                p.lineTo(18.5f, 15f);
                canvas.drawPath(p, paint);
                break;
            }
            case SLIDERS: {
                float[] ys = {7f, 12f, 17f};
                float[] xs = {15f, 8.5f, 13f};
                for (int i = 0; i < 3; i++) {
                    canvas.drawLine(4f, ys[i], 20f, ys[i], paint);
                    paint.setStyle(Paint.Style.FILL);
                    int saved = paint.getColor();
                    canvas.drawCircle(xs[i], ys[i], 2.6f, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setColor(saved);
                }
                break;
            }
            case GRID: {
                paint.setStyle(Paint.Style.FILL);
                float[] pos = {7.5f, 16.5f};
                for (float x : pos) {
                    for (float y : pos) {
                        canvas.drawRoundRect(new RectF(x - 3f, y - 3f,
                                x + 3f, y + 3f), 1.8f, 1.8f, paint);
                    }
                }
                break;
            }
            case STAR: {
                paint.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 10; i++) {
                    double a = Math.toRadians(-90f + i * 36f);
                    float r = (i % 2 == 0) ? 8.6f : 3.9f;
                    float x = 12f + (float) Math.cos(a) * r;
                    float y = 12f + (float) Math.sin(a) * r;
                    if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
                }
                p.close();
                canvas.drawPath(p, paint);
                break;
            }
            case DOT: {
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(12f, 12f, 5.5f, paint);
                break;
            }
            case CHECK: {
                paint.setStrokeWidth(2.6f);
                p.moveTo(4.5f, 12.5f);
                p.lineTo(9.5f, 17.5f);
                p.lineTo(19.5f, 6.5f);
                canvas.drawPath(p, paint);
                break;
            }
            case MESSAGE: {
                p.moveTo(4f, 5f);
                p.lineTo(20f, 5f);
                p.lineTo(20f, 16f);
                p.lineTo(9f, 16f);
                p.lineTo(4.5f, 20f);
                p.close();
                canvas.drawPath(p, paint);
                break;
            }
            case CAMERA: {
                canvas.drawRoundRect(new RectF(3f, 7.5f, 21f, 19f),
                        2.6f, 2.6f, paint);
                p.moveTo(8.5f, 7.5f);
                p.lineTo(10f, 5f);
                p.lineTo(14f, 5f);
                p.lineTo(15.5f, 7.5f);
                canvas.drawPath(p, paint);
                canvas.drawCircle(12f, 13.2f, 3.4f, paint);
                break;
            }
            case IMAGE: {
                canvas.drawRoundRect(new RectF(3.5f, 5f, 20.5f, 19f),
                        2.4f, 2.4f, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(8.6f, 9.6f, 1.6f, paint);
                paint.setStyle(Paint.Style.STROKE);
                p.moveTo(4f, 17.5f);
                p.lineTo(9.5f, 12.5f);
                p.lineTo(13.5f, 16f);
                p.lineTo(16.5f, 13.5f);
                p.lineTo(20f, 17f);
                canvas.drawPath(p, paint);
                break;
            }
            case VIDEO: {
                canvas.drawRoundRect(new RectF(3f, 6f, 15.5f, 18f),
                        2.6f, 2.6f, paint);
                p.moveTo(15.5f, 10.5f);
                p.lineTo(21f, 7.5f);
                p.lineTo(21f, 16.5f);
                p.lineTo(15.5f, 13.5f);
                canvas.drawPath(p, paint);
                break;
            }
            case EYE:
            case EYE_OFF: {
                p.moveTo(2.5f, 12f);
                p.cubicTo(6f, 6.5f, 18f, 6.5f, 21.5f, 12f);
                p.cubicTo(18f, 17.5f, 6f, 17.5f, 2.5f, 12f);
                p.close();
                canvas.drawPath(p, paint);
                canvas.drawCircle(12f, 12f, 3f, paint);
                if (icon == EYE_OFF) {
                    canvas.drawLine(4.5f, 19.5f, 19.5f, 4.5f, paint);
                }
                break;
            }
            case VIBRATE: {
                canvas.drawRoundRect(new RectF(8f, 4f, 16f, 20f),
                        2f, 2f, paint);
                canvas.drawLine(4f, 8f, 4f, 16f, paint);
                canvas.drawLine(20f, 8f, 20f, 16f, paint);
                break;
            }
            default: {
                canvas.drawCircle(12f, 12f, 7f, paint);
                break;
            }
        }
        canvas.restore();
    }
}
