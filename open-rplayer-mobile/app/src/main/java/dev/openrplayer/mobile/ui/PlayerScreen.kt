package dev.openrplayer.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.openrplayer.mobile.R
import dev.openrplayer.mobile.player.PlayerActions
import dev.openrplayer.mobile.player.PlayerState
import dev.openrplayer.mobile.player.Status
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private const val OVERLAY_AUTO_HIDE_MS = 3_000L
private const val UNLOCK_HINT_HIDE_MS = 3_000L
private const val FEEDBACK_HIDE_MS = 550L

private enum class ActiveDrag { None, Horizontal, Brightness, Volume }

/** [video] draws the picture; the screen only places it. In picture-in-picture nothing else is drawn. */
@Composable
fun PlayerScreen(
    state: PlayerState,
    actions: PlayerActions,
    inPip: Boolean,
    video: @Composable (Modifier) -> Unit,
) {
    PlayerScreenContent(
        state = state,
        actions = actions,
        inPip = inPip,
        video = video,
    )
}

@Composable
internal fun PlayerScreenContent(
    state: PlayerState,
    actions: PlayerActions,
    inPip: Boolean,
    video: @Composable (Modifier) -> Unit,
    initialSheetSection: SheetSection? = null,
    initialLocked: Boolean = false,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // One call for both modes: a second one would rebuild the video surface on every switch to PiP.
        video(Modifier.fillMaxSize())
        if (!inPip) PlayerOverlay(state, actions, initialSheetSection, initialLocked)
    }
}

