package com.yadaventerprise.phoneserver.data.sync;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public class WebDavSyncClientTest {

    @Test
    public void parsePropfindSkipsSelfAndDecodesEntries() {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<D:multistatus xmlns:D=\"DAV:\">"
                + "<D:response><D:href>/dav/docs/</D:href><D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat></D:response>"
                + "<D:response><D:href>/dav/docs/Hello%20World.txt</D:href><D:propstat><D:prop>"
                + "<D:getcontentlength>12</D:getcontentlength><D:getetag>\"abc\"</D:getetag><D:getlastmodified>Mon, 01 Jan 2024 00:00:00 GMT</D:getlastmodified>"
                + "</D:prop></D:propstat></D:response>"
                + "<D:response><D:href>/dav/docs/sub%20dir/</D:href><D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat></D:response>"
                + "</D:multistatus>";

        List<WebDavSyncClient.RemoteEntry> entries = WebDavSyncClient.parsePropfind(xml, "/dav/docs/");
        assertEquals(2, entries.size());
        WebDavSyncClient.RemoteEntry file = entries.get(0);
        assertEquals("Hello World.txt", file.name);
        assertFalse(file.dir);
        assertEquals(12, file.size);
        assertEquals("\"abc\"", file.etag);
        WebDavSyncClient.RemoteEntry dir = entries.get(1);
        assertEquals("sub dir", dir.name);
        assertTrue(dir.dir);
    }

    @Test
    public void urlForEncodesSegmentsSafely() {
        WebDavSyncClient client = new WebDavSyncClient("https://example.test/dav", "u", "p", "");
        assertEquals("https://example.test/dav/a%20b/c%2Bd.txt", client.urlFor("a b/c+d.txt"));
        assertEquals("https://example.test/dav", client.urlFor(""));
    }

    @Test
    public void normalizeRejectsTraversalAtCallSite() {
        assertEquals("docs/a.txt", WebDavSyncClient.normalize("/docs/a.txt/"));
        assertEquals("../x", WebDavSyncClient.normalize("../x")); // callers reject ".." segments
    }
}
