package com.yadaventerprise.phoneserver.ui.main;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import androidx.annotation.ColorInt;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.R;

/**
 * Compact circular progress gauge for the Home digital metric cluster.
 * Draws a track, a soft layered glow and a rounded progress arc; the icon and
 * percentage are overlaid in XML so the ring stays perfectly centred.
 */
public class CircularGaugeView extends View {

    private static final long ANIMATION_DURATION_MS = 420L;
    private static final float UNAVAILABLE = -1f;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();

    private ValueAnimator animator;
    private float displayed = UNAVAILABLE;
    private float strokeWidth;

    public CircularGaugeView(Context context) {
        super(context);
        init(context);
    }

    public CircularGaugeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public CircularGaugeView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        strokeWidth = context.getResources().getDisplayMetrics().density * 7f;
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStrokeWidth(strokeWidth);
        trackPaint.setColor(ContextCompat.getColor(context, R.color.gauge_track));

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setStrokeWidth(strokeWidth);
        arcPaint.setColor(ContextCompat.getColor(context, R.color.gauge_green));

        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setColor(ContextCompat.getColor(context, R.color.gauge_green_glow));
    }

    public void configure(@ColorInt int arcColor, @ColorInt int glowColor, @ColorInt int trackColor) {
        arcPaint.setColor(arcColor);
        glowPaint.setColor(glowColor);
        trackPaint.setColor(trackColor);
        invalidate();
    }

    /** @param percent measured 0..100, or negative when unavailable. */
    public void setProgress(float percent, boolean animate) {
        float target = percent < 0 ? UNAVAILABLE : Math.max(0f, Math.min(100f, percent));
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (target < 0 || !animate) {
            displayed = target;
            invalidate();
            return;
        }
        float start = displayed >= 0 ? displayed : 0f;
        if (Math.abs(start - target) < 0.25f) {
            displayed = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(start, target);
        animator.setDuration(ANIMATION_DURATION_MS);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> {
            displayed = (Float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    public float getDisplayedProgress() {
        return displayed;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float halfStroke = strokeWidth / 2f;
        float radius = Math.min(w, h) / 2f - halfStroke - 2f;
        if (radius <= 0) return;
        float cx = w / 2f;
        float cy = h / 2f;
        arcBounds.set(cx - radius, cy - radius, cx + radius, cy + radius);

        canvas.drawArc(arcBounds, 0f, 360f, false, trackPaint);
        if (displayed < 0) return;

        float sweep = 360f * displayed / 100f;
        glowPaint.setStrokeWidth(strokeWidth * 1.9f);
        glowPaint.setAlpha(40);
        canvas.drawArc(arcBounds, -90f, sweep, false, glowPaint);
        glowPaint.setStrokeWidth(strokeWidth * 1.35f);
        glowPaint.setAlpha(90);
        canvas.drawArc(arcBounds, -90f, sweep, false, glowPaint);
        canvas.drawArc(arcBounds, -90f, sweep, false, arcPaint);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }
}
