package dev.openrplayer.mobile.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Log
import android.util.Size
import android.view.PixelCopy
import android.view.Surface
import dev.jdtech.mpv.MPVLib
import java.io.File
import java.security.KeyStore
import kotlin.concurrent.thread
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * One video in one libmpv instance (GPL), so that file descriptors have a clear end of life.
 * Call everything on the main thread. mpv reports back on its own thread, which only touches the
 * flows and reads properties; [destroy] waits for that thread before freeing mpv.
 */
class MpvPlayer(context: Context, val uri: String) {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(PlayerState())
    private val mutableVideoSize = MutableStateFlow<Size?>(null)

    val state: StateFlow<PlayerState> = mutableState.asStateFlow()

    /** Display size of the picture, rotation applied; null while unknown and for audio. */
    val videoSize: StateFlow<Size?> = mutableVideoSize.asStateFlow()

    /** File size in bytes, 0 when unknown, as for web streams. */
    var fileSize = 0L
        private set

    /** Such as "4K · MKV". */
    @Volatile
    var detail = ""
        private set

    private val files = mutableListOf<ParcelFileDescriptor>()
    private var surface: Surface? = null
    private var surfaceSize = Size(0, 0)
    private var target: String? = null
    private var destroyed = false
    private var positionAt = 0L
    private val mpv: MPVLib
    private val subtitleSize: Double

    // mpv reads web streams with libcurl, which waits for a silent server without limit.
    private var stallMark = -1.0
    private val stallCheck = Runnable {
        val now = state.value
        val waiting = now.status == Status.Loading || (now.status == Status.Ready && now.buffering)
        if (destroyed || !waiting) return@Runnable
        if (now.buffering && now.buffered > stallMark) return@Runnable watchForStall()
        fail("The server stopped answering. Check your connection and try again.")
        mpv.command(arrayOf("stop"))
    }

    private val observer = object : MPVLib.EventObserver {
        override fun eventProperty(property: String, value: Double) {
            when (property) {
                "time-pos" -> {
                    val now = SystemClock.uptimeMillis()
                    if (now - positionAt < 200) return
                    positionAt = now
                    mutableState.update { it.copy(position = value.coerceAtLeast(0.0), buffered = maxOf(it.buffered, value)) }
                }
                "duration" -> mutableState.update { it.copy(duration = value.coerceAtLeast(0.0)) }
                "demuxer-cache-time" -> {
                    // Whole seconds are enough for a bar, and keep the state from changing all the time.
                    val whole = value.toInt().toDouble()
                    mutableState.update { it.copy(buffered = maxOf(whole, it.position)) }
                }
                "speed" -> mutableState.update { it.copy(speed = value) }
            }
        }

        override fun eventProperty(property: String, value: Boolean) {
            when (property) {
                "pause" -> {
                    mutableState.update { it.copy(paused = value) }
                    readPosition()
                }
                "paused-for-cache" -> {
                    mutableState.update { it.copy(buffering = value) }
                    if (webUri(uri) != null) main.post { if (value) watchForStall() }
                }
                "eof-reached" -> {
                    if (value) readPosition()
                    mutableState.update {
                        when {
                            value && it.status != Status.Error -> it.copy(status = Status.Ended)
                            !value && it.status == Status.Ended -> it.copy(status = Status.Ready)
                            else -> it
                        }
                    }
                }
            }
        }

        override fun eventProperty(property: String) {
            when (property) {
                "track-list", "aid", "sid" -> readTracks()
                "video-params" -> readVideo()
            }
        }

        override fun event(eventId: Int) {
            if (eventId != MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART) return
            readTracks()
            readVideo()
            readPosition()
            mutableState.update { if (it.status == Status.Loading) it.copy(status = Status.Ready) else it }
        }

        override fun eventEndFile(reason: Int, error: Int) {
            if (reason != MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR) return
            val message = when {
                error == MPVLib.MpvError.MPV_ERROR_UNKNOWN_FORMAT ||
                    error == MPVLib.MpvError.MPV_ERROR_NOTHING_TO_PLAY -> "This isn't a video Open RPlayer can play."
                webUri(uri) != null ->
                    "Couldn't play this address. Check your connection and that the link points to a video. " +
                        "Sites with an untrusted security certificate are refused."
                else -> "This file couldn't be played. It may be damaged or not a video."
            }
            fail(message)
        }
    }

