package com.yadaventerprise.phoneserver.ui.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.TextView;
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
public class TwoFactorAuthActivityTest {

    @Test
    public void startsWithEnrollmentHiddenAndNoSecretDisplayed() {
        TwoFactorAuthActivity activity = Robolectric.buildActivity(
                TwoFactorAuthActivity.class).setup().get();
        assertEquals(View.GONE, activity.findViewById(R.id.enrollment_card).getVisibility());
        String status = ((TextView) activity.findViewById(R.id.mfa_status)).getText().toString();
        assertTrue(status.contains("TOTP"));
        assertTrue(!status.contains("ks1:") && !status.contains("ks2:"));
    }
}
