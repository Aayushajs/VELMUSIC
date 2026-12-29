package com.sanayu.music.cinema

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Whole films that Wikimedia Commons keeps because they are free to share, found through Wikidata, which knows
 * what each is. Neither needs a key or an account; both only want to be told which program asks. The facts are
 * free of any licence (CC0), and each file states its own.
 */
class WikimediaFilms(private val fetch: Fetch) : FilmSource {
    /** A film as Wikidata knows it. [files] are the names of its videos on Commons. */
    private data class Film(
        val id: String, val name: String, val year: Int, val minutes: Double?, val poster: String?, val genres: List<String>,
        val indian: Boolean, val files: List<String>, val about: String, val by: String,
    )

    override suspend fun shelf(shelf: Shelf, page: Int): List<Title> {
        val known = list(if (shelf == Shelf.IndianClassics) Indian else Known)
        return titles((shelf.genre?.let { genre -> known.filter { film -> film.genres.any(genre::containsMatchIn) } } ?: known).drop((page - 1) * PageSize).take(PageSize))
    }

    override suspend fun search(words: String, page: Int): List<Title> {
        val terms = Regex("[\\p{L}\\p{M}\\p{N}]+").findAll(words.lowercase()).map { it.value }.toList()
        if (terms.isEmpty()) return emptyList()
        return titles(everything().filter { film -> film.name.lowercase().let { name -> terms.all { it in name } } }.drop((page - 1) * PageSize).take(PageSize))
    }

    override suspend fun similar(title: Title): List<Title> {
        val about = title.subjects.toSet()
        val near = everything().filter { Source.Wikimedia.prefix + it.id != title.id }.map { it to it.genres.count(about::contains) }.filter { it.second > 0 }
        return titles(near.sortedByDescending { it.second }.take(PageSize / 2).map { it.first })
    }

    override suspend fun details(id: String): TitleDetails? {
        val item = id.removePrefix(Source.Wikimedia.prefix)
        if (!ItemId.matches(item)) return null
        val film = try {
            read(fetch.one(ask("VALUES ?f { wd:$item }", 1, more = true))).firstOrNull()
        } catch (e: IOException) {
            // The lists are often still on the phone when the query service is too busy to be asked.
            runCatching { everything() }.getOrDefault(emptyList()).firstOrNull { it.id == item } ?: throw e
        } ?: return null
        val file = whole(film, readFiles(fetch.one(files(film.files, "url|size|mime|extmetadata|derivatives|timedtext")))) ?: return null
        return TitleDetails(
            title = title(film, file), description = film.about, creator = film.by,
            episodes = listOf(Episode(item, film.name, durationMs = (file.seconds * 1000).toLong(), files = file.copies, subtitles = file.subtitles)),
        )
    }

    /** Every film of both lists; one that can't be had doesn't cost the other. */
    private suspend fun everything(): List<Film> {
        val answers = fetch.all(listOf(Known, Indian))
        if (answers.all { it == null }) throw IOException("Wikidata can't be reached")
        return answers.filterNotNull().flatMap(::read).distinctBy { it.id }
    }

    private suspend fun list(address: String) = read(fetch.one(address))

    /** Those whose file turns out to be the whole film, and free. */
    private suspend fun titles(films: List<Film>): List<Title> {
        if (films.isEmpty()) return emptyList()
        // Names in other scripts make long addresses, so a few at a time.
        val answers = fetch.all(films.flatMap { it.files }.chunked(FilesAtOnce).map { files(it, "url|size|mime|extmetadata") })
        if (answers.all { it == null }) throw IOException("Wikimedia Commons can't be reached")
        val known = answers.filterNotNull().fold(emptyMap<String, MediaFile>()) { all, one -> all + readFiles(one) }
        return films.mapNotNull { film -> whole(film, known)?.let { title(film, it) } }
    }

    private class MediaFile(val name: String, val seconds: Double, val licence: String?, val still: String?, val copies: List<VideoFile>, val subtitles: List<Subtitle>)

