package com.sanayu.music.cinema

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

private const val Site = "https://www.youtube.com"

/** Who holds the rights to what they put up, or publishes it for those who do. Nobody else's videos are shown. */
internal enum class Channel(val id: String, val handle: String) {
    ShemarooMovies("UCBOmfqgTZi7yDp4-3Lr_3lA", "ShemarooMovies"),
    Shemaroo("UCF1JIbMUs6uqoZEY1Haw0GQ", "shemaroo"),
    ShemarooTv("UC5crEdQIbHcsVwOILpJrXHQ", "ShemarooTV"),
    Goldmines("UCyoXW-Dse7fURq30EWl_CUA", "GoldminesTelefilms"),
    GoldminesBollywood("UCOF23vGxkbhN4wl7ROrgXsA", "GoldminesBollywood"),
    Wamindia("UCt7_pnSRPKU3bu2GqmgH8gQ", "WAMIndiaMovies"),
    Aditya("UCX_uPA_dGf7wXjuMEaSKLJA", "AdityaMovies"),
    UltraMovieParlour("UCYauDsl-rswjQGpA0_-Z9Pw", "UltraMovieParlour"),
    Set("UCpEhnqL0y41EpW2TvWAHD7Q", "SETIndia"),
    Tvf("UCNJcSUSzUeFm8W9P7UUlSeQ", "TheViralFever"),
    Girliyapa("UCdxbhKxr8pyWTx1ExCSmJRw", "girliyapa"),
    FilmRise("UC8IHAQMuiJdY6ALuhG7iU8Q", "FilmRiseMovies");

    companion object {
        private val byId = entries.associateBy { it.id }
        private val byHandle = entries.associateBy { it.handle.lowercase() }

        fun of(id: String): Channel? = byId[id]

        /** From the address of a channel's page, by its handle or its id. */
        fun ofPage(address: String): Channel? {
            val last = address.trimEnd('/').substringAfterLast('/')
            return if (last.startsWith("@")) byHandle[last.drop(1).lowercase()] else byId[last]
        }
    }
}

/** A series whose episodes its makers keep in one playlist. */
internal enum class Show(val title: String, val playlist: String, val season: Int? = null) {
    Cid("CID", "PLcv2nKXeY99g", 2),
    CrimePatrol("Crime Patrol 2026", "PLd1SzjaJXE2s"),
    CityCrimes("Crime Patrol City Crimes", "PLbQzpZ_nglVE"),
    KiranaStore3("Family Kirana Store · Season 3", "PLLno8jY3GdF0", 3),
    KiranaStore2("Family Kirana Store · Season 2", "PLPuzSLSL35iw", 2),
    KiranaStore1("Family Kirana Store · Season 1", "PLHtTKVLgyDAs", 1),
    SaasBahuAchaar("Saas Bahu Achaar Pvt. Ltd.", "PLNUtJwQEYTP0"),
    VeryParivarik("Very Parivarik", "PLHiYlC5JaBpg"),
    Cubicles("Cubicles · Season 2", "PLDIrNhiPrhV8", 2),
    Sisters2("Sisters · Season 2", "PL4_9Aa96xokdjtCOblrYDvMTOU9kLXZlv", 2),
    Sisters1("Sisters · Season 1", "PL4_9Aa96xokeGPdO71cL2ge3It7xY1d_H", 1),
    KuchTohLog("Kuch Toh Log Kahenge", "PLlNHEsFhS-kVqTk8wqVacJ4D0zlVUGfCT"),
    EkRishta("Ek Rishta Aisa Bhi", "PLlNHEsFhS-kU2ii5JJNbu4U66vJ6IuuU3"),
}

/** One video of a playlist's feed. */
internal data class FeedVideo(val id: String, val title: String, val channel: Channel, val by: String, val published: String, val description: String, val views: Long = 0)

/**
 * Films and series that their rights holders show for nothing on YouTube. The lists are YouTube's public feeds,
 * which need no key, name the last fifteen videos of a playlist and tell how often each was watched; [playlists] knows
 * all of a series where a server has a key. The video itself is only ever played by
 * YouTube's own embedded player, and never kept.
 */
