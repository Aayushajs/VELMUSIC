package com.sanayu.music.cinema

import kotlin.math.abs

/** Explicit validation verdict for a candidate media resource. */
enum class ValidationStatus {
    VALID,
    INVALID_MEDIA,
    DURATION_MISMATCH,
    WRONG_CONTENT,
    UNKNOWN,
}

/** Configurable tolerances and policy for [MediaValidator]. */
data class ValidationPolicy(
    /** Allowed absolute deviation between expected and actual duration (ms). */
    val absoluteToleranceMs: Long = 15_000L,
    /** Allowed relative deviation (e.g. 0.08 = 8%) between expected and actual duration. */
    val relativeTolerance: Double = 0.08,
    /** Threshold below which full-length content is flagged unless short/trailer/preview. */
    val minFullLengthDurationMs: Long = 30_000L,
    /** When true, legitimate short films, trailers and previews are not rejected by minimum duration. */
    val allowShortContent: Boolean = true,
    /** Allowed stream types for playback. */
    val allowedStreamTypes: Set<MediaStreamType> = setOf(
        MediaStreamType.HLS,
        MediaStreamType.DASH,
        MediaStreamType.MP4,
        MediaStreamType.WEBM,
        MediaStreamType.MKV,
    ),
    /** When non-null, URLs must belong to one of these hosts (case-insensitive). */
    val allowedHosts: Set<String>? = null,
    /** Reject plain HTTP URLs when true. */
    val requireHttps: Boolean = true,
    /** Clock supplier for expiry checks. */
    val nowEpochMs: () -> Long = System::currentTimeMillis,
)

/** Describes one candidate media resource together with optional probe/timeline observations. */
data class MediaCandidate(
    val url: String,
    val mediaId: String,
    val episodeKey: String,
    val mimeType: String? = null,
    val streamType: MediaStreamType = MediaStreamType.UNKNOWN,
    val expectedDurationMs: Long = 0L,
    /** False when [expectedDurationMs] is only what an uploader's page says, which is often another copy's length. */
    val expectedDurationTrusted: Boolean = true,
    val mediaKind: MediaKind = MediaKind.UNKNOWN,
    val contentTypeHeader: String? = null,
    val actualDurationMs: Long = 0L,
    val actualMediaId: String? = null,
    val actualEpisodeKey: String? = null,
    val expiresAtEpochMs: Long? = null,
    val httpStatus: Int? = null,
    val networkFailure: Boolean = false,
) {
    fun resolvedStreamType(): MediaStreamType =
        if (streamType != MediaStreamType.UNKNOWN) streamType else MediaStreamType.from(url, mimeType ?: contentTypeHeader)
}

/** Result of validating one [MediaCandidate]. */
data class ValidationResult(
    val status: ValidationStatus,
    val candidate: MediaCandidate,
    val reason: String,
    val durationDeltaMs: Long? = null,
    val relativeDelta: Double? = null,
) {
    val isPlayable: Boolean get() = status == ValidationStatus.VALID
    val isRejected: Boolean get() = status == ValidationStatus.INVALID_MEDIA ||
        status == ValidationStatus.DURATION_MISMATCH ||
        status == ValidationStatus.WRONG_CONTENT
}

/** Result of independently validating multiple authorized candidates. */
data class CandidateSelection(
    /** First candidate validated as [ValidationStatus.VALID], or null if none passed. */
    val selected: ValidationResult?,
    /** Candidates whose validation was [ValidationStatus.UNKNOWN] (awaiting Media3 timeline confirmation). */
    val pendingTimelineVerification: List<ValidationResult>,
    /** Rejected candidates and their exact failure reasons. */
    val rejected: List<ValidationResult>,
) {
    val hasValidCandidate: Boolean get() = selected != null
    val allResults: List<ValidationResult> get() = listOfNotNull(selected) + pendingTimelineVerification + rejected
}

/**
 * Reusable media resource validator shared across all Cinema providers and the Media3 player.
 *
 * Guarantees:
 * - Never trusts a URL merely because an API returned it.
 * - Rejects HTML/JSON/text error responses, expired URLs, unsupported formats, wrong media/episode
 *   identities, and duration mismatches outside configurable absolute/relative tolerances.
 * - Does not blindly reject legitimate short films, trailers, or previews.
 * - Evaluates every candidate independently; invalid candidates never become unverified fallbacks.
 */
