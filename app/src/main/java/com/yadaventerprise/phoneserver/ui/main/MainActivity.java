package com.yadaventerprise.phoneserver.ui.main;

import android.animation.ArgbEvaluator;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.ads.AdNetworkActivity;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.service.ForegroundStartHelper;
import com.yadaventerprise.phoneserver.service.ServerRestartManager;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.ui.androidfeatures.AppLockActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.AppLockManager;
import com.yadaventerprise.phoneserver.ui.api.ApiDocsActivity;
import com.yadaventerprise.phoneserver.ui.api.ApiEditorActivity;
import com.yadaventerprise.phoneserver.ui.docs.DeveloperDocsActivity;
import com.yadaventerprise.phoneserver.ui.files.FilesActivity;
import com.yadaventerprise.phoneserver.ui.files.WebsiteFilesActivity;
import com.yadaventerprise.phoneserver.ui.mail.MailActivity;
import com.yadaventerprise.phoneserver.ui.network.AdvancedNetworkingActivity;
import com.yadaventerprise.phoneserver.ui.projects.ProjectsActivity;
import com.yadaventerprise.phoneserver.ui.remote.RemoteManagementActivity;
import com.yadaventerprise.phoneserver.ui.security.AdvancedSecurityCenterActivity;
import com.yadaventerprise.phoneserver.ui.security.SecurityCenterActivity;
import com.yadaventerprise.phoneserver.ui.sharing.SharingOverviewActivity;
import com.yadaventerprise.phoneserver.ui.servers.AccountSettingsActivity;
import com.yadaventerprise.phoneserver.ui.servers.ServersListActivity;
import com.yadaventerprise.phoneserver.ui.system.SystemManagementActivity;
import com.yadaventerprise.phoneserver.ui.system.WatchdogDashboardActivity;
import com.yadaventerprise.phoneserver.ui.system.ProcessManagerActivity;
import com.yadaventerprise.phoneserver.ui.system.ResourceMonitorActivity;
import com.yadaventerprise.phoneserver.ui.permissions.PermissionOnboardingDialog;
import com.yadaventerprise.phoneserver.ui.permissions.PermissionUi;
import com.yadaventerprise.phoneserver.data.permissions.PermissionChecker;
import com.yadaventerprise.phoneserver.data.permissions.PermissionInventory;
import com.yadaventerprise.phoneserver.util.StartupTrace;

public class MainActivity extends AppCompatActivity {

    private static final String STATE_SELECTED_PAGE = "state_selected_page";
    private static final String PAGE_TAG_PREFIX = "main_page_";

    private final Fragment[] pages = new Fragment[4];
    private final ArgbEvaluator colorEvaluator = new ArgbEvaluator();
    private FrameLayout contentFrame;
    private BottomNavigationView bottomNav;
    private DrawerLayout drawerLayout;
    private DrawerMenuView drawerMenuView;
    private EditText drawerSearchInput;
    private ImageButton drawerSearchClear;
    private TextView drawerSearchStatus;
    private TextView drawerSearchEmpty;
    private androidx.core.widget.NestedScrollView drawerScroll;
    private View menuButton;
    private Drawable menuIcon;
    private Drawable closeIcon;
    private LayerDrawable menuButtonIcon;
    private int firstVisibleDrawerItemId = -1;
    private int savedDrawerScrollY = 0;
    private boolean searchActive = false;
    // Force the first syncSystemBars(0f) call to apply the theme's light-bar flags.
    private boolean drawerSystemBarsDark = true;
    private int currentPage = MainPagerAdapter.PAGE_HOME;
    private boolean suppressNavCallback = false;
    private boolean permissionOnboardingChecked = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        StartupTrace.write(this, "MainActivity.onCreate:start");
        setContentView(R.layout.activity_main);
        StartupTrace.write(this, "MainActivity.onCreate:contentView");

        contentFrame = findViewById(R.id.view_pager);
        bottomNav = findViewById(R.id.bottom_nav);
        drawerLayout = findViewById(R.id.drawer_layout);
        drawerLayout.setScrimColor(ContextCompat.getColor(this, R.color.drawer_scrim));

