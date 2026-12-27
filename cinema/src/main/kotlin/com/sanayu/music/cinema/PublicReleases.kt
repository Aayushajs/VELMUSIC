package com.sanayu.music.cinema

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.net.URLEncoder
import java.time.LocalDate

/** A film or series that is out, but isn't played here: [where] says who has it. */
data class Release(
    val kind: String,
    val id: Long,
    val title: String,
    val released: String? = null,
    val about: String = "",
    val rating: Double? = null,
    val poster: String? = null,
    val minutes: Int? = null,
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val where: List<Service> = emptyList(),
    val link: String? = null,
    /** Every episode of a series, in order; only [PublicReleases.details] fills them in. */
    val episodes: List<Airing> = emptyList(),
    /** Who says so, and has to be named beside it. */
    val facts: Facts,
) {
    /** [how] is rent or buy; empty when nobody said. */
    data class Service(val name: String, val logo: String? = null, val how: String = "")

    /** [number] is null for a special, [date] for one that has none yet. */
    data class Airing(val season: Int, val number: Int?, val name: String, val date: String?)

    /** Both answer anybody, without a key. */
    enum class Facts { Apple, TvMaze }

    val seasons: List<Int> get() = episodes.map { it.season }.distinct()
}

/**
 * What is out now, from places that answer without a key or an account: Apple's public chart of films, and
 * TVmaze's calendar of streaming services (CC BY-SA, so it is named and linked where it is shown).
 */
class PublicReleases(private val fetch: Fetch) {
    /** The films people rent and buy most in [country], as in "in"; of one [genre], by Apple's number for it. */
    suspend fun films(country: String, genre: Int? = null): List<Release> {
        val only = genre?.let { "/genre=$it" }.orEmpty()
        val feed = Reader.parseToJsonElement(fetch.one("https://itunes.apple.com/$country/rss/topmovies/limit=50$only/json")).jsonObject.child("feed")
        return feed?.get("entry").each().mapNotNull(::film).distinctBy { it.id }
    }

    /** Series in [language], as in "English", that began within a year and had an episode this week; the best known first. */
    suspend fun series(language: String, today: LocalDate): List<Release> {
        val days = fetch.all((0L until 7L).map { "https://api.tvmaze.com/schedule/web?date=${today.minusDays(it)}" })
        if (days.all { it == null }) throw IOException("TVmaze can't be reached")
        val since = today.minusYears(1).toString()
        return days.filterNotNull().flatMap { Reader.parseToJsonElement(it).each() }
            .mapNotNull { it.child("_embedded")?.child("show") }
            .filter { it.text("language") == language && it.text("type") in Told && it.text("premiered").orEmpty() >= since }
            .distinctBy { it.text("id") }
            .sortedByDescending { it.number("weight") ?: 0.0 }
            .mapNotNull(::series)
    }

    /** Series that are called something like [words], of any age and language, the closest first. */
    suspend fun search(words: String): List<Release> {
        if (words.isBlank()) return emptyList()
        return Reader.parseToJsonElement(fetch.one("https://api.tvmaze.com/search/shows?q=" + URLEncoder.encode(words.trim(), "UTF-8"))).each()
            .mapNotNull { it.child("show") }.filter { it.text("type") in Told }.mapNotNull(::series).distinctBy { it.id }
    }

    /** With all there is to know: who is in a series, and every episode of every season. */
    suspend fun details(release: Release): Release = when (release.facts) {
        Release.Facts.Apple -> release
        Release.Facts.TvMaze -> {
            val show = Reader.parseToJsonElement(fetch.one("https://api.tvmaze.com/shows/${release.id}?embed[]=cast&embed[]=episodes"))
            release.copy(
                cast = show.child("_embedded")?.get("cast").each().mapNotNull { it.child("person")?.text("name") }.distinct().take(8),
                episodes = show.child("_embedded")?.get("episodes").each().mapNotNull(::airing),
            )
        }
    }

    companion object {
        /** Apple's number for films from Bollywood. */
        const val Bollywood = 4431

        private val Reader = Json { ignoreUnknownKeys = true }

        /** Not the news, sports and talk shows the calendar is full of. */
        private val Told = setOf("Scripted", "Animation", "Documentary", "Reality")

        private fun film(entry: JsonElement): Release? {
            val page = entry.label("id")?.takeIf { it.startsWith("https://itunes.apple.com/") || it.startsWith("https://tv.apple.com/") } ?: return null
            return Release(
                kind = "movie",
                id = entry.child("id")?.child("attributes")?.text("im:id")?.toLongOrNull() ?: return null,
                title = entry.label("im:name")?.replace(Regex("""\s*\((?:19|20)\d\d\)$"""), "")?.takeIf { it.isNotBlank() } ?: return null,
                released = entry.label("im:releaseDate")?.take(10)?.takeIf(Day::matches),
                about = entry.label("summary").orEmpty(),
                // The same picture in any size that is asked for.
                poster = (entry as? JsonObject)?.get("im:image").each().lastOrNull()?.text("label")?.takeIf { it.startsWith("https://") }?.replace(Regex("""/\d+x\d+bb\.\w+$"""), "/342x513bb.jpg"),
                genres = listOfNotNull(entry.child("category")?.child("attributes")?.text("label")),
                where = listOfNotNull(entry.label("im:rentalPrice")?.let { Release.Service("Apple TV", how = "rent") }, entry.label("im:price")?.let { Release.Service("Apple TV", how = "buy") }),
                link = page,
                facts = Release.Facts.Apple,
            )
        }

        private fun airing(one: JsonElement): Release.Airing? = Release.Airing(
            season = one.number("season")?.toInt() ?: return null,
            number = one.number("number")?.toInt(),
            name = one.text("name").orEmpty(),
            date = one.text("airdate")?.takeIf(Day::matches),
        )

        private fun series(show: JsonObject): Release? = Release(
            kind = "tv",
            id = (show["id"] as? JsonPrimitive)?.longOrNull ?: return null,
            title = show.text("name")?.takeIf { it.isNotBlank() } ?: return null,
            released = show.text("premiered")?.takeIf(Day::matches),
            about = ArchiveCatalogue.plain(show.text("summary").orEmpty()),
            rating = show.child("rating")?.number("average"),
            poster = show.child("image")?.text("medium")?.takeIf { it.startsWith("https://") },
            minutes = show.number("averageRuntime")?.toInt(),
            genres = show["genres"].each().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            where = listOfNotNull((show.child("webChannel") ?: show.child("network"))?.text("name")?.let { Release.Service(it) }),
            link = show.text("url")?.takeIf { it.startsWith("https://www.tvmaze.com/") },
            facts = Release.Facts.TvMaze,
        )

        private val Day = Regex("""\d{4}-\d\d-\d\d""")

        /** A list with one thing in it is sometimes only that thing. */
        private fun JsonElement?.each(): List<JsonElement> = when (this) {
            is JsonArray -> this
            is JsonObject -> listOf(this)
            else -> emptyList()
        }

        private fun JsonElement.child(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject
        private fun JsonElement.text(key: String): String? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull
        private fun JsonElement.number(key: String): Double? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.doubleOrNull
        private fun JsonElement.label(key: String): String? = child(key)?.text("label")
    }
}