class MediaValidator(val policy: ValidationPolicy = ValidationPolicy()) {
    /**
     * Validates static metadata and optional HTTP probe information before passing a candidate to Media3.
     */
    fun validatePrePlayback(candidate: MediaCandidate): ValidationResult {
        if (candidate.networkFailure) {
            return ValidationResult(ValidationStatus.INVALID_MEDIA, candidate, "Network failure while probing media resource")
        }
        val status = candidate.httpStatus
        if (status != null && status !in 200..299) {
            return ValidationResult(ValidationStatus.INVALID_MEDIA, candidate, "HTTP $status returned for media resource")
        }
        if (candidate.url.isBlank()) {
            return ValidationResult(ValidationStatus.INVALID_MEDIA, candidate, "Media URL is empty")
        }
        val isLocal = candidate.url.startsWith("file://", ignoreCase = true) ||
            candidate.url.startsWith("content://", ignoreCase = true)
        if (!isLocal && policy.requireHttps && !MediaServiceRegistry.isHttpsUrl(candidate.url)) {
            return ValidationResult(ValidationStatus.INVALID_MEDIA, candidate, "Media URL must use HTTPS")
        }
        if (!isLocal && policy.allowedHosts != null) {
            val host = MediaServiceRegistry.extractHost(candidate.url)
            if (host == null || policy.allowedHosts.none { it.equals(host, ignoreCase = true) }) {
                return ValidationResult(ValidationStatus.INVALID_MEDIA, candidate, "Media host '${host.orEmpty()}' is not in the allowed CDN list")
            }
        }
        val expiresAt = candidate.expiresAtEpochMs
        if (expiresAt != null && expiresAt <= policy.nowEpochMs()) {
            return ValidationResult(ValidationStatus.INVALID_MEDIA, candidate, "Media URL has expired")
        }
        // Reject non-media responses masquerading behind HTTP 200.
        candidate.contentTypeHeader?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { contentType ->
            if (isRejectedContentType(contentType)) {
                return ValidationResult(ValidationStatus.INVALID_MEDIA, candidate, "Unsupported content type '$contentType'")
            }
        }
        val streamType = candidate.resolvedStreamType()
        if (streamType == MediaStreamType.UNKNOWN) {
            val hasMediaHeader = candidate.contentTypeHeader?.let(::isAcceptedContentType) == true ||
                candidate.mimeType?.let(::isAcceptedContentType) == true
            if (!isLocal && !hasMediaHeader) {
                return ValidationResult(ValidationStatus.INVALID_MEDIA, candidate, "Unsupported or unrecognized media format")
            }
        } else if (streamType !in policy.allowedStreamTypes) {
            return ValidationResult(ValidationStatus.INVALID_MEDIA, candidate, "Stream type $streamType is not allowed")
        }
        identityMismatch(candidate)?.let { return it }
        // If actual duration is already known (e.g. from probe), verify it now.
        if (candidate.actualDurationMs > 0L) {
            return validatePlaybackTimeline(
                candidate = candidate,
                actualDurationMs = candidate.actualDurationMs,
                actualMediaId = candidate.actualMediaId,
                actualEpisodeKey = candidate.actualEpisodeKey,
            )
        }
        return if (candidate.expectedDurationMs > 0L) {
            ValidationResult(ValidationStatus.UNKNOWN, candidate, "Awaiting Media3 timeline duration verification")
        } else {
            ValidationResult(ValidationStatus.UNKNOWN, candidate, "Pre-playback metadata acceptable; no expected duration to compare")
        }
    }

