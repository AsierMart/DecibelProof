package com.asiermart.decibelproof.billing

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.asiermart.decibelproof.BuildConfig
import java.security.MessageDigest

/**
 * Offline APK signing-certificate & integrity check for release builds.
 */
object AppIntegrityVerifier {

    /**
     * Paste lowercase 64-char hex SHA-256 fingerprint (no colons) from Play Console -> App signing.
     */
    const val EXPECTED_RELEASE_CERT_SHA256: String =
        "9ea8f0a2d2035e1fe67ab6d0c4f123e2f1432b5b78bce0eb31f49166c5da97f0"

    private const val PLAY_STORE_INSTALLER = "com.android.vending"

    fun isReleaseIntegrityValid(context: Context): Boolean {
        if (BuildConfig.DEBUG) return true

        val isDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (isDebuggable) return false

        if (EXPECTED_RELEASE_CERT_SHA256.isNotBlank()) {
            val actualCert = getApkSigningCertSha256(context)
            if (!actualCert.equals(EXPECTED_RELEASE_CERT_SHA256.trim(), ignoreCase = true)) {
                return false
            }
            if (!isInstalledFromPlayStore(context)) {
                return false
            }
        }
        return true
    }

    fun getApkSigningCertSha256(context: Context): String {
        return runCatching {
            val pm = context.packageManager
            val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val sigs = if (info.signingInfo?.hasMultipleSigners() == true) {
                    info.signingInfo?.apkContentsSigners
                } else {
                    info.signingInfo?.signingCertificateHistory
                }
                sigs?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures?.firstOrNull()?.toByteArray()
            }

            if (certBytes == null) "" else {
                MessageDigest.getInstance("SHA-256")
                    .digest(certBytes)
                    .joinToString(separator = "") { b -> "%02x".format(b) }
            }
        }.getOrDefault("")
    }

    fun isInstalledFromPlayStore(context: Context): Boolean {
        return runCatching {
            val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstallerPackageName(context.packageName)
            }
            installer == PLAY_STORE_INSTALLER
        }.getOrDefault(false)
    }

    fun getDeviceBindingId(context: Context): String {
        return runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
        }.getOrDefault("")
    }
}
