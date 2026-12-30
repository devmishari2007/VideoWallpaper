package com.defha.livevideowallpaper;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * A lively slider (3.1): gradient-filled track, a percentage bubble
 * that follows the thumb and grows while dragging, and smooth
 * animated movement when tapping anywhere on the track instead of a
 * jump. RTL-aware: the minimum sits at the right (start) edge.
 */
final class AnimatedSlider extends View {

    interface Listener {
        void onValueChanged(int value, boolean fromUser);
    }

    private final int min;
    private final int max;
    private final String suffix;
    private int value;
    private Listener listener;

    private float bubbleScale = 0.82f;
    private boolean dragging = false;
    private float downX;
    private long downTime;
    private ValueAnimator animator;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubblePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    AnimatedSlider(Context context, int min, int max, int initial,
                   String suffix) {
        super(context);
        this.min = min;
        this.max = max;
        this.value = clamp(initial);
        this.suffix = suffix == null ? "" : suffix;
        trackPaint.setColor(0xFFE3E3E8);
        thumbPaint.setColor(Color.WHITE);
        thumbPaint.setShadowLayer(dp(3), 0, dp(1), 0x33000000);
        thumbRingPaint.setStyle(Paint.Style.STROKE);
        thumbRingPaint.setStrokeWidth(dp(1));
        thumbRingPaint.setColor(0x1A000000);
        bubblePaint.setColor(0xFF1C1C1E);
        bubbleTextPaint.setColor(Color.WHITE);
        bubbleTextPaint.setTypeface(Typeface.DEFAULT_BOLD);
        bubbleTextPaint.setTextAlign(Paint.Align.CENTER);
        setLayerType(LAYER_TYPE_SOFTWARE, null); // for the thumb shadow
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    int getValue() {
        return value;
    }

    /** Set without notifying (used when refreshing from prefs). */
    void setValueSilently(int newValue) {
        cancelAnimator();
        value = clamp(newValue);
        invalidate();
    }

    private int clamp(int v) {
        return Math.max(min, Math.min(max, v));
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float fraction() {
        return max == min ? 0f : (float) (value - min) / (max - min);
    }

    private float trackLeft() {
        return dp(16);
    }

    private float trackRight() {
        return getWidth() - dp(16);
    }

    /** RTL: minimum at the right edge, maximum at the left. */
    private float thumbX() {
        return trackRight() - fraction() * (trackRight() - trackLeft());
    }

    private int valueAt(float x) {
        float span = trackRight() - trackLeft();
        if (span <= 0) return value;
        float f = (trackRight() - x) / span;
        f = Math.max(0f, Math.min(1f, f));
        return clamp(Math.round(min + f * (max - min)));
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(w, (int) dp(78));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = trackLeft();
        float right = trackRight();
        float cy = getHeight() - dp(18);
        float trackH = dp(7);
        float tx = thumbX();

        // Track.
        canvas.drawRoundRect(new RectF(left, cy - trackH / 2f,
                        right, cy + trackH / 2f),
                trackH / 2f, trackH / 2f, trackPaint);

        // Gradient fill from the start (right) edge to the thumb.
        if (tx < right) {
            fillPaint.setShader(new LinearGradient(right, cy, left, cy,
                    new int[]{0xFF007AFF, 0xFF5E5CE6, 0xFFBF5AF2},
                    null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(tx, cy - trackH / 2f,
                            right, cy + trackH / 2f),
                    trackH / 2f, trackH / 2f, fillPaint);
        }

        // Percentage bubble following the thumb, growing while dragging.
        String label = value + suffix;
        bubbleTextPaint.setTextSize(dp(13) * bubbleScale + dp(2));
        float textW = bubbleTextPaint.measureText(label);
        float bubbleW = textW + dp(18) * bubbleScale;
        float bubbleH = dp(26) * bubbleScale + dp(4);
        float bubbleCx = Math.max(bubbleW / 2f + dp(2),
                Math.min(getWidth() - bubbleW / 2f - dp(2), tx));
        float bubbleBottom = cy - dp(24);
        RectF bubble = new RectF(bubbleCx - bubbleW / 2f,
                bubbleBottom - bubbleH,
                bubbleCx + bubbleW / 2f, bubbleBottom);
        canvas.drawRoundRect(bubble, bubbleH / 2f, bubbleH / 2f, bubblePaint);
        // Little tail pointing at the thumb.
        android.graphics.Path tail = new android.graphics.Path();
        tail.moveTo(tx - dp(5), bubbleBottom - dp(1));
        tail.lineTo(tx + dp(5), bubbleBottom - dp(1));
        tail.lineTo(tx, bubbleBottom + dp(6));
        tail.close();
        canvas.drawPath(tail, bubblePaint);
        Paint.FontMetrics fm = bubbleTextPaint.getFontMetrics();
        canvas.drawText(label, bubbleCx,
                bubble.centerY() - (fm.ascent + fm.descent) / 2f,
                bubbleTextPaint);

        // Thumb.
        float thumbR = dp(dragging ? 15 : 13);
        canvas.drawCircle(tx, cy, thumbR, thumbPaint);
        canvas.drawCircle(tx, cy, thumbR, thumbRingPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelAnimator();
                downX = event.getX();
                downTime = System.currentTimeMillis();
                dragging = true;
                animateBubble(true);
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    setValueFromUser(valueAt(event.getX()));
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean wasTap = Math.abs(event.getX() - downX) < dp(10)
                        && System.currentTimeMillis() - downTime < 300;
                dragging = false;
                animateBubble(false);
                getParent().requestDisallowInterceptTouchEvent(false);
                if (wasTap && event.getActionMasked()
                        == MotionEvent.ACTION_UP) {
                    // Tap on the track: glide there, no jump.
                    animateTo(valueAt(event.getX()));
                }
                performClick();
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void setValueFromUser(int newValue) {
        if (newValue == value) {
            invalidate();
            return;
        }
        value = newValue;
        invalidate();
        if (listener != null) listener.onValueChanged(value, true);
    }

    private void animateTo(int target) {
        cancelAnimator();
        if (target == value) return;
        animator = ValueAnimator.ofInt(value, target);
        animator.setDuration(280);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a ->
                setValueFromUser((Integer) a.getAnimatedValue()));
        animator.start();
    }

    private void animateBubble(boolean grow) {
        ValueAnimator a = ValueAnimator.ofFloat(bubbleScale,
                grow ? 1.12f : 0.82f);
        a.setDuration(180);
        a.setInterpolator(new DecelerateInterpolator());
        a.addUpdateListener(anim -> {
            bubbleScale = (Float) anim.getAnimatedValue();
            invalidate();
        });
        a.start();
    }

    private void cancelAnimator() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnimator();
        super.onDetachedFromWindow();
    }
}
