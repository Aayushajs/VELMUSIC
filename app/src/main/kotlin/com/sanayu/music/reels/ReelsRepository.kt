package com.sanayu.music.reels

import androidx.annotation.StringRes
import com.music.innertube.YouTube
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import com.sanayu.music.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** What to look for; `%d` is this year. Several searches make a deeper, steadier list than one. */
enum class ReelsKind(@param:StringRes val label: Int, vararg val queries: String) {
    All(R.string.reels_all, "instagram reels trending %d", "instagram reels viral songs hindi", "trending songs on instagram reels", "viral songs india %d", "insta trending songs %d"),
    Hindi(R.string.reels_hindi, "hindi songs trending on instagram reels %d", "viral reels songs hindi", "new hindi songs %d", "bollywood hits %d"),
    Punjabi(R.string.reels_punjabi, "punjabi songs trending on instagram reels %d", "punjabi viral songs %d", "new punjabi songs %d"),
    Love(R.string.reels_love, "romantic hindi songs instagram reels", "love songs hindi %d", "arijit singh romantic songs"),
    Sad(R.string.reels_sad, "sad hindi songs trending on instagram reels", "heart broken hindi sad songs"),
    English(R.string.reels_english, "trending english songs %d", "viral english songs instagram reels"),
    Lofi(R.string.reels_lofi, "instagram bollywood lofi songs", "hindi lofi songs slowed reverb"),
    Party(R.string.reels_party, "bollywood party songs %d", "punjabi party dance hits"),
    OldIsGold(R.string.reels_oldies, "old songs trending on instagram reels", "old hindi songs hits"),
    Haryanvi(R.string.reels_haryanvi, "haryanvi songs trending %d", "top haryanvi songs"),
    Bhojpuri(R.string.reels_bhojpuri, "bhojpuri trending songs %d", "bhojpuri super hit songs"),
    Tamil(R.string.reels_tamil, "tamil songs trending on instagram reels %d", "tamil hits %d"),
    Telugu(R.string.reels_telugu, "telugu songs trending on instagram reels %d", "telugu hits %d"),
    Marathi(R.string.reels_marathi, "marathi songs trending on instagram reels", "marathi hits %d"),
    Gujarati(R.string.reels_gujarati, "gujarati trending songs %d", "gujarati garba hits"),
    Bengali(R.string.reels_bengali, "bengali songs trending on instagram reels", "bengali hits %d"),
    Malayalam(R.string.reels_malayalam, "malayalam songs trending on instagram reels", "malayalam hits %d"),
    Kannada(R.string.reels_kannada, "kannada songs trending on instagram reels", "kannada hits %d"),
    Rap(R.string.reels_rap, "hindi rap songs trending %d", "desi hip hop attitude songs"),
    Remix(R.string.reels_remix, "instagram reels remix songs", "hindi dj remix songs trending", "bollywood mashup"),
    Devotional(R.string.reels_devotional, "bhakti songs trending on instagram reels", "mahadev krishna bhajan songs"),
    Kpop(R.string.reels_kpop, "kpop songs trending on instagram reels", "kpop hits %d"),
}

data class ReelsPage(val songs: List<SongItem>, val playlists: List<PlaylistItem>)

/**
 * Orders songs by how many of [lists] picked them, then by how high they sit: one person's playlist
 * is a taste, the same song in four of them is a hit. Re-uploads of a song count as that song.
 */
internal fun rankViral(lists: List<List<SongItem>>): List<SongItem> {
    class Entry(val song: SongItem, var votes: Int, var best: Int)

    val byKey = LinkedHashMap<String, Entry>()
    for (list in lists) {
        val seen = HashSet<String>()
        list.forEachIndexed { index, song ->
            val key = viralKey(song)
            if (!seen.add(key)) return@forEachIndexed
            val entry = byKey.getOrPut(key) { Entry(song, 0, index) }
            entry.votes++
            entry.best = minOf(entry.best, index)
        }
    }
    return byKey.values.sortedWith(compareByDescending<Entry> { it.votes }.thenBy { it.best }).map { it.song }.distinctBy { it.id }
}

private val Extras = Regex("""\(.*?\)|\[.*?]|\|.*""")
private val Symbols = Regex("""[^\p{L}\p{M}\p{N}]+""")

private fun String.bare() = lowercase().replace(Extras, "").replace(Symbols, "")

internal fun viralKey(song: SongItem): String {
    val title = song.title.bare()
    val artist = song.artists.firstOrNull()?.name?.bare().orEmpty()
    return if (title.isEmpty()) song.id else "$title|$artist"
}

@Singleton
class ReelsRepository @Inject constructor() {
    private class Held(val page: ReelsPage, val at: Long)

    private val held = ConcurrentHashMap<ReelsKind, Held>()
    private val locks = ReelsKind.entries.associateWith { Mutex() }

    fun cached(kind: ReelsKind): ReelsPage? = held[kind]?.page

    /** [onFirst] gets a short list early; the full one, from dozens of playlists, is the result. */
    suspend fun load(kind: ReelsKind, force: Boolean = false, onFirst: (ReelsPage) -> Unit = {}): Result<ReelsPage> = locks.getValue(kind).withLock {
        held[kind]?.takeIf { !force && System.currentTimeMillis() - it.at < FRESH_MS }?.let { return@withLock Result.success(it.page) }
        // Parsing and ranking thousands of songs would freeze the screen on the main thread.
        val page = withContext(Dispatchers.Default) { fetch(kind, onFirst) }
        if (page.songs.isEmpty()) return@withLock Result.failure(IOException("No songs for $kind"))
        held[kind] = Held(page, System.currentTimeMillis())
        Result.success(page)
    }

    private suspend fun fetch(kind: ReelsKind, onFirst: (ReelsPage) -> Unit): ReelsPage = coroutineScope {
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val found = kind.queries.map { query ->
            async {
                YouTube.search(query.replace("%d", year.toString()), YouTube.SearchFilter.FILTER_COMMUNITY_PLAYLIST)
                    .getOrNull()?.items.orEmpty().filterIsInstance<PlaylistItem>().take(PER_QUERY)
            }
        }.awaitAll()
        // The best answer to every search first, then every second-best, and so on.
        val playlists = (0 until PER_QUERY).flatMap { i -> found.mapNotNull { it.getOrNull(i) } }.distinctBy { it.id }
        val gate = Semaphore(4)
        val lists = playlists.map { playlist ->
            async {
                gate.withPermit { YouTube.playlist(playlist.id.removePrefix("VL")).getOrNull()?.songs.orEmpty() }
                    // Hour-long mixes and ringtone clips aren't songs.
                    .filter { song -> song.duration?.let { it in 60..600 } ?: true }
            }
        }
        val first = rankViral(lists.take(FIRST).awaitAll())
        if (first.isNotEmpty()) onFirst(ReelsPage(first, playlists))
        ReelsPage(rankViral(lists.awaitAll()), playlists)
    }

    private companion object {
        const val PER_QUERY = 10
        const val FIRST = 4
        const val FRESH_MS = 6 * 60 * 60_000L
    }
}
