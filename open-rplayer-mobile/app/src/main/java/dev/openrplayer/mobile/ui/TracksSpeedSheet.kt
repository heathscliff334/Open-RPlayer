package dev.openrplayer.mobile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.openrplayer.mobile.R
import dev.openrplayer.mobile.player.PlayerActions
import dev.openrplayer.mobile.player.PlayerState
import dev.openrplayer.mobile.player.Track

internal enum class SheetSection { Speed, Audio, Subtitles }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TracksSpeedSheet(
    state: PlayerState,
    actions: PlayerActions,
    initialSection: SheetSection,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OpenRPlayerColors.BgElevated,
        contentColor = OpenRPlayerColors.TextPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 10.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color(0x40FFFFFF)),
            )
        },
        scrimColor = Color(0x88000000),
    ) {
        TracksSpeedSheetContent(
            state = state,
            actions = actions,
            initialSection = initialSection,
            onDismiss = onDismiss,
        )
    }
}

@Composable
internal fun TracksSpeedSheetContent(
    state: PlayerState,
    actions: PlayerActions,
    initialSection: SheetSection,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val audioIndex = 2
    val subtitleIndex = audioIndex + 1 + maxOf(1, state.audioTracks.size)

    LaunchedEffect(initialSection) {
        val target = when (initialSection) {
            SheetSection.Speed -> 0
            SheetSection.Audio -> audioIndex
            SheetSection.Subtitles -> subtitleIndex
        }
        listState.scrollToItem(target)
    }

    val noSubSelected = state.subtitleTracks.none { it.selected }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .testTag("tracks_speed_sheet"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
    ) {
        item(key = "speed_header") {
            SectionHeader(text = stringResource(R.string.sheet_speed_header))
            Spacer(Modifier.height(10.dp))
        }

        item(key = "speed_grid") {
            SpeedChipGrid(
                currentSpeed = state.speed,
                onSelect = { actions.setSpeed(it) },
            )
            Spacer(Modifier.height(22.dp))
        }

        item(key = "audio_header") {
            SectionHeader(text = stringResource(R.string.sheet_audio_header))
            Spacer(Modifier.height(8.dp))
        }

        if (state.audioTracks.isEmpty()) {
            item(key = "audio_empty") {
                Text(
                    text = stringResource(R.string.sheet_no_audio_tracks),
                    fontSize = 13.sp,
                    color = OpenRPlayerColors.TextSecondary,
                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                )
            }
        } else {
            items(state.audioTracks, key = { "audio_${it.id}" }) { track ->
                TrackRadioRow(
                    text = formatTrackText(track),
                    selected = track.selected,
                    onClick = { actions.selectAudio(track.id) },
                )
            }
        }

        item(key = "sub_header") {
            Spacer(Modifier.height(20.dp))
            SectionHeader(text = stringResource(R.string.sheet_subtitles_header))
            Spacer(Modifier.height(8.dp))
        }

        items(state.subtitleTracks, key = { "sub_${it.id}" }) { track ->
            TrackRadioRow(
                text = formatTrackText(track),
                selected = track.selected,
                onClick = { actions.selectSubtitle(track.id) },
            )
        }

        item(key = "sub_off") {
            TrackRadioRow(
                text = stringResource(R.string.sheet_off),
                selected = noSubSelected,
                onClick = { actions.selectSubtitle(null) },
            )
        }

        item(key = "sub_load_external") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        onDismiss()
                        actions.pickSubtitle()
                    }
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = stringResource(R.string.sheet_load_external_sub),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OpenRPlayerColors.AccentHighlight,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.66.sp,
        color = OpenRPlayerColors.TextSecondary,
    )
}

@Composable
private fun SpeedChipGrid(
    currentSpeed: Double,
    onSelect: (Double) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PlaybackSpeeds.chunked(3).forEach { rowSpeeds ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowSpeeds.forEach { speed ->
                    val active = isSpeedSelected(currentSpeed, speed)
                    Surface(
                        onClick = { onSelect(speed) },
                        shape = CircleShape,
                        color = if (active) OpenRPlayerColors.AccentPrimary else OpenRPlayerColors.BgChip,
                        border = if (active) null else BorderStroke(1.dp, OpenRPlayerColors.BorderSubtle),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .semantics { selected = active },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = formatSpeedChip(speed),
                                fontSize = 14.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) OpenRPlayerColors.BgCanvas else OpenRPlayerColors.TextPrimary,
                                style = TabularNumStyle,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackRadioRow(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) OpenRPlayerColors.AccentContainer else Color.Transparent)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) OpenRPlayerColors.TextPrimary else Color(0xFFD4D4D8),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        RadioIndicator(selected = selected)
    }
}

@Composable
private fun RadioIndicator(selected: Boolean) {
    val ringColor = if (selected) OpenRPlayerColors.AccentPrimary else Color(0xFF71717A)
    Box(
        modifier = Modifier
            .size(20.dp)
            .border(width = 1.8.dp, color = ringColor, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(OpenRPlayerColors.AccentPrimary, CircleShape),
            )
        }
    }
}

private fun formatTrackText(track: Track): String =
    if (track.detail.isNotBlank()) "${track.label} · ${track.detail}" else track.label
