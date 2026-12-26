package com.bandlyric.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bandlyric.app.R
import com.bandlyric.app.data.BandLyricSettings
import com.bandlyric.app.model.NowPlayingSnapshot
import com.bandlyric.app.model.WearStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationBarDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.FavoritesFill
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.JumpNext
import top.yukonga.miuix.kmp.icon.symbol.JumpPrevious
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.icon.symbol.Pause
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.XiaomiSmartBand
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private enum class AppDestination {
    Home,
    Settings,
}

data class BandLyricUiState(
    val permissionGranted: Boolean,
    val batteryOptimized: Boolean,
    val miFitnessInstalled: Boolean,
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
    appVersion: String,
    snackbarHostState: SnackbarHostState,
    onOpenPermissionSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onConnectBand: () -> Unit,
    onResendSong: () -> Unit,
    onMediaAction: (String) -> Unit,
    onRematchOnlineLyrics: () -> Unit,
    onSendCoverChange: (Boolean) -> Unit,
    onUsePngChange: (Boolean) -> Unit,
    onOnlineLyricsChange: (Boolean) -> Unit,
    onLyricSourceOrderChange: (List<String>) -> Unit,
    onDisabledLyricSourcesChange: (Set<String>) -> Unit,
    onListenAllPlayersChange: (Boolean) -> Unit,
    onAllowedPlayersChange: (Set<String>) -> Unit,
    onUseGlassChange: (Boolean) -> Unit,
    onThemeModeChange: (Int) -> Unit,
    onRestartOnboarding: () -> Unit,
    onOpenRepo: () -> Unit,
    onOpenIssues: () -> Unit,
    onRefreshDiagnostic: () -> Unit,
    onCopyDiagnostic: () -> Unit,
) {
    val destinations = remember { AppDestination.entries.toList() }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { destinations.size })
    val scope = rememberCoroutineScope()
    val useGlass = state.settings.useGlass
    val shellBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    var showWhitelistDialog by remember { mutableStateOf(false) }
    var showLyricOrderDialog by remember { mutableStateOf(false) }

    // Selection coordinator prevents indicator bounce on bottom-bar clicks vs swipes
    var selectedIndex by remember { mutableIntStateOf(0) }
    var isNavigating by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    fun selectDestination(target: Int) {
        if (target !in destinations.indices) return
        val token = ++generation
        activeJob?.cancel()
        selectedIndex = target
        isNavigating = true
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                pagerState.animateScrollToPage(
                    page = target,
                    animationSpec = tween(durationMillis = 280, easing = EaseInOut),
                )
            } catch (_: CancellationException) {
                // Superseded by newer selection or user swipe
            } finally {
                if (token == generation) {
                    isNavigating = false
                    selectedIndex = pagerState.currentPage
                    activeJob = null
                }
            }
        }
        activeJob = job
        job.start()
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            if (!isNavigating) {
                selectedIndex = page
            }
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }.collect { scrolling ->
            if (scrolling && isNavigating && activeJob?.isActive != true) {
                generation++
                isNavigating = false
                selectedIndex = pagerState.currentPage
            }
        }
    }

    val homeIcon = remember { MiuixIcons.Symbol.HomeScreen.toImageVector(weight = SymbolWeights.Medium) }
    val settingsIcon = remember { MiuixIcons.Symbol.Settings.toImageVector(weight = SymbolWeights.Medium) }
    val homeLabel = stringResource(R.string.nav_home)
    val settingsLabel = stringResource(R.string.nav_settings)

    val navItems = remember(homeIcon, settingsIcon, homeLabel, settingsLabel) {
        listOf(
            GlassNavigationItem(icon = homeIcon, label = homeLabel),
            GlassNavigationItem(icon = settingsIcon, label = settingsLabel),
        )
    }

    val navItemColors = NavigationBarDefaults.navigationBarItemColors(
        unselectedContentColor = MiuixTheme.colorScheme.onSurfaceVariantActions,
        selectedContentColor = MiuixTheme.colorScheme.primary,
    )

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = {
            SnackbarHost(state = snackbarHostState)
        },
        bottomBar = {
            if (useGlass) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    GlassNavigationBar(
                        items = navItems,
                        selectedIndex = selectedIndex,
                        onSelect = { selectDestination(it) },
                        backdrop = shellBackdrop,
                        modifier = Modifier.widthIn(max = 220.dp),
                    )
                }
            } else {
                FloatingNavigationBar(
                    color = MiuixTheme.colorScheme.surfaceContainer,
                ) {
                    FloatingNavigationBarItem(
                        selected = selectedIndex == 0,
                        onClick = { selectDestination(0) },
                        icon = homeIcon,
                        label = homeLabel,
                        colors = navItemColors,
                    )
                    FloatingNavigationBarItem(
                        selected = selectedIndex == 1,
                        onClick = { selectDestination(1) },
                        icon = settingsIcon,
                        label = settingsLabel,
                        colors = navItemColors,
                    )
                }
            }
        },
    ) { innerPadding ->
        val bottomBarPadding = innerPadding.calculateBottomPadding()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (useGlass) Modifier.layerBackdrop(shellBackdrop) else Modifier),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding),
                overscrollEffect = null,
            ) { page ->
                when (destinations[page]) {
                    AppDestination.Home -> HomePlaybackPage(
                        state = state,
                        useGlass = useGlass,
                        bottomBarPadding = bottomBarPadding,
                        onStatusClick = {
                            if (!state.permissionGranted) {
                                onOpenPermissionSettings()
                            } else {
                                selectDestination(1)
                            }
                        },
                        onOpenPermissionSettings = onOpenPermissionSettings,
                        onOpenBatterySettings = onOpenBatterySettings,
                        onConnectBand = onConnectBand,
                        onMediaAction = onMediaAction,
                        onRematchOnlineLyrics = onRematchOnlineLyrics,
                    )

                    AppDestination.Settings -> SettingsPage(
                        state = state,
                        appVersion = appVersion,
                        useGlass = useGlass,
                        shellBackdrop = shellBackdrop,
                        bottomBarPadding = bottomBarPadding,
                        onOpenPermissionSettings = onOpenPermissionSettings,
                        onOpenBatterySettings = onOpenBatterySettings,
                        onConnectBand = onConnectBand,
                        onResendSong = onResendSong,
                        onSendCoverChange = onSendCoverChange,
                        onUsePngChange = onUsePngChange,
                        onOnlineLyricsChange = onOnlineLyricsChange,
                        onOpenLyricOrderDialog = { showLyricOrderDialog = true },
                        onListenAllPlayersChange = onListenAllPlayersChange,
                        onOpenWhitelistDialog = { showWhitelistDialog = true },
                        onUseGlassChange = onUseGlassChange,
                        onThemeModeChange = onThemeModeChange,
                        onRestartOnboarding = onRestartOnboarding,
                        onOpenRepo = onOpenRepo,
                        onOpenIssues = onOpenIssues,
                        onRefreshDiagnostic = onRefreshDiagnostic,
                        onCopyDiagnostic = onCopyDiagnostic,
                    )
                }
            }
        }

        // Keep OverlayDialog composed at root Scaffold level for smooth enter/exit transitions
        PlayerWhitelistDialog(
            show = showWhitelistDialog,
            allowedPackages = state.settings.allowedPlayerPackages,
            onAllowedPlayersChange = onAllowedPlayersChange,
            onDismissRequest = { showWhitelistDialog = false },
        )

        LyricSourceOrderDialog(
            show = showLyricOrderDialog,
            sourceOrder = state.settings.onlineLyricSourceOrder,
            disabledSources = state.settings.disabledLyricSources,
            onOrderChange = onLyricSourceOrderChange,
            onDisabledChange = onDisabledLyricSourcesChange,
            onDismissRequest = { showLyricOrderDialog = false },
        )
    }
}

