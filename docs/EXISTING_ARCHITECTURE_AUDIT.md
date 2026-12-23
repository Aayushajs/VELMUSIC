# Existing architecture audit

Audit date: 23 December 2026, at commit `3a5f2b9` (app version 1.3.3). Based on the source code. What was actually run is recorded in [LOCAL_SETUP_REPORT.md](LOCAL_SETUP_REPORT.md).

## Overview

Shiny is a native Android music player: 885 Kotlin files, about 191,000 lines, in Jetpack Compose. Most of the product runs on the phone. Two small Cloudflare Workers add accounts, friends and Listen Together.

```
Android app
 ├─ YouTube Music (private API) ........ search, catalogue, audio
 ├─ Lyrics, artwork, chart services .... many third-party sources
 ├─ Room database + DataStore .......... library, history, settings (on the phone)
 ├─ shiny-social Worker ── D1 .......... accounts, friends, now playing, shared playlists
 └─ shiny-together Worker ── Durable Objects ... listening rooms over WebSocket
```

There is no server copy of a user's library, favourites or playlists, apart from playlists they share by link.

## Android app

| Area | Implementation |
| :-- | :-- |
| UI | Compose, single `MainActivity`, own "Liquid" design system in `ui/liquid` |
| Structure | One ViewModel per screen, Hilt for dependency injection, coroutines and Flow |
| Player | `playback/MusicService.kt`, a Media3 1.7.1 `MediaLibraryService` with ExoPlayer |
| UI to player | `PlayerConnection.kt` |
| Caches | Two Media3 `SimpleCache` stores: a streaming cache (1 GB by default) and downloads |
| Database | Room, schema version 47: songs, artists, albums, playlists, lyrics, history, recommendations |
| Settings | DataStore, keys in `core/.../PreferenceKeys.kt` |
| Background work | WorkManager, Media3 download service |
| Networking | OkHttp and Ktor |
| Versions | Kotlin 2.3.10, AGP 9.0.0, Gradle 9.3.1, JDK 21, min SDK 26, target SDK 36 |

`MusicService.kt` is 5,638 lines and holds playback, crossfade, error recovery and more. It is the riskiest file to change.

### Modules

| Module | Role |
| :-- | :-- |
| `app` | UI, services, features |
| `core` | Models, database, preferences |
| `playback` | Queues, equaliser, audio processing, sleep timer |
| `youtube` | YouTube Music client |
| `lyrics/*` | Lyrics engine and seven sources |
| `artwork/*` | Animated artwork and artist video |
| `recognition` | Song recognition |
| `baselineprofile` | Startup performance profiles |

### Build variants

ABI (`universal`, `arm64`, `armeabi`, `x86`, `x86_64`) × `foss` or `gms` × `debug` or `release`. Only `gms` includes Google sign-in, Firebase and Cronet.

## Music, search and library

- **Search and catalogue:** `youtube/.../YouTube.kt` covers search, suggestions, albums, artists, playlists, charts, moods, home and related songs.
- **Discovery:** Home and New screens combine YouTube data, Apple's public chart feeds and an on-device recommendation engine.
- **Playback:** `YTPlayerUtils.kt` resolves an audio stream. Optional lossless sources sit in `playback/lossless`.
- **Favourites and playlists:** stored in Room, and can sync with a signed-in YouTube Music account.
- **Lyrics:** timed line by line, and word by word where a source provides it.

Provider terms are covered in [MUSIC_PROVIDER_ANALYSIS.md](MUSIC_PROVIDER_ANALYSIS.md).

## Backend

### `shiny-social` (`server/src`)

Storage is Cloudflare D1 with seven tables: `users`, `sessions`, `presence`, `friends`, `friend_requests`, `shared_playlists`, `share_limits`.

| API | Purpose |
| :-- | :-- |
| `POST /v1/auth/google` | Exchanges a Google ID token for a session |
| `POST /v1/auth/dev` | Local testing only, off unless `ALLOW_DEV_LOGIN=true` |
| `DELETE /v1/auth/session` | Sign out |
| `GET`, `PATCH`, `DELETE /v1/me` | Profile, username, sharing mode, delete account |
| `GET /v1/usernames/check` | Username availability |
| `PUT`, `DELETE /v1/presence` | Now playing |
| `GET /v1/friends`, `DELETE /v1/friends/:name` | Friends and what they are playing |
| `/v1/friends/requests…` | Send, accept, cancel |
| `GET /v1/users/:name` | Public profile |
| `POST /v1/playlists`, `GET /v1/playlists/:id` | Playlist share links |

It also serves the website, profile pages, badges and invite pages.

**Authentication:** the Worker verifies the Google token's signature, issuer and audience. It then issues a random token, stores only its SHA-256 hash, and expires it after 180 days.

### `shiny-together` (`server/together`)

Each room is one Durable Object named by a six-character code. It uses WebSocket hibernation, so an idle room costs little. The protocol is documented in [PROTOCOL.md](../server/together/PROTOCOL.md) and the code matches it, except that the document does not mention the per-member rate limits.

