package com.sanayu.music.cinema

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.net.URLEncoder

internal const val ArchiveHost = "https://archive.org"

/**
 * Films and series from the Internet Archive whose uploader states a public-domain or Creative Commons
 * licence. Uploaders say so of films that aren't theirs too, so [isFree] also asks for an age or a maker that
 * makes it likely. Needs no key. [fetch] gets the text behind an address and throws when it can't.
 */
class ArchiveCatalogue(private val fetch: suspend (String) -> String) : FilmSource {
    override suspend fun shelf(shelf: Shelf, page: Int): List<Title> = shelf.query?.let { find(it, page, if (shelf.ranking == Ranking.Now) "week" else "downloads") }.orEmpty()

    override suspend fun search(words: String, page: Int): List<Title> {
        val terms = terms(words)
        if (terms.isEmpty()) return emptyList()
        val all = terms.joinToString(" AND ")
        return find("(collection:(feature_films OR classic_tv OR animationandcartoons OR silent_films) OR creator:\"Blender Foundation\") AND (title:($all) OR subject:($all))", page)
    }

    /** Titles about the same things. */
    override suspend fun similar(title: Title): List<Title> {
        val subjects = title.subjects.filter { it.length in 3..30 }.take(4)
        if (subjects.isEmpty()) return emptyList()
        val about = subjects.joinToString(" OR ") { subject -> "\"" + terms(subject).joinToString(" ") + "\"" }
        return find("collection:(feature_films OR classic_tv OR animationandcartoons) AND subject:($about)", 1).filter { it.id != title.id }
    }

    override suspend fun details(id: String): TitleDetails? {
        if (!IdPattern.matches(id)) return null
        return readDetails(id, fetch("$ArchiveHost/metadata/$id"))
    }

    /** [by] is what the Archive counts: `downloads` of all time, or of the last `week`. */
    private suspend fun find(query: String, page: Int, by: String = "downloads"): List<Title> {
        val makers = OpenMakers.joinToString(" OR ") { "\"$it\"" }
        val full = "mediatype:movies AND licenseurl:*creativecommons.org* AND ($query) AND (year:[1870 TO $LastFreeYear] OR creator:($makers)) AND NOT subject:($UnwantedSubjects)"
        val address = "$ArchiveHost/advancedsearch.php?q=${encode(full)}&fl=identifier,title,year,licenseurl,subject,creator,language" +
            "&sort=${encode("$by desc")}&rows=$PageSize&page=$page&output=json"
        return readTitles(fetch(address))
    }