@Composable
internal fun LyricSourceOrderDialog(
    show: Boolean,
    sourceOrder: List<String>,
    disabledSources: Set<String>,
    onOrderChange: (List<String>) -> Unit,
    onDisabledChange: (Set<String>) -> Unit,
    onDismissRequest: () -> Unit,
) {
    OverlayDialog(
        show = show,
        title = stringResource(R.string.dialog_lyric_order_title),
        onDismissRequest = onDismissRequest,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = stringResource(R.string.dialog_lyric_order_hint),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            sourceOrder.forEachIndexed { idx, id ->
                val enabled = id !in disabledSources
                val label = BandLyricSettings.LYRIC_SOURCE_LABELS[id] ?: id
                val desc = BandLyricSettings.LYRIC_SOURCE_DESCS[id].orEmpty()
                val enabledRank = if (enabled) {
                    sourceOrder.take(idx + 1).count { it !in disabledSources }.toString()
                } else {
                    "—"
                }

                if (idx > 0) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        state = ToggleableState(enabled),
                        onClick = {
                            val next = if (enabled) disabledSources + id else disabledSources - id
                            onDisabledChange(next)
                        },
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(
                                if (enabled) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                                else MiuixTheme.colorScheme.secondaryContainer,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = enabledRank,
                            style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.SemiBold),
                            color = if (enabled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = label,
                            style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.Medium),
                            color = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (desc.isNotBlank()) {
                            Text(
                                text = desc,
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (idx > 0) {
                                val mutable = sourceOrder.toMutableList()
                                val tmp = mutable[idx - 1]
                                mutable[idx - 1] = mutable[idx]
                                mutable[idx] = tmp
                                onOrderChange(mutable)
                            }
                        },
                        enabled = idx > 0,
                        minWidth = 34.dp,
                        minHeight = 34.dp,
                    ) {
                        Text(
                            text = "↑",
                            style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.Bold),
                            color = if (idx > 0) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f),
                        )
                    }
                    IconButton(
                        onClick = {
                            if (idx < sourceOrder.lastIndex) {
                                val mutable = sourceOrder.toMutableList()
                                val tmp = mutable[idx + 1]
                                mutable[idx + 1] = mutable[idx]
                                mutable[idx] = tmp
                                onOrderChange(mutable)
                            }
                        },
                        enabled = idx < sourceOrder.lastIndex,
                        minWidth = 34.dp,
                        minHeight = 34.dp,
                    ) {
                        Text(
                            text = "↓",
                            style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.Bold),
                            color = if (idx < sourceOrder.lastIndex) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        onOrderChange(BandLyricSettings.DEFAULT_LYRIC_SOURCE_ORDER)
                        onDisabledChange(emptySet())
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(),
                ) {
                    Text(text = stringResource(R.string.dialog_reset_default))
                }
                Button(
                    onClick = onDismissRequest,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(text = stringResource(R.string.dialog_done))
                }
            }
        }
    }
}

