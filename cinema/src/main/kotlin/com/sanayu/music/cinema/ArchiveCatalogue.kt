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

/** A row of titles on the Cinema page. [query] is in the Archive's own search language. */
enum class Shelf(internal val query: String) {
    Popular("collection:feature_films"),
    OpenMovies("creator:\"Blender Foundation\""),
    Series("collection:classic_tv"),
    SciFi("collection:feature_films AND subject:(\"sci-fi\" OR \"science fiction\")"),
    Comedy("collection:feature_films AND subject:comedy"),
    Mystery("collection:feature_films AND subject:(\"film noir\" OR mystery OR crime)"),
    Western("collection:feature_films AND subject:western"),
    Animation("collection:animationandcartoons"),
    Silent("collection:silent_films"),
}

/**
 * Films and series from the Internet Archive whose uploader states a public-domain or Creative Commons
 * licence. Needs no key. [fetch] gets the text behind an address and throws when it can't.
 */
class ArchiveCatalogue(private val fetch: suspend (String) -> String) {
    suspend fun shelf(shelf: Shelf, page: Int = 1): List<Title> = find(shelf.query, page)

    suspend fun search(words: String, page: Int = 1): List<Title> {
        val terms = terms(words)
        if (terms.isEmpty()) return emptyList()
        val all = terms.joinToString(" AND ")
        return find("(collection:(feature_films OR classic_tv OR animationandcartoons OR silent_films) OR creator:\"Blender Foundation\") AND (title:($all) OR subject:($all))", page)
    }

    /** Titles about the same things as [title], without it. */
    suspend fun similar(title: Title): List<Title> {
        val subjects = title.subjects.filter { it.length in 3..30 }.take(4)
        if (subjects.isEmpty()) return emptyList()
        val about = subjects.joinToString(" OR ") { subject -> "\"" + terms(subject).joinToString(" ") + "\"" }
        return find("collection:(feature_films OR classic_tv OR animationandcartoons) AND subject:($about)", 1).filter { it.id != title.id }
    }

    suspend fun details(id: String): TitleDetails? {
        if (!IdPattern.matches(id)) return null
        return readDetails(id, fetch("$ArchiveHost/metadata/$id"))
    }

    private suspend fun find(query: String, page: Int): List<Title> {
        val full = "mediatype:movies AND licenseurl:*creativecommons.org* AND ($query) AND NOT subject:($UnwantedSubjects)"
        val address = "$ArchiveHost/advancedsearch.php?q=${encode(full)}&fl=identifier,title,year,licenseurl,subject" +
            "&sort=${encode("downloads desc")}&rows=$PageSize&page=$page&output=json"
        return readTitles(fetch(address))
    }

    companion object {
        const val PageSize = 30
        private const val UnwantedSubjects = "adult OR erotic OR erotica OR porn OR pornography OR sexploitation OR nudity OR nude OR sex"
        private val UnwantedName = Regex("""\b(sex|sexy|nude|nudist|naked|porn\w*|erotic\w*|xxx|stag film)\b""", RegexOption.IGNORE_CASE)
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
            val year = (json.text("year") ?: json.text("date")?.take(4))?.toIntOrNull()?.takeIf { it in 1870..2100 }
            val subjects = json.all("subject").flatMap { it.split(';', ',') }.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.take(12)
            return Title(id, name, year, licence, subjects)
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
