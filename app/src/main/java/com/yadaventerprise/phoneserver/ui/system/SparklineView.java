package com.yadaventerprise.phoneserver.ui.system;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

public class SparklineView extends View {
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path linePath = new Path();
    private final Path fillPath = new Path();
    private List<Float> values = new ArrayList<Float>();
    private float maxValue = 100f;
    private int lineColor = 0xFF2E7D32;

    public SparklineView(Context context) { super(context); init(); }
    public SparklineView(Context context, AttributeSet attrs) { super(context, attrs); init(); }
    public SparklineView(Context context, AttributeSet attrs, int defStyleAttr) { super(context, attrs, defStyleAttr); init(); }

    private void init() {
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(dp(2));
        linePaint.setColor(lineColor);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(0x332E7D32);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(dp(1));
        gridPaint.setColor(0x22000000);
    }

    public void setData(List<Float> values, float maxValue, int color) {
        this.values = values == null ? new ArrayList<Float>() : new ArrayList<Float>(values);
        this.maxValue = maxValue <= 0 ? 1f : maxValue;
        this.lineColor = color;
        linePaint.setColor(color);
        fillPaint.setColor((color & 0x00FFFFFF) | 0x33000000);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        // grid
        canvas.drawLine(0, h - 1, w, h - 1, gridPaint);
        canvas.drawLine(0, h * 0.5f, w, h * 0.5f, gridPaint);
        if (values == null || values.size() < 2) return;
        linePath.reset();
        fillPath.reset();
        float step = w / (float) (values.size() - 1);
        for (int i = 0; i < values.size(); i++) {
            float v = values.get(i);
            if (v < 0) v = 0;
            if (v > maxValue) v = maxValue;
            float x = i * step;
            float y = h - ((v / maxValue) * (h - dp(4))) - dp(2);
            if (i == 0) {
                linePath.moveTo(x, y);
                fillPath.moveTo(x, h);
                fillPath.lineTo(x, y);
            } else {
                linePath.lineTo(x, y);
                fillPath.lineTo(x, y);
            }
        }
        fillPath.lineTo(w, h);
        fillPath.close();
        canvas.drawPath(fillPath, fillPaint);
        canvas.drawPath(linePath, linePaint);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