| Direction | Messages |
| :-- | :-- |
| Everyone to server | `hello`, `ping`, `add`, `remove`, `vote`, `skip`, `control`, `react`, `chat`, `mode`, `rename`, `leave` |
| Host to server | `playback`, `queue`, `approve`, `deny`, `kick`, `host`, `settings`, `end` |
| Server to clients | `welcome`, `waiting`, `denied`, `room`, `playback`, `queue`, `votes`, `skip`, `react`, `chat`, `add`, `added`, `remove`, `request`, `request.cancel`, `control`, `notice`, `removed`, `ended`, `left`, `pong`, `error` |

## Listen Together

- **The host's phone is in charge.** It reports its song and position on each change, and every 5 seconds while playing.
- **No audio goes through the server.** Each phone streams the song itself. A guest can also join as a remote control without playing.
- **Shared clock.** Phones estimate server time from ping round trips and trust the fastest one (`TogetherClock`).
- **Drift correction** (`TogetherSyncPolicy`): up to 35 ms is ignored, up to 1 second is corrected by playing 1.5–5% faster or slower, and beyond that the phone seeks.
- **Guest control is off by default.** When the host allows it, play, pause, seek, next and previous go to the host's phone, which applies them.
- **Reconnects** retry with increasing delays and resume the same member. If the host is gone for 45 seconds, the longest-present member becomes host.

Limits that matter for a couples app:

| Limit | Where |
| :-- | :-- |
| Rooms hold up to 32 people, not exactly two | `MAX_MEMBERS` |
| Rooms are not tied to accounts; the code plus host approval is the only gate | `hello()` |
| An empty room and its chat are deleted after 15 minutes | `EMPTY_ROOM_TTL_MS` |
| A guest in a two-person room can never pass a skip vote: it needs two votes and the host does not vote | `skipState()`, `onSkip()` |
| If the host's app stops, playback has no authority until handover | `promoteHost()` |

## Chat and notifications

- **Chat** exists only inside a live room: text up to 500 characters, replies, and the last 60 messages. There is no private messaging, media, typing indicator or read receipt.
- **Notifications are all local:** media controls, downloads, app updates, song recognition, and "someone wants to join". There is no push messaging. Firebase Cloud Messaging is not a dependency, so a closed app cannot be reached.

## Firebase

`gms` builds only, and only with your own `app/google-services.json`. It provides Google sign-in configuration, Analytics and Crashlytics. Firestore, Realtime Database, Firebase Auth and Cloud Messaging are not used.

## Configuration

| Name | Where | Needed for |
| :-- | :-- | :-- |
| `sdk.dir` | `local.properties` | Any build |
| `LASTFM_API_KEY`, `LASTFM_SECRET` | `local.properties` or environment | Last.fm, optional |
| `google-services.json` | `app/` | Google sign-in and Firebase |
| `SHINY_KEYSTORE_PATH`, `SHINY_KEYSTORE_PASSWORD` | environment | Release builds |
| `shiny.together.url` | `gradle.properties` | Listening room server |
| `shiny.sourceCodeUrl` | `gradle.properties` | Source link shown in the app |
| `ALLOW_DEV_LOGIN` | `server/.dev.vars` | Local login only |
| `GOOGLE_CLIENT_IDS`, `WEB_BASE`, `TOGETHER_BASE`, `ANDROID_CERT_SHA256` and others | `server/wrangler.toml` | Deployment |

## Risks

1. **Music source.** Full playback depends on private YouTube endpoints, which conflicts with YouTube's terms and can break at any time.
2. **Upstream services.** Default builds talk to the original author's servers, and the updater checks the original author's GitHub releases.
3. **Third-party add-ons.** The app can download and run JavaScript modules from URLs a user adds. They run in a restricted QuickJS sandbox, but consider removing this from a couples product.
4. **Cleartext traffic** is allowed app-wide in `network_security_config.xml`, so the local server works. Limit it to debug builds.
5. **Development dependencies.** `npm audit` reports nine issues, all in the local tooling. Production dependencies report none.
6. **CI does not run the tests.** It only builds.

## Making it your own

The items below belong to the original project. Replace them before giving anyone your version.

| Item | Where |
| :-- | :-- |
| App name | `app/src/main/res/values/app_name.xml`, and "Shiny" in about 100 translation files |
| Icon and splash | `app/src/main/res/mipmap-*` and drawables |
| Application ID `com.shiny.music` | `app/build.gradle.kts` |
| Link scheme `shinymusic://` and domain `shinymusic.in` | Manifest, `ShinyLinks.kt`, both Workers |
| Listening room server | `gradle.properties` |
| Worker names, routes, D1 ID, Google client ID | `server/wrangler.toml`, `server/together/wrangler.toml` |
| Update checks | `shinymusic/updater/ShinyUpdater.kt` |
| Discord application ID | `app/build.gradle.kts` |
| Signing key and Firebase project | Create your own |
| Git remote | `origin` still points to `lastdaytheOG/Shiny` |

Changing the application ID is enough to install as a separate app. Renaming the code package `com.shiny.music` touches 784 files, gives users nothing, and makes upstream fixes harder to merge.

### What the licence requires

The project is GPL-3.0. You may rename, change and sell it, on these conditions:

- `LICENSE`, `NOTICE` and the copyright notices in source files stay. `UpstreamNoticesTest` checks some of them.
- Your version is marked as modified, with a date.
- Everyone who receives the app can get its complete source under GPL-3.0. A closed-source release is not possible without agreement from every copyright holder.

GPL and proprietary music SDKs can conflict. Get legal advice before shipping the Spotify or Apple Music SDK inside this codebase.
