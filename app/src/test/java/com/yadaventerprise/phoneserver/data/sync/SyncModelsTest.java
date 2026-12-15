package com.yadaventerprise.phoneserver.data.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class SyncModelsTest {

    @Test
    public void configRoundTripsCredentialsAndPolicies() throws Exception {
        SyncConfig config = new SyncConfig();
        config.id = "cfg-1";
        config.name = "Photos";
        config.remoteUrl = "https://dav.example.test/photos";
        config.username = "user";
        config.password = "secret";
        config.bearerToken = "token";
        config.localPath = "DCIM/Camera";
        config.mode = SyncConfig.MODE_TWO_WAY;
        config.conflictPolicy = SyncConfig.CONFLICT_KEEP_BOTH;
        config.enabled = true;
        config.createdAt = 100;
        config.updatedAt = 200;
        config.lastRunAt = 300;
        config.lastStatus = SyncRun.STATUS_COMPLETED;

        SyncConfig copy = SyncConfig.fromJson(new JSONObject(config.toJson().toString()));
        assertEquals(config.id, copy.id);
        assertEquals(config.remoteUrl, copy.remoteUrl);
        assertEquals("secret", copy.password);
        assertEquals("token", copy.bearerToken);
        assertEquals(SyncConfig.MODE_TWO_WAY, copy.mode);
        assertEquals(SyncConfig.CONFLICT_KEEP_BOTH, copy.conflictPolicy);
        assertTrue(copy.enabled);
        assertEquals(300, copy.lastRunAt);
    }

    @Test
    public void runAndLogRoundTrip() throws Exception {
        SyncRun run = new SyncRun();
        run.id = "run-1";
        run.configId = "cfg-1";
        run.status = SyncRun.STATUS_FAILED;
        run.filesCopied = 3;
        run.filesSkipped = 2;
        run.conflicts = 1;
        run.errors = 1;
        run.bytesCopied = 4096;

        SyncRun copy = SyncRun.fromJson(new JSONObject(run.toJson().toString()));
        assertEquals(SyncRun.STATUS_FAILED, copy.status);
        assertEquals(3, copy.filesCopied);
        assertEquals(4096, copy.bytesCopied);

        SyncLogEntry entry = new SyncLogEntry("warn", "conflict", "docs/a.txt", "kept both");
        SyncLogEntry entryCopy = SyncLogEntry.fromJson(new JSONObject(entry.toJson().toString()));
        assertEquals("warn", entryCopy.level);
        assertEquals("conflict", entryCopy.action);
        assertEquals("docs/a.txt", entryCopy.path);
    }

    @Test
    public void syncStateRoundTripsBaseline() throws Exception {
        SyncState state = new SyncState();
        state.path = "docs/a.txt";
        state.localSig = "size:12:mod:100";
        state.remoteSig = "\"etag\"";
        state.lastSyncAt = 500;
        state.status = "conflict_kept_both";

        SyncState copy = SyncState.fromJson(new JSONObject(state.toJson().toString()));
        assertEquals(state.path, copy.path);
        assertEquals(state.localSig, copy.localSig);
        assertEquals(state.remoteSig, copy.remoteSig);
        assertEquals(500, copy.lastSyncAt);
        assertEquals(state.status, copy.status);
    }
}
