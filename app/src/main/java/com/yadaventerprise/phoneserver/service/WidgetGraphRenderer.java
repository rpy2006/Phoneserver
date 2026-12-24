package com.yadaventerprise.phoneserver.service;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import com.yadaventerprise.phoneserver.data.monitor.WidgetMetricSample;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Renders RemoteViews-safe bitmap line graphs (no custom View inside RemoteViews).
 * Only real samples are plotted; when fewer than two samples exist a text placeholder
 * explains that data is being collected instead of drawing fabricated points.
 */
public final class WidgetGraphRenderer {

    public static final int WIDTH = 360;
    public static final int HEIGHT = 104;
    private static final int MAX_POINTS = 24;
    private static final int LEFT = 52;
    private static final int RIGHT_PAD = 10;
    private static final int TOP = 10;
    private static final int BOTTOM = 16;

    private static final int BG = 0xFFFCFCFA;
    private static final int GRID = 0xFFE3E4DF;
    private static final int LABEL = 0xFF666D67;
    private static final int RAM_LINE = 0xFF2F6A45;
    private static final int RAM_FILL = 0x332F6A45;
    private static final int DOWN_LINE = 0xFF2F6A45;
    private static final int UP_LINE = 0xFFC97A2B;

    private WidgetGraphRenderer() {
    }

    public static Bitmap renderRamGraph(List<WidgetMetricSample> samples) {
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(BG);
        Paint grid = paint(GRID, 1f, Paint.Style.STROKE);
        Paint label = paint(LABEL, 14f, Paint.Style.FILL);
        float plotHeight = HEIGHT - TOP - BOTTOM;
        drawGrid(canvas, grid, label, plotHeight, "100%", "50%", "0%");

        List<WidgetMetricSample> points = recent(samples, true, false);
        if (points.size() < 2) {
            drawMessage(canvas, label, points.isEmpty() ? "RAM data unavailable" : "Collecting RAM samples");
            return bitmap;
        }

        Paint line = paint(RAM_LINE, 3f, Paint.Style.STROKE);
        Paint fill = paint(RAM_FILL, 1f, Paint.Style.FILL);
        Path area = new Path();
        Path stroke = new Path();
        float step = (WIDTH - LEFT - RIGHT_PAD) / (points.size() - 1f);
        for (int i = 0; i < points.size(); i++) {
            int pct = Math.max(0, Math.min(100, points.get(i).ramPercent));
            float x = LEFT + i * step;
            float y = TOP + plotHeight - (pct / 100f) * plotHeight;
            if (i == 0) {
                stroke.moveTo(x, y);
                area.moveTo(x, TOP + plotHeight);
                area.lineTo(x, y);
            } else {
                stroke.lineTo(x, y);
                area.lineTo(x, y);
            }
        }
        area.lineTo(LEFT + (points.size() - 1) * step, TOP + plotHeight);
        area.close();
        canvas.drawPath(area, fill);
        canvas.drawPath(stroke, line);

        int last = Math.max(0, Math.min(100, points.get(points.size() - 1).ramPercent));
        canvas.drawText(last + "%", WIDTH - 56, TOP + 12, paint(RAM_LINE, 15f, Paint.Style.FILL));
        return bitmap;
    }

