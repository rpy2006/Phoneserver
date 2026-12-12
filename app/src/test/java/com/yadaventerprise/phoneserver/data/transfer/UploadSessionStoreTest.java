package com.yadaventerprise.phoneserver.data.transfer;

import static org.junit.Assert.*;

import android.content.Context;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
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
public class UploadSessionStoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private Context context;

    @Before
    public void setUp() throws Exception {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        UploadSessionStore.reset();
    }

    @Test
    public void appendTracksOffsetAndPersists() throws Exception {
        UploadSessionStore store = UploadSessionStore.get(context);
        UploadSessionStore.Session s = store.create(context, "p1", "docs", "a.txt", "text/plain", 5, "", "", "");
        assertEquals(0, s.receivedBytes);
        s = store.append(s.id, 0, "he".getBytes(), 2);
        assertEquals(2, s.receivedBytes);
        UploadSessionStore.Session loaded = store.get(s.id);
        assertNotNull(loaded);
        assertEquals(2, loaded.receivedBytes);
        try {
            store.append(s.id, 0, "xx".getBytes(), 2);
            fail("offset mismatch expected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("offset mismatch"));
        }
        s = store.append(s.id, 2, "llo".getBytes(), 3);
        assertEquals(5, s.receivedBytes);
    }
}