    companion object {
        const val PageSize = 30
        private const val UnwantedSubjects = "adult OR erotic OR erotica OR porn OR pornography OR sexploitation OR nudity OR nude OR sex OR BBC OR ITV"
        internal val UnwantedName = Regex("""\b(sex|sexy|nude|nudist|naked|porn\w*|erotic\w*|xxx|stag film)\b""", RegexOption.IGNORE_CASE)
        val IdPattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")

        private fun terms(words: String) = Regex("[\\p{L}\\p{N}]+").findAll(words).map { it.value }
            // On their own these are commands to the search.
            .filterNot { it == "AND" || it == "OR" || it == "NOT" || it == "TO" }.take(8).toList()

        fun readTitles(json: String): List<Title> {
            val docs = (JsonReader.parseToJsonElement(json).jsonObject["response"] as? JsonObject)?.get("docs") as? JsonArray ?: return emptyList()
            return docs.mapNotNull { (it as? JsonObject)?.let(::readTitle) }.distinctBy { it.id }
        }

        private fun readTitle(json: JsonObject): Title? {
            val id = json.text("identifier")?.takeIf(IdPattern::matches) ?: return null
            val name = json.text("title")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val licence = licenceName(json.text("licenseurl")) ?: return null
            if (UnwantedName.containsMatchIn(name)) return null
            val year = (json.text("year") ?: json.text("date")?.take(4) ?: Regex("""[(\[]((?:18|19|20)\d\d)[)\]]""").find(name)?.groupValues?.get(1))?.toIntOrNull()?.takeIf { it in 1870..2100 }
            val subjects = json.all("subject").flatMap { it.split(';', ',') }.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.take(12)
            if (!isFree(name + " " + id, year, json.all("creator"), json.all("language") + subjects)) return null
            return Title(id, name, year, licence, subjects)
        }

        /** In the United States a film from before 1978 was only protected if it said so, and later was renewed. */
        internal const val LastFreeYear = 1977

        /** India protects a film for sixty years. */
        internal const val LastFreeYearInIndia = 1965
        private val OpenMakers = listOf("Blender Foundation", "Nina Paley")
        private val India = Regex("""\b(india|indian|hindi|hin|bollywood|tamil|tam|telugu|tel|malayalam|mal|kannada|kan|bengali|bangla|ben|marathi|mar|punjabi|pan|gujarati|guj|urdu|urd)\b""", RegexOption.IGNORE_CASE)

        // How copies made from discs and streaming services are named.
        private val Ripped = Regex("""(?<![a-z])(hd-?rip|dvd-?rip|br-?rip|bd-?rip|web-?rip|web-?dl|blu-?ray|hdtv|x26[45]|hevc|10bit|cam-?rip|yify|yts|esubs?)(?![a-z])""", RegexOption.IGNORE_CASE)

        /** Whether the licence an uploader states can be believed. */
        internal fun isFree(name: String, year: Int?, creators: List<String>, about: List<String>): Boolean {
            if (creators.any { creator -> OpenMakers.any { it.equals(creator.trim(), ignoreCase = true) } }) return true
            if (Ripped.containsMatchIn(name)) return false
            val last = if ((about + name).any(India::containsMatchIn)) LastFreeYearInIndia else LastFreeYear
            return year != null && year <= last
        }

        /** What a licence address allows, in the words it is known by; null for one that isn't free to share. */
        fun licenceName(url: String?): String? {
            val at = url?.lowercase() ?: return null
            if ("creativecommons.org" !in at) return null
            if ("publicdomain" in at) return "Public domain"
            val kind = Regex("/licenses/([a-z-]+)(?:/([0-9.]+))?").find(at) ?: return null
            return "CC ${kind.groupValues[1].uppercase()} ${kind.groupValues[2]}".trim()
        }

        fun readDetails(id: String, json: String): TitleDetails? {
            val root = JsonReader.parseToJsonElement(json).jsonObject
            val about = root["metadata"] as? JsonObject ?: return null
            val title = readTitle(JsonObject(about + ("identifier" to JsonPrimitive(id)))) ?: return null
            val files = (root["files"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { it.text("private") != "true" }
            return TitleDetails(
                title = title,
                description = plain(about.all("description").joinToString("\n\n")),
                creator = about.all("creator").joinToString(),
                episodes = Episodes.of(id, files.mapNotNull(::readFile)),
            )
        }

        private fun readFile(json: JsonObject): ArchiveFile? {
            val name = json.text("name") ?: return null
            return ArchiveFile(
                name = name,
                original = json.all("original").firstOrNull(),
                title = json.text("title"),
                bytes = json.text("size")?.toLongOrNull() ?: 0,
                seconds = seconds(json.text("length")),
                height = json.text("height")?.toIntOrNull() ?: 0,
                md5 = json.text("md5")?.takeIf { Regex("[0-9a-f]{32}").matches(it) },
            )
        }

        /** "1519.65", or "1:02:03". */
        internal fun seconds(length: String?): Double {
            if (length == null) return 0.0
            length.toDoubleOrNull()?.let { return if (it.isFinite() && it > 0) it else 0.0 }
            val parts = length.split(':').map { it.toDoubleOrNull() ?: return 0.0 }
            return parts.fold(0.0) { sum, part -> sum * 60 + part }
        }

        /** A description without its markup. */
        internal fun plain(html: String): String = html
            .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>"), "\n")
            .replace(Regex("<[^>]*>"), "")
            .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            .lines().joinToString("\n") { it.trim() }
            .replace(Regex("\n{3,}"), "\n\n").trim()

        fun fileUrl(id: String, name: String): String =
            "$ArchiveHost/download/$id/" + name.split('/').joinToString("/") { encode(it).replace("+", "%20") }

        private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")

        private val JsonReader = Json { ignoreUnknownKeys = true; isLenient = true }

        // A field with one value is that value, with several a list of them.
        private fun JsonObject.all(key: String): List<String> = when (val value: JsonElement? = get(key)) {
            is JsonPrimitive -> listOfNotNull(value.contentOrNull)
            is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            else -> emptyList()
        }

        private fun JsonObject.text(key: String): String? = all(key).firstOrNull()
    }
}
