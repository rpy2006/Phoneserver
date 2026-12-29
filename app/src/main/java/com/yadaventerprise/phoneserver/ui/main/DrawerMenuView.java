package com.yadaventerprise.phoneserver.ui.main;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.annotation.SuppressLint;
import android.content.res.XmlResourceParser;
import androidx.appcompat.content.res.AppCompatResources;
import com.yadaventerprise.phoneserver.R;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the grouped navigation drawer rows from {@code R.menu.nav_drawer_menu}.
 *
 * <p>Kept separate from {@link MainActivity} so the menu structure, active
 * state and search filtering can be verified without launching the activity.</p>
 */
final class DrawerMenuView {

    interface SelectionListener {
        void onDestinationSelected(int itemId);
    }

    static final class RowSpec {
        final int groupId;
        final int id;
        final String title;
        final Drawable icon;

        RowSpec(int groupId, int id, String title, Drawable icon) {
            this.groupId = groupId;
            this.id = id;
            this.title = title;
            this.icon = icon;
        }
    }

    static final class Row {
        final int id;
        final String title;
        final String aliases;
        final View view;
        final ImageView iconView;
        final TextView titleView;

        Row(int id, String title, String aliases, View view, ImageView iconView, TextView titleView) {
            this.id = id;
            this.title = title;
            this.aliases = aliases;
            this.view = view;
            this.iconView = iconView;
            this.titleView = titleView;
        }
    }

    static final class FilterResult {
        final int visibleCount;
        final int firstVisibleId;

        FilterResult(int visibleCount, int firstVisibleId) {
            this.visibleCount = visibleCount;
            this.firstVisibleId = firstVisibleId;
        }
    }

    private static final int[] GROUP_IDS = {
            R.id.group_drawer_main,
            R.id.group_drawer_server,
            R.id.group_drawer_management,
            R.id.group_drawer_dev_network,
            R.id.group_drawer_network_hosting,
            R.id.group_drawer_files_services,
            R.id.group_drawer_api_docs,
            R.id.group_drawer_account
    };

    private static final int[] GROUP_TITLES = {
            R.string.nav_drawer_group_main,
            R.string.nav_drawer_group_server,
            R.string.nav_drawer_group_management,
            R.string.nav_drawer_group_dev_network,
            R.string.nav_drawer_group_network_hosting,
            R.string.nav_drawer_group_files_services,
            R.string.nav_drawer_group_api_docs,
            R.string.nav_drawer_group_account
    };

    private final List<Row> rows = new ArrayList<>();
    private final List<View> groupHeaders = new ArrayList<>();
    private final List<List<Row>> rowsByGroup = new ArrayList<>();
    private SelectionListener listener;
    private int activeItemId = -1;

