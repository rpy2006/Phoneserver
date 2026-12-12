package com.yadaventerprise.phoneserver.ui.files;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.transfer.TransferRecord;
import java.util.List;

public class TransferListAdapter extends RecyclerView.Adapter<TransferListAdapter.VH> {
    interface Listener { void onPauseResume(TransferRecord r); void onCancel(TransferRecord r); void onRetry(TransferRecord r); }
    private final List<TransferRecord> items; private final Listener listener;
    public TransferListAdapter(List<TransferRecord> items, Listener listener){ this.items=items; this.listener=listener; }
    @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_transfer, parent, false));
    }
    @Override public void onBindViewHolder(@NonNull VH h, int position) {
        final TransferRecord r = items.get(position);
        h.name.setText((r.type == null ? "" : r.type.toUpperCase() + " • ") + r.name);
        String progress = ServerStats.formatBytes(Math.max(0, r.transferredBytes));
        if (r.totalBytes > 0) progress += " / " + ServerStats.formatBytes(r.totalBytes);
        String status = r.status + (r.resumable ? " • resumable" : "");
        if (r.error != null && !r.error.isEmpty() && !TransferRecord.STATUS_COMPLETED.equals(r.status)) status += " • " + r.error;
        h.meta.setText(progress + " • " + status);
        h.action1.setText((TransferRecord.STATUS_RUNNING.equals(r.status) || TransferRecord.STATUS_QUEUED.equals(r.status)) ? "Pause" : "Resume");
        h.action1.setOnClickListener(v -> listener.onPauseResume(r));
        h.action2.setText(TransferRecord.STATUS_FAILED.equals(r.status) ? "Retry" : "Cancel");
        h.action2.setOnClickListener(v -> {
            if (TransferRecord.STATUS_FAILED.equals(r.status)) listener.onRetry(r); else listener.onCancel(r);
        });
    }
    @Override public int getItemCount(){ return items.size(); }
    static class VH extends RecyclerView.ViewHolder {
        TextView name, meta, action1, action2;
        VH(@NonNull View itemView){ super(itemView); name=itemView.findViewById(R.id.transfer_name); meta=itemView.findViewById(R.id.transfer_meta); action1=itemView.findViewById(R.id.transfer_action1); action2=itemView.findViewById(R.id.transfer_action2); }
    }
}
