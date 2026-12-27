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
            call.setRequestProperty("User-Agent", "FilmCatalogueTest/1.0")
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

    /** The first bytes of a film, as the player would ask for them. */
    private fun plays(address: String): Boolean {
        val call = URI(address).toURL().openConnection() as HttpURLConnection
        call.setRequestProperty("User-Agent", "FilmCatalogueTest/1.0")
        call.setRequestProperty("Range", "bytes=0-1023")
        call.connectTimeout = 15_000
        call.readTimeout = 25_000
        val start = call.inputStream.use { it.readNBytes(4) }
        println("  ${call.responseCode} ${call.contentType} ${call.getHeaderField("Content-Range")}")
        // Every WebM file begins with these.
        return call.responseCode == 206 && start.contentEquals(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()))
    }

    @Test
    fun `Wikimedia's films open and play`() {
        assumeTrue(System.getenv("CINEMA_LIVE") == "1")
        listOf("wm:Q858681", "wm:Q151895").forEach { id ->
            val film = now { films.details(id) }!!
            val only = film.episodes.single()
            println("${film.title} by ${film.creator}: ${only.durationMs / 60_000} min, ${only.files.map { it.quality.label + " " + it.bitrate / 1000 + "k" }}, ${only.subtitles.map { it.language }}")
            assertTrue(plays(only.pick(Quality.Standard)!!.url))
        }
        println("awaara: " + now { WikimediaFilms(Net).search("awaara") }.map { it.id to it.licence })
    }

    @Test
    fun `new releases need no key`() {
        assumeTrue(System.getenv("CINEMA_LIVE") == "1")
        val places = PublicReleases(Net)
        val top = now { places.films("in") }
        println("films: ${top.size} ${top.take(3)}")
        val series = now { places.series("English", java.time.LocalDate.now()) }
        println("series: ${series.map { it.title to it.released }}")
        println("hindi: ${now { places.series("Hindi", java.time.LocalDate.now()) }.map { it.title }}")
        assertTrue(top.size > 20 && series.isNotEmpty() && top.all { it.link != null && it.poster != null })
        assertTrue(now { places.details(series.first()) }!!.link != null)
    }
}
