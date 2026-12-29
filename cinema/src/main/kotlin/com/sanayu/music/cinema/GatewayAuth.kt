package com.sanayu.music.cinema

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Authorized gateway configuration supplied via environment variables, local.properties,
 * or secure secret storage — never hardcoded in source or copied from another application.
 *
 * Configuration interface keys:
 * - `GATEWAY_SECRET`
 * - `GATEWAY_APP_ID`
 * - `GATEWAY_BASE_URL`
 * - `GATEWAY_REGION`
 */
data class GatewayConfig(
    val appId: String,
    val baseUrl: String,
    val region: String = "",
    val secret: String,
    val keyId: String = DEFAULT_KEY_ID,
    val signingEnabled: Boolean = false,
    val signingSpec: GatewaySigningSpec = GatewaySigningSpec(),
    val previousKeyId: String? = null,
    val previousSecret: String? = null,
    val previousKeyValidUntilEpochMs: Long = 0L,
) {
    val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')

    /** True only when explicitly authorized and every required credential field is present. */
    val isConfigured: Boolean
        get() = appId.isNotBlank() &&
            secret.isNotBlank() &&
            MediaServiceRegistry.isHttpsUrl(normalizedBaseUrl) &&
            MediaServiceRegistry.isApiBaseUrl(normalizedBaseUrl)

    val isSigningReady: Boolean
        get() = signingEnabled && isConfigured

    init {
        if (normalizedBaseUrl.isNotEmpty()) {
            require(MediaServiceRegistry.isHttpsUrl(normalizedBaseUrl)) {
                "GATEWAY_BASE_URL must use https://"
            }
            require(MediaServiceRegistry.isApiBaseUrl(normalizedBaseUrl)) {
                "GATEWAY_BASE_URL must not target a CDN, static, web, or inactive host"
            }
        }
    }

    /** Redacts secrets so accidental logging never exposes credentials. */
    override fun toString(): String =
        "GatewayConfig(appId=${appId.ifBlank { "<unset>" }}, baseUrl=${normalizedBaseUrl.ifBlank { "<unset>" }}, " +
            "region=${region.ifBlank { "<unset>" }}, keyId=$keyId, secret=${if (secret.isBlank()) "<unset>" else "<redacted>"}, " +
            "signingEnabled=$signingEnabled, hasPreviousKey=${!previousSecret.isNullOrBlank()})"

    companion object {
        const val DEFAULT_KEY_ID = "primary"
        const val ENV_SECRET = "GATEWAY_SECRET"
        const val ENV_APP_ID = "GATEWAY_APP_ID"
        const val ENV_BASE_URL = "GATEWAY_BASE_URL"
        const val ENV_REGION = "GATEWAY_REGION"
        const val ENV_KEY_ID = "GATEWAY_KEY_ID"
        const val ENV_SIGNING_ENABLED = "GATEWAY_SIGNING_ENABLED"

        /**
         * Builds a [GatewayConfig] from a supplied map (e.g. `System.getenv()` or BuildConfig values).
         * Returns null when required authorized values are absent.
         */
        fun fromMap(values: Map<String, String?>): GatewayConfig? {
            val appId = values[ENV_APP_ID].orEmpty().trim()
            val secret = values[ENV_SECRET].orEmpty().trim()
            val baseUrl = values[ENV_BASE_URL].orEmpty().trim().trimEnd('/')
            val region = values[ENV_REGION].orEmpty().trim()
            val keyId = values[ENV_KEY_ID]?.trim()?.takeIf(String::isNotEmpty) ?: DEFAULT_KEY_ID
            val signingEnabled = values[ENV_SIGNING_ENABLED].equals("true", ignoreCase = true)
            if (appId.isEmpty() || secret.isEmpty() || baseUrl.isEmpty()) return null
            if (!MediaServiceRegistry.isHttpsUrl(baseUrl) || !MediaServiceRegistry.isApiBaseUrl(baseUrl)) return null
            return GatewayConfig(
                appId = appId,
                baseUrl = baseUrl,
                region = region,
                secret = secret,
                keyId = keyId,
                signingEnabled = signingEnabled,
            )
        }
    }
}

enum class SignatureEncoding {
    HEX_LOWER,
    BASE64,
}

/**
 * Configurable canonical request signing specification.
 *
 * Defaults reflect a standard HMAC-SHA256 canonical envelope. Replace header names, encoding,
 * or timestamp format only to match the API owner's explicitly authorized specification.
 */