@Composable
private fun PlayerOverlay(
    state: PlayerState,
    actions: PlayerActions,
    initialSheetSection: SheetSection?,
    initialLocked: Boolean,
) {
    var controlsVisible by remember { mutableStateOf(!initialLocked) }
    var interactionTick by remember { mutableLongStateOf(0L) }
    var locked by remember { mutableStateOf(initialLocked) }
    var unlockHintVisible by remember { mutableStateOf(initialLocked) }
    var unlockHintTick by remember { mutableLongStateOf(0L) }
    var sheetSection by remember { mutableStateOf(initialSheetSection) }

    var isScrubbing by remember { mutableStateOf(false) }
    var activeDrag by remember { mutableStateOf(ActiveDrag.None) }
    var dragPreviewPosition by remember { mutableDoubleStateOf(0.0) }
    var dragDeltaSeconds by remember { mutableDoubleStateOf(0.0) }
    var hudBrightness by remember { mutableFloatStateOf(actions.brightness.coerceIn(0f, 1f)) }
    var hudVolume by remember { mutableFloatStateOf(actions.volume.coerceIn(0f, 1f)) }
    var showBrightnessHud by remember { mutableStateOf(false) }
    var showVolumeHud by remember { mutableStateOf(false) }
    var hudHideTick by remember { mutableLongStateOf(0L) }

    var doubleTapFeedback by remember { mutableStateOf<TapZone?>(null) }
    var doubleTapFeedbackTick by remember { mutableLongStateOf(0L) }

    val canSeek = state.duration > 0.0
    val isLive = state.status == Status.Ready && state.duration <= 0.0
    val overlayActuallyShown = !locked && (
        controlsVisible ||
            state.status == Status.Error ||
            state.status == Status.Ended ||
            state.status == Status.Loading
        )

    val latestState by rememberUpdatedState(state)
    val latestActions by rememberUpdatedState(actions)
    val latestLocked by rememberUpdatedState(locked)
    val latestControlsVisible by rememberUpdatedState(controlsVisible)
    val latestCanSeek by rememberUpdatedState(canSeek)

    LaunchedEffect(overlayActuallyShown) {
        latestActions.controlsShown(overlayActuallyShown)
    }

    LaunchedEffect(
        controlsVisible,
        locked,
        state.paused,
        state.buffering,
        state.status,
        isScrubbing,
        activeDrag,
        sheetSection,
        interactionTick,
    ) {
        val shouldAutoHide = controlsVisible &&
            !locked &&
            state.status == Status.Ready &&
            !state.paused &&
            !state.buffering &&
            !isScrubbing &&
            activeDrag == ActiveDrag.None &&
            sheetSection == null
        if (shouldAutoHide) {
            delay(OVERLAY_AUTO_HIDE_MS)
            controlsVisible = false
        }
    }

    LaunchedEffect(locked, unlockHintVisible, unlockHintTick) {
        if (locked && unlockHintVisible) {
            delay(UNLOCK_HINT_HIDE_MS)
            unlockHintVisible = false
        }
    }

    LaunchedEffect(activeDrag, hudHideTick) {
        if (activeDrag == ActiveDrag.None && (showBrightnessHud || showVolumeHud)) {
            delay(FEEDBACK_HIDE_MS)
            showBrightnessHud = false
            showVolumeHud = false
        }
    }

    LaunchedEffect(doubleTapFeedbackTick) {
        if (doubleTapFeedback != null) {
            delay(FEEDBACK_HIDE_MS)
            doubleTapFeedback = null
        }
    }

    BackHandler(enabled = locked) {
        unlockHintVisible = true
        unlockHintTick++
    }

    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val systemGestureInsets = WindowInsets.systemGestures
    val minEdgePx = with(density) { 24.dp.toPx() }
    val leftEdgePx = maxOf(minEdgePx, systemGestureInsets.getLeft(density, layoutDirection).toFloat())
    val rightEdgePx = maxOf(minEdgePx, systemGestureInsets.getRight(density, layoutDirection).toFloat())

    Box(modifier = Modifier.fillMaxSize()) {
        // Touch & gesture canvas sits underneath the control bars.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("player_gesture_surface")
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            if (latestLocked) {
                                unlockHintVisible = !unlockHintVisible
                                unlockHintTick++
                            } else {
                                controlsVisible = !latestControlsVisible
                                interactionTick++
                            }
                        },
                        onDoubleTap = { offset ->
                            if (latestLocked) {
                                unlockHintVisible = true
                                unlockHintTick++
                                return@detectTapGestures
                            }
                            if (latestState.status != Status.Ready) return@detectTapGestures
                            when (val zone = tapZoneFor(offset.x, size.width.toFloat())) {
                                TapZone.Left -> if (latestCanSeek) {
                                    latestActions.skip(-10.0)
                                    doubleTapFeedback = zone
                                    doubleTapFeedbackTick++
                                }
                                TapZone.Center -> {
                                    latestActions.togglePause()
                                    doubleTapFeedback = zone
                                    doubleTapFeedbackTick++
                                }
                                TapZone.Right -> if (latestCanSeek) {
                                    latestActions.skip(10.0)
                                    doubleTapFeedback = zone
                                    doubleTapFeedbackTick++
                                }
                            }
                            interactionTick++
                        },
                    )
                }
                .pointerInput(leftEdgePx, rightEdgePx) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (latestLocked || latestState.status != Status.Ready) return@awaitEachGesture
                        val width = size.width.toFloat()
                        val height = size.height.toFloat()
                        if (down.position.x < leftEdgePx || down.position.x > width - rightEdgePx) {
                            return@awaitEachGesture
                        }

                        var totalDx = 0f
                        var totalDy = 0f
                        var mode = ActiveDrag.None
                        val startPos = latestState.position
                        val startDuration = latestState.duration
                        var levelValue = 0f
                        var latestSeekTarget = startPos
                        var committed = false

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (mode == ActiveDrag.Horizontal && committed && startDuration > 0.0) {
                                        latestActions.seekTo(latestSeekTarget)
                                    }
                                    break
                                }
                                val delta = change.positionChange()
                                totalDx += delta.x
                                totalDy += delta.y

                                if (mode == ActiveDrag.None) {
                                    if (abs(totalDx) > slop || abs(totalDy) > slop) {
                                        mode = if (abs(totalDx) > abs(totalDy)) {
                                            if (latestCanSeek) ActiveDrag.Horizontal else ActiveDrag.None
                                        } else if (down.position.x < width / 2f) {
                                            levelValue = latestActions.brightness.coerceIn(0f, 1f)
                                            hudBrightness = levelValue
                                            showBrightnessHud = true
                                            showVolumeHud = false
                                            ActiveDrag.Brightness
                                        } else {
                                            levelValue = latestActions.volume.coerceIn(0f, 1f)
                                            hudVolume = levelValue
                                            showVolumeHud = true
                                            showBrightnessHud = false
                                            ActiveDrag.Volume
                                        }
                                        if (mode == ActiveDrag.None) break
                                        activeDrag = mode
                                        committed = true
                                    }
                                }

                                if (mode != ActiveDrag.None) {
                                    change.consume()
                                    when (mode) {
                                        ActiveDrag.Horizontal -> {
                                            val seekDelta = seekDeltaForDrag(totalDx, width, startDuration)
                                            latestSeekTarget = clampPosition(startPos + seekDelta, startDuration)
                                            dragDeltaSeconds = latestSeekTarget - startPos
                                            dragPreviewPosition = latestSeekTarget
                                        }
                                        ActiveDrag.Brightness -> {
                                            levelValue = adjustLevel(levelValue, delta.y, height)
                                            hudBrightness = levelValue
                                            latestActions.brightness = levelValue
                                        }
                                        ActiveDrag.Volume -> {
                                            levelValue = adjustLevel(levelValue, delta.y, height)
                                            hudVolume = levelValue
                                            latestActions.volume = levelValue
                                        }
                                        ActiveDrag.None -> Unit
                                    }
                                }
                            }
                        } finally {
                            if (mode != ActiveDrag.None) {
                                activeDrag = ActiveDrag.None
                                hudHideTick++
                                interactionTick++
                            }
                        }
                    }
                },
        )

        // Overlay scrims + controls (insets apply only here, never to the video).
        AnimatedVisibility(
            visible = overlayActuallyShown,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top scrim
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(120.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(OpenRPlayerColors.ScrimTop, Color.Transparent),
                            ),
                        ),
                )
                // Bottom scrim (only needed when controls bar is present)
                if (state.status == Status.Ready) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(150.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, OpenRPlayerColors.ScrimBottom),
                                ),
                            ),
                    )
                }

                if (state.status == Status.Ready && !state.buffering && activeDrag != ActiveDrag.Horizontal) {
                    CenterTransportControls(
                        paused = state.paused,
                        canSeek = canSeek,
                        onSkipBack = {
                            actions.skip(-10.0)
                            interactionTick++
                        },
                        onTogglePause = {
                            actions.togglePause()
                            interactionTick++
                        },
                        onSkipForward = {
                            actions.skip(10.0)
                            interactionTick++
                        },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .testTag("player_center_controls"),
                    )
                }

                // Controls safe container
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                ) {
                    TopOverlayBar(
                        title = state.title,
                        badge = state.badge,
                        filled = state.filled,
                        showPlayerActions = state.status == Status.Ready,
                        onBack = { actions.close() },
                        onLock = {
                            locked = true
                            controlsVisible = false
                            unlockHintVisible = true
                            unlockHintTick++
                        },
                        onToggleFill = {
                            actions.setFilled(!state.filled)
                            interactionTick++
                        },
                        onMore = {
                            sheetSection = SheetSection.Speed
                            interactionTick++
                        },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .testTag("player_top_bar"),
                    )

                    if (state.status == Status.Ready) {
                        BottomOverlayBar(
                            position = state.position,
                            duration = state.duration,
                            buffered = state.buffered,
                            speed = state.speed,
                            isLive = isLive,
                            onScrubStateChanged = { scrubbing ->
                                isScrubbing = scrubbing
                                interactionTick++
                            },
                            onSeekCommit = { target ->
                                actions.seekTo(target)
                                interactionTick++
                            },
                            onOpenSheet = { section ->
                                sheetSection = section
                                interactionTick++
                            },
                            onPip = {
                                actions.enterPip()
                                interactionTick++
                            },
                            onRotate = {
                                actions.rotate()
                                interactionTick++
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .testTag("player_bottom_bar"),
                        )
                    }
                }
            }
        }

        // Loading / buffering spinner stays centered even if controls auto-hid.
        if (!locked && (state.status == Status.Loading || state.buffering)) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(OpenRPlayerColors.HudGlass)
                    .border(1.dp, OpenRPlayerColors.HudBorder, CircleShape)
                    .testTag("player_loading"),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = OpenRPlayerColors.AccentPrimary,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(32.dp),
                )
            }
        }

        // Error card
        if (state.status == Status.Error) {
            ErrorStateCard(
                message = state.error?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.playback_error_generic),
                onRetry = { actions.retry() },
                onBack = { actions.close() },
                modifier = Modifier
                    .align(Alignment.Center)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(24.dp)
                    .testTag("player_error_card"),
            )
        }

        // Ended state with Replay
        if (state.status == Status.Ended) {
            EndedReplayButton(
                onReplay = {
                    actions.seekTo(0.0)
                    if (state.paused) actions.togglePause()
                    controlsVisible = true
                    interactionTick++
                },
                modifier = Modifier
                    .align(Alignment.Center)
                    .testTag("player_replay_button"),
            )
        }

        // Double-tap visual feedback
        AnimatedVisibility(
            visible = !locked && doubleTapFeedback != null && state.status == Status.Ready,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            val zone = doubleTapFeedback
            Box(modifier = Modifier.fillMaxSize()) {
                when (zone) {
                    TapZone.Left -> DoubleTapPill(
                        label = stringResource(R.string.skip_minus_10),
                        iconRes = R.drawable.ic_back_10,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 48.dp)
                            .testTag("feedback_skip_back"),
                    )
                    TapZone.Right -> DoubleTapPill(
                        label = stringResource(R.string.skip_plus_10),
                        iconRes = R.drawable.ic_forward_10,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 48.dp)
                            .testTag("feedback_skip_forward"),
                    )
                    TapZone.Center -> Surface(
                        shape = CircleShape,
                        color = OpenRPlayerColors.HudGlass,
                        border = BorderStroke(1.dp, OpenRPlayerColors.HudBorder),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(72.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(
                                    if (state.paused) R.drawable.ic_pause else R.drawable.ic_play,
                                ),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                    null -> Unit
                }
            }
        }

        // Horizontal drag seek preview
        AnimatedVisibility(
            visible = activeDrag == ActiveDrag.Horizontal,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OpenRPlayerColors.HudGlass,
                border = BorderStroke(1.dp, OpenRPlayerColors.HudBorder),
            ) {
                Text(
                    text = "${formatDelta(dragDeltaSeconds)} → ${formatTime(dragPreviewPosition)}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TabularNumStyle,
                    color = OpenRPlayerColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }

        // Left vertical brightness HUD
        AnimatedVisibility(
            visible = showBrightnessHud && !locked,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = 18.dp),
        ) {
            VerticalGestureHud(
                iconRes = R.drawable.ic_sun,
                contentDesc = stringResource(R.string.cd_brightness),
                level = hudBrightness,
                percentLabel = null,
            )
        }

        // Right vertical volume HUD
        AnimatedVisibility(
            visible = showVolumeHud && !locked,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(end = 18.dp),
        ) {
            val speakerIcon = when {
                hudVolume <= 0.01f -> R.drawable.ic_speaker_mute
                hudVolume < 0.34f -> R.drawable.ic_speaker_1
                hudVolume < 0.67f -> R.drawable.ic_speaker_2
                else -> R.drawable.ic_speaker_3
            }
            VerticalGestureHud(
                iconRes = speakerIcon,
                contentDesc = stringResource(R.string.cd_volume),
                level = hudVolume,
                percentLabel = stringResource(R.string.percent_format, (hudVolume * 100f).roundToInt()),
            )
        }

        // Locked mode unlock button (only element shown when locked)
        AnimatedVisibility(
            visible = locked && unlockHintVisible,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(top = 18.dp),
        ) {
            Surface(
                onClick = {
                    locked = false
                    unlockHintVisible = false
                    controlsVisible = true
                    interactionTick++
                },
                shape = CircleShape,
                color = OpenRPlayerColors.HudGlass,
                border = BorderStroke(1.dp, OpenRPlayerColors.HudBorder),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("unlock_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lock_open),
                        contentDescription = stringResource(R.string.cd_unlock),
                        tint = OpenRPlayerColors.AccentPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.action_unlock),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = OpenRPlayerColors.TextPrimary,
                    )
                }
            }
        }
    }

    val openSection = sheetSection
    if (openSection != null) {
        TracksSpeedSheet(
            state = state,
            actions = actions,
            initialSection = openSection,
            onDismiss = {
                sheetSection = null
                interactionTick++
            },
        )
    }
}

