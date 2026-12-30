package com.avicp2023.budgetmanager;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class MainActivityConfigurationTest {
    @Test public void activityHandlesCommonDeviceConfigurationChangesInPlace() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        ActivityInfo info=context.getPackageManager().getActivityInfo(
                new ComponentName(context,MainActivity.class),0);
        int expected=ActivityInfo.CONFIG_ORIENTATION
                |ActivityInfo.CONFIG_SCREEN_SIZE
                |ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE
                |ActivityInfo.CONFIG_SCREEN_LAYOUT
                |ActivityInfo.CONFIG_KEYBOARD_HIDDEN
                |ActivityInfo.CONFIG_KEYBOARD
                |ActivityInfo.CONFIG_NAVIGATION
                |ActivityInfo.CONFIG_UI_MODE
                |ActivityInfo.CONFIG_LOCALE
                |ActivityInfo.CONFIG_LAYOUT_DIRECTION
                |ActivityInfo.CONFIG_FONT_SCALE
                |ActivityInfo.CONFIG_DENSITY;
        assertEquals(expected,info.configChanges&expected);
    }
}
