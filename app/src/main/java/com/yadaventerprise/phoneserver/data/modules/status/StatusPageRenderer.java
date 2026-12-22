package com.yadaventerprise.phoneserver.data.modules.status;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Renders a self-contained, escaped, light/dark status page (no external assets). */
public final class StatusPageRenderer {

    private StatusPageRenderer() {
    }

    public static String render(StatusSnapshot snapshot, StatusPageConfig config,
                                List<StatusSample> samples, List<StatusIncident> incidents) {
        StringBuilder html = new StringBuilder(6000);
        String title = escape(config == null ? "PhoneServer Status" : config.title);
        int refresh = config == null ? 60 : config.refreshSeconds;
        String state = snapshot == null ? StatusPageCollector.STATUS_OUTAGE : snapshot.status;
        String badgeLabel = StatusPageCollector.STATUS_OPERATIONAL.equals(state) ? "All systems operational"
                : (StatusPageCollector.STATUS_DEGRADED.equals(state) ? "Partial degradation" : "Service disruption");

        html.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<meta http-equiv=\"refresh\" content=\"").append(refresh).append("\">")
                .append("<meta name=\"color-scheme\" content=\"light dark\">")
                .append("<title>").append(title).append("</title><style>")
                .append(":root{--bg:#F7F6F2;--surface:#FCFCFA;--border:#E3E4DF;--accent:#2F6A45;")
                .append("--accent-soft:#EAF1EC;--text:#1C201D;--muted:#666D67;--ok:#2F6A45;")
                .append("--warn:#B26B1E;--bad:#B33838;--neutral:#7A827C}")
                .append("@media(prefers-color-scheme:dark){:root{--bg:#0D0F14;--surface:#161923;")
                .append("--border:#262B3A;--accent:#6BC48D;--accent-soft:#1E3026;--text:#F2F4F8;")
                .append("--muted:#8A93A6;--ok:#6BC48D;--warn:#E0A24E;--bad:#F07171;--neutral:#8A93A6}}")
                .append("*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);")
                .append("font:15px/1.55 system-ui,-apple-system,Segoe UI,Roboto,sans-serif}")
                .append("main{max-width:820px;margin:0 auto;padding:32px 20px 56px}")
                .append("header{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:12px;margin-bottom:24px}")
                .append("h1{margin:0;font-size:22px;letter-spacing:-.02em}h2{margin:28px 0 12px;font-size:15px;color:var(--muted);font-weight:600}")
                .append(".pill{display:inline-flex;align-items:center;gap:8px;border-radius:999px;padding:8px 14px;font-weight:600;font-size:13px;background:var(--accent-soft);color:var(--ok)}")
                .append(".pill.degraded{color:var(--warn)}.pill.outage{color:var(--bad)}")
                .append(".dot{width:8px;height:8px;border-radius:50%;background:currentColor}")
                .append(".card{background:var(--surface);border:1px solid var(--border);border-radius:12px;padding:18px;margin-bottom:12px}")
                .append(".grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:12px}")
                .append(".metric{background:var(--surface);border:1px solid var(--border);border-radius:12px;padding:14px}")
                .append(".metric span{display:block;color:var(--muted);font-size:12px}.metric strong{font-size:22px;letter-spacing:-.02em}")
                .append(".row{display:flex;justify-content:space-between;align-items:center;padding:8px 0;border-bottom:1px solid var(--border)}")
                .append(".row:last-child{border-bottom:0}.tag{font-size:12px;font-weight:600;color:var(--ok)}")
                .append(".tag.degraded{color:var(--warn)}.tag.outage{color:var(--bad)}.tag.neutral{color:var(--neutral)}")
                .append(".bars{display:flex;gap:3px;flex-wrap:wrap}.bars i{display:block;width:7px;height:28px;border-radius:2px;background:var(--ok);opacity:.85}")
                .append(".bars i.degraded{background:var(--warn)}.bars i.outage{background:var(--bad)}")
                .append(".incident{padding:12px 0;border-bottom:1px solid var(--border)}.incident:last-child{border-bottom:0}")
                .append(".incident small{color:var(--muted)}.muted{color:var(--muted);font-size:12px}")
                .append("footer{margin-top:28px;color:var(--muted);font-size:12px}</style></head><body><main>")
                .append("<header><h1>").append(title).append("</h1><div class=\"pill ")
                .append(escape(state)).append("\"><span class=\"dot\"></span>").append(badgeLabel).append("</div></header>");