data class GatewaySigningSpec(
    val algorithm: String = "HmacSHA256",
    val signatureVersion: String = "v1",
    val encoding: SignatureEncoding = SignatureEncoding.HEX_LOWER,
    val appIdHeader: String = "X-Gateway-App-Id",
    val regionHeader: String = "X-Gateway-Region",
    val keyIdHeader: String = "X-Gateway-Key-Id",
    val timestampHeader: String = "X-Gateway-Timestamp",
    val nonceHeader: String = "X-Gateway-Nonce",
    val contentHashHeader: String = "X-Gateway-Content-SHA256",
    val signatureHeader: String = "X-Gateway-Signature",
    val signatureVersionHeader: String = "X-Gateway-Signature-Version",
    val signedHeaderNames: Set<String> = emptySet(),
    val maxClockSkewMs: Long = 300_000L,
) {
    /** Headers whose values must always be redacted from logs and diagnostics. */
    val sensitiveHeaders: Set<String>
        get() = setOf(
            signatureHeader.lowercase(),
            "authorization",
            "cookie",
            "set-cookie",
            "x-auth-token",
            "x-api-key",
        )
}

/** Output of signing a single outgoing request. Secrets are excluded from [toString]. */
data class GatewaySignedResult(
    val canonicalRequest: String,
    val bodyHashSha256: String,
    val timestampEpochSeconds: Long,
    val nonce: String,
    val keyId: String,
    val signature: String,
    val headers: Map<String, String>,
) {
    override fun toString(): String =
        "GatewaySignedResult(keyId=$keyId, timestamp=$timestampEpochSeconds, bodyHash=${bodyHashSha256.take(12)}..., " +
            "signature=<redacted>, headerKeys=${headers.keys.sorted()})"
}

/**
 * Thread-safe credential holder supporting atomic rotation with a grace period for the
 * previous key so in-flight requests and verification remain uninterrupted.
 */
data class GatewayCredential(
    val keyId: String,
    val secret: String,
    val previousKeyId: String? = null,
    val previousSecret: String? = null,
    val previousValidUntilEpochMs: Long = 0L,
) {
    override fun toString(): String =
        "GatewayCredential(keyId=$keyId, secret=<redacted>, hasPrevious=${!previousSecret.isNullOrBlank()})"
}

/**
 * Centralized HMAC gateway request signer and verifier.
 *
 * Security invariants:
 * - Only signs when [GatewayConfig.signingEnabled] is true and authorized credentials are present.
 * - Never embeds default secrets or impersonates third-party applications.
 * - Uses constant-time comparison (`MessageDigest.isEqual`) for signature verification.
 * - Supports safe credential rotation with bounded grace window.
 * - Never exposes raw secrets or full signatures in logs.
 */
