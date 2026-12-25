package com.asiermart.decibelproof

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.asiermart.decibelproof.billing.EntitlementManager
import com.asiermart.decibelproof.data.IncidentJournalRepository
import com.asiermart.decibelproof.data.SettingsRepository
import java.io.File

class DecibelProofApp : Application() {

    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var incidentRepository: IncidentJournalRepository
        private set
    lateinit var entitlementManager: EntitlementManager
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        incidentRepository = IncidentJournalRepository(
            incidentsRootDir = File(filesDir, "incidents"),
            exportCacheDir = File(cacheDir, "exports")
        )
        entitlementManager = EntitlementManager(this).apply {
            startConnection()
        }
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_NIGHT_WATCH_ID,
                getString(R.string.channel_night_watch_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_night_watch_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_NIGHT_WATCH_ID = "decibelproof_night_watch"
    }
}
