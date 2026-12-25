package com.asiermart.decibelproof

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.asiermart.decibelproof.ui.DecibelProofViewModel
import com.asiermart.decibelproof.ui.screens.JournalScreen
import com.asiermart.decibelproof.ui.screens.MeterScreen
import com.asiermart.decibelproof.ui.screens.NightWatchScreen
import com.asiermart.decibelproof.ui.screens.OnboardingScreen
import com.asiermart.decibelproof.ui.screens.PaywallScreen
import com.asiermart.decibelproof.ui.screens.SettingsScreen
import com.asiermart.decibelproof.ui.screens.VideoEvidenceDialog
import com.asiermart.decibelproof.ui.theme.DecibelProofTheme
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 15/16 Edge-to-Edge with explicit WindowInsetsCompat systemBars + displayCutout propagation
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { view, insets ->
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.tag = safe
            insets
        }

        setContent {
            DecibelProofTheme {
                DecibelProofRoot()
            }
        }
    }
}

@Composable
private fun DecibelProofRoot(viewModel: DecibelProofViewModel = viewModel()) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val runtimeState by viewModel.runtimeState.collectAsStateWithLifecycle()
    val incidents by viewModel.incidents.collectAsStateWithLifecycle()
    val heatmap by viewModel.heatmap.collectAsStateWithLifecycle()
    val isPro by viewModel.isPro.collectAsStateWithLifecycle()
    val offerPrices by viewModel.offerPrices.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val videoState by viewModel.videoState.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showPaywall by rememberSaveable { mutableStateOf(false) }
    var showVideoDialog by rememberSaveable { mutableStateOf(false) }
    var previewPdfFile by remember { mutableStateOf<File?>(null) }

    var hasMicPermission by remember { mutableStateOf(checkMicPermission(context)) }
    var ignoringBattery by remember { mutableStateOf(checkIgnoringBatteryOptimizations(context)) }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            viewModel.startLiveMeter()
        } else {
            Toast.makeText(
                context,
                context.getString(R.string.error_mic_permission_required),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showVideoDialog = true
        } else {
            Toast.makeText(
                context,
                context.getString(R.string.error_camera_permission_required),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    hasMicPermission = checkMicPermission(context)
                    ignoringBattery = checkIgnoringBatteryOptimizations(context)
                    viewModel.refreshIncidents()
                    if (hasMicPermission && settings.onboardingCompleted) {
                        viewModel.startLiveMeter()
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    viewModel.stopLiveMeter()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(settings.onboardingCompleted, hasMicPermission) {
        if (settings.onboardingCompleted && hasMicPermission) {
            viewModel.startLiveMeter()
        }
    }

    if (!settings.onboardingCompleted) {
        OnboardingScreen(
            onFinishedToPaywall = {
                viewModel.completeOnboarding()
                showPaywall = true
            },
            onSkipToFree = {
                viewModel.completeOnboarding()
            }
        )
        return
    }

    if (showPaywall) {
        PaywallScreen(
            offerPrices = offerPrices,
            onSelectPurchase = { plan ->
                val launched = activity != null && viewModel.launchPurchase(activity, plan)
                if (!launched) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.error_billing_unavailable),
                        Toast.LENGTH_LONG
                    ).show()
                }
            },
            onRestorePurchases = {
                viewModel.restorePurchases()
                Toast.makeText(
                    context,
                    context.getString(R.string.paywall_restore_checking),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismissToFree = { showPaywall = false }
        )
        return
    }

    fun shareFile(file: File, mimeType: String, subject: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, context.getString(R.string.share_chooser_title))
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.GraphicEq, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_meter)) }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.NightsStay, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_nightwatch)) }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.AutoMirrored.Filled.Assignment, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_journal)) }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Tune, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_settings)) }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> MeterScreen(
                    runtimeState = runtimeState,
                    settings = settings,
                    isPro = isPro,
                    incidentCount = incidents.size,
                    hasMicPermission = hasMicPermission,
                    categoryLabel = viewModel::categoryLabel,
                    onRequestMicPermission = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    onWeightingChanged = viewModel::updateWeightingMode,
                    onTimeWeightingChanged = viewModel::updateTimeWeighting,
                    onResetMetrics = viewModel::resetMeterMetrics,
                    onStartManualIncident = { cat ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        viewModel.startManualIncident(cat)
                    },
                    onStopManualIncident = viewModel::stopManualIncident,
                    onOpenVideoHud = {
                        val hasCam = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasCam) {
                            showVideoDialog = true
                        } else {
                            cameraLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onOpenCalibration = { selectedTab = 3 },
                    onOpenPaywall = { showPaywall = true }
                )

                1 -> NightWatchScreen(
                    runtimeState = runtimeState,
                    settings = settings,
                    isPro = isPro,
                    hasMicPermission = hasMicPermission,
                    isIgnoringBatteryOptimizations = ignoringBattery,
                    onRequestMicPermission = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    onRequestBatteryExemption = { openBatteryOptimizationSettings(context) },
                    onToggleNightWatch = { arm ->
                        if (arm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        viewModel.setNightWatchArmed(arm)
                    },
                    onWhoPresetChanged = viewModel::updateWhoPreset,
                    onCustomThresholdChanged = viewModel::updateCustomThresholdDb,
                    onAutoScheduleChanged = viewModel::updateAutoDayNightSchedule,
                    onPreRollEnabledChanged = viewModel::updatePreRollEnabled,
                    onOpenPaywall = { showPaywall = true }
                )

                2 -> JournalScreen(
                    incidents = incidents,
                    heatmap = heatmap,
                    playbackState = playbackState,
                    isPro = isPro,
                    previewPdfFile = previewPdfFile,
                    categoryLabel = viewModel::categoryLabel,
                    onPlayOrToggle = viewModel::playOrToggleIncident,
                    onUpdateIncident = viewModel::updateIncidentDetails,
                    onDeleteIncident = viewModel::deleteIncident,
                    onPreviewPdf = {
                        scope.launch {
                            previewPdfFile = viewModel.generatePdfReport(includeWatermark = !isPro)
                        }
                    },
                    onDismissPdfPreview = { previewPdfFile = null },
                    onExportPdf = {
                        scope.launch {
                            val pdf = viewModel.generatePdfReport(includeWatermark = false)
                            shareFile(pdf, "application/pdf", context.getString(R.string.pdf_title))
                        }
                    },
                    onExportCsv = {
                        scope.launch {
                            val csv = viewModel.generateCsvReport()
                            shareFile(csv, "text/csv", "DecibelProof CSV")
                        }
                    },
                    onExportZip = {
                        scope.launch {
                            val zip = viewModel.generateZipEvidenceBundle()
                            shareFile(zip, "application/zip", "DecibelProof Evidence ZIP")
                        }
                    },
                    onOpenPaywall = { showPaywall = true }
                )

                3 -> SettingsScreen(
                    settings = settings,
                    runtimeState = runtimeState,
                    isPro = isPro,
                    onOffsetChanged = viewModel::updateActiveCalibrationOffset,
                    onSelectProfile = viewModel::selectCalibrationProfile,
                    onAddProfile = viewModel::addCalibrationProfile,
                    onLocationLabelChanged = viewModel::updateLocationLabel,
                    onOpenPaywall = { showPaywall = true },
                    onRestorePurchases = {
                        viewModel.restorePurchases()
                        Toast.makeText(
                            context,
                            context.getString(R.string.paywall_restore_checking),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
            }
        }
    }

    if (showVideoDialog) {
        VideoEvidenceDialog(
            videoState = videoState,
            snapshot = runtimeState.snapshot,
            onStartRecording = { viewModel.startVideoHudRecording() },
            onStopRecording = viewModel::stopVideoHudRecording,
            onShareVideo = { file ->
                shareFile(file, "video/mp4", context.getString(R.string.video_hud_title))
            },
            onDismiss = { showVideoDialog = false }
        )
    }
}

private fun checkMicPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED
}

private fun checkIgnoringBatteryOptimizations(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

@SuppressLint("BatteryLife")
private fun openBatteryOptimizationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
        data = Uri.parse("package:${context.packageName}")
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
}
