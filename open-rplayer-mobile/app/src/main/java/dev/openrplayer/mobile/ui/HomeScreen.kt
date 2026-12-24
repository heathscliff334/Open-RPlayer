package dev.openrplayer.mobile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.openrplayer.mobile.BuildConfig
import dev.openrplayer.mobile.R
import dev.openrplayer.mobile.player.RecentVideo

/** [onOpenUrl] returns false when the address is refused, so that the dialog can say so. */
@Composable
fun HomeScreen(
    /** Newest first. */
    recent: List<RecentVideo>,
    onOpenFile: () -> Unit,
    onOpenUrl: (String) -> Boolean,
    onPlay: (RecentVideo) -> Unit,
    onRemove: (RecentVideo) -> Unit,
    onClearHistory: () -> Unit,
) {
    var searchActive by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showUrlDialog by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showClearConfirm by rememberSaveable { mutableStateOf(false) }

    val nowMillis = remember(recent) { System.currentTimeMillis() }

    val filteredRecent = remember(recent, searchActive, searchQuery) {
        if (!searchActive || searchQuery.isBlank()) {
            recent
        } else {
            val q = searchQuery.trim()
            recent.filter { it.title.contains(q, ignoreCase = true) }
        }
    }

    val heroVideo = remember(recent, searchActive, searchQuery) {
        if (searchActive && searchQuery.isNotBlank()) null
        else recent.firstOrNull { it.position != null }
    }

    val listItems = remember(filteredRecent, heroVideo) {
        if (heroVideo == null) filteredRecent
        else filteredRecent.filter { it.uri != heroVideo.uri || it.openedAt != heroVideo.openedAt }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenRPlayerColors.BgCanvas)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            HomeTopBar(
                searchActive = searchActive,
                searchQuery = searchQuery,
                onSearchToggle = {
                    searchActive = !searchActive
                    if (!searchActive) searchQuery = ""
                },
                onSearchQueryChange = { searchQuery = it },
                onSettingsClick = { showSettings = true },
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    recent.isEmpty() -> EmptyHomeState(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = 84.dp),
                    )
                    searchActive && searchQuery.isNotBlank() && filteredRecent.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 32.dp, vertical = 48.dp)
                                .padding(bottom = 84.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.search_no_results),
                                fontSize = 14.sp,
                                color = OpenRPlayerColors.TextSecondary,
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("recent_list"),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 96.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (heroVideo != null) {
                                item(key = "hero_header") {
                                    Text(
                                        text = stringResource(R.string.section_continue_watching),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = OpenRPlayerColors.TextSecondary,
                                        modifier = Modifier.padding(top = 2.dp, bottom = 2.dp),
                                    )
                                }
                                item(key = "hero_${heroVideo.uri}") {
                                    ContinueWatchingHeroCard(
                                        video = heroVideo,
                                        onPlay = { onPlay(heroVideo) },
                                        onRemove = { onRemove(heroVideo) },
                                    )
                                }
                            }

                            if (listItems.isNotEmpty()) {
                                item(key = "recent_header") {
                                    Text(
                                        text = stringResource(R.string.section_recent_files),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = OpenRPlayerColors.TextSecondary,
                                        modifier = Modifier.padding(
                                            top = if (heroVideo != null) 12.dp else 2.dp,
                                            bottom = 2.dp,
                                        ),
                                    )
                                }
                                items(
                                    items = listItems,
                                    key = { "row_${it.uri}_${it.openedAt}" },
                                ) { video ->
                                    RecentVideoRow(
                                        video = video,
                                        nowMillis = nowMillis,
                                        onPlay = { onPlay(video) },
                                        onRemove = { onRemove(video) },
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom action bar with soft gradient fade so scrolled rows tuck cleanly beneath.
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    OpenRPlayerColors.BgCanvas.copy(alpha = 0.92f),
                                    OpenRPlayerColors.BgCanvas,
                                ),
                            ),
                        )
                        .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 14.dp),
                ) {
                    BottomActionBar(
                        onOpenFile = onOpenFile,
                        onOpenUrl = { showUrlDialog = true },
                    )
                }
            }
        }
    }

    if (showUrlDialog) {
        OpenUrlDialog(
            onDismiss = { showUrlDialog = false },
            onSubmit = { url ->
                val accepted = onOpenUrl(url)
                if (accepted) showUrlDialog = false
                accepted
            },
        )
    }

    if (showSettings) {
        SettingsSheet(
            hasHistory = recent.isNotEmpty(),
            onDismiss = { showSettings = false },
            onClearHistoryClick = {
                showSettings = false
                showClearConfirm = true
            },
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = OpenRPlayerColors.BgElevated,
            titleContentColor = OpenRPlayerColors.TextPrimary,
            textContentColor = OpenRPlayerColors.TextSecondary,
            shape = RoundedCornerShape(20.dp),
            title = { Text(stringResource(R.string.settings_confirm_clear_title)) },
            text = { Text(stringResource(R.string.settings_confirm_clear_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearHistory()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_clear),
                        color = OpenRPlayerColors.DangerText,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = OpenRPlayerColors.TextSecondary,
                    )
                }
            },
        )
    }
}

