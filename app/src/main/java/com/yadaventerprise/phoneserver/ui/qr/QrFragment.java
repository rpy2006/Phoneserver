package com.yadaventerprise.phoneserver.ui.qr;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.journeyapps.barcodescanner.ScanContract;
import com.journeyapps.barcodescanner.ScanIntentResult;
import com.journeyapps.barcodescanner.ScanOptions;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.permissions.PermissionInventory;
import com.yadaventerprise.phoneserver.data.servers.ServerProfileStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.model.ServerProfile;
import com.yadaventerprise.phoneserver.network.pairing.PairingPayload;
import com.yadaventerprise.phoneserver.network.pairing.PairingStore;
import com.yadaventerprise.phoneserver.network.remote.RemoteApiClient;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfig;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import com.yadaventerprise.phoneserver.network.tls.TlsCertificateStore;
import com.yadaventerprise.phoneserver.network.tls.TlsIdentity;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.ui.files.RemoteBrowseActivity;
import com.yadaventerprise.phoneserver.ui.main.MainActivity;
import com.yadaventerprise.phoneserver.ui.main.MainPagerAdapter;
import com.yadaventerprise.phoneserver.ui.permissions.PermissionUi;
import com.yadaventerprise.phoneserver.ui.servers.AddServerActivity;
import com.yadaventerprise.phoneserver.ui.servers.ServersListActivity;
import com.yadaventerprise.phoneserver.ui.sharing.ShareAccessHistoryActivity;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.io.File;
import java.io.FileOutputStream;
import java.net.URI;
import java.util.List;

public class QrFragment extends Fragment {

    private static final int ACTION_GENERATE_QR = 1;
    private static final int ACTION_COPY_URL = 2;
    private static final int ACTION_SHARE_URL = 3;
    private static final int ACTION_SAVE_QR = 4;
    private static final int ACTION_VIEW_HISTORY = 5;
    private static final int ACTION_REGENERATE_QR = 6;

    private View rootView;
    private PopupMenu quickActionsMenu;
    private ImageView qrImage;
    private TextView qrCaption, qrAddressSmall, qrStatusText, qrAddressValue, qrSecurityValue;
    private View qrStatusDot;
    private View myQrContent, scanQrContent;
    private TextView tabMyQrLabel, tabScanQrLabel;
    private View tabMyQrUnderline, tabScanQrUnderline;
    private android.widget.LinearLayout recentScansContainer;
    private TextView recentScansEmpty;

