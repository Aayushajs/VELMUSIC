<div align="center">

<img src="assets/banner.webp" alt="Sanayu: One song. Two hearts. Same moment." width="100%"/>

<p><b>A music app for two people who are far apart.</b><br/>
Link your phones, hear the same song at the same moment, and know when the other one is listening.</p>

<p>
<img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white"/>
<img alt="Kotlin and Jetpack Compose" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white"/>
<img alt="Cloudflare Workers" src="https://img.shields.io/badge/Server-Cloudflare%20Workers-F38020?logo=cloudflare&logoColor=white"/>
<a href="LICENSE"><img alt="License GPL-3.0" src="https://img.shields.io/badge/License-GPL--3.0-blue"/></a>
</p>

<p>
<a href="#features">Features</a> ·
<a href="#status">Status</a> ·
<a href="#how-it-works">How it works</a> ·
<a href="#build-from-source">Build</a> ·
<a href="#credits">Credits</a>
</p>

</div>

## Features

### For the two of you
- **One code, once.** Link two phones with a six-letter code. After that your room is always open.
- **Same song, same moment.** What one plays, both hear. Both can change the song, pause, seek and skip, and nobody else fits in.
- **"Your partner is listening."** A notification with the song. Tap it to join in.
- **Your own page,** with a name you choose. Two birds on a wire, with weather and colours that follow the song.
- **Chat** with replies, voice messages, photos and songs.
- **Miss you, hugs and good night,** and a gentle way to make up after a fight.
- **Dates.** Days together, a countdown to your next meeting, a shared album and your song.
- **Three sweet notes a day,** if you want them.

### Make a status
- **For everyone,** with or without a partner: good morning, good night, suvichar, shayari, travel, love, festivals, birthday, attitude and friends.
- **Twelve designs** drawn for the app, three of them for your own photo.
- **Lines in Hindi, Hinglish and English,** with new ones every day, or your own words.
- **Edit** the font, colour, size and place of the words, and crop and colour the photo. In status or post size.

### With friends
- **Listen Together:** up to 32 phones on the same song, each with their own headphones.
- **Status cards:** five designs with your song and photo, ready for WhatsApp and Instagram.

### Music
- **Viral on Reels.** Songs people use in Reels, in 22 categories including Hindi, Punjabi, Love, Sad, Lofi, Tamil and Telugu, ranked by how many public playlists picked them.
- **Discover** opens with music for the time of day, and *Surprise us* plays one song by chance.
- **Search** songs, artists, albums and playlists, with charts for your country.
- **Heard it somewhere?** Let the app listen and find the song.
- **Lyrics** in time with the music, word by word where available.
- **Your library:** favourites, playlists, downloads, files on your phone, and import from Spotify.
- **Sound:** equaliser, effects, crossfade and a sleep timer.

### Look
- A charcoal dark theme with a rose accent, also in light and AMOLED black.
- A Home that opens with a greeting, categories and one-tap tiles.

## Status