class YouTubeFilms(
    private val fetch: Fetch,
    private val playlists: WholePlaylists = WholePlaylists { null },
    private val now: () -> Instant = Instant::now,
) : FilmSource {
    override suspend fun shelf(shelf: Shelf, page: Int): List<Title> {
        if (page > 1) return emptyList()
        if (shelf.series) return if (shelf.ranking == null) shows(Show.entries) else ranked(shelf.ranking)
        if (shelf.ranking != null) {
            val films = feeds(allFilms).flatten().filter(::isWholeFilm).distinctBy { it.id }
            return films.sortedByDescending { score(it, shelf.ranking) }.map(::title).distinctBy { it.name.lowercase() }.take(RankedFilms)
        }
        val lists = feeds(shelf.playlists)
        val films = if (shelf.newest) lists.flatten().sortedByDescending { it.published } else alternate(lists)
        return films.filter(::isWholeFilm).distinctBy { it.id }.map(::title).distinctBy { it.name.lowercase() }
    }

    override suspend fun search(words: String, page: Int): List<Title> {
        val terms = Regex("[\\p{L}\\p{M}\\p{N}]+").findAll(words.lowercase()).map { it.value }.toList()
        if (page > 1 || terms.isEmpty()) return emptyList()
        val shows = Show.entries.filter { show -> terms.all { it in show.title.lowercase() } }
        val films = feeds(allFilms).flatten().filter(::isWholeFilm).distinctBy { it.id }
        // The words of a description also name films that are only advertised there, so only its title counts.
        val found = films.filter { film -> film.title.lowercase().let { title -> terms.all { it in title } } }
        return (if (shows.isEmpty()) emptyList() else shows(shows)) + found.map(::title)
    }

    override suspend fun similar(title: Title): List<Title> {
        if (Source.of(title.id) == Source.YouTubeSeries) return shows(Show.entries).filter { it.id != title.id }
        val id = title.id.removePrefix(Source.YouTube.prefix)
        val shelves = Shelf.entries.filter { it.playlists.isNotEmpty() }
        val lists = feeds(shelves.flatMap { it.playlists }.distinct())
        val near = lists.filter { list -> list.any { it.id == id } }.ifEmpty { lists.take(1) }
        return alternate(near).filter { it.id != id && isWholeFilm(it) }.distinctBy { it.id }.map(::title)
    }

    override suspend fun details(id: String): TitleDetails? {
        if (Source.of(id) == Source.YouTubeSeries) return series(id.removePrefix(Source.YouTubeSeries.prefix))
        val video = id.removePrefix(Source.YouTube.prefix)
        if (!VideoId.matches(video)) return null
        // Says whether it is still there and may be embedded, and whose it is: the id may come from another phone.
        val about = try {
            Json.parseToJsonElement(fetch.one("$Site/oembed?format=json&url=$Site/watch?v=$video")).jsonObject
        } catch (e: Refused) {
            return null
        }
        val owner = about["author_url"]?.jsonPrimitive?.contentOrNull?.let(Channel::ofPage) ?: return null
        val name = about["title"]?.jsonPrimitive?.contentOrNull ?: return null
        val by = about["author_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val known = known(video) ?: FeedVideo(video, name, owner, by, "", "")
        val title = title(known)
        return TitleDetails(title, known.description, by, listOf(episode(video, title.name)))
    }

    private suspend fun known(video: String): FeedVideo? =
        fetch.all(allFilms.map(::feed)).filterNotNull().firstNotNullOfOrNull { xml -> readFeed(xml).firstOrNull { it.id == video } }

    private suspend fun series(playlist: String): TitleDetails? {
        val show = Show.entries.firstOrNull { it.playlist == playlist } ?: return null
        val newest = fetch.all(listOf(feed(playlist))).single()?.let(::readFeed)
        val whole = playlists.of(playlist)?.let(::readWhole)
        if (newest == null && whole == null) throw IOException("YouTube can't be reached")
        // The server's list can be some hours old.
        val videos = (whole.orEmpty() + newest.orEmpty()).distinctBy { it.id }
        val episodes = episodes(show, videos)
        if (episodes.isEmpty()) return null
        return TitleDetails(title(show, videos), videos.firstOrNull { !Advert.containsMatchIn(it.title) }?.description.orEmpty(), videos.first().by, episodes)
    }

    private suspend fun shows(which: List<Show>): List<Title> = showFeeds(which).map { (show, videos) -> title(show, videos) }

    /** By what one of its newest episodes draws, so that a long series isn't ahead only for being long. */
    private suspend fun ranked(by: Ranking): List<Title> = showFeeds(Show.entries)
        .sortedByDescending { (_, videos) -> videos.map { score(it, by) }.average() }.map { (show, videos) -> title(show, videos) }

    private suspend fun showFeeds(which: List<Show>): List<Pair<Show, List<FeedVideo>>> =
        fetch.all(which.map { feed(it.playlist) }).also(::someAnswered).zip(which).mapNotNull { (xml, show) ->
            xml?.let(::readFeed)?.takeIf { it.isNotEmpty() }?.let { show to it }
        }

    /** What YouTube counts, for one put up yesterday as for one from years ago. */
    private fun score(video: FeedVideo, by: Ranking): Double = when (by) {
        Ranking.Ever -> video.views.toDouble()
        Ranking.Now -> {
            val since = try { OffsetDateTime.parse(video.published).toInstant() } catch (e: DateTimeException) { null }
            if (since == null) 0.0 else video.views / (Duration.between(since, now()).toHours() / 24.0).coerceAtLeast(1.0)
        }
    }

    private suspend fun feeds(playlists: List<String>): List<List<FeedVideo>> =
        fetch.all(playlists.map(::feed)).also(::someAnswered).map { it?.let(::readFeed).orEmpty() }

    private fun someAnswered(answers: List<String?>) {
        if (answers.isNotEmpty() && answers.all { it == null }) throw IOException("YouTube can't be reached")
    }

    internal companion object {
        val VideoId = Regex("[A-Za-z0-9_-]{11}")

        private const val RankedFilms = 30
        private val allFilms = Shelf.entries.flatMap { it.playlists }.distinct()

        /** Every playlist whose whole contents a server may be asked for. */
        val Series: List<String> = Show.entries.map { it.playlist }

        fun feed(playlist: String) = "$Site/feeds/videos.xml?playlist_id=$playlist"

        private val Entry = Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL)

        fun readFeed(xml: String): List<FeedVideo> = Entry.findAll(xml).mapNotNull { match ->
            val entry = match.groupValues[1]
            fun text(tag: String) = Regex("<$tag>(.*?)</$tag>", RegexOption.DOT_MATCHES_ALL).find(entry)?.groupValues?.get(1)?.let(::unescape)?.trim()
            FeedVideo(
                id = text("yt:videoId")?.takeIf(VideoId::matches) ?: return@mapNotNull null,
                title = text("title")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null,
                // A playlist may hold videos that belong to others.
                channel = text("yt:channelId")?.let(Channel::of) ?: return@mapNotNull null,
                by = text("name").orEmpty(),
                published = text("published").orEmpty(),
                description = text("media:description").orEmpty(),
                views = Regex("""<media:statistics\s+views="(\d+)"""").find(entry)?.groupValues?.get(1)?.toLongOrNull() ?: 0,
            )
        }.toList()

        /** What [WholePlaylists] answers, by the same rules as a feed; null for something else. */
        fun readWhole(json: String): List<FeedVideo>? {
            val videos = try { Json.parseToJsonElement(json) } catch (e: SerializationException) { null }.let { it as? JsonObject }?.get("videos") as? JsonArray ?: return null
            return videos.mapNotNull { one ->
                fun text(key: String) = ((one as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull?.trim()
                FeedVideo(
                    id = text("id")?.takeIf(VideoId::matches) ?: return@mapNotNull null,
                    title = text("title")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null,
                    channel = text("channel")?.let(Channel::of) ?: return@mapNotNull null,
                    by = text("by").orEmpty(), published = text("published").orEmpty(), description = text("description").orEmpty(),
                )
            }.takeIf { it.isNotEmpty() }
        }

        private fun unescape(text: String) = text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&")

        private val Advert = Regex("""\b(trailer|teaser|promo|coming soon)\b""", RegexOption.IGNORE_CASE)
        private val Piece = Regex("""\b(scenes?|songs?|jukebox|clips?|shorts?|in parts|movie parts|making of|interview|review)\b|#shorts""", RegexOption.IGNORE_CASE)

        private val Film = Regex("""movie|film|picture|cinema|\bhd\b|\b4k\b|मूवी|फ़?िल्म|फिल्म""", RegexOption.IGNORE_CASE)

        fun isWholeFilm(video: FeedVideo) = Film.containsMatchIn(video.title) && !Advert.containsMatchIn(video.title) && !Piece.containsMatchIn(video.title)

        /** One of each list in turn. */
        private fun <T> alternate(lists: List<List<T>>): List<T> = (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { at -> lists.mapNotNull { it.getOrNull(at) } }

        private fun picture(video: String) = "https://i.ytimg.com/vi/$video/hq720.jpg"

        private fun title(video: FeedVideo): Title {
            val (name, year) = filmName(video.title, video.published.take(4).toIntOrNull())
            return Title(Source.YouTube.prefix + video.id, name, year, poster = picture(video.id), page = "$Site/watch?v=${video.id}", by = video.by)
        }

        private fun title(show: Show, videos: List<FeedVideo>) = Title(
            Source.YouTubeSeries.prefix + show.playlist, show.title,
            poster = picture((videos.firstOrNull { !Advert.containsMatchIn(it.title) } ?: videos.first()).id),
            page = "$Site/playlist?list=${show.playlist}", by = videos.first().by,
        )

        private fun episode(video: String, name: String, season: Int? = null, number: Int? = null) =
            Episode(video, name, season, number, files = listOf(VideoFile(video, "$Site/watch?v=$video")))

        fun episodes(show: Show, videos: List<FeedVideo>): List<Episode> {
            val all = videos.filterNot { Advert.containsMatchIn(it.title) || "#shorts" in it.title.lowercase() }.distinctBy { it.id }
                .map { video -> episodeName(video.title).let { episode(video.id, it.name, it.season ?: show.season, it.number) } }
            return if (all.all { it.number != null }) all.sortedBy { it.number } else all
        }

        private val Marker = Regex("""\b(?:full\s+)?e(?:p(?:isode)?)?[ .#-]*(\d{1,4})\b""", RegexOption.IGNORE_CASE)
        private val SeasonMark = Regex("""\bs(?:eason)?[ .-]*(\d{1,2})\b""", RegexOption.IGNORE_CASE)

        /** "Cubicles S2 | EP03 - The Bell Curve ft. Someone" is the third, called "The Bell Curve". */
        fun episodeName(title: String): EpisodeName {
            val mark = Marker.find(title)
            val after = mark?.let { title.substring(it.range.last + 1) }.orEmpty().trimStart()
            val named = if (after.startsWith("|")) "" else after.split('|', '｜').first()
            val name = tidy(named.split(Regex("""\s[Ff]t\b\.?""")).first()).ifEmpty { tidy(title.split('|', '｜').first()) }
            return EpisodeName(name, SeasonMark.find(title)?.groupValues?.get(1)?.toInt(), mark?.groupValues?.get(1)?.toInt())
        }

        private val Year = Regex("""[(\[]\s*((?:18|19|20)\d\d)\s*[)\]]""")
        private val BareYear = Regex("""^(.{2,}?)\s+((?:19|20)\d\d)\s*(?=$|[-–:])""")

        // What is said about a film after its name.
        private val Praise = Regex(
            """[(\[{]\s*(?:full|hd|4k|uhd|english sub|eng sub|hindi)|\bfull\s+(?:\w+\s+){0,3}(?:movie|film)|\b(?:new\s+)?hindi\s+dubbed|\bdubbed\b|\bnew\s+(?:released|south|hindi|bollywood)|\bsouth\s+(?:new|superhit|indian|movie)|\bsuperhit\b|\bofficial\b|\b4k\b|\bhd\b|साउथ|फुल""",
            RegexOption.IGNORE_CASE,
        )

        // "So-and-so's Best Action Film - Name": the name comes after.
        private val Hype = Regex("""['’]s\s|^\W*(?:best|most|must|\d0s)\b|की\s.*(?:मूवी|फ़?िल्म|फिल्म)""", RegexOption.IGNORE_CASE)
        private val Actor = Regex("""\p{Lu}+ \p{Lu}+""")

        /**
         * The film's name out of what the video is called, and its year. A year no older than the upload
         * ([published]) says when it was put up, not when it was made.
         */
        fun filmName(video: String, published: Int?): Pair<String, Int?> {
            val said = video.map { if (it in '०'..'९') '0' + (it - '०') else it }.joinToString("")
            val parts = said.split('|', '｜').map(::tidy).filter { it.length > 1 }
            var name = parts.firstOrNull() ?: said
            // "NICOLAS CAGE | Grand Isle | FULL MOVIE": who is in it stands first.
            if (Actor.matches(name) && "FULL MOVIE" in parts) name = parts.drop(1).firstOrNull { it != "FULL MOVIE" } ?: name
            if (Hype.containsMatchIn(name)) name.split(" - ").getOrNull(1)?.let(::tidy)
                ?.takeIf { it.length > 1 && ',' !in it && !Hype.containsMatchIn(it) && Praise.find(it)?.range?.first != 0 }?.let { name = it }
            name = tidy(Year.replace(name, "\u0000").substringBefore('\u0000').takeIf { tidy(it).length > 1 } ?: Year.replace(name, " "))
            Praise.find(name)?.takeIf { tidy(name.take(it.range.first)).length > 1 }?.let { name = tidy(name.take(it.range.first)) }
            val bare = BareYear.find(name)
            if (bare != null) name = bare.groupValues[1]
            val year = (Year.find(said)?.groupValues?.get(1) ?: bare?.groupValues?.get(2))?.toInt()
            return tidy(name).ifEmpty { video.trim() } to year?.takeIf { published == null || it < published }
        }

        /** Without pictures and hash signs, or marks left hanging at the ends. */
        private fun tidy(text: String) = text.replace(Regex("""[\p{So}\p{Cs}\p{Cf}#]+"""), " ").replace(Regex("\\s+"), " ").trim(' ', '-', '–', '—', ':', ',', '.', '|', '!')
            .let { if (it.count { c -> c == '(' } > it.count { c -> c == ')' }) it.substringBeforeLast('(').trim() else it }
    }
}
