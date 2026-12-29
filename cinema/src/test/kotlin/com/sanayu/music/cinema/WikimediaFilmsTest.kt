package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.URLDecoder

class WikimediaFilmsTest {
    private fun row(id: String, name: String, videos: String, year: Int, minutes: Int? = null, genres: String = "drama film", countries: String = "", poster: String? = null) = buildString {
        fun cell(key: String, value: String) = """"$key":{"type":"literal","value":"$value"}"""
        append("{")
        append(
            listOfNotNull(
                cell("f", "http://www.wikidata.org/entity/$id"), cell("name", name), cell("year", "$year"), cell("genres", genres), cell("countries", countries),
                cell("videos", videos.split("|").joinToString("|") { "http://commons.wikimedia.org/wiki/Special:FilePath/$it" }),
                minutes?.let { cell("minutes", "$it") }, poster?.let { cell("poster", "http://commons.wikimedia.org/wiki/Special:FilePath/$it") },
                cell("about", "1922 film directed by F. W. Murnau"), cell("by", "F. W. Murnau"),
            ).joinToString(","),
        )
        append("}")
    }

    private fun answer(vararg rows: String) = """{"head":{},"results":{"bindings":[${rows.joinToString()}]}}"""

    private fun file(title: String, seconds: Double, licence: String = "Public domain", more: String = "") =
        """{"title":"File:$title","videoinfo":[{"url":"https://upload.wikimedia.org/$title","size":1000,"duration":$seconds,"height":1080,"mime":"video/webm","thumburl":"https://thumb.wikimedia.org/$title.jpg","extmetadata":{"LicenseShortName":{"value":"$licence"}}$more}]}"""

    private fun files(vararg pages: String) = """{"query":{"pages":[${pages.joinToString()}]}}"""

    /** Answers the query service with [rows] and Commons with [files]; null is a source that can't be reached. */
    private class Net(private val rows: (String) -> String?, private val files: String?) : Fetch {
        val asked = mutableListOf<String>()

        override suspend fun one(address: String): String {
            val plain = URLDecoder.decode(address, "UTF-8").also(asked::add)
            return (if ("query.wikidata.org" in address) rows(plain) else files) ?: throw IOException("Away")
        }

        override suspend fun all(addresses: List<String>) = addresses.map { runCatching { one(it) }.getOrNull() }
    }

    @Test
    fun `only whole films that are free to share are listed`() {
        val net = Net(
            {
                answer(
                    row("Q1", "Nosferatu", "Nosferatu%20%281922%29.webm", 1922, 94, "horror film|silent film", poster = "Nosferatu.jpg"),
                    row("Q2", "Midnight Cowboy", "I%27m%20walkin%27%20here%21.webm", 1969, 108),
                    row("Q3", "Too New", "New.webm", 1999, 90),
                    row("Q4", "Given Away", "Open.webm", 2015, 12),
                    row("Q5", "Not Free", "Closed.webm", 1950, 90),
                    row("Q6", "Too New for India", "Hindi.webm", 1970, 120, countries = "http://www.wikidata.org/entity/Q668"),
                    row("Q7", "Awaara", "Awaara%20%281951%29.webm", 1951, 168, countries = "http://www.wikidata.org/entity/Q668"),
                    row("Q8", "Gone", "Gone.webm", 1920, 60),
                )
            },
            files(
                file("Nosferatu (1922).webm", 5518.7), file("I'm walkin' here!.webm", 4.6), file("New.webm", 5400.0), file("Open.webm", 720.0, "CC BY 3.0"),
                file("Closed.webm", 5400.0, "Fair use"), file("Hindi.webm", 7200.0), file("Awaara (1951).webm", 9819.2),
            ),
        )
        val titles = now { WikimediaFilms(net).shelf(Shelf.Landmarks) }
        assertEquals(listOf("wm:Q1", "wm:Q4", "wm:Q7"), titles.map { it.id })
        assertEquals(listOf("Public domain", "CC BY 3.0", "Public domain"), titles.map { it.licence })
        val first = titles[0]
        assertEquals(1922, first.year)
        assertEquals(listOf("Horror film", "Silent film"), first.subjects)
        assertEquals(MediaKind.MOVIE, first.mediaKind)
        assertEquals("https://commons.wikimedia.org/wiki/Special:FilePath/Nosferatu.jpg?width=500", first.poster)
        assertEquals("https://commons.wikimedia.org/wiki/File:Nosferatu%20%281922%29.webm", first.page)
        assertEquals(Source.Wikimedia, first.source)
        // Without a poster, a picture from the film.
        assertTrue(titles[1].poster.startsWith("https://thumb.wikimedia.org/"))
    }

