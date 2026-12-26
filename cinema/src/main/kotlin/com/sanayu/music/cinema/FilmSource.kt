package com.sanayu.music.cinema

import java.io.IOException

/**
 * A place films come from, told by the beginning of a title's id. Only places that may show what they show
 * belong here: the rights holder's own, or a library of works that are free to share.
 */
enum class Source(internal val prefix: String, /** Its films may be kept on the phone. */ val keeps: Boolean) {
    YouTube("yt:", keeps = false),
    /** A row of episodes on YouTube. */
    YouTubeSeries("yts:", keeps = false),
    /** Ids without a prefix: the Archive's own have no colon. */
    Archive("", keeps = true);

    companion object {
        /** Null for an id that isn't from any of them, such as a film of one's own. */
        fun of(id: String): Source? = when {
            id.startsWith(YouTube.prefix) -> YouTube
            id.startsWith(YouTubeSeries.prefix) -> YouTubeSeries
            ':' in id -> null
            else -> Archive
        }
    }
}

/** What one source can do. Everything throws when the source can't be reached. */
interface FilmSource {
    suspend fun shelf(shelf: Shelf, page: Int = 1): List<Title>

    suspend fun search(words: String, page: Int = 1): List<Title>

    /** Titles that go with [title], without it. */
    suspend fun similar(title: Title): List<Title>

    /** Null for a title it doesn't have. */
    suspend fun details(id: String): TitleDetails?
}

/** Gets the text behind addresses. The app keeps answers for some hours. */
interface Fetch {
    /** Throws [Refused] when there is an answer but it is no, another [IOException] when there is none. */
    suspend fun one(address: String): String

    /** All at once; null for each that failed. */
    suspend fun all(addresses: List<String>): List<String?>
}

class Refused(val code: Int) : IOException("The source answered $code")

/** Every source as one. */
class Films(fetch: Fetch) : FilmSource {
    private val youTube = YouTubeFilms(fetch)
    private val archive = ArchiveCatalogue(fetch::one)

    private fun of(source: Source?): FilmSource? = when (source) {
        Source.YouTube, Source.YouTubeSeries -> youTube
        Source.Archive -> archive
        null -> null
    }

    override suspend fun shelf(shelf: Shelf, page: Int): List<Title> = of(shelf.source)!!.shelf(shelf, page)

    override suspend fun details(id: String): TitleDetails? = of(Source.of(id))?.details(id)

    override suspend fun similar(title: Title): List<Title> = of(Source.of(title.id))?.similar(title).orEmpty()

    /** The rights holders' films first, the old ones after. One source that fails doesn't cost the other's answer. */
    override suspend fun search(words: String, page: Int): List<Title> {
        val official = if (page == 1) attempt { youTube.search(words) } else Result.success(emptyList())
        val free = attempt { archive.search(words, page) }
        if (official.getOrNull().isNullOrEmpty()) free.getOrThrow()
        return official.getOrDefault(emptyList()) + free.getOrDefault(emptyList())
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: IOException) {
        Result.failure(e)
    }
}