    public static Bitmap renderTrafficGraph(List<WidgetMetricSample> samples) {
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(BG);
        Paint grid = paint(GRID, 1f, Paint.Style.STROKE);
        Paint label = paint(LABEL, 13f, Paint.Style.FILL);
        float plotHeight = HEIGHT - TOP - BOTTOM;

        List<WidgetMetricSample> points = recent(samples, false, true);
        if (points.size() < 2) {
            drawGrid(canvas, grid, label, plotHeight, "Traffic", "", "0 B/s");
            drawMessage(canvas, label, points.isEmpty() ? "Traffic data unavailable" : "Collecting traffic samples");
            return bitmap;
        }

        long max = 1024L;
        for (WidgetMetricSample s : points) {
            max = Math.max(max, Math.max(s.deviceRxBps, s.deviceTxBps));
        }
        String maxLabel = WidgetMetricsCollector.formatRate(max, true);
        drawGrid(canvas, grid, label, plotHeight, maxLabel, "", "0 B/s");

        drawRateLine(canvas, points, true, paint(DOWN_LINE, 3f, Paint.Style.STROKE), plotHeight, max);
        drawRateLine(canvas, points, false, paint(UP_LINE, 3f, Paint.Style.STROKE), plotHeight, max);

        WidgetMetricSample last = points.get(points.size() - 1);
        Paint downPaint = paint(DOWN_LINE, 14f, Paint.Style.FILL);
        Paint upPaint = paint(UP_LINE, 14f, Paint.Style.FILL);
        canvas.drawText("DL " + WidgetMetricsCollector.formatRate(last.deviceRxBps, true),
                WIDTH - 158, TOP + 12, downPaint);
        canvas.drawText("UL " + WidgetMetricsCollector.formatRate(last.deviceTxBps, true),
                WIDTH - 158, TOP + 28, upPaint);
        return bitmap;
    }

    private static void drawRateLine(Canvas canvas, List<WidgetMetricSample> points,
                                     boolean download, Paint paint, float plotHeight, long max) {
        Path path = new Path();
        float step = (WIDTH - LEFT - RIGHT_PAD) / (points.size() - 1f);
        for (int i = 0; i < points.size(); i++) {
            WidgetMetricSample s = points.get(i);
            long value = Math.max(0, download ? s.deviceRxBps : s.deviceTxBps);
            float ratio = Math.min(1f, value / (float) max);
            float x = LEFT + i * step;
            float y = TOP + plotHeight - ratio * plotHeight;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        canvas.drawPath(path, paint);
    }

    private static void drawGrid(Canvas canvas, Paint grid, Paint label, float plotHeight,
                                 String top, String middle, String bottom) {
        float[] ratios = {0f, 0.5f, 1f};
        String[] labels = {bottom, middle, top};
        for (int i = 0; i < ratios.length; i++) {
            float y = TOP + plotHeight - ratios[i] * plotHeight;
            canvas.drawLine(LEFT, y, WIDTH - RIGHT_PAD, y, grid);
            if (!labels[i].isEmpty()) {
                canvas.drawText(labels[i], 4, y + 4, label);
            }
        }
    }

    private static void drawMessage(Canvas canvas, Paint label, String message) {
        float width = label.measureText(message);
        canvas.drawText(message, Math.max(8f, (WIDTH - width) / 2f), HEIGHT / 2f + 5f, label);
    }

    private static List<WidgetMetricSample> recent(List<WidgetMetricSample> samples,
                                                    boolean requireRam, boolean requireTraffic) {
        List<WidgetMetricSample> out = new ArrayList<>();
        if (samples == null) return out;
        for (WidgetMetricSample s : samples) {
            if (s == null) continue;
            if (requireRam && !s.ramAvailable) continue;
            if (requireTraffic && !s.deviceRateSupported) continue;
            out.add(s);
        }
        if (out.size() > MAX_POINTS) out = new ArrayList<>(out.subList(out.size() - MAX_POINTS, out.size()));
        return out;
    }

    private static Paint paint(int color, float width, Paint.Style style) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        paint.setStrokeWidth(width);
        paint.setStyle(style);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        return paint;
    }

    /** Short summary string useful for diagnostics (no secrets or addresses). */
    public static String describe(List<WidgetMetricSample> samples) {
        if (samples == null || samples.isEmpty()) return "no samples";
        WidgetMetricSample first = samples.get(0);
        WidgetMetricSample last = samples.get(samples.size() - 1);
        return String.format(Locale.US, "%d samples (%dms span)",
                samples.size(), Math.max(0, last.time - first.time));
    }
}