@Composable
private fun HomeTopBar(
    searchActive: Boolean,
    searchQuery: String,
    onSearchToggle: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSettingsClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (searchActive) {
            IconButton(
                onClick = onSearchToggle,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.cd_close_search),
                    tint = OpenRPlayerColors.TextPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        text = stringResource(R.string.search_placeholder),
                        color = OpenRPlayerColors.TextSecondary,
                        fontSize = 14.sp,
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OpenRPlayerColors.AccentPrimary,
                    unfocusedBorderColor = OpenRPlayerColors.BorderSubtle,
                    focusedContainerColor = OpenRPlayerColors.BgSurface,
                    unfocusedContainerColor = OpenRPlayerColors.BgSurface,
                    focusedTextColor = OpenRPlayerColors.TextPrimary,
                    unfocusedTextColor = OpenRPlayerColors.TextPrimary,
                    cursorColor = OpenRPlayerColors.AccentPrimary,
                ),
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_xmark),
                                contentDescription = stringResource(R.string.cd_clear_search),
                                tint = OpenRPlayerColors.TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp)
                    .testTag("search_input"),
            )
        } else {
            Image(
                painter = painterResource(R.drawable.ic_app_logo),
                contentDescription = null,
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.app_name),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.36).sp,
                color = OpenRPlayerColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onSearchToggle,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = stringResource(R.string.cd_search),
                    tint = OpenRPlayerColors.TextPrimary,
                    modifier = Modifier.size(21.dp),
                )
            }
            IconButton(
                onClick = onSettingsClick,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_settings),
                    contentDescription = stringResource(R.string.cd_settings),
                    tint = OpenRPlayerColors.TextPrimary,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContinueWatchingHeroCard(
    video: RecentVideo,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val reqW = with(density) { 360.dp.roundToPx() }
    val reqH = with(density) { 208.dp.roundToPx() }

    val progress = progressFraction(video.position ?: 0.0, video.duration)
    val remaining = resumeRemainingFormatted(video.position, video.duration)
    val metaText = buildList {
        if (remaining != null) add(stringResource(R.string.time_left_format, remaining))
        if (video.detail.isNotBlank()) add(video.detail)
    }.joinToString(" · ")
    val resumeDesc = stringResource(R.string.cd_resume_video, video.title)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hero_card"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9.2f)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, OpenRPlayerColors.BorderSubtle, RoundedCornerShape(16.dp))
                .semantics { contentDescription = resumeDesc }
                .combinedClickable(
                    onClick = onPlay,
                    onLongClick = { menuExpanded = true },
                ),
        ) {
            ThumbnailImage(
                file = video.thumbnail,
                seedKey = video.uri,
                reqWidthPx = reqW,
                reqHeightPx = reqH,
                modifier = Modifier.fillMaxSize(),
            )

            // Bottom dark scrim keeps title and metadata legible over bright frames.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.55f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xD9090808)),
                        ),
                    ),
            )

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 14.dp, bottom = 16.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = OpenRPlayerColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (metaText.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = metaText,
                            fontSize = 12.sp,
                            color = OpenRPlayerColors.TextSecondary,
                            style = TabularNumStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Surface(
                    shape = CircleShape,
                    color = Color.White,
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_play),
                            contentDescription = null,
                            tint = OpenRPlayerColors.BgCanvas,
                            modifier = Modifier
                                .size(17.dp)
                                .padding(start = 2.dp),
                        )
                    }
                }
            }

            if (progress > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color(0x40FFFFFF)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .background(OpenRPlayerColors.AccentPrimary),
                    )
                }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            containerColor = OpenRPlayerColors.BgElevated,
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.action_remove_recent),
                        color = OpenRPlayerColors.TextPrimary,
                    )
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete),
                        contentDescription = null,
                        tint = OpenRPlayerColors.DangerText,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    menuExpanded = false
                    onRemove()
                },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentVideoRow(
    video: RecentVideo,
    nowMillis: Long,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val reqW = with(density) { 104.dp.roundToPx() }
    val reqH = with(density) { 65.dp.roundToPx() }

    val progress = video.position?.let { progressFraction(it, video.duration) } ?: 0f
    val ageLabel = relativeAgeString(relativeAge(video.openedAt, nowMillis))
    val metaText = buildList {
        if (video.detail.isNotBlank()) add(video.detail)
        add(ageLabel)
    }.joinToString(" · ")

    Box(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 76.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(OpenRPlayerColors.BgCardRow)
                .border(1.dp, Color(0x0FFFFFFF), RoundedCornerShape(12.dp))
                .combinedClickable(
                    onClick = onPlay,
                    onLongClick = { menuExpanded = true },
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(96.dp)
                        .aspectRatio(16f / 10f)
                        .clip(RoundedCornerShape(8.dp))
                        .border(0.75.dp, OpenRPlayerColors.BorderSubtle, RoundedCornerShape(8.dp)),
                ) {
                    ThumbnailImage(
                        file = video.thumbnail,
                        seedKey = video.uri,
                        reqWidthPx = reqW,
                        reqHeightPx = reqH,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (video.duration > 0.0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xC7000000))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = formatTime(video.duration),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                style = TabularNumStyle,
                                color = Color.White,
                            )
                        }
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = OpenRPlayerColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = metaText,
                        fontSize = 12.sp,
                        color = OpenRPlayerColors.TextSecondary,
                        style = TabularNumStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (progress > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 116.dp, end = 12.dp, bottom = 6.dp)
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(Color(0x24FFFFFF)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .background(OpenRPlayerColors.AccentPrimary),
                    )
                }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            containerColor = OpenRPlayerColors.BgElevated,
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.action_remove_recent),
                        color = OpenRPlayerColors.TextPrimary,
                    )
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete),
                        contentDescription = null,
                        tint = OpenRPlayerColors.DangerText,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    menuExpanded = false
                    onRemove()
                },
            )
        }
    }
}

