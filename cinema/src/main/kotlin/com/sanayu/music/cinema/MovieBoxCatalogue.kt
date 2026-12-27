package com.sanayu.music.cinema

/**
 * Optional hook allowing an authorized integration to supply verified [TitleDetails] without
 * coupling the UI or playback layer to a specific backend contract.
 */
fun interface MovieBoxDetailsResolver {
    suspend fun resolve(subjectId: String, detailPath: String): TitleDetails?
}

/**
 * Opt-in MovieBox H5 catalogue adapter.
 * - Uses the live-verified `GET /wefeed-h5api-bff/home` endpoint for home discovery & categorized rows.
 * - Uses the live-verified `GET /wefeed-h5api-bff/detail` and `GET /subject/download` endpoints when
 *   no custom [detailsResolver] is supplied, strictly honoring `adUnlockRequired`, `isForbid`,
 *   `vipLocked`, and `limited` flags and filtering trailer/preview URLs out of playable candidates.
 * - Search (`POST /subject/search`) remains gated on a legitimate authorized token.
 */
class MovieBoxCatalogue(
    private val h5: MovieBoxH5Client,
    private val detailsResolver: MovieBoxDetailsResolver? = null,
    private val h5ApiBaseUrl: String = MediaServiceRegistry.DEFAULT_H5_API_BASE_URL,
    private val h5HomeHostParam: String = MediaServiceRegistry.DEFAULT_WEB_FRONTEND_HOST,
) : FilmSource {
    /** Fetches the verified public H5 home feed mapped to Cinema [Title]s. */
    suspend fun home(): List<Title> {
        if (detailsResolver == null) return emptyList()
        return when (val result = h5.homeEnvelope(h5HomeHostParam)) {
            is MovieBoxResult.Success -> result.value.subjects.map(::title)
            is MovieBoxResult.HttpFailure -> throw java.io.IOException("MovieBox H5 answered ${result.response.status}")
            is MovieBoxResult.Blocked -> throw java.io.IOException("MovieBox H5 blocked: ${result.reason}")
            is MovieBoxResult.Error -> throw java.io.IOException("MovieBox H5 error: ${result.error}")
        }
    }

    /** Fetches categorized operating rows from the verified public H5 home feed. */
    suspend fun homeRows(): List<Pair<String, List<Title>>> = when (val result = h5.homeEnvelope(h5HomeHostParam)) {
        is MovieBoxResult.Success -> result.value.movieRows.map { row ->
            row.title.orEmpty() to row.subjects.map(::title)
        }.filter { it.first.isNotBlank() && it.second.isNotEmpty() }
        is MovieBoxResult.HttpFailure -> throw java.io.IOException("MovieBox H5 answered ${result.response.status}")
        is MovieBoxResult.Blocked -> throw java.io.IOException("MovieBox H5 blocked: ${result.reason}")
        is MovieBoxResult.Error -> throw java.io.IOException("MovieBox H5 error: ${result.error}")
    }

    override suspend fun shelf(shelf: Shelf, page: Int): List<Title> {
        if (page > 1 || shelf != Shelf.Popular) return emptyList()
        return home()
    }

    override suspend fun search(words: String, page: Int): List<Title> {
        if (words.isBlank() || detailsResolver == null) return emptyList()
        return when (val found = h5.search(MovieBoxH5Search(words, page))) {
            is MovieBoxResult.Success -> found.value.items.map(::title)
            is MovieBoxResult.HttpFailure -> throw java.io.IOException("MovieBox H5 answered ${found.response.status}")
            is MovieBoxResult.Blocked -> throw java.io.IOException("MovieBox H5 blocked: ${found.reason}")
            is MovieBoxResult.Error -> throw java.io.IOException("MovieBox H5 error: ${found.error}")
        }
    }

    override suspend fun similar(title: Title): List<Title> = emptyList()

    /**
     * Resolves details via [detailsResolver] when provided, or directly from the live-verified H5
     * `/detail` + `/subject/download` endpoints while refusing restricted/VIP/trailer candidates.
     */
    override suspend fun details(id: String): TitleDetails? {
        val raw = id.removePrefix(Source.MovieBox.prefix)
        val sep = raw.indexOf(':')
        if (sep <= 0 || sep >= raw.lastIndex) return null
        val subjectId = raw.substring(0, sep)
        val detailPath = raw.substring(sep + 1)

        detailsResolver?.let { return it.resolve(subjectId, detailPath) }

        val detail = (h5.detail(detailPath) as? MovieBoxResult.Success)?.value ?: return null
        val subject = detail.subject
        val creator = detail.stars.firstOrNull { it.character.equals("Director", ignoreCase = true) }?.name
            ?: detail.stars.take(3).joinToString(", ") { it.name }

        val episodes = if (detail.seasons.isEmpty()) {
            listOf(episodeFor(detail, season = 0, number = 0))
        } else {
            buildList {
                detail.seasons.forEach { season ->
                    val count = season.maxEpisode.coerceAtLeast(if (season.seasonNumber == 0) 1 else 0)
                    if (season.seasonNumber == 0) {
                        add(episodeFor(detail, season = 0, number = 0))
                    } else {
                        for (ep in 1..count) {
                            add(
                                Episode(
                                    key = MovieBoxEpisodeSelector(subjectId, detailPath, season.seasonNumber, ep).episodeKey,
                                    name = "Episode $ep",
                                    season = season.seasonNumber,
                                    number = ep,
                                    seriesId = "${Source.MovieBox.prefix}$subjectId:$detailPath",
                                ),
                            )
                        }
                    }
                }
            }
        }
        return TitleDetails(
            title = title(subject),
            description = subject.description.orEmpty(),
            creator = creator,
            episodes = episodes,
        )
    }

    /** Resolves unlocked, non-trailer playable files and captions for one specific episode. */
    suspend fun resolveEpisodePlayback(detail: MovieBoxDetailResponse, season: Int, episode: Int): Episode {
        val selector = MovieBoxEpisodeSelector(detail.subject.subjectId, detail.subject.detailPath, season, episode)
        val dl = (h5.downloadInfo(selector) as? MovieBoxResult.Success)?.value
        val playable = dl?.playableCandidates(detail).orEmpty()
        val files = playable.map { item ->
            VideoFile(
                name = "${item.resolution}p.${item.format.lowercase().ifBlank { "mp4" }}",
                url = item.url,
                bytes = item.sizeBytes,
                height = item.resolution,
                bitrate = if (item.durationSec > 0 && item.sizeBytes > 0) item.sizeBytes * 8 / item.durationSec else 0L,
                mediaType = MediaStreamType.from(item.url, null),
                expectedMediaId = "${Source.MovieBox.prefix}${detail.subject.subjectId}:${detail.subject.detailPath}",
                expectedEpisodeKey = selector.episodeKey,
            )
        }
        val subtitles = if (playable.isEmpty()) emptyList() else dl?.captions?.map(MovieBoxCaption::toSubtitle).orEmpty()
        return Episode(
            key = selector.episodeKey,
            name = if (season > 0 || episode > 0) "Episode $episode" else detail.subject.title,
            season = season.takeIf { it > 0 },
            number = episode.takeIf { it > 0 },
            durationMs = (playable.firstOrNull()?.durationSec ?: detail.subject.durationSec).toLong() * 1000L,
            files = files,
            subtitles = subtitles,
            seriesId = "${Source.MovieBox.prefix}${detail.subject.subjectId}:${detail.subject.detailPath}",
        )
    }

    private suspend fun episodeFor(detail: MovieBoxDetailResponse, season: Int, number: Int): Episode =
        if (detail.isAccessRestricted) {
            Episode(
                key = MovieBoxEpisodeSelector(detail.subject.subjectId, detail.subject.detailPath, season, number).episodeKey,
                name = detail.subject.title,
                season = season.takeIf { it > 0 },
                number = number.takeIf { it > 0 },
                durationMs = detail.subject.durationSec.toLong() * 1000L,
                files = emptyList(),
                subtitles = emptyList(),
            )
        } else {
            resolveEpisodePlayback(detail, season, number)
        }

    private fun title(subject: MovieBoxSubject): Title = Title(
        id = "${Source.MovieBox.prefix}${subject.subjectId}:${subject.detailPath}",
        name = subject.title,
        year = subject.releaseDate?.take(4)?.toIntOrNull(),
        subjects = subject.genre.orEmpty().split(',').map(String::trim).filter(String::isNotEmpty),
        poster = subject.coverUrl.orEmpty(),
        page = "${h5ApiBaseUrl.trimEnd('/')}/detail" + query(mapOf("detailPath" to subject.detailPath)),
        by = "MovieBox",
        backdrop = subject.backdropUrl,
        rating = subject.rating,
        mediaKind = subject.mediaKind,
    )
}
