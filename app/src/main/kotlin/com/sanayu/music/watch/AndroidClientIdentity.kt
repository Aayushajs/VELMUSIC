package com.sanayu.music.watch

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.sanayu.music.BuildConfig
import com.sanayu.music.cinema.AppIdentity
import com.sanayu.music.cinema.ClientIdentityProvider
import com.sanayu.music.cinema.DeviceIdStore
import com.sanayu.music.cinema.DeviceInfo
import java.security.MessageDigest
import java.util.Locale
import java.util.TimeZone

/**
 * Android-backed [DeviceIdStore] using a dedicated private SharedPreferences file that is
 * strictly separate from authentication credentials. Generates a random app-specific UUID;
 * never reads hardware identifiers (IMEI, MAC, serial) or spoofs device fingerprints.
 */
class AndroidDeviceIdStore(context: Context) : DeviceIdStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getOrCreate(): String = synchronized(this) {
        prefs.getString(KEY_DEVICE_ID, null)?.takeIf(String::isNotBlank)
            ?: DeviceInfo.generateDeviceId().also { generated ->
                prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
            }
    }

    override fun reset(): String = synchronized(this) {
        DeviceInfo.generateDeviceId().also { generated ->
            prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
        }
    }

    private companion object {
        const val PREFS_NAME = "sanayu_cinema_device_id"
        const val KEY_DEVICE_ID = "app_device_id"
    }
}

/**
 * Provides this application's genuine identity (`BuildConfig.APPLICATION_ID`, `VERSION_NAME`,
 * `VERSION_CODE`, and our own APK signing certificate digest) and legitimate device metadata.
 */
class AndroidClientIdentityProvider(
    context: Context,
    private val deviceIdStore: DeviceIdStore = AndroidDeviceIdStore(context),
) : ClientIdentityProvider {
    private val appContext = context.applicationContext

    private val ownSigningCertSha256: String? by lazy { readOwnSigningCertSha256(appContext) }

    override fun appIdentity(): AppIdentity = AppIdentity(
        packageName = BuildConfig.APPLICATION_ID,
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        signingCertSha256 = ownSigningCertSha256,
        appDisplayName = "Sanayu",
        osDescription = "Android ${Build.VERSION.RELEASE}",
        deviceModel = listOf(Build.MANUFACTURER, Build.MODEL)
            .filter(String::isNotBlank)
            .joinToString(" "),
    )

    override fun deviceInfo(): DeviceInfo = DeviceInfo(
        deviceId = deviceIdStore.getOrCreate(),
        platform = "android",
        osVersion = Build.VERSION.RELEASE.orEmpty(),
        manufacturer = Build.MANUFACTURER.orEmpty(),
        model = Build.MODEL.orEmpty(),
        language = Locale.getDefault().toLanguageTag(),
        timezone = TimeZone.getDefault().id,
    )

    @Suppress("DEPRECATION")
    private fun readOwnSigningCertSha256(context: Context): String? = runCatching {
        val pm = context.packageManager
        val pkgName = context.packageName
        val signatureBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val pkgInfo = pm.getPackageInfo(pkgName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = pkgInfo.signingInfo ?: return@runCatching null
            val signers = if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
            signers?.firstOrNull()?.toByteArray()
        } else {
            pm.getPackageInfo(pkgName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()?.toByteArray()
        } ?: return@runCatching null
        MessageDigest.getInstance("SHA-256").digest(signatureBytes)
            .joinToString("") { "%02x".format(it) }
    }.getOrNull()
}