@Composable
private fun TopOverlayBar(
    title: String,
    badge: String,
    filled: Boolean,
    showPlayerActions: Boolean,
    onBack: () -> Unit,
    onLock: () -> Unit,
    onToggleFill: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_arrow_back),
                contentDescription = stringResource(R.string.cd_back),
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(2.dp))
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            // In portrait the title needs the room more.
            if (badge.isNotBlank() && LocalConfiguration.current.screenWidthDp >= 460) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = badge,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = OpenRPlayerColors.TextPrimary,
                    maxLines = 1,
                    modifier = Modifier
                        .background(Color(0x2EFFFFFF), RoundedCornerShape(6.dp))
                        .border(0.75.dp, Color(0x26FFFFFF), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }
        if (showPlayerActions) {
            IconButton(
                onClick = onLock,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("lock_button"),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lock),
                    contentDescription = stringResource(R.string.cd_lock),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = onToggleFill, modifier = Modifier.size(48.dp)) {
                Icon(
                    painter = painterResource(
                        if (filled) R.drawable.ic_aspect_fill else R.drawable.ic_aspect_fit,
                    ),
                    contentDescription = stringResource(
                        if (filled) R.string.cd_fit_video else R.string.cd_fill_video,
                    ),
                    tint = if (filled) OpenRPlayerColors.AccentPrimary else Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(onClick = onMore, modifier = Modifier.size(48.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_more_vert),
                    contentDescription = stringResource(R.string.cd_more_options),
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun CenterTransportControls(
    paused: Boolean,
    canSeek: Boolean,
    onSkipBack: () -> Unit,
    onTogglePause: () -> Unit,
    onSkipForward: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(32.dp),
    ) {
        if (canSeek) {
            GlassCircleButton(
                sizeDp = 52,
                contentDesc = stringResource(R.string.cd_skip_back_10),
                onClick = onSkipBack,
            ) {
                SkipTenGlyph(forward = false)
            }
        }
        GlassCircleButton(
            sizeDp = 68,
            contentDesc = stringResource(if (paused) R.string.cd_play else R.string.cd_pause),
            onClick = onTogglePause,
            modifier = Modifier.testTag("play_pause_button"),
        ) {
            Icon(
                painter = painterResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .size(28.dp)
                    .offset(x = if (paused) 2.dp else 0.dp),
            )
        }
        if (canSeek) {
            GlassCircleButton(
                sizeDp = 52,
                contentDesc = stringResource(R.string.cd_skip_forward_10),
                onClick = onSkipForward,
            ) {
                SkipTenGlyph(forward = true)
            }
        }
    }
}

@Composable
private fun GlassCircleButton(
    sizeDp: Int,
    contentDesc: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = OpenRPlayerColors.HudGlass,
        border = BorderStroke(1.dp, OpenRPlayerColors.HudBorder),
        modifier = modifier
            .size(sizeDp.dp)
            .semantics { contentDescription = contentDesc },
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun SkipTenGlyph(forward: Boolean) {
    Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(if (forward) R.drawable.ic_forward_10 else R.drawable.ic_back_10),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.fillMaxSize(),
        )
        Text(
            text = "10",
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            style = TabularNumStyle,
            color = Color.White,
            modifier = Modifier.offset(y = 2.dp),
        )
    }
}

@Composable
private fun BottomOverlayBar(
    position: Double,
    duration: Double,
    buffered: Double,
    speed: Double,
    isLive: Boolean,
    onScrubStateChanged: (Boolean) -> Unit,
    onSeekCommit: (Double) -> Unit,
    onOpenSheet: (SheetSection) -> Unit,
    onPip: () -> Unit,
    onRotate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var localScrubbing by remember { mutableStateOf(false) }
    var localScrubPosition by remember { mutableDoubleStateOf(position) }

    val displayPosition = if (localScrubbing) localScrubPosition else position
    val speedLabel = formatSpeedLabel(speed)
    val speedCd = stringResource(R.string.cd_speed, speedLabel)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        val compact = maxWidth < 460.dp

        Column(modifier = Modifier.fillMaxWidth()) {
            if (!isLive && duration > 0.0) {
                PlayerScrubber(
                    position = displayPosition,
                    buffered = buffered,
                    duration = duration,
                    isScrubbing = localScrubbing,
                    onScrubStart = { target ->
                        localScrubbing = true
                        localScrubPosition = target
                        onScrubStateChanged(true)
                    },
                    onScrubMove = { target ->
                        localScrubPosition = target
                    },
                    onScrubEnd = { target ->
                        localScrubbing = false
                        localScrubPosition = target
                        onScrubStateChanged(false)
                        onSeekCommit(target)
                    },
                    onScrubCancel = {
                        localScrubbing = false
                        onScrubStateChanged(false)
                    },
                    onAccessibilitySeek = onSeekCommit,
                )
            }

            if (compact) {
                // Keep timestamp on its own line so every button retains a 48dp touch target at 360dp.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TimeOrLiveIndicator(isLive = isLive, position = displayPosition, duration = duration)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    SpeedPill(
                        label = speedLabel,
                        contentDesc = speedCd,
                        onClick = { onOpenSheet(SheetSection.Speed) },
                    )
                    Spacer(Modifier.width(4.dp))
                    BottomIconButtons(
                        onOpenSubtitles = { onOpenSheet(SheetSection.Subtitles) },
                        onOpenAudio = { onOpenSheet(SheetSection.Audio) },
                        onPip = onPip,
                        onRotate = onRotate,
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.padding(start = 4.dp)) {
                        TimeOrLiveIndicator(isLive = isLive, position = displayPosition, duration = duration)
                    }
                    Spacer(Modifier.weight(1f))
                    SpeedPill(
                        label = speedLabel,
                        contentDesc = speedCd,
                        onClick = { onOpenSheet(SheetSection.Speed) },
                    )
                    Spacer(Modifier.width(4.dp))
                    BottomIconButtons(
                        onOpenSubtitles = { onOpenSheet(SheetSection.Subtitles) },
                        onOpenAudio = { onOpenSheet(SheetSection.Audio) },
                        onPip = onPip,
                        onRotate = onRotate,
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeOrLiveIndicator(
    isLive: Boolean,
    position: Double,
    duration: Double,
) {
    if (isLive) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(CircleShape)
                .background(OpenRPlayerColors.HudGlass)
                .border(1.dp, OpenRPlayerColors.HudBorder, CircleShape)
                .padding(horizontal = 10.dp, vertical = 4.dp)
                .testTag("live_badge"),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(OpenRPlayerColors.LiveDot, CircleShape),
            )
            Text(
                text = stringResource(R.string.badge_live),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                color = Color.White,
            )
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatTime(position),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                style = TabularNumStyle,
                color = OpenRPlayerColors.TextPrimary,
            )
            Text(
                text = " / ${formatTime(duration)}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                style = TabularNumStyle,
                color = Color(0xCCFAFAFA),
            )
        }
    }
}

