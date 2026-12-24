package dev.openrplayer.mobile.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import dev.openrplayer.mobile.player.PlayerActions
import dev.openrplayer.mobile.player.PlayerState
import dev.openrplayer.mobile.player.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class UiTests {

    @get:Rule
    val rule = createComposeRule()

    private class RecordingActions : PlayerActions {
        val skips = mutableListOf<Double>()
        val seeks = mutableListOf<Double>()
        var togglePauseCalls = 0
        var closeCalls = 0
        val controlsShownHistory = mutableListOf<Boolean>()
        override var brightness: Float = 0.5f
        override var volume: Float = 0.5f

        override fun togglePause() {
            togglePauseCalls++
        }

        override fun seekTo(seconds: Double) {
            seeks.add(seconds)
        }

        override fun skip(seconds: Double) {
            skips.add(seconds)
        }

        override fun setSpeed(speed: Double) = Unit
        override fun selectAudio(id: Int) = Unit
        override fun selectSubtitle(id: Int?) = Unit
        override fun pickSubtitle() = Unit
        override fun setFilled(filled: Boolean) = Unit
        override fun enterPip() = Unit
        override fun rotate() = Unit
        override fun controlsShown(shown: Boolean) {
            controlsShownHistory.add(shown)
        }

        override fun retry() = Unit
        override fun close() {
            closeCalls++
        }
    }

    @Test
    fun doubleTapZones_triggerSkipBackPauseAndSkipForward() {
        val actions = RecordingActions()
        val state = PlayerState(
            title = "Sample.mkv",
            status = Status.Ready,
            paused = true,
            position = 100.0,
            duration = 600.0,
        )
        rule.setContent {
            OpenRPlayerTheme {
                PlayerScreen(state = state, actions = actions, inPip = false, video = {})
            }
        }

        val surface = rule.onNodeWithTag("player_gesture_surface")
        surface.performTouchInput { doubleClick(Offset(width * 0.15f, height * 0.5f)) }
        // Double-tap above the center Play/Pause button so the gesture canvas receives the double-tap.
        surface.performTouchInput { doubleClick(Offset(width * 0.50f, height * 0.30f)) }
        surface.performTouchInput { doubleClick(Offset(width * 0.85f, height * 0.5f)) }

        rule.runOnIdle {
            assertEquals(listOf(-10.0, 10.0), actions.skips)
            assertEquals(1, actions.togglePauseCalls)
        }
    }

    @Test
    fun lockBlocksGesturesAndShowsUnlockButton() {
        val actions = RecordingActions()
        val state = PlayerState(
            title = "Sample.mkv",
            status = Status.Ready,
            paused = true,
            position = 100.0,
            duration = 600.0,
        )
        rule.setContent {
            OpenRPlayerTheme {
                PlayerScreen(state = state, actions = actions, inPip = false, video = {})
            }
        }

        rule.onNodeWithTag("lock_button").performClick()
        rule.onNodeWithTag("unlock_button").assertIsDisplayed()

        rule.onNodeWithTag("player_gesture_surface").performTouchInput {
            doubleClick(Offset(width * 0.15f, height * 0.5f))
            doubleClick(Offset(width * 0.50f, height * 0.5f))
            doubleClick(Offset(width * 0.85f, height * 0.5f))
        }

        rule.runOnIdle {
            assertTrue(actions.skips.isEmpty())
            assertEquals(0, actions.togglePauseCalls)
        }
    }

    @Test
    fun scrubber_callsSeekToOnceOnRelease() {
        val actions = RecordingActions()
        val state = PlayerState(
            title = "Sample.mkv",
            status = Status.Ready,
            paused = true,
            position = 100.0,
            duration = 600.0,
        )
        rule.setContent {
            OpenRPlayerTheme {
                PlayerScreen(state = state, actions = actions, inPip = false, video = {})
            }
        }

        rule.onNodeWithTag("player_scrubber").performTouchInput {
            swipe(
                start = Offset(width * 0.2f, height * 0.5f),
                end = Offset(width * 0.7f, height * 0.5f),
                durationMillis = 250,
            )
        }

        rule.runOnIdle {
            assertEquals(1, actions.seeks.size)
            assertTrue("Expected seek near 70% of 600s, got ${actions.seeks.first()}", actions.seeks.first() in 380.0..450.0)
        }
    }

    @Test
    fun openUrlDialog_showsInlineErrorWhenRefused() {
        rule.setContent {
            OpenRPlayerTheme {
                HomeScreen(
                    recent = emptyList(),
                    onOpenFile = {},
                    onOpenUrl = { false },
                    onPlay = {},
                    onRemove = {},
                    onClearHistory = {},
                )
            }
        }

        rule.onNodeWithTag("open_url_button").performClick()
        rule.onNodeWithTag("url_input").performTextInput("edl://bad")
        rule.onNodeWithTag("url_submit").performClick()
        rule.onNodeWithTag("url_error").assertIsDisplayed()
        rule.onNodeWithText("Enter a valid http:// or https:// video URL.").assertIsDisplayed()
    }

    @Test
    fun overlay_staysVisibleWhilePaused() {
        val actions = RecordingActions()
        val state = PlayerState(
            title = "Sample.mkv",
            status = Status.Ready,
            paused = true,
            position = 60.0,
            duration = 600.0,
        )
        rule.mainClock.autoAdvance = false
        rule.setContent {
            OpenRPlayerTheme {
                PlayerScreen(state = state, actions = actions, inPip = false, video = {})
            }
        }

        rule.mainClock.advanceTimeBy(4_000L)
        rule.waitForIdle()
        rule.onNodeWithTag("player_top_bar").assertIsDisplayed()
        rule.onNodeWithTag("player_bottom_bar").assertIsDisplayed()
    }
}