    private val transcodes = """,
        "derivatives":[
          {"src":"https://upload.wikimedia.org/t/a.mpd","type":"application/dash+xml","height":1080,"bandwidth":-1,"transcodekey":"3x1080p.vp9.mpd"},
          {"src":"https://upload.wikimedia.org/t/a.240p.vp9.webm","type":"video/webm; codecs=\"vp9, opus\"","height":240,"bandwidth":175528,"transcodekey":"240p.vp9.webm"},
          {"src":"https://upload.wikimedia.org/t/a.360p.mov","type":"video/quicktime; codecs=\"mp4v\"","height":360,"bandwidth":800608,"transcodekey":"360p.mpeg4.mov"},
          {"src":"https://upload.wikimedia.org/t/a.480p.vp9.webm","type":"video/webm; codecs=\"vp9, opus\"","height":480,"bandwidth":634928,"transcodekey":"480p.vp9.webm"},
          {"src":"https://elsewhere.example/a.webm","type":"video/webm","height":720,"bandwidth":1,"transcodekey":"720p.vp9.webm"}],
        "timedtext":[
          {"src":"https://commons.wikimedia.org/w/api.php?action=timedtext&lang=en","type":"text/vtt","srclang":"en","label":"English ‪(en)‬"},
          {"src":"https://elsewhere.example/x.vtt","type":"text/vtt","srclang":"de","label":"Deutsch"}]"""

    @Test
    fun `a film comes in the sizes the player can open, with its subtitles`() {
        val net = Net({ answer(row("Q1", "Nosferatu", "Short.webm|Whole.webm", 1922, 94)) }, files(file("Short.webm", 300.0), file("Whole.webm", 5518.735, more = transcodes)))
        val film = now { WikimediaFilms(net).details("wm:Q1") }!!
        assertEquals("F. W. Murnau", film.creator)
        assertEquals("1922 film directed by F. W. Murnau", film.description)
        val only = film.episodes.single()
        assertEquals("Q1", only.key)
        assertEquals(5_518_735L, only.durationMs)
        assertEquals(listOf(Quality.Standard, Quality.Low), only.files.map { it.quality })
        assertTrue(only.files.all { it.resolvedStreamType() == MediaStreamType.WEBM && MediaValidator.forSource(Source.Wikimedia).validatePrePlayback(MediaCandidate(it.url, "wm:Q1", "Q1", streamType = it.resolvedStreamType())).isRejected.not() })
        assertEquals("English (en)", only.subtitles.single().label)
        assertEquals(Quality.Low, only.pick(downKbps = 700)?.quality)
    }

    @Test
    fun `without smaller copies the film itself is played`() {
        val net = Net({ answer(row("Q1", "Nosferatu", "Whole.webm", 1922, 94)) }, files(file("Whole.webm", 5518.0)))
        val only = now { WikimediaFilms(net).details("wm:Q1") }!!.episodes.single()
        assertEquals("https://upload.wikimedia.org/Whole.webm", only.files.single().url)
        assertEquals(1000L, only.files.single().bytes)
    }

