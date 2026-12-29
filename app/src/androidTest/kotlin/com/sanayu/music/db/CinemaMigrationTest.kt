package com.sanayu.music.db

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sanayu.music.db.entities.CinemaDownload
import com.sanayu.music.db.entities.CinemaProgress
import com.sanayu.music.db.entities.CinemaSearchEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** From version 48, before favorites and the search history. Room itself compares what comes out with its entities when it opens. */
@RunWith(AndroidJUnit4::class)
class CinemaMigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "cinema-migration-test.db"
    private val file: File get() = context.getDatabasePath(name)
    private var database: InternalDatabase? = null

    @Before
    fun clean() {
        context.deleteDatabase(name)
    }

    @After
    fun close() {
        database?.close()
        context.deleteDatabase(name)
    }

    private fun createVersion48(vararg rows: String) {
        file.parentFile?.mkdirs()
        val schema = InstrumentationRegistry.getInstrumentation().context.assets.open("schema48.sql").bufferedReader().readLines()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            (schema.filter { it.isNotBlank() } + rows).forEach(db::execSQL)
            db.version = 48
        }
    }

    private fun open(): InternalDatabase = Room.databaseBuilder(context, InternalDatabase::class.java, name)
        .addMigrations(*allMigrations())
        .allowMainThreadQueries()
        .build()
        .also { database = it }

    private val filled = arrayOf(
        "INSERT INTO cinema_title (id, name, details, savedAt) VALUES ('film', 'Film', '{}', 7), ('other', 'Other', '{}', NULL)",
        "INSERT INTO cinema_progress (titleId, episodeKey, positionMs, durationMs, finished, watchedAt) VALUES ('film', 'a', 9000, 9000, 1, 10), ('film', 'b', 2000, 9000, 0, 11)",
        "INSERT INTO cinema_download (titleId, episodeKey, titleName, episodeName, url, quality, path, bytes, doneBytes, state, addedAt) VALUES ('film', 'a', 'Film', 'A', 'https://archive.org/a.mp4', '480p', 'film/a.mp4', 900, 400, 'paused', 5)",
    )

    @Test
    fun anEmptyDatabaseOpens() {
        createVersion48()
        val db = open()
        runBlocking {
            assertTrue(db.cinemaDao.favorites().first().isEmpty())
            assertTrue(db.cinemaDao.searchHistory().first().isEmpty())
        }
        assertEquals(49, db.openHelper.readableDatabase.version)
        db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'index' AND name = 'index_cinema_search_history_searchedAt'").use { assertEquals(1, it.count) }
    }

    @Test
    fun whatWasThereStaysAlsoAfterOpeningAgain() {
        createVersion48(*filled)
        repeat(2) {
            val db = open()
            val dao = db.cinemaDao
            runBlocking {
                val film = dao.title("film")!!
                assertEquals(7L, film.savedAt)
                assertNull(film.favoriteAt)
                assertEquals(listOf("film"), dao.watchlist().first().map { it.id })
                assertEquals(CinemaProgress("film", "b", 2_000, 9_000, false, 11), dao.progressOf("film", "b"))
                assertEquals(true, dao.progressOf("film", "a")?.finished)
                assertEquals("b", dao.watched().first().single().episodeKey)
                val download = dao.download("film", "a")!!
                assertEquals(CinemaDownload.PAUSED, download.state)
                assertEquals(400L, download.doneBytes)
            }
            db.close()
            database = null
        }
    }

    @Test
    fun favoritesAndTheWatchlistDontTouchEachOther() {
        createVersion48(*filled)
        val dao = open().cinemaDao
        runBlocking {
            assertTrue(dao.toggleFavorite("film", "Film", "{}", 20))
            assertTrue(dao.toggleSaved("other", "Other", "{}", 21))
            // Newer details take it off neither list.
            dao.keep("film", "Film, restored", "{}")
            val film = dao.title("film")!!
            assertEquals(20L to 7L, film.favoriteAt to film.savedAt)
            assertFalse(dao.toggleFavorite("film", "Film", "{}", 22))
            assertEquals(7L, dao.title("film")?.savedAt)
            assertEquals(listOf("other", "film"), dao.watchlist().first().map { it.id })
        }
    }

    @Test
    fun searchesAreRememberedOnceAndNotForever() {
        createVersion48()
        val dao = open().cinemaDao
        runBlocking {
            dao.recordSearch(CinemaSearchEntry("sintel", 1))
            dao.recordSearch(CinemaSearchEntry("Charade", 2))
            dao.recordSearch(CinemaSearchEntry("Sintel", 3))
            assertEquals(listOf("Sintel", "Charade"), dao.searchHistory().first().map { it.query })
            dao.deleteSearch("Charade")
            assertEquals(listOf("Sintel"), dao.searchHistory().first().map { it.query })
            repeat(40) { dao.recordSearch(CinemaSearchEntry("film $it", 10L + it)) }
            database!!.openHelper.readableDatabase.query("SELECT COUNT(*) FROM cinema_search_history").use { it.moveToFirst(); assertEquals(30, it.getInt(0)) }
            dao.clearSearchHistory()
            assertTrue(dao.searchHistory().first().isEmpty())
        }
    }
}
