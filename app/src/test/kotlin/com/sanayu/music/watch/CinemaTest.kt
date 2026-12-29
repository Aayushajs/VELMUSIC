package com.sanayu.music.watch

import com.sanayu.music.cinema.Episode
import com.sanayu.music.cinema.Refused
import com.sanayu.music.cinema.Title
import com.sanayu.music.cinema.TitleDetails
import com.sanayu.music.cinema.VideoFile
import com.sanayu.music.db.entities.CinemaProgress
import com.sanayu.music.ui.liquid.watch.nextOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

class CinemaTest {
    private val file = VideoFile("a.mp4", "https://archive.org/download/x/a.mp4")
    private val series = TitleDetails(Title("x", "X"), episodes = listOf("1", "2", "3").map { Episode(it, "Part $it", files = listOf(file)) } + Episode("4", "Lost"))

    private fun seen(key: String, finished: Boolean, at: Long) = key to CinemaProgress("x", key, 1, 2, finished, at)

    @Test
    fun `a film is over once only the credits are left`() {
        assertTrue(CinemaRepository.isFinished(5_350_000, 5_400_000))
        assertTrue(CinemaRepository.isFinished(96, 100))
        assertFalse(CinemaRepository.isFinished(3_000_000, 5_400_000))
        // A short one isn't over a minute before its end.
        assertFalse(CinemaRepository.isFinished(60_000, 100_000))
        assertFalse(CinemaRepository.isFinished(5, 0))
    }

    @Test
    fun `goes on with what was left, or with the one after`() {
        assertEquals("1", nextOf(series, emptyMap())?.key)
        assertEquals("2", nextOf(series, mapOf(seen("1", true, 1), seen("2", false, 2)))?.key)
        assertEquals("3", nextOf(series, mapOf(seen("2", true, 5)))?.key)
        // The last that can be played is done: from the beginning again.
        assertEquals("1", nextOf(series, mapOf(seen("3", true, 5)))?.key)
        assertEquals(null, nextOf(TitleDetails(Title("y", "Y")), emptyMap()))
    }

    @Test
    fun `a download's name can't leave its folder and differs by file`() {
        val bad = VideoFile("../../evil/name.mp4/..", "https://archive.org/x")
        val path = CinemaDownloads.pathOf("x", series.episodes[0], bad)
        assertTrue(path, path.matches(Regex("x/[0-9a-f]{16}\\.[a-z0-9]+")))
        assertNotEquals(CinemaDownloads.pathOf("x", series.episodes[0], file), CinemaDownloads.pathOf("x", series.episodes[1], file))
    }

    @Test
    fun `search suggestions deduplicate history and catalogue titles`() {
        val suggestions = CinemaRepository.suggest(
            query = "sin",
            history = listOf("Sintel", "sinbad", "SIN"),
            knownTitles = listOf("Sintel", "Singin' in the Rain"),
            limit = 5,
        )
        assertEquals(listOf("Sintel", "sinbad", "Singin' in the Rain"), suggestions)
    }

    @Test
    fun `exponential retry delay stays bounded`() {
        assertEquals(400L, CinemaRepository.retryDelayMs(0))
        assertEquals(800L, CinemaRepository.retryDelayMs(1))
        assertEquals(1_600L, CinemaRepository.retryDelayMs(2))
        assertEquals(8_000L, CinemaRepository.retryDelayMs(10))
    }

    @Test
    fun `asking again never makes a page wait for minutes`() {
        fun after(error: IOException, attempt: Int = 0, spent: Long = 0) = CinemaRepository.waitAfter(error, attempt, spent)
        assertEquals(400L, after(IOException("reset")))
        assertEquals(null, after(IOException("reset"), attempt = 2))
        assertEquals(null, after(IOException("reset"), spent = 9_900))
        // A line that let one attempt time out would do the same to the next.
        assertEquals(null, after(SocketTimeoutException("slow")))
        assertEquals(null, after(InterruptedIOException("timeout")))
        assertEquals(null, after(Refused(404)))
        assertEquals(null, after(Refused(403)))
        assertEquals(400L, after(Refused(503)))
        assertEquals(3_000L, after(Refused(429, 3)))
        // Told to come back later than anyone waits: not sooner, then, but not at all.
        assertEquals(null, after(Refused(429, 60)))
    }

    @Test
    fun `tries again as often as it may and then tells why`() = runBlocking {
        var tries = 0
        assertEquals("answer", CinemaRepository.retrying(clock = { 0 }) { if (++tries < 3) throw Refused(503) else "answer" })
        assertEquals(3, tries)
        tries = 0
        val error = runCatching { CinemaRepository.retrying<String>(clock = { 0 }) { tries++; throw Refused(404) } }.exceptionOrNull()
        assertEquals(404, (error as Refused).code)
        assertEquals(1, tries)
    }

    @Test
    fun `a hotspot's login page isn't kept as an answer`() {
        assertTrue(CinemaRepository.isAnswer("{\"response\":{}}"))
        assertTrue(CinemaRepository.isAnswer("<?xml version=\"1.0\"?><feed></feed>"))
        assertFalse(CinemaRepository.isAnswer(" \n<!DOCTYPE html><html>Log in</html>"))
        assertFalse(CinemaRepository.isAnswer("<html>"))
        assertFalse(CinemaRepository.isAnswer("  "))
    }

