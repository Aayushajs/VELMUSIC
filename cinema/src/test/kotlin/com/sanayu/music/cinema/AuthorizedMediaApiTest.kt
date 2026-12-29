package com.sanayu.music.cinema

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorizedMediaApiTest {
    private val endpoints = AuthorizedMediaEndpoints(
        homeFeedPath = "/v1/home",
        movieCategoriesPath = "/v1/categories/movies",
        seriesCategoriesPath = "/v1/categories/series",
        categoryItemsPath = "/v1/categories/{categoryId}/items",
        searchPath = "/v1/search",
        movieDetailPath = "/v1/movies/{id}",
        seriesDetailPath = "/v1/series/{id}",
        seasonsPath = "/v1/series/{id}/seasons",
        episodesPath = "/v1/series/{id}/seasons/{season}/episodes",
        playbackPath = "/v1/playback/{id}",
        subtitlesPath = "/v1/subtitles/{id}",
        watchHistoryPath = "/v1/user/history",
        watchProgressPath = "/v1/user/progress",
        watchlistPath = "/v1/user/watchlist",
        continueWatchingPath = "/v1/user/continue-watching",
    )

    @Test
    fun `supports full authorized media api contract with caching and mutation invalidation`() = runBlocking {
        var now = 1_000_000L
        var homeCalls = 0
        val store = InMemoryGuestSessionStore().apply {
            save(GuestSession("tok", "u1", null, 0L, 10_000_000L))
        }
        val transport = MovieBoxTransport { req ->
            val body = when {
                req.url.endsWith("/v1/home") -> {
                    homeCalls++
                    """{"data":{"sections":[{"title":"Featured","items":[{"id":"m1","title":"Solaris","type":"movie","year":2026,"rating":8.5,"genres":["Sci-Fi"]}]}]}}"""
                }
                req.url.endsWith("/v1/categories/movies") ->
                    """{"data":{"categories":[{"id":"action","name":"Action","totalCount":42}]}}"""
                req.url.endsWith("/v1/categories/series") ->
                    """{"data":{"categories":[{"id":"drama","name":"Drama"}]}}"""
                req.url.contains("/v1/categories/action/items") ->
                    """{"data":{"items":[{"id":"m1","title":"Solaris","type":"movie"}],"pager":{"total":50,"hasMore":true}}}"""
                req.url.contains("/v1/search") ->
                    """{"data":{"items":[{"id":"s1","title":"Starlight","type":"series"}],"pager":{"hasMore":false}}}"""
                req.url.endsWith("/v1/movies/m1") ->
                    """{"data":{"id":"m1","title":"Solaris","type":"movie","directors":["Dir A"],"cast":["Actor B"],"related":[{"id":"m2","title":"Moon","type":"movie"}]}}"""
                req.url.endsWith("/v1/series/s1") ->
                    """{"data":{"id":"s1","title":"Starlight","type":"series","seasons":[{"seasonNumber":1,"episodeCount":2}]}}"""
                req.url.endsWith("/v1/series/s1/seasons") ->
                    """{"data":{"seasons":[{"seasonNumber":1,"episodeCount":2}]}}"""
                "/v1/series/s1/seasons/1/episodes" in req.url ->
                    """{"data":{"episodes":[{"id":"e1","seasonNumber":1,"episodeNumber":1,"title":"Pilot","durationSec":2400}]}}"""
                req.url.contains("/v1/playback/m1") ->
                    """{"data":{"sources":[
                        {"url":"https://cdn.example.test/m1-1080.mp4","quality":"1080p","resolution":1080,"durationSec":5400,"vipLocked":true},
                        {"url":"https://cdn.example.test/m1-trailer.mp4","quality":"720p","resolution":720,"isTrailer":true},
                        {"url":"http://cdn.example.test/insecure.mp4","quality":"720p","resolution":720},
                        {"url":"https://cdn.example.test/m1-720.mp4","quality":"720p","resolution":720,"durationSec":5400,"expiresAt":2000000000}
                    ],"subtitles":[{"url":"https://cdn.example.test/en.vtt","language":"en","label":"English"}]}}"""
                req.url.contains("/v1/subtitles/m1") ->
                    """{"data":{"subtitles":[{"url":"https://cdn.example.test/en.srt","language":"en","label":"English"}]}}"""
                req.url.endsWith("/v1/user/progress") || req.url.contains("/v1/user/watchlist") && req.method != "GET" ->
                    """{"code":0,"message":"ok"}"""
                req.url.contains("/v1/user/history") ->
                    """{"data":{"history":[{"item":{"id":"m1","title":"Solaris"},"positionMs":5000,"durationMs":60000,"finished":false}]}}"""
                req.url.contains("/v1/user/watchlist") ->
                    """{"data":{"watchlist":[{"item":{"id":"m1","title":"Solaris"},"addedAt":123}]}}"""
                req.url.contains("/v1/user/continue-watching") ->
                    """{"data":{"items":[{"item":{"id":"s1","title":"Starlight","type":"series"},"seasonNumber":1,"episodeNumber":1,"positionMs":12000,"durationMs":2400000}]}}"""
                else -> "{}"
            }
            MovieBoxHttpResponse(200, "application/json", body)
        }
        val auth = GuestAuthManager(
            config = GuestAuthConfig("https://api.example.test", guestLoginPath = "/auth/guest"),
            transport = transport,
            store = store,
            clockEpochMs = { now },
        )
        val client = AuthorizedMediaApiClient(
            endpoints = endpoints,
            authManager = auth,
            fallbackBaseUrl = "https://api.example.test",
            clockEpochMs = { now },
        )

        assertEquals("Solaris", (client.homeFeed() as MovieBoxResult.Success).value.sections.single().items.single().title)
        client.homeFeed()
        assertEquals(1, homeCalls)
        client.homeFeed(forceRefresh = true)
        assertEquals(2, homeCalls)

        assertEquals("Action", (client.movieCategories() as MovieBoxResult.Success).value.single().name)
        assertEquals("Drama", (client.seriesCategories() as MovieBoxResult.Success).value.single().name)
        assertTrue((client.categoryItems("action") as MovieBoxResult.Success).value.hasMore)
        assertEquals("Starlight", (client.search("Starlight") as MovieBoxResult.Success).value.items.single().title)
        assertEquals("Dir A", (client.movieDetails("m1") as MovieBoxResult.Success).value.directors.single())
        assertEquals(1, (client.seriesDetails("s1") as MovieBoxResult.Success).value.seasons.single().seasonNumber)
        assertEquals(2, (client.seasons("s1") as MovieBoxResult.Success).value.single().episodeCount)
        assertEquals("Pilot", (client.episodes("s1", 1) as MovieBoxResult.Success).value.single().title)

        val playback = (client.resolvePlayback("m1") as MovieBoxResult.Success).value
        val playable = playback.playableSources(nowEpochMs = now)
        assertEquals(1, playable.size)
        assertEquals("https://cdn.example.test/m1-720.mp4", playable.single().url)

        assertEquals("English", (client.subtitles("m1") as MovieBoxResult.Success).value.single().label)
        assertEquals(5_000L, (client.watchHistory() as MovieBoxResult.Success).value.items.single().positionMs)
        assertTrue(client.recordWatchProgress("m1", 10_000L, 60_000L) is MovieBoxResult.Success)
        assertEquals("Solaris", (client.watchlist() as MovieBoxResult.Success).value.items.single().item.title)
        assertTrue(client.setWatchlist("m1", false) is MovieBoxResult.Success)
        assertEquals(12_000L, (client.continueWatching() as MovieBoxResult.Success).value.items.single().positionMs)

        // Catalogue integration works with Films aggregator
        val catalogue = AuthorizedMediaCatalogue(client)
        val details = catalogue.details("mb:m1:authorized")!!
        assertEquals("Solaris", details.title.name)
        assertEquals(1, details.episodes.single().files.size)
        assertNull(catalogue.details("yt:abc"))
    }

    @Test
    fun `unconfigured endpoint path blocks cleanly`() = runBlocking {
        val auth = GuestAuthManager(
            config = GuestAuthConfig("https://api.example.test", guestLoginPath = "/auth/guest"),
            transport = MovieBoxTransport { error("should not execute") },
        )
        val client = AuthorizedMediaApiClient(
            endpoints = AuthorizedMediaEndpoints(),
            authManager = auth,
            fallbackBaseUrl = "https://api.example.test",
        )
        assertEquals(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED, (client.homeFeed() as MovieBoxResult.Blocked).reason)
    }
}