    /**
     * Validates a candidate against actual Media3 timeline information (`STATE_READY`).
     */
    fun validatePlaybackTimeline(
        candidate: MediaCandidate,
        actualDurationMs: Long,
        actualMediaId: String? = candidate.actualMediaId,
        actualEpisodeKey: String? = candidate.actualEpisodeKey,
    ): ValidationResult {
        identityMismatch(candidate.copy(actualMediaId = actualMediaId, actualEpisodeKey = actualEpisodeKey))?.let { return it }

        if (actualDurationMs <= 0L) {
            return ValidationResult(ValidationStatus.UNKNOWN, candidate.copy(actualDurationMs = actualDurationMs), "Actual duration unavailable from Media3 timeline")
        }
        val delta = abs(actualDurationMs - candidate.expectedDurationMs)
        if (candidate.expectedDurationMs > 0L && !candidate.expectedDurationTrusted && !withinTolerance(delta, candidate.expectedDurationMs)) {
            return ValidationResult(
                status = ValidationStatus.UNKNOWN,
                candidate = candidate.copy(actualDurationMs = actualDurationMs),
                reason = "Differs from an untrusted catalogue duration: listed ${candidate.expectedDurationMs}ms, actual ${actualDurationMs}ms",
                durationDeltaMs = delta,
                relativeDelta = delta.toDouble() / candidate.expectedDurationMs,
            )
        }
        val isShortKind = candidate.mediaKind == MediaKind.SHORT || candidate.mediaKind == MediaKind.TRAILER
        if (candidate.expectedDurationMs <= 0L) {
            if (!policy.allowShortContent && !isShortKind && actualDurationMs < policy.minFullLengthDurationMs) {
                return ValidationResult(
                    status = ValidationStatus.DURATION_MISMATCH,
                    candidate = candidate.copy(actualDurationMs = actualDurationMs),
                    reason = "Actual duration ${actualDurationMs}ms is shorter than minimum ${policy.minFullLengthDurationMs}ms",
                )
            }
            return ValidationResult(
                status = ValidationStatus.UNKNOWN,
                candidate = candidate.copy(actualDurationMs = actualDurationMs),
                reason = "Media3 timeline duration present (${actualDurationMs}ms); no expected duration to compare",
            )
        }

        // Guard against placeholder clips when full-length content is expected (never reject shorts/trailers).
        val expectedIsFullLength = candidate.expectedDurationMs >= policy.minFullLengthDurationMs * 4
        if (expectedIsFullLength && !isShortKind && actualDurationMs < policy.minFullLengthDurationMs) {
            return ValidationResult(
                status = ValidationStatus.DURATION_MISMATCH,
                candidate = candidate.copy(actualDurationMs = actualDurationMs),
                reason = "Placeholder or truncated media: expected ${candidate.expectedDurationMs}ms, got ${actualDurationMs}ms",
                durationDeltaMs = delta,
                relativeDelta = delta.toDouble() / candidate.expectedDurationMs.toDouble(),
            )
        }

        val relative = delta.toDouble() / candidate.expectedDurationMs.toDouble()
        return if (withinTolerance(delta, candidate.expectedDurationMs)) {
            ValidationResult(
                status = ValidationStatus.VALID,
                candidate = candidate.copy(actualDurationMs = actualDurationMs),
                reason = "Duration matched within tolerance (delta=${delta}ms, rel=${"%.3f".format(relative)})",
                durationDeltaMs = delta,
                relativeDelta = relative,
            )
        } else {
            ValidationResult(
                status = ValidationStatus.DURATION_MISMATCH,
                candidate = candidate.copy(actualDurationMs = actualDurationMs),
                reason = "Duration mismatch: expected ${candidate.expectedDurationMs}ms, actual ${actualDurationMs}ms (delta=${delta}ms, rel=${"%.3f".format(relative)})",
                durationDeltaMs = delta,
                relativeDelta = relative,
            )
        }
    }

    /** For something short the fixed allowance shrinks with it: fifteen seconds are nothing in a film but half of a clip. */
    private fun withinTolerance(deltaMs: Long, expectedMs: Long): Boolean =
        deltaMs <= minOf(policy.absoluteToleranceMs, expectedMs / 4) || deltaMs.toDouble() / expectedMs <= policy.relativeTolerance

