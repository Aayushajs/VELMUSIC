# Privacy

*Last updated: 26 December 2026*

Sanayu is a music player, not an advertising business. It has no ads and nothing to sell, so it has no reason to collect much. This page says what leaves your phone, when, and where it goes.

## The short version

- You don't need an account to use Sanayu.
- Your library, history, downloads and settings live on your phone.
- Nothing is sold or shared for advertising.
- Anything that talks to a server beyond playing music is something you switch on.

## What stays on your phone

Playlists, liked songs, listening history and stats, downloads, lyrics, search history and every setting are stored in Sanayu's own storage on your device. Uninstalling Sanayu, or clearing its data in Android's settings, removes all of it. A backup is a file you create and keep yourself.

### How recommendations learn

Sanayu works out what to recommend on your phone. To do that it keeps, in the same on-device storage:

- how each listen went: how long you listened, whether you skipped, and where the song came from
- which recommendations it showed you and whether you played them
- the feedback you give, such as hiding an artist or asking for less like a song
- how artists relate, from your listening and from what YouTube lists as related
- the tempo, energy and key of songs already on your phone (your files, downloads and what Sanayu has cached), measured on the phone while it charges

None of this is uploaded, and no analytics event carries a song or an artist. A backup you create includes it, because a backup is a copy of Sanayu's storage.

*Settings → Privacy → Pause listening history* stops Sanayu recording how you listen and stops it reporting plays to your YouTube Music account. *Clear listening history* deletes the record. *Settings → Recommendations* turns personalisation off, turns off measuring audio, and lets you see and undo your feedback.

## What Sanayu sends, and to whom

### To play music

Sanayu is a client for YouTube Music. Searching, browsing and playing send requests from your phone straight to YouTube, as a browser would, and YouTube sees your IP address. If you sign in to your YouTube Music account, those requests carry your account, and [Google's privacy policy](https://policies.google.com/privacy) applies to what Google keeps.

To fill recommendations, Sanayu also asks YouTube for related songs and for the pages of artists you play or pick. YouTube can see those requests, as it can see any browsing. It doesn't get your history from them.

### To show lyrics and artwork

To find lyrics, animated covers and artist images, Sanayu sends the song's title, artist and sometimes its length to the service that provides them. These lookups carry no account and no identifier of yours.

### To show and play films

Cinema asks for its lists and pictures only when you open it. They come from:

- **YouTube**, for films their rights holders show there. The film plays in YouTube's own player, inside a web page, so YouTube sees your IP address and what you watch, may show ads, and may set cookies, as on its website. [YouTube's terms](https://www.youtube.com/t/terms) and [Google's privacy policy](https://policies.google.com/privacy) apply.
- **The Internet Archive**, which sees your IP address and what you open, as with any visit to [archive.org](https://archive.org).
- **Wikimedia Commons and Wikidata**, for free films, their pictures and subtitles. They see your IP address, that Sanayu asks, and what you open. [Wikimedia's privacy policy](https://foundation.wikimedia.org/wiki/Policy:Privacy_policy) applies.
- **Blender's video server** (video.blender.org), for its open movies, their pictures and subtitles. It sees your IP address and what you open.
- **The Together server**, for the full list of a series' episodes on YouTube. It asks YouTube for everyone together and passes on nothing about you.

 What you watched and how far stays on your phone.

### To recognise a song

When you ask Sanayu to recognise what's playing, it records a few seconds from the microphone, turns them into an audio fingerprint on your phone, and sends only the fingerprint to the recognition service. The recording itself isn't uploaded or kept. The microphone is used only while you've asked for recognition.

### To check for updates

Sanayu asks GitHub whether a newer release exists. You can turn this off in *Settings → About*.

### Crash and playback reports (the `gms` build only)

The `gms` build uses Google's Firebase to send:

- **Crash reports:** what the app was doing when it crashed, with your phone model and Android version.
- **Playback-health events:** that a song failed to start, and how — a timeout, or a refused request. Never which song.

The `foss` build contains no Firebase code and sends neither.

## Things you can switch on

Each of these is off until you choose it, and stops when you disconnect it.

| Feature | What is shared | With |
| :-- | :-- | :-- |
| **Sanayu Social** | Your Google sign-in identifies your account. Your profile, your friends list and the song you're playing are stored so friends can see them. | Sanayu's servers |
| **Listen Together** | The name you pick, the shared queue, votes, reactions and chat, so everyone in the room stays in step, and an address for notifications of new messages. Your avatar, if you made one, whether a message reached your phone and whether you read it, and the film a room is watching with its position. A room keeps its last 200 messages, and is deleted once nobody has opened it for 30 days. | Sanayu's servers |
| **Your own films, together** | The film, straight from your phone to someone in the room who is on the same Wi-Fi or hotspot, after you allow it. The room only gets its name, length and fingerprint, and passes on where to connect. | The person you allow |
| **Calls with your partner** | Sound, and video if you turn the camera on, encrypted and straight from phone to phone, or through a relay that can't read it when there is no direct way. Your two phones learn each other's internet address, as in any direct call. The server passes on what they need to connect and keeps a list of the pair's last 200 calls: who called, when, how long, and whether it was answered. To find its own address, your phone asks a Cloudflare server. Calls aren't recorded. Unlinking deletes the list. | Your partner, Sanayu's servers |
| **Shared playlist links** | The playlist's name and songs, so the link can open it. | Sanayu's servers |
| **Spotify** | Sanayu reads your playlists, Liked Songs and mixes from your account. | Spotify |
| **Discord** | The song you're playing appears as your status. | Discord |
| **ListenBrainz** | The songs you play are scrobbled to your account. | ListenBrainz |

Sanayu's servers run on Cloudflare. They hold what the features above need and nothing else: no listening history, no library, no contacts.

## Permissions

| Permission | Why |
| :-- | :-- |
| Music and audio | To play the audio files on your phone |
| Microphone | Song recognition, voice messages and calls, only while you use them |
| Camera | Video calls, only while your camera is on in one |
| Phone app, phone calls | Only if you turn on SIM Call Priority, which is off by default: to show your SIM calls and end your partner's when somebody else calls. Your partner's number is kept encrypted on your phone and is never sent. The app doesn't read your contacts or your call history. While it is your Phone app, Android also gives it the microphone, camera and notification permissions; it uses them for nothing more than the rows here say, and doesn't record your calls |
| Full-screen notifications, calls | To show an incoming call over the lock screen and keep it apart from your phone calls |
| Notifications | Playback controls and download progress |
| Network / SIM country | To pick which country's charts to show. The country never leaves your phone except as part of the chart request to YouTube |

## Children

Sanayu isn't directed at children under 13 and doesn't knowingly hold information about them.

## Deleting your data

- **On your phone:** uninstall Sanayu or clear its data.
- **On Sanayu's servers:** write to the address below from the account you signed in with, and your Social profile and anything attached to it will be deleted.
- **With other services:** disconnect them in Sanayu, then use that service's own settings.

## Changes

When this page changes, the date at the top changes with it, and the history is public in this repository.

## Contact

An [issue on GitHub](https://github.com/Aayushajs/VELMUSIC/issues).