@Composable
private fun SpeedPill(
    label: String,
    contentDesc: String,
    onClick: () -> Unit,
) {
    // The touch target is 48dp high, the pill itself is slimmer.
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = contentDesc }
            .testTag("speed_pill"),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            style = TabularNumStyle,
            color = OpenRPlayerColors.TextPrimary,
            modifier = Modifier
                .background(Color(0x33FFFFFF), CircleShape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun BottomIconButtons(
    onOpenSubtitles: () -> Unit,
    onOpenAudio: () -> Unit,
    onPip: () -> Unit,
    onRotate: () -> Unit,
) {
    IconButton(onClick = onOpenSubtitles, modifier = Modifier.size(48.dp)) {
        Icon(
            painter = painterResource(R.drawable.ic_subtitles),
            contentDescription = stringResource(R.string.cd_subtitles),
            tint = Color.White,
            modifier = Modifier.size(22.dp),
        )
    }
    IconButton(onClick = onOpenAudio, modifier = Modifier.size(48.dp)) {
        Icon(
            painter = painterResource(R.drawable.ic_audio_track),
            contentDescription = stringResource(R.string.cd_audio_track),
            tint = Color.White,
            modifier = Modifier.size(21.dp),
        )
    }
    IconButton(onClick = onPip, modifier = Modifier.size(48.dp)) {
        Icon(
            painter = painterResource(R.drawable.ic_pip_enter),
            contentDescription = stringResource(R.string.cd_pip),
            tint = Color.White,
            modifier = Modifier.size(21.dp),
        )
    }
    IconButton(onClick = onRotate, modifier = Modifier.size(48.dp)) {
        Icon(
            painter = painterResource(R.drawable.ic_rotate),
            contentDescription = stringResource(R.string.cd_rotate),
            tint = Color.White,
            modifier = Modifier.size(21.dp),
        )
    }
}

@Composable
private fun PlayerScrubber(
    position: Double,
    buffered: Double,
    duration: Double,
    isScrubbing: Boolean,
    onScrubStart: (Double) -> Unit,
    onScrubMove: (Double) -> Unit,
    onScrubEnd: (Double) -> Unit,
    onScrubCancel: () -> Unit,
    onAccessibilitySeek: (Double) -> Unit,
) {
    val latestDuration by rememberUpdatedState(duration)
    val latestOnStart by rememberUpdatedState(onScrubStart)
    val latestOnMove by rememberUpdatedState(onScrubMove)
    val latestOnEnd by rememberUpdatedState(onScrubEnd)
    val latestOnCancel by rememberUpdatedState(onScrubCancel)

    val playedFraction = progressFraction(position, duration)
    val bufferedFraction = progressFraction(maxOf(position, buffered), duration)
    val scrubberCd = stringResource(R.string.cd_scrubber)
    val stateDesc = stringResource(R.string.scrubber_state_desc, formatTime(position), formatTime(duration))

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("player_scrubber")
            .semantics(mergeDescendants = true) {
                contentDescription = scrubberCd
                stateDescription = stateDesc
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = playedFraction,
                    range = 0f..1f,
                )
                setProgress { target ->
                    val clamped = target.coerceIn(0f, 1f)
                    onAccessibilitySeek(clamped * duration)
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val padPx = 8.dp.toPx()
                    val trackWidth = (size.width - padPx * 2f).coerceAtLeast(1f)
                    fun xToPos(x: Float): Double {
                        val frac = ((x - padPx) / trackWidth).coerceIn(0f, 1f)
                        return frac * latestDuration
                    }
                    var latestTarget = xToPos(down.position.x)
                    latestOnStart(latestTarget)
                    var finished = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                latestOnEnd(latestTarget)
                                finished = true
                                break
                            }
                            change.consume()
                            latestTarget = xToPos(change.position.x)
                            latestOnMove(latestTarget)
                        }
                    } finally {
                        if (!finished) latestOnCancel()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp),
        ) {
            val padPx = 8.dp.toPx()
            val trackWidth = (size.width - padPx * 2f).coerceAtLeast(1f)
            val trackHeight = if (isScrubbing) 4.5.dp.toPx() else 3.dp.toPx()
            val centerY = size.height / 2f
            val topY = centerY - trackHeight / 2f
            val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

            // Unplayed track
            drawRoundRect(
                color = OpenRPlayerColors.TrackInactive,
                topLeft = Offset(padPx, topY),
                size = Size(trackWidth, trackHeight),
                cornerRadius = corner,
            )
            // Buffered track
            if (bufferedFraction > 0f) {
                drawRoundRect(
                    color = OpenRPlayerColors.TrackBuffered,
                    topLeft = Offset(padPx, topY),
                    size = Size(trackWidth * bufferedFraction, trackHeight),
                    cornerRadius = corner,
                )
            }
            // Played ember track
            if (playedFraction > 0f) {
                drawRoundRect(
                    color = OpenRPlayerColors.AccentPrimary,
                    topLeft = Offset(padPx, topY),
                    size = Size(trackWidth * playedFraction, trackHeight),
                    cornerRadius = corner,
                )
            }
            // Thumb dot
            val thumbRadius = if (isScrubbing) 8.dp.toPx() else 6.5.dp.toPx()
            drawCircle(
                color = Color.White,
                radius = thumbRadius,
                center = Offset(padPx + trackWidth * playedFraction, centerY),
            )
        }
    }
}

