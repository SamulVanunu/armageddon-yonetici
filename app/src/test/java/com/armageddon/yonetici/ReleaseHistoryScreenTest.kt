package com.armageddon.yonetici

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import android.os.Environment
import org.junit.Before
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
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@Config(sdk = [35], qualifiers = "tr-w393dp-h851dp-xhdpi", application = App::class)
class ReleaseHistoryScreenTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as App

    @Before fun setup() {
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.AppOpsManager::class.java))
            .setMode("android:manage_external_storage", android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_ALLOWED)
        org.robolectric.shadows.ShadowEnvironment.addExternalDir("ext")
        val root = Environment.getExternalStorageDirectory()
        root.mkdirs()
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.os.storage.StorageManager::class.java))
            .addStorageVolume(org.robolectric.shadows.StorageVolumeBuilder("0", root, "Dahili",
                android.os.Process.myUserHandle(), Environment.MEDIA_MOUNTED).setIsPrimary(true).build())
        org.robolectric.Shadows.shadowOf(app.packageManager).setPackagesForUid(android.os.Process.myUid(), app.packageName)
    }

    @Test fun notesShowOnceAfterIdleAndPersistDismissal() {
        assumeTrue(if (BuildConfig.TEST_CHANNEL) BuildConfig.VERSION_CODE in listOf(12, 13) else BuildConfig.VERSION_CODE == 10)
        val prefs = app.getSharedPreferences("release_history", 0)
        prefs.edit().putInt("last_seen_code", BuildConfig.VERSION_CODE - 1).commit()
        val vm = Vm(app)
        val idle = mutableStateOf(false)
        rule.setContent { ArmageddonTheme(true) { Box(Modifier.fillMaxSize()) { WhatsNew(vm, idle.value) } } }
        rule.onNodeWithText("Neler yeni?").assertDoesNotExist()
        rule.runOnIdle { idle.value = true }
        rule.onNodeWithText("Neler yeni?").assertExists()
        rule.onNodeWithText("v" + BuildConfig.VERSION_NAME).assertExists()
        rule.onNodeWithText(app.getString(R.string.ok)).performClick()
        rule.onNodeWithText("Neler yeni?").assertDoesNotExist()
        rule.runOnIdle { assertEquals(BuildConfig.VERSION_CODE, prefs.getInt("last_seen_code", 0)); idle.value = false }
        rule.runOnIdle { idle.value = true }
        rule.onNodeWithText("Neler yeni?").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "tr-w960dp-h540dp-land-television-xhdpi")
    fun tvNotesStayInTheSameFocusTreeAndCanBeDismissed() {
        assumeTrue(if (BuildConfig.TEST_CHANNEL) BuildConfig.VERSION_CODE in listOf(12, 13) else BuildConfig.VERSION_CODE == 10)
        val prefs = app.getSharedPreferences("release_history", 0)
        prefs.edit().putInt("last_seen_code", BuildConfig.VERSION_CODE - 1).commit()
        val vm = Vm(app)
        val remoteMode = object : androidx.compose.ui.input.InputModeManager {
            override val inputMode = androidx.compose.ui.input.InputMode.Keyboard
            override fun requestInputMode(inputMode: androidx.compose.ui.input.InputMode) = true
        }
        rule.setContent {
            CompositionLocalProvider(LocalTv provides true, androidx.compose.ui.platform.LocalInputModeManager provides remoteMode) {
                ArmageddonTheme(true) { Box(Modifier.fillMaxSize()) { WhatsNew(vm, true) } }
            }
        }
        rule.onNodeWithText("Neler yeni?").assertExists()
        rule.onRoot().assertExists()
        // Scroll to the end, then move focus to the confirmation control with remote arrows.
        val okText = app.getString(R.string.ok)
        val isOkFocused = isFocused() and (hasText(okText) or hasAnyDescendant(hasText(okText)))
        rule.waitUntil(8000) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS)
            rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        repeat(24) {
            if (rule.onAllNodes(isOkFocused).fetchSemanticsNodes().isEmpty()) {
                rule.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionDown) }
                rule.waitForIdle()
            }
        }
        rule.onNode(isOkFocused).assertExists()
        rule.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionCenter) }
        rule.waitForIdle()
        rule.onNodeWithText("Neler yeni?").assertDoesNotExist()
        rule.runOnIdle { assertEquals(BuildConfig.VERSION_CODE, prefs.getInt("last_seen_code", 0)) }
    }

    @Test fun historyCanBeOpenedAgainWithOwnChannelReleases() {
        assumeTrue(if (BuildConfig.TEST_CHANNEL) BuildConfig.VERSION_CODE in listOf(12, 13) else BuildConfig.VERSION_CODE == 10)
        rule.setContent { ArmageddonTheme(true) { ReleaseHistoryBox({}) } }
        rule.onNodeWithText("Sürüm geçmişi").assertExists()
        rule.onNodeWithText("v" + BuildConfig.VERSION_NAME).assertExists()
        if (BuildConfig.TEST_CHANNEL) {
            rule.onNodeWithText("v1.3.3-test.3").performScrollTo().assertExists()
            rule.onNodeWithText("v1.3.3-test.2").performScrollTo().assertExists()
        } else {
            rule.onNodeWithText("v1.3.2").performScrollTo().assertExists()
            rule.onNodeWithText("v1.3.1").performScrollTo().assertExists()
            rule.onNodeWithText("v1.3.0").performScrollTo().assertExists()
            rule.onNodeWithText("v1.2.0").performScrollTo().assertExists()
            rule.onNodeWithText("v1.3.3-test.3").assertDoesNotExist()
        }
    }
}
