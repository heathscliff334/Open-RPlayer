package dev.openrplayer.mobile

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Rational
import android.util.Size
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import dev.openrplayer.mobile.player.HistoryStore
import dev.openrplayer.mobile.player.MpvPlayer
import dev.openrplayer.mobile.player.PlayerActions
import dev.openrplayer.mobile.player.PlayerState
import dev.openrplayer.mobile.player.Status
import dev.openrplayer.mobile.player.webUri
import dev.openrplayer.mobile.ui.OpenRPlayerTheme
import dev.openrplayer.mobile.ui.PlayerScreen
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val ACTION_PIP = "dev.openrplayer.mobile.PIP"
private const val EXTRA_CONTROL = "control"
private const val PIP_BACK = 1
private const val PIP_TOGGLE = 2
private const val PIP_FORWARD = 3
private const val SAVED_URI = "uri"
private const val SAVED_POSITION = "position"

/** Plays the video in the intent's data. There is one of these; a new video replaces the running one. */
class PlayerActivity : ComponentActivity(), PlayerActions, SurfaceHolder.Callback {
    private val history by lazy { HistoryStore.get(this) }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private var player by mutableStateOf<MpvPlayer?>(null)
    private var inPip by mutableStateOf(false)
    private var watching: Job? = null
    private var holder: SurfaceHolder? = null
    private var surfaceSize = Size(0, 0)

    // Whether this video can be opened again later, and so belongs in the history.
    private var keepInHistory = false
    private var recorded = false
    private var turnedByUser = false
    private var picking = false
    private var playAfterPicking = false
    private var hasFocus = false
    private var resumeOnFocus = false
    private var volumeLevel = -1f

