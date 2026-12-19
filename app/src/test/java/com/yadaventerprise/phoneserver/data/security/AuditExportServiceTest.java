package com.yadaventerprise.phoneserver.data.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditStore;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Exports aggregate real store data while keeping secrets out of the report. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AuditExportServiceTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        AccessLogStore.reset();
        SecurityEventStore.reset();
        RemoteAuditStore.reset();
        AccessLogStore.get(context).clear();
        SecurityEventStore.get(context).clear();
        RemoteAuditStore.get(context).clear();
        File dir = SecurityPaths.auditExports(context);
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    private void appendFileEntry(String result) {
        AccessLogEntry entry = new AccessLogEntry();
        entry.time = System.currentTimeMillis();
        entry.ip = "198.51.100.4";
        entry.method = "GET";
        entry.path = "/files/report.pdf";
        entry.status = result.equals(FileAccessAudit.RESULT_ALLOWED) ? 200 : 403;
        entry.actor = "user:u-1";
        entry.tokenId = "tok-do-not-export";
        entry.operation = FileAccessAudit.OP_DOWNLOAD;
        entry.filePath = "report.pdf";
        entry.result = result;
        entry.reason = "pw=leaked-password missing files.read";
        AccessLogStore.get(context).append(entry);
    }

    @Test
    public void reportAggregatesAllStoresAndDropsSecrets() throws Exception {
        appendFileEntry(FileAccessAudit.RESULT_ALLOWED);
        appendFileEntry(FileAccessAudit.RESULT_DENIED);

        SecurityEvent event = new SecurityEvent();
        event.time = System.currentTimeMillis();
        event.type = SecurityEvent.TYPE_RATE_LIMIT;
        event.severity = SecurityEvent.SEVERITY_HIGH;
        event.detail = "brute force from 198.51.100.4";
        event.alerted = true;
        SecurityEventStore.get(context).append(event);

        RemoteAuditStore.get(context).append("remote.files.deleted", "user:u-1", "report.pdf",
                "198.51.100.4", "secret=do-not-export", true);

        JSONObject report = AuditExportService.build(context);
        JSONObject summary = report.getJSONObject("summary");
        assertEquals(2, summary.getInt("accessEntries"));
        assertEquals(2, summary.getInt("fileOperations"));
        assertEquals(1, summary.getInt("fileOperationsAllowed"));
        assertEquals(1, summary.getInt("fileOperationsDenied"));
        assertEquals(1, summary.getInt("securityEvents"));
        assertEquals(1, summary.getInt("highSeverityEvents"));
        assertEquals(1, summary.getInt("alertsSent"));
        assertEquals(1, summary.getInt("remoteAuditEntries"));

        JSONArray fileAccess = report.getJSONArray("fileAccess");
        assertEquals(2, fileAccess.length());
        assertFalse(fileAccess.getJSONObject(0).has("tokenId"));
        assertFalse(fileAccess.getJSONObject(0).getString("reason").contains("leaked-password"));

        String serialized = report.toString();
        assertFalse(serialized.contains("tok-do-not-export"));
        assertFalse(serialized.contains("leaked-password"));
        assertFalse(serialized.contains("do-not-export"));
    }

    @Test
    public void writeCreatesRestrictedFileInAppPrivateStorage() throws Exception {
        appendFileEntry(FileAccessAudit.RESULT_ALLOWED);

        File file = AuditExportService.write(context);
        assertNotNull(file);
        assertTrue(file.exists());
        assertTrue(file.getAbsolutePath().contains("audit-exports"));

        String content = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        JSONObject parsed = new JSONObject(content);
        assertTrue(parsed.has("summary"));
        assertFalse(content.contains("tok-do-not-export"));
        assertFalse(content.contains("leaked-password"));

        List<File> files = AuditExportService.list(context);
        assertEquals(1, files.size());
    }
}