Sanayu is in early development. The latest APK is on the [Releases](https://github.com/Aayushajs/VELMUSIC/releases) page; after that the app updates itself.

| Part | State |
| :-- | :-- |
| Rooms, partner linking, chat, photos and voice on the server | Working, with automated tests |
| Shared room and partner notifications | Tried on an emulator with a simulated partner |
| Listening together on two real phones | Not yet tested |

## How it works

```
Phone A ──┐                             ┌── Phone B
          ├── room (WebSocket) ─────────┤     song, position, chat: never audio
          └── pair ── Firebase push ────┘     "your partner is listening"
```

Each phone plays the song itself. The server is a Cloudflare Worker with one Durable Object per room and one per pair.

| Folder | Holds |
| :-- | :-- |
| `app/`, `core/`, `playback/` | The Android app |
| `youtube/`, `lyrics/`, `artwork/`, `recognition/` | Catalogue, lyrics, artwork and song recognition |
| `server/together/` | Rooms, partner links and notifications |
| `server/src/` | Optional accounts, friends and shared playlists |

More: [architecture](docs/ARCHITECTURE.md), [audit](docs/EXISTING_ARCHITECTURE_AUDIT.md), [what is missing](docs/COUPLE_FEATURE_GAP_ANALYSIS.md), [music sources](docs/MUSIC_PROVIDER_ANALYSIS.md).

## Build from source

You need JDK 21 and the Android SDK (platform 36).

```bash
git clone https://github.com/Aayushajs/VELMUSIC.git
cd VELMUSIC
echo "sdk.dir=/path/to/Android/sdk" > local.properties

./gradlew assembleUniversalFossDebug   # no Google services
./gradlew assembleUniversalGmsDebug    # with Firebase, needed for notifications
```

Run the server on your computer. An emulator finds it by itself:

```bash
cd server
npm ci
npm run together:dev
```

To use it on real phones:

1. Run `npx wrangler login`, then `npm run together:deploy`. Put the address it prints in `shiny.together.url` in `gradle.properties`.
2. Create a Firebase project with the apps `com.sanayu.app` and `com.sanayu.app.debug`, and save its `google-services.json` in `app/`.
3. Run `npx wrangler secret put FCM_SERVICE_ACCOUNT -c together/wrangler.toml` and paste the service account key.

To publish a version, raise `versionCode` and `versionName`, write its notes in [RELEASE_INFO.md](docs/RELEASE_INFO.md) and run `scripts/release.sh`. Phones that have the app are then offered *Update now*.

Never commit `google-services.json`, the service account key or a signing key. More in [SETUP.md](docs/SETUP.md) and the [local setup report](docs/LOCAL_SETUP_REPORT.md).

### Tests

```bash
./gradlew :app:testUniversalFossDebugUnitTest
cd server && npm run together:test && npm run together:test:pair
```

The room test needs `npm run together:dev` running in another terminal.

## Privacy

- Your library, history and downloads stay on your phone.
- A linked partner sees the songs you play. Turn it off under *My Partner*, or use a private session.
- The server keeps the two names, a push address for each phone, the last song's ID and time, and your chat, photos, voice messages and dates. Unlinking deletes them.
- Chat, photos and voice messages are not end-to-end encrypted.

## Legal

- Sanayu is for personal and educational use, and is not affiliated with Google, YouTube, Instagram, Spotify or any label.
- It hosts no music. Songs stream from YouTube through unofficial interfaces, which YouTube's terms do not permit for a published product. Read the [music source analysis](docs/MUSIC_PROVIDER_ANALYSIS.md) before distributing it.
- It comes without warranty. You are responsible for following the law and the terms of the services you use.

## Credits

Sanayu is a modified version of the open-source app Shiny, which builds on the projects below. [NOTICE](NOTICE) holds the full notices.

| Project | Contribution |
| :-- | :-- |
| **Shiny** by the Shiny Project | The app Sanayu is built on: its interface, player, lyrics engine, Home feed, Listen Together and more |
| **[InnerTune](https://github.com/z-huang/InnerTune)** | Foundational upstream code: the database, the InnerTube client, menus and much of the player |
| **[Metrolist](https://github.com/MetrolistGroup/Metrolist)** | Major upstream code and components: player, widgets, recognition, lyrics providers and stream resolution, including Francesco Grazioso's stream-client work |
| **[vivi-music](https://github.com/vivizzz007/vivi-music)** | Upstream modifications and components: the canvas and artist-video modules, YouLyPlus lyrics and the audio-device sheet |
| **[ArchiveTune](https://github.com/koiverse/ArchiveTune)** | The Spotify client and Spotify import code, and code in Discord presence and sign-in, the local-file scanner, the ListenBrainz client and Unison lyrics; artist videos use ArchiveTune's artwork service |
| **[Convx](https://github.com/cosmictaserdev-creator/Convx)** | The glass effect code (`GlassEffect.kt`) and the liquid-glass settings; Convx also did the vendoring of Kyant0/backdrop and compose-floating-tab-bar |
| **[MusicRecognizer](https://github.com/aleksey-saenko/MusicRecognizer)** | The basis of the music recognition |
| **[vibra](https://github.com/BayernMuller/vibra)** | The audio fingerprinting algorithm |
| **[NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor)** and **[PipePipeExtractor](https://github.com/maxrave-dev/PipePipeExtractor)** | Stream extraction libraries |
| **[Kyant0/backdrop](https://github.com/Kyant0/AndroidLiquidGlass)** | The Liquid Glass material, vendored and modified (Apache-2.0) |
| **[compose-floating-tab-bar](https://github.com/elyesmansour/compose-floating-tab-bar)** | The floating tab bar, vendored and modified (Apache-2.0) |
| **[yt-dlp/ejs](https://github.com/yt-dlp/ejs)**, **[meriyah](https://github.com/meriyah/meriyah)** and **[astring](https://github.com/davidbonnet/astring)** | The JavaScript solver for stream signatures |
| **[FFmpegKit](https://github.com/arthenica/ffmpeg-kit)** | Audio conversion for MP3 export (LGPL-3.0) |
| **[Better Lyrics](https://better-lyrics.boidu.dev/)**, **[SimpMusic](https://github.com/maxrave-dev/SimpMusic)** and **[LRCLIB](https://lrclib.net)** | Lyrics services |

Libraries and their licences are listed in [`licenses/`](licenses).

## License

[GNU General Public License v3.0](LICENSE). You may use, change and share it; versions you hand out must come with their source under the same licence.
