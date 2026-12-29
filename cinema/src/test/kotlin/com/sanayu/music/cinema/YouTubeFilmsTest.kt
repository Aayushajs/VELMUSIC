package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

internal fun <T> now(block: suspend () -> T): T {
    var result: Result<T>? = null
    block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
    return result!!.getOrThrow()
}

class YouTubeFilmsTest {
    private val shemaroo = Channel.ShemarooMovies.id

    private fun entry(id: String, title: String, channel: String = shemaroo, published: String = "2026-01-05T10:00:00+00:00") =
        "<entry><id>yt:video:$id</id><yt:videoId>$id</yt:videoId><yt:channelId>$channel</yt:channelId><title>$title</title>" +
            "<author><name>Somebody</name></author><published>$published</published><media:group><media:description>About it</media:description></media:group></entry>"

    private class Answers(val one: (String) -> String) : Fetch {
        override suspend fun one(address: String) = one.invoke(address)

        override suspend fun all(addresses: List<String>) = addresses.map { runCatching { one.invoke(it) }.getOrNull() }
    }

    @Test
    fun `names are found in what videos are called`() {
        fun name(video: String, published: Int? = 2026) = YouTubeFilms.filmName(video, published)
        assertEquals("Hera Pheri" to 2000, name("Hera Pheri (2000) Full Hindi Comedy Movie | Akshay Kumar, Sunil Shetty"))
        assertEquals("1920" to 2008, name("1920 (2008) Full Hindi Movie | Rajneesh Duggal"))
        assertEquals("Ajay Devgn's Singham Returns" to null, name("Ajay Devgn's Singham Returns Full Movie 4K - MUST WATCH Action Blockbuster💥 | Shemaroo Movies"))
        assertEquals("Extra Ordinary Man" to null, name("Extra Ordinary Man Hindi Dubbed Full Movie 2025 | Nithiin | Sreeleela"))
        assertEquals("Jeet" to null, name("Jeet  {HD} - Salman Khan - Sunny Deol - Superhit Hindi Movie"))
        assertEquals("Sangam" to 1964, name("Sangam 1964 Full Film - Raj Kapoor, Vyjayanthimala"))
        assertEquals("सुहाग रात" to 1968, name("सुहाग रात (१९६८) - जीतेन्द्र और राजश्री की फिल्म | Old Movies Hindi"))
        assertEquals("BHEEMA" to null, name("BHEEMA | New (2026) Released South Indian Movie Dubbed In Hindi"))
        assertEquals("Grand Isle" to null, name("NICOLAS CAGE | Grand Isle | FULL MOVIE | Crime Thriller"))
        assertEquals("Trimurti" to null, name("90s Superhit Action Movie - Trimurti 4K Full Movie | Shah Rukh Khan"))
        assertEquals("Zanjeer" to 2013, name("Ram Charan & Priyanka Chopra's Blockbuster Action Thriller - Zanjeer (2013) Full Movie 4K"))
        assertEquals("Neelavelicham" to 2023, name("Neelavelicham (2023) Full Movie Hindi Dubbed - Tovino Thomas - New South Horror Movie - 4K"))
        assertEquals("Charlie's Farm" to 2015, name("Charlie's Farm (2015) - Full Movie"))
        assertEquals("Pakeezah" to 1972, name("Pakeezah 1972 : मीना कुमारी, अशोक कुमार, राज कुमार की बेहतरीन फिल्म"))
        assertEquals("Run" to 2013, name("Run (2013) - Full Movie"))
    }

    @Test
    fun `the year it was put up is not the year it was made`() {
        assertNull(YouTubeFilms.filmName("Mersal (2026) (4K) New Released Hindi Dubbed Movie | Thalapathy Vijay", 2026).second)
        assertEquals("Mersal", YouTubeFilms.filmName("Mersal (2026) (4K) New Released Hindi Dubbed Movie", 2026).first)
    }

    @Test
    fun `only videos of the rights holders are listed`() {
        val videos = YouTubeFilms.readFeed("<feed>" + entry("aaaaaaaaaaa", "Tom &amp; Jerry") + entry("bbbbbbbbbbb", "Stolen", "UCsomebodyelse0000000000") + entry("bad id", "Bad") + "</feed>")
        assertEquals(listOf("aaaaaaaaaaa"), videos.map { it.id })
        assertEquals("Tom & Jerry", videos.single().title)
    }