    DrawerMenuView(Context context, LinearLayout container) {
        List<RowSpec> specs = readMenu(context);
        LayoutInflater inflater = LayoutInflater.from(context);

        for (int g = 0; g < GROUP_IDS.length; g++) {
            int groupId = GROUP_IDS[g];
            View header = inflater.inflate(R.layout.item_nav_drawer_header, container, false);
            TextView groupTitle = header.findViewById(R.id.nav_group_title);
            groupTitle.setText(GROUP_TITLES[g]);
            if (g == 0) {
                header.findViewById(R.id.nav_group_divider).setVisibility(View.GONE);
            }
            container.addView(header);
            groupHeaders.add(header);

            List<Row> groupRows = new ArrayList<>();
            rowsByGroup.add(groupRows);

            for (RowSpec spec : specs) {
                if (spec.groupId != groupId) continue;
                View rowView = inflater.inflate(R.layout.item_nav_drawer, container, false);
                ImageView iconView = rowView.findViewById(R.id.nav_item_icon);
                iconView.setImageDrawable(spec.icon);
                TextView titleView = rowView.findViewById(R.id.nav_item_title);
                titleView.setText(spec.title);
                Row row = new Row(spec.id, spec.title,
                        DrawerSearch.aliasesFor(spec.id), rowView, iconView, titleView);
                rowView.setOnClickListener(v -> {
                    if (listener != null) listener.onDestinationSelected(row.id);
                });
                container.addView(rowView);
                rows.add(row);
                groupRows.add(row);
            }
        }
    }

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    /** Parses the menu resource once so order, IDs, titles and icons stay canonical. */
    @SuppressLint("ResourceType") // Menu resources are XML and work with Resources.getXml.
    static List<RowSpec> readMenu(Context context) {
        List<RowSpec> specs = new ArrayList<>();
        XmlResourceParser parser = context.getResources().getXml(R.menu.nav_drawer_menu);
        try {
            int groupId = 0;
            int eventType = parser.getEventType();
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    String tag = parser.getName();
                    if ("group".equals(tag)) {
                        groupId = parser.getAttributeResourceValue(ANDROID_NS, "id", 0);
                    } else if ("item".equals(tag)) {
                        int id = parser.getAttributeResourceValue(ANDROID_NS, "id", 0);
                        int titleRes = parser.getAttributeResourceValue(ANDROID_NS, "title", 0);
                        String title = titleRes != 0
                                ? context.getString(titleRes)
                                : parser.getAttributeValue(ANDROID_NS, "title");
                        int iconRes = parser.getAttributeResourceValue(ANDROID_NS, "icon", 0);
                        Drawable icon = iconRes != 0
                                ? AppCompatResources.getDrawable(context, iconRes) : null;
                        specs.add(new RowSpec(groupId, id, title == null ? "" : title, icon));
                    }
                } else if (eventType == XmlPullParser.END_TAG && "group".equals(parser.getName())) {
                    groupId = 0;
                }
                eventType = parser.next();
            }
        } catch (XmlPullParserException | IOException e) {
            throw new IllegalStateException("Could not read navigation drawer menu", e);
        } finally {
            parser.close();
        }
        return specs;
    }

    void setSelectionListener(SelectionListener listener) {
        this.listener = listener;
    }

    List<Row> getRows() {
        return rows;
    }

    List<View> getGroupHeaders() {
        return groupHeaders;
    }

    int getActiveItemId() {
        return activeItemId;
    }

    void setActiveItem(int itemId) {
        activeItemId = itemId;
        for (Row row : rows) {
            boolean active = row.id == itemId;
            row.view.setActivated(active);
            row.iconView.refreshDrawableState();
            row.titleView.setActivated(active);
            row.titleView.refreshDrawableState();
            row.titleView.setText(active ? boldTitle(row.title) : row.title);
        }
    }

    private static CharSequence boldTitle(String title) {
        SpannableString span = new SpannableString(title);
        span.setSpan(new StyleSpan(Typeface.BOLD), 0, title.length(), 0);
        return span;
    }

    /** Filters destinations by title/aliases and hides empty section headers. */
    FilterResult filter(String query) {
        boolean searching = !DrawerSearch.normalize(query).isEmpty();
        int visibleCount = 0;
        int firstVisibleId = -1;

        for (int g = 0; g < groupHeaders.size(); g++) {
            int groupVisible = 0;
            for (Row row : rowsByGroup.get(g)) {
                boolean match = !searching
                        || DrawerSearch.matches(query, row.title, row.aliases);
                row.view.setVisibility(match ? View.VISIBLE : View.GONE);
                if (match) {
                    groupVisible++;
                    visibleCount++;
                    if (firstVisibleId < 0) firstVisibleId = row.id;
                }
            }
            View header = groupHeaders.get(g);
            header.setVisibility(!searching || groupVisible > 0 ? View.VISIBLE : View.GONE);
            header.findViewById(R.id.nav_group_divider)
                    .setVisibility(!searching && g > 0 ? View.VISIBLE : View.GONE);
        }
        return new FilterResult(visibleCount, firstVisibleId);
    }
}
