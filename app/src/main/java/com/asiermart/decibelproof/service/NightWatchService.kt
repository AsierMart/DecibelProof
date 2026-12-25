package com.asiermart.decibelproof.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.asiermart.decibelproof.DecibelProofApp
import com.asiermart.decibelproof.MainActivity
import com.asiermart.decibelproof.R
import com.asiermart.decibelproof.billing.BillingProducts
import com.asiermart.decibelproof.data.IncidentHandle
import com.asiermart.decibelproof.data.IncidentStatus
import com.asiermart.decibelproof.data.NoiseCategory
import com.asiermart.decibelproof.dsp.AcousticDspEngine
import com.asiermart.decibelproof.dsp.CircularPcmPreRollBuffer
import com.asiermart.decibelproof.dsp.NoiseThresholdDetector
import com.asiermart.decibelproof.dsp.ThresholdAction
import com.asiermart.decibelproof.recording.AdtsHeaderWriter
import com.asiermart.decibelproof.recording.CrashSafeIncidentEncoder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/**
 * Foreground Service managing continuous acoustic DSP measurement, the 5-second circular
 * pre-roll RAM buffer, and crash-safe ADTS+fsync Night Watch recording with screen off.
 *
 * Modes:
 * 1. Live Meter (foreground UI open): measures live dBA/dBC and keeps 5s pre-roll warm.
 * 2. Night Watch (Pro): promotes to Foreground Service + PARTIAL_WAKE_LOCK so overnight
 *    automatic threshold recording works reliably until morning.
 * 3. Manual Incident Capture (Free up to 5 / Pro unlimited): grabs the 5s pre-roll + live
 *    recording until the user stops and saves the incident.
 */
class NightWatchService : Service() {

    private lateinit var app: DecibelProofApp
    private val dspEngine = AcousticDspEngine()
    private val preRollBuffer = CircularPcmPreRollBuffer(durationSeconds = 5)
    private val thresholdDetector = NoiseThresholdDetector()

    private val isAudioLoopRunning = AtomicBoolean(false)
    private val isNightWatchArmed = AtomicBoolean(false)
    private val isLiveMeterRequested = AtomicBoolean(false)
    private val pendingManualCommand = AtomicReference<ManualCommand?>(null)

    private var audioThread: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private sealed interface ManualCommand {
        data class Start(val category: NoiseCategory) : ManualCommand
        data object Stop : ManualCommand
    }

