package com.armageddon.yonetici

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.armageddon.yonetici.data.MAX_PLAYER_SUBTITLE_BYTES
import com.armageddon.yonetici.data.PlayerOptions
import com.armageddon.yonetici.data.playerSeekTarget
import com.armageddon.yonetici.data.readPlayerSubtitle
import com.armageddon.yonetici.data.shiftPlayerSubtitle
import com.armageddon.yonetici.data.validatePlayerSubtitleText
import com.armageddon.yonetici.ui.*
import java.io.ByteArrayInputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class PlayerOptionsTest {
    @Test fun invalidOptionsAreNormalized() {
        val o = PlayerOptions(seekSeconds = -1, subtitleSize = 999, subtitleColor = 100).normalized()
        assertEquals(10, o.seekSeconds); assertEquals(100, o.subtitleSize); assertEquals(2, o.subtitleColor)
    }
    @Test fun seekTargetsStayInsideKnownMedia() {
        assertNull(playerSeekTarget(1, 500, 0)); assertEquals(0L, playerSeekTarget(100, -1000, 5000))
        assertEquals(5000L, playerSeekTarget(4000, 1500, 5000))
        assertEquals(Long.MAX_VALUE, playerSeekTarget(Long.MAX_VALUE - 1, Long.MAX_VALUE, Long.MAX_VALUE))
    }
    @Test fun subtitleReaderBoundsUntrustedStreams() {
        assertArrayEquals(byteArrayOf(1, 2), readPlayerSubtitle(ByteArrayInputStream(byteArrayOf(1, 2))))
        try { readPlayerSubtitle(ByteArrayInputStream(ByteArray(MAX_PLAYER_SUBTITLE_BYTES + 1))); fail("oversize subtitle accepted") }
        catch (_: IllegalArgumentException) { }
        try { readPlayerSubtitle(ByteArrayInputStream(ByteArray(0))); fail("empty subtitle accepted") }
        catch (_: IllegalArgumentException) { }
    }
    @Test fun importedSrtCanMoveBeforeAndAfterZero() {
        val s = "1\r\n00:00:00,100 --> 00:00:00,400\r\nold\r\n\r\n2\r\n00:00:00,500 --> 00:00:02,000\r\nMerhaba 01:02:03,456\r\n"
        val earlier = shiftPlayerSubtitle(s, "srt", -1000)
        assertFalse(earlier.contains("old"))
        assertTrue(earlier.contains("00:00:00,000 --> 00:00:01,000"))
        assertTrue(earlier.contains("Merhaba 01:02:03,456")) // never rewrite text itself
        val later = shiftPlayerSubtitle(s, "srt", 500)
        assertTrue(later.contains("00:00:00,600 --> 00:00:00,900"))
        assertTrue(later.contains("00:00:01,000 --> 00:00:02,500"))
    }
    @Test fun vttPreservesHeaderCueIdAndSettings() {
        val v = "WEBVTT\n\nNOTE do not edit\n00:00.100 --> 00:02.000\n\ncaption-1\n00:01.100 --> 00:03.000 align:start\nhello\n"
        val shifted = shiftPlayerSubtitle(v, "vtt", 500)
        assertTrue(shifted.startsWith("WEBVTT"))
        assertTrue(shifted.contains("NOTE do not edit\n00:00.100 --> 00:02.000"))
        assertTrue(shifted.contains("caption-1\n00:00:01.600 --> 00:00:03.500 align:start"))
    }
    @Test fun hostileSubtitleTextIsRejectedBeforeParsing() {
        for (s in listOf("a\n".repeat(120_000), "x".repeat(128_001))) {
            try { validatePlayerSubtitleText(s); fail("oversize subtitle structure accepted") }
            catch (_: IllegalArgumentException) { }
        }
    }
    @Test fun invalidSubtitleTimingIsRejected() {
        try { shiftPlayerSubtitle("not a subtitle", "srt", 500); fail("malformed subtitle accepted") }
        catch (_: IllegalArgumentException) { }
        try { shiftPlayerSubtitle("1\n00:00:10,000 --> 00:00:09,000\nwrong", "srt", 0); fail("backward cue accepted") }
        catch (_: IllegalArgumentException) { }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@Config(sdk = [35], qualifiers = "tr-w360dp-h740dp-xhdpi", application = App::class)
class PlayerControlsTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private fun label(id: Int, vararg args: Any) = app.getString(id, *args)
    private fun state() = PlayState().apply {
        names = listOf("sample.mp4", "next.mp4")
        name = names.first(); duration = 120_000; position = 20_000; loading = false; playing = false
    }
    private fun actions(seek: (Long) -> Unit = {}, toggle: () -> Unit = {}, repeat: (Int) -> Unit = {}, save: (PlayerOptions) -> Unit = {},
                        external: (() -> Unit)? = null) =
        PlayAct(toggle, seek, {}, {}, {}, {}, {}, {}, {}, {}, {}, null, external = external, saveOptions = save, repeat = repeat)
    private val remoteMode = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }
    private fun show(st: PlayState, act: PlayAct, tv: Boolean = false, settleSeek: (suspend () -> Unit)? = null) = rule.setContent {
        val mode = if (tv) remoteMode else LocalInputModeManager.current
        ArmageddonTheme(true) { CompositionLocalProvider(LocalTv provides tv, LocalInputModeManager provides mode) {
            Box(Modifier.fillMaxSize()) { if (settleSeek == null) VideoControls(st, act, null) else VideoControls(st, act, null, settleSeek = settleSeek) }
        } }
    }
    private fun waitForMain(condition: () -> Boolean) = rule.waitUntil(8000) {
        org.robolectric.shadows.ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
        condition()
    }
    @Test fun unlockedSeekExecutesThroughProductionDebounce() {
        val st = state(); val seeks = CopyOnWriteArrayList<Long>()
        show(st, actions(seek = { seeks += it }))
        rule.onNodeWithContentDescription(label(R.string.player_seek_forward, 10)).performClick()
        waitForMain { seeks.isNotEmpty() }
        rule.runOnIdle { assertEquals("ordinary unlocked seek must run once", listOf(30_000L), seeks.toList()) }
    }
    @Test fun seekAndLockCancelsPendingActionAndKeepsUnlockVisibleOnError() {
        val st = state()
        val seeks = CopyOnWriteArrayList<Long>(); var toggles = 0
        val waiting = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        // Hold the real LaunchedEffect at its debounce boundary until the lock has actually engaged.
        show(st, actions(seek = { seeks += it }, toggle = { toggles++ }), settleSeek = { waiting.incrementAndGet(); gate.await() })
        rule.onNodeWithContentDescription(label(R.string.player_seek_forward, 10)).performClick()
        waitForMain { waiting.get() == 1 }
        rule.onNodeWithContentDescription(label(R.string.lock_screen)).performClick()
        rule.runOnIdle { assertTrue("lock must engage while a real pending seek exists", st.locked) }
        gate.complete(Unit)
        rule.mainClock.advanceTimeBy(600)
        org.robolectric.shadows.ShadowLooper.idleMainLooper(600, TimeUnit.MILLISECONDS)
        rule.runOnIdle { assertTrue(st.locked); assertTrue("locked pending action must be discarded", seeks.isEmpty()); st.error = true }
        rule.onNodeWithContentDescription(label(R.string.unlock_screen)).assertIsDisplayed()
        rule.onNodeWithText(label(R.string.player_controls_locked)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_more)).assertDoesNotExist()
        rule.onNodeWithContentDescription(label(R.string.play)).assertDoesNotExist()
        rule.onNodeWithText(label(R.string.try_again)).assertDoesNotExist()
        rule.onNodeWithContentDescription(label(R.string.unlock_screen)).performClick()
        rule.waitForIdle()
        rule.runOnIdle { assertFalse(st.locked); assertEquals(0, toggles); assertTrue(seeks.isEmpty()) }
        rule.onNodeWithText(label(R.string.try_again)).assertExists()
    }
    @Test @Config(qualifiers = "tr-w960dp-h540dp-land-television-xhdpi") fun lockedTvHardwareControlsAreIgnoredAndOkUnlocks() {
        val st = state(); var toggles = 0; val seeks = mutableListOf<Long>()
        show(st, actions({ seeks += it }, { toggles++ }), true)
        rule.onNodeWithContentDescription(label(R.string.lock_screen)).performClick()
        val unlock = rule.onNodeWithContentDescription(label(R.string.unlock_screen))
        unlock.assertExists()
        // Use the same keyboard input mode as the existing TV UI tests and prove focus is real.
        rule.mainClock.advanceTimeBy(600)
        unlock.assertIsFocused()
        rule.onRoot().performKeyInput { pressKey(Key.MediaFastForward); pressKey(Key.MediaPlayPause); pressKey(Key.MediaNext) }
        rule.mainClock.advanceTimeBy(500)
        rule.runOnIdle { assertTrue("hardware commands must not unlock", st.locked); assertEquals(0, toggles); assertTrue(seeks.isEmpty()) }
        rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        rule.runOnIdle { assertFalse("focused D-pad OK must unlock", st.locked); assertEquals("unlock must not play/pause", 0, toggles) }
    }
    @Test fun moreMenuAllowsChangingSeekAndRepeat() {
        val st = state(); var saved: PlayerOptions? = null; var chosen = -1
        show(st, actions(repeat = { chosen = it }, save = { saved = it }))
        rule.onNodeWithContentDescription(label(R.string.player_more)).performClick()
        rule.onNodeWithText(label(R.string.player_seek_interval)).performClick()
        rule.onNodeWithText(label(R.string.player_seconds, 15)).performClick()
        rule.runOnIdle { assertEquals(15, st.options.seekSeconds); assertEquals(15, saved?.seekSeconds) }
        rule.onNodeWithContentDescription(label(R.string.player_more)).performClick()
        rule.onNodeWithText(label(R.string.player_repeat)).performClick()
        rule.onNodeWithText(label(R.string.player_repeat_one)).performClick()
        rule.runOnIdle { assertEquals(1, st.repeatMode); assertEquals(1, chosen) }
    }
    @Test fun compactPortraitChromeKeepsPrimaryControlsVisible() {
        val st = state().apply { buffered = 64_000 }
        show(st, actions())
        for (id in listOf(R.string.back, R.string.lock_screen, R.string.player_more, R.string.play,
            R.string.previous, R.string.next, R.string.speed, R.string.player_progress)) {
            rule.onNodeWithContentDescription(label(id)).assertIsDisplayed()
        }
        rule.onNodeWithContentDescription(label(R.string.player_seek_forward, 10)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_seek_back, 10)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_more)).performClick()
        rule.onNodeWithText(label(R.string.player_section_playback)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.play)).assertDoesNotExist()
        rule.onNodeWithContentDescription(label(R.string.player_close_panel)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_close_panel)).performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(label(R.string.player_close_panel)).assertDoesNotExist()
        rule.onNodeWithContentDescription(label(R.string.play)).assertIsDisplayed()
    }
    @Test @Config(qualifiers = "tr-w640dp-h320dp-land-xhdpi") fun compactLandscapeDockPreservesSeekAndOverflow() {
        val st = state()
        show(st, actions())
        rule.onNodeWithContentDescription(label(R.string.lock_screen)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_progress)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.play)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_seek_forward, 10)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_seek_back, 10)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_more)).performClick()
        rule.onNodeWithText(label(R.string.speed)).assertIsDisplayed()
    }
    @Test @Config(qualifiers = "tr-w960dp-h540dp-land-television-xhdpi") fun tvDockKeepsPlayFocusedAndSeekAccessible() {
        show(state(), actions(), true)
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithContentDescription(label(R.string.play)).assertIsDisplayed().assertIsFocused()
        rule.onNodeWithContentDescription(label(R.string.player_seek_forward, 10)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_seek_back, 10)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_progress)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_more)).assertIsDisplayed()
    }
    @Test @Config(qualifiers = "tr-w640dp-h320dp-land-xhdpi") fun compactAudioChromeKeepsTransportAndProgressReachable() {
        val st = state().apply { audioOnly = true; name = "recording.mp3" }
        rule.setContent { ArmageddonTheme(true) { Box(Modifier.fillMaxSize()) { AudioControls(st, actions()) } } }
        rule.onNodeWithContentDescription(label(R.string.player_more)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_progress)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.play)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_seek_forward, 10)).assertIsDisplayed()
        rule.onNodeWithContentDescription(label(R.string.player_seek_back, 10)).assertIsDisplayed()
    }
    @Test fun secureLikeErrorStateNeverOffersExternalWhenUnavailable() {
        val st = state().apply { error = true }
        show(st, actions())
        rule.onNodeWithText(label(R.string.try_again)).assertExists()
        rule.onNodeWithText(label(R.string.player_other_app)).assertDoesNotExist()
        rule.onNodeWithText(label(R.string.open_in_play)).assertDoesNotExist()
    }
    @Test fun videoDecoderErrorShowsDiagnosticAndRetry() {
        val st = state().apply { error = true; errorCode = "ERROR_CODE_DECODER_INIT_FAILED" }
        show(st, actions())
        rule.onNodeWithText(label(R.string.player_error_decoder)).assertExists()
        rule.onNodeWithText("ERROR_CODE_DECODER_INIT_FAILED").assertExists()
        rule.onNodeWithText(label(R.string.try_again)).assertExists()
    }
    @Test fun externalIntentOnlyGrantsReadAccess() {
        val uri = Uri.parse("content://com.armageddon.yonetici.files/internal/sample.mp4")
        val view = playerExternalIntent(uri, "sample.mp4")
        assertEquals(Intent.ACTION_VIEW, view.action); assertEquals("video/mp4", view.type); assertEquals(uri, view.data)
        assertEquals(uri, view.clipData?.getItemAt(0)?.uri); assertTrue(view.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertFalse(view.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
    }
    @Test fun generalOptionsPersistAcrossInstances() {
        val value = PlayerOptions(15, false, false, true, 125, 1)
        PlayerOptions.save(app, value)
        assertEquals(value, PlayerOptions.load(app))
    }
}