    @Test
    fun `trailers and scenes are not films`() {
        val films = YouTubeFilms(Answers { entry("aaaaaaaaaaa", "Shool Full Movie") + entry("bbbbbbbbbbb", "Shool Trailer") + entry("ccccccccccc", "Shool best scenes") + entry("ddddddddddd", "Shool Full Movie #shorts") })
        assertEquals(listOf("yt:aaaaaaaaaaa"), now { films.shelf(Shelf.Romance) }.map { it.id })
        assertEquals(listOf("Shool"), now { films.search("shool") }.map { it.name })
        assertTrue(now { films.search("sholay") }.isEmpty())
    }

    @Test
    fun `what was put up last comes first`() {
        var n = 0
        val films = YouTubeFilms(Answers { n++; entry("aaaaaaaaaa$n", "Film $n Full Movie", published = "2026-0$n-01T00:00:00+00:00") })
        assertEquals(listOf("Film 4", "Film 3", "Film 2", "Film 1"), now { films.shelf(Shelf.NewSouth) }.map { it.name })
    }

    @Test
    fun `a video another phone names is only shown when a rights holder owns it`() {
        fun films(owner: String) = YouTubeFilms(Answers { if ("oembed" in it) """{"title":"Highway (Full Movie)","author_name":"X","author_url":"$owner"}""" else throw IOException() })
        val found = now { films("https://www.youtube.com/@shemaroomovies").details("yt:aaaaaaaaaaa") }!!
        assertEquals("Highway", found.title.name)
        assertEquals("aaaaaaaaaaa", found.episodes.single().key)
        assertFalse(found.title.source!!.keeps)
        assertNull(now { films("https://www.youtube.com/@pirate").details("yt:aaaaaaaaaaa") })
        assertNull(now { films("https://www.youtube.com/@shemaroomovies").details("yt:../../x") })
        assertNull(now { YouTubeFilms(Answers { throw Refused(401) }).details("yt:aaaaaaaaaaa") })
    }

    @Test
    fun `a series is put in order without its trailer`() {
        val feed = entry("aaaaaaaaaaa", "Cubicles S2 | EP03 - The Bell Curve ft. Abhishek Chauhan", Channel.Tvf.id) + entry("bbbbbbbbbbb", "Cubicles S2 | EP01 - Monday Blues  ft. Abhishek", Channel.Tvf.id) +
            entry("ccccccccccc", "TVF's Cubicles Season 2 | Official Trailer ft. Abhishek", Channel.Tvf.id)
        val series = now { YouTubeFilms(Answers { feed }).details("yts:" + Show.Cubicles.playlist) }!!
        assertEquals(listOf("Monday Blues" to 1, "The Bell Curve" to 3), series.episodes.map { it.name to it.number })
        assertTrue(series.isSeries)
        assertNull(now { YouTubeFilms(Answers { feed }).details("yts:PLsomethingelse") })
    }

    @Test
    fun `names of episodes on YouTube`() {
        fun name(title: String) = YouTubeFilms.episodeName(title)
        assertEquals(EpisodeName("Shani Rekha", null, 2), name("Saas Bahu Achaar Pvt. Ltd. - Web Series - Episode 2 - Shani Rekha"))
        assertEquals(EpisodeName("Ashutosh Ne Bajaya Violin", null, 289), name("Ashutosh Ne Bajaya Violin | Kuch Toh Log Kahenge Full Episode 289 | Romantic"))
        assertEquals(EpisodeName("Poles Apart", 1, 1), name("Sisters Season 1 | E01 - Poles Apart ft. Ahsaas Channa & Namita Dubey"))
    }

    @Test
    fun `one source that fails doesn't cost the other's answer`() {
        val films = Films(Answers { if ("youtube" in it) throw IOException() else """{"response":{"docs":[{"identifier":"old","title":"Old","year":1930,"licenseurl":"http://creativecommons.org/publicdomain/mark/1.0/"}]}}""" })
        assertEquals(listOf("old"), now { films.search("old") }.map { it.id })
        assertNotNull(runCatching { now { Films(Answers { throw IOException() }).search("old") } }.exceptionOrNull())
        assertNull(Source.of("own:abc"))
    }

    @Test
    fun `a licence is only believed of what is old enough, or its maker's own`() {
        fun free(name: String, year: Int?, creators: List<String> = emptyList(), about: List<String> = emptyList()) = ArchiveCatalogue.isFree(name, year, creators, about)
        assertTrue(free("His Girl Friday", 1940))
        assertTrue(free("Sintel", 2010, listOf("Blender Foundation")))
        assertFalse(free("Rockstar", 2011, about = listOf("Hindi")))
        assertFalse(free("No year", null))
        assertFalse(free("Sholay", 1975, about = listOf("hin")))
        assertTrue(free("Awaara", 1951, about = listOf("hin")))
        assertFalse(free("Casablanca.1942.720p.BluRay.x264", 1942))
        assertFalse(free("Lady Vengeance", 2005))
    }
}
