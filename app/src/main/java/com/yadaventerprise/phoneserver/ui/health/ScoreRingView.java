package com.yadaventerprise.phoneserver.ui.health;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/** Simple circular score indicator (no external chart libs). */
public class ScoreRingView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private int score = 0;
    private int color = 0xFF2F6A45;

    public ScoreRingView(Context c) { super(c); init(); }
    public ScoreRingView(Context c, AttributeSet a) { super(c, a); init(); }
    public ScoreRingView(Context c, AttributeSet a, int s) { super(c, a, s); init(); }

    private void init() {
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(dp(10));
        track.setColor(0xFFE7ECE7);
        track.setStrokeCap(Paint.Cap.ROUND);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(dp(10));
        arc.setColor(color);
        arc.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setScore(int score, int color) {
        this.score = Math.max(0, Math.min(100, score));
        this.color = color;
        arc.setColor(color);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float pad = dp(10);
        rect.set(pad, pad, getWidth() - pad, getHeight() - pad);
        canvas.drawArc(rect, -90, 360, false, track);
        canvas.drawArc(rect, -90, 360f * (score / 100f), false, arc);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
}
