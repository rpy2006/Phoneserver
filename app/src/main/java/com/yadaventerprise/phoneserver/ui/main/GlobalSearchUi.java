package com.yadaventerprise.phoneserver.ui.main;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.util.UiIcons;
import java.util.ArrayList;
import java.util.List;

/** Wires the integrated Home search bar to {@link GlobalSearch} and destination navigation. */
final class GlobalSearchUi {

    private final Activity activity;
    private final View bar;
    private final EditText input;
    private final ImageButton clearButton;
    private final View panel;
    private final TextView statusText;
    private final LinearLayout resultsContainer;
    private final TextView emptyText;
    private final View content;
    private final List<GlobalSearch.Entry> entries;
    private final List<GlobalSearch.Entry> visibleEntries = new ArrayList<>();
    private boolean active;

    GlobalSearchUi(View root, Activity activity) {
        this.activity = activity;
        this.bar = root.findViewById(R.id.home_search_bar);
        this.input = root.findViewById(R.id.home_search_input);
        this.clearButton = root.findViewById(R.id.home_search_clear);
        this.panel = root.findViewById(R.id.home_search_panel);
        this.statusText = root.findViewById(R.id.home_search_status);
        this.resultsContainer = root.findViewById(R.id.home_search_results);
        this.emptyText = root.findViewById(R.id.home_search_empty);
        this.content = root.findViewById(R.id.home_content);
        this.entries = GlobalSearch.entries(activity.getApplicationContext());

        bar.setOnClickListener(v -> open());
        input.setOnFocusChangeListener((v, focused) -> {
            if (focused) open();
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                if (active) refresh();
            }
        });
        input.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE) {
                if (!visibleEntries.isEmpty()) {
                    select(visibleEntries.get(0));
                }
                return true;
            }
            return false;
        });
        clearButton.setOnClickListener(v -> {
            input.setText("");
            input.requestFocus();
            showKeyboard();
        });
    }

    boolean isActive() {
        return active;
    }

    void open() {
        if (active) return;
        active = true;
        panel.setVisibility(View.VISIBLE);
        if (content != null) content.setVisibility(View.GONE);
        refresh();
        input.requestFocus();
        showKeyboard();
    }

    /** Consumes Back once when the search panel is open; otherwise returns false. */
    boolean handleBackPressed() {
        if (!active) return false;
        close();
        return true;
    }

    void close() {
        active = false;
        hideKeyboard();
        input.clearFocus();
        input.setText("");
        panel.setVisibility(View.GONE);
        if (content != null) content.setVisibility(View.VISIBLE);
    }

    void onPause() {
        hideKeyboard();
    }

    private void refresh() {
        String query = input.getText().toString();
        boolean hasQuery = !DrawerSearch.normalize(query).isEmpty();
        clearButton.setVisibility(hasQuery ? View.VISIBLE : View.GONE);
        visibleEntries.clear();
        visibleEntries.addAll(GlobalSearch.filter(entries, query));
        resultsContainer.removeAllViews();

        if (!hasQuery) {
            statusText.setText("Search destinations, modules and settings");
            statusText.setVisibility(View.VISIBLE);
            emptyText.setVisibility(View.GONE);
            return;
        }
        statusText.setText(visibleEntries.size() + " result"
                + (visibleEntries.size() == 1 ? "" : "s"));
        statusText.setVisibility(View.VISIBLE);
        if (visibleEntries.isEmpty()) {
            emptyText.setText("No matching destinations");
            emptyText.setVisibility(View.VISIBLE);
            return;
        }
        emptyText.setVisibility(View.GONE);
        for (GlobalSearch.Entry entry : visibleEntries) {
            resultsContainer.addView(bindRow(entry));
        }
    }

    private View bindRow(GlobalSearch.Entry entry) {
        View row = LayoutInflater.from(activity)
                .inflate(R.layout.item_global_search_row, resultsContainer, false);
        ImageView icon = row.findViewById(R.id.search_result_icon);
        if (entry.icon != null) {
            icon.setImageDrawable(entry.icon);
        } else if (entry.iconRes != 0) {
            icon.setImageResource(entry.iconRes);
        }
        UiIcons.tint(icon);
        ((TextView) row.findViewById(R.id.search_result_title)).setText(entry.title);
        row.setOnClickListener(v -> select(entry));
        return row;
    }

    private void select(GlobalSearch.Entry entry) {
        close();
        if (entry.isDrawerDestination()) {
            if (activity instanceof MainActivity) {
                ((MainActivity) activity).openDrawerDestination(entry.drawerItemId);
            }
        } else if (entry.activityClass != null) {
            try {
                activity.startActivity(new Intent(activity, entry.activityClass));
            } catch (RuntimeException e) {
                Toast.makeText(activity, "Could not open " + entry.title, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void showKeyboard() {
        if (!active) return;
        input.post(() -> {
            if (!active) return;
            InputMethodManager manager = (InputMethodManager)
                    activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (manager != null) manager.showSoftInput(input, 0);
        });
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager)
                activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null) manager.hideSoftInputFromWindow(input.getWindowToken(), 0);
    }
}
