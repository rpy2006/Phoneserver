package com.yadaventerprise.phoneserver.data.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.network.http.SimpleHttpServer;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** File-access tuples record who/what/result/why without logging credentials. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class FileAccessAuditTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        AccessLogStore.reset();
        AccessLogStore.get(context).clear();
    }

    private SimpleHttpServer.Request request(String method, String path, String actor) {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = method;
        req.path = path;
        req.remoteIp = "203.0.113.70";
        req.actor = actor;
        return req;
    }

    @Test
    public void recordsCompleteTupleForAllowedOperation() {
        SimpleHttpServer.Request req = request("GET", "/files/report.pdf", "user:u-1");
        FileAccessAudit.record(context, req, 200, req.actor,
                FileAccessAudit.OP_DOWNLOAD, "report.pdf",
                FileAccessAudit.RESULT_ALLOWED, "");

        AccessLogStore.Query query = new AccessLogStore.Query();
        List<AccessLogEntry> entries = AccessLogStore.get(context).read(query);
        assertEquals(1, entries.size());
        AccessLogEntry entry = entries.get(0);
        assertEquals("download", entry.operation);
        assertEquals("report.pdf", entry.filePath);
        assertEquals(FileAccessAudit.RESULT_ALLOWED, entry.result);
        assertEquals("user:u-1", entry.actor);
        assertEquals(200, entry.status);
    }

    @Test
    public void deniedOperationRecordsReasonAndIsNotSilent() {
        SimpleHttpServer.Request req = request("POST", "/api/delete", "viewer");
        FileAccessAudit.record(context, req, 403, req.actor,
                FileAccessAudit.OP_DELETE, "secret.txt",
                FileAccessAudit.RESULT_DENIED, "missing files.write");

        AccessLogEntry entry = AccessLogStore.get(context).read(new AccessLogStore.Query()).get(0);
        assertEquals(FileAccessAudit.RESULT_DENIED, entry.result);
        assertEquals("missing files.write", entry.reason);
        assertTrue(entry.blocked);
    }

    @Test
    public void credentialsInTargetAreNeverPersisted() {
        SimpleHttpServer.Request req = request("GET", "/files/report.pdf", "user:u-2");
        String target = "/files/report.pdf?pw=super-secret&token=abc123";
        FileAccessAudit.record(context, req, 200, req.actor,
                FileAccessAudit.OP_DOWNLOAD, FileAccessAudit.fileFrom(target),
                FileAccessAudit.RESULT_ALLOWED, "");

        AccessLogEntry entry = AccessLogStore.get(context).read(new AccessLogStore.Query()).get(0);
        assertFalse(entry.filePath.contains("super-secret"));
        assertFalse(entry.filePath.contains("abc123"));
        assertEquals("report.pdf", entry.filePath);
    }

    @Test
    public void operationsAreMappedFromRealRoutes() {
        assertEquals(FileAccessAudit.OP_LIST, FileAccessAudit.operationFor("/api/browse", "GET"));
        assertEquals(FileAccessAudit.OP_DELETE, FileAccessAudit.operationFor("/api/delete", "POST"));
        assertEquals(FileAccessAudit.OP_UPLOAD, FileAccessAudit.operationFor("/api/upload/chunk", "PUT"));
        assertEquals(FileAccessAudit.OP_RENAME, FileAccessAudit.operationFor("/dav/notes.txt", "MOVE"));
        assertEquals(FileAccessAudit.OP_MKDIR, FileAccessAudit.operationFor("/dav/folder", "MKCOL"));
        assertEquals(FileAccessAudit.OP_SHARE, FileAccessAudit.operationFor("/s/abc/file", "GET"));
        assertEquals(FileAccessAudit.OP_DOWNLOAD,
                FileAccessAudit.operationFor("/api/v1/remote/files/download", "GET"));
        assertTrue(FileAccessAudit.isFileRoute("/files/a.txt"));
        assertTrue(FileAccessAudit.isFileRoute("/api/v1/remote/files/list"));
        assertFalse(FileAccessAudit.isFileRoute("/api/v1/projects"));
    }
}
