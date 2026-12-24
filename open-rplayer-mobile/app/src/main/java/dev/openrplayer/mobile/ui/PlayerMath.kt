package dev.openrplayer.mobile.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

internal val PlaybackSpeeds = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)

internal enum class TapZone { Left, Center, Right }

internal sealed interface RelativeAge {
    data object JustNow : RelativeAge
    data class Minutes(val value: Int) : RelativeAge
    data class Hours(val value: Int) : RelativeAge
    data object Yesterday : RelativeAge
    data class Days(val value: Int) : RelativeAge
}

/** Formats seconds as `mm:ss`, or `hh:mm:ss` for an hour or longer. Non-finite/negative becomes `00:00`. */
internal fun formatTime(seconds: Double): String {
    if (!seconds.isFinite() || seconds <= 0.0) return "00:00"
    val total = seconds.roundToLong().coerceAtLeast(0L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0L) {
        "%02d:%02d:%02d".format(h, m, s)
    } else {
        "%02d:%02d".format(m, s)
    }
}

/** Formats a seek delta such as `+00:15` or `-00:10`. */
internal fun formatDelta(deltaSeconds: Double): String {
    if (!deltaSeconds.isFinite()) return "+00:00"
    val total = abs(deltaSeconds).roundToLong()
    val sign = if (deltaSeconds < 0.0 && total > 0L) "-" else "+"
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    val body = if (h > 0L) "%02d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    return "$sign$body"
}

/** Compact label for the player bottom-bar pill, e.g. `1.00x`. */
internal fun formatSpeedLabel(speed: Double): String {
    val safe = if (speed.isFinite() && speed > 0.0) speed else 1.0
    return "%.2fx".format(safe)
}

/** Chip label for the Tracks & Speed sheet, e.g. `0.5×`, `0.75×`, `1.0×`. */
internal fun formatSpeedChip(speed: Double): String {
    val safe = if (speed.isFinite() && speed > 0.0) speed else 1.0
    val formatted = when {
        abs(safe * 10.0 - (safe * 10.0).roundToLong()) < 0.001 -> "%.1f".format(safe)
        else -> "%.2f".format(safe)
    }
    return "${formatted}×"
}

internal fun isSpeedSelected(current: Double, option: Double): Boolean =
    abs(current - option) < 0.01

internal fun progressFraction(position: Double, duration: Double): Float {
    if (!position.isFinite() || !duration.isFinite() || duration <= 0.0) return 0f
    return (position / duration).toFloat().coerceIn(0f, 1f)
}

internal fun clampPosition(target: Double, duration: Double): Double {
    if (!duration.isFinite() || duration <= 0.0) return 0.0
    if (!target.isFinite()) return 0.0
    return target.coerceIn(0.0, duration)
}

internal fun resumeRemainingFormatted(position: Double?, duration: Double): String? {
    if (position == null || !position.isFinite() || !duration.isFinite() || duration <= 0.0) return null
    val remaining = (duration - position).coerceAtLeast(0.0)
    return formatTime(remaining)
}

internal fun relativeAge(openedAtMillis: Long, nowMillis: Long): RelativeAge {
    val diffMs = max(0L, nowMillis - openedAtMillis)
    val minutes = diffMs / 60_000L
    if (minutes < 1L) return RelativeAge.JustNow
    if (minutes < 60L) return RelativeAge.Minutes(minutes.toInt())
    val hours = minutes / 60L
    if (hours < 24L) return RelativeAge.Hours(hours.toInt())
    val days = hours / 24L
    if (days == 1L) return RelativeAge.Yesterday
    return RelativeAge.Days(days.toInt())
}

internal fun tapZoneFor(x: Float, width: Float): TapZone {
    if (width <= 0f) return TapZone.Center
    val third = width / 3f
    return when {
        x < third -> TapZone.Left
        x > third * 2f -> TapZone.Right
        else -> TapZone.Center
    }
}

/** True when a touch starts inside the left/right edge reserved for system gesture navigation. */
internal fun isInGestureEdge(x: Float, width: Float, edgePx: Float): Boolean {
    if (width <= 0f || edgePx <= 0f) return false
    return x < edgePx || x > width - edgePx
}

/**
 * Converts a horizontal drag across the player width into a seek delta in seconds.
 * Full-width swipe covers 180s for longer videos, scaled down gently for short clips.
 */
internal fun seekDeltaForDrag(dragPx: Float, widthPx: Float, durationSeconds: Double): Double {
    if (widthPx <= 0f || !durationSeconds.isFinite() || durationSeconds <= 0.0) return 0.0
    val span = min(durationSeconds, 180.0).coerceAtLeast(10.0)
    val fraction = dragPx / widthPx
    return (fraction * span).coerceIn(-durationSeconds, durationSeconds)
}

/**
 * Adjusts a normalized 0..1 level (brightness or volume) from a vertical drag delta.
 * Dragging up (negative [dragDeltaY]) increases the value.
 */
internal fun adjustLevel(current: Float, dragDeltaY: Float, heightPx: Float): Float {
    if (heightPx <= 0f) return current.coerceIn(0f, 1f)
    // Travel across ~60% of the view height covers the full 0..100% range.
    val rangePx = heightPx * 0.6f
    return (current - dragDeltaY / rangePx).coerceIn(0f, 1f)
}