        View drawerRoot = findViewById(R.id.nav_drawer);
        drawerSearchInput = drawerRoot.findViewById(R.id.drawer_search_input);
        drawerSearchClear = drawerRoot.findViewById(R.id.drawer_search_clear);
        drawerSearchStatus = drawerRoot.findViewById(R.id.drawer_search_status);
        drawerSearchEmpty = drawerRoot.findViewById(R.id.drawer_search_empty);
        drawerScroll = drawerRoot.findViewById(R.id.nav_drawer_scroll);
        LinearLayout drawerContent = drawerRoot.findViewById(R.id.nav_drawer_content);
        drawerMenuView = new DrawerMenuView(this, drawerContent);
        drawerMenuView.setSelectionListener(this::handleDrawerSelection);
        drawerRoot.findViewById(R.id.drawer_close_button).setOnClickListener(v -> closeDrawer());
        initMenuButtonIcon();
        StartupTrace.write(this, "MainActivity.onCreate:views");

        StartupTrace.write(this, "MainActivity.onCreate:restoreStart");
        for (int page = MainPagerAdapter.PAGE_HOME; page <= MainPagerAdapter.PAGE_SETTINGS; page++) {
            pages[page] = getSupportFragmentManager().findFragmentByTag(pageTag(page));
        }
        StartupTrace.write(this, "MainActivity.onCreate:restoreDone");

        StartupTrace.write(this, "MainActivity.onCreate:listenersStart");
        bottomNav.setOnItemSelectedListener(item -> {
            if (suppressNavCallback) return true;
            int page = navIdToPage(item.getItemId());
            if (page >= 0) showPage(page);
            return true;
        });
        StartupTrace.write(this, "MainActivity.onCreate:bottomListenerSet");

        StartupTrace.write(this, "MainActivity.onCreate:drawerListenerStart");
        bindDrawer();
        StartupTrace.write(this, "MainActivity.onCreate:drawerListenerSet");
        StartupTrace.write(this, "MainActivity.onCreate:listeners");

