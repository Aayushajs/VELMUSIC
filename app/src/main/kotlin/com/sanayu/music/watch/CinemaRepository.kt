package com.sanayu.music.watch

import android.content.Context
import com.music.innertube.SharedHttp
import com.sanayu.music.cinema.Episode
import com.sanayu.music.cinema.Fetch
import com.sanayu.music.cinema.Films
import com.sanayu.music.cinema.Refused
import com.sanayu.music.cinema.Shelf
import com.sanayu.music.cinema.Title
import com.sanayu.music.cinema.TitleDetails
import com.sanayu.music.db.MusicDatabase
import com.sanayu.music.db.entities.CinemaProgress
import com.sanayu.music.together.TogetherJson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runInterruptible
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** One title somebody is in the middle of. */
data class Watched(val details: TitleDetails, val episode: Episode, val positionMs: Long, val durationMs: Long)

/** Films and series: the catalogue, kept on the phone for a while, and what this person saved and watched. */
@Singleton
class CinemaRepository @Inject constructor(@ApplicationContext private val context: Context, database: MusicDatabase) {
    private val dao = database.cinemaDao
    private val catalogue = Films(object : Fetch {
        override suspend fun one(address: String) = fetch(address)

        override suspend fun all(addresses: List<String>): List<String?> = coroutineScope {
            addresses.map { address ->
                async(few) {
                    try {
                        fetch(address)
                    } catch (e: IOException) {
                        null
                    }
                }
            }.awaitAll()
        }
    })
    private val few = Dispatchers.IO.limitedParallelism(8)
    private val http by lazy { SharedHttp.client.newBuilder().callTimeout(40, TimeUnit.SECONDS).build() }

    suspend fun shelf(shelf: Shelf, page: Int = 1): Result<List<Title>> = result { catalogue.shelf(shelf, page) }

    suspend fun search(words: String, page: Int = 1): Result<List<Title>> = result { catalogue.search(words, page) }

    suspend fun similar(title: Title): Result<List<Title>> = result { catalogue.similar(title) }

    /** From the catalogue, or as it was last seen when that can't be reached. */
    suspend fun details(id: String): Result<TitleDetails> {
        val found = result { catalogue.details(id) }
        found.getOrNull()?.let { return Result.success(it) }
        dao.title(id)?.let { kept -> read(kept.details) }?.let { return Result.success(it) }
        return Result.failure(found.exceptionOrNull() ?: IOException("No such title"))
    }

    fun isSaved(id: String): Flow<Boolean> = dao.saved(id).map { it == true }.distinctUntilChanged()

    val watchlist: Flow<List<Title>> = dao.watchlist().map { all -> all.mapNotNull { read(it.details)?.title } }

    suspend fun save(details: TitleDetails, on: Boolean) {
        keep(details)
        dao.setSaved(details.title.id, if (on) System.currentTimeMillis() else null)
    }

    /** So that the title can be shown without internet. */
    suspend fun keep(details: TitleDetails) = dao.keep(details.title.id, details.title.name, TogetherJson.encodeToString(TitleDetails.serializer(), details))

    fun progress(id: String): Flow<Map<String, CinemaProgress>> = dao.progress(id).map { all -> all.associateBy { it.episodeKey } }

    /** Where to go on, or 0 for one that is new or was seen to the end. */
    suspend fun resumeAt(id: String, episode: String): Long = dao.progressOf(id, episode)?.takeIf { !it.finished }?.positionMs ?: 0

    suspend fun setProgress(id: String, episode: String, positionMs: Long, durationMs: Long) =
        dao.setProgress(CinemaProgress(id, episode, positionMs, durationMs, isFinished(positionMs, durationMs), System.currentTimeMillis()))

    suspend fun forgetProgress(id: String) = dao.forgetProgress(id)

    /** What to go on with: the episode left in the middle, or the one after the last that was finished. */
    val continueWatching: Flow<List<Watched>> = dao.watched().map { all ->
        all.mapNotNull { row ->
            val details = read(row.details) ?: return@mapNotNull null
            val episode = details.episodes.firstOrNull { it.key == row.episodeKey } ?: return@mapNotNull null
            if (!row.finished) Watched(details, episode, row.positionMs, row.durationMs)
            else details.after(episode)?.let { Watched(details, it, 0, it.durationMs) }
        }
    }

    private fun read(json: String): TitleDetails? = runCatching { TogetherJson.decodeFromString(TitleDetails.serializer(), json) }.getOrNull()

    private suspend fun <T : Any> result(block: suspend () -> T?): Result<T> = try {
        block()?.let { Result.success(it) } ?: Result.failure(IOException("Nothing there"))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // A network that fails, or an answer that isn't what it should be.
        Timber.tag("Cinema").d(e, "catalogue failed")
        Result.failure(e)
    }

    /** An answer is good for some hours; an old one is better than none. */
    private suspend fun fetch(address: String): String = runInterruptible(Dispatchers.IO) {
        val name = MessageDigest.getInstance("SHA-256").digest(address.toByteArray()).joinToString("") { "%02x".format(it) }
        val kept = File(context.cacheDir, "cinema").apply { mkdirs() }.resolve(name)
        if (kept.exists() && System.currentTimeMillis() - kept.lastModified() < FRESH_MS) return@runInterruptible kept.readText()
        try {
            http.newCall(Request.Builder().url(address).build()).execute().use { response ->
                if (!response.isSuccessful) throw Refused(response.code)
                val text = response.body?.string().orEmpty()
                val pending = File(kept.parentFile, "$name.tmp")
                pending.writeText(text)
                pending.renameTo(kept)
                text
            }
        } catch (e: Refused) {
            // Gone is an answer; anything else is the source's trouble and passes.
            if (kept.exists() && e.code !in 400..404) kept.readText() else throw e
        } catch (e: IOException) {
            if (kept.exists() && !Thread.currentThread().isInterrupted) kept.readText() else throw e
        }
    }

    companion object {
        private const val FRESH_MS = 12 * 3600_000L

        /** The credits don't have to be sat through. */
        fun isFinished(positionMs: Long, durationMs: Long): Boolean =
            durationMs > 0 && (positionMs >= durationMs * 95 / 100 || (durationMs > 20 * 60_000 && durationMs - positionMs < 60_000))
    }
}
