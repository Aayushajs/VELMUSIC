package com.sanayu.music.together

import com.sanayu.music.models.MediaMetadata
import kotlinx.serialization.Serializable

/*
 * The room as the Together server describes it (server/together/PROTOCOL.md). Field names
 * match the wire so these decode directly.
 */

@Serializable
data class TogetherTrack(
    val id: String,
    val title: String,
    val artist: String = "",
    val durationMs: Long = 0,
    val album: String? = null,
    val thumbnail: String? = null,
    val artistId: String? = null,
    val explicit: Boolean = false,
    /** A file on the host's phone: nobody else can play it. */
    val local: Boolean = false,
)

@Serializable
data class TogetherPerson(val id: String? = null, val name: String)

@Serializable
data class TogetherMember(
    val id: String,
    val name: String,
    val mode: String = MODE_PHONE,
    val connected: Boolean = true,
    val joinedAt: Long = 0,
    /** The time of the last message that reached their phone, and of the last they read. */
    val got: Long = 0,
    val seen: Long = 0,
    /** Their drawn face, if they made one. */
    val avatar: String? = null,
)

@Serializable
data class TogetherSettings(
    /** "ask": the host lets people in. "open": anyone with the code walks in. */
    val approval: String = "ask",
    val guestsCanAdd: Boolean = true,
    val guestsCanControl: Boolean = false,
    val votesReorder: Boolean = true,
)

@Serializable
data class TogetherPlayback(
    val track: TogetherTrack? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    /** The position at server time [at]; while playing it advances at [rate] from there. */
    val positionMs: Long = 0,
    val at: Long = 0,
    val rate: Float = 1f,
)

@Serializable
data class TogetherQueueItem(
    val uid: String,
    val track: TogetherTrack,
    val addedBy: TogetherPerson? = null,
    /** Added by a guest and not yet in the host's player. */
    val pending: Boolean = false,
)

@Serializable
data class TogetherSkip(
    val trackId: String? = null,
    val voters: List<String> = emptyList(),
    val needed: Int = 2,
)

@Serializable
data class TogetherReply(val id: String = "", val name: String = "", val text: String = "")

@Serializable
data class TogetherChatMessage(
    val id: String,
    val from: TogetherPerson,
    val text: String,
    val at: Long,
    val replyTo: TogetherReply? = null,
    /** Made up by the phone that wrote it, so sending it again doesn't say it twice. */
    val key: String? = null,
    val kind: String = KIND_TEXT,
    val track: TogetherTrack? = null,
    /** [track] was found by listening with the scanner. */
    val scan: Boolean = false,
    /** Who reacted, and how: member id to emoji. */
    val reactions: Map<String, String> = emptyMap(),
    val deleted: Boolean = false,
) {
    /** Written here, and not on the server yet. */
    val pending: Boolean get() = id.isEmpty()

    companion object {
        const val KIND_TEXT = "text"
        const val KIND_STICKER = "sticker"
        const val KIND_SONG = "song"
    }
}

@Serializable
data class TogetherRequest(val id: String, val name: String)

/** What a room watches: an episode of an Internet Archive title, a video on YouTube, or a file told by its fingerprint. */
@Serializable
data class WatchMedia(
    val kind: String,
    val id: String,
    val title: String,
    val episode: String = "",
    val name: String? = null,
    val poster: String? = null,
    val durationMs: Long = 0,
) {
    fun sameAs(other: WatchMedia) = kind == other.kind && id == other.id && episode == other.episode

    companion object {
        const val ARCHIVE = "archive"
        const val FILE = "file"
        const val YOUTUBE = "youtube"
        /** A film on Wikimedia Commons, by its number on Wikidata. */
        const val WIKIMEDIA = "wikimedia"
        /** One of Blender's open movies, by its short id on their PeerTube server. */
        const val BLENDER = "blender"
    }
}

