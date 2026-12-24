package com.yadaventerprise.phoneserver.service;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import java.net.URI;
import java.util.List;

/** Safe ACTION_VIEW intent builder for dashboard and hosted-website links. */
public final class WidgetBrowserIntent {

    private WidgetBrowserIntent() {
    }

    public static Intent build(Context context, String url) {
        if (!isValidHttpUrl(url)) return null;
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        // Resolve a browser explicitly so non-browser http handlers are not chosen.
        try {
            Intent probe = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
                    .addCategory(Intent.CATEGORY_BROWSABLE);
            PackageManager pm = context.getPackageManager();
            List<ResolveInfo> handlers = pm.queryIntentActivities(probe,
                    PackageManager.MATCH_DEFAULT_ONLY);
            if (handlers != null) {
                for (ResolveInfo info : handlers) {
                    if (info.activityInfo != null && info.activityInfo.exported
                            && info.activityInfo.packageName != null) {
                        intent.setPackage(info.activityInfo.packageName);
                        break;
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Fall back to the standard browser-compatible ACTION_VIEW intent.
        }
        return intent;
    }

    public static boolean open(Context context, String url) {
        if (context == null) return false;
        Intent intent = build(context, url);
        if (intent == null) return false;
        try {
            context.startActivity(intent);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static boolean isValidHttpUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        String trimmed = url.trim();
        if (trimmed.length() > 2048) return false;
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return false;
            String host = uri.getHost();
            if (host == null || host.isEmpty()) return false;
            if (uri.getUserInfo() != null) return false;
            if (!host.matches("[A-Za-z0-9.\\[\\]:\\-]+")) return false;
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