@Composable
private fun EmptyHomeState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_app_logo),
            contentDescription = null,
            modifier = Modifier
                .size(64.dp)
                .alpha(0.88f)
                .clip(RoundedCornerShape(16.dp)),
        )
        Spacer(Modifier.height(18.dp))
        Text(
            text = stringResource(R.string.empty_title),
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = OpenRPlayerColors.TextPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.empty_body),
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = OpenRPlayerColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BottomActionBar(
    onOpenFile: () -> Unit,
    onOpenUrl: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(
            onClick = onOpenFile,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = OpenRPlayerColors.AccentPrimary,
                contentColor = OpenRPlayerColors.BgCanvas,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 50.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_folder),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.action_open_file),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }

        OutlinedButton(
            onClick = onOpenUrl,
            shape = CircleShape,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = OpenRPlayerColors.BgSurface,
                contentColor = OpenRPlayerColors.TextPrimary,
            ),
            border = BorderStroke(1.dp, OpenRPlayerColors.BorderRim),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 50.dp)
                .testTag("open_url_button"),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_link),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.action_open_url),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun OpenUrlDialog(
    onDismiss: () -> Unit,
    onSubmit: (String) -> Boolean,
) {
    var url by rememberSaveable { mutableStateOf("") }
    var hasError by rememberSaveable { mutableStateOf(false) }

    val trySubmit = {
        val accepted = onSubmit(url.trim())
        hasError = !accepted
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OpenRPlayerColors.BgElevated,
        titleContentColor = OpenRPlayerColors.TextPrimary,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(
                text = stringResource(R.string.dialog_open_url_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        if (hasError) hasError = false
                    },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.dialog_open_url_placeholder),
                            color = OpenRPlayerColors.TextSecondary.copy(alpha = 0.7f),
                        )
                    },
                    isError = hasError,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { trySubmit() }),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OpenRPlayerColors.AccentPrimary,
                        unfocusedBorderColor = OpenRPlayerColors.BorderRim,
                        errorBorderColor = OpenRPlayerColors.DangerText,
                        focusedTextColor = OpenRPlayerColors.TextPrimary,
                        unfocusedTextColor = OpenRPlayerColors.TextPrimary,
                        cursorColor = OpenRPlayerColors.AccentPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("url_input"),
                )
                if (hasError) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.dialog_open_url_error),
                        fontSize = 12.sp,
                        color = OpenRPlayerColors.DangerText,
                        modifier = Modifier.testTag("url_error"),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = trySubmit,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = OpenRPlayerColors.AccentPrimary,
                    contentColor = OpenRPlayerColors.BgCanvas,
                ),
                modifier = Modifier.testTag("url_submit"),
            ) {
                Text(
                    text = stringResource(R.string.action_play),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = OpenRPlayerColors.TextSecondary,
                )
            }
        },
    )
}

