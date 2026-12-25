package com.asiermart.decibelproof.data

import android.content.Context
import com.asiermart.decibelproof.dsp.TimeWeighting
import com.asiermart.decibelproof.dsp.WeightingMode
import com.asiermart.decibelproof.dsp.WhoPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class UserSettings(
    val onboardingCompleted: Boolean = false,
    val weightingMode: WeightingMode = WeightingMode.DBA,
    val timeWeighting: TimeWeighting = TimeWeighting.FAST,
    val whoPreset: WhoPreset = WhoPreset.NIGHT_OUTDOOR_45,
    val customThresholdDb: Double = 50.0,
    val autoDayNightSchedule: Boolean = false,
    val preRollEnabled: Boolean = true,
    val locationLabel: String = "",
    val activeCalibrationProfileId: String = DEFAULT_PROFILE_ID,
    val calibrationProfiles: List<CalibrationProfile> = listOf(
        CalibrationProfile(DEFAULT_PROFILE_ID, "Default Mic", 0.0)
    )
) {
    val activeCalibrationProfile: CalibrationProfile
        get() = calibrationProfiles.firstOrNull { it.id == activeCalibrationProfileId }
            ?: calibrationProfiles.first()

    val activeCalibrationOffsetDb: Double
        get() = activeCalibrationProfile.offsetDb

    fun effectiveThresholdDb(hourOfDay: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)): Double {
        if (autoDayNightSchedule) {
            val isNight = hourOfDay >= NIGHT_START_HOUR || hourOfDay < NIGHT_END_HOUR
            return if (isNight) {
                if (whoPreset == WhoPreset.NIGHT_INDOOR_35) 35.0 else 45.0
            } else {
                WhoPreset.DAY_RESIDENTIAL_55.defaultThresholdDb
            }
        }
        return when (whoPreset) {
            WhoPreset.CUSTOM -> customThresholdDb
            else -> whoPreset.defaultThresholdDb
        }
    }

    companion object {
        const val DEFAULT_PROFILE_ID = "default"
        const val NIGHT_START_HOUR = 22
        const val NIGHT_END_HOUR = 7
    }
}

class SettingsRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    fun update(transform: (UserSettings) -> UserSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        save(next)
    }

    private fun load(): UserSettings {
        val weighting = prefs.getString(KEY_WEIGHTING, WeightingMode.DBA.name)
            ?.let { runCatching { WeightingMode.valueOf(it) }.getOrNull() }
            ?: WeightingMode.DBA
        val timeWeighting = prefs.getString(KEY_TIME_WEIGHTING, TimeWeighting.FAST.name)
            ?.let { runCatching { TimeWeighting.valueOf(it) }.getOrNull() }
            ?: TimeWeighting.FAST
        val preset = prefs.getString(KEY_WHO_PRESET, WhoPreset.NIGHT_OUTDOOR_45.name)
            ?.let { runCatching { WhoPreset.valueOf(it) }.getOrNull() }
            ?: WhoPreset.NIGHT_OUTDOOR_45

        val profilesRaw = prefs.getString(KEY_PROFILES, null)
        val profiles = parseProfiles(profilesRaw).ifEmpty {
            listOf(CalibrationProfile(UserSettings.DEFAULT_PROFILE_ID, "Default Mic", 0.0))
        }
        val activeId = prefs.getString(KEY_ACTIVE_PROFILE, profiles.first().id) ?: profiles.first().id

        return UserSettings(
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_DONE, false),
            weightingMode = weighting,
            timeWeighting = timeWeighting,
            whoPreset = preset,
            customThresholdDb = prefs.getFloat(KEY_CUSTOM_THRESHOLD, 50f).toDouble(),
            autoDayNightSchedule = prefs.getBoolean(KEY_AUTO_SCHEDULE, false),
            preRollEnabled = prefs.getBoolean(KEY_PRE_ROLL, true),
            locationLabel = prefs.getString(KEY_LOCATION_LABEL, "") ?: "",
            activeCalibrationProfileId = activeId,
            calibrationProfiles = profiles
        )
    }

    private fun save(s: UserSettings) {
        prefs.edit()
            .putBoolean(KEY_ONBOARDING_DONE, s.onboardingCompleted)
            .putString(KEY_WEIGHTING, s.weightingMode.name)
            .putString(KEY_TIME_WEIGHTING, s.timeWeighting.name)
            .putString(KEY_WHO_PRESET, s.whoPreset.name)
            .putFloat(KEY_CUSTOM_THRESHOLD, s.customThresholdDb.toFloat())
            .putBoolean(KEY_AUTO_SCHEDULE, s.autoDayNightSchedule)
            .putBoolean(KEY_PRE_ROLL, s.preRollEnabled)
            .putString(KEY_LOCATION_LABEL, s.locationLabel)
            .putString(KEY_ACTIVE_PROFILE, s.activeCalibrationProfileId)
            .putString(KEY_PROFILES, serializeProfiles(s.calibrationProfiles))
            .apply()
    }

    private fun serializeProfiles(list: List<CalibrationProfile>): String {
        return list.joinToString(separator = "\n") { p ->
            val safeName = p.name.replace("|", " ").replace("\n", " ")
            "${p.id}|$safeName|${p.offsetDb}"
        }
    }

    private fun parseProfiles(raw: String?): List<CalibrationProfile> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val parts = line.split("|")
            if (parts.size < 3) return@mapNotNull null
            val offset = parts[2].toDoubleOrNull() ?: return@mapNotNull null
            CalibrationProfile(parts[0], parts[1], offset.coerceIn(-25.0, 25.0))
        }
    }

    companion object {
        private const val PREFS_NAME = "decibelproof_settings"
        private const val KEY_ONBOARDING_DONE = "onboarding_completed"
        private const val KEY_WEIGHTING = "weighting_mode"
        private const val KEY_TIME_WEIGHTING = "time_weighting"
        private const val KEY_WHO_PRESET = "who_preset"
        private const val KEY_CUSTOM_THRESHOLD = "custom_threshold_db"
        private const val KEY_AUTO_SCHEDULE = "auto_day_night_schedule"
        private const val KEY_PRE_ROLL = "pre_roll_enabled"
        private const val KEY_LOCATION_LABEL = "location_label"
        private const val KEY_ACTIVE_PROFILE = "active_calibration_profile_id"
        private const val KEY_PROFILES = "calibration_profiles"
    }
}
