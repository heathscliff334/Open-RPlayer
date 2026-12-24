package dev.openrplayer.mobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerMathTest {

    @Test
    fun formatTime_handlesSecondsMinutesHoursAndInvalidValues() {
        assertEquals("00:00", formatTime(0.0))
        assertEquals("00:00", formatTime(-15.0))
        assertEquals("00:00", formatTime(Double.NaN))
        assertEquals("00:00", formatTime(Double.POSITIVE_INFINITY))
        assertEquals("00:09", formatTime(9.2))
        assertEquals("01:45", formatTime(105.0))
        assertEquals("10:34", formatTime(634.0))
        assertEquals("01:12:05", formatTime(4325.0))
    }

    @Test
    fun formatDelta_includesSign() {
        assertEquals("+00:15", formatDelta(15.0))
        assertEquals("-00:10", formatDelta(-10.0))
        assertEquals("+00:00", formatDelta(0.0))
        assertEquals("+00:00", formatDelta(-0.1))
        assertEquals("+01:02:03", formatDelta(3723.0))
    }

    @Test
    fun speedLabels_matchSpec() {
        assertEquals("1.00x", formatSpeedLabel(1.0))
        assertEquals("1.25x", formatSpeedLabel(1.25))
        assertEquals("0.50x", formatSpeedLabel(0.5))
        assertEquals("1.00x", formatSpeedLabel(Double.NaN))

        assertEquals("0.5×", formatSpeedChip(0.5))
        assertEquals("0.75×", formatSpeedChip(0.75))
        assertEquals("1.0×", formatSpeedChip(1.0))
        assertEquals("1.25×", formatSpeedChip(1.25))
        assertEquals("1.5×", formatSpeedChip(1.5))
        assertEquals("2.0×", formatSpeedChip(2.0))

        assertTrue(isSpeedSelected(1.0, 1.0))
        assertTrue(isSpeedSelected(1.004, 1.0))
        assertFalse(isSpeedSelected(1.25, 1.0))
    }

    @Test
    fun progressAndClamp_handleLiveAndBounds() {
        assertEquals(0f, progressFraction(50.0, 0.0), 0.0001f)
        assertEquals(0f, progressFraction(10.0, -5.0), 0.0001f)
        assertEquals(0.5f, progressFraction(30.0, 60.0), 0.0001f)
        assertEquals(1f, progressFraction(90.0, 60.0), 0.0001f)
        assertEquals(0f, progressFraction(-5.0, 60.0), 0.0001f)

        assertEquals(0.0, clampPosition(10.0, 0.0), 0.0001)
        assertEquals(0.0, clampPosition(-10.0, 100.0), 0.0001)
        assertEquals(100.0, clampPosition(150.0, 100.0), 0.0001)
        assertEquals(42.0, clampPosition(42.0, 100.0), 0.0001)
    }

    @Test
    fun resumeRemainingFormatted_returnsRemainingTimeOrNull() {
        assertNull(resumeRemainingFormatted(null, 634.0))
        assertNull(resumeRemainingFormatted(100.0, 0.0))
        assertEquals("08:49", resumeRemainingFormatted(105.0, 634.0))
    }

    @Test
    fun tapZones_splitScreenIntoThirds() {
        assertEquals(TapZone.Left, tapZoneFor(10f, 900f))
        assertEquals(TapZone.Left, tapZoneFor(299f, 900f))
        assertEquals(TapZone.Center, tapZoneFor(300f, 900f))
        assertEquals(TapZone.Center, tapZoneFor(450f, 900f))
        assertEquals(TapZone.Right, tapZoneFor(601f, 900f))
        assertEquals(TapZone.Right, tapZoneFor(899f, 900f))
    }

    @Test
    fun gestureEdge_detectsLeftAndRightMargins() {
        assertTrue(isInGestureEdge(10f, 1000f, 24f))
        assertTrue(isInGestureEdge(985f, 1000f, 24f))
        assertFalse(isInGestureEdge(50f, 1000f, 24f))
        assertFalse(isInGestureEdge(500f, 1000f, 24f))
    }

    @Test
    fun seekDeltaAndLevelAdjustment_behaveAsExpected() {
        assertEquals(0.0, seekDeltaForDrag(200f, 1000f, 0.0), 0.0001)
        assertEquals(90.0, seekDeltaForDrag(500f, 1000f, 600.0), 0.0001)
        assertEquals(-45.0, seekDeltaForDrag(-250f, 1000f, 600.0), 0.0001)
        // Short 60s video scales span down to 60s across full width.
        assertEquals(30.0, seekDeltaForDrag(500f, 1000f, 60.0), 0.0001)

        // Dragging UP (negative deltaY) raises level.
        assertEquals(0.75f, adjustLevel(0.5f, -150f, 1000f), 0.001f)
        // Dragging DOWN lowers level and clamps to 0.
        assertEquals(0f, adjustLevel(0.2f, 500f, 1000f), 0.001f)
        assertEquals(1f, adjustLevel(0.9f, -500f, 1000f), 0.001f)
    }

    @Test
    fun relativeAge_bucketsTimeCorrectly() {
        val now = 10_000_000_000L
        assertEquals(RelativeAge.JustNow, relativeAge(now - 20_000L, now))
        assertEquals(RelativeAge.Minutes(12), relativeAge(now - 12 * 60_000L, now))
        assertEquals(RelativeAge.Hours(3), relativeAge(now - 3 * 3_600_000L, now))
        assertEquals(RelativeAge.Yesterday, relativeAge(now - 28 * 3_600_000L, now))
        assertEquals(RelativeAge.Days(5), relativeAge(now - 5 * 86_400_000L, now))
    }
}