    override fun onCreate() {
        super.onCreate()
        app = application as DecibelProofApp
        applySettingsToEngines()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        applySettingsToEngines()

        when (intent?.action) {
            ACTION_START_LIVE_METER -> {
                isLiveMeterRequested.set(true)
                ensureAudioLoopRunning()
            }
            ACTION_STOP_LIVE_METER -> {
                isLiveMeterRequested.set(false)
                stopIfCompletelyIdle()
            }
            ACTION_ARM_NIGHT_WATCH -> {
                if (!app.entitlementManager.isPro.value) {
                    Log.w(TAG, "Night Watch requires Pro entitlement")
                    stopIfCompletelyIdle()
                    return START_NOT_STICKY
                }
                if (!hasMicPermission()) {
                    NightWatchStateHolder.updateState {
                        it.copy(lastError = getString(R.string.error_mic_permission_required))
                    }
                    stopIfCompletelyIdle()
                    return START_NOT_STICKY
                }
                isNightWatchArmed.set(true)
                thresholdDetector.reset()
                promoteToForeground(isRecording = false)
                acquireWakeLock()
                NightWatchStateHolder.updateState {
                    it.copy(
                        isNightWatchArmed = true,
                        nightWatchStartedAtMs = it.nightWatchStartedAtMs ?: System.currentTimeMillis(),
                        nightWatchCapturedCount = 0,
                        lastError = null
                    )
                }
                ensureAudioLoopRunning()
            }
            ACTION_DISARM_NIGHT_WATCH -> {
                isNightWatchArmed.set(false)
                releaseWakeLock()
                NightWatchStateHolder.updateState {
                    it.copy(
                        isNightWatchArmed = false,
                        nightWatchStartedAtMs = null
                    )
                }
                stopForegroundCompat()
                stopIfCompletelyIdle()
            }
            ACTION_START_MANUAL_INCIDENT -> {
                val isPro = app.entitlementManager.isPro.value
                if (!isPro && app.incidentRepository.countIncidents() >= BillingProducts.FREE_MAX_INCIDENTS) {
                    NightWatchStateHolder.updateState {
                        it.copy(lastError = getString(R.string.error_free_limit_reached))
                    }
                    return START_NOT_STICKY
                }
                val catName = intent.getStringExtra(EXTRA_CATEGORY)
                val cat = catName?.let { runCatching { NoiseCategory.valueOf(it) }.getOrNull() }
                    ?: NoiseCategory.OTHER
                promoteToForeground(isRecording = true)
                acquireWakeLock()
                pendingManualCommand.set(ManualCommand.Start(cat))
                ensureAudioLoopRunning()
            }
            ACTION_STOP_MANUAL_INCIDENT -> {
                pendingManualCommand.set(ManualCommand.Stop)
            }
            ACTION_RESET_METRICS -> {
                dspEngine.resetMetrics()
                NightWatchStateHolder.updateState {
                    it.copy(snapshot = dspEngine.currentSnapshot())
                }
            }
            ACTION_REFRESH_SETTINGS -> {
                applySettingsToEngines()
            }
        }

        return if (isNightWatchArmed.get()) START_STICKY else START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isNightWatchArmed.set(false)
        isLiveMeterRequested.set(false)
        stopAudioLoop()
        releaseWakeLock()
        NightWatchStateHolder.updateState { NightWatchRuntimeState() }
        super.onDestroy()
    }

    private fun applySettingsToEngines() {
        val s = app.settingsRepository.settings.value
        dspEngine.configure(
            weighting = s.weightingMode,
            timeWeighting = s.timeWeighting,
            calibrationOffsetDb = s.activeCalibrationOffsetDb
        )
        thresholdDetector.updateThreshold(s.effectiveThresholdDb())
    }