    internal companion object {
        const val PageSize = 30
        private const val FilesAtOnce = 10
        private const val Commons = "https://commons.wikimedia.org"
        private const val FilePath = "/wiki/Special:FilePath/"
        private const val IndiaItem = "Q668"
        private val ItemId = Regex("Q[1-9][0-9]{0,11}")
        private val JsonReader = Json { ignoreUnknownKeys = true; isLenient = true }

        /** The films most of the world's Wikipedias write about. */
        private val Known = ask("?f wikibase:sitelinks ?n. FILTER(?n >= 8)", 400)
        private val Indian = ask("?f wdt:P495 wd:$IndiaItem.", 200)

        private fun ask(which: String, most: Int, more: Boolean = false): String {
            val asked = if (more) " (SAMPLE(?a) AS ?about) (GROUP_CONCAT(DISTINCT ?w; separator=\", \") AS ?by)" else ""
            val found = if (more) " OPTIONAL { ?f schema:description ?a FILTER(LANG(?a)=\"en\") } OPTIONAL { ?f wdt:P57/rdfs:label ?w FILTER(LANG(?w)=\"en\") }" else ""
            // P31 Q11424: is a film. P10: video. P577: came out. P2047: minutes. P3383: poster. P136: genre. P495: country. P57: director.
            val query = "SELECT ?f ?name (GROUP_CONCAT(DISTINCT STR(?v); separator=\"|\") AS ?videos) (MIN(YEAR(?d)) AS ?year) (MAX(?m) AS ?minutes)" +
                " (SAMPLE(?p) AS ?poster) (MAX(?l) AS ?links) (GROUP_CONCAT(DISTINCT ?g; separator=\"|\") AS ?genres) (GROUP_CONCAT(DISTINCT STR(?c); separator=\"|\") AS ?countries)$asked" +
                " WHERE { $which ?f wdt:P31 wd:Q11424; wdt:P10 ?v; wdt:P577 ?d; wikibase:sitelinks ?l; rdfs:label ?name. FILTER(LANG(?name)=\"en\")" +
                " FILTER(!REGEX(STR(?v),\"trailer|teaser|clip|excerpt|scene|segment\",\"i\")) OPTIONAL { ?f wdt:P2047 ?m } OPTIONAL { ?f wdt:P3383 ?p }" +
                " OPTIONAL { ?f wdt:P136/rdfs:label ?g FILTER(LANG(?g)=\"en\") } OPTIONAL { ?f wdt:P495 ?c }$found } GROUP BY ?f ?name ORDER BY DESC(?links) LIMIT $most"
            return "https://query.wikidata.org/sparql?format=json&query=" + encode(query)
        }

        private fun files(names: List<String>, what: String) =
            "$Commons/w/api.php?action=query&format=json&formatversion=2&prop=videoinfo&viurlwidth=500&viextmetadatafilter=LicenseShortName" +
                "&viprop=${encode(what)}&titles=${encode(names.joinToString("|") { "File:$it" })}"

        private val Unwanted = Regex("porn|erotic|sexploitation|nazi|antisemit", RegexOption.IGNORE_CASE)

        private fun read(json: String): List<Film> {
            val rows = (JsonReader.parseToJsonElement(json).jsonObject["results"] as? JsonObject)?.get("bindings") as? JsonArray ?: return emptyList()
            return rows.mapNotNull { row ->
                fun text(key: String) = ((row as? JsonObject)?.get(key) as? JsonObject)?.text("value")?.takeIf { it.isNotBlank() }
                val genres = text("genres")?.split('|').orEmpty()
                val name = text("name") ?: return@mapNotNull null
                if (genres.any(Unwanted::containsMatchIn) || ArchiveCatalogue.UnwantedName.containsMatchIn(name)) return@mapNotNull null
                Film(
                    id = text("f")?.substringAfterLast('/')?.takeIf(ItemId::matches) ?: return@mapNotNull null,
                    name = name,
                    year = text("year")?.toIntOrNull() ?: return@mapNotNull null,
                    minutes = text("minutes")?.toDoubleOrNull()?.takeIf { it > 0 },
                    poster = text("poster")?.let(::fileName),
                    genres = genres.map { genre -> genre.replaceFirstChar { it.uppercase() } }.sorted(),
                    indian = text("countries").orEmpty().split('|').any { it.endsWith("/$IndiaItem") },
                    files = text("videos").orEmpty().split('|').mapNotNull(::fileName).take(3).ifEmpty { return@mapNotNull null },
                    about = text("about").orEmpty(),
                    by = text("by").orEmpty(),
                )
            }
        }

        /** A plus is itself here, not a space. */
        private fun fileName(address: String): String? = address.substringAfter(FilePath, "").takeIf { it.isNotEmpty() }
            ?.let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull() }?.replace('_', ' ')?.takeIf { '|' !in it }

