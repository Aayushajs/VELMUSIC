# Implementation tracker

State of the `evolution` branch. A feature counts as tested only for the checks named beside it.

## Implemented and tested

| Feature | How it was checked |
|---|---|
| Film and series lists: YouTube rights holders, Internet Archive | Unit tests; `LiveCatalogueTest` against the real services on 26 December 2026 |
| Archive film playback | Sintel streamed on an Android 11 emulator |
| YouTube film and series playback in the app | Taskari (Goldmines) and CID S2 E90 (SET India) played in YouTube's player on an Android 16 emulator; Continue Watching kept Taskari |
| In-app update no longer installs a left-over older file | The left-over 1.1.1 file was deleted on start on an Android 16 emulator; before the fix the update page installed it and the version stayed 1.1.1 |
| Second tick when a message arrives | Server tests |
| Rooms' server side: watch party, film list, movie night, avatars | Server tests |
| Whole YouTube playlists, server side | Tests against a stand-in for the YouTube Data API, never against YouTube itself |

## Implemented, needs configuration

| Feature | Needs |
|---|---|
| Every episode of a series on YouTube | `YOUTUBE_API_KEY` as a secret of the Together server, and that server deployed |
| Watch party, avatars for others, film list, movie night | This branch's Together server deployed |

## Implemented, not yet checked on a device

| Feature | Missing check |
|---|---|
| YouTube player on a real phone | Only emulators so far. The emulator itself crashed twice with its software GPU, not with the phone's |
| Watch party between two phones | Two clients on one server |
| Phone-to-phone files | Two real phones on one Wi-Fi |
| Film downloads, offline playback, subtitles | A run on a device |
| Upgrade of an existing database to version 48 | `IntelligenceMigrationTest` on a device |

## Partial

| Feature | What is missing |
|---|---|
| Series on YouTube | Only the 15 episodes a feed names. All of them need a YouTube Data API key |
| Recommendations | Titles from the same rows or subjects; nothing learned from what was watched |
| HLS and DASH | No current source needs them, so the player's modules are not included |

## Not implemented

| Feature | Why |
|---|---|
| Films still in cinemas or on paid services, inside the app | No service offers them to other apps. The app says where to watch |
| MovieBox as a source | Private server, no permission |
| Phone-to-phone across different networks | Needs WebRTC and a paid TURN relay |
| Activity feed, status, one search over music, films and friends | Not started |
