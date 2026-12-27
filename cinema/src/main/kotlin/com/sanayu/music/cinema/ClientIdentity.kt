package com.sanayu.music.cinema

import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Genuine identity of this application. Never impersonates another application's
 * package name, version, User-Agent, or signing certificate.
 */
data class AppIdentity(
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val signingCertSha256: String? = null,
    val appDisplayName: String = "Sanayu",
    val osDescription: String = "Android",
    val deviceModel: String = "",
) {
    init {
        require(packageName.isNotBlank()) { "packageName must not be blank" }
        require(versionName.isNotBlank()) { "versionName must not be blank" }
        require(versionCode > 0) { "versionCode must be positive" }
    }

    /** Transparent User-Agent derived strictly from our own application identity. */
    val userAgent: String
        get() {
            val details = buildList {
                if (osDescription.isNotBlank()) add(osDescription)
                if (deviceModel.isNotBlank()) add(deviceModel)
                add(packageName)
            }.joinToString("; ")
            return "$appDisplayName/$versionName ($details)"
        }

    fun toHeaders(): Map<String, String> = buildMap {
        put("User-Agent", userAgent)
        put("X-App-Package", packageName)
        put("X-App-Version", versionName)
        put("X-App-Version-Code", versionCode.toString())
        signingCertSha256?.takeIf(String::isNotBlank)?.let { put("X-App-Cert-SHA256", it) }
    }
}

/**
 * Legitimate, app-scoped device metadata kept strictly separate from authentication credentials.
 *
 * Security invariants:
 * - Uses a stable random app-specific installation identifier (not IMEI/MAC/serial/spoofed fingerprint).
 * - Never injects forged `X-Forwarded-For`, fake TCP source IP, or spoofed geo-headers.
 */
data class DeviceInfo(
    val deviceId: String,
    val platform: String = "android",
    val osVersion: String = "",
    val manufacturer: String = "",
    val model: String = "",
    val language: String = Locale.getDefault().toLanguageTag(),
    val timezone: String = TimeZone.getDefault().id,
) {
    init {
        require(deviceId.isNotBlank()) { "deviceId must not be blank" }
    }

    fun toHeaders(): Map<String, String> = buildMap {
        put("X-Device-Id", deviceId)
        put("X-Device-Platform", platform)
        if (osVersion.isNotBlank()) put("X-OS-Version", osVersion)
        if (language.isNotBlank()) put("Accept-Language", language)
        if (timezone.isNotBlank()) put("X-Timezone", timezone)
    }

    companion object {
        /** Generates a fresh random app-specific installation identifier. */
        fun generateDeviceId(): String = UUID.randomUUID().toString()
    }
}

/** Persistence abstraction for the stable app-specific device identifier (separate from auth store). */
interface DeviceIdStore {
    fun getOrCreate(): String
    fun reset(): String
}

/** In-memory [DeviceIdStore] suitable for tests and ephemeral runtimes. */
class InMemoryDeviceIdStore(initialId: String? = null) : DeviceIdStore {
    @Volatile
    private var id: String? = initialId?.takeIf(String::isNotBlank)

    override fun getOrCreate(): String = synchronized(this) {
        id ?: DeviceInfo.generateDeviceId().also { id = it }
    }

    override fun reset(): String = synchronized(this) {
        DeviceInfo.generateDeviceId().also { id = it }
    }
}

/** Supplies genuine [AppIdentity] and [DeviceInfo] for outgoing requests. */
interface ClientIdentityProvider {
    fun appIdentity(): AppIdentity
    fun deviceInfo(): DeviceInfo

    /** Merges non-sensitive app and device headers without touching forbidden spoofing headers. */
    fun standardHeaders(): Map<String, String> = buildMap {
        putAll(appIdentity().toHeaders())
        putAll(deviceInfo().toHeaders())
    }.filterKeys { it.lowercase() !in ForbiddenHeaders }

    companion object {
        val ForbiddenHeaders: Set<String> = setOf(
            "x-forwarded-for",
            "x-real-ip",
            "x-client-ip",
            "true-client-ip",
            "cf-connecting-ip",
            "forwarded",
        )
    }
}

/** Configurable request timeout and bounded retry policy. */
data class NetworkRetryPolicy(
    val connectTimeoutMs: Long = 15_000L,
    val readTimeoutMs: Long = 25_000L,
    val callTimeoutMs: Long = 40_000L,
    val maxRetries: Int = 2,
    val baseDelayMs: Long = 400L,
    val maxDelayMs: Long = 8_000L,
    val totalBudgetMs: Long = 15_000L,
) {
    init {
        require(connectTimeoutMs > 0 && readTimeoutMs > 0 && callTimeoutMs > 0) { "Timeouts must be positive" }
        require(maxRetries >= 0) { "maxRetries must not be negative" }
    }

    /**
     * Returns the delay in milliseconds before retrying, or null when the failure should not be
     * retried (e.g. client errors, 401/403 auth errors, timeouts, or exhausted retry budget).
     */
    fun nextDelayMs(error: MovieBoxError, attempt: Int, elapsedMs: Long): Long? {
        if (attempt >= maxRetries) return null
        val wait = when (error) {
            is MovieBoxError.RateLimited -> error.retryAfterSeconds?.coerceAtLeast(1L)?.times(1_000L)
                ?: backoffMs(attempt)
            is MovieBoxError.HttpError -> if (error.status in 500..599) backoffMs(attempt) else return null
            is MovieBoxError.Network -> backoffMs(attempt)
            is MovieBoxError.DnsFailure -> backoffMs(attempt)
            is MovieBoxError.Timeout,
            is MovieBoxError.AuthRequired,
            is MovieBoxError.InsecureTransport,
            is MovieBoxError.Unauthorized,
            is MovieBoxError.ApiError,
            is MovieBoxError.InvalidResponse,
            -> return null
        }
        return wait.takeIf { elapsedMs + it <= totalBudgetMs }
    }

    fun backoffMs(attempt: Int): Long =
        (baseDelayMs shl attempt.coerceIn(0, 6)).coerceAtMost(maxDelayMs)
}
