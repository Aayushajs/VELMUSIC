package com.sanayu.music.cinema

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * A place films come from, told by the beginning of a title's id. Only places that may show what they show
 * belong here: the rights holder's own, a library of works that are free to share, or an explicitly opted-in
 * owner-authorized provider.
 */
enum class Source(val prefix: String, /** Its films may be kept on the phone. */ val keeps: Boolean) {
    YouTube("yt:", keeps = false),
    /** A row of episodes on YouTube. */
    YouTubeSeries("yts:", keeps = false),
    /** Free films on Wikimedia Commons, by their number on Wikidata. */
    Wikimedia("wm:", keeps = true),
    /** Blender's open movies, on its own PeerTube server. */
    Blender("bl:", keeps = true),
    /** Opt-in MovieBox provider (disabled unless configured). */
    MovieBox("mb:", keeps = false),
    /** Ids without a prefix: the Archive's own have no colon. */
    Archive("", keeps = true);

    companion object {
        /** Null for an id that isn't from any of them, such as a film of one's own. */
        fun of(id: String): Source? = when {
            id.startsWith(YouTube.prefix) -> YouTube
            id.startsWith(YouTubeSeries.prefix) -> YouTubeSeries
            id.startsWith(Wikimedia.prefix) -> Wikimedia
            id.startsWith(Blender.prefix) -> Blender
            id.startsWith(MovieBox.prefix) -> MovieBox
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

class Refused(val code: Int, val retryAfterSeconds: Long? = null) : IOException("The source answered $code")

/**
 * Gets every video of a YouTube playlist, whose public feed names only fifteen. YouTube tells the rest to those with a
 * key, so a server that has one is asked. Null when there is none, or it can't be reached.
 */
fun interface WholePlaylists {
    /** The server's answer as it is: `{"videos": [{id, title, channel, by, published, description}]}`. */
    suspend fun of(playlist: String): String?
}

/** Every source as one. [movieBox] is opt-in and null by default so existing routing is unchanged. */
class Films(
    fetch: Fetch,
    private val movieBox: FilmSource? = null,
    playlists: WholePlaylists = WholePlaylists { null },
) : FilmSource {
    private val youTube = YouTubeFilms(fetch, playlists)
    private val archive = ArchiveCatalogue(fetch::one)
    private val wikimedia = WikimediaFilms(fetch)
    private val blender = BlenderFilms(fetch)

    private fun of(source: Source?): FilmSource? = when (source) {
        Source.YouTube, Source.YouTubeSeries -> youTube
        Source.Archive -> archive
        Source.Wikimedia -> wikimedia
        Source.Blender -> blender
        Source.MovieBox -> movieBox
        null -> null
    }

    /**
     * While the Archive can't be reached, the first page of a row of its own has Wikimedia's films of that kind; and
     * while Blender can't, the Archive's copies of its films.
     */
    override suspend fun shelf(shelf: Shelf, page: Int): List<Title> {
        val own = attempt { of(shelf.source)!!.shelf(shelf, page) }
        val other = when {
            own.isSuccess || page > 1 -> null
            shelf.source == Source.Archive && shelf.genre != null -> wikimedia
            shelf.source == Source.Blender -> archive
            else -> null
        } ?: return own.getOrThrow()
        return attempt { other.shelf(shelf, 1) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: own.getOrThrow()
    }

    override suspend fun details(id: String): TitleDetails? = of(Source.of(id))?.details(id)

    override suspend fun similar(title: Title): List<Title> = of(Source.of(title.id))?.similar(title).orEmpty()

    /**
     * The rights holders' films first, the old ones after, and any opted-in provider last. Wikimedia's lists take
     * long the first time, so nobody waits for them more than a moment; they are at hand for the next search.
     * They are asked at the same time, and one source that fails doesn't cost the others' answers.
     */
    override suspend fun search(words: String, page: Int): List<Title> = coroutineScope {
        val official = async(start = CoroutineStart.UNDISPATCHED) { if (page == 1) attempt { youTube.search(words) } else Result.success(emptyList()) }
        val open = async(start = CoroutineStart.UNDISPATCHED) { withTimeoutOrNull(MomentMs) { attempt { blender.search(words, page) }.getOrNull() }.orEmpty() }
        val optedIn = async(start = CoroutineStart.UNDISPATCHED) { movieBox?.let { source -> attempt { source.search(words, page) } } ?: Result.success(emptyList()) }
        val commons = async(start = CoroutineStart.UNDISPATCHED) { withTimeoutOrNull(MomentMs) { attempt { wikimedia.search(words, page) }.getOrNull() }.orEmpty() }
        val free = attempt { archive.search(words, page) }
        val makers = open.await()
        // Of a film its maker shows itself, other people's copies aren't listed again. An old film may share its name.
        val made = makers.mapTo(HashSet()) { plainName(it) }
        val old = free.getOrDefault(emptyList()).filterNot { plainName(it) in made && (it.year ?: Int.MAX_VALUE) > ArchiveCatalogue.LastFreeYear }
        val known = old.mapTo(HashSet(), ::sameFilm)
        val combined = official.await().getOrDefault(emptyList()) + makers + old + commons.await().filter { sameFilm(it) !in known } + optedIn.await().getOrDefault(emptyList())
        if (combined.isEmpty()) free.getOrThrow()
        combined
    }

    private fun plainName(title: Title) = title.name.lowercase().filter(Char::isLetterOrDigit)

    private fun sameFilm(title: Title) = plainName(title) to title.year

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Not only a network that fails: an answer nobody can read is this source's trouble alone, too.
        Result.failure(e)
    }

    private companion object {
        const val MomentMs = 5_000L
    }
}