    /**
     * Validates each candidate independently and never promotes a rejected candidate as a fallback.
     */
    fun selectValidCandidate(candidates: List<MediaCandidate>): CandidateSelection {
        var selected: ValidationResult? = null
        val pending = mutableListOf<ValidationResult>()
        val rejected = mutableListOf<ValidationResult>()
        for (candidate in candidates) {
            val result = validatePrePlayback(candidate)
            when (result.status) {
                ValidationStatus.VALID -> if (selected == null) selected = result
                ValidationStatus.UNKNOWN -> pending += result
                ValidationStatus.INVALID_MEDIA,
                ValidationStatus.DURATION_MISMATCH,
                ValidationStatus.WRONG_CONTENT -> rejected += result
            }
        }
        return CandidateSelection(selected = selected, pendingTimelineVerification = pending, rejected = rejected)
    }

    private fun identityMismatch(candidate: MediaCandidate): ValidationResult? {
        val actualId = candidate.actualMediaId?.takeIf(String::isNotBlank)
        if (actualId != null && actualId != candidate.mediaId) {
            return ValidationResult(
                status = ValidationStatus.WRONG_CONTENT,
                candidate = candidate,
                reason = "Media identity mismatch: expected '${candidate.mediaId}', got '$actualId'",
            )
        }
        val actualEp = candidate.actualEpisodeKey?.takeIf(String::isNotBlank)
        if (actualEp != null && actualEp != candidate.episodeKey) {
            return ValidationResult(
                status = ValidationStatus.WRONG_CONTENT,
                candidate = candidate,
                reason = "Episode identity mismatch: expected '${candidate.episodeKey}', got '$actualEp'",
            )
        }
        return null
    }

    companion object {
        /** What the app's player is built for. DASH would need media3-exoplayer-dash: without it Media3 throws as soon as it is given one. */
        val PlayableStreams = setOf(MediaStreamType.HLS, MediaStreamType.MP4, MediaStreamType.WEBM, MediaStreamType.MKV)

        /** The rules for files from [source]. MovieBox's may only come from its own media hosts. */
        fun forSource(source: Source?, cdnHosts: Set<String> = MediaServiceRegistry.cdnHosts.map { it.host.lowercase() }.toSet()): MediaValidator =
            MediaValidator(ValidationPolicy(allowedStreamTypes = PlayableStreams, allowedHosts = cdnHosts.takeIf { source == Source.MovieBox }))

        /** Whether [source] gives lengths that a file can be refused for. The Archive's are whatever one of an item's files says. */
        fun trustsDurationOf(source: Source?): Boolean = source == Source.MovieBox

        private val RejectedContentTypes = listOf("text/", "application/json", "application/xml", "image/", "audio/")
        private val AcceptedContentTypes = listOf(
            "video/",
            "application/x-mpegurl",
            "application/vnd.apple.mpegurl",
            "application/dash+xml",
            "application/octet-stream",
        )

        private fun isRejectedContentType(contentType: String): Boolean {
            if (contentType == "application/dash+xml" || contentType == "application/x-mpegurl" || contentType == "application/vnd.apple.mpegurl") {
                return false
            }
            return RejectedContentTypes.any { contentType.startsWith(it) }
        }

        private fun isAcceptedContentType(contentType: String): Boolean {
            val normalized = contentType.substringBefore(';').trim().lowercase()
            return AcceptedContentTypes.any { normalized.startsWith(it) }
        }
    }
}

/**
 * MovieBox-specific validator preset enforcing HTTPS and the configured CDN host allowlist
 * from [MediaServiceRegistry].
 */
class MovieBoxResourceValidator(
    allowedCdnHosts: Set<String> = MediaServiceRegistry.cdnHosts.map { it.host.lowercase() }.toSet(),
    nowEpochMs: () -> Long = System::currentTimeMillis,
) {
    private val validator = MediaValidator(
        ValidationPolicy(
            allowedHosts = allowedCdnHosts,
            requireHttps = true,
            nowEpochMs = nowEpochMs,
        ),
    )

    fun validate(candidate: MediaCandidate): ValidationResult = validator.validatePrePlayback(candidate)
    fun validateTimeline(candidate: MediaCandidate, actualDurationMs: Long): ValidationResult =
        validator.validatePlaybackTimeline(candidate, actualDurationMs)
    fun select(candidates: List<MediaCandidate>): CandidateSelection = validator.selectValidCandidate(candidates)
}
