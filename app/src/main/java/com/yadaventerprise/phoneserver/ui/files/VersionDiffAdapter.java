package com.yadaventerprise.phoneserver.ui.files;

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.util.LineDiff;
import java.util.List;
import java.util.Locale;

/** Renders {@link LineDiff} output as compact coloured rows. */
public class VersionDiffAdapter extends RecyclerView.Adapter<VersionDiffAdapter.VH> {

    private final List<LineDiff.Line> lines;

    public VersionDiffAdapter(List<LineDiff.Line> lines) {
        this.lines = lines;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_diff_line, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        LineDiff.Line line = lines.get(position);
        String prefix;
        int textColor;
        int background;
        if (line.type == LineDiff.TYPE_INSERT) {
            prefix = "+";
            textColor = ContextCompat.getColor(holder.itemView.getContext(), R.color.home_accent);
            background = 0x142F6A45;
        } else if (line.type == LineDiff.TYPE_DELETE) {
            prefix = "-";
            textColor = ContextCompat.getColor(holder.itemView.getContext(), R.color.offline_red);
            background = 0x14FF5252;
        } else {
            prefix = " ";
            textColor = ContextCompat.getColor(holder.itemView.getContext(), R.color.home_text_primary);
            background = Color.TRANSPARENT;
        }
        String oldNo = line.oldLine > 0 ? String.format(Locale.US, "%4d", line.oldLine) : "    ";
        String newNo = line.newLine > 0 ? String.format(Locale.US, "%4d", line.newLine) : "    ";
        holder.text.setText(oldNo + " " + newNo + " " + prefix + " " + line.text);
        holder.text.setTextColor(textColor);
        holder.itemView.setBackgroundColor(background);
    }

    @Override
    public int getItemCount() {
        return lines.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView text;

        VH(@NonNull View itemView) {
            super(itemView);
            text = itemView.findViewById(R.id.diff_line);
        }
    }
}