    private val focusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            .setOnAudioFocusChangeListener(::onFocusChange)
            .build()
    }

    private val subtitlePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        picking = false
        updatePip()
        if (uri != null) {
            player?.addSubtitle(uri) { added ->
                if (!added) Toast.makeText(this, "That subtitle file couldn't be read.", Toast.LENGTH_LONG).show()
            }
        }
        if (playAfterPicking) player?.setPaused(false)
    }

    private val pipControls = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(EXTRA_CONTROL, 0)) {
                PIP_BACK -> skip(-10.0)
                PIP_TOGGLE -> togglePause()
                PIP_FORWARD -> skip(10.0)
            }
        }
    }

    // Headphones unplugged or Bluetooth gone: do not carry on through the speaker.
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            resumeOnFocus = false
            player?.setPaused(true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hideSystemBars()
        ContextCompat.registerReceiver(this, pipControls, IntentFilter(ACTION_PIP), ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(
            this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val uri = intent.data?.toString() ?: return finish()
        keepPermission(intent)
        // Recreated, for instance after the process was killed: carry on where it was, without sound.
        val saved = savedInstanceState?.takeIf { it.getString(SAVED_URI) == uri }
        open(uri, saved?.getDouble(SAVED_POSITION)?.takeIf { it > 0 }, paused = saved != null)
        setContent {
            OpenRPlayerTheme {
                val current = player
                if (current != null) {
                    val state by current.state.collectAsState()
                    PlayerScreen(state, this, inPip) { modifier ->
                        AndroidView(
                            factory = { context -> SurfaceView(context).also { it.holder.addCallback(this) } },
                            modifier = modifier,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val uri = intent.data?.toString() ?: return
        setIntent(intent)
        keepPermission(intent)
        if (uri != player?.uri || player?.state?.value?.status == Status.Error) open(uri)
    }

    private fun open(uri: String, startAt: Double? = null, paused: Boolean = false) {
        closePlayer()
        keepInHistory = webUri(uri) != null ||
            contentResolver.persistedUriPermissions.any { it.isReadPermission && it.uri.toString() == uri }
        recorded = false
        turnedByUser = false
        val next = MpvPlayer(this, uri)
        player = next
        if (paused) next.setPaused(true)
        next.start { size -> startAt ?: history.resumePosition(uri, size) }
        holder?.let { next.attachSurface(it.surface, surfaceSize.width, surfaceSize.height) }
        watch(next)
    }

    private fun closePlayer() {
        watching?.cancel()
        save()
        player?.destroy()
    }

    private fun watch(watched: MpvPlayer) {
        watching = lifecycleScope.launch {
            launch {
                var last = PlayerState()
                watched.state.collect { state ->
                    onState(watched, last, state)
                    last = state
                }
            }
            launch {
                watched.videoSize.filterNotNull().collect { size ->
                    if (!turnedByUser) {
                        requestedOrientation = if (size.width > size.height) {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        }
                    }
                    updatePip()
                }
            }
            while (isActive) {
                delay(5_000)
                if (!watched.state.value.paused) save()
            }
        }
    }

    private fun onState(watched: MpvPlayer, last: PlayerState, state: PlayerState) {
        if (state.status == Status.Ready && !recorded && keepInHistory) {
            recorded = true
            history.opened(watched.uri, state.title, watched.detail, watched.fileSize)
        }
        val playing = state.status == Status.Ready && !state.paused
        if (playing) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (playing && !hasFocus) {
            hasFocus = audio.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            // Refused during a phone call.
            if (!hasFocus) watched.setPaused(true)
        }
        if (state.status != last.status || state.paused != last.paused) {
            save()
            updatePip()
        }
    }

    private fun save() {
        val current = player ?: return
        val state = current.state.value
        if (!recorded || (state.status != Status.Ready && state.status != Status.Ended)) return
        history.savePosition(current.uri, state.position, state.duration)
        val store = history
        val uri = current.uri
        current.thumbnail { store.setThumbnail(uri, it) }
    }

    private fun keepPermission(intent: Intent) {
        val uri = intent.data ?: return
        // Works only when the sending app offers a lasting permission; otherwise the video is not kept.
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasFocus = false
                resumeOnFocus = false
                player?.setPaused(true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasFocus = false
                resumeOnFocus = resumeOnFocus || player?.state?.value?.paused == false
                player?.setPaused(true)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                if (resumeOnFocus) player?.setPaused(false)
                resumeOnFocus = false
            }
        }
    }

    override fun onPause() {
        super.onPause()
        save()
    }

    override fun onStop() {
        super.onStop()
        val screenOn = getSystemService(PowerManager::class.java).isInteractive
        if (!isChangingConfigurations && (!isInPictureInPictureMode || !screenOn)) {
            resumeOnFocus = false
            player?.setPaused(true)
            save()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val current = player ?: return
        outState.putString(SAVED_URI, current.uri)
        outState.putDouble(SAVED_POSITION, current.state.value.position)
    }

    override fun onDestroy() {
        closePlayer()
        audio.abandonAudioFocusRequest(focusRequest)
        unregisterReceiver(pipControls)
        unregisterReceiver(noisy)
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        this.holder = holder
        surfaceSize = Size(width, height)
        player?.attachSurface(holder.surface, width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (this.holder != holder) return
        this.holder = null
        player?.detachSurface()
    }

    // Picture-in-picture.

    private val pipSupported by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }

    private fun pipParams(): PictureInPictureParams {
        val state = player?.state?.value
        val playing = state?.status == Status.Ready && !state.paused
        val builder = PictureInPictureParams.Builder().setActions(
            listOf(
                pipAction(R.drawable.ic_back_10, "Back 10 seconds", PIP_BACK),
                if (playing) {
                    pipAction(R.drawable.ic_pause, "Pause", PIP_TOGGLE)
                } else {
                    pipAction(R.drawable.ic_play, "Play", PIP_TOGGLE)
                },
                pipAction(R.drawable.ic_forward_10, "Forward 10 seconds", PIP_FORWARD),
            ),
        )
        player?.videoSize?.value?.let {
            // Android refuses anything wider than 2.39:1 or taller than 1:2.39.
            val ratio = (it.width.toFloat() / it.height).coerceIn(0.4185f, 2.3899f)
            builder.setAspectRatio(Rational((ratio * 10_000).roundToInt(), 10_000))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(playing && !picking)
        return builder.build()
    }

    private fun pipAction(icon: Int, title: String, control: Int): RemoteAction {
        val intent = PendingIntent.getBroadcast(
            this,
            control,
            Intent(ACTION_PIP).setPackage(packageName).putExtra(EXTRA_CONTROL, control),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return RemoteAction(Icon.createWithResource(this, icon), title, title, intent)
    }

    private fun updatePip() {
        if (pipSupported) runCatching { setPictureInPictureParams(pipParams()) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // From Android 12 the system does this itself, see setAutoEnterEnabled.
        val state = player?.state?.value
        val playing = state?.status == Status.Ready && !state.paused
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && playing && !picking) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        // Leaving while stopped means the window was closed, not expanded.
        if (!isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            resumeOnFocus = false
            player?.setPaused(true)
            save()
        }
    }

    // What the screen asks for.

    override fun togglePause() {
        resumeOnFocus = false
        player?.togglePause()
    }

    override fun seekTo(seconds: Double) {
        player?.seekTo(seconds)
    }

    override fun skip(seconds: Double) {
        player?.skip(seconds)
    }

    override fun setSpeed(speed: Double) {
        player?.setSpeed(speed)
    }

    override fun selectAudio(id: Int) {
        player?.selectAudio(id)
    }

    override fun selectSubtitle(id: Int?) {
        player?.selectSubtitle(id)
    }

    override fun pickSubtitle() {
        playAfterPicking = player?.state?.value?.paused == false
        picking = true
        updatePip()
        player?.setPaused(true)
        try {
            // Subtitle files have no dependable MIME type.
            subtitlePicker.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            picking = false
            Toast.makeText(this, "This phone has no file picker.", Toast.LENGTH_LONG).show()
        }
    }

    override fun setFilled(filled: Boolean) {
        player?.setFilled(filled)
    }

    override var brightness: Float
        get() = window.attributes.screenBrightness.takeIf { it >= 0 }
            ?: (Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f).coerceIn(0f, 1f)
        set(value) {
            window.attributes = window.attributes.apply { screenBrightness = value.coerceIn(0.01f, 1f) }
        }

    // The phone has few volume steps, so the exact value asked for is remembered while it still matches.
    override var volume: Float
        get() {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val step = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            return if (volumeLevel >= 0 && (volumeLevel * max).roundToInt() == step) volumeLevel else step.toFloat() / max
        }
        set(value) {
            volumeLevel = value.coerceIn(0f, 1f)
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            // Throws in some Do Not Disturb modes.
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (volumeLevel * max).roundToInt(), 0) }
        }

    override fun enterPip() {
        if (pipSupported) runCatching { enterPictureInPictureMode(pipParams()) }
    }

    override fun rotate() {
        turnedByUser = true
        requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    override fun controlsShown(shown: Boolean) {
        player?.controlsShown(shown)
    }

    override fun retry() {
        val current = player ?: return
        open(current.uri, current.state.value.position.takeIf { it > 0 })
    }

    override fun close() {
        save()
        player?.setPaused(true)
        finish()
    }
}