    @Test
    fun `a name that isn't an item is never asked for`() {
        val net = Net({ fail("asked"); null }, null)
        listOf("wm:", "wm:Q", "wm:Q1} UNION {", "wm:nosferatu").forEach { id -> assertNull(now { WikimediaFilms(net).details(id) }) }
        assertTrue(net.asked.isEmpty())
    }

    @Test
    fun `a film is found in the known lists when it can't be asked for alone`() {
        val net = Net({ if ("VALUES" in it) null else answer(row("Q1", "Nosferatu", "Whole.webm", 1922, 94)) }, files(file("Whole.webm", 5518.0)))
        assertEquals("Nosferatu", now { WikimediaFilms(net).details("wm:Q1") }?.title?.name)
    }

    @Test
    fun `searching looks at names`() {
        val net = Net(
            { answer(row("Q1", "Nosferatu", "A.webm", 1922, 94), row("Q2", "The Kid", "B.webm", 1921, 68)) },
            files(file("A.webm", 5518.0), file("B.webm", 4195.0)),
        )
        assertEquals(listOf("The Kid"), now { WikimediaFilms(net).search("KID the") }.map { it.name })
        assertTrue(now { WikimediaFilms(net).search("!!") }.isEmpty())
        assertTrue(now { WikimediaFilms(net).search("kid", 2) }.isEmpty())
    }

    @Test
    fun `an unreachable source is told, not passed off as empty`() {
        assertTrue(runCatching { now { WikimediaFilms(Net({ null }, null)).shelf(Shelf.Landmarks) } }.exceptionOrNull() is IOException)
        val noFiles = Net({ answer(row("Q1", "Nosferatu", "A.webm", 1922, 94)) }, null)
        assertTrue(runCatching { now { WikimediaFilms(noFiles).shelf(Shelf.Landmarks) } }.exceptionOrNull() is IOException)
    }

    private val archiveDown = object : Fetch {
        val wikimedia = Net({ answer(row("Q1", "Nosferatu", "A.webm", 1922, 94, "silent film|horror film"), row("Q2", "Charade", "B.webm", 1963, 113, "comedy thriller")) }, files(file("A.webm", 5518.0), file("B.webm", 6802.0)))

        override suspend fun one(address: String) = if ("wiki" in address) wikimedia.one(address) else throw IOException("$address is away")
        override suspend fun all(addresses: List<String>) = addresses.map { runCatching { one(it) }.getOrNull() }
    }

    @Test
    fun `a row of the Archive's comes from Wikimedia while the Archive is away`() {
        val films = Films(archiveDown)
        assertEquals(listOf("wm:Q1"), now { films.shelf(Shelf.Silent) }.map { it.id })
        assertEquals(listOf("wm:Q1", "wm:Q2"), now { films.shelf(Shelf.Popular) }.map { it.id })
        // Only its first page: the pages of two sources don't follow on each other.
        assertTrue(runCatching { now { films.shelf(Shelf.Silent, 2) } }.isFailure)
        // YouTube has no stand-in.
        assertTrue(runCatching { now { films.shelf(Shelf.Romance) } }.isFailure)
        assertEquals(listOf("wm:Q2"), now { films.search("charade") }.map { it.id })
    }

    @Test
    fun `a film the Archive has isn't listed twice`() {
        val net = object : Fetch {
            override suspend fun one(address: String) = when {
                "archive.org" in address -> """{"response":{"docs":[{"identifier":"kid","title":"The Kid","year":1921,"licenseurl":"http://creativecommons.org/publicdomain/mark/1.0/"}]}}"""
                "wiki" in address -> Net({ answer(row("Q2", "The Kid", "B.webm", 1921, 68), row("Q3", "The Kid", "C.webm", 1950, 68)) }, files(file("B.webm", 4195.0), file("C.webm", 4195.0))).one(address)
                else -> throw IOException()
            }
            override suspend fun all(addresses: List<String>) = addresses.map { runCatching { one(it) }.getOrNull() }
        }
        assertEquals(listOf("kid", "wm:Q3"), now { Films(net).search("kid") }.map { it.id })
    }
}
