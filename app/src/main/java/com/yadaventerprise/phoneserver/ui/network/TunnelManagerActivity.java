package com.yadaventerprise.phoneserver.ui.network;

import android.content.Intent;
import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;

/** Entry point for external VPN client detection and WireGuard config hand-off. */
public class TunnelManagerActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_tunnel_manager);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.row_ngrok).setOnClickListener(v -> open(NgrokActivity.class));
        findViewById(R.id.row_tailscale).setOnClickListener(v -> open(TailscaleActivity.class));
        findViewById(R.id.row_wireguard).setOnClickListener(v -> open(WireGuardActivity.class));
    }

    private void open(Class<?> activity) {
        startActivity(new Intent(this, activity));
    }
}
