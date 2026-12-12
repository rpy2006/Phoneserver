package com.yadaventerprise.phoneserver.ui.files;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.files.TrashEntry;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import java.util.List;

public class RecycleBinAdapter extends RecyclerView.Adapter<RecycleBinAdapter.VH> {

    interface Listener {
        void onRestore(TrashEntry entry);
        void onDeleteForever(TrashEntry entry);
    }

    private final List<TrashEntry> items;
    private final Listener listener;

    public RecycleBinAdapter(List<TrashEntry> items, Listener listener) {
        this.items = items;
        this.listener = listener;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_recycle_bin, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        final TrashEntry e = items.get(position);
        h.name.setText(e.originalName == null || e.originalName.isEmpty() ? "(unknown)" : e.originalName);
        String origin = TrashEntry.SOURCE_PROJECT.equals(e.source)
                ? ("Project file" + (e.originalPath == null || e.originalPath.isEmpty() ? "" : " • " + e.originalPath))
                : (e.originalPath == null ? "" : e.originalPath);
        String meta = origin + " • " + ServerStats.formatBytes(e.sizeBytes) + " • Deleted " + RecycleBinActivity.formatDate(e.deletedAt);
        h.meta.setText(meta);
        h.restore.setOnClickListener(v -> listener.onRestore(e));
        h.delete.setOnClickListener(v -> listener.onDeleteForever(e));
    }

    @Override
    public int getItemCount() { return items.size(); }

    static class VH extends RecyclerView.ViewHolder {
        TextView name; TextView meta; TextView restore; TextView delete;
        VH(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.trash_name);
            meta = itemView.findViewById(R.id.trash_meta);
            restore = itemView.findViewById(R.id.btn_restore);
            delete = itemView.findViewById(R.id.btn_delete_forever);
        }
    }
}
