package dev.openrplayer.mobile.player

import java.io.File

// What the screens and the engine agree on. The screens only read these types and call PlayerActions;
// they never touch libmpv, files or Android services.

enum class Status { Loading, Ready, Ended, Error }

/** An embedded or external audio or subtitle track. [label] is "English", [detail] is "5.1 AC3". */
data class Track(val id: Int, val label: String, val detail: String, val selected: Boolean)

/** Times are in seconds. Published at most about five times a second. */
data class PlayerState(
    val title: String = "",
    val status: Status = Status.Loading,
    /** Shown to the user when [status] is [Status.Error]. */
    val error: String? = null,
    val paused: Boolean = false,
    /** Waiting for the network. */
    val buffering: Boolean = false,
    val position: Double = 0.0,
    /** 0 when unknown, as for live streams. */
    val duration: Double = 0.0,
    /** How far ahead the video is loaded; at least [position]. */
    val buffered: Double = 0.0,
    val speed: Double = 1.0,
    val audioTracks: List<Track> = emptyList(),
    /** "Off" is not in the list: it is on when no track is selected. */
    val subtitleTracks: List<Track> = emptyList(),
    /** Such as "4K · HDR"; empty when there is nothing worth saying. */
    val badge: String = "",
    /** The video fills the screen and is cropped, instead of fitting inside it. */
    val filled: Boolean = false,
)

/** Everything the player screen can ask for. Called on the main thread. */
interface PlayerActions {
    fun togglePause()
    fun seekTo(seconds: Double)
    fun skip(seconds: Double)
    fun setSpeed(speed: Double)
    fun selectAudio(id: Int)

    /** null turns subtitles off. */
    fun selectSubtitle(id: Int?)

    /** Opens the system file picker for an .srt or .ass file. */
    fun pickSubtitle()
    fun setFilled(filled: Boolean)

    /** 0..1. Window brightness, gone when the player closes. */
    var brightness: Float

    /** 0..1. The phone's media volume. */
    var volume: Float

    fun enterPip()
    fun rotate()

    /** Lets the engine move subtitles out from under the bottom bar. */
    fun controlsShown(shown: Boolean)
    fun retry()
    fun close()
}

/** A video opened in the last 30 days. */
data class RecentVideo(
    val uri: String,
    val title: String,
    /** Where to resume, or null when it starts from the beginning (outside 5%..95%). */
    val position: Double?,
    /** 0 when unknown. */
    val duration: Double,
    /** Milliseconds since 1970. */
    val openedAt: Long,
    /** Such as "4K · MKV"; may be empty. */
    val detail: String,
    val thumbnail: File?,
)
