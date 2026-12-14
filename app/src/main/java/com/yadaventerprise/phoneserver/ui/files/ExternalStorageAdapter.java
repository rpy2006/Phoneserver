package com.yadaventerprise.phoneserver.ui.files;

import android.content.Context;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.model.ExternalEntry;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Rows for the SAF tree browser. Folders open on tap; either type can be imported. */
public class ExternalStorageAdapter extends RecyclerView.Adapter<ExternalStorageAdapter.ViewHolder> {

    public interface Listener {
        void onOpen(ExternalEntry entry);
        void onImport(ExternalEntry entry);
    }

    private final Context context;
    private final List<ExternalEntry> entries;
    private final Listener listener;

    public ExternalStorageAdapter(Context context, List<ExternalEntry> entries, Listener listener) {
        this.context = context;
        this.entries = entries;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_external_entry, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        final ExternalEntry entry = entries.get(position);
        holder.name.setText(entry.name);
        holder.icon.setImageResource(entry.isDir ? R.drawable.ic_folder : R.drawable.ic_description);
        holder.action.setText(entry.isDir ? "Import folder" : "Import");
        StringBuilder meta = new StringBuilder(entry.isDir ? "Folder" : Formatter.formatFileSize(context, Math.max(0, entry.size)));
        if (entry.modified > 0) {
            meta.append(" · ").append(new SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
                    .format(new Date(entry.modified)));
        }
        holder.meta.setText(meta.toString());
        holder.itemView.setOnClickListener(v -> listener.onOpen(entry));
        holder.action.setOnClickListener(v -> listener.onImport(entry));
    }

    @Override
    public int getItemCount() {
        return entries.size();
    }

    static final class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView icon;
        final TextView name;
        final TextView meta;
        final TextView action;

        ViewHolder(View view) {
            super(view);
            icon = view.findViewById(R.id.entry_icon);
            name = view.findViewById(R.id.entry_name);
            meta = view.findViewById(R.id.entry_meta);
            action = view.findViewById(R.id.entry_action);
        }
    }
}
