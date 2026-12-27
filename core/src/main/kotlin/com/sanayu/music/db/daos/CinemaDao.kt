package com.sanayu.music.db.daos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.sanayu.music.db.entities.CinemaDownload
import com.sanayu.music.db.entities.CinemaProgress
import com.sanayu.music.db.entities.CinemaSearchEntry
import com.sanayu.music.db.entities.CinemaTitle
import com.sanayu.music.db.entities.CinemaWatched
import kotlinx.coroutines.flow.Flow

@Dao
interface CinemaDao {
    @Query("SELECT * FROM cinema_title WHERE id = :id")
    suspend fun title(id: String): CinemaTitle?

    @Query("SELECT savedAt IS NOT NULL FROM cinema_title WHERE id = :id")
    fun saved(id: String): Flow<Boolean?>

    @Query("SELECT * FROM cinema_title WHERE savedAt IS NOT NULL ORDER BY savedAt DESC")
    fun watchlist(): Flow<List<CinemaTitle>>

    @Query("SELECT favoriteAt IS NOT NULL FROM cinema_title WHERE id = :id")
    fun favorite(id: String): Flow<Boolean?>

    @Query("SELECT * FROM cinema_title WHERE favoriteAt IS NOT NULL ORDER BY favoriteAt DESC")
    fun favorites(): Flow<List<CinemaTitle>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(title: CinemaTitle): Long

    @Query("UPDATE cinema_title SET name = :name, details = :details WHERE id = :id")
    suspend fun setDetails(id: String, name: String, details: String)

    @Query("UPDATE cinema_title SET savedAt = :at WHERE id = :id")
    suspend fun setSaved(id: String, at: Long?)

    @Query("UPDATE cinema_title SET favoriteAt = :at WHERE id = :id")
    suspend fun setFavorite(id: String, at: Long?)

    /** Atomically flips watchlist state using the persisted row rather than a possibly stale UI flow. */
    @Transaction
    suspend fun toggleSaved(id: String, name: String, details: String, at: Long): Boolean {
        keep(id, name, details)
        val currentlySaved = title(id)?.savedAt != null
        setSaved(id, if (currentlySaved) null else at)
        return !currentlySaved
    }

    /** Atomically flips favorite state using the persisted row rather than a possibly stale UI flow. */
    @Transaction
    suspend fun toggleFavorite(id: String, name: String, details: String, at: Long): Boolean {
        keep(id, name, details)
        val currentlyFavorite = title(id)?.favoriteAt != null
        setFavorite(id, if (currentlyFavorite) null else at)
        return !currentlyFavorite
    }

    /** Keeps what is known of a title without touching whether it is saved or favorited. */
    @Transaction
    suspend fun keep(id: String, name: String, details: String) {
        if (add(CinemaTitle(id, name, details)) == -1L) setDetails(id, name, details)
    }

    @Upsert
    suspend fun setProgress(progress: CinemaProgress)

    @Query("SELECT * FROM cinema_progress WHERE titleId = :titleId")
    fun progress(titleId: String): Flow<List<CinemaProgress>>

    @Query("SELECT * FROM cinema_progress WHERE titleId = :titleId AND episodeKey = :episodeKey")
    suspend fun progressOf(titleId: String, episodeKey: String): CinemaProgress?

    /** Each title once, by the episode watched last. */
    @Query(
        "SELECT p.titleId, t.name, t.details, p.episodeKey, p.positionMs, p.durationMs, p.finished, p.watchedAt " +
            "FROM cinema_progress p JOIN cinema_title t ON t.id = p.titleId " +
            "WHERE p.watchedAt = (SELECT MAX(q.watchedAt) FROM cinema_progress q WHERE q.titleId = p.titleId) " +
            "ORDER BY p.watchedAt DESC LIMIT 40",
    )
    fun watched(): Flow<List<CinemaWatched>>

    @Query("DELETE FROM cinema_progress WHERE titleId = :titleId")
    suspend fun forgetProgress(titleId: String)

    @Query("DELETE FROM cinema_progress WHERE titleId = :titleId AND episodeKey = :episodeKey")
    suspend fun forgetEpisodeProgress(titleId: String, episodeKey: String)

    @Query("SELECT * FROM cinema_search_history ORDER BY searchedAt DESC LIMIT 30")
    fun searchHistory(): Flow<List<CinemaSearchEntry>>

    @Upsert
    suspend fun addSearch(entry: CinemaSearchEntry)

    @Query("DELETE FROM cinema_search_history WHERE `query` = :query COLLATE NOCASE")
    suspend fun forgetSpellings(query: String)

    @Query("DELETE FROM cinema_search_history WHERE `query` NOT IN (SELECT `query` FROM cinema_search_history ORDER BY searchedAt DESC LIMIT 30)")
    suspend fun trimSearches()

    /** Once however it is written, and no more of them than are shown. */
    @Transaction
    suspend fun recordSearch(entry: CinemaSearchEntry) {
        forgetSpellings(entry.query)
        addSearch(entry)
        trimSearches()
    }

    @Query("DELETE FROM cinema_search_history WHERE query = :query")
    suspend fun deleteSearch(query: String)

    @Query("DELETE FROM cinema_search_history")
    suspend fun clearSearchHistory()

    @Query("SELECT * FROM cinema_download ORDER BY addedAt")
    fun downloads(): Flow<List<CinemaDownload>>

    @Query("SELECT * FROM cinema_download WHERE titleId = :titleId AND episodeKey = :episodeKey")
    suspend fun download(titleId: String, episodeKey: String): CinemaDownload?

    /** What was running when the app was stopped goes on first. */
    @Query("SELECT * FROM cinema_download WHERE state IN ('running', 'queued') ORDER BY state = 'queued', addedAt LIMIT 1")
    suspend fun nextDownload(): CinemaDownload?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setDownload(download: CinemaDownload)

    @Query("UPDATE cinema_download SET state = :state, problem = :problem WHERE titleId = :titleId AND episodeKey = :episodeKey")
    suspend fun setDownloadState(titleId: String, episodeKey: String, state: String, problem: String? = null)

    /** Only while it is running: a pause pressed meanwhile stands. */
    @Query("UPDATE cinema_download SET state = :state, problem = :problem, doneBytes = :doneBytes, bytes = :bytes WHERE titleId = :titleId AND episodeKey = :episodeKey AND state = 'running'")
    suspend fun finishRunning(titleId: String, episodeKey: String, state: String, problem: String?, doneBytes: Long, bytes: Long): Int

    @Query("UPDATE cinema_download SET doneBytes = :doneBytes, bytes = :bytes WHERE titleId = :titleId AND episodeKey = :episodeKey AND state = 'running'")
    suspend fun setDownloaded(titleId: String, episodeKey: String, doneBytes: Long, bytes: Long): Int

    @Query("DELETE FROM cinema_download WHERE titleId = :titleId AND episodeKey = :episodeKey")
    suspend fun deleteDownload(titleId: String, episodeKey: String)
}
