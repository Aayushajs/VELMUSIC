package com.sanayu.music.cinema

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Asks the real sources. Run with `CINEMA_LIVE=1`. */
class LiveCatalogueTest {
    private object Net : Fetch {
        private val threads = Executors.newFixedThreadPool(8) { Thread(it).apply { isDaemon = true } }

        private fun get(address: String): String {
            val call = URI(address).toURL().openConnection() as HttpURLConnection
            call.connectTimeout = 15_000
            call.readTimeout = 25_000
            if (call.responseCode != 200) throw Refused(call.responseCode)
            return call.inputStream.use { it.readBytes().decodeToString() }
        }

        override suspend fun one(address: String) = get(address)

        override suspend fun all(addresses: List<String>) = threads.invokeAll(addresses.map { Callable { runCatching { get(it) }.getOrNull() } }).map { it.get() }
    }

    private val films = Films(Net)

    @Test
    fun `every shelf has something to watch`() {
        assumeTrue(System.getenv("CINEMA_LIVE") == "1")
        val empty = Shelf.entries.filter { shelf ->
            val titles = runCatching { now { films.shelf(shelf) } }.getOrElse { println("$shelf: $it"); emptyList() }
            println("$shelf: ${titles.size} ${titles.take(12).map { it.name + (it.year?.let { y -> " ($y)" } ?: "") }}")
            titles.size < 5
        }
        assertTrue("Empty: $empty", empty.isEmpty())
    }

    @Test
    fun `titles open`() {
        assumeTrue(System.getenv("CINEMA_LIVE") == "1")
        listOf("his_girl_friday", "Sintel").forEach { id -> println(id + " " + now { films.details(id) }!!.episodes.map { e -> e.key + e.files.map { it.quality.label + " " + it.bytes / 1_000_000 + "MB" } }.take(4)) }
        listOf(Shelf.NewSouth, Shelf.Hollywood).forEach { shelf -> println(now { films.details(now { films.shelf(shelf) }.first().id) }!!.let { it.title to it.episodes }) }
        now { films.shelf(Shelf.Shows) }.forEach { show -> println(show.name + ": " + now { films.details(show.id) }!!.episodes.take(4).map { "${it.season}/${it.number} ${it.name}" }) }
        println("golmaal: " + now { films.search("golmaal") }.map { it.name to it.by })
    }
}