        int restoredPage = savedInstanceState != null
                ? savedInstanceState.getInt(STATE_SELECTED_PAGE, MainPagerAdapter.PAGE_HOME)
                : MainPagerAdapter.PAGE_HOME;
        if (restoredPage < MainPagerAdapter.PAGE_HOME || restoredPage > MainPagerAdapter.PAGE_SETTINGS) {
            restoredPage = MainPagerAdapter.PAGE_HOME;
        }
        showPage(restoredPage);
        syncSystemBars(0f);
        reconcileDesiredServerState();
        StartupTrace.write(this, "MainActivity.onCreate:done");
    }

    /** Best-effort restart when the user wants the server running but Android killed the process. */
    private void reconcileDesiredServerState() {
        try {
            if (!ContentStore.getServerDesiredRunning(this) || ServerService.isServerRunning()
                    || ServerRestartManager.isRestartInProgress(this)) return;
            ForegroundStartHelper.cancelDeferredStart(this);
            ForegroundStartHelper.startServer(this, false);
        } catch (Exception e) {
            android.util.Log.w("MainActivity", "could not restore foreground server", e);
        }
    }

    private void initMenuButtonIcon() {
        menuIcon = AppCompatResources.getDrawable(this, R.drawable.ic_menu);
        closeIcon = AppCompatResources.getDrawable(this, R.drawable.ic_close);
        if (menuIcon != null) menuIcon = menuIcon.mutate();
        if (closeIcon != null) closeIcon = closeIcon.mutate();
        if (menuIcon == null || closeIcon == null) return;
        menuIcon.setAlpha(255);
        closeIcon.setAlpha(0);
        menuButtonIcon = new LayerDrawable(new Drawable[]{menuIcon, closeIcon});
    }

    private void bindDrawer() {
        drawerSearchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                applyDrawerSearch();
            }
        });
        drawerSearchInput.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH && actionId != EditorInfo.IME_ACTION_DONE) {
                return false;
            }
            if (firstVisibleDrawerItemId >= 0) handleDrawerSelection(firstVisibleDrawerItemId);
            return true;
        });
        drawerSearchClear.setOnClickListener(view -> {
            drawerSearchInput.setText("");
            drawerSearchInput.requestFocus();
        });
        drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerSlide(View drawerView, float slideOffset) {
                syncMenuButton(slideOffset);
                syncSystemBars(slideOffset);
            }

            @Override
            public void onDrawerOpened(View drawerView) {
                syncMenuButton(1f);
                syncSystemBars(1f);
                hideKeyboard(drawerSearchInput);
            }

            @Override
            public void onDrawerClosed(View drawerView) {
                syncMenuButton(0f);
                syncSystemBars(0f);
                hideKeyboard(drawerSearchInput);
                clearDrawerSearch();
            }
        });
        applyDrawerSearch();
    }

    private void applyDrawerSearch() {
        if (drawerMenuView == null || drawerSearchInput == null) return;

        String query = drawerSearchInput.getText().toString();
        boolean searching = !DrawerSearch.normalize(query).isEmpty();
        if (searching && !searchActive) savedDrawerScrollY = drawerScroll.getScrollY();
        searchActive = searching;

        DrawerMenuView.FilterResult result = drawerMenuView.filter(query);
        firstVisibleDrawerItemId = result.firstVisibleId;

        drawerSearchClear.setVisibility(searching ? View.VISIBLE : View.GONE);
        drawerSearchStatus.setVisibility(searching ? View.VISIBLE : View.GONE);
        drawerSearchStatus.setText(result.visibleCount == 0
                ? "No menu matches"
                : result.visibleCount + " result" + (result.visibleCount == 1 ? "" : "s"));
        drawerSearchEmpty.setVisibility(searching && result.visibleCount == 0
                ? View.VISIBLE : View.GONE);

        if (!searching && savedDrawerScrollY > 0) {
            final int restoreY = savedDrawerScrollY;
            savedDrawerScrollY = 0;
            drawerScroll.post(() -> drawerScroll.scrollTo(0, restoreY));
        }
    }

    private void clearDrawerSearch() {
        if (drawerSearchInput != null && drawerSearchInput.length() > 0) {
            drawerSearchInput.setText("");
        }
    }

    private void handleDrawerSelection(int itemId) {
        int page = drawerNavIdToPage(itemId);
        if (page >= 0) {
            showPage(page);
        } else {
            Intent intent = drawerNavIdToIntent(itemId);
            if (intent != null) startActivity(intent);
        }
        hideKeyboard(drawerSearchInput);
        clearDrawerSearch();
        closeDrawer();
    }

    private void hideKeyboard(View view) {
        if (view == null) return;
        InputMethodManager manager =
                (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null) manager.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    private void showPage(int page) {
        if (page < MainPagerAdapter.PAGE_HOME || page > MainPagerAdapter.PAGE_SETTINGS || contentFrame == null) {
            return;
        }
        StartupTrace.write(this, "MainActivity.showPage:start:" + page);

        if (pages[page] == null) {
            StartupTrace.write(this, "MainActivity.showPage:createStart:" + page);
            Fragment fragment = MainPagerAdapter.createFragment(page);
            StartupTrace.write(this, "MainActivity.showPage:createDone:" + page);
            pages[page] = fragment;
        }
        currentPage = page;

        StartupTrace.write(this, "MainActivity.showPage:navStart:" + page);
        suppressNavCallback = true;
        bottomNav.setSelectedItemId(pageToNavId(page));
        suppressNavCallback = false;
        drawerMenuView.setActiveItem(pageToDrawerNavId(page));
        StartupTrace.write(this, "MainActivity.showPage:navDone:" + page);

        StartupTrace.write(this, "MainActivity.showPage:transactionStart:" + page);
        FragmentTransaction transaction = getSupportFragmentManager().beginTransaction();
        for (int index = MainPagerAdapter.PAGE_HOME; index <= MainPagerAdapter.PAGE_SETTINGS; index++) {
            Fragment fragment = pages[index];
            if (fragment == null) continue;
            if (index == page) {
                if (fragment.isAdded()) {
                    transaction.show(fragment);
                } else {
                    transaction.add(R.id.view_pager, fragment, pageTag(index));
                }
            } else if (fragment.isAdded()) {
                transaction.hide(fragment);
            }
        }
        transaction.commit();
        bindMenuButton();
        contentFrame.post(this::bindMenuButton);
        StartupTrace.write(this, "MainActivity.showPage:transactionCommitted:" + page);
        StartupTrace.write(this, "MainActivity.showPage:done:" + page);
    }

    /** Binds the visible fragment's hamburger to the single drawer instance. */
    private void bindMenuButton() {
        Fragment active = pages[currentPage];
        View activeView = active == null ? null : active.getView();
        if (activeView == null) return;
        View button = activeView.findViewById(R.id.menu_button);
        if (!(button instanceof ImageButton)) return;
        if (button != menuButton) {
            menuButton = button;
            menuButton.setOnClickListener(v -> toggleDrawer());
            if (menuButtonIcon != null) ((ImageButton) menuButton).setImageDrawable(menuButtonIcon);
        }
        syncMenuButton(drawerLayout.isDrawerOpen(GravityCompat.START) ? 1f : 0f);
    }

    /** Smoothly crossfades the 24dp hamburger/close icon while the drawer slides. */
    private void syncMenuButton(float slideOffset) {
        if (menuButton == null || menuButtonIcon == null) return;
        float offset = Math.max(0f, Math.min(1f, slideOffset));
        menuIcon.setAlpha((int) (255 * Math.max(0f, 1f - 2f * offset)));
        closeIcon.setAlpha((int) (255 * Math.max(0f, 2f * offset - 1f)));
        menuButton.setRotation(offset * 90f);
        menuButton.setContentDescription(
                getString(offset >= 0.5f ? R.string.nav_drawer_close : R.string.nav_drawer_open));
    }

    /** Matches the dark drawer to the status/navigation bars while it is open. */
    private void syncSystemBars(float slideOffset) {
        float offset = Math.max(0f, Math.min(1f, slideOffset));
        int drawerBg = ContextCompat.getColor(this, R.color.drawer_bg);
        int statusColor = (int) colorEvaluator.evaluate(offset,
                ContextCompat.getColor(this, R.color.home_bg), drawerBg);
        int navColor = (int) colorEvaluator.evaluate(offset,
                ContextCompat.getColor(this, R.color.home_surface), drawerBg);
        Window window = getWindow();
        window.setStatusBarColor(statusColor);
        window.setNavigationBarColor(navColor);

        boolean dark = offset > 0.5f;
        if (dark != drawerSystemBarsDark) {
            drawerSystemBarsDark = dark;
            int flags = 0;
            if (!dark && isLightHomeTheme()) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            }
            window.getDecorView().setSystemUiVisibility(flags);
        }
    }

    private boolean isLightHomeTheme() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                != Configuration.UI_MODE_NIGHT_YES;
    }

    @Override
    protected void onStart() {
        super.onStart();
        StartupTrace.write(this, "MainActivity.onStart");
    }

    @Override
    protected void onResume() {
        super.onResume();
        StartupTrace.write(this, "MainActivity.onResume");
        if (!isFinishing() && AppLockManager.shouldPromptUnlock(this)) {
            startActivity(new Intent(this, AppLockActivity.class));
        } else {
            AppLockManager.noteInteraction();
        }
        if (isFinishing()) return;
        checkPermissionOnboarding();
    }

    /** First-launch popup once, plus a non-blocking recheck when returning from Settings. */
    private void checkPermissionOnboarding() {
        java.util.Set<String> revoked = PermissionChecker.recheck(this);
        if (!permissionOnboardingChecked) {
            permissionOnboardingChecked = true;
            if (PermissionOnboardingDialog.showIfNeeded(this)) return;
        }
        if (revoked.contains(PermissionInventory.ID_NOTIFICATIONS)) {
            PermissionUi.showFeatureWarning(this, PermissionInventory.ID_NOTIFICATIONS, null);
        }
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        AppLockManager.noteInteraction();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_SELECTED_PAGE, currentPage);
    }

    @Override
    public void onBackPressed() {
        if (currentPage == MainPagerAdapter.PAGE_HOME
                && pages[currentPage] instanceof HomeFragment
                && ((HomeFragment) pages[currentPage]).handleBackPressed()) {
            return;
        }
        if (drawerLayout != null && drawerLayout.isDrawerOpen(GravityCompat.START)) {
            closeDrawer();
            return;
        }
        super.onBackPressed();
    }

    /** Opens a canonical navigation drawer destination from global search. */
    public void openDrawerDestination(int itemId) {
        handleDrawerSelection(itemId);
    }

    public void goToPage(int page) {
        showPage(page);
    }

    public void openDrawer() {
        dismissHomeSearch();
        if (drawerLayout != null) {
            drawerLayout.openDrawer(GravityCompat.START);
        }
    }

    private void dismissHomeSearch() {
        if (currentPage == MainPagerAdapter.PAGE_HOME
                && pages[currentPage] instanceof HomeFragment) {
            ((HomeFragment) pages[currentPage]).hideSearch();
        }
    }

    public void closeDrawer() {
        if (drawerLayout != null) {
            drawerLayout.closeDrawer(GravityCompat.START);
        }
    }

    public void toggleDrawer() {
        if (drawerLayout == null) return;
        if (drawerLayout.isDrawerOpen(GravityCompat.START)) closeDrawer();
        else openDrawer();
    }

    private String pageTag(int page) {
        return PAGE_TAG_PREFIX + page;
    }

    private int pageToNavId(int page) {
        switch (page) {
            case MainPagerAdapter.PAGE_DASHBOARD:
                return R.id.nav_dashboard;
            case MainPagerAdapter.PAGE_QR:
                return R.id.nav_qr;
            case MainPagerAdapter.PAGE_SETTINGS:
                return R.id.nav_settings;
            case MainPagerAdapter.PAGE_HOME:
            default:
                return R.id.nav_home;
        }
    }

    private int navIdToPage(int navId) {
        if (navId == R.id.nav_home) return MainPagerAdapter.PAGE_HOME;
        if (navId == R.id.nav_dashboard) return MainPagerAdapter.PAGE_DASHBOARD;
        if (navId == R.id.nav_qr) return MainPagerAdapter.PAGE_QR;
        if (navId == R.id.nav_settings) return MainPagerAdapter.PAGE_SETTINGS;
        return -1;
    }

    private int pageToDrawerNavId(int page) {
        switch (page) {
            case MainPagerAdapter.PAGE_DASHBOARD:
                return R.id.nav_drawer_dashboard;
            case MainPagerAdapter.PAGE_QR:
                return R.id.nav_drawer_qr;
            case MainPagerAdapter.PAGE_SETTINGS:
                return R.id.nav_drawer_settings;
            case MainPagerAdapter.PAGE_HOME:
            default:
                return R.id.nav_drawer_home;
        }
    }

    private int drawerNavIdToPage(int drawerNavId) {
        if (drawerNavId == R.id.nav_drawer_home) return MainPagerAdapter.PAGE_HOME;
        if (drawerNavId == R.id.nav_drawer_dashboard) return MainPagerAdapter.PAGE_DASHBOARD;
        if (drawerNavId == R.id.nav_drawer_qr) return MainPagerAdapter.PAGE_QR;
        if (drawerNavId == R.id.nav_drawer_settings) return MainPagerAdapter.PAGE_SETTINGS;
        return -1;
    }

    private Intent drawerNavIdToIntent(int drawerNavId) {
        if (drawerNavId == R.id.nav_drawer_system) {
            return new Intent(this, SystemManagementActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_watchdog) {
            return new Intent(this, WatchdogDashboardActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_processes) {
            return new Intent(this, ProcessManagerActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_resources) {
            return new Intent(this, ResourceMonitorActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_developer) {
            return new Intent(this, com.yadaventerprise.phoneserver.ui.developer.DeveloperPlatformActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_ai) {
            return new Intent(this, com.yadaventerprise.phoneserver.ui.ai.AiAssistantActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_advanced_networking) {
            return new Intent(this, AdvancedNetworkingActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_network_tailscale) {
            return new Intent(this, com.yadaventerprise.phoneserver.ui.network.TailscaleActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_github_hosting) {
            return new Intent(this, com.yadaventerprise.phoneserver.ui.hosting.HostingDashboardActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_remote) {
            return new Intent(this, RemoteManagementActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_files) {
            return new Intent(this, FilesActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_sharing) {
            return new Intent(this, SharingOverviewActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_servers) {
            return new Intent(this, ServersListActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_projects) {
            return new Intent(this, ProjectsActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_api) {
            return new Intent(this, ApiEditorActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_api_docs) {
            return new Intent(this, ApiDocsActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_website) {
            return new Intent(this, WebsiteFilesActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_ads) {
            return new Intent(this, AdNetworkActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_mail) {
            return new Intent(this, MailActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_dev_docs) {
            return new Intent(this, DeveloperDocsActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_account) {
            return new Intent(this, AccountSettingsActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_security) {
            return new Intent(this, SecurityCenterActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_advanced_security) {
            return new Intent(this, AdvancedSecurityCenterActivity.class);
        }
        if (drawerNavId == R.id.nav_drawer_modules) {
            return new Intent(this, com.yadaventerprise.phoneserver.ui.modules.ModulesHubActivity.class);
        }
        return null;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }
}
