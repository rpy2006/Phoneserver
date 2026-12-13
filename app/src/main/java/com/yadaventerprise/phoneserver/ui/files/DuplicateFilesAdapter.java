package com.yadaventerprise.phoneserver.ui.files;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.files.DuplicateFinder;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Flattened, collapsible duplicate groups with per-copy actions. */
public class DuplicateFilesAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    interface Listener {
        void onOpenEntry(DuplicateFinder.Entry entry);
        void onEntryMenu(View anchor, DuplicateFinder.Entry entry);
    }

    private static final int TYPE_GROUP = 0;
    private static final int TYPE_ENTRY = 1;

    private static final class Row {
        final DuplicateFinder.Group group;
        final DuplicateFinder.Entry entry;

        Row(DuplicateFinder.Group group, DuplicateFinder.Entry entry) {
            this.group = group;
            this.entry = entry;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private final List<DuplicateFinder.Group> groups = new ArrayList<>();
    private final Set<String> collapsed = new HashSet<>();
    private final Listener listener;

    public DuplicateFilesAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setGroups(List<DuplicateFinder.Group> next) {
        groups.clear();
        if (next != null) groups.addAll(next);
        rebuild();
    }

    private void toggle(DuplicateFinder.Group group) {
        String key = group.hash == null ? "" : group.hash;
        if (!collapsed.remove(key)) collapsed.add(key);
        rebuild();
    }

    private void rebuild() {
        rows.clear();
        for (DuplicateFinder.Group group : groups) {
            rows.add(new Row(group, null));
            if (collapsed.contains(group.hash == null ? "" : group.hash)) continue;
            for (DuplicateFinder.Entry entry : group.entries) {
                rows.add(new Row(group, entry));
            }
        }
        notifyDataSetChanged();
    }

    @Override public int getItemViewType(int position) {
        return rows.get(position).entry == null ? TYPE_GROUP : TYPE_ENTRY;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_GROUP) {
            return new GroupHolder(inflater.inflate(R.layout.item_duplicate_group, parent, false));
        }
        return new EntryHolder(inflater.inflate(R.layout.item_duplicate_entry, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Row row = rows.get(position);
        if (holder instanceof GroupHolder) {
            GroupHolder h = (GroupHolder) holder;
            final DuplicateFinder.Group group = row.group;
            int copies = group.entries.size();
            long wasted = group.size * Math.max(0, copies - 1);
            h.title.setText(copies + (copies == 1 ? " copy" : " copies") + " • "
                    + ServerStats.formatBytes(group.size) + " each");
            h.hash.setText("SHA-256 " + shortHash(group.hash) + " • "
                    + ServerStats.formatBytes(wasted) + " reclaimable");
            h.chevron.setText(collapsed.contains(group.hash == null ? "" : group.hash) ? "▸" : "▾");
            h.itemView.setOnClickListener(v -> toggle(group));
            return;
        }
        final DuplicateFinder.Entry entry = row.entry;
        EntryHolder h = (EntryHolder) holder;
        h.name.setText(entry.name == null || entry.name.isEmpty() ? "(unnamed)" : entry.name);
        String source = "project".equals(entry.source) ? "Project" : "Public";
        String path = entry.path == null ? "" : entry.path;
        h.meta.setText(source + " • " + path + " • " + ServerStats.formatBytes(entry.size));
        h.itemView.setOnClickListener(v -> listener.onOpenEntry(entry));
        h.menu.setOnClickListener(v -> listener.onEntryMenu(v, entry));
    }

    @Override public int getItemCount() {
        return rows.size();
    }

    private static String shortHash(String hash) {
        if (hash == null) return "";
        return hash.length() <= 16 ? hash : hash.substring(0, 16);
    }

    static class GroupHolder extends RecyclerView.ViewHolder {
        final TextView chevron;
        final TextView title;
        final TextView hash;

        GroupHolder(@NonNull View itemView) {
            super(itemView);
            chevron = itemView.findViewById(R.id.group_chevron);
            title = itemView.findViewById(R.id.group_title);
            hash = itemView.findViewById(R.id.group_hash);
        }
    }

    static class EntryHolder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView meta;
        final ImageView menu;

        EntryHolder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.entry_name);
            meta = itemView.findViewById(R.id.entry_meta);
            menu = itemView.findViewById(R.id.entry_menu);
        }
    }
}
