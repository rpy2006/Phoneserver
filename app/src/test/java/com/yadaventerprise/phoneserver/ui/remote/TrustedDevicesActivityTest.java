package com.yadaventerprise.phoneserver.ui.remote;

import static org.junit.Assert.assertTrue;

import android.widget.TextView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.remote.RemoteDevice;
import com.yadaventerprise.phoneserver.data.remote.RemoteDeviceStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Security Center device-trust screen renders state without exposing secrets. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class TrustedDevicesActivityTest {

    @Before
    public void setUp() {
        RemoteDeviceStore.reset();
        RemoteDeviceStore.get(RuntimeEnvironment.getApplication()).clear();
    }

    @Test
    public void rendersTrustSummaryWithoutSessionTokens() {
        RemoteDevice device = new RemoteDevice();
        device.name = "Desk phone";
        device.model = "Pixel";
        RemoteDeviceStore.get(RuntimeEnvironment.getApplication()).register("dev-1", device);

        TrustedDevicesActivity activity = Robolectric.buildActivity(
                TrustedDevicesActivity.class).setup().get();
        String summary = ((TextView) activity.findViewById(R.id.trusted_summary_text))
                .getText().toString();
        assertTrue(summary.contains("Trusted: 1"));
        assertTrue(summary.contains("Revoked: 0"));
        android.view.ViewGroup container = activity.findViewById(R.id.trusted_devices_container);
        assertTrue(container.getChildCount() == 1);
        StringBuilder rendered = new StringBuilder();
        collectText(container, rendered);
        assertTrue(rendered.toString().contains("Desk phone"));
        assertTrue(!rendered.toString().contains("pst_"));
        assertTrue(!rendered.toString().contains("tokenHash"));
    }

    private static void collectText(android.view.View view, StringBuilder out) {
        if (view instanceof TextView) out.append(((TextView) view).getText()).append('\n');
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectText(group.getChildAt(i), out);
            }
        }
    }
}