/** Where the film is: at [positionMs] at server time [at], and moving on from there while [playing]. */
@Serializable
data class TogetherWatch(
    val media: WatchMedia,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val at: Long = 0,
    val rate: Float = 1f,
    val hostId: String? = null,
    val startedBy: String? = null,
    val seq: Long = 0,
)

@Serializable
data class TogetherWatcher(val id: String, val name: String, val buffering: Boolean = false)

@Serializable
data class TogetherRoom(
    val code: String,
    val hostId: String? = null,
    /** Who made the room. Null from a server that doesn't say, which also can't keep a room for later. */
    val ownerId: String? = null,
    val name: String? = null,
    val theme: String? = null,
    val settings: TogetherSettings = TogetherSettings(),
    val members: List<TogetherMember> = emptyList(),
    val playback: TogetherPlayback? = null,
    val queue: List<TogetherQueueItem> = emptyList(),
    val votes: Map<String, List<String>> = emptyMap(),
    val skip: TogetherSkip = TogetherSkip(),
    val chat: List<TogetherChatMessage> = emptyList(),
    val requests: List<TogetherRequest> = emptyList(),
    /** The film that is on, and who has it open. */
    val watch: TogetherWatch? = null,
    val watchPeople: List<TogetherWatcher> = emptyList(),
    /** What it means to watch, the newest first; null from a server that keeps no lists. */
    val films: List<RoomFilm>? = null,
    val night: RoomNight? = null,
)

@Serializable
data class RoomFilm(val media: WatchMedia, val by: TogetherPerson, val at: Long = 0)

/** When the room meets for a film; [media] may still be open. */
@Serializable
data class RoomNight(val at: Long, val media: WatchMedia? = null, val by: TogetherPerson)

@Serializable
data class TogetherPreview(
    val code: String,
    val host: String? = null,
    val listeners: Int = 0,
    val approval: String = "ask",
    val playing: PreviewTrack? = null,
    val name: String? = null,
    /** When someone last wrote. */
    val lastChat: Long = 0,
    val watching: Watching? = null,
) {
    @Serializable
    data class Watching(val title: String, val poster: String? = null, val people: Int = 0)

    @Serializable
    data class PreviewTrack(val title: String, val artist: String = "", val thumbnail: String? = null)
}

@Serializable
data class TogetherCreated(val code: String, val hostKey: String, val invite: String? = null)

/** A reaction as it arrives: who sent which emoji. */
data class TogetherReaction(val emoji: String, val from: String, val mine: Boolean, val key: Long)

const val MODE_PHONE = "phone"
const val MODE_REMOTE = "remote"

/** In the room and its chat while the phone plays its owner's own music. */
const val MODE_AWAY = "away"

/** The emoji the server accepts, in the order the reaction bar shows them. */
val TogetherReactions = listOf("🔥", "❤️", "😂", "😍", "👏", "🎉", "🥹", "💃")

fun MediaMetadata.toTogetherTrack(local: Boolean = false) = TogetherTrack(
    id = id,
    title = title,
    artist = artists.joinToString { it.name },
    durationMs = duration.coerceAtLeast(0) * 1000L,
    album = album?.title,
    thumbnail = thumbnailUrl?.takeIf { it.startsWith("https://") },
    artistId = artists.firstOrNull()?.id,
    explicit = explicit,
    local = local,
)

fun TogetherTrack.toMediaMetadata(addedBy: String? = null) = MediaMetadata(
    id = id,
    title = title,
    artists = artist.split(", ").filter { it.isNotBlank() }.mapIndexed { index, name ->
        MediaMetadata.Artist(id = if (index == 0) artistId else null, name = name)
    }.ifEmpty { listOf(MediaMetadata.Artist(id = artistId, name = artist)) },
    duration = (durationMs / 1000L).toInt(),
    thumbnailUrl = thumbnail,
    album = album?.let { MediaMetadata.Album(id = "", title = it) },
    explicit = explicit,
    suggestedBy = addedBy,
)
