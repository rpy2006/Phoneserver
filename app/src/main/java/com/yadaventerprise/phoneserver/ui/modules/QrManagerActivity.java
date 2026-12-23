package com.yadaventerprise.phoneserver.ui.modules;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.modules.qr.QrConfig;
import com.yadaventerprise.phoneserver.data.modules.qr.QrEntry;
import com.yadaventerprise.phoneserver.data.modules.qr.QrPolicy;
import com.yadaventerprise.phoneserver.data.modules.qr.QrService;
import com.yadaventerprise.phoneserver.data.modules.qr.QrStore;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Local QR generator/catalog. Payloads are stored encrypted at rest by QrStore. */
public class QrManagerActivity extends AppCompatActivity {

    private EditText nameInput;
    private EditText contentInput;
    private TextView listText;
    private ImageView preview;
    private QrEntry selected;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_qr_manager);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        nameInput = findViewById(R.id.qr_name);
        contentInput = findViewById(R.id.qr_content);
        listText = findViewById(R.id.qr_list);
        preview = findViewById(R.id.qr_preview);

        findViewById(R.id.qr_render).setOnClickListener(v -> renderPreview());
        findViewById(R.id.qr_save).setOnClickListener(v -> save());
        findViewById(R.id.qr_delete).setOnClickListener(v -> deleteSelected());
        findViewById(R.id.qr_new).setOnClickListener(v -> { selected = null; nameInput.setText(""); contentInput.setText(""); preview.setImageDrawable(null); renderList(); });
        renderList();
    }

    private void renderPreview() {
        String content = QrPolicy.normalizeContent(contentInput.getText() == null ? "" : contentInput.getText().toString());
        if (content.isEmpty()) { Toast.makeText(this, "Content required", Toast.LENGTH_SHORT).show(); return; }
        try {
            QrConfig config = QrStore.get(getApplicationContext()).getConfig();
            int size = QrPolicy.clampSize(config.defaultSize);
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, Integer.valueOf(QrPolicy.DEFAULT_MARGIN));
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            BitMatrix matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints);
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            for (int x = 0; x < size; x++) for (int y = 0; y < size; y++) bitmap.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
            preview.setImageBitmap(bitmap);
        } catch (Exception e) {
            Toast.makeText(this, "Could not render QR", Toast.LENGTH_SHORT).show();
        }
    }

    private void save() {
        String name = nameInput.getText() == null ? "" : nameInput.getText().toString();
        String content = contentInput.getText() == null ? "" : contentInput.getText().toString();
        new Thread(() -> {
            try {
                QrEntry entry;
                if (selected == null) {
                    entry = QrService.create(getApplicationContext(), name, content, 0, QrPolicy.DEFAULT_MARGIN);
                } else {
                    entry = QrService.update(getApplicationContext(), selected, name, content, null, null);
                }
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    selected = entry;
                    Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
                    renderPreview();
                    renderList();
                });
            } catch (Exception e) {
                runOnUiThread(() -> { if (!isFinishing()) Toast.makeText(this, "Save failed", Toast.LENGTH_SHORT).show(); });
            }
        }).start();
    }

    private void deleteSelected() {
        if (selected == null) { Toast.makeText(this, "Select an item first", Toast.LENGTH_SHORT).show(); return; }
        QrEntry target = selected;
        new Thread(() -> {
            try {
                QrStore.get(getApplicationContext()).delete(target.id);
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    selected = null; nameInput.setText(""); contentInput.setText(""); preview.setImageDrawable(null);
                    renderList();
                });
            } catch (Exception ignored) {
                runOnUiThread(() -> { if (!isFinishing()) Toast.makeText(this, "Delete failed", Toast.LENGTH_SHORT).show(); });
            }
        }).start();
    }

    private void renderList() {
        new Thread(() -> {
            List<QrEntry> items = QrStore.get(getApplicationContext()).entries();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < items.size(); i++) {
                QrEntry e = items.get(i);
                String label = e.name == null || e.name.isEmpty() ? "(unnamed)" : e.name;
                sb.append(i + 1).append(". ").append(label).append("  [").append(e.id, 0, Math.min(8, e.id.length())).append("]\n");
            }
            if (sb.length() == 0) sb.append("No saved QR codes yet.\nTap an entry number is not needed: use the latest save/select flow.");
            String text = sb.toString();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                listText.setText(text);
                listText.setOnClickListener(v -> {
                    // Simple selection: pick the most recent item when tapped if none selected.
                    if (!items.isEmpty()) {
                        QrEntry e = selected == null ? items.get(0) : items.get(0);
                        // cycle selection to next item for simple UX
                        int idx = 0;
                        if (selected != null) {
                            for (int i = 0; i < items.size(); i++) if (items.get(i).id.equals(selected.id)) { idx = (i + 1) % items.size(); break; }
                        }
                        QrEntry pick = items.get(idx);
                        selected = pick;
                        nameInput.setText(pick.name);
                        contentInput.setText(pick.plainContent());
                        renderPreview();
                        Toast.makeText(this, "Selected: " + (pick.name.isEmpty() ? pick.id : pick.name), Toast.LENGTH_SHORT).show();
                    }
                });
            });
        }).start();
    }
}
