# Existing system audit

What Sanayu had at commit `4038a59`, before the evolution described in [PRODUCT_EVOLUTION_PLAN.md](PRODUCT_EVOLUTION_PLAN.md). The specification calls the product VELMUSIC; the app, its package and its screens are called Sanayu, and that name stays.

## Size and shape

About 155,000 lines of Kotlin in 17 Gradle modules, and 3,300 lines of JavaScript in two Cloudflare Workers.

| Area | Where | State |
| :-- | :-- | :-- |
| Design system | `ui/liquid` | One system ("Liquid"), with colour, type and glass tokens. Dark and AMOLED palettes exist. |
| Navigation | `ui/screens/NavigationBuilder.kt`, `ui/liquid/shell` | One activity, one `NavHost`, five tabs. |
| Playback | `playback/MusicService.kt`, `:playback` | Media3 1.7.1 with retry, stream-URL cache, loading states (`Waiting.kt`). |
| Downloads | `ExoDownloadService`, `downloads/` | Songs only, through Media3's `DownloadManager`. |
| Database | `:core`, Room version 47 | 22 tables, exported schemas, hand-written migrations since 28. |
| Rooms | `together/`, `server/together` | Durable Object per room. Server clock, host-led playback, queue, votes, chat, reactions, push, reconnect tokens, host handover. |
| Couples | `partner/`, `server/together/src/pair.js` | One Durable Object per pair: chat, photos, voice, moods, dates, a private room. |
| Social | `social/`, `server/src` | Google sign-in, friends, profiles, shared playlists. |
| Scanner | `recognition/`, `:recognition` | Result, history, tile and widget. A result could not be sent to anyone in the app. |

## Findings

1. **Side margins.** `PageMargin` is 20 dp and used 242 times in 46 files, while panels and sheets use 16 dp. On a 360 dp phone the pages lose 11% of their width and don't line up with the panels in them. One private copy of the token lives in `CustomizationStudio.kt`.
2. **Song picker** (`TogetherAddSongs.kt`). A song was sent on the first tap, there were no filters, a failed search looked the same as an empty one, and the height was fixed at 460 dp whatever the phone.
3. **Scanner.** The result screen offers only play and listen again.
4. **Chat bubbles** appear without movement; the typing state is a line of text in the title bar.
5. **People** are initials on a colour. There is no picture of a person anywhere in rooms or chat.
6. **Network.** The app knows online from offline, not good from weak.
7. **Video.** `video/` only lines up a song with its music video. There is no film or series, no video player screen, and no picture-in-picture.
8. **Server.** Rooms follow one host's music player. Nothing holds a position for a video, but the clock, membership and reconnect parts are what a watch party needs. An unknown message type is answered with an error and ignored, so old and new clients can share a room.
9. **Tests.** 870 app unit tests and four server suites pass. CI is stopped by a billing lock on the GitHub account.

## Kept as it is

Music playback, partner linking, Listen Together's protocol, the scanner engine, the providers, the signing setup and the deployed server. All server additions are optional messages.
