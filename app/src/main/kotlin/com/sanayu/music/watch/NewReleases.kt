package com.sanayu.music.watch

import android.content.Context
import com.music.innertube.SharedHttp
import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.TogetherServer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** A film or series that is out now. It isn't played here: [where] says who has it. */
@Serializable
data class Release(
    val kind: String,
    val id: Long,
    val title: String,
    val released: String? = null,
    val about: String = "",
    val rating: Double? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val minutes: Int? = null,
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val trailer: String? = null,
    val where: List<Service> = emptyList(),
    val link: String? = null,
) {
    @Serializable
    data class Service(val name: String, val logo: String? = null, val how: String = "")
}

/**
 * What is new in cinemas and on streaming services, from the Together server, which keeps the key to TMDB.
 * A server without one has nothing to say, and the rows stay away.
 */
@Singleton
class NewReleases @Inject constructor(@ApplicationContext private val context: Context) {
    enum class Row(internal val list: String, internal val language: String, val series: Boolean = false) {
        CinemasHindi("cinemas", "hi"),
        StreamingHindi("streaming", "hi"),
        StreamingEnglish("streaming", "en"),
        SeriesHindi("series", "hi", series = true),
        SeriesEnglish("series", "en", series = true),
    }

    @Serializable
    private data class Listed(val films: List<Release> = emptyList())

    @Serializable
    private data class One(val film: Release)

    private val http by lazy { SharedHttp.client.newBuilder().callTimeout(20, TimeUnit.SECONDS).build() }
    private val kept = ConcurrentHashMap<Row, List<Release>>()

    suspend fun row(row: Row): List<Release> = kept[row]
        ?: ask("/v1/films?list=${row.list}&lang=${row.language}")?.let { TogetherJson.decodeFromString(Listed.serializer(), it).films }?.also { kept[row] = it }.orEmpty()

    /** With where it can be watched; null when that can't be asked now. */
    suspend fun details(release: Release): Release? =
        ask("/v1/films/${release.kind}/${release.id}")?.let { TogetherJson.decodeFromString(One.serializer(), it).film }

    private suspend fun ask(path: String): String? = withContext(Dispatchers.IO) {
        try {
            val base = TogetherServer.base(context) ?: return@withContext null
            http.newCall(Request.Builder().url(base.trimEnd('/') + path).build()).execute().use { if (it.isSuccessful) it.body?.string() else null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("Cinema").d(e, "no new releases")
            null
        }
    }
}
