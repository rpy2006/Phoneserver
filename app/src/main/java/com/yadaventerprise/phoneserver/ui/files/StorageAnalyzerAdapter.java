package com.yadaventerprise.phoneserver.ui.files;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class StorageAnalyzerAdapter extends RecyclerView.Adapter<StorageAnalyzerAdapter.VH> {
    public static class Row {
        public static final int KIND_PUBLIC_FILE = 1;
        public static final int KIND_PROJECT_FILE = 2;
        public int kind;
        public String title;
        public String subtitle;
        public String projectId;
        public String fileId;
        public String path;
        public String name;
        public long size;
        public File publicFile;
    }

    interface Listener { void onRowClick(Row row); }

    private final Listener listener;
    private final List<Row> rows = new ArrayList<Row>();

    public StorageAnalyzerAdapter(Listener listener) { this.listener = listener; }

    public void setRows(List<Row> newRows) {
        rows.clear();
        if (newRows != null) rows.addAll(newRows);
        notifyDataSetChanged();
    }

    @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_storage_analyzer_row, parent, false);
        return new VH(v);
    }

    @Override public void onBindViewHolder(@NonNull VH h, int position) {
        final Row r = rows.get(position);
        h.title.setText(r.title == null ? "" : r.title);
        h.subtitle.setText(r.subtitle == null ? "" : r.subtitle);
        h.itemView.setOnClickListener(v -> { if (listener != null) listener.onRowClick(r); });
    }

    @Override public int getItemCount() { return rows.size(); }

    static class VH extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView subtitle;
        VH(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.row_title);
            subtitle = itemView.findViewById(R.id.row_subtitle);
        }
    }
}
