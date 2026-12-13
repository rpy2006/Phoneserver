package com.yadaventerprise.phoneserver.ui.files;

import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;
import android.text.method.LinkMovementMethod;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.util.CsvTableFormatter;
import com.yadaventerprise.phoneserver.util.DocumentTextExtractor;
import com.yadaventerprise.phoneserver.util.FileTypeUtils;
import com.yadaventerprise.phoneserver.util.MarkdownRenderer;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Read-only rich preview for documents that have no dedicated viewer:
 * Markdown, CSV/TSV, DOCX, XLSX, PPTX, OpenDocument and EPUB. Text is extracted
 * locally with {@link DocumentTextExtractor}; nothing is uploaded or rendered
 * through a WebView.
 */
public class DocumentViewerActivity extends AppCompatActivity {

    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_NAME = "name";

    private static final long MAX_MARKDOWN_BYTES = 2L * 1024 * 1024;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView textView;
    private TextView metaView;
    private View loadingPanel;
    private TextView loadingText;
    private File file;
    private String displayName;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_document_viewer);

        String path = getIntent().getStringExtra(EXTRA_PATH);
        displayName = getIntent().getStringExtra(EXTRA_NAME);
        if (displayName == null && path != null) displayName = new File(path).getName();
        if (displayName == null) displayName = "Document";
        file = path == null ? null : new File(path);

        textView = findViewById(R.id.document_text);
        metaView = findViewById(R.id.document_meta);
        loadingPanel = findViewById(R.id.loading_panel);
        loadingText = findViewById(R.id.loading_text);
        TextView title = findViewById(R.id.document_title);
        title.setText(displayName);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.open_with_button).setOnClickListener(v -> openWithSystemApp());

        if (file == null || !file.isFile()) {
            textView.setText("File not found.");
            findViewById(R.id.open_with_button).setVisibility(View.GONE);
            return;
        }

        metaView.setText(fileTypeLabel(displayName) + " • " + formatBytes(file.length()));
        load();
    }

    private void load() {
        loadingPanel.setVisibility(View.VISIBLE);
        loadingText.setText("Preparing preview…");
        textView.setText("");
        final File source = file;
        final String name = displayName;
        new Thread(() -> {
            String error = null;
            String text = null;
            String html = null;
            boolean monospace = false;
            try {
                FileTypeUtils.Kind kind = FileTypeUtils.classify(name);
                if (kind == FileTypeUtils.Kind.MARKDOWN) {
                    if (source.length() > MAX_MARKDOWN_BYTES) {
                        throw new IOException("File is too large to preview");
                    }
                    byte[] bytes = readCapped(source, MAX_MARKDOWN_BYTES);
                    html = MarkdownRenderer.toHtml(new String(bytes, StandardCharsets.UTF_8));
                } else if (kind == FileTypeUtils.Kind.CSV) {
                    boolean tsv = "tsv".equals(FileTypeUtils.extension(name));
                    text = CsvTableFormatter.format(source, tsv);
                    monospace = true;
                } else {
                    text = DocumentTextExtractor.extract(source, name);
                    DocumentTextExtractor.Format format = DocumentTextExtractor.formatOf(name);
                    monospace = format == DocumentTextExtractor.Format.XLSX
                            || format == DocumentTextExtractor.Format.ODS;
                }
            } catch (Exception e) {
                error = e.getMessage() == null ? "Could not preview this document" : e.getMessage();
            }
            final String message = error;
            final String body = text;
            final String rendered = html;
            final boolean mono = monospace;
            handler.post(() -> {
                loadingPanel.setVisibility(View.GONE);
                if (message != null) {
                    textView.setTypeface(Typeface.DEFAULT);
                    textView.setText(message + "\n\nUse “Open with” to view this file in another app.");
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                    return;
                }
                if (rendered != null) {
                    textView.setTypeface(Typeface.DEFAULT);
                    textView.setText(Html.fromHtml(rendered, Html.FROM_HTML_MODE_LEGACY));
                    textView.setMovementMethod(LinkMovementMethod.getInstance());
                    textView.setLinksClickable(true);
                } else {
                    textView.setTypeface(mono ? Typeface.MONOSPACE : Typeface.DEFAULT);
                    String value = body == null ? "" : body;
                    if (value.trim().isEmpty()) {
                        value = "No readable text was found in this document.\n\nUse “Open with” to view the original file.";
                    }
                    textView.setText(value);
                }
            });
        }, "document-preview").start();
    }

    private void openWithSystemApp() {
        if (file == null || !file.isFile()) return;
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, FileTypeUtils.guessMime(displayName));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "Open with"));
        } catch (Exception e) {
            Toast.makeText(this, "Could not open with another app: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static byte[] readCapped(File file, long maxBytes) throws IOException {
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            long total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) throw new IOException("File is too large to preview");
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) { }
            }
        }
    }

    private static String fileTypeLabel(String name) {
        FileTypeUtils.Kind kind = FileTypeUtils.classify(name);
        switch (kind) {
            case MARKDOWN: return "Markdown preview";
            case CSV: return "Table preview";
            case DOCUMENT: {
                String ext = FileTypeUtils.extension(name).toUpperCase(java.util.Locale.US);
                return ext.isEmpty() ? "Document preview" : ext + " preview";
            }
            default: return "Preview";
        }
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double value = bytes;
        String[] units = {"KB", "MB", "GB"};
        int unit = -1;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(java.util.Locale.US, "%.1f %s", value, units[Math.max(0, unit)]);
    }
}
