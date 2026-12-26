package com.bandlyric.app.ui

import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.PathMeasure
import android.graphics.RectF
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bandlyric.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.FavoritesFill
import top.yukonga.miuix.kmp.icon.symbol.JumpNext
import top.yukonga.miuix.kmp.icon.symbol.JumpPrevious
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.XiaomiSmartBand
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlin.math.absoluteValue

private const val OnboardingPageCount = 6
private val FloatingSharedControlHeight = 44.dp
private val FloatingPagePillWidth = 68.dp
private val FloatingSummaryHorizontalPadding = 16.dp
private val FloatingSummaryVerticalPadding = 8.dp
private val FloatingSummaryLineHeight = 18.sp
private val FloatingSummaryMaxWidth = 320.dp

@Composable
fun OnboardingFlow(
    state: BandLyricUiState,
    onOpenPermissionSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onConnectBand: () -> Unit,
    onSendCoverChange: (Boolean) -> Unit,
    onUsePngChange: (Boolean) -> Unit,
    onOnlineLyricsChange: (Boolean) -> Unit,
    onLyricSourceOrderChange: (List<String>) -> Unit,
    onDisabledLyricSourcesChange: (Set<String>) -> Unit,
    onListenAllPlayersChange: (Boolean) -> Unit,
    onAllowedPlayersChange: (Set<String>) -> Unit,
    onUseGlassChange: (Boolean) -> Unit,
    onThemeModeChange: (Int) -> Unit,
    onComplete: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val useGlass = state.settings.useGlass
    val shellBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    var showWhitelistDialog by remember { mutableStateOf(false) }
    var showLyricOrderDialog by remember { mutableStateOf(false) }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { OnboardingPageCount },
    )
    val canNavigateBack = pagerState.currentPage > 0
    var predictiveBackProgress by remember { mutableFloatStateOf(0f) }
    var pageProgress by remember { mutableFloatStateOf(1f / OnboardingPageCount.toFloat()) }
    val animatedPageProgress by animateFloatAsState(
        targetValue = pageProgress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 220),
        label = "onboarding_page_progress",
    )

    val pageSummary = when (pagerState.currentPage) {
        0 -> stringResource(R.string.onboarding_summary_welcome)
        1 -> stringResource(
            if (state.permissionGranted) R.string.onboarding_summary_perm_done
            else R.string.onboarding_summary_perm_todo,
        )
        2 -> stringResource(R.string.onboarding_summary_keepalive)
        3 -> stringResource(R.string.onboarding_summary_prefs)
        4 -> stringResource(R.string.onboarding_summary_watch_demo)
        else -> stringResource(R.string.onboarding_summary_end)
    }

    LaunchedEffect(pagerState) {
        snapshotFlow {
            (((pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, (OnboardingPageCount - 1).toFloat())) + 1f) /
                OnboardingPageCount.toFloat()
        }.collect { progress ->
            pageProgress = progress
        }
    }

    fun navigateToPage(page: Int) {
        scope.launch {
            pagerState.animateScrollToPage(
                page = page.coerceIn(0, OnboardingPageCount - 1),
                animationSpec = tween(
                    durationMillis = 360,
                    easing = FastOutSlowInEasing,
                ),
            )
        }
    }

    fun navigateToPreviousPage() {
        if (!canNavigateBack) return
        navigateToPage(pagerState.currentPage - 1)
    }

    BackHandler(enabled = canNavigateBack) {
        navigateToPreviousPage()
    }

    PredictiveBackHandler(enabled = canNavigateBack) { progress ->
        try {
            progress.collect { backEvent ->
                predictiveBackProgress = backEvent.progress
            }
            predictiveBackProgress = 0f
            navigateToPreviousPage()
        } catch (_: CancellationException) {
            predictiveBackProgress = 0f
        }
    }

    val permRequiredHint = stringResource(R.string.onboarding_perm_required_hint)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0),
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            // Recorded layer for Glass sampling (FloatingOnboardingBar stays outside this Box)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (useGlass) Modifier.layerBackdrop(shellBackdrop) else Modifier),
            ) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = false,
                    beyondViewportPageCount = OnboardingPageCount - 1,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val shiftPx = with(density) { 42.dp.toPx() } * predictiveBackProgress
                            translationX = shiftPx
                            scaleX = 1f - 0.035f * predictiveBackProgress
                            scaleY = 1f - 0.035f * predictiveBackProgress
                            alpha = 1f - 0.08f * predictiveBackProgress
                        },
                ) { page ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val pageOffset = ((pagerState.currentPage - page) +
                                    pagerState.currentPageOffsetFraction).absoluteValue
                                alpha = 0.82f + 0.18f * (1f - pageOffset.coerceIn(0f, 1f))
                            },
                    ) {
                        when (page) {
                            0 -> OnboardingWelcomePage()
                            1 -> OnboardingPermissionsPage(
                                state = state,
                                useGlass = useGlass,
                                onOpenPermissionSettings = onOpenPermissionSettings,
                                onConnectBand = onConnectBand,
                            )
                            2 -> OnboardingKeepAlivePrivacyPage(
                                state = state,
                                useGlass = useGlass,
                                onOpenBatterySettings = onOpenBatterySettings,
                            )
                            3 -> OnboardingPreferencesPage(
                                state = state,
                                useGlass = useGlass,
                                shellBackdrop = shellBackdrop,
                                onSendCoverChange = onSendCoverChange,
                                onUsePngChange = onUsePngChange,
                                onOnlineLyricsChange = onOnlineLyricsChange,
                                onOpenLyricOrderDialog = { showLyricOrderDialog = true },
                                onListenAllPlayersChange = onListenAllPlayersChange,
                                onOpenWhitelistDialog = { showWhitelistDialog = true },
                                onUseGlassChange = onUseGlassChange,
                                onThemeModeChange = onThemeModeChange,
                            )
                            4 -> OnboardingWatchDemoPage(
                                useGlass = useGlass,
                                isCurrentPage = pagerState.currentPage == 4,
                            )
                            else -> OnboardingEndPage()
                        }
                    }
                }
            }

            // Floating bottom-right navigation bar (adapts between Glass and solid Card)
            FloatingOnboardingBar(
                pageIndex = pagerState.currentPage,
                totalPages = OnboardingPageCount,
                progress = animatedPageProgress,
                summary = pageSummary,
                nextButtonProgress = if (pagerState.currentPage == 1 && !state.permissionGranted) {
                    0.32f
                } else {
                    1f
                },
                useGlass = useGlass,
                backdrop = if (useGlass) shellBackdrop else null,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 18.dp, bottom = 20.dp)
                    .navigationBarsPadding(),
                onNext = {
                    if (pagerState.currentPage == 1 && !state.permissionGranted) {
                        Toast.makeText(context, permRequiredHint, Toast.LENGTH_SHORT).show()
                        return@FloatingOnboardingBar
                    }
                    if (pagerState.currentPage >= OnboardingPageCount - 1) {
                        onComplete()
                    } else {
                        navigateToPage(pagerState.currentPage + 1)
                    }
                },
            )
        }

        // Keep OverlayDialog composed at root Scaffold level for smooth transitions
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
private fun OnboardingWelcomePage() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 32.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MiuixTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Music1, weight = SymbolWeights.Medium),
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onPrimary,
                modifier = Modifier.size(34.dp),
            )
        }
        Spacer(modifier = Modifier.height(22.dp))
        Text(
            text = stringResource(R.string.onboarding_welcome_title),
            style = MiuixTheme.textStyles.title1.copy(fontWeight = FontWeight.Bold),
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.onboarding_welcome_subtitle),
            style = MiuixTheme.textStyles.body1.copy(lineHeight = 24.sp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(modifier = Modifier.height(160.dp))
    }
}

