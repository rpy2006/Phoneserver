package com.yadaventerprise.phoneserver.util;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.widget.ImageViewCompat;
import com.yadaventerprise.phoneserver.R;

/**
 * Centralised tinting for PhoneServer's UI icons.
 *
 * <p>Only views explicitly marked with {@code android:tag="ui_icon"} (or passed
 * directly to {@link #tint(ImageView)}) are recoloured. This deliberately never
 * touches QR codes, thumbnails, launcher icons, illustrations or status
 * indicators, which have their own meaningful colours.</p>
 */
public final class UiIcons {

    public static final String TAG_UI_ICON = "ui_icon";
    private static ColorStateList cachedTint;

    private UiIcons() {
    }

    /** Returns the shared mint-green icon tint from {@code @color/icon_mint}. */
    public static ColorStateList tint(Context context) {
        if (cachedTint == null) {
            cachedTint = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.icon_mint));
        }
        return cachedTint;
    }

    /** Applies the shared tint to a single UI icon view (ImageButton is an ImageView). */
    public static void tint(ImageView view) {
        if (view != null) ImageViewCompat.setImageTintList(view, tint(view.getContext()));
    }

    /** Tints a drawable before assigning it to a UI icon view in code. */
    public static Drawable tintDrawable(Context context, Drawable drawable) {
        if (drawable == null) return null;
        Drawable wrapped = DrawableCompat.wrap(drawable).mutate();
        DrawableCompat.setTintList(wrapped, tint(context));
        return wrapped;
    }

    /** Applies the shared tint to all tagged icon views under {@code root}. */
    public static void applyToHierarchy(View root) {
        if (!(root instanceof ViewGroup)) return;
        applyToChildren((ViewGroup) root);
    }

    private static void applyToChildren(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof ImageView && TAG_UI_ICON.equals(child.getTag())) {
                tint((ImageView) child);
            }
            if (child instanceof ViewGroup) {
                applyToChildren((ViewGroup) child);
            }
        }
    }
}
