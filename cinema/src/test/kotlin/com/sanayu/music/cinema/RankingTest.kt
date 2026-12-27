package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class RankingTest {
    private class Net(private val answer: (String) -> String?) : Fetch {
        val asked = mutableListOf<String>()
        override suspend fun one(address: String): String { asked += address; return answer(address) ?: throw java.io.IOException() }
        override suspend fun all(addresses: List<String>) = addresses.map { runCatching { one(it) }.getOrNull() }
    }

    private fun entry(id: String, title: String, views: Long, published: String, channel: Channel = Channel.Goldmines) =
        "<entry><yt:videoId>$id</yt:videoId><yt:channelId>${channel.id}</yt:channelId><title>$title</title><published>$published</published><media:statistics views=\"$views\"/></entry>"

    private val today = { Instant.parse("2026-12-27T00:00:00Z") }

    @Test
    fun `now is by views a day, ever by all views`() {
        val feed = entry("aaaaaaaaaaa", "Old Full Movie", 9_000_000, "2020-12-27T00:00:00+00:00") + entry("bbbbbbbbbbb", "New Full Movie", 500_000, "2026-12-17T00:00:00+00:00")
        val films = YouTubeFilms(Net { feed }, now = today)
        assertEquals(listOf("New", "Old"), now { films.shelf(Shelf.Trending) }.map { it.name })
        assertEquals(listOf("Old", "New"), now { films.shelf(Shelf.MostWatched) }.map { it.name })
    }

    @Test
    fun `the Archive counts the week itself`() {
        val net = Net { """{"response":{"docs":[]}}""" }
        now { ArchiveCatalogue(net::one).shelf(Shelf.ClassicsNow, 1) }
        now { ArchiveCatalogue(net::one).shelf(Shelf.Popular, 1) }
        assertEquals(listOf(true, false), net.asked.map { "sort=week+desc" in it })
    }

    private val cid = "yts:" + Show.Cid.playlist
    private fun episode(n: Int) = entry("video00000$n", "CID S2 | E$n - Case $n", 1, "2026-01-0${n}T00:00:00+00:00", Channel.Set)

    @Test
    fun `a server that has them all adds the episodes the feed leaves out`() {
        val whole = """{"videos":[{"id":"video000001","title":"CID S2 | E1 - Case 1","channel":"${Channel.Set.id}"},{"id":"video000002","title":"CID S2 | E2 - Case 2","channel":"${Channel.Set.id}"},{"id":"video000009","title":"CID E9","channel":"UCother"}]}"""
        fun numbers(feed: String?, answer: String?) = now { YouTubeFilms(Net { feed }, { answer }).details(cid) }!!.episodes.map { it.number }
        assertEquals(listOf(1, 2, 3), numbers(episode(3) + episode(2), whole))
        assertEquals(listOf(1, 2), numbers(null, whole))
        assertEquals(listOf(2, 3), numbers(episode(3) + episode(2), null))
        assertEquals(listOf(2, 3), numbers(episode(3) + episode(2), "<html>"))
    }

    @Test
    fun `an episode that left the feed can still be gone on with`() {
        fun series(vararg n: Int, id: String = cid) = TitleDetails(Title(id, "CID"), episodes = n.map { Episode("$it", "Case $it", 2, it) })
        assertEquals(listOf("1", "2", "3"), series(2, 3).with(series(1, 2)).episodes.map { it.key })
        assertEquals(listOf("2"), series(2, id = "old_series").with(series(1, id = "old_series")).episodes.map { it.key })
        assertEquals(listOf("2"), series(2).with(null).episodes.map { it.key })
        assertNull(YouTubeFilms.readWhole("[]"))
    }
}
