package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MovieBoxCatalogueTest {
    @Test
    fun `search maps an h5 subject to the existing cinema title`() {
        val catalogue = MovieBoxCatalogue(MovieBoxH5Client("https://h5.example.test/wefeed-h5api-bff", ReplyingTransport(searchBody)), resolver)

        val title = now { catalogue.search("Sintel", 2) }.single()

        assertEquals("mb:42:sintel-x", title.id)
        assertEquals(Source.MovieBox, title.source)
        assertEquals("Sintel", title.name)
        assertEquals(2010, title.year)
        assertEquals("https://image.example/sintel.jpg", title.poster)
        assertEquals(MediaKind.MOVIE, title.mediaKind)
    }

    @Test
    fun `home maps verified operatingList subjects and skips incomplete cards`() {
        val catalogue = MovieBoxCatalogue(MovieBoxH5Client("https://h5.example.test/wefeed-h5api-bff", ReplyingTransport(homeBody)), resolver)

        val titles = now { catalogue.home() }

        assertEquals(1, titles.size)
        assertEquals("mb:99:mini-99", titles.single().id)
        assertEquals(MediaKind.SERIES, titles.single().mediaKind)
        assertEquals("https://image.example/backdrop.jpg", titles.single().backdrop)
        assertEquals(8.1, titles.single().rating ?: 0.0, 0.001)
    }

    @Test
    fun `details return null when h5 endpoint has no detail payload`() {
        val catalogue = MovieBoxCatalogue(MovieBoxH5Client("https://h5.example.test/wefeed-h5api-bff", ReplyingTransport(searchBody)))
        assertNull(now { catalogue.details("mb:42:sintel-x") })
    }

    @Test
    fun `details map restricted movie without exposing trailer as playable file`() {
        val transport = MovieBoxTransport { req ->
            val body = if ("/detail" in req.url) {
                """{"code":0,"message":"ok","data":{"subject":{"subjectId":"321","subjectType":1,"title":"Sample","description":"About","releaseDate":"2026-09-11","genre":"Action","detailPath":"sample-1","cover":{"url":"https://pbcdnw.aoneroom.com/p.jpg"},"trailer":{"videoAddress":{"url":"https://macdn.aoneroom.com/trailer.mp4","duration":23}}},"stars":[{"staffId":"1","name":"Jane","character":"Director"}],"resource":{"seasons":[{"se":0,"maxEp":0,"resolutions":[{"resolution":480}]}]},"adUnlockRequired":true,"isForbid":false}}"""
            } else {
                """{"code":0,"message":"ok","data":{"downloads":[{"id":"1","format":"MP4","url":"https://macdn.aoneroom.com/trailer.mp4","duration":23}],"captions":[],"vipLocked":false,"limited":false,"hasResource":true}}"""
            }
            MovieBoxHttpResponse(200, "application/json", body)
        }
        val catalogue = MovieBoxCatalogue(MovieBoxH5Client("https://h5-api.aoneroom.com/wefeed-h5api-bff", transport))
        val details = now { catalogue.details("mb:321:sample-1") }!!
        assertEquals("Sample", details.title.name)
        assertEquals("Jane", details.creator)
        assertEquals(0, details.episodes.single().files.size)
    }

    @Test
    fun `without a resolver nothing is listed and nothing is asked`() {
        val catalogue = MovieBoxCatalogue(MovieBoxH5Client("https://h5.example.test/x") { error("asked ${it.url}") })
        assertTrue(now { catalogue.search("Sintel") }.isEmpty())
        assertTrue(now { catalogue.home() }.isEmpty())
        assertTrue(now { catalogue.shelf(Shelf.Popular) }.isEmpty())
    }

    @Test
    fun `whatever a search lists can be opened, with the ids it was listed by`() {
        var asked: Pair<String, String>? = null
        val films = Films(archive, MovieBoxCatalogue(MovieBoxH5Client("https://h5.example.test/x", ReplyingTransport(searchBody)), { subject, path ->
            asked = subject to path
            TitleDetails(Title("mb:$subject:$path", "Sintel"))
        }))
        val found = now { films.search("Sintel") }.single { it.source == Source.MovieBox }
        assertEquals("Sintel", now { films.details(found.id) }?.title?.name)
        assertEquals("42" to "sintel-x", asked)
    }

    @Test
    fun `a MovieBox that fails or answers nonsense doesn't cost the other sources' films`() {
        val answers = listOf(
            searchBody.replace("\"Animation\"", "[\"Animation\"]"),
            searchBody.replace("\"subjectType\":1", "\"subjectType\":{}"),
            searchBody.replace("\"code\":0", "\"code\":[0]"),
            "{\"code\":0,\"data\":[]}", "[]", "<html>", "",
        )
        for (answer in answers) {
            val films = Films(archive, MovieBoxCatalogue(MovieBoxH5Client("https://h5.example.test/x", ReplyingTransport(answer)), resolver))
            assertTrue(answer, now { films.search("His Girl Friday") }.any { it.id == "his_girl_friday" })
        }
        val broken = object : FilmSource by MovieBoxCatalogue(MovieBoxH5Client("https://h5.example.test/x", ReplyingTransport(""))) {
            override suspend fun search(words: String, page: Int): List<Title> = throw IllegalStateException("broken")
        }
        assertEquals(listOf("his_girl_friday"), now { Films(archive, broken).search("His Girl Friday") }.map { it.id })
    }

    @Test
    fun `a failure is told, not passed off as an empty answer`() {
        val down = MovieBoxCatalogue(MovieBoxH5Client("https://h5.example.test/x") { MovieBoxHttpResponse(503, null, "") }, resolver)
        assertTrue(runCatching { now { down.search("Sintel") } }.exceptionOrNull() is java.io.IOException)
        assertTrue(runCatching { now { down.home() } }.exceptionOrNull() is java.io.IOException)
    }

    @Test
    fun `disabled MovieBox does not alter existing Archive and YouTube routing`() {
        val films = Films(archive)
        val found = now { films.search("His Girl Friday") }
        assertEquals(listOf("his_girl_friday"), found.map { it.id })
        assertNull(now { films.details("mb:42:sintel-x") })
        assertTrue(now { films.similar(Title("mb:42:sintel-x", "Sintel")) }.isEmpty())
    }

    private val resolver = MovieBoxDetailsResolver { _, _ -> null }

    private val archive = object : Fetch {
        override suspend fun one(address: String): String =
            if ("archive.org" in address) """{"response":{"docs":[{"identifier":"his_girl_friday","title":"His Girl Friday","year":1940,"licenseurl":"http://creativecommons.org/licenses/publicdomain/"}]}}"""
            else "<feed></feed>"

        override suspend fun all(addresses: List<String>): List<String?> = addresses.map { "<feed></feed>" }
    }

    private class ReplyingTransport(private val body: String) : MovieBoxTransport {
        override suspend fun execute(request: MovieBoxRequest) = MovieBoxHttpResponse(200, "application/json", body)
    }

    private companion object {
        const val searchBody = """{"code":0,"message":"ok","data":{"results":[{"subjects":[{"subjectId":"42","subjectType":1,"title":"Sintel","releaseDate":"2010-09-27","genre":"Animation","detailPath":"sintel-x","cover":{"url":"https://image.example/sintel.jpg"}}]}]}}"""
        const val homeBody = """{"code":0,"message":"ok","data":{"platformList":[],"operatingList":[{"title":"Featured","subjects":[{"subjectId":"99","subjectType":2,"title":"Mini","releaseDate":"2026-01-01","genre":"Drama","detailPath":"mini-99","cover":{"url":"https://image.example/poster.jpg"},"stills":{"url":"https://image.example/backdrop.jpg"},"imdbRatingValue":"8.1"},{"subjectId":"bad","subjectType":1,"title":""}]}]}}"""
    }
}
