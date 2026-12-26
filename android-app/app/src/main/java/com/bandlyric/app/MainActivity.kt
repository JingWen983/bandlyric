package com.bandlyric.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bandlyric.app.data.BandLyricPrefs
import com.bandlyric.app.data.BandLyricSettings
import com.bandlyric.app.service.MediaMonitorService
import com.bandlyric.app.ui.BandLyricScreen
import com.bandlyric.app.ui.BandLyricUiState
import com.bandlyric.app.ui.OnboardingFlow
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val snackbarHostState = remember { SnackbarHostState() }

            val settingsFlow = remember(context) { BandLyricPrefs.observe(context) }
            val settings by settingsFlow.collectAsStateWithLifecycle()

            val listenerBound by MediaMonitorService.listenerBound.collectAsStateWithLifecycle()
            val wearStatus by MediaMonitorService.wearStatusFlow.collectAsStateWithLifecycle()
            val snapshot by MediaMonitorService.snapshotFlow.collectAsStateWithLifecycle()
            val coverPreview by MediaMonitorService.coverPreviewFlow.collectAsStateWithLifecycle()

            var permissionGranted by remember {
                mutableStateOf(isNotificationListenerEnabled(context))
            }
            var batteryOptimized by remember {
                mutableStateOf(isIgnoringBatteryOptimizations(context))
            }
            var miFitnessInstalled by remember {
                mutableStateOf(isMiFitnessInstalled(context))
            }
            val diagPlaceholder = stringResource(R.string.diag_placeholder)
            val diagBinding = stringResource(R.string.diag_binding)
            var diagnosticText by remember(diagPlaceholder, diagBinding) {
                mutableStateOf(
                    MediaMonitorService.instance?.buildDiagnosticReport()
                        ?: if (permissionGranted) diagBinding else diagPlaceholder,
                )
            }

            val postNotifLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { }

            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!granted) {
                        postNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }

            fun refreshPermissionAndService() {
                val svc = MediaMonitorService.instance
                val bound = MediaMonitorService.listenerBound.value
                val granted = isNotificationListenerEnabled(context) || bound
                permissionGranted = granted
                batteryOptimized = isIgnoringBatteryOptimizations(context)
                miFitnessInstalled = isMiFitnessInstalled(context)
                if (granted && !bound) {
                    requestListenerRebind(context)
                } else if (bound && (svc == null || !svc.hasActiveController())) {
                    svc?.reselectActiveSession()
                }
                diagnosticText = svc?.buildDiagnosticReport()
                    ?: if (granted) diagBinding else diagPlaceholder
            }

            LaunchedEffect(listenerBound) {
                refreshPermissionAndService()
            }

            LifecycleResumeEffect(Unit) {
                refreshPermissionAndService()
                onPauseOrDispose { }
            }

            val colorSchemeMode = when (settings.colorModeIndex) {
                BandLyricSettings.COLOR_MODE_LIGHT -> ColorSchemeMode.Light
                BandLyricSettings.COLOR_MODE_DARK -> ColorSchemeMode.Dark
                BandLyricSettings.COLOR_MODE_MONET_SYSTEM -> ColorSchemeMode.MonetSystem
                else -> ColorSchemeMode.System
            }
            val controller = remember(colorSchemeMode) {
                ThemeController(colorSchemeMode = colorSchemeMode)
            }

            val msgNeedPermission = stringResource(R.string.msg_need_permission)
            val msgServiceBinding = stringResource(R.string.msg_service_binding)
            val msgPermOpenFailed = stringResource(R.string.perm_open_failed)
            val msgBatteryOpenFailed = stringResource(R.string.battery_open_failed)
            val msgConnectRequested = stringResource(R.string.msg_connect_requested)
            val msgResendRequested = stringResource(R.string.msg_resend_requested)
            val msgDiagRefreshed = stringResource(R.string.msg_diag_refreshed)
            val msgDiagCopied = stringResource(R.string.msg_diag_copied)
            val msgOpenUrlFailed = stringResource(R.string.msg_open_url_failed)
            val msgRematchStarted = stringResource(R.string.msg_rematch_started)
            val msgRematchEmpty = stringResource(R.string.msg_rematch_empty)

            fun showMessage(text: String) {
                scope.launch {
                    snackbarHostState.showSnackbar(text)
                }
            }

            fun openExternalUrl(url: String) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Throwable) {
                    showMessage(msgOpenUrlFailed)
                }
            }

            fun handleMissingService() {
                val granted = isNotificationListenerEnabled(context)
                permissionGranted = granted
                if (granted) {
                    requestListenerRebind(context)
                    showMessage(msgServiceBinding)
                } else {
                    showMessage(msgNeedPermission)
                }
            }

            MiuixTheme(controller = controller) {
                val isDarkTheme = MiuixTheme.colorScheme.background.luminance() < 0.5f
                SideEffect {
                    val barStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                }

                val appVersion = remember(context) {
                    try {
                        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.1.0"
                    } catch (_: Throwable) {
                        "1.1.0"
                    }
                }
                val uiState = BandLyricUiState(
                    permissionGranted = permissionGranted,
                    batteryOptimized = batteryOptimized,
                    miFitnessInstalled = miFitnessInstalled,
                    serviceConnected = listenerBound,
                    wearStatus = wearStatus,
                    snapshot = snapshot,
                    coverPreview = coverPreview,
                    settings = settings,
                    diagnosticText = diagnosticText,
                )
                val openPermSettings = {
                    try {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    } catch (_: Throwable) {
                        showMessage(msgPermOpenFailed)
                    }
                }
                val openBattSettings = {
                    openBatteryOptimizationSettings(context) {
                        showMessage(msgBatteryOpenFailed)
                    }
                }
                val connectBandAction = {
                    val svc = MediaMonitorService.instance
                    if (svc != null) {
                        svc.connectBand(launchApp = true)
                        showMessage(msgConnectRequested)
                    } else {
                        handleMissingService()
                    }
                }

                Crossfade(
                    targetState = settings.onboardingCompleted,
                    label = "onboarding_root_transition",
                ) { completed ->
                    if (!completed) {
                        OnboardingFlow(
                            state = uiState,
                            onOpenPermissionSettings = openPermSettings,
                            onOpenBatterySettings = openBattSettings,
                            onConnectBand = connectBandAction,
                            onSendCoverChange = { enabled ->
                                BandLyricPrefs.setSendCover(context, enabled)
                            },
                            onUsePngChange = { enabled ->
                                BandLyricPrefs.setUsePngCover(context, enabled)
                            },
                            onOnlineLyricsChange = { enabled ->
                                BandLyricPrefs.setOnlineLyricsEnabled(context, enabled)
                            },
                            onLyricSourceOrderChange = { order ->
                                BandLyricPrefs.setOnlineLyricSourceOrder(context, order)
                            },
                            onDisabledLyricSourcesChange = { disabled ->
                                BandLyricPrefs.setDisabledLyricSources(context, disabled)
                            },
                            onListenAllPlayersChange = { enabled ->
                                BandLyricPrefs.setListenAllPlayers(context, enabled)
                                MediaMonitorService.instance?.reselectActiveSession()
                            },
                            onAllowedPlayersChange = { pkgs ->
                                BandLyricPrefs.setAllowedPlayerPackages(context, pkgs)
                                MediaMonitorService.instance?.reselectActiveSession()
                            },
                            onUseGlassChange = { enabled ->
                                BandLyricPrefs.setUseGlass(context, enabled)
                            },
                            onThemeModeChange = { index ->
                                BandLyricPrefs.setColorModeIndex(context, index)
                            },
                            onComplete = {
                                BandLyricPrefs.setOnboardingCompleted(context, true)
                            },
                        )
                    } else {
                        BandLyricScreen(
                            state = uiState,
                            appVersion = appVersion,
                            snackbarHostState = snackbarHostState,
                            onOpenPermissionSettings = openPermSettings,
                            onOpenBatterySettings = openBattSettings,
                            onConnectBand = connectBandAction,
                            onResendSong = {
                                val svc = MediaMonitorService.instance
                                if (svc != null) {
                                    svc.resendCurrentSong()
                                    showMessage(msgResendRequested)
                                } else {
                                    handleMissingService()
                                }
                            },
                            onMediaAction = { action ->
                                val svc = MediaMonitorService.instance
                                if (svc != null) {
                                    svc.handleRemoteCommand(action)
                                } else {
                                    handleMissingService()
                                }
                            },
                            onRematchOnlineLyrics = {
                                val svc = MediaMonitorService.instance
                                if (svc != null) {
                                    showMessage(msgRematchStarted)
                                    svc.rematchOnlineLyrics { source, count ->
                                        if (!source.isNullOrBlank() && count > 0) {
                                            showMessage(getString(R.string.msg_rematch_ok, source, count))
                                        } else {
                                            showMessage(msgRematchEmpty)
                                        }
                                    }
                                } else {
                                    handleMissingService()
                                }
                            },
                            onSendCoverChange = { enabled ->
                                BandLyricPrefs.setSendCover(context, enabled)
                            },
                            onUsePngChange = { enabled ->
                                BandLyricPrefs.setUsePngCover(context, enabled)
                            },
                            onOnlineLyricsChange = { enabled ->
                                BandLyricPrefs.setOnlineLyricsEnabled(context, enabled)
                            },
                            onLyricSourceOrderChange = { order ->
                                BandLyricPrefs.setOnlineLyricSourceOrder(context, order)
                            },
                            onDisabledLyricSourcesChange = { disabled ->
                                BandLyricPrefs.setDisabledLyricSources(context, disabled)
                            },
                            onListenAllPlayersChange = { enabled ->
                                BandLyricPrefs.setListenAllPlayers(context, enabled)
                                MediaMonitorService.instance?.reselectActiveSession()
                            },
                            onAllowedPlayersChange = { pkgs ->
                                BandLyricPrefs.setAllowedPlayerPackages(context, pkgs)
                                MediaMonitorService.instance?.reselectActiveSession()
                            },
                            onUseGlassChange = { enabled ->
                                BandLyricPrefs.setUseGlass(context, enabled)
                            },
                            onThemeModeChange = { index ->
                                BandLyricPrefs.setColorModeIndex(context, index)
                            },
                            onRestartOnboarding = {
                                BandLyricPrefs.setOnboardingCompleted(context, false)
                            },
                            onOpenRepo = { openExternalUrl(GITHUB_REPO_URL) },
                            onOpenIssues = { openExternalUrl(GITHUB_ISSUES_URL) },
                            onRefreshDiagnostic = {
                                diagnosticText = MediaMonitorService.instance?.buildDiagnosticReport() ?: diagPlaceholder
                                showMessage(msgDiagRefreshed)
                            },
                            onCopyDiagnostic = {
                                val report = MediaMonitorService.instance?.buildDiagnosticReport() ?: diagnosticText
                                diagnosticText = report
                                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("BandLyricDiag", report))
                                showMessage(msgDiagCopied)
                            },
                        )
                    }
                }
            }
        }
    }

    private fun isNotificationListenerEnabled(context: Context): Boolean {
        val component = ComponentName(context, MediaMonitorService::class.java)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                if (nm != null && nm.isNotificationListenerAccessGranted(component)) {
                    return true
                }
            } catch (_: Throwable) {
                // Fall through to legacy checks
            }
        }

        try {
            if (NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)) {
                return true
            }
        } catch (_: Throwable) {
            // Fall through to Settings.Secure check
        }

        return try {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            if (flat.isNullOrBlank()) {
                false
            } else {
                flat.split(':').any { entry ->
                    val cn = ComponentName.unflattenFromString(entry)
                    cn == component || cn?.packageName == context.packageName
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun isMiFitnessInstalled(context: Context): Boolean {
        val pm = context.packageManager
        return listOf("com.xiaomi.wearable", "com.mi.health").any { pkg ->
            try {
                pm.getPackageInfo(pkg, 0)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        } catch (_: Throwable) {
            false
        }
    }

    @SuppressLint("BatteryLife")
    private fun openBatteryOptimizationSettings(context: Context, onError: () -> Unit) {
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}"),
            )
            startActivity(intent)
        } catch (_: Throwable) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Throwable) {
                onError()
            }
        }
    }

    private fun requestListenerRebind(context: Context) {
        try {
            NotificationListenerService.requestRebind(
                ComponentName(context, MediaMonitorService::class.java),
            )
        } catch (_: Throwable) {
            // Ignore on restricted ROM states
        }
    }

    companion object {
        private const val GITHUB_REPO_URL = "https://github.com/JingWen983/bandlyric"
        private const val GITHUB_ISSUES_URL = "https://github.com/JingWen983/bandlyric/issues"
    }
}
