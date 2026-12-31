package com.yadaventerprise.phoneserver.ui.docs;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import com.yadaventerprise.phoneserver.mail.MailValidation;
import com.yadaventerprise.phoneserver.network.http.DataApi;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.util.MarkdownRenderer;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** Offline in-app developer documentation backed by the bundled PhoneServer docs. */
public class DeveloperDocsActivity extends AppCompatActivity {

    private static final String DOCS_BASE = "file:///android_asset/docs/";
    private static final String DOCS_INDEX = DOCS_BASE + "index.html";

    private WebView webView;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webView = new WebView(this);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.getSettings().setAllowFileAccess(true);
        webView.getSettings().setAllowContentAccess(false);
        webView.getSettings().setAllowUniversalAccessFromFileURLs(false);
        webView.addJavascriptInterface(new DocsBridge(), "PhoneServerDocs");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleLink(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleLink(Uri.parse(url));
            }
        });
        setContentView(webView);
        webView.loadUrl(DOCS_INDEX);
    }

    private boolean handleLink(Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme();
        if (scheme == null) return false;
        String lower = scheme.toLowerCase(java.util.Locale.US);
        if ("http".equals(lower) || "https".equals(lower) || "mailto".equals(lower)) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "No app available to open this link", Toast.LENGTH_LONG).show();
            }
            return true;
        }
        String value = uri.toString();
        if ("file".equals(lower) && value.startsWith(DOCS_BASE)) {
            String name = value.substring(DOCS_BASE.length());
            if (name.toLowerCase(java.util.Locale.US).endsWith(".md")
                    && !name.contains("/") && !name.contains("..")) {
                return openMarkdownDoc(name);
            }
        }
        return false;
    }

    private boolean openMarkdownDoc(String name) {
        try {
            if (!Arrays.asList(getAssets().list("docs")).contains(name)) {
                Toast.makeText(this, "Documentation page not found", Toast.LENGTH_LONG).show();
                return true;
            }
            String markdown;
            try (InputStream in = getAssets().open("docs/" + name);
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int read;
                while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
                markdown = new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            }
            String html = "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                    + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                    + "<title>" + name + " - PhoneServer Docs</title>"
                    + "<link rel=\"stylesheet\" href=\"styles.css\"></head><body><main class=\"content\">"
                    + "<p><a href=\"index.html\">Back to documentation index</a></p>"
                    + MarkdownRenderer.toHtml(markdown)
                    + "</main></body></html>";
            webView.loadDataWithBaseURL(DOCS_BASE, html, "text/html", "UTF-8", DOCS_BASE + name);
            return true;
        } catch (IOException e) {
            Toast.makeText(this, "Could not open documentation page", Toast.LENGTH_LONG).show();
            return true;
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.removeJavascriptInterface("PhoneServerDocs");
            webView.destroy();
        }
        executor.shutdownNow();
        super.onDestroy();
    }

    private final class DocsBridge {

        @JavascriptInterface
        public String baseUrl() {
            String ip = NetworkUtils.getLocalIpAddress();
            if (ip == null) ip = "DEVICE-IP";
            return "http://" + ip + ":" + ServerService.PORT + DataApi.BASE;
        }

        @JavascriptInterface
        public String permissions() {
            return TokenPolicy.allPermissions().toString();
        }

        @JavascriptInterface
        public void tryApi(String requestJson) {
            executor.execute(() -> {
                JSONObject result;
                try {
                    JSONObject request = new JSONObject(requestJson);
                    result = DocsHttp.request(
                            request.optString("method", "GET"),
                            request.optString("url", ""),
                            request.optJSONObject("headers"),
                            request.optString("body", ""));
                } catch (Exception e) {
                    result = new JSONObject();
                    try {
                        result.put("status", 0);
                        result.put("statusText", "Client error");
                        result.put("body", MailValidation.cleanError(e.getMessage()));
                    } catch (Exception ignored) {
                    }
                }
                final String script = "PhoneServerDocsCallback.onTryResult("
                        + JSONObject.quote(result.toString()) + ")";
                runOnUiThread(() -> webView.evaluateJavascript(script, null));
            });
        }
    }
}
