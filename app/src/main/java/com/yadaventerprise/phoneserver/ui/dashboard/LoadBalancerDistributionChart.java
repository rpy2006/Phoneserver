package com.yadaventerprise.phoneserver.ui.dashboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Horizontal bar chart of real proxied request counts per node. Each bar is
 * proportional to the share of traffic handled by that distinct node; no
 * synthetic or interpolated values are drawn.
 */
public class LoadBalancerDistributionChart extends View {

    public static final class Entry {
        public final String name;
        public final long requests;
        public final boolean healthy;

        public Entry(String name, long requests, boolean healthy) {
            this.name = name == null ? "node" : name;
            this.requests = Math.max(0, requests);
            this.healthy = healthy;
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dividerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public LoadBalancerDistributionChart(Context context, AttributeSet attrs) {
        super(context, attrs);
        labelPaint.setColor(getResources().getColor(R.color.home_text_primary));
        labelPaint.setTextSize(24f);
        valuePaint.setColor(getResources().getColor(R.color.home_text_secondary));
        valuePaint.setTextSize(22f);
        trackPaint.setColor(getResources().getColor(R.color.app_divider));
        dividerPaint.setColor(getResources().getColor(R.color.app_divider));
        barPaint.setColor(getResources().getColor(R.color.gauge_green));
    }

    public void setEntries(List<Entry> values) {
        entries.clear();
        if (values != null) entries.addAll(values);
        invalidate();
    }

    public static Entry fromNode(LoadBalancerNode node, long requests) {
        return new Entry(node.name, requests,
                LoadBalancerNode.HEALTHY.equals(node.healthStatus));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (entries.isEmpty()) return;
        float width = getWidth();
        float rowHeight = Math.min(72f, getHeight() / (float) entries.size());
        float barHeight = Math.max(10f, Math.min(20f, rowHeight * 0.36f));
        float labelSize = Math.max(18f, getResources().getDisplayMetrics().density * 12f);
        labelPaint.setTextSize(labelSize);
        valuePaint.setTextSize(labelSize * 0.9f);

        long total = 0;
        long max = 1;
        for (Entry e : entries) {
            total += e.requests;
            max = Math.max(max, e.requests);
        }
        float labelColumn = Math.min(width * 0.42f, 220f);
        int green = getResources().getColor(R.color.online_green);
        int amber = getResources().getColor(R.color.status_amber);
        int red = getResources().getColor(R.color.offline_red);

        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            float top = i * rowHeight;
            String name = entry.name.length() > 18
                    ? entry.name.substring(0, 17) + '\u2026' : entry.name;
            canvas.drawText(name, 0, top + labelSize + 4f, labelPaint);

            float barLeft = labelColumn;
            float barRight = width - 4f;
            float barWidth = Math.max(1f, barRight - barLeft);
            float y = top + labelSize + 10f;
            canvas.drawRoundRect(barLeft, y, barLeft + barWidth, y + barHeight,
                    6f, 6f, trackPaint);
            float filled = barWidth * (entry.requests / (float) max);
            if (filled > 0.5f) {
                barPaint.setColor(entry.healthy ? green : (entry.requests > 0 ? amber : red));
                canvas.drawRoundRect(barLeft, y, barLeft + filled, y + barHeight,
                        6f, 6f, barPaint);
            }
            long share = total == 0 ? 0 : Math.round(entry.requests * 100d / total);
            String value = total == 0
                    ? "0 req"
                    : String.format(Locale.US, "%d req · %d%%", entry.requests, share);
            float valueWidth = valuePaint.measureText(value);
            canvas.drawText(value, barRight - valueWidth, top + labelSize + 4f, valuePaint);
        }
    }
}
