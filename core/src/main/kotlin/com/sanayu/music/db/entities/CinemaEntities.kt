package com.sanayu.music.db.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** A film or series this person saved, favorited, started or downloaded. [details] is all that is known about it, to show it offline. */
@Entity(tableName = "cinema_title")
data class CinemaTitle(
    @PrimaryKey val id: String,
    val name: String,
    val details: String,
    /** When it went onto the watchlist; null while it isn't there. */
    val savedAt: Long? = null,
    /** When it was marked as a favorite; null while it isn't favorited. */
    val favoriteAt: Long? = null,
)

/** A cinema search query persisted for search history and suggestions. */
@Entity(tableName = "cinema_search_history", indices = [Index("searchedAt")])
data class CinemaSearchEntry(
    @PrimaryKey val query: String,
    val searchedAt: Long,
)

/** How far one episode has been watched. */
@Entity(tableName = "cinema_progress", primaryKeys = ["titleId", "episodeKey"], indices = [Index("watchedAt")])
data class CinemaProgress(
    val titleId: String,
    val episodeKey: String,
    val positionMs: Long,
    val durationMs: Long,
    val finished: Boolean,
    val watchedAt: Long,
)

/** A title with the episode of it that was watched last. */
data class CinemaWatched(
    val titleId: String,
    val name: String,
    val details: String,
    val episodeKey: String,
    val positionMs: Long,
    val durationMs: Long,
    val finished: Boolean,
    val watchedAt: Long,
)

@Entity(tableName = "cinema_download", primaryKeys = ["titleId", "episodeKey"])
data class CinemaDownload(
    val titleId: String,
    val episodeKey: String,
    val titleName: String,
    val episodeName: String,
    val url: String,
    val quality: String,
    /** Under the app's own film folder. */
    val path: String,
    val bytes: Long,
    val doneBytes: Long = 0,
    val md5: String? = null,
    val state: String = QUEUED,
    /** Why it [FAILED]: one of the names below. */
    val problem: String? = null,
    val addedAt: Long,
) {
    companion object {
        const val QUEUED = "queued"
        const val RUNNING = "running"
        const val PAUSED = "paused"
        const val DONE = "done"
        const val FAILED = "failed"

        const val NO_SPACE = "space"
        const val NO_NETWORK = "network"
        const val DAMAGED = "damaged"
        const val GONE = "gone"
    }
}
