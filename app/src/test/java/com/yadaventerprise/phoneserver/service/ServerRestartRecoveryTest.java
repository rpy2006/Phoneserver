package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.ServerRestartState;
import com.yadaventerprise.phoneserver.data.system.ServerRestartStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogCheckOutcome;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHealthResult;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHistoryEntry;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHistoryStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogSettings;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogSettingsStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogState;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogStateStore;
import com.yadaventerprise.phoneserver.model.ServerProfile;
import com.yadaventerprise.phoneserver.network.http.SimpleHttpServer;
import com.yadaventerprise.phoneserver.network.remote.RemoteApiClient;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ServerRestartRecoveryTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private Context context;

    @Before
    public void setUp() {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        ServerRestartStore.reset();
        WatchdogStateStore.reset();
        WatchdogHistoryStore.reset();
        WatchdogSettingsStore.reset();
        ServerRestartManager.resetForTesting(0);
    }

    @After
    public void tearDown() {
        ServerRestartManager.resetForTesting(0);
    }

    @Test
    public void safeRestartUpdatesWatchdogHealthyAndPreservesData() throws Exception {
        File marker = new File(ContentStore.getDataRoot(context), "user-data.json");
        java.nio.file.Files.write(marker.toPath(), "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));

        WatchdogState wd = WatchdogStateStore.get(context).get();
        wd.status = WatchdogState.STATUS_UNHEALTHY;
        wd.consecutiveFailures = 3;
        WatchdogStateStore.get(context).save(wd);

        ServerRestartManager.RequestResult req =
                ServerRestartManager.requestRestart(context, "admin:test", "remote");
        assertTrue(req.accepted);

        AtomicBoolean stopped = new AtomicBoolean(false);
        AtomicBoolean started = new AtomicBoolean(false);
        ServerRestartState result = ServerRestartManager.executeSafeRestart(
                context,
                () -> stopped.set(true),
                () -> {
                    assertTrue(stopped.get());
                    started.set(true);
                },
                () -> new WatchdogHealthResult(true, true, 200, 12, "Heartbeat OK"));

        assertTrue(stopped.get());
        assertTrue(started.get());
        assertEquals(ServerRestartState.STATUS_COMPLETED, result.status);
        assertFalse(result.inProgress);
        assertTrue(result.lastRestartSuccess);
        assertTrue(result.lastRestartCompletedMillis > 0);

        WatchdogState afterWd = WatchdogStateStore.get(context).get();
        assertEquals(WatchdogState.STATUS_HEALTHY, afterWd.status);
        assertEquals(0, afterWd.consecutiveFailures);

        List<WatchdogHistoryEntry> history = WatchdogHistoryStore.get(context).list(10);
        assertFalse(history.isEmpty());
        assertEquals(WatchdogHistoryEntry.EVENT_RECOVERED, history.get(0).event);

        assertTrue(marker.exists());
    }

    @Test
    public void failedHealthCheckMarksRestartFailedAndUpdatesWatchdog() {
        ServerRestartManager.RequestResult req =
                ServerRestartManager.requestRestart(context, "admin:test", "remote");
        assertTrue(req.accepted);

        ServerRestartState result = ServerRestartManager.executeSafeRestart(
                context,
                () -> {},
                () -> {},
                () -> WatchdogHealthResult.unhealthy(false, "Port bind failed"));

        assertEquals(ServerRestartState.STATUS_FAILED, result.status);
        assertFalse(result.inProgress);
        assertFalse(result.lastRestartSuccess);
        assertTrue(result.lastRestartError.contains("Port bind failed"));

        WatchdogState wd = WatchdogStateStore.get(context).get();
        assertEquals(WatchdogState.STATUS_UNHEALTHY, wd.status);
        assertEquals(1, wd.consecutiveFailures);
    }

    @Test
    public void watchdogSkipsCheckWhileRestartInProgress() {
        ContentStore.setServerDesiredRunning(context, true);
        WatchdogSettings settings = WatchdogSettingsStore.get(context).get();
        settings.monitoringEnabled = true;
        WatchdogSettingsStore.get(context).save(settings);

        ServerRestartManager.RequestResult req =
                ServerRestartManager.requestRestart(context, "admin:test", "remote");
        assertTrue(req.accepted);

        WatchdogCheckOutcome outcome = WatchdogController.runCheck(context);
        assertTrue(outcome.skipped);
        assertEquals(WatchdogState.STATUS_RECOVERING, outcome.state.status);
        assertEquals(0, outcome.state.consecutiveFailures);
    }

    @Test
    public void simpleHttpServerReleasesPortAndRebindsCleanly() throws Exception {
        SimpleHttpServer server1 = new SimpleHttpServer(context, 0);
        assertTrue(server1.start());
        int port = server1.getPort();
        assertTrue(port > 0);

        HttpURLConnection conn1 = (HttpURLConnection)
                new URL("http://127.0.0.1:" + port + "/api/v1/health").openConnection();
        assertEquals(200, conn1.getResponseCode());
        conn1.disconnect();

        server1.stopGracefully(500);
        assertFalse(server1.isRunning());

        SimpleHttpServer server2 = new SimpleHttpServer(context, port);
        assertTrue(server2.start());
        try {
            HttpURLConnection conn2 = (HttpURLConnection)
                    new URL("http://127.0.0.1:" + port + "/api/v1/health").openConnection();
            assertEquals(200, conn2.getResponseCode());
            conn2.disconnect();
        } finally {
            server2.stopGracefully(500);
        }
    }

    @Test
    public void remoteClientEnforcesHttpsForNonLoopbackProfiles() {
        ServerProfile httpRemote = new ServerProfile();
        httpRemote.ip = "192.168.1.44";
        httpRemote.port = 8080;
        httpRemote.scheme = "http";
        assertFalse(RemoteApiClient.isHttpsRequiredForRemoteRestart(httpRemote));

        ServerProfile httpsRemote = new ServerProfile();
        httpsRemote.ip = "192.168.1.44";
        httpsRemote.port = 8443;
        httpsRemote.scheme = "https";
        assertTrue(RemoteApiClient.isHttpsRequiredForRemoteRestart(httpsRemote));

        ServerProfile httpLoopback = new ServerProfile();
        httpLoopback.ip = "127.0.0.1";
        httpLoopback.port = 8080;
        httpLoopback.scheme = "http";
        assertTrue(RemoteApiClient.isHttpsRequiredForRemoteRestart(httpLoopback));
    }
}
