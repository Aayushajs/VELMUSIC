# New architecture

What the evolution adds to [ARCHITECTURE.md](ARCHITECTURE.md). The wire format is in [PROTOCOL.md](../server/together/PROTOCOL.md), what works and what doesn't in [IMPLEMENTATION_TRACKER.md](IMPLEMENTATION_TRACKER.md).

## Parts

| Part | Where | What it does |
| :-- | :-- | :-- |
| Film catalogue | `:cinema` (`Films`, `FilmSource`, `YouTubeFilms`, `ArchiveCatalogue`, `WikimediaFilms`, `PublicReleases`) | Every source behind one interface. An id's prefix names its source; `Source.keeps` says whether its films may be downloaded. No Android code. Who is asked, and what they need: [FILM_PROVIDERS.md](FILM_PROVIDERS.md). |
| Films on the phone | `watch/CinemaRepository`, `watch/CinemaDownloads`, `CinemaDao` | Details kept for offline use, watchlist, progress, download queue. |
| Player | `watch/CinemaPlayer`, `watch/CinemaPlayerActivity`, `ui/liquid/watch/` | Its own ExoPlayer for files, YouTube's embedded player (`YouTubePlayer`, a Media3 `SimpleBasePlayer`) for what is only shown there, and its own activity. The music service is never touched; audio focus decides who is heard. |
| Watch party | `watch/WatchParty`, `watch/WatchSync`, `server/together/src/watch.js` | The room's side of a film, and how a player keeps up with it. |
| Phone to phone | `watch/DirectShare`, `watch/DirectWire`, `watch/LocalVideos` | A film of one's own, streamed or copied to someone on the same Wi-Fi or hotspot. |
| Avatars | `avatar/` | A face drawn from 15 small numbers. |
| Connection | `network/NetworkQuality` | Excellent, good, weak or offline, for covers, video and retries. |

## Films

```
Internet Archive ──search/metadata──▶ :cinema ──▶ CinemaRepository ──▶ Room (cinema_title, cinema_progress)
       └────────────video file──────▶ CinemaPlayer (stream)  or  CinemaDownloadWorker (file + MD5 check)
```

- Only items whose uploader declared a public-domain or Creative Commons licence are shown. The page names the licence and links to the source.
- One file per episode is chosen by `Episode.pick` from the measured speed; three stalls in 90 seconds move to a smaller one. Archive files are plain MP4, so this changes files, it isn't HLS or DASH.
- Downloads run one at a time in WorkManager, continue with a `Range` request, stop before the phone is full, and are checked against the Archive's MD5.

### Database, version 48

| Table | Key | Holds |
| :-- | :-- | :-- |
| `cinema_title` | `id` | Name, details as JSON, when it was saved to the watchlist |
| `cinema_progress` | `titleId, episodeKey` | Position, length, finished |
| `cinema_download` | `titleId, episodeKey` | File, size, state, why it failed |

`MIGRATION_47_48` only creates these three tables.

## Watching together

The server holds one state per room: what is on, a position at a moment of its own clock, the speed, and whether it plays. A phone works out where the film should be and corrects itself (`WatchSync.fix`): up to 250 ms is left alone, up to 2.5 s is caught up by playing slightly faster or slower, more is a jump. After a jump it waits longer before the next, so that a slow line doesn't jump, load and jump again.

Whoever put the film on leads. If they drop, the one who has watched longest does, until they are back. A phone that pauses for itself, or gets a call, falls out of step alone and can catch up.

A linked pair uses its own private room, and the pair's chat stays the pair's chat. The invitation is a chat message.

## Phone to phone

```
B ──signal ask──▶ room ──▶ A: "Allow?" ──signal offer (addresses, port, key)──▶ room ──▶ B
B ◀════════════ TCP, AES-256-GCM blocks of 128 KB ════════════▶ A
```

- Nothing is sent until the person who has the film allows it, for each asking.
- The room passes on the addresses and the key, never the film. The key is new each time the film is opened, and each connection derives its own from it.
- `DirectWire.neighbour` only accepts private IPv4 addresses, so nobody can make a phone connect to the internet.
- A copy goes on where it stopped, checks free space first, and is compared with the original's fingerprint at the end.
- The key passes through the room server, so this protects against others on the Wi-Fi, not against whoever runs the server.
- The film is played as it is. A phone that can't decode it says so; nothing is converted.

**WebRTC and TURN are not built.** Phones on different networks can't reach each other this way. That needs a WebRTC library (native code for each ABI) and a TURN relay, which costs money for every gigabyte. `DirectShare` is where it would go: a second way to give `DirectOffer.connect` a connection.

## Avatars

`Avatar.code` is a version and 15 choices, for example `1.3.0.2.0…`. Phones draw it themselves, so it costs about 30 bytes, is sharp at any size, and needs no picture storage. New parts are only added at the end, so old and new apps read each other's. All artwork is drawn in code for this app (`AvatarDrawing.kt`).

## Older apps and servers

Every message is optional. A client sends `watch.*`, `avatar` and `signal` only when `welcome.features` (or the pair's `hello.features`) lists them. With a server from before, a watch party says that the server needs an update and everything else works as it did.
