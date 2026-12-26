package com.sanayu.music.cinema

import kotlinx.serialization.Serializable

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
) {
    val source: Source? get() = Source.of(id)
}

/** Everything about one title. More than one [Episode] makes it a series. */
@Serializable
data class TitleDetails(
    val title: Title,
    val description: String = "",
    val creator: String = "",
    val episodes: List<Episode> = emptyList(),
) {
    val isSeries: Boolean get() = episodes.size > 1

    fun after(episode: Episode): Episode? = episodes.getOrNull(episodes.indexOfFirst { it.key == episode.key }.takeIf { it >= 0 }?.plus(1) ?: -1)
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
) {
    val quality: Quality get() = Quality.of(height, bitrate)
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