@Composable
private fun VerticalGestureHud(
    iconRes: Int,
    contentDesc: String,
    level: Float,
    percentLabel: String?,
) {
    Column(
        modifier = Modifier
            .width(44.dp)
            .clip(CircleShape)
            .background(OpenRPlayerColors.HudGlass)
            .border(1.dp, OpenRPlayerColors.HudBorder, CircleShape)
            .padding(vertical = 12.dp)
            .semantics { contentDescription = contentDesc },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .width(5.dp)
                .height(112.dp)
                .clip(CircleShape)
                .background(Color(0x38FFFFFF)),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(level.coerceIn(0f, 1f))
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
        if (percentLabel != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = percentLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                style = TabularNumStyle,
                color = Color.White,
            )
        }
    }
}

@Composable
private fun DoubleTapPill(
    label: String,
    iconRes: Int,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OpenRPlayerColors.HudGlass,
        border = BorderStroke(1.dp, OpenRPlayerColors.HudBorder),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                style = TabularNumStyle,
                color = Color.White,
            )
        }
    }
}

@Composable
private fun ErrorStateCard(
    message: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = OpenRPlayerColors.BgElevated.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, OpenRPlayerColors.BorderRim),
        modifier = modifier.widthIn(max = 360.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.playback_error_title),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = OpenRPlayerColors.TextPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = message,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = OpenRPlayerColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = onBack,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, OpenRPlayerColors.BorderRim),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = OpenRPlayerColors.TextPrimary,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.cd_back))
                }
                Button(
                    onClick = onRetry,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OpenRPlayerColors.AccentPrimary,
                        contentColor = OpenRPlayerColors.BgCanvas,
                    ),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_retry),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun EndedReplayButton(
    onReplay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val replayCd = stringResource(R.string.cd_replay)
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            onClick = onReplay,
            shape = CircleShape,
            color = OpenRPlayerColors.HudGlass,
            border = BorderStroke(1.dp, OpenRPlayerColors.HudBorder),
            modifier = Modifier
                .size(72.dp)
                .semantics { contentDescription = replayCd },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_replay),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.action_replay),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
        )
    }
}