    init {
        mpv = checkNotNull(MPVLib.create(this.context)) { "libmpv could not start" }
        // mpv's messages contain full addresses and the binding copies them to logcat.
        mpv.requestLogMessages("no")
        for ((name, value) in listOf(
            "config" to "no",
            "load-scripts" to "no",
            "ytdl" to "no",
            "osc" to "no",
            "input-default-bindings" to "no",
            // The video output is switched on when a surface arrives.
            "vo" to "null",
            "force-window" to "no",
            "gpu-context" to "android",
            "opengl-es" to "yes",
            // Falls back to software decoding by itself.
            "hwdec" to "mediacodec,mediacodec-copy",
            "ao" to "audiotrack,opensles",
            "audio-display" to "no",
            "keep-open" to "yes",
            "idle" to "yes",
            "tls-verify" to "yes",
            "network-timeout" to "20",
            "curl-connect-timeout" to "20",
            "demuxer-max-bytes" to "${64 shl 20}",
            "demuxer-max-back-bytes" to "${32 shl 20}",
        )) {
            if (mpv.setOptionString(name, value) < 0) Log.w(TAG, "mpv refused option $name")
        }
        // The emulator's H.264 and HEVC decoders never return a frame to FFmpeg and hang mpv for good.
        if (Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish") mpv.setOptionString("hwdec-codecs", "vp8,vp9,av1")
        mpv.init()
        subtitleSize = mpv.getPropertyDouble("sub-font-size") ?: 38.0
        mpv.addObserver(observer)
        for (name in listOf("time-pos", "duration", "demuxer-cache-time", "speed")) {
            mpv.observeProperty(name, MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        }
        for (name in listOf("pause", "paused-for-cache", "eof-reached")) {
            mpv.observeProperty(name, MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        }
        for (name in listOf("track-list", "aid", "sid", "video-params")) {
            mpv.observeProperty(name, MPVLib.MpvFormat.MPV_FORMAT_NONE)
        }
    }

    /** Opens [uri] once a surface is attached. [resumeAt] gets the file size and returns where to start. */
    fun start(resumeAt: (size: Long) -> Double?) {
        val source = playableUri(uri) ?: return fail("This kind of address can't be played.")
        thread(name = "open-video") {
            var file: ParcelFileDescriptor? = null
            var error: String? = null
            var title = ""
            try {
                if (webUri(source) == null) {
                    file = context.contentResolver.openFileDescriptor(Uri.parse(source), "r")
                    if (file == null) error = MISSING
                }
                title = titleOf(source)
            } catch (_: SecurityException) {
                error = "Open RPlayer no longer has access to this file. Choose it again with Open file."
            } catch (_: Exception) {
                error = MISSING
            }
            val certificates = if (webUri(source) != null) certificates(context) else null
            main.post {
                if (destroyed) {
                    file?.close()
                    return@post
                }
                file?.let(files::add)
                mutableState.update { it.copy(title = title) }
                if (error != null) return@post fail(error)
                fileSize = file?.statSize?.coerceAtLeast(0) ?: 0
                certificates?.let { mpv.setPropertyString("tls-ca-file", it.path) }
                resumeAt(fileSize)?.let { mpv.setPropertyString("start", it.toString()) }
                target = file?.let { "fd://${it.fd}" } ?: source
                loadWhenPossible()
            }
        }
    }

    fun attachSurface(surface: Surface, width: Int, height: Int) {
        if (destroyed) return
        if (this.surface != null && this.surface != surface) detachSurface()
        surfaceSize = Size(width, height)
        mpv.setPropertyString("android-surface-size", "${width}x$height")
        // Plain subtitles are sized by the window's height, which makes them huge in portrait.
        val narrow = (width * 9f / 16 / height * 1.4f).coerceAtMost(1f)
        mpv.setPropertyDouble("sub-font-size", subtitleSize * narrow)
        // The first frame after a change still has the old size. While paused no second one follows by
        // itself; an empty message makes mpv draw when it appears and again when it goes.
        mpv.command(arrayOf("show-text", " ", "150"))
        if (this.surface == null) {
            this.surface = surface
            mpv.attachSurface(surface)
            mpv.setPropertyString("force-window", "yes")
            mpv.setPropertyString("vo", "gpu")
        }
        loadWhenPossible()
    }

    /** Must run before the surface is destroyed. */
    fun detachSurface() {
        if (destroyed || surface == null) return
        // Both wait until mpv has let go of the surface.
        mpv.setPropertyString("vo", "null")
        mpv.setPropertyString("force-window", "no")
        mpv.detachSurface()
        surface = null
    }

    fun setPaused(paused: Boolean) {
        if (destroyed) return
        mutableState.update { it.copy(paused = paused) }
        mpv.setPropertyBoolean("pause", paused)
    }

    fun togglePause() {
        if (state.value.status == Status.Ended) {
            seekTo(0.0)
            setPaused(false)
        } else {
            setPaused(!state.value.paused)
        }
    }

    fun seekTo(seconds: Double) {
        if (destroyed || state.value.status == Status.Loading || state.value.status == Status.Error) return
        val duration = state.value.duration
        val to = seconds.coerceIn(0.0, if (duration > 0) duration else Double.MAX_VALUE)
        // Shown at once, so that the seek bar does not jump back while mpv seeks.
        mutableState.update { it.copy(position = to) }
        mpv.command(arrayOf("seek", to.toString(), "absolute+exact"))
    }

    fun skip(seconds: Double) = seekTo(state.value.position + seconds)

    fun setSpeed(speed: Double) {
        if (!destroyed) mpv.setPropertyDouble("speed", speed.coerceIn(0.25, 4.0))
    }

    fun selectAudio(id: Int) {
        if (!destroyed) mpv.setPropertyString("aid", id.toString())
    }

    fun selectSubtitle(id: Int?) {
        if (!destroyed) mpv.setPropertyString("sid", id?.toString() ?: "no")
    }

    /** Adds and selects a subtitle file from the system picker. [onResult] gets false if it was unreadable. */
    fun addSubtitle(source: Uri, onResult: (Boolean) -> Unit) {
        thread(name = "open-subtitle") {
            val opened = runCatching {
                require(source.scheme.equals("content", ignoreCase = true))
                val file = checkNotNull(context.contentResolver.openFileDescriptor(source, "r"))
                file to titleOf(source.toString())
            }.getOrNull()
            main.post {
                if (destroyed) {
                    opened?.first?.close()
                    return@post
                }
                if (opened == null) return@post onResult(false)
                val (file, name) = opened
                files.add(file)
                val before = state.value.subtitleTracks.size
                mpv.command(arrayOf("sub-add", "fd://${file.fd}", "select", name))
                readTracks()
                onResult(state.value.subtitleTracks.size > before)
            }
        }
    }

    fun setFilled(filled: Boolean) {
        if (destroyed) return
        mpv.setPropertyDouble("panscan", if (filled) 1.0 else 0.0)
        mutableState.update { it.copy(filled = filled) }
    }

    fun controlsShown(shown: Boolean) {
        if (!destroyed) mpv.setPropertyString("sub-pos", if (shown) "78" else "100")
    }

    /** A small copy of the picture on screen, for the history. Says nothing when there is none. */
    fun thumbnail(onResult: (Bitmap) -> Unit) {
        val surface = surface?.takeIf { it.isValid } ?: return
        val video = videoSize.value ?: return
        if (destroyed || state.value.status != Status.Ready) return
        val scale = minOf(surfaceSize.width.toFloat() / video.width, surfaceSize.height.toFloat() / video.height)
        val width = if (state.value.filled) surfaceSize.width else (video.width * scale).roundToInt()
        val height = if (state.value.filled) surfaceSize.height else (video.height * scale).roundToInt()
        if (width <= 0 || height <= 0) return
        val left = (surfaceSize.width - width) / 2
        val top = (surfaceSize.height - height) / 2
        val bitmap = Bitmap.createBitmap(320, (320 * height / width).coerceIn(1, 640), Bitmap.Config.ARGB_8888)
        runCatching {
            PixelCopy.request(surface, Rect(left, top, left + width, top + height), bitmap, {
                if (it == PixelCopy.SUCCESS) onResult(bitmap)
            }, main)
        }
    }

    /** Frees mpv and closes the files. Safe to call twice. */
    fun destroy() {
        if (destroyed) return
        detachSurface()
        destroyed = true
        main.removeCallbacks(stallCheck)
        mpv.removeObserver(observer)
        mpv.destroy()
        // Only now, because mpv reads from them until it is gone.
        files.forEach { runCatching { it.close() } }
        files.clear()
    }

    private fun loadWhenPossible() {
        val source = target ?: return
        if (surface == null) return
        target = null
        mpv.command(arrayOf("loadfile", source))
        if (webUri(source) != null) watchForStall()
    }

    private fun watchForStall() {
        stallMark = state.value.buffered
        main.removeCallbacks(stallCheck)
        main.postDelayed(stallCheck, STALL_MS)
    }

    private fun fail(message: String) {
        mutableState.update { it.copy(status = Status.Error, error = message, buffering = false) }
    }

    private fun readPosition() {
        val position = mpv.getPropertyDouble("time-pos") ?: return
        mutableState.update { it.copy(position = position.coerceAtLeast(0.0), buffered = maxOf(it.buffered, position)) }
    }

    private fun readTracks() {
        val (audio, subtitles) = parseTracks(mpv.getPropertyString("track-list") ?: return)
        mutableState.update { it.copy(audioTracks = audio, subtitleTracks = subtitles) }
    }

    private fun readVideo() {
        val width = mpv.getPropertyInt("video-params/w") ?: return
        val height = mpv.getPropertyInt("video-params/h") ?: return
        val shownWidth = mpv.getPropertyInt("video-params/dw") ?: width
        val shownHeight = mpv.getPropertyInt("video-params/dh") ?: height
        val turned = (mpv.getPropertyInt("video-params/rotate") ?: 0) % 180 != 0
        mutableVideoSize.value = if (turned) Size(shownHeight, shownWidth) else Size(shownWidth, shownHeight)
        val resolution = resolutionName(width, height)
        val hdr = mpv.getPropertyString("video-params/gamma") in listOf("pq", "hlg")
        val extension = state.value.title.substringAfterLast('.', "")
        val container = if (extension.length in 2..4) extension.uppercase() else ""
        detail = joinDetail(resolution, container)
        mutableState.update { it.copy(badge = joinDetail(resolution, if (hdr) "HDR" else "")) }
    }

    /** The file's name, or the last part of a web address without its query, which can hold a token. */
    private fun titleOf(source: String): String {
        val address = Uri.parse(source)
        if (webUri(source) == null) {
            context.contentResolver.query(address, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0)?.let { name -> return name }
            }
        }
        return address.lastPathSegment?.substringAfterLast('/')?.ifEmpty { null }
            ?: address.host?.ifEmpty { null }
            ?: "Video"
    }

    private companion object {
        const val TAG = "MpvPlayer"
        const val STALL_MS = 40_000L
        const val MISSING = "This file can't be opened. It may have been moved or deleted."

        private var certificateFile: File? = null

        /** mpv has no certificate list on Android, so the system's is written out once per run. */
        @Synchronized
        fun certificates(context: Context): File? = certificateFile ?: runCatching {
            val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
            val pem = buildString {
                // Only the system's own, which is what Android apps trust by default.
                for (alias in store.aliases()) {
                    if (!alias.startsWith("system:")) continue
                    append("-----BEGIN CERTIFICATE-----\n")
                    append(Base64.encodeToString(store.getCertificate(alias).encoded, Base64.DEFAULT))
                    append("-----END CERTIFICATE-----\n")
                }
            }
            check(pem.isNotEmpty())
            val partial = File.createTempFile("cacerts", null, context.cacheDir)
            partial.writeText(pem)
            File(context.cacheDir, "cacerts.pem").also { check(partial.renameTo(it)) }
        }.onFailure { Log.w(TAG, "no certificate list: ${it.javaClass.simpleName}") }
            .getOrNull()?.also { certificateFile = it }
    }
}
