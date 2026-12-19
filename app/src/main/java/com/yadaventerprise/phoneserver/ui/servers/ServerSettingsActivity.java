package com.yadaventerprise.phoneserver.ui.servers;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;

public class ServerSettingsActivity extends AppCompatActivity {

    private EditText passwordInput;
    private Switch queryPasswordSwitch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_server_settings);

        passwordInput = findViewById(R.id.password_input);
        passwordInput.setText(ContentStore.getPassword(this));
        queryPasswordSwitch = findViewById(R.id.switch_query_password);
        queryPasswordSwitch.setChecked(ContentStore.getAllowQueryPassword(this));

        findViewById(R.id.save_button).setOnClickListener(v -> {
            String password = passwordInput.getText().toString();
            ContentStore.setPassword(this, password);
            ContentStore.setAllowQueryPassword(this, queryPasswordSwitch.isChecked());
            Toast.makeText(this, password.isEmpty() ? "Password removed" : "Password saved", Toast.LENGTH_SHORT).show();
            finish();
        });
    }
}