private const val PRIVACY_POLICY_URL = "https://laurenscodes.space/privacy-policy/open-rplayer"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(
    hasHistory: Boolean,
    onDismiss: () -> Unit,
    onClearHistoryClick: () -> Unit,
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
                    .padding(top = 12.dp, bottom = 8.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color(0x40FFFFFF)),
            )
        },
        scrimColor = Color(0x88000000),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = OpenRPlayerColors.TextPrimary,
            )
            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = hasHistory, onClick = onClearHistoryClick)
                    .alpha(if (hasHistory) 1f else 0.45f)
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete),
                    contentDescription = null,
                    tint = OpenRPlayerColors.DangerText,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_clear_history),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = OpenRPlayerColors.TextPrimary,
                    )
                    Text(
                        text = stringResource(R.string.settings_clear_history_subtitle),
                        fontSize = 12.sp,
                        color = OpenRPlayerColors.TextSecondary,
                    )
                }
            }

            HorizontalDivider(
                color = OpenRPlayerColors.BorderSubtle,
                modifier = Modifier.padding(vertical = 10.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_version_label),
                    fontSize = 14.sp,
                    color = OpenRPlayerColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = BuildConfig.VERSION_NAME,
                    fontSize = 13.sp,
                    style = TabularNumStyle,
                    color = OpenRPlayerColors.TextSecondary,
                )
            }

            HorizontalDivider(
                color = OpenRPlayerColors.BorderSubtle,
                modifier = Modifier.padding(vertical = 10.dp),
            )

            val uriHandler = LocalUriHandler.current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { runCatching { uriHandler.openUri(PRIVACY_POLICY_URL) } }
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_privacy_policy),
                    fontSize = 14.sp,
                    color = OpenRPlayerColors.TextPrimary,
                )
            }

            HorizontalDivider(
                color = OpenRPlayerColors.BorderSubtle,
                modifier = Modifier.padding(vertical = 10.dp),
            )

            Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                Text(
                    text = stringResource(R.string.settings_licences_label),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.66.sp,
                    color = OpenRPlayerColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.settings_licences_body),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = OpenRPlayerColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun relativeAgeString(age: RelativeAge): String = when (age) {
    RelativeAge.JustNow -> stringResource(R.string.age_just_now)
    is RelativeAge.Minutes -> stringResource(R.string.age_minutes_ago, age.value)
    is RelativeAge.Hours -> stringResource(R.string.age_hours_ago, age.value)
    RelativeAge.Yesterday -> stringResource(R.string.age_yesterday)
    is RelativeAge.Days -> stringResource(R.string.age_days_ago, age.value)
}
