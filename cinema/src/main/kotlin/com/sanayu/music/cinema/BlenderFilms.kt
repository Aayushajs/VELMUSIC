package com.sanayu.music.cinema

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.IOException

/**
 * Blender's open movies, from Blender's own PeerTube server through PeerTube's public API
 * (https://docs.joinpeertube.org/api-rest-reference.html), which needs no key for what is public. Only what stands in
 * their channel of films is shown: the server also has talks and lessons.
 */
class BlenderFilms(private val fetch: Fetch) : FilmSource {
    override suspend fun shelf(shelf: Shelf, page: Int): List<Title> = if (page > 1) emptyList() else all()

    override suspend fun search(words: String, page: Int): List<Title> {
        val terms = Regex("[\\p{L}\\p{M}\\p{N}]+").findAll(words.lowercase()).map { it.value }.toList()
        if (page > 1 || terms.isEmpty()) return emptyList()
        return all().filter { film -> film.name.lowercase().let { name -> terms.all { it in name } } }
    }

    override suspend fun similar(title: Title): List<Title> = all().filter { it.id != title.id }

    override suspend fun details(id: String): TitleDetails? {
        val video = id.removePrefix(Source.Blender.prefix)
        if (!VideoId.matches(video)) return null
        val about = try {
            Reader.parseToJsonElement(fetch.one("$Host/api/v1/videos/$video")).jsonObject
        } catch (e: Refused) {
            // Gone, or no longer public. When the server itself is in trouble that says nothing of the film.
            if (e.code in 400..499 && e.code != 429) return null else throw e
        }
        val title = title(about) ?: return null
        val seconds = about.number("duration") ?: 0
        val captions = try {
            captions(fetch.one("$Host/api/v1/videos/$video/captions"))
        } catch (e: IOException) {
            // The film is worth having without them.
            emptyList()
        }
        val files = files(about, seconds)
        return TitleDetails(
            // One that only comes as a stream has no file to keep.
            title = title.copy(locked = about.flag("downloadEnabled") != true || files.all { it.mediaType == MediaStreamType.HLS }),
            description = about.text("description").orEmpty().trim(), creator = title.by,
            episodes = listOf(Episode(video, title.name, durationMs = seconds * 1000, files = files, subtitles = captions)),
        )
    }

    private suspend fun all(): List<Title> =
        Reader.parseToJsonElement(fetch.one("$Host/api/v1/video-playlists/$OpenMovies/videos?start=0&count=100")).jsonObject["data"].each()
            // A place in the list whose film was taken back is empty.
            .mapNotNull { (it as? JsonObject)?.child("video")?.let(::title) }

    internal companion object {
        const val Host = "https://video.blender.org"
        private const val OpenMovies = "sAwZBgB3jjWRp78v83gxHU"
        private const val FilmChannel = "blender_open_movies"
        private const val PublicVideo = 1L

        /** PeerTube's short ids: 22 letters and digits, without those that look alike. */
        val VideoId = Regex("[1-9A-HJ-NP-Za-km-z]{22}")
        private val Reader = Json { ignoreUnknownKeys = true }

        /** Null for one that isn't a public film of theirs. */
        private fun title(video: JsonObject): Title? {
            val id = video.text("shortUUID")?.takeIf(VideoId::matches) ?: return null
            val channel = video.child("channel") ?: return null
            if (channel.text("name") != FilmChannel || "https://${channel.text("host")}" != Host) return null
            if (video.flag("nsfw") == true || video.child("privacy")?.number("id") != PublicVideo) return null
            return Title(
                id = Source.Blender.prefix + id,
                name = filmName(video.text("name")?.takeIf { it.isNotBlank() } ?: return null),
                // When it was put up there says nothing of when it was made.
                year = video.text("originallyPublishedAt")?.take(4)?.toIntOrNull(),
                licence = when (video.child("licence")?.number("id")) {
                    1L -> "CC BY"
                    2L -> "CC BY-SA"
                    7L -> "Public domain"
                    else -> ""
                },
                poster = (video.text("previewPath") ?: video.text("thumbnailPath"))?.takeIf { it.startsWith("/") }?.let { Host + it }.orEmpty(),
                page = "$Host/w/$id",
                by = channel.text("displayName") ?: "Blender",
                mediaKind = MediaKind.SHORT,
            )
        }

        /** "Sintel - Third Open Movie by Blender Foundation" is called Sintel. */
        internal fun filmName(name: String): String =
            name.split(Regex("""\s+[-–—\uFFFD]\s+""")).first().trim().trim('"', '“', '”').trim().ifEmpty { name.trim() }

        private fun files(video: JsonObject, seconds: Long): List<VideoFile> {
            val whole = video["files"].each().mapNotNull { one ->
                val file = one as? JsonObject ?: return@mapNotNull null
                val address = file.text("fileUrl")?.takeIf(::isTheirs) ?: return@mapNotNull null
                // Among them can be the sound alone.
                if (file.flag("hasVideo") == false || file.flag("hasAudio") == false) return@mapNotNull null
                val height = file.child("resolution")?.number("id")?.toInt()?.takeIf { it > 0 } ?: return@mapNotNull null
                val type = MediaStreamType.from(address).takeIf { it in MediaValidator.PlayableStreams } ?: return@mapNotNull null
                val bytes = file.number("size") ?: 0
                VideoFile(address.substringAfterLast('/'), address, bytes, height, bitrate = if (seconds > 0) bytes * 8 / seconds else 0, mediaType = type)
            }
            if (whole.isNotEmpty()) return whole.sortedByDescending { it.height }
            // The stream changes its size by itself.
            return video["streamingPlaylists"].each().mapNotNull { one ->
                val stream = one as? JsonObject ?: return@mapNotNull null
                val address = stream.text("playlistUrl")?.takeIf(::isTheirs) ?: return@mapNotNull null
                val height = stream["files"].each().mapNotNull { (it as? JsonObject)?.child("resolution")?.number("id") }.maxOrNull() ?: 0
                VideoFile(address.substringAfterLast('/'), address, height = height.toInt(), mediaType = MediaStreamType.HLS)
            }.take(1)
        }

        private fun captions(json: String): List<Subtitle> = Reader.parseToJsonElement(json).jsonObject["data"].each().mapNotNull { one ->
            val track = one as? JsonObject ?: return@mapNotNull null
            val address = track.text("fileUrl")?.takeIf { isTheirs(it) && it.endsWith(".vtt") } ?: return@mapNotNull null
            val language = track.child("language")
            Subtitle(address, language?.text("label") ?: language?.text("id") ?: return@mapNotNull null, language?.text("id"), "text/vtt")
        }

        private fun isTheirs(address: String) = address.startsWith("$Host/")

        private fun JsonElement?.each(): List<JsonElement> = (this as? JsonArray).orEmpty()
        private fun JsonObject.child(key: String): JsonObject? = get(key) as? JsonObject
        private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
        private fun JsonObject.number(key: String): Long? = (get(key) as? JsonPrimitive)?.longOrNull
        private fun JsonObject.flag(key: String): Boolean? = (get(key) as? JsonPrimitive)?.booleanOrNull
    }
}
