package com.armageddon.yonetici

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.armageddon.yonetici.ui.*
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "tr-w393dp-h851dp-xhdpi", application = App::class)
class ReleaseHistoryScreenTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as App

    @Test fun notesShowOnceAfterIdleAndPersistDismissal() {
        assumeTrue(BuildConfig.TEST_CHANNEL && BuildConfig.VERSION_CODE == 12)
        val prefs = app.getSharedPreferences("release_history", 0)
        prefs.edit().putInt("last_seen_code", 11).commit()
        val vm = Vm(app)
        val idle = mutableStateOf(false)
        rule.setContent { ArmageddonTheme(true) { Box(Modifier.fillMaxSize()) { WhatsNew(vm, idle.value) } } }
        rule.onNodeWithText("Neler yeni?").assertDoesNotExist()
        rule.runOnIdle { idle.value = true }
        rule.onNodeWithText("Neler yeni?").assertExists()
        rule.onNodeWithText("v1.3.3-test.3").assertExists()
        rule.onNodeWithText(app.getString(R.string.ok)).performClick()
        rule.onNodeWithText("Neler yeni?").assertDoesNotExist()
        rule.runOnIdle { assertEquals(12, prefs.getInt("last_seen_code", 0)); idle.value = false }
        rule.runOnIdle { idle.value = true }
        rule.onNodeWithText("Neler yeni?").assertDoesNotExist()
    }

    @Test fun historyCanBeOpenedAgainWithBothTestReleases() {
        assumeTrue(BuildConfig.TEST_CHANNEL && BuildConfig.VERSION_CODE == 12)
        rule.setContent { ArmageddonTheme(true) { ReleaseHistoryBox({}) } }
        rule.onNodeWithText("Sürüm geçmişi").assertExists()
        rule.onNodeWithText("v1.3.3-test.3").assertExists()
        rule.onNodeWithText("v1.3.3-test.2").performScrollTo().assertExists()
    }
}
