package com.sanayu.music.watch

import com.sanayu.music.cinema.PublicReleases
import com.sanayu.music.cinema.Release
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Direct, credential-free release and streaming-schedule discovery powered by Apple's public RSS chart
 * and TVmaze's public API (CC BY-SA). Uses no TMDB API, token, or TMDB-based metadata fallback.
 */
@Singleton
class NewReleases @Inject constructor(private val cinema: CinemaRepository) {
    enum class Row(val series: Boolean = false) {
        /** What people rent and buy most, from Apple's public chart. */
        TopFilms(series = false),
        /** The same of films from Bollywood alone. */
        TopHindi(series = false),
        SeriesHindi(series = true),
        SeriesEnglish(series = true),
    }

    private val kept = ConcurrentHashMap<Row, List<Release>>()

    /** [forceRefresh] asks again; what was there before stays when that fails. */
    suspend fun row(row: Row, forceRefresh: Boolean = false): List<Release> = kept[row]?.takeUnless { forceRefresh }
        ?: public(row, forceRefresh)?.takeIf { it.isNotEmpty() }?.also { kept[row] = it }
        ?: kept[row].orEmpty()

    private suspend fun public(row: Row, forceRefresh: Boolean): List<Release>? = quietly {
        val places = PublicReleases(cinema.fetcher(forceRefresh))
        when (row) {
            Row.TopFilms -> places.films(COUNTRY)
            Row.TopHindi -> places.films(COUNTRY, PublicReleases.Bollywood)
            Row.SeriesHindi -> places.series("Hindi", LocalDate.now())
            Row.SeriesEnglish -> places.series("English", LocalDate.now())
        }
    }

    /** Loads full cast/details directly from the owning public provider (no TMDB). */
    suspend fun details(release: Release): Release? =
        quietly { PublicReleases(cinema.fetcher(false)).details(release) } ?: release

    /** Series by name that aren't played here, with who has them and what there is of them. Empty when it can't be asked. */
    suspend fun search(words: String): List<Release> = quietly { PublicReleases(cinema.fetcher(false)).search(words) }.orEmpty()

    private suspend fun <T> quietly(block: suspend () -> T?): T? = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("Cinema").d(e, "no public releases for row")
            null
        }
    }

    private companion object {
        const val COUNTRY = "in"
    }
}