    private String currentServerUrl = null;
    private Bitmap currentQrBitmap = null;
    private String currentPairingCode = "";
    private long currentPairingExpires = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            refreshMyQr();
            handler.postDelayed(this, 3000);
        }
    };

    private final ActivityResultLauncher<ScanOptions> scanLauncher =
            registerForActivityResult(new ScanContract(), this::handleScanResult);

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        rootView = inflater.inflate(R.layout.fragment_qr, container, false);
        return rootView;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        qrImage = view.findViewById(R.id.qr_image);
        qrCaption = view.findViewById(R.id.qr_caption);
        qrAddressSmall = view.findViewById(R.id.qr_address_small);
        qrStatusText = view.findViewById(R.id.qr_status_text);
        qrStatusDot = view.findViewById(R.id.qr_status_dot);
        qrAddressValue = view.findViewById(R.id.qr_address_value);
        qrSecurityValue = view.findViewById(R.id.qr_security_value);
        myQrContent = view.findViewById(R.id.my_qr_content);
        scanQrContent = view.findViewById(R.id.scan_qr_content);
        tabMyQrLabel = view.findViewById(R.id.tab_my_qr_label);
        tabScanQrLabel = view.findViewById(R.id.tab_scan_qr_label);
        tabMyQrUnderline = view.findViewById(R.id.tab_my_qr_underline);
        tabScanQrUnderline = view.findViewById(R.id.tab_scan_qr_underline);
        recentScansContainer = view.findViewById(R.id.recent_scans_container);
        recentScansEmpty = view.findViewById(R.id.recent_scans_empty_text);

        view.findViewById(R.id.menu_button).setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).toggleDrawer();
        });
        view.findViewById(R.id.tab_my_qr).setOnClickListener(v -> selectTab(true));
        view.findViewById(R.id.tab_scan_qr).setOnClickListener(v -> selectTab(false));

        view.findViewById(R.id.edit_server_button).setOnClickListener(v -> goToSettingsTab());
        view.findViewById(R.id.share_button).setOnClickListener(v -> shareQr());
        view.findViewById(R.id.save_qr_button).setOnClickListener(v -> saveQr());
        view.findViewById(R.id.start_scan_button).setOnClickListener(v -> launchScanner());

        view.findViewById(R.id.history_button).setOnClickListener(v -> scrollToRecentScans());
        view.findViewById(R.id.overflow_button).setOnClickListener(this::showQuickActions);
        view.findViewById(R.id.see_all_scans_button).setOnClickListener(v -> {
            if (getContext() != null) {
                startActivity(new Intent(getContext(), ServersListActivity.class));
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshRunnable.run();
        refreshRecentScans();
    }

    @Override
    public void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshRunnable);
    }

    @Override
    public void onDestroyView() {
        handler.removeCallbacksAndMessages(null);
        dismissQuickActions();
        rootView = null;
        super.onDestroyView();
    }

    private void goToSettingsTab() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).goToPage(MainPagerAdapter.PAGE_SETTINGS);
        }
    }

    private void scrollToRecentScans() {
        View card = rootView.findViewById(R.id.recent_scans_card);
        ScrollView scrollView = findScrollViewParent(card);
        if (scrollView != null) {
            scrollView.post(() -> scrollView.smoothScrollTo(0, card.getTop()));
        }
    }

    private ScrollView findScrollViewParent(View v) {
        android.view.ViewParent parent = v.getParent();
        while (parent != null) {
            if (parent instanceof ScrollView) return (ScrollView) parent;
            parent = parent.getParent();
        }
        return null;
    }

    // ---- Quick actions ----

    /**
     * Shows only the actions valid for the current server state. QR, URL and
     * clipboard operations use the real running server address; no placeholder
     * URL, password, token or pairing code is ever placed on the clipboard or
     * in a plain-text share.
     */
    private void showQuickActions(View anchor) {
        Context context = getContext();
        if (context == null) return;
        dismissQuickActions();
        PopupMenu menu = new PopupMenu(context, anchor, Gravity.END);
        quickActionsMenu = menu;
        menu.setOnDismissListener(popup -> quickActionsMenu = null);

        boolean online = ServerService.isServerRunning() && currentServerUrl != null;
        boolean hasQr = online && currentQrBitmap != null;
        Menu items = menu.getMenu();
        if (!online) {
            Toast.makeText(context, "Server offline - start the server to generate or share a QR code",
                    Toast.LENGTH_LONG).show();
        }
        if (online && !hasQr) {
            items.add(Menu.NONE, ACTION_GENERATE_QR, Menu.NONE, "Generate QR code");
        }
        if (online) {
            items.add(Menu.NONE, ACTION_COPY_URL, Menu.NONE, "Copy access URL");
            items.add(Menu.NONE, ACTION_SHARE_URL, Menu.NONE, "Share access URL");
            if (hasQr) items.add(Menu.NONE, ACTION_SAVE_QR, Menu.NONE, "Save QR code");
            items.add(Menu.NONE, ACTION_REGENERATE_QR, Menu.NONE, "Regenerate QR code");
        }
        items.add(Menu.NONE, ACTION_VIEW_HISTORY, Menu.NONE, "View QR access history");
        menu.setOnMenuItemClickListener(this::handleQuickAction);
        menu.show();
    }

    private boolean handleQuickAction(MenuItem item) {
        Context context = getContext();
        if (context == null) return false;
        switch (item.getItemId()) {
            case ACTION_GENERATE_QR:
                refreshMyQr();
                Toast.makeText(context, currentQrBitmap != null
                        ? "QR code generated" : "Could not generate a QR code",
                        currentQrBitmap != null ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
                return true;
            case ACTION_COPY_URL:
                copyAccessUrl();
                return true;
            case ACTION_SHARE_URL:
                shareAccessUrl();
                return true;
            case ACTION_SAVE_QR:
                saveQr();
                return true;
            case ACTION_REGENERATE_QR:
                regenerateQr();
                return true;
            case ACTION_VIEW_HISTORY:
                startActivity(new Intent(context, ShareAccessHistoryActivity.class));
                return true;
            default:
                return false;
        }
    }

    private void dismissQuickActions() {
        if (quickActionsMenu != null) {
            quickActionsMenu.dismiss();
            quickActionsMenu = null;
        }
    }

    private void copyAccessUrl() {
        Context context = getContext();
        if (context == null) return;
        if (!ServerService.isServerRunning() || currentServerUrl == null) {
            Toast.makeText(context, "Start the server first", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) throw new IllegalStateException("Clipboard unavailable");
            clipboard.setPrimaryClip(ClipData.newPlainText("PhoneServer access URL", currentServerUrl));
            Toast.makeText(context, "Access URL copied", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(context, "Could not copy access URL", Toast.LENGTH_LONG).show();
        }
    }

    private void shareAccessUrl() {
        Context context = getContext();
        if (context == null) return;
        if (!ServerService.isServerRunning() || currentServerUrl == null) {
            Toast.makeText(context, "Start the server first", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TEXT, "Connect to my PhoneServer: " + currentServerUrl);
            startActivity(Intent.createChooser(intent, "Share access URL"));
        } catch (Exception e) {
            Toast.makeText(context, "Could not share access URL", Toast.LENGTH_LONG).show();
        }
    }

    private void regenerateQr() {
        Context context = getContext();
        if (context == null) return;
        if (!ServerService.isServerRunning() || currentServerUrl == null) {
            Toast.makeText(context, "Start the server first", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean httpsPinned = HttpsConfigStore.get(context).get().enabled;
        if (httpsPinned) {
            currentPairingCode = "";
            currentPairingExpires = 0;
        }
        currentQrBitmap = null;
        refreshMyQr();
        Toast.makeText(context, currentQrBitmap != null
                        ? (httpsPinned ? "QR code regenerated with a new one-time pairing code" : "QR code regenerated")
                        : "Could not regenerate QR code",
                currentQrBitmap != null ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
    }

    private void selectTab(boolean myQr) {
        myQrContent.setVisibility(myQr ? View.VISIBLE : View.GONE);
        scanQrContent.setVisibility(myQr ? View.GONE : View.VISIBLE);

        Context context = getContext();
        if (context == null) return;
        int accent = context.getColor(R.color.home_accent);
        int secondary = context.getColor(R.color.home_text_secondary);

        tabMyQrLabel.setTextColor(myQr ? accent : secondary);
        tabScanQrLabel.setTextColor(myQr ? secondary : accent);
        tabMyQrUnderline.setBackgroundColor(myQr ? accent : Color.TRANSPARENT);
        tabScanQrUnderline.setBackgroundColor(myQr ? Color.TRANSPARENT : accent);
    }

    // ---- My QR ----

    private void refreshMyQr() {
        if (getContext() == null) return;

        boolean running = ServerService.isServerRunning();
        HttpsConfig https = HttpsConfigStore.get(getContext()).get();
        String password = ContentStore.getPassword(getContext());
        qrSecurityValue.setText(https.enabled ? "HTTPS · pinned" : (password.isEmpty() ? "None" : "Password"));

        if (!running) {
            currentServerUrl = null;
            qrAddressSmall.setText("Not running");
            qrStatusDot.setBackgroundTintList(getContext().getColorStateList(R.color.offline_red));
            qrStatusText.setText("Offline");
            qrStatusText.setTextColor(getContext().getColor(R.color.home_text_secondary));
            qrCaption.setText("Start the server to generate a QR code");
            qrAddressValue.setText("--");
            qrImage.setImageBitmap(null);
            currentQrBitmap = null;
            return;
        }

        String ip = NetworkUtils.getLocalIpAddress();
        if (ip == null) {
            currentServerUrl = null;
            currentQrBitmap = null;
            qrImage.setImageBitmap(null);
            qrAddressSmall.setText("No network address");
            qrStatusDot.setBackgroundTintList(getContext().getColorStateList(R.color.offline_red));
            qrStatusText.setText("No address");
            qrStatusText.setTextColor(getContext().getColor(R.color.home_text_secondary));
            qrAddressValue.setText("--");
            qrCaption.setText("Connect to Wi-Fi to get an address");
            return;
        }

        if (https.enabled) {
            currentServerUrl = https.qrBaseUrl(ip);
            qrAddressSmall.setText(currentServerUrl.replace("https://", ""));
            qrAddressValue.setText(currentServerUrl);
            qrCaption.setText("Scan to pair securely. The certificate is pinned to this device.");
            if (currentPairingCode.isEmpty() || currentPairingExpires <= System.currentTimeMillis()) {
                currentPairingCode = PairingStore.get(getContext()).create("QR pairing", PairingStore.DEFAULT_TTL_MS);
                currentPairingExpires = System.currentTimeMillis() + PairingStore.DEFAULT_TTL_MS;
            }
        } else {
            currentServerUrl = "http://" + ip + ":" + ServerService.PORT;
            qrAddressSmall.setText(ip + ":" + ServerService.PORT);
            qrAddressValue.setText(ip + ":" + ServerService.PORT);
            qrCaption.setText("Scan this QR code to connect to this server on the same network.");
            currentPairingCode = "";
        }
        qrStatusDot.setBackgroundTintList(getContext().getColorStateList(R.color.online_green));
        qrStatusText.setText("Running");
        qrStatusText.setTextColor(getContext().getColor(R.color.home_accent));

        TlsIdentity identity = https.enabled ? TlsCertificateStore.get(getContext()).load() : null;
        String qrContent = PairingPayload.build(currentServerUrl,
                identity == null ? "" : identity.fingerprint,
                currentPairingCode, "PhoneServer");
        currentQrBitmap = generateQrBitmap(qrContent, 600);
        qrImage.setImageBitmap(currentQrBitmap);
    }

    private Bitmap generateQrBitmap(String content, int size) {
        try {
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix matrix = writer.encode(content, BarcodeFormat.QR_CODE, size, size);
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
            for (int x = 0; x < size; x++) {
                for (int y = 0; y < size; y++) {
                    bitmap.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
                }
            }
            return bitmap;
        } catch (Exception e) {
            return null;
        }
    }

    private void shareQr() {
        Context context = getContext();
        if (context == null) return;
        if (currentQrBitmap == null || currentServerUrl == null) {
            Toast.makeText(context, "Start the server first", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            File cacheDir = ContentStore.getViewCacheDir(context);
            File qrFile = new File(cacheDir, "phoneserver_qr.png");
            try (FileOutputStream out = new FileOutputStream(qrFile)) {
                currentQrBitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            Uri contentUri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", qrFile);

            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("image/png");
            intent.putExtra(Intent.EXTRA_STREAM, contentUri);
            intent.putExtra(Intent.EXTRA_TEXT, "Connect to my PhoneServer: " + currentServerUrl);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "Share server QR"));
        } catch (Exception e) {
            Toast.makeText(context, "Could not share QR code", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveQr() {
        Context context = getContext();
        if (context == null) return;
        if (currentQrBitmap == null) {
            Toast.makeText(context, "Start the server first", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            File dir = ContentStore.getDownloadsDir(context);
            File dest = new File(dir, "phoneserver_qr_" + System.currentTimeMillis() + ".png");
            try (FileOutputStream out = new FileOutputStream(dest)) {
                currentQrBitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            ContentStore.scanFile(context, dest);
            Toast.makeText(context, "Saved: " + dest.getName(), Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(context, "Could not save QR code", Toast.LENGTH_SHORT).show();
        }
    }

    // ---- Scan QR ----

    private void launchScanner() {
        Context context = getContext();
        if (context == null || getActivity() == null) return;
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            PermissionUi.showFeatureWarning(getActivity(), PermissionInventory.ID_CAMERA, null);
            return;
        }
        ScanOptions options = new ScanOptions();
        options.setDesiredBarcodeFormats(ScanOptions.QR_CODE);
        options.setPrompt("Point the camera at another phone's QR code");
        options.setBeepEnabled(true);
        options.setOrientationLocked(true);
        scanLauncher.launch(options);
    }

    private void handleScanResult(ScanIntentResult result) {
        if (result.getContents() == null) return; // user cancelled
        Context context = getContext();
        if (context == null) return;

        String scanned = result.getContents().trim();
        PairingPayload payload = PairingPayload.parse(scanned);
        if (payload == null || payload.baseUrl == null || payload.baseUrl.isEmpty()) {
            Toast.makeText(context, "That QR code isn't a PhoneServer address", Toast.LENGTH_LONG).show();
            return;
        }
        String ip;
        int port;
        String scheme;
        try {
            URI uri = new URI(payload.baseUrl);
            ip = uri.getHost();
            port = uri.getPort() > 0 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 8443 : 8080);
            scheme = uri.getScheme() == null ? "http" : uri.getScheme();
            if (ip == null) throw new IllegalArgumentException("no host");
        } catch (Exception e) {
            Toast.makeText(context, "That QR code isn't a PhoneServer address", Toast.LENGTH_LONG).show();
            return;
        }

        Intent intent = new Intent(context, AddServerActivity.class);
        intent.putExtra(AddServerActivity.EXTRA_PREFILL_IP, ip);
        intent.putExtra(AddServerActivity.EXTRA_PREFILL_PORT, port);
        intent.putExtra(AddServerActivity.EXTRA_PREFILL_SCHEME, scheme);
        intent.putExtra(AddServerActivity.EXTRA_PREFILL_FINGERPRINT, payload.fingerprint);
        intent.putExtra(AddServerActivity.EXTRA_PREFILL_PAIRING_CODE, payload.code);
        startActivity(intent);
        selectTab(true);
    }

    // ---- Recent Scans ----

    private void refreshRecentScans() {
        Context context = getContext();
        if (context == null || recentScansContainer == null) return;
        recentScansContainer.removeAllViews();

        List<ServerProfile> profiles = ServerProfileStore.getAll(context);
        recentScansEmpty.setVisibility(profiles.isEmpty() ? View.VISIBLE : View.GONE);

        for (ServerProfile profile : profiles) {
            addRecentScanRow(profile);
        }
    }

    private void addRecentScanRow(ServerProfile profile) {
        Context context = getContext();
        if (context == null) return;

        View row = LayoutInflater.from(context).inflate(R.layout.item_recent_scan, recentScansContainer, false);
        TextView name = row.findViewById(R.id.scan_name);
        TextView address = row.findViewById(R.id.scan_address);
        TextView statusPill = row.findViewById(R.id.scan_status_pill);
        TextView menuButton = row.findViewById(R.id.scan_menu);

        name.setText(profile.name);
        address.setText(profile.ip + ":" + profile.port);
        statusPill.setText("Checking");
        statusPill.setTextColor(context.getColor(R.color.home_text_secondary));

        row.setOnClickListener(v -> {
            Intent intent = new Intent(context, RemoteBrowseActivity.class);
            intent.putExtra("profile_id", profile.id);
            intent.putExtra("path", "");
            startActivity(intent);
        });

        menuButton.setOnClickListener(v -> showScanRowMenu(profile));

        recentScansContainer.addView(row);

        new Thread(() -> {
            try {
                boolean online = RemoteApiClient.isOnline(profile);
                handler.post(() -> {
                    Context current = getContext();
                    if (!isAdded() || getView() == null || current == null) return;
                    statusPill.setText(online ? "Connected" : "Offline");
                    statusPill.setTextColor(current.getColor(online ? R.color.home_accent : R.color.home_text_secondary));
                });
            } catch (Throwable ignored) {
            }
        }).start();
    }

    private void showScanRowMenu(ServerProfile profile) {
        Context context = getContext();
        if (context == null) return;
        String[] options = {"Connect", "Manage in Server List", "Remove"};
        new AlertDialog.Builder(context)
                .setTitle(profile.name)
                .setItems(options, (dialog, which) -> {
                    switch (options[which]) {
                        case "Connect":
                            Intent intent = new Intent(context, RemoteBrowseActivity.class);
                            intent.putExtra("profile_id", profile.id);
                            intent.putExtra("path", "");
                            startActivity(intent);
                            break;
                        case "Manage in Server List":
                            startActivity(new Intent(context, ServersListActivity.class));
                            break;
                        case "Remove":
                            ServerProfileStore.delete(context, profile.id);
                            refreshRecentScans();
                            break;
                    }
                })
                .show();
    }
}
