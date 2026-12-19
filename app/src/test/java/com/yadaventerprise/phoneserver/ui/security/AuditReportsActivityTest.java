package com.yadaventerprise.phoneserver.ui.security;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.security.AccessLogEntry;
import com.yadaventerprise.phoneserver.data.security.AccessLogStore;
import com.yadaventerprise.phoneserver.data.security.FileAccessAudit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** The audit reports screen exposes redacted evidence only. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AuditReportsActivityTest {

    @Before
    public void setUp() {
        AccessLogStore.reset();
        AccessLogStore.get(RuntimeEnvironment.getApplication()).clear();
    }

    @Test
    public void rendersSummaryAndGenerateControlWithoutSecrets() {
        AccessLogEntry entry = new AccessLogEntry();
        entry.time = System.currentTimeMillis();
        entry.path = "/files/report.pdf";
        entry.method = "GET";
        entry.status = 200;
        entry.actor = "user:u-1";
        entry.tokenId = "tok-do-not-export";
        entry.operation = FileAccessAudit.OP_DOWNLOAD;
        entry.filePath = "report.pdf";
        entry.result = FileAccessAudit.RESULT_ALLOWED;
        AccessLogStore.get(RuntimeEnvironment.getApplication()).append(entry);

        AuditReportsActivity activity = Robolectric.buildActivity(
                AuditReportsActivity.class).setup().get();

        StringBuilder text = new StringBuilder();
        collectText(activity.findViewById(android.R.id.content), text);
        assertNotNull(activity.findViewById(R.id.export_button));
        assertNotNull(activity.findViewById(R.id.audit_reports_container));
        assertTrue(!text.toString().contains("tok-do-not-export"));
        assertTrue(!text.toString().contains("ks1:") && !text.toString().contains("ks2:"));
    }

    private static void collectText(View view, StringBuilder out) {
        if (view instanceof TextView) out.append(((TextView) view).getText()).append('\n');
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collectText(group.getChildAt(i), out);
        }
    }
}
