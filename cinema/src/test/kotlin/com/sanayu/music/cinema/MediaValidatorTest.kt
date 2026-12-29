package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaValidatorTest {
    private val validator = MediaValidator(
        ValidationPolicy(
            absoluteToleranceMs = 15_000L,
            relativeTolerance = 0.08,
            nowEpochMs = { 1_700_000_000_000L },
        ),
    )

    @Test
    fun `validates mp4, hls, and dash media candidates`() {
        val mp4 = MediaCandidate("https://macdn.aoneroom.com/v/movie.mp4", "m1", "e1", expectedDurationMs = 5_400_000L, actualDurationMs = 5_410_000L)
        val hls = MediaCandidate("https://pacdn.aoneroom.com/v/master.m3u8", "m2", "e1", mimeType = "application/x-mpegURL")
        val dash = MediaCandidate("https://pbcdn.aoneroom.com/v/manifest.mpd", "m3", "e1", mimeType = "application/dash+xml")

        assertEquals(ValidationStatus.VALID, validator.validatePrePlayback(mp4).status)
        // Nothing against them, but nothing that proves them either.
        assertEquals(ValidationStatus.UNKNOWN, validator.validatePrePlayback(hls).status)
        assertEquals(ValidationStatus.UNKNOWN, validator.validatePrePlayback(dash).status)
        assertEquals(ValidationStatus.UNKNOWN, validator.validatePlaybackTimeline(hls, actualDurationMs = 21_000L).status)
    }

    @Test
    fun `an untrusted catalogue length never costs a film, a trusted one does`() {
        // The Archive's "The Pied Piper of Hamelin": listed with its short copy's 23 minutes, 87 minutes long.
        val listed = MediaCandidate("https://archive.org/download/x/pied.mp4", "x", "pied", expectedDurationMs = 1_392_350L, expectedDurationTrusted = false)
        assertEquals(ValidationStatus.UNKNOWN, validator.validatePlaybackTimeline(listed, actualDurationMs = 5_220_290L).status)
        assertEquals(ValidationStatus.VALID, validator.validatePlaybackTimeline(listed, actualDurationMs = 1_392_000L).status)
        assertEquals(ValidationStatus.DURATION_MISMATCH, validator.validatePlaybackTimeline(listed.copy(expectedDurationTrusted = true), actualDurationMs = 5_220_290L).status)
        assertFalse(MediaValidator.trustsDurationOf(Source.Archive))
        assertTrue(MediaValidator.trustsDurationOf(Source.MovieBox))
    }

    @Test
    fun `placeholders are told from films, episodes and shorts`() {
        fun check(expectedMs: Long, actualMs: Long, kind: MediaKind = MediaKind.UNKNOWN) =
            validator.validatePlaybackTimeline(MediaCandidate("https://macdn.aoneroom.com/v/a.mp4", "m", "e", expectedDurationMs = expectedMs, mediaKind = kind), actualMs).status
        assertEquals(ValidationStatus.DURATION_MISMATCH, check(7_200_000, 21_000))
        assertEquals(ValidationStatus.DURATION_MISMATCH, check(7_200_000, 120_000))
        assertEquals(ValidationStatus.DURATION_MISMATCH, check(1_320_000, 120_000))
        // The fixed allowance alone would let these pass.
        assertEquals(ValidationStatus.DURATION_MISMATCH, check(35_000, 21_000, MediaKind.TRAILER))
        assertEquals(ValidationStatus.DURATION_MISMATCH, check(18_000, 4_000, MediaKind.TRAILER))
        assertEquals(ValidationStatus.VALID, check(120_000, 118_000, MediaKind.SHORT))
        assertEquals(ValidationStatus.VALID, check(240_000, 239_000))
        assertEquals(ValidationStatus.UNKNOWN, check(7_200_000, 0))
    }

    @Test
    fun `each source has its own rules, and none lets through what the player can't open`() {
        fun status(source: Source?, url: String) = MediaValidator.forSource(source).validatePrePlayback(MediaCandidate(url, "m", "e")).status
        assertEquals(ValidationStatus.UNKNOWN, status(Source.Archive, "https://archive.org/download/x/a%20b.mp4"))
        assertEquals(ValidationStatus.INVALID_MEDIA, status(Source.MovieBox, "https://archive.org/download/x/a.mp4"))
        assertEquals(ValidationStatus.UNKNOWN, status(Source.MovieBox, "https://macdn.aoneroom.com/a.mp4"))
        assertEquals(ValidationStatus.UNKNOWN, status(Source.MovieBox, "https://macdn.aoneroom.com/a.m3u8"))
        assertEquals(ValidationStatus.INVALID_MEDIA, status(Source.MovieBox, "https://macdn.aoneroom.com/a.mpd"))
        assertEquals(ValidationStatus.INVALID_MEDIA, status(Source.MovieBox, "https://api.aoneroom.com/a.mp4"))
        assertEquals(ValidationStatus.INVALID_MEDIA, status(Source.Archive, "http://archive.org/a.mp4"))
    }

    @Test
    fun `rejects html json responses, expired urls, network errors, http failures, and bad hosts`() {
        val html = MediaCandidate("https://macdn.aoneroom.com/v/movie.mp4", "m1", "e1", contentTypeHeader = "text/html; charset=utf-8")
        assertEquals(ValidationStatus.INVALID_MEDIA, validator.validatePrePlayback(html).status)

        val json = MediaCandidate("https://macdn.aoneroom.com/v/movie.mp4", "m1", "e1", contentTypeHeader = "application/json")
        assertEquals(ValidationStatus.INVALID_MEDIA, validator.validatePrePlayback(json).status)

        val expired = MediaCandidate("https://macdn.aoneroom.com/v/movie.mp4", "m1", "e1", expiresAtEpochMs = 1_699_999_999_000L)
        assertEquals(ValidationStatus.INVALID_MEDIA, validator.validatePrePlayback(expired).status)

        val networkFail = MediaCandidate("https://macdn.aoneroom.com/v/movie.mp4", "m1", "e1", networkFailure = true)
        assertEquals(ValidationStatus.INVALID_MEDIA, validator.validatePrePlayback(networkFail).status)

        val forbidden = MediaCandidate("https://macdn.aoneroom.com/v/movie.mp4", "m1", "e1", httpStatus = 403)
        assertEquals(ValidationStatus.INVALID_MEDIA, validator.validatePrePlayback(forbidden).status)

        val mbValidator = MovieBoxResourceValidator(nowEpochMs = { 1_700_000_000_000L })
        val wrongHost = MediaCandidate("https://untrusted.example.com/movie.mp4", "m1", "e1")
        assertEquals(ValidationStatus.INVALID_MEDIA, mbValidator.validate(wrongHost).status)
    }

    @Test
    fun `detects duration mismatches and wrong media or episode identity`() {
        val candidate = MediaCandidate("https://macdn.aoneroom.com/v/ep1.mp4", "series-1", "s1e1", expectedDurationMs = 2_400_000L)

        val placeholder = validator.validatePlaybackTimeline(candidate, actualDurationMs = 12_000L)
        assertEquals(ValidationStatus.DURATION_MISMATCH, placeholder.status)

        val wrongLength = validator.validatePlaybackTimeline(candidate, actualDurationMs = 1_800_000L)
        assertEquals(ValidationStatus.DURATION_MISMATCH, wrongLength.status)

        val withinRelative = validator.validatePlaybackTimeline(candidate, actualDurationMs = 2_300_000L)
        assertEquals(ValidationStatus.VALID, withinRelative.status)

        val wrongMedia = validator.validatePlaybackTimeline(candidate, actualDurationMs = 2_400_000L, actualMediaId = "series-2")
        assertEquals(ValidationStatus.WRONG_CONTENT, wrongMedia.status)

        val wrongEpisode = validator.validatePlaybackTimeline(candidate, actualDurationMs = 2_400_000L, actualEpisodeKey = "s1e2")
        assertEquals(ValidationStatus.WRONG_CONTENT, wrongEpisode.status)
    }

    @Test
    fun `does not blindly reject legitimate short films or trailers and returns unknown when duration missing`() {
        val trailer = MediaCandidate(
            url = "https://macdn.aoneroom.com/v/trailer.mp4",
            mediaId = "m1",
            episodeKey = "trailer",
            expectedDurationMs = 18_000L,
            mediaKind = MediaKind.TRAILER,
        )
        assertEquals(ValidationStatus.VALID, validator.validatePlaybackTimeline(trailer, actualDurationMs = 18_500L).status)

        val unknownDuration = MediaCandidate(
            url = "https://macdn.aoneroom.com/v/movie.mp4",
            mediaId = "m2",
            episodeKey = "main",
            expectedDurationMs = 5_400_000L,
        )
        assertEquals(ValidationStatus.UNKNOWN, validator.validatePrePlayback(unknownDuration).status)
        assertEquals(ValidationStatus.UNKNOWN, validator.validatePlaybackTimeline(unknownDuration, actualDurationMs = 0L).status)
    }

    @Test
    fun `validates multiple candidates independently without falling back to invalid ones`() {
        val bad1 = MediaCandidate("https://macdn.aoneroom.com/v/bad.mp4", "m1", "e1", contentTypeHeader = "text/html")
        val bad2 = MediaCandidate("https://macdn.aoneroom.com/v/wrong.mp4", "m1", "e1", expectedDurationMs = 3_600_000L, actualDurationMs = 5_000L)
        val good = MediaCandidate("https://macdn.aoneroom.com/v/ok.mp4", "m1", "e1", expectedDurationMs = 3_600_000L, actualDurationMs = 3_590_000L)

        val selection = validator.selectValidCandidate(listOf(bad1, bad2, good))
        assertTrue(selection.hasValidCandidate)
        assertEquals(good.url, selection.selected?.candidate?.url)
        assertEquals(2, selection.rejected.size)

        val noneValid = validator.selectValidCandidate(listOf(bad1, bad2))
        assertFalse(noneValid.hasValidCandidate)
        assertNull(noneValid.selected)
        assertEquals(2, noneValid.rejected.size)
    }
}