class GatewayAuthSigner(
    private val config: GatewayConfig,
    private val clockEpochMs: () -> Long = System::currentTimeMillis,
    private val nonceProvider: () -> String = ::randomNonceHex,
) : MovieBoxAuthProvider {
    private val spec: GatewaySigningSpec = config.signingSpec
    private val credentialRef = AtomicReference(
        GatewayCredential(
            keyId = config.keyId,
            secret = config.secret,
            previousKeyId = config.previousKeyId,
            previousSecret = config.previousSecret,
            previousValidUntilEpochMs = config.previousKeyValidUntilEpochMs,
        ),
    )

    val isAuthorized: Boolean
        get() = config.isSigningReady && credentialRef.get().secret.isNotBlank()

    val currentKeyId: String
        get() = credentialRef.get().keyId

    /**
     * Atomically rotates the active signing credential while keeping the previous credential
     * valid for verification during [gracePeriodMs].
     */
    fun rotateCredential(
        newKeyId: String,
        newSecret: String,
        gracePeriodMs: Long = DEFAULT_ROTATION_GRACE_MS,
    ) {
        require(newKeyId.isNotBlank()) { "newKeyId must not be blank" }
        require(newSecret.isNotBlank()) { "newSecret must not be blank" }
        require(gracePeriodMs >= 0L) { "gracePeriodMs must not be negative" }
        val expiry = if (gracePeriodMs == 0L) 0L else clockEpochMs() + gracePeriodMs
        credentialRef.updateAndGet { current ->
            GatewayCredential(
                keyId = newKeyId.trim(),
                secret = newSecret,
                previousKeyId = current.keyId.takeIf { gracePeriodMs > 0L && current.secret.isNotBlank() },
                previousSecret = current.secret.takeIf { gracePeriodMs > 0L && current.secret.isNotBlank() },
                previousValidUntilEpochMs = expiry,
            )
        }
    }

    /** Removes any retained previous credential after rotation completes. */
    fun purgePreviousCredential() {
        credentialRef.updateAndGet { current ->
            current.copy(
                previousKeyId = null,
                previousSecret = null,
                previousValidUntilEpochMs = 0L,
            )
        }
    }

    /**
     * Supplies baseline non-signed identity headers for [MovieBoxAuthProvider] compatibility
     * when configured. Request-specific HMAC signatures must be generated with [sign].
     */
    override suspend fun authorization(): MovieBoxAuthorization? {
        if (!config.isConfigured) return null
        val headers = buildMap {
            put(spec.appIdHeader, config.appId)
            if (config.region.isNotBlank()) put(spec.regionHeader, config.region)
            if (isAuthorized) {
                put(spec.keyIdHeader, credentialRef.get().keyId)
                put(spec.signatureVersionHeader, spec.signatureVersion)
            }
        }
        return MovieBoxAuthorization(headers)
    }

    /**
     * Generates a canonical request, SHA-256 body hash, and HMAC signature for [request].
     * Returns [MovieBoxResult.Blocked] with [MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED] when
     * signing is disabled or authorized credentials are missing.
     */
    fun sign(
        request: MovieBoxRequest,
        timestampEpochSeconds: Long = clockEpochMs() / 1_000L,
        nonce: String = nonceProvider(),
    ): MovieBoxResult<GatewaySignedResult> {
        if (!isAuthorized) {
            return MovieBoxResult.Blocked(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED)
        }
        if (!MediaServiceRegistry.isHttpsUrl(request.url)) {
            return MovieBoxResult.Blocked(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED)
        }
        val credential = credentialRef.get()
        val bodyHash = sha256Hex(request.body.orEmpty())
        val canonical = buildCanonicalRequest(
            method = request.method,
            url = request.url,
            headers = request.headers,
            timestampEpochSeconds = timestampEpochSeconds,
            nonce = nonce,
            bodyHashSha256 = bodyHash,
        )
        val signature = computeHmac(canonical, credential.secret)
        val signedHeaders = buildMap {
            putAll(request.headers)
            put(spec.appIdHeader, config.appId)
            if (config.region.isNotBlank()) put(spec.regionHeader, config.region)
            put(spec.keyIdHeader, credential.keyId)
            put(spec.signatureVersionHeader, spec.signatureVersion)
            put(spec.timestampHeader, timestampEpochSeconds.toString())
            put(spec.nonceHeader, nonce)
            put(spec.contentHashHeader, bodyHash)
            put(spec.signatureHeader, signature)
        }
        return MovieBoxResult.Success(
            GatewaySignedResult(
                canonicalRequest = canonical,
                bodyHashSha256 = bodyHash,
                timestampEpochSeconds = timestampEpochSeconds,
                nonce = nonce,
                keyId = credential.keyId,
                signature = signature,
                headers = signedHeaders,
            ),
        )
    }

    /** Returns a copy of [request] with authorized HMAC gateway headers attached. */
    fun signRequest(
        request: MovieBoxRequest,
        timestampEpochSeconds: Long = clockEpochMs() / 1_000L,
        nonce: String = nonceProvider(),
    ): MovieBoxResult<MovieBoxRequest> = when (val signed = sign(request, timestampEpochSeconds, nonce)) {
        is MovieBoxResult.Success -> MovieBoxResult.Success(request.copy(headers = signed.value.headers))
        is MovieBoxResult.Blocked -> signed
        is MovieBoxResult.HttpFailure -> signed
        is MovieBoxResult.Error -> signed
    }

    /**
     * Verifies a signed request using constant-time comparison against the active credential
     * and, during a rotation grace window, the previous credential. Also enforces clock skew.
     */
    fun verify(
        request: MovieBoxRequest,
        providedSignature: String,
        timestampEpochSeconds: Long,
        nonce: String,
        keyId: String? = null,
    ): Boolean {
        if (!config.isSigningReady || providedSignature.isBlank() || nonce.isBlank()) return false
        val nowMs = clockEpochMs()
        val requestMs = timestampEpochSeconds * 1_000L
        if (kotlin.math.abs(nowMs - requestMs) > spec.maxClockSkewMs) return false

        val bodyHash = sha256Hex(request.body.orEmpty())
        val canonical = buildCanonicalRequest(
            method = request.method,
            url = request.url,
            headers = request.headers,
            timestampEpochSeconds = timestampEpochSeconds,
            nonce = nonce,
            bodyHashSha256 = bodyHash,
        )
        val credential = credentialRef.get()
        val candidates = buildList {
            if (keyId == null || keyId == credential.keyId) {
                add(credential.secret)
            }
            val prevSecret = credential.previousSecret
            if (!prevSecret.isNullOrBlank() &&
                nowMs <= credential.previousValidUntilEpochMs &&
                (keyId == null || keyId == credential.previousKeyId)
            ) {
                add(prevSecret)
            }
        }
        return candidates.any { secret ->
            val expected = computeHmac(canonical, secret)
            constantTimeEquals(expected, providedSignature)
        }
    }

    /**
     * Builds the deterministic canonical request representation:
     * 1. Uppercase HTTP method
     * 2. Normalized path (defaults to `/`)
     * 3. Sorted canonical query string (RFC 3986 percent-encoded)
     * 4. `appId`
     * 5. `region`
     * 6. `timestampEpochSeconds`
     * 7. `nonce`
     * 8. Lowercase sorted extra canonical headers (if specified in [GatewaySigningSpec.signedHeaderNames])
     * 9. Lowercase hex SHA-256 of request body
     */
    fun buildCanonicalRequest(
        method: String,
        url: String,
        headers: Map<String, String>,
        timestampEpochSeconds: Long,
        nonce: String,
        bodyHashSha256: String,
    ): String {
        val uri = URI(url.trim())
        val normalizedMethod = method.trim().uppercase()
        val normalizedPath = uri.rawPath?.takeIf(String::isNotEmpty) ?: "/"
        val canonicalQuery = canonicalizeQuery(uri.rawQuery)
        val canonicalHeaders = canonicalizeHeaders(headers, spec.signedHeaderNames)
        return buildString {
            append(normalizedMethod).append('\n')
            append(normalizedPath).append('\n')
            append(canonicalQuery).append('\n')
            append(config.appId).append('\n')
            append(config.region).append('\n')
            append(timestampEpochSeconds).append('\n')
            append(nonce).append('\n')
            if (canonicalHeaders.isNotEmpty()) {
                append(canonicalHeaders).append('\n')
            }
            append(bodyHashSha256.lowercase())
        }
    }

    /** Redacts sensitive header values before emitting logs or diagnostic output. */
    fun redactHeaders(headers: Map<String, String>): Map<String, String> {
        val sensitive = spec.sensitiveHeaders
        return headers.mapValues { (key, value) ->
            if (key.lowercase() in sensitive) "<redacted>" else value
        }
    }

    private fun computeHmac(payload: String, secret: String): String {
        val mac = Mac.getInstance(spec.algorithm)
        mac.init(SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), spec.algorithm))
        val digest = mac.doFinal(payload.toByteArray(StandardCharsets.UTF_8))
        return when (spec.encoding) {
            SignatureEncoding.HEX_LOWER -> digest.toHexLower()
            SignatureEncoding.BASE64 -> Base64.getEncoder().encodeToString(digest)
        }
    }

    companion object {
        const val DEFAULT_ROTATION_GRACE_MS = 10 * 60_000L
        private val secureRandom = SecureRandom()

        fun sha256Hex(input: String): String =
            sha256Hex(input.toByteArray(StandardCharsets.UTF_8))

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).toHexLower()

        fun randomNonceHex(byteLength: Int = 16): String {
            val bytes = ByteArray(byteLength)
            secureRandom.nextBytes(bytes)
            return bytes.toHexLower()
        }

        fun constantTimeEquals(a: String, b: String): Boolean =
            MessageDigest.isEqual(
                a.toByteArray(StandardCharsets.UTF_8),
                b.toByteArray(StandardCharsets.UTF_8),
            )

        internal fun canonicalizeQuery(rawQuery: String?): String {
            if (rawQuery.isNullOrBlank()) return ""
            return rawQuery.split('&')
                .filter(String::isNotEmpty)
                .map { pair ->
                    val idx = pair.indexOf('=')
                    val rawKey = if (idx >= 0) pair.substring(0, idx) else pair
                    val rawVal = if (idx >= 0) pair.substring(idx + 1) else ""
                    rfc3986Encode(java.net.URLDecoder.decode(rawKey, StandardCharsets.UTF_8)) to
                        rfc3986Encode(java.net.URLDecoder.decode(rawVal, StandardCharsets.UTF_8))
                }
                .sortedWith(compareBy({ it.first }, { it.second }))
                .joinToString("&") { (k, v) -> "$k=$v" }
        }

        internal fun canonicalizeHeaders(headers: Map<String, String>, includeNames: Set<String>): String {
            if (includeNames.isEmpty()) return ""
            val wanted = includeNames.mapTo(HashSet()) { it.trim().lowercase() }
            return headers.entries
                .filter { it.key.trim().lowercase() in wanted }
                .map { it.key.trim().lowercase() to it.value.trim().replace(Regex("\\s+"), " ") }
                .sortedBy { it.first }
                .joinToString("\n") { (k, v) -> "$k:$v" }
        }

        private fun rfc3986Encode(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8)
                .replace("+", "%20")
                .replace("*", "%2A")
                .replace("%7E", "~")

        private fun ByteArray.toHexLower(): String {
            val chars = CharArray(size * 2)
            val hex = "0123456789abcdef"
            for (i in indices) {
                val v = this[i].toInt() and 0xFF
                chars[i * 2] = hex[v ushr 4]
                chars[i * 2 + 1] = hex[v and 0x0F]
            }
            return String(chars)
        }
    }
}
