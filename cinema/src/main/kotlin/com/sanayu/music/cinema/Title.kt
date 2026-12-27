package com.sanayu.music.cinema

import kotlinx.serialization.Serializable

/** Kind of media represented by a [Title]. */
@Serializable
enum class MediaKind {
    MOVIE,
    SERIES,
    SHORT,
    TRAILER,
    UNKNOWN,
}

/** Container or streaming protocol of a [VideoFile]. */
@Serializable
enum class MediaStreamType(val mimeType: String?) {
    HLS("application/x-mpegURL"),
    DASH("application/dash+xml"),
    MP4("video/mp4"),
    WEBM("video/webm"),
    MKV("video/x-matroska"),
    UNKNOWN(null);

    companion object {
        fun from(url: String, mimeType: String? = null): MediaStreamType {
            val normalizedMime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            when {
                normalizedMime == "application/x-mpegurl" || normalizedMime == "application/vnd.apple.mpegurl" -> return HLS
                normalizedMime == "application/dash+xml" -> return DASH
                normalizedMime == "video/mp4" || normalizedMime == "video/m4v" -> return MP4
                normalizedMime == "video/webm" -> return WEBM
                normalizedMime == "video/x-matroska" -> return MKV
            }
            val path = url.substringBefore('?').substringBefore('#').lowercase()
            return when {
                path.endsWith(".m3u8") -> HLS
                path.endsWith(".mpd") -> DASH
                path.endsWith(".mp4") || path.endsWith(".m4v") -> MP4
                path.endsWith(".webm") -> WEBM
                path.endsWith(".mkv") -> MKV
                else -> UNKNOWN
            }
        }
    }
}

/** A film or a series as a list shows it. */
@Serializable
data class Title(
    val id: String,
    val name: String,
    val year: Int? = null,
    val licence: String = "",
    val subjects: List<String> = emptyList(),
    val poster: String = "$ArchiveHost/services/img/$id",
    /** Where it came from, and where its licence is stated. */
    val page: String = "$ArchiveHost/details/$id",
    /** Who shows it. */
    val by: String = "",
    val backdrop: String? = null,
    val rating: Double? = null,
    val mediaKind: MediaKind = MediaKind.UNKNOWN,
    /** Its owner shows it, but doesn't let this one be kept. */
    val locked: Boolean = false,
) {
    val source: Source? get() = Source.of(id)

    /** It may be kept on the phone. */
    val keeps: Boolean get() = source?.keeps == true && !locked
}

/** Everything about one title. More than one [Episode] makes it a series. */
@Serializable
data class TitleDetails(
    val title: Title,
    val description: String = "",
    val creator: String = "",
    val episodes: List<Episode> = emptyList(),
) {
    val isSeries: Boolean get() = episodes.size > 1 || title.mediaKind == MediaKind.SERIES

    /**
     * With the episodes that [before] knew and this doesn't. A feed on YouTube names only its newest fifteen, and
     * whoever is in the middle of an older one still wants to go on with that one, not with another.
     */
    fun with(before: TitleDetails?): TitleDetails {
        if (before == null || before.title.id != title.id || title.source != Source.YouTubeSeries) return this
        val here = episodes.mapTo(HashSet()) { it.key }
        val gone = before.episodes.filter { it.key !in here }
        if (gone.isEmpty()) return this
        val all = episodes + gone
        return copy(episodes = if (all.all { it.number != null }) all.sortedWith(compareBy({ it.season ?: 0 }, { it.number })) else all)
    }

    fun seasons(): List<Int> = episodes.mapNotNull { it.season }.distinct().sorted()

    fun after(episode: Episode): Episode? =
        episodes.getOrNull(episodes.indexOfFirst { it.key == episode.key }.takeIf { it >= 0 }?.plus(1) ?: -1)

    fun previous(episode: Episode): Episode? =
        episodes.getOrNull(episodes.indexOfFirst { it.key == episode.key }.takeIf { it > 0 }?.minus(1) ?: -1)
}

/** One thing to watch, in every size it comes in, the best first. */
@Serializable
data class Episode(
    /** Names it within its title; the same on every phone. */
    val key: String,
    val name: String,
    val season: Int? = null,
    val number: Int? = null,
    val durationMs: Long = 0,
    val files: List<VideoFile> = emptyList(),
    val subtitles: List<Subtitle> = emptyList(),
    val description: String = "",
    val thumbnail: String? = null,
    val seriesId: String? = null,
)

@Serializable
data class VideoFile(
    val name: String,
    val url: String,
    val bytes: Long = 0,
    val height: Int = 0,
    val md5: String? = null,
    /** Bits a second, from its size and length; 0 when either is unknown. */
    val bitrate: Long = 0,
    val mimeType: String? = null,
    val mediaType: MediaStreamType = MediaStreamType.UNKNOWN,
    val expectedMediaId: String? = null,
    val expectedEpisodeKey: String? = null,
    val expiresAtEpochMs: Long? = null,
    /** Transient playback headers (e.g. session cookie from an authorized backend); never persisted. */
    val requestHeaders: Map<String, String> = emptyMap(),
) {
    val quality: Quality get() = Quality.of(height, bitrate)

    fun resolvedStreamType(): MediaStreamType =
        if (mediaType != MediaStreamType.UNKNOWN) mediaType else MediaStreamType.from(url, mimeType)

    fun resolvedMimeType(): String? =
        mimeType?.takeIf(String::isNotBlank) ?: resolvedStreamType().mimeType
}

@Serializable
data class Subtitle(val url: String, val label: String, val language: String? = null, val mime: String)

enum class Quality(val label: String, val height: Int) {
    Low("240p", 240), Small("360p", 360), Standard("480p", 480), High("720p", 720), Full("1080p", 1080);

    companion object {
        fun of(height: Int, bitrate: Long = 0): Quality = when {
            height >= 1000 -> Full
            height >= 680 -> High
            height >= 440 -> Standard
            height >= 320 -> Small
            height > 0 -> Low
            bitrate >= 4_500_000 -> Full
            bitrate >= 2_200_000 -> High
            bitrate >= 900_000 || bitrate == 0L -> Standard
            else -> Small
        }
    }
}

/**
 * The file to play: the best one that is no bigger than [wanted] and arrives faster than it plays at
 * [downKbps]. With nothing small enough, the smallest there is.
 */
fun Episode.pick(wanted: Quality? = null, downKbps: Int = 0): VideoFile? {
    if (files.isEmpty()) return null
    val small = files.filter { wanted == null || it.quality <= wanted }.ifEmpty { listOf(files.minBy { it.quality }) }
    // A third is kept back: a connection rarely gives all it promises.
    val fits = small.filter { downKbps <= 0 || it.bitrate == 0L || it.bitrate * 3 / 2 <= downKbps * 1000L }
    return fits.maxWithOrNull(compareBy({ it.quality }, { -it.bytes })) ?: small.minBy { if (it.bitrate > 0) it.bitrate else it.bytes }
}
