package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

class MovieBoxClientTest {
    @Test
    fun `mobile endpoint needs configured authorization before sending a request`() {
        val transport = CountingTransport()
        val client = MovieBoxMobileClient(
            host = "https://api.example.test/wefeed-mobile-bff",
            transport = transport,
            authorization = MovieBoxAuthProvider.Missing,
        )

        val result = now { client.trending() }

        assertEquals(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED, (result as MovieBoxResult.Blocked).reason)
        assertEquals(0, transport.calls)
    }

    @Test
    fun `mobile and h5 clients reject non-https base urls`() {
        val transport = CountingTransport()
        val h5 = MovieBoxH5Client("http://h5.example.test/wefeed-h5api-bff", transport)
        val mobile = MovieBoxMobileClient("http://api.example.test", transport) { MovieBoxAuthorization(mapOf("Authorization" to "Bearer test")) }

        assertEquals(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED, (now { h5.home() } as MovieBoxResult.Blocked).reason)
        assertEquals(MovieBoxError.InsecureTransport, now { h5.home() }.toError())
        assertEquals(MovieBoxError.AuthRequired, MovieBoxResult.Blocked(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED).toError())
        assertEquals(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED, (now { mobile.details() } as MovieBoxResult.Blocked).reason)
        assertEquals(0, transport.calls)
    }

    @Test
    fun `h5 home parses verified envelope with platformList and operatingList`() {
        val transport = RecordingTransport(homeReply)
        val client = MovieBoxH5Client("https://h5-api.aoneroom.com/wefeed-h5api-bff", transport)

        val result = now { client.homeEnvelope("h5.aoneroom.com") }

        assertEquals("GET", transport.request!!.method)
        assertEquals("https://h5-api.aoneroom.com/wefeed-h5api-bff/home?host=h5.aoneroom.com", transport.request!!.url)
        val env = (result as MovieBoxResult.Success).value
        assertEquals(0, env.code)
        assertEquals("ok", env.message)
        assertEquals(1, env.platformList.size)
        assertEquals("YouTube", env.platformList.single().name)
        assertEquals(1, env.subjects.size)
        assertEquals("99", env.subjects.single().subjectId)
        assertEquals(MediaKind.SERIES, env.subjects.single().mediaKind)
    }

    @Test
    fun `h5 search uses its documented json body and parses pagination`() {
        val transport = RecordingTransport(searchReply)
        val client = MovieBoxH5Client("https://h5.example.test/wefeed-h5api-bff", transport)

        val result = now { client.search(MovieBoxH5Search("Sintel", page = 2, perPage = 30, subjectType = 1)) }

        assertEquals("POST", transport.request!!.method)
        assertEquals("https://h5.example.test/wefeed-h5api-bff/subject/search", transport.request!!.url)
        assertEquals("application/json", transport.request!!.headers["Content-Type"])
        assertEquals("{\"keyword\":\"Sintel\",\"page\":2,\"perPage\":30,\"subjectType\":1}", transport.request!!.body)
        val page = (result as MovieBoxResult.Success).value
        assertEquals("42", page.items.single().subjectId)
        assertTrue(page.hasMore)
    }

    @Test
    fun `classifies rate limit, unauthorized, malformed json, and timeout errors`() {
        val rateLimited = MovieBoxHttpResponse(429, "application/json", "{}", mapOf("Retry-After" to "12"))
        val rlError = MovieBoxResult.HttpFailure(rateLimited).toError() as MovieBoxError.RateLimited
        assertEquals(12L, rlError.retryAfterSeconds)

        val unauthorized = MovieBoxHttpResponse(401, "application/json", "{}")
        assertEquals(MovieBoxError.Unauthorized, MovieBoxResult.HttpFailure(unauthorized).toError())

        val malformedClient = MovieBoxH5Client("https://h5.example.test/wefeed-h5api-bff", RecordingTransport("{not-json"))
        assertTrue((now { malformedClient.homeEnvelope() } as MovieBoxResult.Error).error is MovieBoxError.InvalidResponse)

        val timeoutClient = MovieBoxH5Client("https://h5.example.test/wefeed-h5api-bff", MovieBoxTransport { throw SocketTimeoutException("slow") })
        assertTrue((now { timeoutClient.homeEnvelope() } as MovieBoxResult.Error).error is MovieBoxError.Timeout)
    }

    @Test
    fun `episode selector keeps series, season, and episode identity`() {
        val selector = MovieBoxEpisodeSelector("sub-7", "show-x", season = 2, episode = 5)
        assertEquals("mb:sub-7:s2e5", selector.episodeKey)
        assertEquals(mapOf("subjectId" to "sub-7", "detailPath" to "show-x", "se" to "2", "ep" to "5"), selector.toQuery())

        val caption = MovieBoxCaption("https://macdn.aoneroom.com/sub.srt", "en", "English").toSubtitle()
        assertEquals("en", caption.language)
        assertEquals("English", caption.label)
    }

