package com.asiermart.decibelproof.ui

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.asiermart.decibelproof.DecibelProofApp
import com.asiermart.decibelproof.R
import com.asiermart.decibelproof.billing.BillingOfferPrices
import com.asiermart.decibelproof.billing.ProPlanOption
import com.asiermart.decibelproof.data.CalibrationProfile
import com.asiermart.decibelproof.data.DayHourHeatmap
import com.asiermart.decibelproof.data.HeatmapBuilder
import com.asiermart.decibelproof.data.IncidentRecord
import com.asiermart.decibelproof.data.NoiseCategory
import com.asiermart.decibelproof.data.UserSettings
import com.asiermart.decibelproof.dsp.TimeWeighting
import com.asiermart.decibelproof.dsp.WeightingMode
import com.asiermart.decibelproof.dsp.WhoPreset
import com.asiermart.decibelproof.export.CsvExporter
import com.asiermart.decibelproof.export.EvidenceZipPackager
import com.asiermart.decibelproof.export.NoiseReportPdfGenerator
import com.asiermart.decibelproof.export.PdfReportStrings
import com.asiermart.decibelproof.service.NightWatchRuntimeState
import com.asiermart.decibelproof.service.NightWatchService
import com.asiermart.decibelproof.service.NightWatchStateHolder
import com.asiermart.decibelproof.ui.playback.IncidentAudioPlayer
import com.asiermart.decibelproof.ui.playback.PlaybackState
import com.asiermart.decibelproof.video.DecibelVideoRecorder
import com.asiermart.decibelproof.video.VideoRecorderState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class DecibelProofViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as DecibelProofApp
    private val pdfGenerator = NoiseReportPdfGenerator()
    private val audioPlayer = IncidentAudioPlayer(application, viewModelScope)
    private val videoRecorder = DecibelVideoRecorder(application) {
        NightWatchStateHolder.state.value.snapshot
    }

    val settings: StateFlow<UserSettings> = app.settingsRepository.settings
    val runtimeState: StateFlow<NightWatchRuntimeState> = NightWatchStateHolder.state
    val isPro: StateFlow<Boolean> = app.entitlementManager.isPro
    val offerPrices: StateFlow<BillingOfferPrices> = app.entitlementManager.offerPrices
    val playbackState: StateFlow<PlaybackState> = audioPlayer.state
    val videoState: StateFlow<VideoRecorderState> = videoRecorder.state

    private val _incidents = MutableStateFlow<List<IncidentRecord>>(emptyList())
    val incidents: StateFlow<List<IncidentRecord>> = _incidents.asStateFlow()

    private val _heatmap = MutableStateFlow(HeatmapBuilder.build(emptyList()))
    val heatmap: StateFlow<DayHourHeatmap> = _heatmap.asStateFlow()

    init {
        refreshIncidents()
        viewModelScope.launch {
            NightWatchStateHolder.incidentsRevision.collectLatest {
                refreshIncidents()
            }
        }
    }

    fun refreshIncidents() {
        viewModelScope.launch(Dispatchers.IO) {
            val activeId = NightWatchStateHolder.state.value.activeIncidentId
            val loaded = app.incidentRepository.recoverAndLoadIncidents(activeIncidentId = activeId)
            _incidents.value = loaded
            _heatmap.value = HeatmapBuilder.build(loaded)
        }
    }

    fun completeOnboarding() {
        app.settingsRepository.update { it.copy(onboardingCompleted = true) }
    }

    fun startLiveMeter() = NightWatchService.startLiveMeter(app)
    fun stopLiveMeter() = NightWatchService.stopLiveMeter(app)
    fun resetMeterMetrics() = NightWatchService.resetMetrics(app)

    fun setNightWatchArmed(armed: Boolean) {
        if (armed) {
            NightWatchService.armNightWatch(app)
        } else {
            NightWatchService.disarmNightWatch(app)
        }
    }

    fun startManualIncident(category: NoiseCategory) {
        NightWatchService.startManualIncident(app, category)
    }

    fun stopManualIncident() {
        NightWatchService.stopManualIncident(app)
    }

    fun updateWeightingMode(mode: WeightingMode) {
        app.settingsRepository.update { it.copy(weightingMode = mode) }
        NightWatchService.refreshSettings(app)
    }

    fun updateTimeWeighting(tw: TimeWeighting) {
        app.settingsRepository.update { it.copy(timeWeighting = tw) }
        NightWatchService.refreshSettings(app)
    }

    fun updateWhoPreset(preset: WhoPreset) {
        app.settingsRepository.update { it.copy(whoPreset = preset) }
        NightWatchService.refreshSettings(app)
    }

    fun updateCustomThresholdDb(db: Double) {
        app.settingsRepository.update {
            it.copy(
                whoPreset = WhoPreset.CUSTOM,
                customThresholdDb = db.coerceIn(25.0, 100.0)
            )
        }
        NightWatchService.refreshSettings(app)
    }

    fun updateAutoDayNightSchedule(enabled: Boolean) {
        app.settingsRepository.update { it.copy(autoDayNightSchedule = enabled) }
        NightWatchService.refreshSettings(app)
    }

    fun startVideoHudRecording(): Boolean = videoRecorder.startRecording()
    fun stopVideoHudRecording() = videoRecorder.stopRecording()

    fun updatePreRollEnabled(enabled: Boolean) {
        app.settingsRepository.update { it.copy(preRollEnabled = enabled) }
    }

    fun updateLocationLabel(label: String) {
        app.settingsRepository.update { it.copy(locationLabel = label.take(100)) }
    }

    fun updateActiveCalibrationOffset(offsetDb: Double) {
        val clamped = offsetDb.coerceIn(-25.0, 25.0)
        app.settingsRepository.update { s ->
            val updatedProfiles = s.calibrationProfiles.map { p ->
                if (p.id == s.activeCalibrationProfileId) p.copy(offsetDb = clamped) else p
            }
            s.copy(calibrationProfiles = updatedProfiles)
        }
        NightWatchService.refreshSettings(app)
    }

    fun selectCalibrationProfile(profileId: String) {
        app.settingsRepository.update { it.copy(activeCalibrationProfileId = profileId) }
        NightWatchService.refreshSettings(app)
    }

    fun addCalibrationProfile(name: String, offsetDb: Double) {
        val cleanName = name.trim().take(32)
        if (cleanName.isEmpty()) return
        val newProfile = CalibrationProfile(
            id = "prof_${UUID.randomUUID().toString().take(6)}",
            name = cleanName,
            offsetDb = offsetDb.coerceIn(-25.0, 25.0)
        )
        app.settingsRepository.update { s ->
            s.copy(
                calibrationProfiles = s.calibrationProfiles + newProfile,
                activeCalibrationProfileId = newProfile.id
            )
        }
        NightWatchService.refreshSettings(app)
    }

    fun updateIncidentDetails(incidentId: String, category: NoiseCategory, notes: String) {
        viewModelScope.launch(Dispatchers.IO) {
            app.incidentRepository.updateIncidentDetails(incidentId, category, notes)
            refreshIncidents()
        }
    }

    fun deleteIncident(incident: IncidentRecord) {
        if (playbackState.value.incidentId == incident.id) {
            audioPlayer.stop()
        }
        viewModelScope.launch(Dispatchers.IO) {
            app.incidentRepository.deleteIncident(incident.id)
            refreshIncidents()
        }
    }

    fun playOrToggleIncident(incident: IncidentRecord) {
        audioPlayer.playOrToggle(incident.id) {
            app.incidentRepository.getPlayableAudioFile(incident)
        }
    }

    fun seekPlayback(posMs: Long) = audioPlayer.seekTo(posMs)
    fun stopPlayback() = audioPlayer.stop()

    fun launchPurchase(activity: Activity, plan: ProPlanOption): Boolean {
        return app.entitlementManager.launchPurchase(activity, plan)
    }

    fun restorePurchases() {
        app.entitlementManager.restorePurchases()
    }

    suspend fun generatePdfReport(includeWatermark: Boolean): File = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val prefix = if (includeWatermark) "DecibelProof_Preview_" else "DecibelProof_Report_"
        val outFile = File(app.cacheDir, "exports/$prefix$stamp.pdf")
        val s = settings.value
        pdfGenerator.generateReport(
            outputFile = outFile,
            incidents = incidents.value,
            calibrationProfileName = s.activeCalibrationProfile.name,
            calibrationOffsetDb = s.activeCalibrationOffsetDb,
            locationLabel = s.locationLabel,
            strings = buildLocalizedPdfStrings(),
            includeWatermark = includeWatermark
        )
    }

    suspend fun generateCsvReport(): File = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val outFile = File(app.cacheDir, "exports/DecibelProof_Log_$stamp.csv")
        CsvExporter.writeCsvFile(
            outputFile = outFile,
            incidents = incidents.value,
            categoryLabelProvider = { categoryLabel(it) }
        )
    }

    suspend fun generateZipEvidenceBundle(): File = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val pdfFile = generatePdfReport(includeWatermark = false)
        val csvFile = generateCsvReport()
        val zipFile = File(app.cacheDir, "exports/DecibelProof_Evidence_$stamp.zip")
        EvidenceZipPackager.createBundle(
            outputZip = zipFile,
            pdfFile = pdfFile,
            csvFile = csvFile,
            incidents = incidents.value,
            repository = app.incidentRepository
        )
    }

    fun categoryLabel(category: NoiseCategory): String = when (category) {
        NoiseCategory.FOOTSTEPS_IMPACTS -> app.getString(R.string.cat_footsteps)
        NoiseCategory.MUSIC_PARTY -> app.getString(R.string.cat_music)
        NoiseCategory.CONSTRUCTION -> app.getString(R.string.cat_construction)
        NoiseCategory.DOG_BARKING -> app.getString(R.string.cat_dog)
        NoiseCategory.TRAFFIC_BAR -> app.getString(R.string.cat_traffic_bar)
        NoiseCategory.HVAC_APPLIANCE -> app.getString(R.string.cat_hvac)
        NoiseCategory.VOICES_SHOUTING -> app.getString(R.string.cat_voices)
        NoiseCategory.OTHER -> app.getString(R.string.cat_other)
    }

    private fun buildLocalizedPdfStrings(): PdfReportStrings {
        return PdfReportStrings(
            documentTitle = app.getString(R.string.pdf_title),
            documentSubtitle = app.getString(R.string.pdf_subtitle),
            periodLabel = app.getString(R.string.pdf_period),
            locationLabel = app.getString(R.string.pdf_location),
            calibrationLabel = app.getString(R.string.pdf_calibration),
            generatedLabel = app.getString(R.string.pdf_generated),
            summaryTitle = app.getString(R.string.pdf_summary_title),
            kpiIncidents = app.getString(R.string.pdf_kpi_incidents),
            kpiMaxPeak = app.getString(R.string.pdf_kpi_max_peak),
            kpiOverallLeq = app.getString(R.string.pdf_kpi_leq),
            kpiExceedances = app.getString(R.string.pdf_kpi_exceedances),
            kpiNightEvents = app.getString(R.string.pdf_kpi_night),
            heatmapTitle = app.getString(R.string.pdf_heatmap_title),
            heatmapSubtitle = app.getString(R.string.pdf_heatmap_subtitle),
            dayLabels = listOf(
                app.getString(R.string.day_mon),
                app.getString(R.string.day_tue),
                app.getString(R.string.day_wed),
                app.getString(R.string.day_thu),
                app.getString(R.string.day_fri),
                app.getString(R.string.day_sat),
                app.getString(R.string.day_sun)
            ),
            tableTitle = app.getString(R.string.pdf_table_title),
            colDateTime = app.getString(R.string.pdf_col_datetime),
            colDuration = app.getString(R.string.pdf_col_duration),
            colCategory = app.getString(R.string.pdf_col_category),
            colPeak = app.getString(R.string.pdf_col_peak),
            colLeq = app.getString(R.string.pdf_col_leq),
            colLimit = app.getString(R.string.pdf_col_limit),
            colNotes = app.getString(R.string.pdf_col_notes),
            integrityTitle = app.getString(R.string.pdf_integrity_title),
            integritySubtitle = app.getString(R.string.pdf_integrity_subtitle),
            disclaimerText = app.getString(R.string.pdf_disclaimer),
            watermarkText = app.getString(R.string.pdf_watermark),
            autoLabel = app.getString(R.string.badge_auto),
            manualLabel = app.getString(R.string.badge_manual),
            pageLabel = app.getString(R.string.pdf_page),
            categoryLabelProvider = ::categoryLabel
        )
    }

    override fun onCleared() {
        audioPlayer.stop()
        videoRecorder.stopRecording()
        super.onCleared()
    }
}
