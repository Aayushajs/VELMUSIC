package com.sanayu.music.studio

import android.content.Context
import androidx.annotation.StringRes
import com.sanayu.music.R
import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.TogetherServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** What a status is about. [id] is its name in the built-in lines and on the server. */
internal enum class Topic(val id: String, @param:StringRes val label: Int) {
    Morning("morning", R.string.studio_morning),
    Night("night", R.string.studio_night),
    Suvichar("suvichar", R.string.studio_suvichar),
    Shayari("shayari", R.string.studio_shayari),
    Travel("travel", R.string.studio_travel),
    Love("love", R.string.studio_love),
    Festival("festival", R.string.studio_festival),
    Birthday("birthday", R.string.studio_birthday),
    Attitude("attitude", R.string.studio_attitude),
    Friends("friends", R.string.studio_friends),
}

internal enum class LineLanguage(val id: String, @param:StringRes val label: Int) {
    Hindi("hi", R.string.studio_hindi),
    Roman("ro", R.string.studio_roman),
    English("en", R.string.studio_english),
}

/** What someone is likely to wish at this [hour]. */
internal fun topicAt(hour: Int): Topic = when (hour) {
    in 4..11 -> Topic.Morning
    in 20..23, in 0..3 -> Topic.Night
    else -> Topic.Suvichar
}

/** The line after [current], going round; the first when [current] isn't one of them. */
internal fun nextLine(lines: List<String>, current: String): String =
    if (lines.isEmpty()) current else lines[(lines.indexOf(current) + 1) % lines.size]

private val FestivalWords = listOf(
    "christmas|क्रिसमस" to { d: LocalDate -> d.monthValue == 12 && d.dayOfMonth <= 25 },
    "new year|नव वर्ष" to { d: LocalDate -> (d.monthValue == 12 && d.dayOfMonth > 25) || (d.monthValue == 1 && d.dayOfMonth <= 10) },
    "holi\\b|होली" to { d: LocalDate -> d.monthValue == 3 },
    "diwali|दीपावली" to { d: LocalDate -> d.monthValue == 10 || d.monthValue == 11 },
).map { (words, near) -> Regex(words, RegexOption.IGNORE_CASE) to near }

/** The festival that is near comes first; the rest keep their order. */
internal fun inSeason(lines: List<String>, day: LocalDate): List<String> {
    val word = FestivalWords.firstOrNull { (_, near) -> near(day) }?.first ?: return lines
    return lines.sortedByDescending { it.contains(word) }
}

internal typealias LineBook = Map<String, Map<String, List<String>>>

internal fun LineBook.lines(topic: Topic, language: LineLanguage, day: LocalDate = LocalDate.now()): List<String> {
    val lines = this[topic.id]?.get(language.id).orEmpty()
    return if (topic == Topic.Festival) inSeason(lines, day) else lines
}

@Serializable
private data class FreshLines(val lines: List<String> = emptyList())

/** Lines that ship with the app, and new ones from the server when there is a connection. */
internal object StudioLines {
    private val http: OkHttpClient by lazy {
        com.music.innertube.SharedHttp.client.newBuilder().callTimeout(25, TimeUnit.SECONDS).build()
    }
    private val fresh = java.util.concurrent.ConcurrentHashMap<Pair<Topic, LineLanguage>, List<String>>()

    suspend fun builtIn(context: Context): LineBook = withContext(Dispatchers.IO) {
        parse(context.assets.open("studio_lines.json").use { it.readBytes().decodeToString() })
    }

    fun parse(json: String): LineBook = TogetherJson.decodeFromString(json)

    /** Empty when there is nothing new: the built-in lines are enough on their own. */
    suspend fun fresh(context: Context, topic: Topic, language: LineLanguage): List<String> {
        fresh[topic to language]?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val base = TogetherServer.base(context) ?: return@withContext emptyList()
                val request = Request.Builder().url("${base.trimEnd('/')}/v1/lines?topic=${topic.id}&lang=${language.id}").build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use emptyList()
                    TogetherJson.decodeFromString(FreshLines.serializer(), response.body?.string().orEmpty()).lines
                }.also { if (it.isNotEmpty()) fresh[topic to language] = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.d(e, "No new lines")
                emptyList()
            }
        }
    }
}
