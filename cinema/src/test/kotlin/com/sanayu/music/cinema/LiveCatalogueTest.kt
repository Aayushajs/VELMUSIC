package com.sanayu.music.cinema

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.URI

/** Asks the real Archive. Run with `CINEMA_LIVE=1`. */
class LiveCatalogueTest {
    private val catalogue = ArchiveCatalogue { URI(it).toURL().openStream().use { s -> s.readBytes().decodeToString() } }

    private fun <T> now(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
        return result!!.getOrThrow()
    }

    @Test
    fun `every shelf has something to watch`() {
        assumeTrue(System.getenv("CINEMA_LIVE") == "1")
        Shelf.entries.forEach { shelf ->
            val titles = now { catalogue.shelf(shelf) }
            println("$shelf: ${titles.size} ${titles.take(5).map { it.name }}")
            assertTrue("$shelf is empty", titles.size >= 5)
        }
        val series = now { catalogue.details("theloneranger_201705") }!!
        println(series.episodes.take(3))
        assertTrue(series.isSeries)
        val found = now { catalogue.search("girl friday") }
        assertTrue(found.any { it.id == "his_girl_friday" })
        println(now { catalogue.similar(found.first { it.id == "his_girl_friday" }) }.take(5).map { it.name })
        listOf("his_girl_friday", "Sintel", "superman_1941").forEach { id -> println(id + " " + now { catalogue.details(id) }!!.episodes.map { e -> e.key + e.files.map { it.quality.label + " " + it.bytes / 1_000_000 + "MB" } }.take(4)) }
    }
}
