package com.yadaventerprise.phoneserver.ui.security;

import androidx.appcompat.app.AppCompatActivity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.security.IpBlockStore;

import java.util.List;

public class BlockedIpsActivity extends AppCompatActivity implements BlockedIpAdapter.Listener {
    private BlockedIpAdapter adapter;
    private TextView empty;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_blocked_ips);

        adapter = new BlockedIpAdapter(this);
        RecyclerView recycler = findViewById(R.id.blocks_recycler);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        recycler.setAdapter(adapter);
        empty = findViewById(R.id.blocks_empty);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.add_button).setOnClickListener(v -> showAddDialog());
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        new Thread(() -> {
            List<IpBlockStore.Block> blocks = IpBlockStore.get(getApplicationContext()).list();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                adapter.submit(blocks);
                empty.setVisibility(blocks.isEmpty() ? View.VISIBLE : View.GONE);
            });
        }).start();
    }

    private void showAddDialog() {
        EditText input = new EditText(this);
        input.setHint("IP or IPv4 CIDR (e.g. 192.168.1.10 or 10.0.0.0/24)");
        input.setSingleLine(true);
        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        input.setPadding(padding, padding / 2, padding, padding / 2);

        new AlertDialog.Builder(this)
                .setTitle("Add IP rule")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Next", (dialog, which) -> {
                    String value = input.getText().toString().trim();
                    if (value.isEmpty()) return;
                    if (!IpBlockStore.isValidRule(value)) {
                        Toast.makeText(this, "Enter a valid IP or IPv4 CIDR", Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (IpBlockStore.matchesLoopback(value)) {
                        Toast.makeText(this, "Loopback addresses cannot be blocked", Toast.LENGTH_LONG).show();
                        return;
                    }
                    showActionDialog(value);
                })
                .show();
    }

    private void showActionDialog(String value) {
        new AlertDialog.Builder(this)
                .setTitle("Rule for " + value)
                .setItems(new CharSequence[]{
                        "Block permanently",
                        "Block for 15 minutes",
                        "Block for 24 hours",
                        "Allow permanently (trusted)"
                }, (dialog, which) -> {
                    String action = which == 3 ? IpBlockStore.ACTION_ALLOW : IpBlockStore.ACTION_BLOCK;
                    long duration = 0;
                    if (which == 1) duration = 15L * 60L * 1000L;
                    if (which == 2) duration = 24L * 60L * 60L * 1000L;
                    String reason = action.equals(IpBlockStore.ACTION_ALLOW) ? "Allowed manually" : "Blocked manually";
                    IpBlockStore.Block saved = IpBlockStore.get(getApplicationContext())
                            .addRule(value, action, reason, duration, "admin");
                    if (saved == null) {
                        Toast.makeText(this, "Could not save rule", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Toast.makeText(this, (saved.isAllow() ? "Allowed " : "Blocked ") + saved.value,
                            Toast.LENGTH_SHORT).show();
                    load();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    public void onUnblock(IpBlockStore.Block block) {
        IpBlockStore.get(this).remove(block.key());
        Toast.makeText(this, "Removed " + block.value, Toast.LENGTH_SHORT).show();
        load();
    }
}
