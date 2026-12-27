package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

class MovieBackendClientTest {
    private fun <T> runSync(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
        return result!!.getOrThrow()
    }
    @Test
    fun `config requires https for remote hosts and optionally allows loopback http`() {
        assertTrue(MovieBackendConfig.isAllowedBaseUrl("https://movies.example.com"))
        assertFalse(MovieBackendConfig.isAllowedBaseUrl("http://movies.example.com"))
        assertFalse(MovieBackendConfig.isAllowedBaseUrl("http://movies.example.com", allowLoopbackHttp = true))
        assertFalse(MovieBackendConfig.isAllowedBaseUrl("http://10.0.2.2:8000", allowLoopbackHttp = false))
        assertTrue(MovieBackendConfig.isAllowedBaseUrl("http://10.0.2.2:8000", allowLoopbackHttp = true))
        assertTrue(MovieBackendConfig.isAllowedBaseUrl("http://127.0.0.1:8000", allowLoopbackHttp = true))
    }

    @Test
    fun `parses home sections, trending, search, and suggestions`() {
        val requests = mutableListOf<MovieBoxRequest>()
        val transport = MovieBoxTransport { req ->
            requests += req
            val body = when {
                req.url.endsWith("/home") ->
                    """{"data":{"list":[{"title":"Trending Now","type":"movies","items":[{"subjectId":"101","title":"Solaris","subjectType":1,"cover":"https://img.example/s.jpg","releaseTime":"2026","score":"8.3"}]}]}}"""
                req.url.contains("/search-suggestions") ->
                    """{"data":{"suggestions":["Sintel","Sinbad"]}}"""
                req.url.contains("/search") ->
                    """{"data":{"items":[{"subjectId":"102","title":"Sintel","subjectType":1,"poster":"https://img.example/p.jpg"}]}}"""
                else ->
                    """{"data":{"items":[{"subjectId":"103","title":"Top Show","subjectType":2}]}}"""
            }
            MovieBoxHttpResponse(200, "application/json", body)
        }
        val client = MovieBackendClient(MovieBackendConfig("https://backend.example.com"), transport)

        val home = (runSync { client.home() } as MovieBoxResult.Success).value
        assertEquals("Trending Now", home.single().title)
        assertEquals("101", home.single().items.single().subjectId)
        assertEquals(8.3, home.single().items.single().rating ?: 0.0, 0.001)

        val suggestions = (runSync { client.searchSuggestions("sin") } as MovieBoxResult.Success).value
        assertEquals(listOf("Sintel", "Sinbad"), suggestions)

        val search = (runSync { client.search("Sintel") } as MovieBoxResult.Success).value
        assertEquals("102", search.single().subjectId)

        val trending = (runSync { client.trending() } as MovieBoxResult.Success).value
        assertEquals(MediaKind.SERIES, trending.single().mediaKind)
        assertTrue(requests.any { it.url == "https://backend.example.com/search?q=Sintel" })
    }

    @Test
    fun `parses series detail, seasons, episodes, stream cookies, and subtitles`() {
        val transport = MovieBoxTransport { req ->
            val body = when {
                req.url.endsWith("/detail/55") ->
                    """{"code":0,"data":{"subjectId":"55","subjectType":2,"title":"Classroom","score":"9.1","runtime":"24","releaseTime":"2022","description":"School drama","poster":"https://img.example/c.jpg","cast":[{"name":"Actor A","role":"Lead"}],"related":[{"subjectId":"56","title":"Related Show","subjectType":2}]}}"""
                req.url.endsWith("/episodes/55") ->
                    """{"data":{"seasons":[{"seasonNumber":1,"episodes":[{"episodeNumber":1,"title":"Ep One","duration":24},{"episodeNumber":2,"title":"Ep Two","duration":24}]}]}}"""
                req.url.contains("/stream/55") ->
                    """{"url":"https://cdn.example.com/ep.mp4","quality":"720P","cookie":"signCookie=abc","streamId":"st1","subtitles":[{"lanName":"English","lan":"en","url":"https://cdn.example.com/en.srt"}]}"""
                else -> """{"data":{"list":[]}}"""
            }
            MovieBoxHttpResponse(200, "application/json", body)
        }
        val client = MovieBackendClient(MovieBackendConfig("https://backend.example.com"), transport)
        val catalogue = MovieBackendCatalogue(client, qualities = listOf("720P"))

        val details = runSync { catalogue.details("mb:55:backend") }!!
        assertEquals("Classroom", details.title.name)
        assertTrue(details.isSeries)
        assertEquals(2, details.episodes.size)
        assertEquals("mb:55:s1e1", details.episodes[0].key)
        assertEquals("mb:55:s1e2", details.episodes[1].key)
        assertEquals(720, details.episodes[0].files.single().height)
        assertEquals("signCookie=abc", details.episodes[0].files.single().requestHeaders["Cookie"])
        assertEquals("English", details.episodes[0].subtitles.single().label)
        assertEquals("Related Show", runSync { catalogue.similar(details.title) }.single().name)
    }

    @Test
    fun `rejects non-https stream url on remote config and handles timeout and login cookie`() {
        val insecureStream = MovieBoxTransport {
            MovieBoxHttpResponse(200, "application/json", """{"url":"http://insecure.example.com/v.mp4","quality":"720P"}""")
        }
        val client = MovieBackendClient(MovieBackendConfig("https://backend.example.com"), insecureStream)
        assertEquals(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED, (runSync { client.stream("1") } as MovieBoxResult.Blocked).reason)

        val timeoutClient = MovieBackendClient(
            config = MovieBackendConfig("https://backend.example.com"),
            transport = MovieBoxTransport { throw SocketTimeoutException("timed out") },
        )
        assertTrue((runSync { timeoutClient.trending() } as MovieBoxResult.Error).error is MovieBoxError.Timeout)

        var seenCookie: String? = null
        val authTransport = MovieBoxTransport { req ->
            if (req.url.endsWith("/login")) {
                MovieBoxHttpResponse(200, "application/json", """{"status":"success","user":{"nickname":"Tester"}}""", mapOf("Set-Cookie" to "session_id=xyz; Path=/; HttpOnly"))
            } else {
                seenCookie = req.headers["Cookie"]
                MovieBoxHttpResponse(200, "application/json", """{"logged_in":true,"user":{"nickname":"Tester"}}""")
            }
        }
        val authClient = MovieBackendClient(MovieBackendConfig("https://backend.example.com"), authTransport)
        assertTrue((runSync { authClient.login("a@b.c", "pass") } as MovieBoxResult.Success).value.loggedIn)
        assertTrue((runSync { authClient.userInfo() } as MovieBoxResult.Success).value.loggedIn)
        assertEquals("session_id=xyz", seenCookie)
    }
}
