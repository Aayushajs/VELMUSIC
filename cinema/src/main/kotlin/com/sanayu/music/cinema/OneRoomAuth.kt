package com.sanayu.music.cinema

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object OneRoomAuth {

    const val PACKAGE_NAME = "com.community.oneroom"
    const val VERSION_NAME = "4.0.03.0930.03"
    const val VERSION_CODE = 40300930
    const val CERT_SHA256 = "03d4b741632d136bc23e2de4c6adcdb7712f1980b619c183221801730bbd0410"
    const val BUILD_TAG_SALT = "oneroom"
    const val SIGNATURE_BODY_MAX_BYTES = 102_400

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

    /** Tr-Signature header: "{epochSec}|2|{HMAC-SHA256-Base64}". */
    fun generateTrSignature(
        method: String,
        url: String,
        bodyData: String = "",
        secret: String,
        timestamp: Long = System.currentTimeMillis() / 1_000L,
    ): String {
        val body = if (bodyData.length > SIGNATURE_BODY_MAX_BYTES)
            bodyData.substring(0, SIGNATURE_BODY_MAX_BYTES) else bodyData
        val canonical = "${method.uppercase()}\n$url\n${sha256Hex(body)}\n$timestamp"
        return "$timestamp|2|${hmacSha256Base64(canonical, secret)}"
    }

    /** X-Client-Build header: "{hex8_epochSec}.{sha256_tag[:16]}". */
    fun generateXClientBuild(timestamp: Long = System.currentTimeMillis() / 1_000L): String {
        val stamp = "%08x".format(timestamp)
        val tagHash = sha256Hex("$BUILD_TAG_SALT$timestamp").take(16)
        return "$stamp.$tagHash"
    }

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

    fun sha256Hex(input: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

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
}
