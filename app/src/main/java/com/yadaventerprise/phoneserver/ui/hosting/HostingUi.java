package com.yadaventerprise.phoneserver.ui.hosting;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import com.yadaventerprise.phoneserver.R;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shared async runner and header styling for hosting screens. */
public final class HostingUi {

    private static final ExecutorService WORKER =
            Executors.newCachedThreadPool(r -> new Thread(r, "PhoneServer-hosting-ui"));

    private HostingUi() {
    }

    public interface Action<T> {
        void onResult(T result);
    }

    @FunctionalInterface
    public interface Work<T> {
        T get() throws Exception;
    }

    public static void setupHeader(Activity activity, int backId, int titleId, int subtitleId) {
        View back = activity.findViewById(backId);
        if (back != null) back.setOnClickListener(v -> activity.finish());
        TextView title = activity.findViewById(titleId);
        TextView subtitle = activity.findViewById(subtitleId);
        if (title != null) title.setTextColor(activity.getColor(R.color.home_text_primary));
        if (subtitle != null) subtitle.setTextColor(activity.getColor(R.color.home_text_secondary));
    }

    public static void runAsync(Activity activity, Work<?> work, Action<Object> onDone) {
        activity.runOnUiThread(() -> setBusy(activity, true));
        WORKER.execute(() -> {
            Object result = null;
            String error = "";
            try {
                result = work.get();
            } catch (Exception e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final Object finalResult = result;
            final String finalError = error;
            activity.runOnUiThread(() -> {
                setBusy(activity, false);
                if (!finalError.isEmpty()) showError(activity, finalError);
                else if (onDone != null) onDone.onResult(finalResult);
            });
        });
    }

    public static void setBusy(Activity activity, boolean busy) {
        View progress = activity.findViewById(R.id.hosting_inline_progress);
        if (progress != null) progress.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    public static void showError(Activity activity, String message) {
        TextView banner = activity.findViewById(R.id.hosting_error_banner);
        if (banner != null) {
            banner.setText(message);
            banner.setVisibility(View.VISIBLE);
        } else {
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
        }
    }

    public static void clearError(Activity activity) {
        TextView banner = activity.findViewById(R.id.hosting_error_banner);
        if (banner != null) banner.setVisibility(View.GONE);
    }

    public static void toast(Context context, String message) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
    }

    public static void start(Context context, Class<?> cls) {
        context.startActivity(new Intent(context, cls));
    }
}
