package com.shiny.music.social

import android.net.Uri
import com.shiny.music.BuildConfig

/**
 * Every link the app hands out. Songs, playlists and artists are shared as YouTube Music links, which
 * open for anyone with or without the app. Profiles and stored playlists need this app's own social
 * server (`/server`), whose address is `shiny.social.url` in gradle.properties; empty turns them off.
 *
 * The share links in `innertube/.../YTItem.kt` and `core/.../PlaylistEntity.kt` name the same host
 * (those modules can't see this one).
 */
object ShinyLinks {
    const val WEB_HOST = "music.youtube.com"
    const val WEB_BASE = "https://$WEB_HOST"

    /** Blank when no social server is deployed. */
    const val SOCIAL_BASE = BuildConfig.SOCIAL_SERVER_URL

    fun song(videoId: String) = "$WEB_BASE/watch?v=$videoId"

    fun playlist(playlistId: String) = "$WEB_BASE/playlist?list=$playlistId"

    /** A playlist whose songs the server keeps ([SharedPlaylist]), for one that isn't on YouTube Music. */
    fun sharedPlaylist(id: String) = "$SOCIAL_BASE/p/$id"

    fun channel(channelId: String) = "$WEB_BASE/channel/$channelId"

    /** A Listen Together invite that opens the app directly, for when no server page can. */
    fun room(code: String) = "shinymusic://listen?code=${Uri.encode(code)}"

    /** Where new versions are published. */
    const val DOWNLOAD = "https://github.com/Aayushajs/VELMUSIC/releases/latest"

    fun profile(username: String) = "$SOCIAL_BASE/u/$username"

    fun badge(username: String) = "$SOCIAL_BASE/badge/$username.svg"

    /**
     * [videoId] from where the sharer is now. `t` is the position and `at` when it was taken, so the page
     * keeps the start time moving while the link sits in a Discord activity; `d` stops it past the end.
     */
    fun listenAlong(
        videoId: String,
        positionMs: Long,
        durationMs: Long?,
        nowMs: Long = System.currentTimeMillis(),
    ): String = buildString {
        append(WEB_BASE).append("/watch?v=").append(videoId)
        append("&t=").append(positionMs.coerceAtLeast(0L) / 1000L)
        append("&at=").append(nowMs)
        if (durationMs != null && durationMs > 0L) append("&d=").append(durationMs / 1000L)
    }
}
