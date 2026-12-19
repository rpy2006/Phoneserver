package com.yadaventerprise.phoneserver.ui.security;

import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AdvancedSecurityCenterActivityTest {

    @Test
    public void rendersImplementedSectionsWithoutExposingSecrets() {
        AdvancedSecurityCenterActivity activity = Robolectric.buildActivity(
                AdvancedSecurityCenterActivity.class).setup().get();
        assertTrue(activity.findViewById(R.id.row_two_factor) != null);
        assertTrue(activity.findViewById(R.id.row_biometric) != null);
        assertTrue(activity.findViewById(R.id.row_trusted_devices) != null);
        assertTrue(activity.findViewById(R.id.row_pair_device) != null);
        assertTrue(activity.findViewById(R.id.row_threat_monitor) != null);
        String mfa = ((android.widget.TextView) activity.findViewById(R.id.overview_mfa))
                .getText().toString();
        assertTrue(mfa.contains("Two-factor authentication"));
        assertTrue(!mfa.contains("ks1:") && !mfa.contains("ks2:"));
    }
}
