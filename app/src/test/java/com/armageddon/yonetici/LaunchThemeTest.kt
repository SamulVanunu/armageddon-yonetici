package com.armageddon.yonetici

import android.content.ComponentName
import android.os.Build
import android.util.TypedValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], application = App::class)
class LaunchThemeTest {
    @Test fun brandedStartingWindowUsesCorrectApiTheme() {
        val app = RuntimeEnvironment.getApplication()
        @Suppress("DEPRECATION")
        val info = app.packageManager.getActivityInfo(ComponentName(app, MainActivity::class.java), 0)
        assertEquals(R.style.Theme_Armageddon_Starting, info.theme)
        val theme = app.resources.newTheme().apply { applyStyle(info.theme, true) }
        val value = TypedValue()
        if (Build.VERSION.SDK_INT >= 31) {
            assertTrue(theme.resolveAttribute(android.R.attr.windowSplashScreenAnimatedIcon, value, true))
            assertEquals(R.drawable.ic_fg, value.resourceId)
            assertTrue(theme.resolveAttribute(android.R.attr.windowSplashScreenBackground, value, true))
        } else {
            assertTrue(theme.resolveAttribute(android.R.attr.windowBackground, value, true))
            assertEquals(R.drawable.launch_background, value.resourceId)
        }
    }
}
