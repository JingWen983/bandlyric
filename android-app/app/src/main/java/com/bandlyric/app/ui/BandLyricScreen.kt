package com.bandlyric.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bandlyric.app.R
import com.bandlyric.app.data.BandLyricSettings
import com.bandlyric.app.model.NowPlayingSnapshot
import com.bandlyric.app.model.WearStatus
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.FavoritesFill
import top.yukonga.miuix.kmp.icon.symbol.JumpNext
import top.yukonga.miuix.kmp.icon.symbol.JumpPrevious
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.icon.symbol.Pause
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.XiaomiSmartBand
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

data class BandLyricUiState(
    val permissionGranted: Boolean,
    val batteryOptimized: Boolean,
    val serviceConnected: Boolean,
    val wearStatus: WearStatus,
    val snapshot: NowPlayingSnapshot?,
    val coverPreview: Bitmap?,
    val settings: BandLyricSettings,
    val diagnosticText: String
)

@Composable
fun BandLyricScreen(
    state: BandLyricUiState,
    snackbarHostState: SnackbarHostState,
    onOpenPermissionSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onConnectBand: () -> Unit,
    onResendSong: () -> Unit,
    onMediaAction: (String) -> Unit,
    onSendCoverChange: (Boolean) -> Unit,
    onUsePngChange: (Boolean) -> Unit,
    onThemeModeChange: (Int) -> Unit,
    onRefreshDiagnostic: () -> Unit,
    onCopyDiagnostic: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val layoutDirection = LocalLayoutDirection.current

    val themeItems = listOf(
        stringResource(R.string.theme_system),
        stringResource(R.string.theme_light),
        stringResource(R.string.theme_dark),
        stringResource(R.string.theme_monet),
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = stringResource(R.string.app_name),
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = {
            SnackbarHost(state = snackbarHostState)
        },
    ) { innerPadding ->
        val contentPadding = PaddingValues(
            start = innerPadding.calculateStartPadding(layoutDirection),
            top = innerPadding.calculateTopPadding(),
            end = innerPadding.calculateEndPadding(layoutDirection),
            bottom = innerPadding.calculateBottomPadding() + 16.dp,
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical(
                    onOffsetChanged = { scrollBehavior.state.overscrollOffset = it },
                )
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            overscrollEffect = null,
            contentPadding = contentPadding,
        ) {
            // 1. 连接与权限
            item(key = "section_connection") {
                SmallTitle(text = stringResource(R.string.section_connection))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    ArrowPreference(
                        title = stringResource(R.string.perm_title),
                        summary = stringResource(
                            if (state.permissionGranted) R.string.perm_granted else R.string.perm_missing,
                        ),
                        startAction = {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Settings, weight = SymbolWeights.Regular),
                                contentDescription = null,
                                tint = if (state.permissionGranted) {
                                    MiuixTheme.colorScheme.primary
                                } else {
                                    MiuixTheme.colorScheme.error
                                },
                                modifier = Modifier
                                    .padding(end = 12.dp)
                                    .size(24.dp),
                            )
                        },
                        onClick = onOpenPermissionSettings,
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    ArrowPreference(
                        title = stringResource(R.string.battery_title),
                        summary = stringResource(
                            if (state.batteryOptimized) R.string.battery_granted else R.string.battery_missing,
                        ),
                        startAction = {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Settings, weight = SymbolWeights.Regular),
                                contentDescription = null,
                                tint = if (state.batteryOptimized) {
                                    MiuixTheme.colorScheme.primary
                                } else {
                                    MiuixTheme.colorScheme.onSurfaceVariantActions
                                },
                                modifier = Modifier
                                    .padding(end = 12.dp)
                                    .size(24.dp),
                            )
                        },
                        onClick = onOpenBatterySettings,
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    val wear = state.wearStatus
                    val nodeLabel = wear.nodeId.ifBlank { stringResource(R.string.wear_node_none) }
                    val rxSuffix = if (wear.lastRx.isNotBlank()) " (${wear.lastRx})" else ""
                    val summaryLines = buildString {
                        append("节点：$nodeLabel · 监听：${wear.listenerState}")
                        append("\n已发/成功：${wear.sentCount}/${wear.okCount} · 已收指令：${wear.rxCount}$rxSuffix")
                        if (wear.lastRxRaw.isNotBlank()) {
                            append("\n最近原始RX：${wear.lastRxRaw}")
                        }
                        if (wear.lastError.isNotBlank()) {
                            append("\n错误：${wear.lastError}")
                        }
                    }

                    BasicComponent(
                        title = "${stringResource(R.string.wear_title_prefix)} · ${wear.state}",
                        summary = summaryLines,
                        startAction = {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.XiaomiSmartBand, weight = SymbolWeights.Regular),
                                contentDescription = null,
                                tint = when {
                                    wear.ready -> MiuixTheme.colorScheme.primary
                                    wear.lastError.isNotBlank() -> MiuixTheme.colorScheme.error
                                    else -> MiuixTheme.colorScheme.onSurfaceVariantActions
                                },
                                modifier = Modifier
                                    .padding(end = 12.dp)
                                    .size(24.dp),
                            )
                        },
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp, top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Button(
                            onClick = onConnectBand,
                            modifier = Modifier.weight(1f),
                            enabled = state.permissionGranted,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                        ) {
                            Text(
                                text = stringResource(R.string.wear_btn_connect),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Button(
                            onClick = onResendSong,
                            modifier = Modifier.weight(1f),
                            enabled = state.permissionGranted,
                            colors = ButtonDefaults.buttonColors(),
                        ) {
                            Text(
                                text = stringResource(R.string.wear_btn_resend),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // 2. 正在播放
            item(key = "section_now_playing") {
                val snap = state.snapshot
                SmallTitle(text = stringResource(R.string.section_now_playing))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    val coverBitmap = remember(state.coverPreview) {
                        state.coverPreview?.asImageBitmap()
                    }
                    val playingLabel = if (snap?.isPlaying == true) {
                        stringResource(R.string.song_playing)
                    } else {
                        stringResource(R.string.song_paused)
                    }
                    val songTitle = snap?.title?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.song_waiting)
                    val songSummary = if (snap != null && snap.songId.isNotBlank()) {
                        val coverText = snap.coverSummary.ifBlank { if (snap.hasCover) "已获取" else "无" }
                        "${snap.artist} · $playingLabel\n封面：$coverText · 背景：${snap.bgColor}"
                    } else {
                        stringResource(R.string.song_waiting_summary)
                    }

                    BasicComponent(
                        title = songTitle,
                        summary = songSummary,
                        startAction = {
                            Box(
                                modifier = Modifier
                                    .padding(end = 12.dp)
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MiuixTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (coverBitmap != null) {
                                    Image(
                                        bitmap = coverBitmap,
                                        contentDescription = stringResource(R.string.cd_cover),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Music1, weight = SymbolWeights.Regular),
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                        },
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    val lyricCount = snap?.lyricCount ?: 0
                    BasicComponent(
                        title = if (lyricCount > 0) {
                            stringResource(R.string.lyric_title_ok, lyricCount)
                        } else {
                            stringResource(R.string.lyric_title_empty)
                        },
                        summary = if (lyricCount > 0) {
                            snap?.firstLyricPreview.orEmpty().ifBlank { "已解析时间轴歌词" }
                        } else {
                            stringResource(R.string.lyric_hint_empty)
                        },
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    // Playback & favorite controls
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val hasSession = snap != null && snap.songId.isNotBlank()
                        IconButton(
                            onClick = { onMediaAction("prev") },
                            enabled = hasSession,
                            minWidth = 48.dp,
                            minHeight = 48.dp,
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.JumpPrevious, weight = SymbolWeights.Medium),
                                contentDescription = stringResource(R.string.cd_prev),
                                modifier = Modifier.size(24.dp),
                            )
                        }

                        IconButton(
                            onClick = { onMediaAction("play_pause") },
                            enabled = hasSession,
                            backgroundColor = MiuixTheme.colorScheme.primary,
                            cornerRadius = 24.dp,
                            minWidth = 52.dp,
                            minHeight = 52.dp,
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(
                                    if (snap?.isPlaying == true) MiuixIcons.Symbol.Pause else MiuixIcons.Symbol.Play,
                                    weight = SymbolWeights.Medium,
                                ),
                                contentDescription = stringResource(
                                    if (snap?.isPlaying == true) R.string.cd_pause else R.string.cd_play,
                                ),
                                tint = MiuixTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(26.dp),
                            )
                        }

                        IconButton(
                            onClick = { onMediaAction("next") },
                            enabled = hasSession,
                            minWidth = 48.dp,
                            minHeight = 48.dp,
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.JumpNext, weight = SymbolWeights.Medium),
                                contentDescription = stringResource(R.string.cd_next),
                                modifier = Modifier.size(24.dp),
                            )
                        }

                        val isLiked = snap?.isLiked == true
                        IconButton(
                            onClick = { onMediaAction("toggle_like") },
                            enabled = hasSession && (snap?.canLike == true),
                            backgroundColor = if (isLiked) {
                                MiuixTheme.colorScheme.errorContainer
                            } else {
                                Color.Unspecified
                            },
                            minWidth = 48.dp,
                            minHeight = 48.dp,
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(
                                    if (isLiked) MiuixIcons.Symbol.FavoritesFill else MiuixIcons.Symbol.Favorites,
                                    weight = SymbolWeights.Medium,
                                ),
                                contentDescription = stringResource(
                                    if (isLiked) R.string.cd_unlike else R.string.cd_like,
                                ),
                                tint = if (isLiked) {
                                    MiuixTheme.colorScheme.error
                                } else {
                                    MiuixTheme.colorScheme.onSurfaceVariantActions
                                },
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
            }

            // 3. 传输与外观
            item(key = "section_transfer") {
                SmallTitle(text = stringResource(R.string.section_transfer))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    SwitchPreference(
                        checked = state.settings.sendCover,
                        onCheckedChange = onSendCoverChange,
                        title = stringResource(R.string.pref_send_cover),
                        summary = stringResource(R.string.pref_send_cover_summary),
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    SwitchPreference(
                        checked = state.settings.usePngCover,
                        onCheckedChange = onUsePngChange,
                        enabled = state.settings.sendCover,
                        title = stringResource(R.string.pref_use_png),
                        summary = stringResource(
                            if (state.settings.sendCover) {
                                R.string.pref_use_png_summary
                            } else {
                                R.string.pref_use_png_disabled_summary
                            },
                        ),
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    OverlayDropdownPreference(
                        items = themeItems,
                        selectedIndex = state.settings.colorModeIndex,
                        title = stringResource(R.string.pref_theme),
                        onSelectedIndexChange = onThemeModeChange,
                    )
                }
            }

            // 4. 诊断信息
            item(key = "section_diagnostics") {
                SmallTitle(text = stringResource(R.string.section_diagnostics))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    ArrowPreference(
                        title = stringResource(R.string.diag_refresh),
                        summary = stringResource(R.string.diag_refresh_summary),
                        startAction = {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Refresh, weight = SymbolWeights.Regular),
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                modifier = Modifier
                                    .padding(end = 12.dp)
                                    .size(22.dp),
                            )
                        },
                        onClick = onRefreshDiagnostic,
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    ArrowPreference(
                        title = stringResource(R.string.diag_copy),
                        summary = stringResource(R.string.diag_copy_summary),
                        startAction = {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Copy, weight = SymbolWeights.Regular),
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                modifier = Modifier
                                    .padding(end = 12.dp)
                                    .size(22.dp),
                            )
                        },
                        onClick = onCopyDiagnostic,
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    SelectionContainer {
                        Text(
                            text = state.diagnosticText,
                            style = MiuixTheme.textStyles.footnote1.copy(fontFamily = FontFamily.Monospace),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}