    private fun ensureAudioLoopRunning() {
        if (!hasMicPermission()) {
            NightWatchStateHolder.updateState {
                it.copy(lastError = getString(R.string.error_mic_permission_required))
            }
            return
        }
        if (isAudioLoopRunning.compareAndSet(false, true)) {
            val thread = Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                runAudioLoop()
            }, "DecibelProof-DSP")
            audioThread = thread
            thread.start()
        }
    }

    private fun stopAudioLoop() {
        isAudioLoopRunning.set(false)
        val t = audioThread
        if (t != null && t != Thread.currentThread()) {
            runCatching { t.join(3000L) }
        }
        audioThread = null
    }

    private fun stopIfCompletelyIdle() {
        val st = NightWatchStateHolder.state.value
        if (!isNightWatchArmed.get() && !isLiveMeterRequested.get() && !st.isRecordingIncident) {
            stopAudioLoop()
            stopForegroundCompat()
            releaseWakeLock()
            stopSelf()
        }
    }

    @SuppressLint("MissingPermission")
    private fun runAudioLoop() {
        var audioRecord: AudioRecord? = null
        var activeEncoder: CrashSafeIncidentEncoder? = null
        var activeHandle: IncidentHandle? = null
        var activeIsManual = false
        var activeCategory = NoiseCategory.OTHER
        var activeStartedAtMs = 0L
        var activePeakDb = 0.0
        var activeMinDb = 130.0
        var activeEnergySum = 0.0
        var activeEnergySamples = 0L

        fun finalizeActiveIncident(completedCleanly: Boolean) {
            val encoder = activeEncoder ?: return
            val handle = activeHandle ?: return
            val endedAtMs = System.currentTimeMillis()
            val encodedDurationMs = encoder.finish()

            val leqDb = if (activeEnergySamples > 0) {
                10.0 * log10(activeEnergySum / activeEnergySamples)
            } else {
                activePeakDb
            }
            val durationMs = max(encodedDurationMs, endedAtMs - activeStartedAtMs)
            val s = app.settingsRepository.settings.value

            app.incidentRepository.finalizeIncident(
                handle = handle,
                endedAtMs = endedAtMs,
                durationMs = durationMs,
                peakDb = activePeakDb,
                leqDb = leqDb,
                minDb = if (activeMinDb < 130.0) activeMinDb else activePeakDb,
                thresholdDb = s.effectiveThresholdDb(),
                weightingMode = s.weightingMode,
                category = activeCategory,
                isAutoCaptured = !activeIsManual,
                status = if (completedCleanly) IncidentStatus.COMPLETED else IncidentStatus.RECOVERED,
                locationLabel = s.locationLabel
            )

            val wasAuto = !activeIsManual
            activeEncoder = null
            activeHandle = null
            activeIsManual = false

            NightWatchStateHolder.updateState { current ->
                current.copy(
                    isRecordingIncident = false,
                    isManualRecording = false,
                    activeIncidentId = null,
                    activeIncidentElapsedMs = 0L,
                    nightWatchCapturedCount = if (wasAuto && isNightWatchArmed.get()) {
                        current.nightWatchCapturedCount + 1
                    } else {
                        current.nightWatchCapturedCount
                    },
                    lastFsyncTimestampMs = System.currentTimeMillis()
                )
            }
            NightWatchStateHolder.notifyIncidentsChanged()

            if (isNightWatchArmed.get()) {
                promoteToForeground(isRecording = false)
            } else {
                stopForegroundCompat()
                releaseWakeLock()
            }
        }

        fun beginIncident(isManual: Boolean, category: NoiseCategory, initialDb: Double) {
            if (activeEncoder != null) return
            val s = app.settingsRepository.settings.value
            val preRollPcm = if (s.preRollEnabled) preRollBuffer.snapshot() else null
            val preRollDurationMs = if (preRollPcm != null) {
                (preRollPcm.size.toLong() * 1000L) / (AdtsHeaderWriter.SAMPLE_RATE_44100 * 2L)
            } else 0L

            val now = System.currentTimeMillis()
            val startedAt = now - preRollDurationMs
            val handle = app.incidentRepository.createIncidentHandle(
                startedAtMs = startedAt,
                thresholdDb = s.effectiveThresholdDb(),
                weightingMode = s.weightingMode,
                category = category,
                isAutoCaptured = !isManual,
                locationLabel = s.locationLabel
            )
            val encoder = CrashSafeIncidentEncoder(
                incidentDir = handle.dir,
                fsyncIntervalMs = 1500L,
                chunkDurationMs = 10_000L
            )
            if (!encoder.start(preRollPcm)) {
                handle.dir.deleteRecursively()
                return
            }

            activeEncoder = encoder
            activeHandle = handle
            activeIsManual = isManual
            activeCategory = category
            activeStartedAtMs = startedAt
            activePeakDb = initialDb
            activeMinDb = initialDb
            activeEnergySum = Math.pow(10.0, initialDb / 10.0)
            activeEnergySamples = 1L

            if (isNightWatchArmed.get() || isManual) {
                promoteToForeground(isRecording = true)
            }

            NightWatchStateHolder.updateState {
                it.copy(
                    isRecordingIncident = true,
                    isManualRecording = isManual,
                    activeIncidentId = handle.id,
                    activeIncidentElapsedMs = preRollDurationMs,
                    lastFsyncTimestampMs = System.currentTimeMillis(),
                    lastError = null
                )
            }
        }

        try {
            val minBuf = AudioRecord.getMinBufferSize(
                AdtsHeaderWriter.SAMPLE_RATE_44100,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            require(minBuf > 0) { "AudioRecord unsupported ($minBuf)" }
            val bufSize = max(minBuf * 2, PCM_READ_BYTES * 4)

            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                AdtsHeaderWriter.SAMPLE_RATE_44100,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize
            )
            check(audioRecord.state == AudioRecord.STATE_INITIALIZED) {
                "Unable to initialize microphone"
            }

            audioRecord.startRecording()
            preRollBuffer.clear()
            NightWatchStateHolder.updateState { it.copy(isAudioActive = true, lastError = null) }

            val pcmBuffer = ByteArray(PCM_READ_BYTES)
            var uiUpdateCounter = 0

            while (isAudioLoopRunning.get()) {
                val read = audioRecord.read(pcmBuffer, 0, pcmBuffer.size)
                if (read <= 0) continue

                val nowMs = System.currentTimeMillis()
                val snapshot = dspEngine.processPcm16Le(pcmBuffer, read)

                // Handle manual start/stop requests
                when (val cmd = pendingManualCommand.getAndSet(null)) {
                    is ManualCommand.Start -> {
                        if (activeEncoder != null && !activeIsManual) {
                            finalizeActiveIncident(completedCleanly = true)
                            thresholdDetector.reset()
                        }
                        beginIncident(isManual = true, category = cmd.category, initialDb = snapshot.currentDb)
                    }
                    is ManualCommand.Stop -> {
                        if (activeEncoder != null && activeIsManual) {
                            finalizeActiveIncident(completedCleanly = true)
                        }
                    }
                    null -> Unit
                }

                // If Night Watch was disarmed while an auto incident was active, close it cleanly
                if (!isNightWatchArmed.get() && activeEncoder != null && !activeIsManual) {
                    finalizeActiveIncident(completedCleanly = true)
                    thresholdDetector.reset()
                }

                val currentEnc = activeEncoder
                if (currentEnc != null) {
                    currentEnc.feedPcmBlock(pcmBuffer, 0, read)
                    activePeakDb = max(activePeakDb, snapshot.currentDb)
                    activeMinDb = min(activeMinDb, snapshot.currentDb)
                    activeEnergySum += Math.pow(10.0, snapshot.instantDb / 10.0)
                    activeEnergySamples++

                    if (!activeIsManual && isNightWatchArmed.get()) {
                        val action = thresholdDetector.onMeasurement(snapshot.currentDb, nowMs)
                        if (action is ThresholdAction.FinishIncident) {
                            finalizeActiveIncident(completedCleanly = true)
                        }
                    }
                } else {
                    // Keep the 5-second circular RAM pre-roll buffer warm
                    preRollBuffer.write(pcmBuffer, 0, read)

                    if (isNightWatchArmed.get()) {
                        val action = thresholdDetector.onMeasurement(snapshot.currentDb, nowMs)
                        if (action is ThresholdAction.StartIncident) {
                            beginIncident(
                                isManual = false,
                                category = NoiseCategory.OTHER,
                                initialDb = action.triggerDb
                            )
                        }
                    }
                }

                uiUpdateCounter++
                if (uiUpdateCounter % 2 == 0) {
                    val elapsed = if (activeEncoder != null) {
                        max(0L, nowMs - activeStartedAtMs)
                    } else 0L
                    NightWatchStateHolder.updateState { current ->
                        current.copy(
                            isAudioActive = true,
                            isNightWatchArmed = isNightWatchArmed.get(),
                            preRollFillFraction = preRollBuffer.fillFraction(),
                            activeIncidentElapsedMs = elapsed,
                            snapshot = snapshot
                        )
                    }
                }

                // Exit loop if neither live meter, night watch, nor manual recording is active
                if (!isLiveMeterRequested.get() && !isNightWatchArmed.get() && activeEncoder == null) {
                    break
                }
            }

            if (activeEncoder != null) {
                finalizeActiveIncident(completedCleanly = true)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Audio DSP loop error", t)
            if (activeEncoder != null) {
                runCatching { finalizeActiveIncident(completedCleanly = false) }
            }
            NightWatchStateHolder.updateState {
                it.copy(
                    isAudioActive = false,
                    lastError = t.message ?: "Microphone error"
                )
            }
        } finally {
            isAudioLoopRunning.set(false)
            runCatching { audioRecord?.stop() }
            runCatching { audioRecord?.release() }
            NightWatchStateHolder.updateState {
                it.copy(
                    isAudioActive = false,
                    isRecordingIncident = false,
                    isManualRecording = false,
                    activeIncidentId = null
                )
            }
            if (!isNightWatchArmed.get()) {
                stopForegroundCompat()
                releaseWakeLock()
            }
        }
    }

    private fun promoteToForeground(isRecording: Boolean) {
        val notification = buildNotification(isRecording)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else 0
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        }.onFailure {
            Log.e(TAG, "Unable to start foreground service", it)
        }
    }

    private fun buildNotification(isRecording: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val threshold = app.settingsRepository.settings.value.effectiveThresholdDb().toInt()
        val title = if (isRecording) {
            getString(R.string.notif_recording_title)
        } else {
            getString(R.string.notif_nightwatch_title)
        }
        val text = if (isRecording) {
            getString(R.string.notif_recording_text)
        } else {
            getString(R.string.notif_nightwatch_text, threshold)
        }

        return NotificationCompat.Builder(this, DecibelProofApp.CHANNEL_NIGHT_WATCH_ID)
            .setSmallIcon(R.drawable.ic_stat_decibel)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DecibelProof:NightWatch").apply {
            setReferenceCounted(false)
            acquire(14 * 60 * 60 * 1000L) // Safety cap 14h overnight
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun stopForegroundCompat() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private const val TAG = "NightWatchService"
        private const val NOTIFICATION_ID = 5001
        private const val PCM_READ_BYTES = 2048 // 1024 samples (~23.2 ms)

        const val ACTION_START_LIVE_METER = "com.asiermart.decibelproof.START_LIVE_METER"
        const val ACTION_STOP_LIVE_METER = "com.asiermart.decibelproof.STOP_LIVE_METER"
        const val ACTION_ARM_NIGHT_WATCH = "com.asiermart.decibelproof.ARM_NIGHT_WATCH"
        const val ACTION_DISARM_NIGHT_WATCH = "com.asiermart.decibelproof.DISARM_NIGHT_WATCH"
        const val ACTION_START_MANUAL_INCIDENT = "com.asiermart.decibelproof.START_MANUAL_INCIDENT"
        const val ACTION_STOP_MANUAL_INCIDENT = "com.asiermart.decibelproof.STOP_MANUAL_INCIDENT"
        const val ACTION_RESET_METRICS = "com.asiermart.decibelproof.RESET_METRICS"
        const val ACTION_REFRESH_SETTINGS = "com.asiermart.decibelproof.REFRESH_SETTINGS"
        const val EXTRA_CATEGORY = "extra_category"

        fun startLiveMeter(context: Context) {
            runCatching {
                context.startService(Intent(context, NightWatchService::class.java).setAction(ACTION_START_LIVE_METER))
            }
        }

        fun stopLiveMeter(context: Context) {
            runCatching {
                context.startService(Intent(context, NightWatchService::class.java).setAction(ACTION_STOP_LIVE_METER))
            }
        }

        fun armNightWatch(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, NightWatchService::class.java).setAction(ACTION_ARM_NIGHT_WATCH)
            )
        }

        fun disarmNightWatch(context: Context) {
            runCatching {
                context.startService(Intent(context, NightWatchService::class.java).setAction(ACTION_DISARM_NIGHT_WATCH))
            }
        }

        fun startManualIncident(context: Context, category: NoiseCategory = NoiseCategory.OTHER) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, NightWatchService::class.java).apply {
                    action = ACTION_START_MANUAL_INCIDENT
                    putExtra(EXTRA_CATEGORY, category.name)
                }
            )
        }

        fun stopManualIncident(context: Context) {
            runCatching {
                context.startService(Intent(context, NightWatchService::class.java).setAction(ACTION_STOP_MANUAL_INCIDENT))
            }
        }

        fun resetMetrics(context: Context) {
            runCatching {
                context.startService(Intent(context, NightWatchService::class.java).setAction(ACTION_RESET_METRICS))
            }
        }

        fun refreshSettings(context: Context) {
            if (!NightWatchStateHolder.state.value.isAudioActive) return
            runCatching {
                context.startService(Intent(context, NightWatchService::class.java).setAction(ACTION_REFRESH_SETTINGS))
            }
        }
    }
}
