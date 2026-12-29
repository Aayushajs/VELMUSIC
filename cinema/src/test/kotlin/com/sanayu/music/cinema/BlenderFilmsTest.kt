package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class BlenderFilmsTest {
    private class Net(private val answer: (String) -> String) : Fetch {
        override suspend fun one(address: String) = answer(address)
        override suspend fun all(addresses: List<String>) = addresses.map { runCatching { answer(it) }.getOrNull() }
    }

    private val id = "2PcJe5aZqozRvH7MJ8BTmC"

    private fun video(id: String = this.id, name: String = "Sintel - Third Open Movie by Blender Foundation", channel: String = "blender_open_movies", more: String = "") =
        """{"shortUUID":"$id","name":"$name","duration":888,"nsfw":false,"privacy":{"id":1},"licence":{"id":1,"label":"Attribution"},"previewPath":"/lazy-static/a.jpg",
           "originallyPublishedAt":null,"channel":{"name":"$channel","host":"video.blender.org","displayName":"Blender Open Movies"}$more}"""

    private fun file(height: Int, address: String = "https://video.blender.org/web/$height.mp4", sound: Boolean = true, picture: Boolean = true) =
        """{"resolution":{"id":$height},"size":${height * 100_000},"fileUrl":"$address","hasAudio":$sound,"hasVideo":$picture}"""

    private fun details(more: String, captions: String = """{"data":[]}""") =
        now { BlenderFilms(Net { if (it.endsWith("/captions")) captions else video(more = more) }).details("bl:$id") }!!

    @Test
    fun `lists only public films of their own channel`() {
        val list = """{"data":[{"video":null},{"video":${video()}},{"video":${video("e6GZbnEzN3psna92oSFMDb", "Talk", "blender_channel")}}]}"""
        val film = now { BlenderFilms(Net { list }).shelf(Shelf.OpenMovies) }.single()
        assertEquals("bl:$id" to "Sintel", film.id to film.name)
        assertEquals(Source.Blender, film.source)
        assertEquals("https://video.blender.org/lazy-static/a.jpg", film.poster)
        assertNull("the upload's date is not the film's", film.year)
    }

    @Test
    fun `offers every size with a picture and a sound, from their server only`() {
        val found = details(""","downloadEnabled":true,"files":[${file(720)},${file(1080)},${file(0, picture = false)},${file(480, "https://elsewhere.example/480.mp4")}]""")
        assertEquals(listOf(1080, 720), found.episodes.single().files.map { it.height })
        assertEquals(888_000L, found.episodes.single().durationMs)
        assertTrue(found.title.keeps)
    }

    @Test
    fun `a film that may not be downloaded isn't kept`() = assertFalse(details(""","downloadEnabled":false,"files":[${file(720)}]""").title.keeps)

    @Test
    fun `one without files is streamed`() {
        val found = details(""","downloadEnabled":true,"files":[],"streamingPlaylists":[{"playlistUrl":"https://video.blender.org/hls/m.m3u8","files":[${file(1080)}]}]""")
        assertEquals(MediaStreamType.HLS, found.episodes.single().files.single().mediaType)
        assertFalse(found.title.keeps)
    }

    @Test
    fun `subtitles come along, and a film does without them`() {
        val files = ""","files":[${file(720)}]"""
        val one = details(files, """{"data":[{"language":{"id":"de","label":"German"},"fileUrl":"https://video.blender.org/c/de.vtt"},{"language":{"id":"en","label":"English"},"fileUrl":"https://x.example/en.vtt"}]}""")
        assertEquals(listOf("German" to "de"), one.episodes.single().subtitles.map { it.label to it.language })
        val none = now { BlenderFilms(Net { if (it.endsWith("/captions")) throw IOException() else video(more = files) }).details("bl:$id") }!!
        assertTrue(none.episodes.single().subtitles.isEmpty())
    }

    @Test
    fun `gone is not the same as out of reach`() {
        assertNull(now { BlenderFilms(Net { throw Refused(404) }).details("bl:$id") })
        assertTrue(runCatching { now { BlenderFilms(Net { throw Refused(503) }).details("bl:$id") } }.isFailure)
        assertNull(now { BlenderFilms(Net { error("asked") }).details("bl:../x") })
    }

    @Test
    fun `while Blender is away the Archive's copies stand in`() {
        val copy = """{"response":{"docs":[{"identifier":"Sintel","title":"Sintel","year":2010,"creator":"Blender Foundation","licenseurl":"http://creativecommons.org/licenses/by/3.0/"}]}}"""
        val films = Films(Net { if ("video.blender.org" in it) throw IOException() else copy })
        assertEquals(listOf("Sintel"), now { films.shelf(Shelf.OpenMovies) }.map { it.id })
    }

    @Test
    fun `a film its maker shows isn't listed twice`() {
        val docs = """{"response":{"docs":[{"identifier":"Sintel","title":"Sintel","year":2010,"creator":"Blender Foundation","licenseurl":"http://creativecommons.org/licenses/by/3.0/"},
            {"identifier":"sintel_1930","title":"Sintel","year":1930,"licenseurl":"http://creativecommons.org/publicdomain/mark/1.0/"}]}}"""
        val films = Films(Net { if ("video.blender.org" in it) """{"data":[{"video":${video()}}]}""" else if ("archive.org" in it) docs else "<feed></feed>" })
        assertEquals(listOf("bl:$id", "sintel_1930"), now { films.search("sintel") }.map { it.id })
    }
}
