package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Phase 3: battery-optimization guidance is manufacturer-aware and read-only. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class BatteryOptimizationHelperTest {

    @Test
    public void guidanceMatchesManufacturer() {
        assertTrue(BatteryOptimizationHelper.guidanceFor("Xiaomi", "Redmi Note 12").contains("MIUI"));
        assertTrue(BatteryOptimizationHelper.guidanceFor("HUAWEI", "P60").contains("EMUI"));
        assertTrue(BatteryOptimizationHelper.guidanceFor("OPPO", "Find X").contains("ColorOS"));
        assertTrue(BatteryOptimizationHelper.guidanceFor("vivo", "V30").contains("Funtouch"));
        assertTrue(BatteryOptimizationHelper.guidanceFor("samsung", "Galaxy S").contains("One UI"));
        assertTrue(BatteryOptimizationHelper.guidanceFor("OnePlus", "11").contains("OxygenOS"));
        assertTrue(BatteryOptimizationHelper.guidanceFor("Sony", "Xperia").contains("STAMINA"));
        assertTrue(BatteryOptimizationHelper.guidanceFor("Google", "Pixel").contains("Doze"));
    }

    @Test
    public void guidanceNeverPromisesGuaranteedBackgroundExecution() {
        String all = BatteryOptimizationHelper.guidanceFor("Xiaomi", "Redmi")
                + BatteryOptimizationHelper.guidanceFor("Google", "Pixel");
        assertFalse(all.toLowerCase().contains("guaranteed"));
        assertTrue(all.contains("PhoneServer"));
    }

    @Test
    public void manufacturerLabelIsSanitized() {
        Context context = RuntimeEnvironment.getApplication();
        String label = BatteryOptimizationHelper.manufacturerLabel();
        assertFalse(label.isEmpty());
        assertFalse(label.contains("\n"));
        assertTrue(label.length() <= 40);
        assertNotNull(BatteryOptimizationHelper.statusLabel(context));
    }

    @Test
    public void settingsIntentOpensSystemScreenOnly() {
        Context context = RuntimeEnvironment.getApplication();
        Intent intent = BatteryOptimizationHelper.batterySettingsIntent(context);
        assertNotNull(intent);
        assertTrue(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS.equals(intent.getAction())
                || Settings.ACTION_APPLICATION_DETAILS_SETTINGS.equals(intent.getAction()));
    }
}