@Composable
internal fun PlayerWhitelistDialog(
    show: Boolean,
    allowedPackages: Set<String>,
    onAllowedPlayersChange: (Set<String>) -> Unit,
    onDismissRequest: () -> Unit,
) {
    OverlayDialog(
        show = show,
        title = stringResource(R.string.dialog_whitelist_title),
        onDismissRequest = onDismissRequest,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            BandLyricSettings.KNOWN_PLAYERS.forEach { (pkg, label) ->
                CheckboxPreference(
                    title = label,
                    summary = pkg,
                    checked = allowedPackages.contains(pkg),
                    onCheckedChange = { checked ->
                        val updated = if (checked) allowedPackages + pkg else allowedPackages - pkg
                        onAllowedPlayersChange(updated)
                    },
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onDismissRequest,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(text = stringResource(R.string.dialog_done))
            }
        }
    }
}

@Composable
private fun HomePlaybackPage(
    state: BandLyricUiState,
    useGlass: Boolean,
    bottomBarPadding: androidx.compose.ui.unit.Dp,
    onStatusClick: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onConnectBand: () -> Unit,
    onMediaAction: (String) -> Unit,
    onRematchOnlineLyrics: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    val snap = state.snapshot
    val hasSession = snap != null && snap.songId.isNotBlank()

    // Smooth local progress interpolation between service updates
    var displayPositionMs by remember(snap?.songId, snap?.positionMs, snap?.isPlaying) {
        mutableLongStateOf(snap?.positionMs ?: 0L)
    }
    LaunchedEffect(snap?.songId, snap?.positionMs, snap?.isPlaying, snap?.durationMs) {
        val basePos = snap?.positionMs ?: 0L
        displayPositionMs = basePos
        if (snap?.isPlaying == true) {
            val dur = snap.durationMs
            val startMs = System.currentTimeMillis()
            while (true) {
                delay(500L)
                val next = basePos + (System.currentTimeMillis() - startMs)
                displayPositionMs = if (dur > 0L) next.coerceAtMost(dur) else next
            }
        }
    }

    val durationMs = snap?.durationMs ?: 0L
    val progress = if (durationMs > 0L) {
        (displayPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val statusDotColor = when {
        !state.permissionGranted -> MiuixTheme.colorScheme.error
        state.wearStatus.ready -> Color(0xFF34C759)
        state.wearStatus.lastError.isNotBlank() -> MiuixTheme.colorScheme.error
        else -> Color(0xFFFF9F0A)
    }
    val statusText = when {
        !state.permissionGranted -> stringResource(R.string.status_need_perm)
        !state.miFitnessInstalled -> stringResource(R.string.status_no_mifit)
        !state.serviceConnected -> stringResource(R.string.status_waiting_bind)
        state.wearStatus.ready -> stringResource(
            R.string.status_connected_fmt,
            stringResource(R.string.wear_title_prefix),
        )
        state.wearStatus.state.contains("未安装手环端") -> stringResource(R.string.status_no_rpk)
        state.wearStatus.state.contains("签名不一致") -> stringResource(R.string.status_sig_mismatch)
        state.wearStatus.state.contains("未发现") -> stringResource(R.string.status_no_band)
        else -> stringResource(R.string.status_connecting)
    }

    val needsSetup = !state.permissionGranted || !state.wearStatus.ready || !state.batteryOptimized

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            if (useGlass) {
                GlassTopAppBar(
                    title = stringResource(R.string.app_name),
                    progressiveBlur = true,
                    backdrop = pageBackdrop,
                    scrollBehavior = scrollBehavior,
                )
            } else {
                TopAppBar(
                    title = stringResource(R.string.app_name),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { pagePadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(if (useGlass) Modifier.layerBackdrop(pageBackdrop) else Modifier)
                .scrollEndHaptic()
                .overScrollVertical(
                    onOffsetChanged = { scrollBehavior.state.overscrollOffset = it },
                )
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            overscrollEffect = null,
            contentPadding = PaddingValues(
                top = pagePadding.calculateTopPadding() + 4.dp,
                bottom = bottomBarPadding + 16.dp,
            ),
        ) {
            // 1. Capsulyric-style compact connection status pill
            item(key = "home_status_pill") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 14.dp),
                    onClick = onStatusClick,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(statusDotColor),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = statusText,
                            style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.Medium),
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // 1.5 Onboarding checklist card (auto-hidden once all required steps are complete)
            if (needsSetup) {
                item(key = "home_onboarding_card") {
                    SmallTitle(text = stringResource(R.string.guide_title))
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 14.dp),
                    ) {
                        ArrowPreference(
                            title = stringResource(R.string.guide_perm_title),
                            summary = stringResource(
                                if (state.permissionGranted) R.string.guide_perm_done else R.string.guide_perm_todo,
                            ),
                            startAction = {
                                Box(
                                    modifier = Modifier
                                        .padding(end = 12.dp)
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (state.permissionGranted) Color(0xFF34C759) else MiuixTheme.colorScheme.error,
                                        ),
                                )
                            },
                            onClick = onOpenPermissionSettings,
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        ArrowPreference(
                            title = stringResource(R.string.guide_band_title),
                            summary = stringResource(
                                when {
                                    state.wearStatus.ready -> R.string.guide_band_done
                                    !state.miFitnessInstalled -> R.string.guide_band_no_mifit
                                    else -> R.string.guide_band_todo
                                },
                            ),
                            startAction = {
                                Box(
                                    modifier = Modifier
                                        .padding(end = 12.dp)
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                state.wearStatus.ready -> Color(0xFF34C759)
                                                !state.miFitnessInstalled -> MiuixTheme.colorScheme.error
                                                else -> Color(0xFFFF9F0A)
                                            },
                                        ),
                                )
                            },
                            onClick = onConnectBand,
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        ArrowPreference(
                            title = stringResource(R.string.guide_battery_title),
                            summary = stringResource(
                                if (state.batteryOptimized) R.string.guide_battery_done else R.string.guide_battery_todo,
                            ),
                            startAction = {
                                Box(
                                    modifier = Modifier
                                        .padding(end = 12.dp)
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (state.batteryOptimized) Color(0xFF34C759) else Color(0xFFFF9F0A),
                                        ),
                                )
                            },
                            onClick = onOpenBatterySettings,
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        BasicComponent(
                            title = stringResource(R.string.guide_lyric_title),
                            summary = stringResource(R.string.guide_lyric_summary),
                        )
                    }
                }
            }

            // 2. Capsulyric-style hero playback card (only playback + live lyric + rematch)
            item(key = "home_now_playing_card") {
                SmallTitle(text = stringResource(R.string.section_now_playing))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                    ) {
                        val coverBitmap = remember(state.coverPreview) {
                            state.coverPreview?.asImageBitmap()
                        }
                        val songTitle = snap?.title?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.song_waiting)
                        val songArtist = if (hasSession) {
                            snap!!.artist
                        } else {
                            stringResource(R.string.song_waiting_summary)
                        }
                        val sourceLabel = when {
                            snap?.isFetchingOnlineLyric == true -> stringResource(R.string.btn_rematch_lyric_loading)
                            !snap?.lyricSource.isNullOrBlank() -> stringResource(
                                R.string.lyric_source_label,
                                snap!!.lyricSource,
                            )
                            else -> stringResource(
                                R.string.lyric_source_label,
                                stringResource(R.string.lyric_source_none),
                            )
                        }

                        // Cover + Title / Artist / Lyric Source
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(RoundedCornerShape(14.dp))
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
                                        modifier = Modifier.size(32.dp),
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(16.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = songTitle,
                                    style = MiuixTheme.textStyles.title4.copy(fontWeight = FontWeight.Bold),
                                    color = MiuixTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = songArtist,
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (hasSession) {
                                    val playerLabel = snap?.playerName.orEmpty().ifBlank { snap?.playerPackage.orEmpty() }
                                    if (playerLabel.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = playerLabel,
                                            style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.Medium),
                                            color = MiuixTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = sourceLabel,
                                        style = MiuixTheme.textStyles.footnote2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        // Live lyric preview line
                        Text(
                            text = "Lyric:",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        val lyricDisplay = when {
                            snap?.activeLyricLine?.isNotBlank() == true -> snap.activeLyricLine
                            snap?.firstLyricPreview?.isNotBlank() == true -> snap.firstLyricPreview
                            snap?.isFetchingOnlineLyric == true -> stringResource(R.string.btn_rematch_lyric_loading)
                            hasSession -> stringResource(R.string.lyric_title_empty)
                            else -> "—"
                        }
                        Text(
                            text = lyricDisplay,
                            style = MiuixTheme.textStyles.headline2.copy(fontWeight = FontWeight.SemiBold),
                            color = if (hasSession && (snap?.lyricCount ?: 0) > 0) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Spacer(modifier = Modifier.height(20.dp))

                        // Rematch online lyrics button (Capsulyric style full-width pill)
                        Button(
                            onClick = onRematchOnlineLyrics,
                            enabled = hasSession && snap?.isFetchingOnlineLyric != true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(),
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Refresh, weight = SymbolWeights.Medium),
                                contentDescription = null,
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .size(18.dp),
                            )
                            Text(
                                text = stringResource(
                                    if (snap?.isFetchingOnlineLyric == true) {
                                        R.string.btn_rematch_lyric_loading
                                    } else {
                                        R.string.btn_rematch_lyric
                                    },
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        // Playback progress bar & timestamps
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                            height = 6.dp,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = formatDurationMs(displayPositionMs),
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Text(
                                text = formatDurationMs(durationMs),
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Main playback controls: Prev | Play/Pause | Next | Like
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = { onMediaAction("prev") },
                                enabled = hasSession,
                                minWidth = 52.dp,
                                minHeight = 52.dp,
                            ) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.JumpPrevious, weight = SymbolWeights.Medium),
                                    contentDescription = stringResource(R.string.cd_prev),
                                    modifier = Modifier.size(28.dp),
                                )
                            }

                            IconButton(
                                onClick = { onMediaAction("play_pause") },
                                enabled = hasSession,
                                backgroundColor = MiuixTheme.colorScheme.primary,
                                cornerRadius = 32.dp,
                                minWidth = 64.dp,
                                minHeight = 64.dp,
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
                                    modifier = Modifier.size(30.dp),
                                )
                            }

                            IconButton(
                                onClick = { onMediaAction("next") },
                                enabled = hasSession,
                                minWidth = 52.dp,
                                minHeight = 52.dp,
                            ) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.JumpNext, weight = SymbolWeights.Medium),
                                    contentDescription = stringResource(R.string.cd_next),
                                    modifier = Modifier.size(28.dp),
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
            }
        }
    }
}