    private class CountingTransport : MovieBoxTransport {
        var calls = 0

        override suspend fun execute(request: MovieBoxRequest): MovieBoxHttpResponse {
            calls++
            return MovieBoxHttpResponse(200, "application/json", "{\"code\":0}")
        }
    }

    private class RecordingTransport(private val reply: String) : MovieBoxTransport {
        var request: MovieBoxRequest? = null
        override suspend fun execute(request: MovieBoxRequest): MovieBoxHttpResponse {
            this.request = request
            return MovieBoxHttpResponse(200, "application/json", reply)
        }
    }

    @Test
    fun `detail and download parse live h5 schema and filter trailer or restricted items`() {
        val detailClient = MovieBoxH5Client("https://h5-api.aoneroom.com/wefeed-h5api-bff", RecordingTransport(detailReply))
        val detail = (now { detailClient.detail("sample-movie-1") } as MovieBoxResult.Success).value
        assertEquals("Sample Movie", detail.subject.title)
        assertEquals("Director A", detail.stars.single().name)
        assertEquals(listOf(1080, 480), detail.seasons.single().resolutions)
        assertEquals(1, detail.dubs.size)
        assertTrue(detail.isAccessRestricted)

        val dlClient = MovieBoxH5Client("https://h5-api.aoneroom.com/wefeed-h5api-bff", RecordingTransport(downloadReply))
        val selector = MovieBoxEpisodeSelector("321", "sample-movie-1", season = 0, episode = 0)
        val dl = (now { dlClient.downloadInfo(selector) } as MovieBoxResult.Success).value
        assertEquals(1, dl.downloads.size)
        assertEquals(0, dl.playableCandidates(detail).size)

        val unlockedDetail = detail.copy(adUnlockRequired = false, isForbid = false)
        // Trailer URL duplicates are still excluded even when unlocked.
        assertEquals(0, dl.playableCandidates(unlockedDetail).size)

        val fullMovieDl = dl.copy(
            downloads = listOf(
                MovieBoxDownloadItem("2", "MP4", "https://macdn.aoneroom.com/full/movie-720.mp4", resolution = 720, sizeBytes = 500_000_000L, durationSec = 5400),
                MovieBoxDownloadItem("3", "MP4", "https://macdn.aoneroom.com/full/movie-1080.mp4", resolution = 1080, sizeBytes = 900_000_000L, durationSec = 5400, vipLocked = true),
            ),
        )
        assertEquals(listOf(720), fullMovieDl.playableCandidates(unlockedDetail).map { it.resolution })
    }

    private companion object {
        const val searchReply = """{"code":0,"message":"ok","data":{"pager":{"hasMore":true},"results":[{"subjects":[{"subjectId":"42","subjectType":1,"title":"Sintel","releaseDate":"2010-09-27","genre":"Animation","detailPath":"sintel-x","cover":{"url":"https://image.example/sintel.jpg"}}]}]}}"""
        const val homeReply = """{"code":0,"message":"ok","data":{"platformList":[{"name":"YouTube","uploadBy":"Studio"}],"operatingList":[{"type":"SUBJECTS_MOVIE","title":"Trending","subjects":[{"subjectId":"99","subjectType":2,"title":"Mini Series","releaseDate":"2025-05-01","genre":"Drama, Sci-Fi","detailPath":"mini-series-99","cover":{"url":"https://image.example/ms.jpg"},"stills":{"url":"https://image.example/ms-wide.jpg"},"imdbRatingValue":"8.4"}]}]}}"""
        const val detailReply = """{"code":0,"message":"ok","data":{"subject":{"subjectId":"321","subjectType":1,"title":"Sample Movie","description":"Plot","releaseDate":"2026-09-11","genre":"Action","detailPath":"sample-movie-1","cover":{"url":"https://pbcdnw.aoneroom.com/p.jpg"},"trailer":{"videoAddress":{"url":"https://macdn.aoneroom.com/other/trailer.mp4","duration":23}},"dubs":[{"subjectId":"321","lanName":"Original","lanCode":"hi","original":true,"detailPath":"sample-movie-1"}]},"stars":[{"staffId":"1","name":"Director A","character":"Director"}],"resource":{"seasons":[{"se":0,"maxEp":0,"resolutions":[{"resolution":480},{"resolution":1080}]}],"source":"src","uploadBy":"up"},"isForbid":false,"adUnlockRequired":true,"watchTimeLimit":15}}"""
        const val downloadReply = """{"code":0,"message":"ok","data":{"downloads":[{"format":"MP4","id":"1","url":"https://macdn.aoneroom.com/other/trailer.mp4","resolution":0,"size":"824720","duration":23,"codecName":"h264","vipLocked":false}],"captions":[],"limited":false,"limitedCode":"","freeNum":0,"hasResource":true,"vipLocked":false}}"""
    }
}
