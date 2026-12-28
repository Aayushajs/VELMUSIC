package com.sanayu.music.cinema

import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object OneRoomAuth {

    const val PACKAGE_NAME = "com.community.oneroom"
    const val VERSION_NAME = "4.0.03.0930.03"
    const val VERSION_CODE = 40300930
    const val CLIENT_INFO_VERSION_CODE = 50020132
    const val CERT_SHA256 = "03d4b741632d136bc23e2de4c6adcdb7712f1980b619c183221801730bbd0410"
    const val BUILD_TAG_SALT = "oneroom"
    const val SIGNATURE_BODY_MAX_BYTES = 102_400

    /** The provider's fixed application id sent as the `appid` request header. */
    const val APP_ID = "4U01pxRu278GqCZKY9"

    const val DEFAULT_GUEST_TOKEN =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9" +
            ".eyJ1aWQiOjcwNjU5NDg0MTAyMTM4MTYyMzIsInV0cCI6MSwiZXhwIjoxNzkxNzMyMjMzLCJpYXQiOjE3ODM5NTU5MzN9" +
            ".7iyEzTj4vWAbOF0oXwNnZ0p3Nc1QaO6K9eMiGFyVfGs"
    const val DEFAULT_GUEST_USER_ID = "7065948410213816232"
    private const val DEFAULT_GUEST_EXP_S = 1_791_732_233L

    fun bootstrapGuestSession(nowEpochMs: Long = System.currentTimeMillis()): GuestSession =
        GuestSession(
            token = DEFAULT_GUEST_TOKEN,
            userId = DEFAULT_GUEST_USER_ID,
            issuedAtEpochMs = nowEpochMs,
            expiresAtEpochMs = DEFAULT_GUEST_EXP_S * 1_000L,
        )

    /**
     * x-tr-signature header: "{timestampMs}|2|{HMAC-MD5-Base64}".
     * Canonical (newline-joined, values only — no header-name prefixes):
     *   METHOD\n"application/json"\n"application/json;charset=UTF-8"\nContentLength\ntimestampMs\nMD5(body)\npath?sorted_query
     * Secret is base64-decoded before use as the HMAC-MD5 key.
     */
    fun generateTrSignature(
        method: String,
        url: String,
        bodyData: String = "",
        secret: String,
        timestamp: Long = System.currentTimeMillis(),
    ): String {
        val ts = if (timestamp > 9_999_999_999L) timestamp else timestamp * 1_000L // ensure ms
        val canonical = buildCanonical(method, url, bodyData, ts)
        val keyBytes = runCatching { Base64.getDecoder().decode(secret) }
            .getOrDefault(secret.toByteArray(StandardCharsets.UTF_8))
        return "$ts|2|${hmacMd5Base64(canonical, keyBytes)}"
    }

    /** The newline-joined canonical string that [generateTrSignature] signs (exposed for diagnostics). */
    fun buildCanonical(method: String, url: String, bodyData: String, timestampMs: Long): String {
        val ts = if (timestampMs > 9_999_999_999L) timestampMs else timestampMs * 1_000L
        val bodyBytes = bodyData.toByteArray(StandardCharsets.UTF_8)
        val truncated = if (bodyBytes.size > SIGNATURE_BODY_MAX_BYTES) bodyBytes.copyOf(SIGNATURE_BODY_MAX_BYTES) else bodyBytes
        val contentLength = if (bodyBytes.isNotEmpty()) bodyBytes.size.toString() else ""
        val bodyMd5 = if (bodyBytes.isNotEmpty()) md5HexBytes(truncated) else ""
        return listOf(
            method.uppercase(),
            "application/json",
            "application/json;charset=UTF-8",
            contentLength,
            ts.toString(),
            bodyMd5,
            extractPathWithSortedQuery(url),
        ).joinToString("\n")
    }

    /** Appends `host=<netloc>` to the URL's query (if not already present); signed and sent on every request. */
    fun withHostParam(url: String): String = runCatching {
        val uri = URI(url)
        val netloc = uri.authority ?: return url
        val query = uri.rawQuery
        if (query != null && query.split('&').any { it == "host=$netloc" || it.startsWith("host=") }) return url
        val sep = if (query.isNullOrEmpty()) "?" else "&"
        "$url$sep" + "host=$netloc"
    }.getOrDefault(url)

    /**
     * X-Client-Build header: "{stamp}.{md5}".
     * stamp = seconds + 3-digit-ms + "000" + random(0..999)
     * md5 = MD5(CERT_SHA256 + "oneroom" + stamp)
     */
    fun generateXClientBuild(timestamp: Long = System.currentTimeMillis()): String {
        val seconds = timestamp / 1_000L
        val ms = timestamp % 1_000L
        val rand = (0..999).random()
        val stamp = "$seconds${ms.toString().padStart(3, '0')}000$rand"
        val hash = md5Hex(CERT_SHA256 + BUILD_TAG_SALT + stamp)
        return "$stamp.$hash"
    }

    /** X-Client-Token header: "{timestampMs},{md5(reversed_timestamp_string)}". */
    fun generateClientToken(timestampMs: Long = System.currentTimeMillis()): String {
        val ts = timestampMs.toString()
        return "$ts,${md5Hex(ts.reversed())}"
    }

    /** X-Client-Info header value: compact JSON with app + device metadata. */
    fun clientInfoJson(deviceId: String = "0".repeat(32)): String =
        """{"package_name":"$PACKAGE_NAME","version_name":"$VERSION_NAME","version_code":$CLIENT_INFO_VERSION_CODE,"os":"android","install_ch":"ps","install_store":"ps","system_language":"en","region":"US","sp_code":"40401","X-Play-Mode":"2","device_id":"${deviceId.replace("-", "").take(32)}"}"""

    /** X-Gslb-Sign header: HMAC-SHA256-hex of "{packageName}\n{sha256(deviceId)}". */
    fun generateGslbSign(packageName: String, deviceId: String, secret: String): String =
        hmacSha256Hex("$packageName\n${sha256Hex(deviceId)}", secret)

    /** POST body for the GSLB domain-discovery endpoint. */
    fun gslbPayload(deviceId: String, domains: List<String>): Map<String, Any> = mapOf(
        "appId" to PACKAGE_NAME,
        "key" to sha256Hex(deviceId),
        "oldKey" to "",
        "domains" to domains,
        "mcc" to "404",
        "locale" to "IN",
        "language" to "en",
        "model" to "SM-S918B",
    )

    fun md5Hex(input: String): String = md5HexBytes(input.toByteArray(StandardCharsets.UTF_8))

    fun md5HexBytes(input: ByteArray): String =
        MessageDigest.getInstance("MD5")
            .digest(input)
            .joinToString("") { "%02x".format(it) }

    fun sha256Hex(input: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun hmacMd5Base64(message: String, keyBytes: ByteArray): String {
        val mac = Mac.getInstance("HmacMD5")
        mac.init(SecretKeySpec(keyBytes, "HmacMD5"))
        return Base64.getEncoder().encodeToString(mac.doFinal(message.toByteArray(StandardCharsets.UTF_8)))
    }

    fun hmacSha256Base64(message: String, key: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        return Base64.getEncoder().encodeToString(mac.doFinal(message.toByteArray(StandardCharsets.UTF_8)))
    }

    fun hmacSha256Hex(message: String, key: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(message.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun extractPathWithSortedQuery(url: String): String = runCatching {
        val uri = URI(url)
        val path = uri.rawPath.ifEmpty { "/" }
        val query = uri.rawQuery
        if (query.isNullOrEmpty()) path
        else "$path?${query.split('&').sorted().joinToString("&")}"
    }.getOrDefault(url)
}
