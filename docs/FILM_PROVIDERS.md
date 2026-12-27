# Film providers

Where Cinema gets its films and facts, and what each place asks for. Nobody who uses the app enters a key, a token or
an account for any of them. Checked on 27 December 2026 from a network in India; "answer" is what came back to a request
without credentials.

## Used, without credentials

| Provider | Endpoint | Answer | Used for |
|---|---|---|---|
| YouTube | `youtube.com/feeds/videos.xml`, `/oembed` | 200 | Films and series of the rights holders listed in `YouTubeFilms`; played in YouTube's own player |
| Internet Archive | `archive.org/advancedsearch.php`, `/metadata/{id}` | 200 | Films and series with a free licence; played and downloaded |
| Wikidata | `query.wikidata.org/sparql` | 200 | Which free films there are: name, year, length, genre, director, poster |
| Wikimedia Commons | `commons.wikimedia.org/w/api.php` | 200 | Those films' files in several sizes, their licence and subtitles; played and downloaded |
| Blender | `video.blender.org/api/v1/video-playlists/{id}/videos`, `/videos/{id}`, `/captions` | 200 | Blender's open movies in several sizes, with subtitles; played, and downloaded where Blender allows it |
| Apple | `itunes.apple.com/{country}/rss/topmovies` | 200 | Not shown now: its films open in Apple TV, not here |
| TVmaze | `api.tvmaze.com/schedule/web`, `/search/shows`, `/shows/{id}` | 200 | Not shown now: facts only, nothing to play |

What they ask for instead of a key:

- Wikimedia answers 403 to a program that doesn't say who it is, `okhttp` included. `SharedHttp` names the app to
  Wikimedia's hosts, for lists, pictures, video and downloads alike.
- TVmaze's facts are CC BY-SA: the sheet names it and links to its page. It allows about 20 requests in 10 seconds; a row
  takes seven, kept for 12 hours.

## No TMDB integration

TMDB, its API, its API token, and TMDB-based metadata fallback have been completely removed from Cinema (`NewReleases`,
`PublicReleases`, `NewReleasesUi`, and `MediaServiceRegistry`). Every discovery row runs directly against credential-free
public providers:

- **Trending, Most Watched**: the views YouTube's public feeds tell of the rights holders' films and series.
- **Classics People Watch This Week**: the Internet Archive's own count of the last week.
- **Playable Movies & Series**: Official rights holders on YouTube, Internet Archive, Wikimedia Commons/Wikidata, and Blender.

Cinema only lists what plays in the app.

## Optional, with a key on the server

| Provider | Needs | Adds |
|---|---|---|
| YouTube Data API v3 | `YOUTUBE_API_KEY`, a secret of the Together server | Every episode of a series; the public feed names fifteen |

## MovieBox H5 BFF (live observations 2026-12-27, disabled by default)

`MOVIEBOX_ENABLED` remains `false` by default and the app never mints tokens, emulates a private mobile client, or
bypasses access controls (`adUnlockRequired`, `vipLocked`, `limited`, `isForbid`). Live probes on `2026-12-27` against
the supplied H5 web API verified:

| Endpoint | Live Result | Notes |
|---|---|---|
| `GET /wefeed-h5api-bff/home?host=h5.aoneroom.com` | 200 OK (553 KB JSON) | Returns `platformList` (10) and `operatingList` (29 rows incl. banner, trending, free, regional & series rows) |
| `GET /wefeed-h5api-bff/detail?detailPath=...` | 200 OK | Returns `subject`, `stars`, `resource.seasons`, `dubs`, `trailer`, `adUnlockRequired`, `watchTimeLimit`, `isForbid` |
| `GET /wefeed-h5api-bff/subject/download?subjectId=...&detailPath=...&se=...&ep=...` | 200 OK | For `adUnlockRequired: true` items, returned the **23 s trailer URL** matching `trailer.videoAddress.url`. `MovieBoxDownloadResponse.playableCandidates()` strictly filters trailer duplicates and restricted/VIP flags |
| `POST /wefeed-h5api-bff/subject/search` | 400 `PARAMS_ERROR: invalid token` | Even with `/home` `Set-Cookie: token`; requires a legitimate authorized token |

Images returned by `/home` and `/detail` use `pbcdnw.aoneroom.com` (registered in `MediaServiceRegistry.cdnHosts`).
Playback stays gated on `MovieBoxAuthProvider`, `MovieBoxDetailsResolver`, verified authorization, and `MediaValidator`.

## Which one is asked

| What | First | When that fails or has nothing |
|---|---|---|
| Episodes of a series on YouTube | Public feed and Together server together | Whichever answers, and the episodes this phone already knew |
| Open movies | Blender | The Archive's copies |
| A row of the Archive's | Internet Archive | Wikimedia's films of that kind, its first page |
| Search | All at once | Each that fails is left out; a film the Archive has isn't listed again from Wikimedia |
| A Wikimedia film's page | Wikidata, that film alone | The lists kept on the phone |
| Any list | An answer up to 12 hours old, then the network | An older answer |

A Wikimedia film is shown only if its longest file is at least 60 % of the film's length (Commons also has trailers and
clips), it states a public-domain or Creative Commons licence, and, unless it is Creative Commons, it is from before 1978, or
before 1966 for an Indian film.

## Known gaps

- Wikidata's list takes about ten seconds the first time. A search doesn't wait more than five for it.
