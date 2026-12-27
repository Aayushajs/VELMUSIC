package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class PublicReleasesTest {
    private class Net(private val answer: (String) -> String?) : Fetch {
        val asked = mutableListOf<String>()
        override suspend fun one(address: String): String { asked += address; return answer(address) ?: throw IOException("Away") }
        override suspend fun all(addresses: List<String>) = addresses.map { runCatching { one(it) }.getOrNull() }
    }

    private val chart = """{"feed":{"entry":[
      {"im:name":{"label":"The Odyssey (2026)"},
       "im:image":[{"label":"https://is1-ssl.mzstatic.com/a.jpg/40x60bb.png"},{"label":"https://is1-ssl.mzstatic.com/a.jpg/115x170bb.png"}],
       "summary":{"label":"A mythic epic."},"im:rentalPrice":{"label":"₹ 150"},"im:price":{"label":"₹ 690"},
       "link":[{"attributes":{"rel":"alternate","href":"https://itunes.apple.com/in/movie/the-odyssey-2026/id6822007631?uo=2"}},{"attributes":{"rel":"enclosure","href":"https://video-ssl.itunes.apple.com/p.m4v"}}],
       "id":{"label":"https://itunes.apple.com/in/movie/the-odyssey-2026/id6822007631?uo=2","attributes":{"im:id":"6822007631"}},
       "category":{"attributes":{"label":"Action & Adventure"}},"im:releaseDate":{"label":"2026-07-17T00:00:00-07:00"}},
      {"im:name":{"label":"Elsewhere"},"id":{"label":"https://example.com/1","attributes":{"im:id":"1"}}},
      {"im:name":{"label":"No number"},"id":{"label":"https://itunes.apple.com/x"}}]}}"""

    @Test
    fun `the chart of films to rent or buy needs no key`() {
        val net = Net { chart }
        val film = now { PublicReleases(net).films("in") }.single()
        assertEquals("https://itunes.apple.com/in/rss/topmovies/limit=50/json", net.asked.single())
        assertEquals("The Odyssey", film.title)
        assertEquals("2026-07-17", film.released)
        assertEquals("https://is1-ssl.mzstatic.com/a.jpg/342x513bb.jpg", film.poster)
        assertEquals(listOf("Action & Adventure"), film.genres)
        assertEquals(listOf(Release.Service("Apple TV", how = "rent"), Release.Service("Apple TV", how = "buy")), film.where)
        assertEquals("https://itunes.apple.com/in/movie/the-odyssey-2026/id6822007631?uo=2", film.link)
        assertEquals(Release.Facts.Apple, film.facts)
    }

    @Test
    fun `one film alone is still a chart`() {
        val alone = """{"feed":{"entry":{"im:name":{"label":"Dune"},"id":{"label":"https://itunes.apple.com/in/movie/dune/id2","attributes":{"im:id":"2"}}}}}"""
        assertEquals("Dune", now { PublicReleases(Net { alone }).films("in") }.single().title)
        assertTrue(now { PublicReleases(Net { """{"feed":{}}""" }).films("in") }.isEmpty())
    }

    private fun show(id: Int, name: String, language: String?, premiered: String?, weight: Int, type: String = "Scripted") =
        """{"id":1,"_embedded":{"show":{"id":$id,"url":"https://www.tvmaze.com/shows/$id/x","name":"$name","type":"$type","language":${language?.let { "\"$it\"" }},"genres":["Drama"],"averageRuntime":50,"premiered":${premiered?.let { "\"$it\"" }},"weight":$weight,"rating":{"average":8.5},"webChannel":{"name":"HBO Max"},"image":{"medium":"https://static.tvmaze.com/$id.jpg"},"summary":"<p>About &amp; more</p>"}}}"""

    private val today = LocalDate.of(2026, 12, 27)

    @Test
    fun `new series are those of a language that began within a year, the best known first`() {
        val net = Net { address ->
            when {
                address.endsWith("2026-12-27") -> "[" + show(1, "New", "English", "2026-12-25", 90) + "," + show(2, "Old", "English", "1985-02-19", 100) + "]"
                address.endsWith("2026-12-26") -> null
                address.endsWith("2026-12-25") -> "[" + listOf(show(1, "New", "English", "2026-12-25", 90), show(3, "Newest", "English", "2026-11-01", 99), show(4, "Hindi", "Hindi", "2026-11-01", 99), show(5, "Unknown", null, null, 99), show(6, "Chat", "English", "2026-11-01", 99, "Talk Show")).joinToString() + "]"
                else -> "[]"
            }
        }
        val series = now { PublicReleases(net).series("English", today) }
        assertEquals(listOf("Newest", "New"), series.map { it.title })
        assertEquals(7, net.asked.size)
        val one = series[0]
        assertEquals("tv", one.kind)
        assertEquals("About & more", one.about)
        assertEquals(8.5, one.rating!!, 0.0)
        assertEquals("HBO Max", one.where.single().name)
        assertEquals("https://www.tvmaze.com/shows/3/x", one.link)
        assertEquals(Release.Facts.TvMaze, one.facts)
    }

    @Test
    fun `nothing reachable is a failure`() {
        assertTrue(runCatching { now { PublicReleases(Net { null }).series("English", today) } }.exceptionOrNull() is IOException)
        assertTrue(runCatching { now { PublicReleases(Net { null }).films("in") } }.exceptionOrNull() is IOException)
    }

    @Test
    fun `a series tells who is in it`() {
        val net = Net { """{"_embedded":{"cast":[{"person":{"name":"Rainn Wilson"}},{"person":{"name":"John Krasinski"}},{"person":{"name":"Rainn Wilson"}}]}}""" }
        val release = Release("tv", 526, "The Office", facts = Release.Facts.TvMaze)
        assertEquals(listOf("Rainn Wilson", "John Krasinski"), now { PublicReleases(net).details(release) }.cast)
        assertEquals("https://api.tvmaze.com/shows/526?embed[]=cast&embed[]=episodes", net.asked.single())
        // What the chart said is all there is.
        val film = release.copy(facts = Release.Facts.Apple)
        assertEquals(film, now { PublicReleases(net).details(film) })
    }
}