@Composable
private fun OnboardingPermissionsPage(
    state: BandLyricUiState,
    useGlass: Boolean,
    onOpenPermissionSettings: () -> Unit,
    onConnectBand: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            if (useGlass) {
                GlassTopAppBar(
                    title = stringResource(R.string.onboarding_perm_page_title),
                    progressiveBlur = true,
                    backdrop = pageBackdrop,
                    scrollBehavior = scrollBehavior,
                )
            } else {
                TopAppBar(
                    title = stringResource(R.string.onboarding_perm_page_title),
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
                top = pagePadding.calculateTopPadding() + 8.dp,
                bottom = 160.dp,
            ),
        ) {
            item(key = "onboarding_perm_required") {
                SmallTitle(text = stringResource(R.string.section_connection))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    ArrowPreference(
                        title = stringResource(R.string.guide_perm_title),
                        summary = stringResource(
                            if (state.permissionGranted) R.string.guide_perm_done else R.string.guide_perm_todo,
                        ),
                        startAction = {
                            StatusDot(
                                color = if (state.permissionGranted) {
                                    Color(0xFF34C759)
                                } else {
                                    MiuixTheme.colorScheme.error
                                },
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
                            StatusDot(
                                color = when {
                                    state.wearStatus.ready -> Color(0xFF34C759)
                                    !state.miFitnessInstalled -> MiuixTheme.colorScheme.error
                                    else -> Color(0xFFFF9F0A)
                                },
                            )
                        },
                        onClick = onConnectBand,
                    )
                }
            }
            if (!state.permissionGranted) {
                item(key = "onboarding_perm_hint") {
                    Text(
                        text = stringResource(R.string.onboarding_perm_required_hint),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingKeepAlivePrivacyPage(
    state: BandLyricUiState,
    useGlass: Boolean,
    onOpenBatterySettings: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            if (useGlass) {
                GlassTopAppBar(
                    title = stringResource(R.string.onboarding_keepalive_page_title),
                    progressiveBlur = true,
                    backdrop = pageBackdrop,
                    scrollBehavior = scrollBehavior,
                )
            } else {
                TopAppBar(
                    title = stringResource(R.string.onboarding_keepalive_page_title),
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
                top = pagePadding.calculateTopPadding() + 8.dp,
                bottom = 160.dp,
            ),
        ) {
            item(key = "onboarding_battery_card") {
                SmallTitle(text = stringResource(R.string.battery_title))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    ArrowPreference(
                        title = stringResource(R.string.guide_battery_title),
                        summary = stringResource(
                            if (state.batteryOptimized) R.string.guide_battery_done else R.string.guide_battery_todo,
                        ),
                        startAction = {
                            StatusDot(
                                color = if (state.batteryOptimized) Color(0xFF34C759) else Color(0xFFFF9F0A),
                            )
                        },
                        onClick = onOpenBatterySettings,
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    BasicComponent(
                        title = stringResource(R.string.onboarding_keepalive_tip_title),
                        summary = stringResource(R.string.onboarding_keepalive_tip_body),
                    )
                }
            }
            item(key = "onboarding_privacy_card") {
                SmallTitle(text = stringResource(R.string.onboarding_privacy_title))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    BasicComponent(
                        title = stringResource(R.string.guide_lyric_title),
                        summary = stringResource(R.string.guide_lyric_summary),
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    BasicComponent(
                        title = stringResource(R.string.onboarding_privacy_title),
                        summary = stringResource(R.string.onboarding_privacy_body),
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingPreferencesPage(
    state: BandLyricUiState,
    useGlass: Boolean,
    shellBackdrop: Backdrop,
    onSendCoverChange: (Boolean) -> Unit,
    onUsePngChange: (Boolean) -> Unit,
    onOnlineLyricsChange: (Boolean) -> Unit,
    onOpenLyricOrderDialog: () -> Unit,
    onListenAllPlayersChange: (Boolean) -> Unit,
    onOpenWhitelistDialog: () -> Unit,
    onUseGlassChange: (Boolean) -> Unit,
    onThemeModeChange: (Int) -> Unit,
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
                    title = stringResource(R.string.onboarding_prefs_page_title),
                    progressiveBlur = true,
                    backdrop = pageBackdrop,
                    scrollBehavior = scrollBehavior,
                )
            } else {
                TopAppBar(
                    title = stringResource(R.string.onboarding_prefs_page_title),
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
                top = pagePadding.calculateTopPadding() + 8.dp,
                bottom = 160.dp,
            ),
        ) {
            item(key = "onboard_players") {
                PlayersSettingsCard(
                    listenAllPlayers = state.settings.listenAllPlayers,
                    allowedCount = state.settings.allowedPlayerPackages.size,
                    onListenAllPlayersChange = onListenAllPlayersChange,
                    onOpenWhitelistDialog = onOpenWhitelistDialog,
                )
            }
            item(key = "onboard_lyrics") {
                LyricsSettingsCard(
                    onlineLyricsEnabled = state.settings.onlineLyricsEnabled,
                    sourceOrder = state.settings.onlineLyricSourceOrder,
                    disabledSources = state.settings.disabledLyricSources,
                    onOnlineLyricsChange = onOnlineLyricsChange,
                    onOpenLyricOrderDialog = onOpenLyricOrderDialog,
                )
            }
            item(key = "onboard_transfer") {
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
        }
    }
}

@Composable
private fun OnboardingWatchDemoPage(
    useGlass: Boolean,
    isCurrentPage: Boolean,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    val colors = MiuixTheme.colorScheme

    var activeStep by remember { mutableIntStateOf(0) }
    var manualReplayToken by remember { mutableIntStateOf(0) }

    // Screen horizontal shift (0 = Cover, 1 = Lyrics) and vertical shift (0 = Cover, 1 = More)
    val lyricsShift = remember { Animatable(0f) }
    val moreShift = remember { Animatable(0f) }
    // Animated finger indicator: progress 0 -> 1 and alpha 0 -> 1 -> 0
    val fingerProgress = remember { Animatable(0f) }
    val fingerAlpha = remember { Animatable(0f) }

    val stepSpecs = listOf(
        Triple(
            stringResource(R.string.onboarding_demo_step_0_chip),
            stringResource(R.string.onboarding_demo_step_0_title),
            stringResource(R.string.onboarding_demo_step_0_desc),
        ),
        Triple(
            stringResource(R.string.onboarding_demo_step_1_chip),
            stringResource(R.string.onboarding_demo_step_1_title),
            stringResource(R.string.onboarding_demo_step_1_desc),
        ),
        Triple(
            stringResource(R.string.onboarding_demo_step_2_chip),
            stringResource(R.string.onboarding_demo_step_2_title),
            stringResource(R.string.onboarding_demo_step_2_desc),
        ),
        Triple(
            stringResource(R.string.onboarding_demo_step_3_chip),
            stringResource(R.string.onboarding_demo_step_3_title),
            stringResource(R.string.onboarding_demo_step_3_desc),
        ),
    )

    LaunchedEffect(isCurrentPage, manualReplayToken) {
        if (!isCurrentPage) {
            lyricsShift.snapTo(0f)
            moreShift.snapTo(0f)
            fingerAlpha.snapTo(0f)
            fingerProgress.snapTo(0f)
            return@LaunchedEffect
        }
        val swipeSpec = tween<Float>(durationMillis = 560, easing = FastOutSlowInEasing)
        var step = activeStep
        while (true) {
            activeStep = step
            when (step) {
                0 -> { // Cover -> Lyrics (swipe left)
                    lyricsShift.snapTo(0f)
                    moreShift.snapTo(0f)
                }
                1 -> { // Lyrics -> Cover (swipe right)
                    lyricsShift.snapTo(1f)
                    moreShift.snapTo(0f)
                }
                2 -> { // Cover -> More (swipe up)
                    lyricsShift.snapTo(0f)
                    moreShift.snapTo(0f)
                }
                else -> { // More -> Cover (swipe down)
                    lyricsShift.snapTo(0f)
                    moreShift.snapTo(1f)
                }
            }
            fingerProgress.snapTo(0f)
            delay(260L)
            fingerAlpha.animateTo(1f, tween(durationMillis = 160))
            delay(140L)

            launch { fingerProgress.animateTo(1f, swipeSpec) }
            when (step) {
                0 -> lyricsShift.animateTo(1f, swipeSpec)
                1 -> lyricsShift.animateTo(0f, swipeSpec)
                2 -> moreShift.animateTo(1f, swipeSpec)
                else -> moreShift.animateTo(0f, swipeSpec)
            }
            delay(160L)
            fingerAlpha.animateTo(0f, tween(durationMillis = 180))
            delay(1050L)
            step = (step + 1) % 4
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            if (useGlass) {
                GlassTopAppBar(
                    title = stringResource(R.string.onboarding_watch_demo_page_title),
                    progressiveBlur = true,
                    backdrop = pageBackdrop,
                    scrollBehavior = scrollBehavior,
                )
            } else {
                TopAppBar(
                    title = stringResource(R.string.onboarding_watch_demo_page_title),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { pagePadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (useGlass) Modifier.layerBackdrop(pageBackdrop) else Modifier)
                .verticalScroll(rememberScrollState())
                .padding(
                    top = pagePadding.calculateTopPadding() + 8.dp,
                    bottom = 160.dp,
                    start = 16.dp,
                    end = 16.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Miniature Xiaomi Smart Band 9 Pro bezel (336:480 aspect ratio)
            val watchWidth = 188.dp
            val watchHeight = 268.dp
            val density = LocalDensity.current
            val screenWidthPx = with(density) { (watchWidth - 16.dp).toPx() }
            val screenHeightPx = with(density) { (watchHeight - 16.dp).toPx() }
            val coverBgBrush = remember {
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF2B2138), Color(0xFF131118)),
                )
            }

            Box(
                modifier = Modifier
                    .size(width = watchWidth, height = watchHeight)
                    .shadow(
                        elevation = 16.dp,
                        shape = RoundedCornerShape(36.dp),
                        ambientColor = Color.Black.copy(alpha = 0.35f),
                        spotColor = Color.Black.copy(alpha = 0.35f),
                    )
                    .clip(RoundedCornerShape(36.dp))
                    .background(Color(0xFF1F2024))
                    .border(
                        width = 1.5.dp,
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(36.dp),
                    )
                    .padding(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(28.dp))
                        .background(coverBgBrush),
                ) {
                    val headerLabel = when {
                        moreShift.value > 0.5f -> "更多"
                        lyricsShift.value > 0.5f -> "晴天"
                        else -> "BandLyric"
                    }

                    // Mini persistent header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(30.dp)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "< $headerLabel",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF34C759)),
                            )
                            Text(
                                text = "19:20",
                                fontSize = 9.sp,
                                color = Color.White.copy(alpha = 0.8f),
                            )
                        }
                    }

                    // Viewport below header
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = 30.dp)
                            .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)),
                    ) {
                        val rowOffsetX = -screenWidthPx * lyricsShift.value
                        val moreOffsetY = (screenHeightPx - with(density) { 30.dp.toPx() }) * (1f - moreShift.value)

                        // Mini Cover View (origin)
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { translationX = rowOffsetX }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(
                                        Brush.linearGradient(
                                            colors = listOf(Color(0xFF5D46A8), Color(0xFF3B7CEB)),
                                        ),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Music1, weight = SymbolWeights.Medium),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(38.dp),
                                )
                            }

                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .width(86.dp)
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color.White.copy(alpha = 0.92f)),
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Box(
                                    modifier = Modifier
                                        .width(58.dp)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(Color.White.copy(alpha = 0.45f)),
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MiniWatchCircleBtn(bg = Color.White.copy(alpha = 0.14f)) {
                                    Icon(
                                        painter = rememberSymbolPainter(MiuixIcons.Symbol.JumpPrevious),
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                Box(modifier = Modifier.size(38.dp))
                                MiniWatchCircleBtn(bg = Color.White.copy(alpha = 0.14f)) {
                                    Icon(
                                        painter = rememberSymbolPainter(MiuixIcons.Symbol.JumpNext),
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }

                        // Mini Lyrics View (right of Cover)
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { translationX = rowOffsetX + screenWidthPx }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .width(78.dp)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(Color.White.copy(alpha = 0.42f)),
                                )
                                Text(
                                    text = "从前有个人\n爱你很久",
                                    fontSize = 13.sp,
                                    lineHeight = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                                Box(
                                    modifier = Modifier
                                        .width(108.dp)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(Color.White.copy(alpha = 0.55f)),
                                )
                                Box(
                                    modifier = Modifier
                                        .width(92.dp)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(Color.White.copy(alpha = 0.35f)),
                                )
                                Box(
                                    modifier = Modifier
                                        .width(74.dp)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(Color.White.copy(alpha = 0.22f)),
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(modifier = Modifier.size(38.dp))
                                MiniWatchCircleBtn(bg = Color(0xFFFF2D55).copy(alpha = 0.88f)) {
                                    Icon(
                                        painter = rememberSymbolPainter(MiuixIcons.Symbol.FavoritesFill),
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }

                        // Shared Play button gliding between Cover center and Lyrics bottom-left
                        val playStartX = with(density) { ((watchWidth - 16.dp) / 2f - 19.dp).toPx() }
                        val playEndX = with(density) { 12.dp.toPx() }
                        val playCurrentX = playStartX + (playEndX - playStartX) * lyricsShift.value
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(bottom = 8.dp)
                                .graphicsLayer {
                                    translationX = playCurrentX
                                    alpha = (1f - moreShift.value * 1.4f).coerceIn(0f, 1f)
                                }
                                .size(38.dp)
                                .clip(CircleShape)
                                .border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                                .background(Color.White.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Play),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }

                        // Mini More View (slides up from bottom)
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { translationY = moreOffsetY }
                                .background(coverBgBrush)
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .padding(10.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(Color.White.copy(alpha = 0.2f)),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.58f)
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(Color.White),
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text("-15s", fontSize = 10.sp, color = Color.White)
                                        Text("01:42", fontSize = 9.sp, color = Color.White.copy(alpha = 0.65f))
                                        Text("+15s", fontSize = 10.sp, color = Color.White)
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("−", fontSize = 14.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                    Text("60%", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Medium)
                                    Text("+", fontSize = 14.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Refresh),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }

                    // Animated finger touch indicator
                    val p = fingerProgress.value
                    val (fx, fy) = when (activeStep) {
                        0 -> (0.78f - 0.56f * p) to 0.50f // swipe left
                        1 -> (0.22f + 0.56f * p) to 0.50f // swipe right
                        2 -> 0.50f to (0.80f - 0.54f * p) // swipe up
                        else -> 0.50f to (0.24f + 0.56f * p) // swipe down
                    }
                    Box(
                        modifier = Modifier
                            .graphicsLayer {
                                translationX = screenWidthPx * fx - with(density) { 12.dp.toPx() }
                                translationY = screenHeightPx * fy - with(density) { 12.dp.toPx() }
                                alpha = fingerAlpha.value
                            }
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.35f))
                            .border(2.dp, Color.White, CircleShape),
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 4 clickable gesture step chips
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                stepSpecs.forEachIndexed { idx, spec ->
                    val selected = idx == activeStep
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (selected) colors.primary else colors.surfaceContainer,
                            )
                            .clickable {
                                activeStep = idx
                                manualReplayToken++
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = spec.first,
                            style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.Medium),
                            color = if (selected) colors.onPrimary else colors.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Current gesture description card
            Card(
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = stepSpecs[activeStep].second,
                        style = MiuixTheme.textStyles.headline2.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stepSpecs[activeStep].third,
                        style = MiuixTheme.textStyles.body2,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.onboarding_watch_demo_tip),
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniWatchCircleBtn(
    bg: Color,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun OnboardingEndPage() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 32.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MiuixTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.XiaomiSmartBand, weight = SymbolWeights.Medium),
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onPrimary,
                modifier = Modifier.size(34.dp),
            )
        }
        Spacer(modifier = Modifier.height(22.dp))
        Text(
            text = stringResource(R.string.onboarding_end_title),
            style = MiuixTheme.textStyles.title1.copy(fontWeight = FontWeight.Bold),
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.onboarding_end_subtitle),
            style = MiuixTheme.textStyles.body1.copy(lineHeight = 24.sp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(modifier = Modifier.height(160.dp))
    }
}

@Composable
private fun StatusDot(color: Color) {
    Box(
        modifier = Modifier
            .padding(end = 12.dp)
            .size(10.dp)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
private fun FloatingOnboardingBar(
    pageIndex: Int,
    totalPages: Int,
    progress: Float,
    summary: String,
    nextButtonProgress: Float,
    useGlass: Boolean,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier,
    onNext: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val containerWidth = LocalWindowInfo.current.containerSize.width
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val summarySwapProgress = remember { Animatable(1f) }
    var currentSummaryText by remember { mutableStateOf(summary) }
    var previousSummaryText by remember { mutableStateOf<String?>(null) }

    val summaryTextStyle = remember(colors.onSurfaceVariantSummary) {
        TextStyle(
            fontSize = 13.sp,
            lineHeight = FloatingSummaryLineHeight,
            color = colors.onSurfaceVariantSummary,
        )
    }
    val summaryPillMaxWidth = remember(containerWidth, density) {
        with(density) { containerWidth.toDp() - 36.dp }
            .coerceAtMost(FloatingSummaryMaxWidth)
    }
    val summaryPillWidth = remember(
        summary,
        density,
        textMeasurer,
        summaryTextStyle,
        summaryPillMaxWidth,
    ) {
        with(density) {
            (
                textMeasurer.measure(
                    text = AnnotatedString(summary),
                    style = summaryTextStyle,
                    maxLines = 1,
                ).size.width.toDp() + FloatingSummaryHorizontalPadding * 2
            ).coerceAtMost(summaryPillMaxWidth)
        }
    }
    val animatedSummaryPillWidth by animateDpAsState(
        targetValue = summaryPillWidth,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "onboarding_summary_pill_width",
    )
    val animatedNextButtonProgress by animateFloatAsState(
        targetValue = nextButtonProgress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "onboarding_next_button_progress",
    )
    val transitionOffsetPx = with(density) { 10.dp.toPx() }
    val maxBlur = 7.dp
    val pillShape = remember { GlassShape(cornerRadius = 999.dp) }

    LaunchedEffect(summary) {
        if (summary == currentSummaryText) return@LaunchedEffect
        previousSummaryText = currentSummaryText
        currentSummaryText = summary
        summarySwapProgress.snapTo(0f)
        summarySwapProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        )
        previousSummaryText = null
    }

    Column(
        modifier = modifier.wrapContentWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProgressOutlinePill(
                progress = progress,
                useGlass = useGlass,
                backdrop = backdrop,
                pillShape = pillShape,
                modifier = Modifier.size(
                    width = FloatingPagePillWidth,
                    height = FloatingSharedControlHeight,
                ),
            ) {
                Text(
                    text = "${pageIndex + 1}/$totalPages",
                    style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                )
            }

            Box(
                modifier = Modifier
                    .shadow(
                        elevation = 10.dp,
                        shape = CircleShape,
                        ambientColor = Color.Black.copy(alpha = 0.14f),
                        spotColor = Color.Black.copy(alpha = 0.14f),
                    )
                    .size(FloatingSharedControlHeight)
                    .clip(CircleShape)
                    .background(colors.error)
                    .clickable(onClick = onNext),
                contentAlignment = Alignment.Center,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(animatedNextButtonProgress)
                            .background(colors.primary)
                            .align(Alignment.CenterStart),
                    )
                }
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Next, weight = SymbolWeights.Medium),
                    contentDescription = stringResource(R.string.cd_onboarding_next),
                    tint = colors.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        val summaryModifier = if (useGlass && backdrop != null) {
            Modifier
                .width(animatedSummaryPillWidth)
                .glassPanel(
                    backdrop = backdrop,
                    shape = pillShape,
                    shading = false,
                    fallback = Modifier
                        .clip(pillShape)
                        .background(colors.surfaceContainer.copy(alpha = 0.96f)),
                )
        } else {
            Modifier
                .width(animatedSummaryPillWidth)
                .shadow(
                    elevation = 6.dp,
                    shape = RoundedCornerShape(999.dp),
                    ambientColor = Color.Black.copy(alpha = 0.10f),
                    spotColor = Color.Black.copy(alpha = 0.10f),
                )
                .clip(RoundedCornerShape(999.dp))
                .background(colors.surfaceContainer)
        }

        Box(
            modifier = summaryModifier.padding(
                horizontal = FloatingSummaryHorizontalPadding,
                vertical = FloatingSummaryVerticalPadding,
            ),
            contentAlignment = Alignment.CenterEnd,
        ) {
            previousSummaryText?.let { outgoingSummary ->
                Text(
                    text = outgoingSummary,
                    fontSize = 13.sp,
                    lineHeight = FloatingSummaryLineHeight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    color = colors.onSurfaceVariantSummary,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .graphicsLayer {
                            alpha = 1f - summarySwapProgress.value
                            translationX = -transitionOffsetPx * summarySwapProgress.value
                        }
                        .blur(maxBlur * summarySwapProgress.value),
                )
            }
            Text(
                text = currentSummaryText,
                fontSize = 13.sp,
                lineHeight = FloatingSummaryLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .graphicsLayer {
                        alpha = summarySwapProgress.value
                        translationX = transitionOffsetPx * (1f - summarySwapProgress.value)
                    }
                    .blur(maxBlur * (1f - summarySwapProgress.value)),
            )
        }
    }
}

@Composable
private fun ProgressOutlinePill(
    progress: Float,
    useGlass: Boolean,
    backdrop: Backdrop?,
    pillShape: GlassShape,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val strokeWidth = with(LocalDensity.current) { 2.5.dp.toPx() }
    val progressColor = colors.primary
    val trackColor = colors.primary.copy(alpha = 0.16f)

    val surfaceMod = if (useGlass && backdrop != null) {
        Modifier.glassPanel(
            backdrop = backdrop,
            shape = pillShape,
            shading = false,
            fallback = Modifier
                .clip(pillShape)
                .background(colors.surfaceContainer.copy(alpha = 0.96f)),
        )
    } else {
        Modifier
            .shadow(
                elevation = 8.dp,
                shape = RoundedCornerShape(999.dp),
                ambientColor = Color.Black.copy(alpha = 0.12f),
                spotColor = Color.Black.copy(alpha = 0.12f),
            )
            .clip(RoundedCornerShape(999.dp))
            .background(colors.surfaceContainer)
    }

    Box(
        modifier = modifier
            .height(FloatingSharedControlHeight)
            .then(surfaceMod)
            .drawWithContent {
                drawContent()
                drawRoundRect(
                    color = trackColor,
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                    style = Stroke(width = strokeWidth),
                )
                val rect = RectF(
                    strokeWidth / 2f,
                    strokeWidth / 2f,
                    size.width - strokeWidth / 2f,
                    size.height - strokeWidth / 2f,
                )
                val radius = rect.height() / 2f
                val androidPath = AndroidPath().apply {
                    addRoundRect(rect, radius, radius, AndroidPath.Direction.CW)
                }
                val measuredPath = PathMeasure(androidPath, false)
                val segmentPath = AndroidPath()
                measuredPath.getSegment(
                    0f,
                    measuredPath.length * progress.coerceIn(0f, 1f),
                    segmentPath,
                    true,
                )
                val paint = AndroidPaint().apply {
                    isAntiAlias = true
                    this.color = progressColor.toArgb()
                    style = AndroidPaint.Style.STROKE
                    this.strokeWidth = strokeWidth
                    strokeCap = AndroidPaint.Cap.ROUND
                    strokeJoin = AndroidPaint.Join.ROUND
                }
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawPath(segmentPath, paint)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}
