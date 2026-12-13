package com.yadaventerprise.phoneserver.ui.files;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.files.FileVersion;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class VersionHistoryAdapter extends RecyclerView.Adapter<VersionHistoryAdapter.VH> {
    interface Listener {
        void onRestore(FileVersion v);
        void onDelete(FileVersion v);
        void onOpen(FileVersion v);
        void onCompare(FileVersion v);
    }

    private final List<FileVersion> items;
    private final Listener listener;

    public VersionHistoryAdapter(List<FileVersion> items, Listener listener) {
        this.items = items;
        this.listener = listener;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_file_version, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        final FileVersion v = items.get(position);
        h.name.setText(v.originalName == null ? "Version" : v.originalName);
        String when = v.createdAt <= 0 ? ""
                : new SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault()).format(new Date(v.createdAt));
        String hash = v.checksum == null || v.checksum.isEmpty()
                ? "" : " • #" + v.checksum.substring(0, Math.min(8, v.checksum.length()));
        h.meta.setText(when + " • " + ServerStats.formatBytes(v.sizeBytes)
                + " • " + (v.reason == null ? "version" : v.reason) + hash);
        h.open.setOnClickListener(x -> listener.onOpen(v));
        h.compare.setOnClickListener(x -> listener.onCompare(v));
        h.restore.setOnClickListener(x -> listener.onRestore(v));
        h.delete.setOnClickListener(x -> listener.onDelete(v));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        TextView name, meta, open, compare, restore, delete;

        VH(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.version_name);
            meta = itemView.findViewById(R.id.version_meta);
            open = itemView.findViewById(R.id.btn_version_open);
            compare = itemView.findViewById(R.id.btn_version_compare);
            restore = itemView.findViewById(R.id.btn_version_restore);
            delete = itemView.findViewById(R.id.btn_version_delete);
        }
    }
}