        if (snapshot != null) {
            html.append("<div class=\"grid\">")
                    .append(metric("Health score", snapshot.healthScore + " / 100"))
                    .append(metric("Uptime", formatDuration(snapshot.uptimeMillis)))
                    .append(metric("Requests", String.valueOf(snapshot.requestCount)))
                    .append(metric("Open incidents", String.valueOf(snapshot.openIncidents)))
                    .append("</div>");
            html.append("<h2>Services</h2><div class=\"card\">");
            if (snapshot.services.isEmpty()) {
                html.append("<div class=\"muted\">No service checks reported.</div>");
            }
            for (StatusSnapshot.ServiceCheck check : snapshot.services) {
                html.append("<div class=\"row\"><span>").append(escape(check.name))
                        .append("</span><span class=\"tag ").append(checkClass(check.status))
                        .append("\">").append(escape(check.status)).append("</span></div>");
            }
            html.append("</div>");
            html.append("<h2>System health</h2><div class=\"card\">")
                    .append("<div class=\"row\"><span>Memory used</span><span>").append(snapshot.ramUsedPercent).append("%</span></div>")
                    .append("<div class=\"row\"><span>Storage used</span><span>").append(snapshot.storageUsedPercent).append("%</span></div>")
                    .append("<div class=\"row\"><span>Average latency</span><span>").append(snapshot.averageLatencyMillis).append(" ms</span></div>")
                    .append("<div class=\"row\"><span>HTTP errors / blocked</span><span>")
                    .append(snapshot.errorCount).append(" / ").append(snapshot.blockedCount).append("</span></div>")
                    .append("</div>");
            if (!snapshot.warnings.isEmpty()) {
                html.append("<h2>Active warnings</h2><div class=\"card\">");
                for (String warning : snapshot.warnings) {
                    html.append("<div class=\"muted\">").append(escape(warning)).append("</div>");
                }
                html.append("</div>");
            }
        }

        html.append("<h2>Recent uptime</h2><div class=\"card\"><div class=\"bars\">");
        if (samples == null || samples.isEmpty()) {
            html.append("<span class=\"muted\">Collecting samples…</span>");
        } else {
            int shown = Math.min(samples.size(), 144);
            int start = samples.size() - shown;
            for (int i = start; i < samples.size(); i++) {
                StatusSample sample = samples.get(i);
                html.append("<i class=\"").append(escape(sample.status)).append("\" title=\"")
                        .append(escape(formatTime(sample.time))).append(" · ")
                        .append(escape(sample.status)).append("\"></i>");
            }
        }
        html.append("</div><div class=\"muted\" style=\"margin-top:10px\">Most recent samples on the right</div></div>");

        html.append("<h2>Incidents</h2><div class=\"card\">");
        if (incidents == null || incidents.isEmpty()) {
            html.append("<div class=\"muted\">No incidents recorded.</div>");
        } else {
            int shown = Math.min(incidents.size(), 25);
            for (int i = 0; i < shown; i++) {
                StatusIncident incident = incidents.get(i);
                html.append("<div class=\"incident\"><div><strong>").append(escape(incident.title))
                        .append("</strong> <span class=\"tag ").append(checkClass(incident.severity))
                        .append("\">").append(incident.isOpen() ? "open" : "resolved")
                        .append("</span></div>");
                if (!incident.detail.isEmpty()) {
                    html.append("<div>").append(escape(incident.detail)).append("</div>");
                }
                html.append("<small>").append(escape(formatTime(incident.createdAt))).append("</small></div>");
            }
        }
        html.append("</div><footer>Auto-refreshes every ").append(refresh)
                .append(" seconds · Aggregate status only, no device identifiers or credentials.</footer>")
                .append("</main></body></html>");
        return html.toString();
    }

    private static String metric(String label, String value) {
        return "<div class=\"metric\"><span>" + escape(label) + "</span><strong>" + escape(value) + "</strong></div>";
    }

    private static String checkClass(String status) {
        if (StatusPageCollector.STATUS_DEGRADED.equalsIgnoreCase(status)
                || StatusIncident.SEVERITY_WARNING.equalsIgnoreCase(status)) return "degraded";
        if (StatusPageCollector.STATUS_OUTAGE.equalsIgnoreCase(status)
                || StatusIncident.SEVERITY_CRITICAL.equalsIgnoreCase(status)) return "outage";
        if (StatusPageCollector.STATUS_OPERATIONAL.equalsIgnoreCase(status)
                || StatusIncident.SEVERITY_INFO.equalsIgnoreCase(status)) return "";
        return "neutral";
    }

    private static String formatTime(long millis) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(millis));
    }

    private static String formatDuration(long millis) {
        long seconds = Math.max(0, millis) / 1000L;
        long days = seconds / 86400L;
        long hours = (seconds % 86400L) / 3600L;
        long minutes = (seconds % 3600L) / 60L;
        if (days > 0) return days + "d " + hours + "h";
        if (hours > 0) return hours + "h " + minutes + "m";
        return minutes + "m " + (seconds % 60L) + "s";
    }

    public static String escape(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&#39;"); break;
                default:
                    if (c < 0x20 || c == 0x7f) out.append(' ');
                    else out.append(c);
            }
        }
        return out.toString();
    }
}