@Composable
private fun SettingsPage(
    state: BandLyricUiState,
    appVersion: String,
    useGlass: Boolean,
    shellBackdrop: Backdrop,
    bottomBarPadding: androidx.compose.ui.unit.Dp,
    onOpenPermissionSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onConnectBand: () -> Unit,
    onResendSong: () -> Unit,
    onSendCoverChange: (Boolean) -> Unit,
    onUsePngChange: (Boolean) -> Unit,
    onOnlineLyricsChange: (Boolean) -> Unit,
    onOpenLyricOrderDialog: () -> Unit,
    onListenAllPlayersChange: (Boolean) -> Unit,
    onOpenWhitelistDialog: () -> Unit,
    onUseGlassChange: (Boolean) -> Unit,
    onThemeModeChange: (Int) -> Unit,
    onRestartOnboarding: () -> Unit,
    onOpenRepo: () -> Unit,
    onOpenIssues: () -> Unit,
    onRefreshDiagnostic: () -> Unit,
    onCopyDiagnostic: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    val themeItems = listOf(
        stringResource(R.string.theme_system),
        stringResource(R.string.theme_light),
        stringResource(R.string.theme_dark),
        stringResource(R.string.theme_monet),
    )

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            if (useGlass) {
                GlassTopAppBar(
                    title = stringResource(R.string.nav_settings),
                    progressiveBlur = true,
                    backdrop = pageBackdrop,
                    scrollBehavior = scrollBehavior,
                )
            } else {
                TopAppBar(
                    title = stringResource(R.string.nav_settings),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { pagePadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(if (useGlass) Modifier.layerBackdrop(pageBackdrop) else Modifier)
                .scrollEndHaptic()
                .overScrollVertical(
                    onOffsetChanged = { scrollBehavior.state.overscrollOffset = it },
                )
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            overscrollEffect = null,
            contentPadding = PaddingValues(
                top = pagePadding.calculateTopPadding(),
                bottom = bottomBarPadding + 16.dp,
            ),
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

            // 1.5 播放器监听
            item(key = "section_players") {
                PlayersSettingsCard(
                    listenAllPlayers = state.settings.listenAllPlayers,
                    allowedCount = state.settings.allowedPlayerPackages.size,
                    onListenAllPlayersChange = onListenAllPlayersChange,
                    onOpenWhitelistDialog = onOpenWhitelistDialog,
                )
            }

            // 2. 歌词获取
            item(key = "section_lyrics") {
                LyricsSettingsCard(
                    onlineLyricsEnabled = state.settings.onlineLyricsEnabled,
                    sourceOrder = state.settings.onlineLyricSourceOrder,
                    disabledSources = state.settings.disabledLyricSources,
                    onOnlineLyricsChange = onOnlineLyricsChange,
                    onOpenLyricOrderDialog = onOpenLyricOrderDialog,
                )
            }

            // 3. 传输与外观
            item(key = "section_transfer") {
                TransferAppearanceSettingsCard(
                    useGlass = useGlass,
                    shellBackdrop = shellBackdrop,
                    sendCover = state.settings.sendCover,
                    usePngCover = state.settings.usePngCover,
                    colorModeIndex = state.settings.colorModeIndex,
                    themeItems = themeItems,
                    onSendCoverChange = onSendCoverChange,
                    onUsePngChange = onUsePngChange,
                    onUseGlassChange = onUseGlassChange,
                    onThemeModeChange = onThemeModeChange,
                )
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

            // 5. 关于
            item(key = "section_about") {
                SmallTitle(text = stringResource(R.string.section_about))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    BasicComponent(
                        title = stringResource(R.string.about_version_title),
                        summary = stringResource(R.string.about_version_fmt, appVersion),
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    ArrowPreference(
                        title = stringResource(R.string.onboarding_restart_title),
                        summary = stringResource(R.string.onboarding_restart_summary),
                        onClick = onRestartOnboarding,
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    ArrowPreference(
                        title = stringResource(R.string.about_repo_title),
                        summary = stringResource(R.string.about_repo_summary),
                        onClick = onOpenRepo,
                    )

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    ArrowPreference(
                        title = stringResource(R.string.about_feedback_title),
                        summary = stringResource(R.string.about_feedback_summary),
                        onClick = onOpenIssues,
                    )
                }
            }
        }
    }
}

@Composable
internal fun PlayersSettingsCard(
    listenAllPlayers: Boolean,
    allowedCount: Int,
    onListenAllPlayersChange: (Boolean) -> Unit,
    onOpenWhitelistDialog: () -> Unit,
) {
    SmallTitle(text = stringResource(R.string.section_players))
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
    ) {
        SwitchPreference(
            checked = listenAllPlayers,
            onCheckedChange = onListenAllPlayersChange,
            title = stringResource(R.string.pref_listen_all),
            summary = stringResource(R.string.pref_listen_all_summary),
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        ArrowPreference(
            title = stringResource(R.string.pref_whitelist),
            summary = if (listenAllPlayers) {
                stringResource(R.string.pref_whitelist_all_hint)
            } else {
                stringResource(R.string.pref_whitelist_fmt, allowedCount)
            },
            enabled = !listenAllPlayers,
            onClick = onOpenWhitelistDialog,
        )
    }
}

@Composable
internal fun LyricsSettingsCard(
    onlineLyricsEnabled: Boolean,
    sourceOrder: List<String>,
    disabledSources: Set<String>,
    onOnlineLyricsChange: (Boolean) -> Unit,
    onOpenLyricOrderDialog: () -> Unit,
) {
    val activeLabels = sourceOrder
        .filter { it !in disabledSources }
        .map { BandLyricSettings.LYRIC_SOURCE_SHORT_LABELS[it] ?: it }
    val orderSummary = if (activeLabels.isEmpty()) {
        stringResource(R.string.pref_online_source_disabled)
    } else {
        activeLabels.joinToString(" → ")
    }

    SmallTitle(text = stringResource(R.string.section_lyrics))
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
    ) {
        SwitchPreference(
            checked = onlineLyricsEnabled,
            onCheckedChange = onOnlineLyricsChange,
            title = stringResource(R.string.pref_online_lyrics),
            summary = stringResource(R.string.pref_online_lyrics_summary),
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        ArrowPreference(
            title = stringResource(R.string.pref_online_source),
            summary = orderSummary,
            enabled = onlineLyricsEnabled,
            onClick = onOpenLyricOrderDialog,
        )
    }
}

@Composable
internal fun TransferAppearanceSettingsCard(
    useGlass: Boolean,
    shellBackdrop: Backdrop,
    sendCover: Boolean,
    usePngCover: Boolean,
    colorModeIndex: Int,
    themeItems: List<String>,
    onSendCoverChange: (Boolean) -> Unit,
    onUsePngChange: (Boolean) -> Unit,
    onUseGlassChange: (Boolean) -> Unit,
    onThemeModeChange: (Int) -> Unit,
) {
    SmallTitle(text = stringResource(R.string.section_transfer))
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
    ) {
        SwitchPreference(
            checked = sendCover,
            onCheckedChange = onSendCoverChange,
            title = stringResource(R.string.pref_send_cover),
            summary = stringResource(R.string.pref_send_cover_summary),
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        SwitchPreference(
            checked = usePngCover,
            onCheckedChange = onUsePngChange,
            enabled = sendCover,
            title = stringResource(R.string.pref_use_png),
            summary = stringResource(
                if (sendCover) R.string.pref_use_png_summary
                else R.string.pref_use_png_disabled_summary,
            ),
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        SwitchPreference(
            checked = useGlass,
            onCheckedChange = onUseGlassChange,
            title = stringResource(R.string.pref_use_glass),
            summary = stringResource(R.string.pref_use_glass_summary),
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        if (useGlass) {
            GlassDropdownPreference(
                onSelectedIndexChange = onThemeModeChange,
                items = themeItems,
                selectedIndex = colorModeIndex,
                title = stringResource(R.string.pref_theme),
                backdrop = shellBackdrop,
            )
        } else {
            OverlayDropdownPreference(
                items = themeItems,
                selectedIndex = colorModeIndex,
                title = stringResource(R.string.pref_theme),
                onSelectedIndexChange = onThemeModeChange,
            )
        }
    }
}

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format("%02d:%02d", min, sec)
}