    @Test
    fun `one that stops waiting doesn't take the answer from the others`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val requests = SharedRequests<String>(scope)
        val answer = CompletableDeferred<String>()
        var asked = 0
        val ask: suspend () -> String = { asked++; answer.await() }
        val first = launch(start = CoroutineStart.UNDISPATCHED) { requests.get("a", ask) }
        val second = async(start = CoroutineStart.UNDISPATCHED) { requests.get("a", ask) }
        first.cancelAndJoin()
        answer.complete("text")
        assertEquals("text", withTimeout(5_000) { second.await() })
        assertEquals(1, asked)
        scope.cancel()
    }

    @Test
    fun `work stops when nobody waits for it, and a failure isn't remembered`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val requests = SharedRequests<String>(scope)
        val stopped = CompletableDeferred<Unit>()
        val begun = CompletableDeferred<Unit>()
        val only = launch(start = CoroutineStart.UNDISPATCHED) { requests.get("a") { try { begun.complete(Unit); awaitCancellation() } finally { stopped.complete(Unit) } } }
        begun.await()
        only.cancelAndJoin()
        withTimeout(5_000) { stopped.await() }
        assertTrue(runCatching { requests.get("a") { throw IOException("down") } }.exceptionOrNull() is IOException)
        assertEquals("up", requests.get("a") { "up" })
        scope.cancel()
    }

    private fun row(key: String, at: Long, finished: Boolean = false, position: Long = 1_200_000) = CinemaProgress("x", key, position, 2_400_000, finished, at)

    private fun goesOnWith(known: List<CinemaProgress>, change: CinemaProgress?) =
        nextOf(series, (known.filterNot { it.episodeKey == change?.episodeKey } + listOfNotNull(change)).associateBy { it.episodeKey })?.key

    @Test
    fun `marking an old episode doesn't lose the one somebody is in`() {
        val known = listOf(row("2", at = 50))
        val one = CinemaRepository.marked(series, series.episodes[0], true, known, now = 100)!!
        assertTrue(one.finished)
        assertEquals("2", goesOnWith(known, one))
        // Nor does marking a later one, while there is one in the middle.
        val three = CinemaRepository.marked(series, series.episodes[2], true, known + one, now = 101)!!
        assertEquals("2", goesOnWith(known + one, three))
        assertEquals("no two at the same moment", 3, listOf(known[0], one, three).map { it.watchedAt }.distinct().size)
    }

    @Test
    fun `marking episodes as seen goes on after the furthest`() {
        val one = CinemaRepository.marked(series, series.episodes[0], true, emptyList(), now = 100)!!
        assertEquals("2", goesOnWith(emptyList(), one))
        val two = CinemaRepository.marked(series, series.episodes[1], true, listOf(one), now = 101)!!
        assertEquals("3", goesOnWith(listOf(one), two))
        // The one that is on, marked as done.
        assertEquals("3", goesOnWith(listOf(row("2", 50)), CinemaRepository.marked(series, series.episodes[1], true, listOf(row("2", 50)), now = 100)))
    }

    @Test
    fun `unmarking brings back the place in the middle`() {
        val half = row("2", at = 50)
        val seen = CinemaRepository.marked(series, series.episodes[1], true, listOf(half), now = 100)!!
        assertEquals(half, CinemaRepository.marked(series, series.episodes[1], false, listOf(seen), now = 101))
        assertEquals(null, CinemaRepository.marked(series, series.episodes[1], false, listOf(row("2", 50, finished = true, position = 2_400_000)), now = 101))
        assertEquals(null, CinemaRepository.marked(series, series.episodes[1], false, emptyList(), now = 101))
    }

    @Test
    fun `previous and seasons helpers maintain episode identity`() {
        val multi = TitleDetails(
            Title("s", "Series"),
            episodes = listOf(
                Episode("s1e1", "Pilot", season = 1, number = 1, files = listOf(file)),
                Episode("s1e2", "Two", season = 1, number = 2, files = listOf(file)),
                Episode("s2e1", "Return", season = 2, number = 1, files = listOf(file)),
            ),
        )
        assertEquals(listOf(1, 2), multi.seasons())
        assertEquals(null, multi.previous(multi.episodes[0]))
        assertEquals("s1e1", multi.previous(multi.episodes[1])?.key)
        assertEquals("s2e1", multi.after(multi.episodes[1])?.key)
    }

    @Test
    fun `a film on Wikimedia keeps its name in a room and on the phone`() {
        val episode = com.sanayu.music.cinema.Episode("Q858681", "Awaara", files = listOf(com.sanayu.music.cinema.VideoFile("480p.vp9.webm", "https://upload.wikimedia.org/a.webm")))
        val film = com.sanayu.music.cinema.TitleDetails(com.sanayu.music.cinema.Title("wm:Q858681", "Awaara"), episodes = listOf(episode))
        val media = film.media(episode)
        assertEquals("wikimedia" to "Q858681", media.kind to media.id)
        assertEquals("wm:Q858681", media.titleId)
        val path = CinemaDownloads.pathOf(film.title.id, episode, episode.files.single())
        assertEquals(true, path.startsWith("wm_Q858681/") && path.endsWith(".webm"))
    }
}
