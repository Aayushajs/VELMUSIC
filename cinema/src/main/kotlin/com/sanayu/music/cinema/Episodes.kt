package com.sanayu.music.cinema

/** One file of an Archive item. [original] is the file this one was made from. */
data class ArchiveFile(
    val name: String,
    val original: String? = null,
    val title: String? = null,
    val bytes: Long = 0,
    val seconds: Double = 0.0,
    val height: Int = 0,
    val md5: String? = null,
)

/** Turns an item's loose files into what there is to watch, in order. */
internal object Episodes {
    /** What the phone's player can open. The Archive's Ogg, MPEG and AVI copies are left out. */
    private val Playable = setOf("mp4", "m4v", "webm", "mkv")
    private val SubtitleTypes = mapOf("srt" to "application/x-subrip", "vtt" to "text/vtt")

    /** Endings the Archive gives the copies it makes. */
    private val CopyEnding = Regex("""(_512kb|[_-](?:stereo|surround)|_edit|_archive|\.ia|_hires|_hq|_lq|[ ._-](?:2160|1080|720|480|360|240)p)$""", RegexOption.IGNORE_CASE)

    /** Trailers, samples and title cards. */
    private const val ShortestSeconds = 60.0

    fun of(id: String, files: List<ArchiveFile>): List<Episode> {
        val videos = files.filter { it.extension in Playable && it.bytes > 0 }
        val lengths = files.filter { it.seconds > 0 }.associate { stem(it) to it.seconds }
        val groups = videos.groupBy(::stem)
        val watchable = groups.filter { (stem, _) -> (lengths[stem] ?: Double.MAX_VALUE) >= ShortestSeconds }.ifEmpty { groups }
        val subtitles = files.filter { it.extension in SubtitleTypes }
        val episodes = watchable.map { (stem, copies) ->
            val seconds = lengths[stem] ?: 0.0
            val place = EpisodeName.of(copies.firstNotNullOfOrNull { it.title?.takeIf(String::isNotBlank) }, stem.substringAfterLast('/'))
            Episode(
                key = stem,
                name = place.name,
                season = place.season,
                number = place.number,
                durationMs = (seconds * 1000).toLong(),
                files = copies.map { file ->
                    VideoFile(file.name, ArchiveCatalogue.fileUrl(id, file.name), file.bytes, file.height, file.md5, if (seconds > 0) (file.bytes * 8 / seconds).toLong() else 0)
                }.groupBy { it.quality }.map { (_, same) -> same.minBy { it.bytes } }.sortedByDescending { it.quality },
                subtitles = subtitles.filter { it.name.startsWith(stem) || watchable.size == 1 }.map { file ->
                    val language = Regex("""[._-]([a-z]{2,3})\.(?:srt|vtt)$""").find(file.name.lowercase())?.groupValues?.get(1)?.takeUnless { it == "asr" }
                    Subtitle(ArchiveCatalogue.fileUrl(id, file.name), language?.uppercase() ?: "Subtitles", language, SubtitleTypes.getValue(file.extension))
                },
            )
        }
        return episodes.sortedWith(compareBy<Episode>({ it.season ?: Int.MAX_VALUE }, { it.number ?: Int.MAX_VALUE }).thenComparator { a, b -> natural(a.key, b.key) })
    }

    private val ArchiveFile.extension get() = name.substringAfterLast('.', "").lowercase()

    private fun stem(file: ArchiveFile): String {
        var stem = (file.original?.takeIf { '.' in it } ?: file.name).substringBeforeLast('.')
        while (true) stem = CopyEnding.replace(stem, "").takeIf { it != stem && it.isNotEmpty() } ?: return stem
    }

    /** "Part 2" before "Part 10". */
    internal fun natural(a: String, b: String): Int {
        val split = Regex("\\d+|\\D+")
        val left = split.findAll(a.lowercase()).map { it.value }.toList()
        val right = split.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(left.size, right.size)) {
            val x = left[i].toBigIntegerOrNull()
            val y = right[i].toBigIntegerOrNull()
            val order = if (x != null && y != null) x.compareTo(y) else left[i].compareTo(right[i])
            if (order != 0) return order
        }
        return left.size - right.size
    }
}

/** Where an episode belongs, read from what its file is called. */
data class EpisodeName(val name: String, val season: Int? = null, val number: Int? = null) {
    companion object {
        private val Patterns = listOf(
            Regex("""(?<![a-z])s(?:eason)?[ ._-]*(\d{1,2})[ ._,-]*e(?:p(?:isode)?)?[ ._-]*(\d{1,3})""", RegexOption.IGNORE_CASE),
            Regex("""(?<!\d)(\d{1,2})x(\d{1,3})(?!\d)""", RegexOption.IGNORE_CASE),
        )
        private val NumberOnly = listOf(
            Regex("""(?<![a-z])(?:episode|ep|part|chapter)[ ._#-]*(\d{1,3})(?!\d)""", RegexOption.IGNORE_CASE),
            Regex("""^(\d{1,3})(?=[ ._-])"""),
        )

        fun of(title: String?, file: String): EpisodeName {
            var season: Int? = null
            var number: Int? = null
            for (source in listOfNotNull(file, title)) {
                val both = Patterns.firstNotNullOfOrNull { it.find(source) }
                if (both != null) {
                    season = both.groupValues[1].toInt()
                    number = both.groupValues[2].toInt()
                    break
                }
                number = number ?: NumberOnly.firstNotNullOfOrNull { it.find(source) }?.groupValues?.get(1)?.toInt()
            }
            return EpisodeName(clean(title ?: file).ifEmpty { clean(file) }.ifEmpty { (title ?: file).trim() }, season, number)
        }

        private fun clean(text: String): String {
            var name = text
            Patterns.forEach { name = it.replace(name, " ") }
            NumberOnly.last().let { name = it.replace(name, " ") }
            if (' ' !in name.trim()) name = name.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")
            return name.replace(Regex("[_.]+"), " ").replace(Regex("\\s+"), " ").trim(' ', '-', ',', ':')
        }
    }
}