        private fun readFiles(json: String): Map<String, MediaFile> {
            val pages = (JsonReader.parseToJsonElement(json).jsonObject["query"] as? JsonObject)?.get("pages") as? JsonArray ?: return emptyMap()
            return pages.mapNotNull { page ->
                val about = page as? JsonObject ?: return@mapNotNull null
                val name = about.text("title")?.removePrefix("File:") ?: return@mapNotNull null
                val info = (about["videoinfo"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@mapNotNull null
                val licence = ((info["extmetadata"] as? JsonObject)?.get("LicenseShortName") as? JsonObject)?.text("value")
                MediaFile(name, info.number("duration") ?: 0.0, licenceName(licence), info.text("thumburl")?.takeIf(::isTheirs), copies(info), subtitles(info))
            }.associateBy { it.name }
        }

        /** The sizes Commons makes. The player opens neither its DASH lists nor its QuickTime copies. */
        private fun copies(info: JsonObject): List<VideoFile> {
            val made = (info["derivatives"] as? JsonArray).orEmpty().mapNotNull { one ->
                val copy = one as? JsonObject ?: return@mapNotNull null
                val address = copy.text("src")?.takeIf(::isTheirs) ?: return@mapNotNull null
                video(copy.text("transcodekey") ?: address.substringAfterLast('/'), address, copy.text("type"), copy.number("height")?.toInt(), bitrate = copy.number("bandwidth")?.toLong() ?: 0)
            }
            if (made.isNotEmpty()) return made.sortedByDescending { it.height }
            val seconds = info.number("duration") ?: 0.0
            val bytes = (info["size"] as? JsonPrimitive)?.longOrNull ?: 0
            val address = info.text("url")?.takeIf(::isTheirs) ?: return emptyList()
            return listOfNotNull(video(address.substringAfterLast('/'), address, info.text("mime"), info.number("height")?.toInt(), bytes, if (seconds > 0) (bytes * 8 / seconds).toLong() else 0))
        }

        private fun video(name: String, address: String, type: String?, height: Int?, bytes: Long = 0, bitrate: Long = 0): VideoFile? {
            val mime = type?.substringBefore(';')?.trim()?.takeIf { it == "video/webm" || it == "video/mp4" } ?: return null
            return VideoFile(name, address, bytes, height ?: 0, bitrate = bitrate.coerceAtLeast(0), mimeType = mime, mediaType = MediaStreamType.from(address, mime))
        }

        private fun subtitles(info: JsonObject): List<Subtitle> = (info["timedtext"] as? JsonArray).orEmpty().mapNotNull { one ->
            val track = one as? JsonObject ?: return@mapNotNull null
            val address = track.text("src")?.takeIf(::isTheirs) ?: return@mapNotNull null
            val mime = track.text("type")?.takeIf { it == "text/vtt" } ?: return@mapNotNull null
            val language = track.text("srclang")
            // Marks for the direction of writing stand around the language's code.
            Subtitle(address, track.text("label")?.replace(Regex("\\p{Cf}"), "")?.trim().orEmpty().ifEmpty { language.orEmpty() }, language, mime)
        }

        private fun isTheirs(address: String) = Regex("https://[a-z]+\\.wikimedia\\.org/.+").matches(address)

        /** Null for one that isn't free to share. */
        internal fun licenceName(short: String?): String? = short?.trim()?.takeIf { name ->
            val said = name.lowercase()
            (said.startsWith("public domain") || said == "pd" || said.startsWith("pd-") || said.startsWith("cc0") || said.startsWith("cc by")) && "-nc" !in said && "-nd" !in said
        }

        private const val PartOfFilm = 0.6
        private const val ShortestSeconds = 240.0

        /** The longest of its files, if that is the film and not a piece of it, and the film is old enough or was given away. */
        private fun whole(film: Film, files: Map<String, MediaFile>): MediaFile? {
            val file = film.files.mapNotNull(files::get).filter { it.licence != null }.maxByOrNull { it.seconds } ?: return null
            if (file.seconds < (film.minutes?.let { it * 60 * PartOfFilm } ?: ShortestSeconds)) return null
            val last = if (film.indian) ArchiveCatalogue.LastFreeYearInIndia else ArchiveCatalogue.LastFreeYear
            return file.takeIf { film.year <= last || it.licence.orEmpty().startsWith("CC", ignoreCase = true) }
        }

        private fun title(film: Film, file: MediaFile) = Title(
            id = Source.Wikimedia.prefix + film.id, name = film.name, year = film.year, licence = file.licence.orEmpty(), subjects = film.genres,
            poster = film.poster?.let { "$Commons$FilePath${path(it)}?width=500" } ?: file.still.orEmpty(),
            page = "$Commons/wiki/File:${path(file.name)}", mediaKind = MediaKind.MOVIE,
        )

        private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")
        private fun path(name: String) = encode(name).replace("+", "%20")
        private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
        private fun JsonObject.number(key: String): Double? = (get(key) as? JsonPrimitive)?.doubleOrNull
    }
}
