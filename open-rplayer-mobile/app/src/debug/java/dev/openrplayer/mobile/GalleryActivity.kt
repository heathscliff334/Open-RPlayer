package dev.openrplayer.mobile

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.openrplayer.mobile.player.PlayerActions
import dev.openrplayer.mobile.player.PlayerState
import dev.openrplayer.mobile.player.RecentVideo
import dev.openrplayer.mobile.player.Status
import dev.openrplayer.mobile.player.Track
import dev.openrplayer.mobile.ui.HomeScreen
import dev.openrplayer.mobile.ui.OpenRPlayerTheme
import dev.openrplayer.mobile.ui.PlayerScreenContent
import dev.openrplayer.mobile.ui.SheetSection
import kotlin.math.abs

/** Debug-only screen gallery: `am start -n com.laurenscodes.open_rplayer/dev.openrplayer.mobile.GalleryActivity --es screen <name>`. */
class GalleryActivity : ComponentActivity() {
    private var currentScreen by mutableStateOf("home")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        applyScreen(intent?.getStringExtra("screen") ?: "home")
        setContent {
            OpenRPlayerTheme {
                GalleryHost(
                    screen = currentScreen,
                    onToggleOrientation = { toggleOrientation() },
                    onClose = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyScreen(intent.getStringExtra("screen") ?: "home")
    }

    private fun applyScreen(screen: String) {
        currentScreen = screen
        val isLandscape = screen in setOf("player", "error", "loading", "locked", "ended", "live")
        requestedOrientation = when (screen) {
            "home", "home-empty", "player-portrait", "sheet" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isLandscape || screen == "player-portrait" || screen == "sheet") {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun toggleOrientation() {
        requestedOrientation = if (resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        ) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
}

@Composable
private fun GalleryHost(
    screen: String,
    onToggleOrientation: () -> Unit,
    onClose: () -> Unit,
) {
    when (screen) {
        "home" -> {
            var items by remember(screen) { mutableStateOf(sampleRecentVideos()) }
            HomeScreen(
                recent = items,
                onOpenFile = {},
                onOpenUrl = { url -> url.startsWith("http://") || url.startsWith("https://") },
                onPlay = {},
                onRemove = { removed -> items = items.filterNot { it.uri == removed.uri } },
                onClearHistory = { items = emptyList() },
            )
        }
        "home-empty" -> {
            HomeScreen(
                recent = emptyList(),
                onOpenFile = {},
                onOpenUrl = { url -> url.startsWith("http://") || url.startsWith("https://") },
                onPlay = {},
                onRemove = {},
                onClearHistory = {},
            )
        }
        else -> {
            val initialState = remember(screen) { samplePlayerState(screen) }
            var state by remember(screen) { mutableStateOf(initialState) }
            var brightness by remember(screen) { mutableFloatStateOf(0.55f) }
            var volume by remember(screen) { mutableFloatStateOf(0.75f) }
            val actions = remember(screen) {
                object : PlayerActions {
                    override fun togglePause() {
                        state = state.copy(paused = !state.paused)
                    }

                    override fun seekTo(seconds: Double) {
                        val max = state.duration
                        val target = if (max > 0.0) seconds.coerceIn(0.0, max) else 0.0
                        state = state.copy(
                            position = target,
                            buffered = maxOf(state.buffered, target),
                            status = if (state.status == Status.Ended) Status.Ready else state.status,
                        )
                    }

                    override fun skip(seconds: Double) {
                        seekTo(state.position + seconds)
                    }

                    override fun setSpeed(speed: Double) {
                        state = state.copy(speed = speed)
                    }

                    override fun selectAudio(id: Int) {
                        state = state.copy(
                            audioTracks = state.audioTracks.map { it.copy(selected = it.id == id) },
                        )
                    }

                    override fun selectSubtitle(id: Int?) {
                        state = state.copy(
                            subtitleTracks = state.subtitleTracks.map { it.copy(selected = id != null && it.id == id) },
                        )
                    }

                    override fun pickSubtitle() = Unit

                    override fun setFilled(filled: Boolean) {
                        state = state.copy(filled = filled)
                    }

                    override var brightness: Float
                        get() = brightness
                        set(value) {
                            brightness = value.coerceIn(0f, 1f)
                        }

                    override var volume: Float
                        get() = volume
                        set(value) {
                            volume = value.coerceIn(0f, 1f)
                        }

                    override fun enterPip() = Unit
                    override fun rotate() = onToggleOrientation()
                    override fun controlsShown(shown: Boolean) = Unit
                    override fun retry() {
                        state = samplePlayerState("player")
                    }

                    override fun close() = onClose()
                }
            }

            PlayerScreenContent(
                state = state,
                actions = actions,
                inPip = false,
                initialSheetSection = if (screen == "sheet") SheetSection.Speed else null,
                initialLocked = screen == "locked",
                video = { modifier -> FakeAlpineLandscapeVideo(modifier = modifier, dusk = screen == "sheet") },
            )
        }
    }
}

private fun sampleRecentVideos(): List<RecentVideo> {
    val now = System.currentTimeMillis()
    val hour = 3_600_000L
    val day = 24 * hour
    return listOf(
        RecentVideo(
            uri = "content://gallery/alpine",
            title = "Alpine_Horizon_4K.mkv",
            position = 105.0,
            duration = 634.0,
            openedAt = now - 15 * 60_000L,
            detail = "4K HDR · MKV",
            thumbnail = null,
        ),
        RecentVideo(
            uri = "content://gallery/tokyo",
            title = "Tokyo_Night_Walk.mp4",
            position = 420.0,
            duration = 1104.0,
            openedAt = now - 2 * day,
            detail = "1080p · MP4",
            thumbnail = null,
        ),
        RecentVideo(
            uri = "content://gallery/indie",
            title = "Indie_Short_Film.mkv",
            position = 1980.0,
            duration = 4325.0,
            openedAt = now - 5 * day,
            detail = "4K · SRT",
            thumbnail = null,
        ),
        RecentVideo(
            uri = "content://gallery/keynote",
            title = "Conference_Keynote.webm",
            position = null,
            duration = 2050.0,
            openedAt = now - 9 * day,
            detail = "1080p · WebM",
            thumbnail = null,
        ),
    )
}

private fun samplePlayerState(screen: String): PlayerState {
    val audio = listOf(
        Track(id = 1, label = "English", detail = "5.1 AC3", selected = true),
        Track(id = 2, label = "Original", detail = "Stereo AAC", selected = false),
    )
    val subs = listOf(
        Track(id = 1, label = "English", detail = "[SRT]", selected = true),
        Track(id = 2, label = "Indonesian", detail = "[ASS]", selected = false),
    )
    val base = PlayerState(
        title = "Alpine_Horizon_4K.mkv",
        status = Status.Ready,
        paused = true,
        position = 105.0,
        duration = 634.0,
        buffered = 340.0,
        speed = 1.0,
        audioTracks = audio,
        subtitleTracks = subs,
        badge = "HDR · 10-bit",
    )
    return when (screen) {
        "loading" -> base.copy(status = Status.Loading, paused = false)
        "error" -> base.copy(
            status = Status.Error,
            error = "The stream could not be reached. Check your connection or try another address.",
        )
        "ended" -> base.copy(status = Status.Ended, position = 634.0, paused = true)
        "locked" -> base.copy(paused = false)
        "live" -> base.copy(title = "Alpine_Live_Cam", duration = 0.0, position = 42.0, badge = "1080p")
        "sheet" -> base.copy(paused = true)
        else -> base
    }
}

@Composable
private fun FakeAlpineLandscapeVideo(
    modifier: Modifier = Modifier,
    dusk: Boolean = false,
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val skyColors = if (dusk) {
            listOf(
                androidx.compose.ui.graphics.Color(0xFF1A1E2B),
                androidx.compose.ui.graphics.Color(0xFF3E313D),
                androidx.compose.ui.graphics.Color(0xFF5A372B),
            )
        } else {
            listOf(
                androidx.compose.ui.graphics.Color(0xFF42627C),
                androidx.compose.ui.graphics.Color(0xFF8CA5B5),
                androidx.compose.ui.graphics.Color(0xFFE7D3B0),
            )
        }
        drawRect(
            brush = Brush.verticalGradient(
                colors = skyColors,
                startY = 0f,
                endY = h * 0.65f,
            ),
        )
        // Warm sun glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = if (dusk) {
                    listOf(
                        androidx.compose.ui.graphics.Color(0xFFD97736),
                        androidx.compose.ui.graphics.Color(0x40A85020),
                        androidx.compose.ui.graphics.Color.Transparent,
                    )
                } else {
                    listOf(
                        androidx.compose.ui.graphics.Color(0xFFFFF4D1),
                        androidx.compose.ui.graphics.Color(0x66F8D290),
                        androidx.compose.ui.graphics.Color.Transparent,
                    )
                },
                center = Offset(w * 0.72f, h * 0.30f),
                radius = minOf(w, h) * 0.36f,
            ),
            radius = minOf(w, h) * 0.36f,
            center = Offset(w * 0.72f, h * 0.30f),
        )
        if (dusk) {
            drawCircle(
                color = androidx.compose.ui.graphics.Color(0xFF9C633A),
                radius = minOf(w, h) * 0.11f,
                center = Offset(w * 0.52f, h * 0.23f),
            )
        }

        // Far peaks
        val farPeaks = Path().apply {
            moveTo(0f, h * 0.68f)
            lineTo(w * 0.14f, h * 0.42f)
            lineTo(w * 0.26f, h * 0.50f)
            lineTo(w * 0.42f, h * 0.24f)
            lineTo(w * 0.56f, h * 0.44f)
            lineTo(w * 0.70f, h * 0.28f)
            lineTo(w * 0.84f, h * 0.42f)
            lineTo(w, h * 0.31f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            farPeaks,
            color = if (dusk) androidx.compose.ui.graphics.Color(0xFF231F24)
            else androidx.compose.ui.graphics.Color(0xFF5D6B76),
        )

        // Snow/sunlit highlights on peaks
        if (!dusk) {
            val highlight = Path().apply {
                moveTo(w * 0.42f, h * 0.24f)
                lineTo(w * 0.47f, h * 0.34f)
                lineTo(w * 0.41f, h * 0.33f)
                close()
            }
            drawPath(highlight, color = androidx.compose.ui.graphics.Color(0xCCEFE4CF))
            val highlight2 = Path().apply {
                moveTo(w * 0.70f, h * 0.28f)
                lineTo(w * 0.76f, h * 0.39f)
                lineTo(w * 0.68f, h * 0.36f)
                close()
            }
            drawPath(highlight2, color = androidx.compose.ui.graphics.Color(0xCCF3E6CE))
        }

        // Mid valley slope
        val midSlope = Path().apply {
            moveTo(0f, h * 0.56f)
            lineTo(w * 0.32f, h * 0.74f)
            lineTo(w * 0.68f, h * 0.58f)
            lineTo(w, h * 0.72f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            midSlope,
            brush = Brush.verticalGradient(
                colors = if (dusk) {
                    listOf(
                        androidx.compose.ui.graphics.Color(0xFF1A1617),
                        androidx.compose.ui.graphics.Color(0xFF100E0F),
                    )
                } else {
                    listOf(
                        androidx.compose.ui.graphics.Color(0xFF5A6D3A),
                        androidx.compose.ui.graphics.Color(0xFF28371E),
                    )
                },
                startY = h * 0.55f,
                endY = h,
            ),
        )

        // Foreground ridge
        val nearRidge = Path().apply {
            moveTo(0f, h * 0.74f)
            lineTo(w * 0.28f, h * 0.64f)
            lineTo(w * 0.56f, h * 0.80f)
            lineTo(w * 0.85f, h * 0.66f)
            lineTo(w, h * 0.76f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            nearRidge,
            color = if (dusk) androidx.compose.ui.graphics.Color(0xFF141112)
            else androidx.compose.ui.graphics.Color(0xFF24311B),
        )

        // Simple evergreen silhouettes along the ridge
        if (!dusk) {
            val treeColor = androidx.compose.ui.graphics.Color(0xFF1A2515)
            val positions = listOf(0.06f, 0.12f, 0.19f, 0.24f, 0.34f, 0.64f, 0.78f, 0.88f, 0.94f)
            positions.forEachIndexed { idx, fx ->
                val tx = w * fx
                val baseY = h * (0.76f + abs(fx - 0.5f) * -0.10f)
                val treeH = h * (0.14f + (idx % 3) * 0.04f)
                val treeW = treeH * 0.36f
                val pine = Path().apply {
                    moveTo(tx, baseY - treeH)
                    lineTo(tx - treeW, baseY)
                    lineTo(tx + treeW, baseY)
                    close()
                }
                drawPath(pine, color = treeColor)
            }
        }
    }
}
