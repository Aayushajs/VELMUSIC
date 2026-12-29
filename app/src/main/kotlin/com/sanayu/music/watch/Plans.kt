package com.sanayu.music.watch

import android.content.Context
import com.sanayu.music.constants.TogetherDeviceIdKey
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.together.MODE_AWAY
import com.sanayu.music.together.RoomFilm
import com.sanayu.music.together.RoomLine
import com.sanayu.music.together.TogetherClock
import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.TogetherRooms
import com.sanayu.music.together.TogetherServer
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.together.TogetherSocket
import com.sanayu.music.together.WatchMedia
import com.sanayu.music.together.send
import com.sanayu.music.utils.dataStore
import com.sanayu.music.utils.get
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

// What a room means to watch: a list everyone adds to, and one evening to meet for it.

private fun json(media: WatchMedia) = TogetherJson.encodeToJsonElement(WatchMedia.serializer(), media)

fun RoomLine.addFilm(media: WatchMedia) = send("films.add") { put("media", json(media)) }
fun RoomLine.removeFilm(film: RoomFilm) = send("films.remove") { put("media", json(film.media)) }

/** [at] null calls it off. */
fun RoomLine.planNight(at: Long?, media: WatchMedia? = null) = send("night") { put("at", at); media?.let { put("media", json(it)) } }

enum class Evening { Tonight, Tomorrow, Saturday }

/** The evenings worth one tap, at nine. */
internal fun evenings(now: ZonedDateTime): List<Pair<Evening, Long>> {
    val tonight = now.with(LocalTime.of(21, 0))
    val saturday = tonight.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
    return listOf(Evening.Tonight to tonight, Evening.Tomorrow to tonight.plusDays(1), Evening.Saturday to saturday)
        // Tonight is over soon, and a Saturday that is today or tomorrow has been said already.
        .filter { (which, at) -> if (which == Evening.Saturday) saturday.toLocalDate() > now.toLocalDate().plusDays(1) else at > now.plusMinutes(30) }
        .map { (which, at) -> which to at.toInstant().toEpochMilli() }
}

/** Puts a film on the list of a room that isn't open: goes in, says it, waits for the answer and leaves again. */
class RoomErrand @Inject constructor(
    @ApplicationContext private val context: Context,
    private val session: TogetherSession,
    private val rooms: TogetherRooms,
    private val partners: PartnerRepository,
) {
    /** False when it didn't get there. */
    suspend fun addFilm(place: Place, media: WatchMedia): Boolean {
        // Open already: a second connection could take the seat of the first.
        WatchParty.current?.takeIf { it.place == place }?.let { return it.addFilm(media) }
        val music = session.state.value
        if (music.isLive && (if (place is Place.Pair) music.pairId == place.id else music.code == (place as Place.Room).code)) return session.addFilm(media)

        val saved = (place as? Place.Room)?.let { rooms.find(it.code) ?: return false }
        val pair = (place as? Place.Pair)?.let { partners.room(it.id) ?: return false }
        val base = saved?.base?.ifEmpty { null } ?: TogetherServer.base(context) ?: return false
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val socket = TogetherSocket(TogetherSocket.httpClient(), scope, TogetherClock())
        socket.hello = {
            buildJsonObject {
                put("t", "hello")
                put("v", 1)
                put("name", session.displayName)
                session.face?.let { put("avatar", it) }
                put("device", context.dataStore.get(TogetherDeviceIdKey, ""))
                put("mode", MODE_AWAY)
                if (saved != null) put("stay", true)
                saved?.token?.let { put("token", it) }
                pair?.let { put("key", it.key) }
            }
        }
        return try {
            withTimeoutOrNull(WAIT_MS) {
                // Listening before anything is said, or the answer could be missed.
                val answer = scope.async(start = CoroutineStart.UNDISPATCHED) {
                    socket.events.filterIsInstance<TogetherSocket.Event.Message>().first { event ->
                        if (event.type == "welcome" && (event.body["features"] as? JsonArray).orEmpty().any { (it as? JsonPrimitive)?.contentOrNull == "films" }) {
                            socket.send(buildJsonObject { put("t", "films.add"); put("media", json(media)) })
                            false
                        } else event.type in Answers
                    }.type
                }
                socket.open(TogetherServer.socketUrl(base, saved?.code ?: pair!!.code))
                answer.await() == "films"
            } ?: false
        } finally {
            socket.close()
            scope.cancel()
        }
    }

    private companion object {
        const val WAIT_MS = 15_000L
        /** An older server's welcome is an answer too: it knows no lists. */
        val Answers = setOf("films", "error", "denied", "waiting", "ended", "welcome")
    }
}
