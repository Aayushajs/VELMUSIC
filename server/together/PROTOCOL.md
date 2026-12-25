# Sanayu Together protocol (v1)

One WebSocket per member at `wss://<server>/v1/rooms/<CODE>/socket`. Frames are JSON text; `t` is the type.
Codes are six characters from `ABCDEFGHJKLMNPQRSTUVWXYZ23456789` (no 0/O/1/I), case-insensitive.

## HTTP

| Request | Answer |
|---|---|
| `POST /v1/rooms` | `201 {code, hostKey, invite}` — a new session; `hostKey` makes the first hello the host |
| `GET /v1/rooms/<CODE>` | `{code, host, listeners, approval, playing:{title, artist, thumbnail}}` or 404 |
| `GET /j/<CODE>` | the invite page (opens `sanayu://listen?code=` on Android) |
| `GET /c/<CODE>` | a partner's invite (opens `sanayu://partner?code=`); the code isn't used up by looking |
| `GET /s/<VIDEO_ID>` | a shared song: opens the app, or leads to YouTube Music |
| `GET /.well-known/assetlinks.json` | the apps that may open `/j/`, `/c/` and `/s/` links themselves, from `ANDROID_PACKAGES` and `ANDROID_CERT_SHA256` |
| `GET /v1/health` | `{ok, protocol, time}` |

## Joining

Client → `hello {name, device, mode:"phone"|"remote"|"away", stay?, token?, hostKey?}`

- `token` (from an earlier `welcome`) resumes the same member, host status included — no approval.
- `away` is in the room and its chat while the phone plays its owner's own music; it never leads.
- `stay: true` keeps the room on this person's list: they stay a member, and the room is kept, for 30 days unopened.
- `hostKey` (from `POST /v1/rooms`) makes you the host.
- Otherwise, with approval `"ask"`, you get `waiting {host, hostPresent}` and the host gets `request {id, name}`;
  the host answers `approve {id}` or `deny {id, block?}`. With approval `"open"` you're let in at once.

Server → `welcome {you:{id, token}, room, s}` where `s` is server time and `room` is:

```
{code, hostId, ownerId, name, theme, settings:{approval, guestsCanAdd, guestsCanControl, votesReorder},
 members:[{id, name, mode, connected, joinedAt}], playback, queue, votes, skip, chat, requests}
```

Refusals: `denied {reason:"declined"|"blocked"|"full"}`, `error {code:"no_room"|"ended"}`; the socket then closes with 44xx.

## Clock

`ping {c}` → `pong {c, s}`. The client keeps the offset `s − (c + rtt/2)` from the round trip with the least
delay. Every playback position is stated at a moment of server time, so any phone can work out where the room is.

## Playback (the host conducts)

- Host → `playback {track, playing, buffering, positionMs, at, rate}`: the room was at `positionMs` at server time
  `at`, advancing at `rate` while `playing && !buffering`. Sent on every change and every 5 s while playing.
- Host → `queue {items:[{track, addedBy:{id,name}?}]}`: what plays after the current song, in order.
- Everyone else receives `playback {playback}` / `queue {queue}`.

A track is `{id, title, artist, durationMs, album?, thumbnail?, artistId?, explicit?, local?}`; `id` is a YouTube
video id. `local` marks a file only the host has (its id is then a stand-in).

## Everyone

| Client → server | Effect |
|---|---|
| `add {track, next}` | Needs `guestsCanAdd` (or host). Shown to all at once as a `pending` queue item; the host gets `add {uid, track, addedBy, next}` and puts it in its player; the adder gets `added`. |
| `remove {uid}` | Host, or whoever added it. The host gets `remove {uid, trackId, index}`. |
| `vote {trackId, on}` | `votes {votes:{trackId:[memberIds]}}` to all; the host reorders when `votesReorder`. |
| `skip {on}` | Skip vote on the current song. Needs `max(2, ceil(connected/2))`; then the host gets `control {action:"next", reason:"vote"}` and all get `skip {skip, passed:true}`. |
| `control {action, positionMs?}` | `play`/`pause`/`seek`/`next`/`prev`, needs `guestsCanControl`; relayed to the host as `control {…, from}`. |
| `react {emoji}` | One of 🔥 ❤️ 😂 😍 👏 🎉 🥹 💃; relayed to all as `react {emoji, from, at}`. |
| `chat {key, kind, text, track?, replyTo?}` | `kind` is `text`, `sticker` or `song` (needs `track`). ≤ 500 chars; `chat {message}` to all; the last 200 are kept. The same `key` again is the same message. Too many at once: `chat.refused {key}`, to be sent again later. Members who aren't connected get a push. |
| `chat.react {id, emoji}` | One reaction each, `null` takes it back; `chat.update {message}` to all, with `reactions:{memberId: emoji}`. |
| `chat.delete {id}` | Whoever wrote it, the host or the owner; `chat.update` with `deleted:true` and no text. |
| `chat.typing` | `chat.typing {from}` to the others. |
| `look {name?, theme?}` | The room's name and colours, the same for everyone; `null` clears one. `room {…}` to all. |
| `push {token}` | Where to reach this phone while it isn't connected; empty forgets it. |
| `mode {mode}`, `rename {name}` | Updates the member; `room {…}` to all. |
| `leave` | You leave; if you hosted, the longest-present member becomes host (`notice {kind:"host_changed"}`). |

## Host and owner

The owner is whoever made the room, and keeps these rights while someone else's phone leads the music.

`approve`, `deny`, `kick {id, block}`, `host {id}` (hand over), `settings {approval?, guestsCanAdd?,
guestsCanControl?, votesReorder?}` (opening the door lets everyone waiting in), `end` (everyone gets `ended`).

## Pairs

A linked pair's room (`POST /v1/pairs/room` gives both phones its code and key), or any room with
`ROOM_SIZE = "2"`, holds two people and `guestsCanControl` starts on. A partner who
drops keeps their seat until forgotten (see Upkeep), and the same `device` gets its seat back without a token.
Anyone else gets `denied {reason:"full"}`, also when approved after the room filled up. One skip vote is enough.

A pair's own conversation is another socket, `/v1/pairs/socket`, opened with the pair's credential. Besides `send` it takes
`react {id, emoji}` and `delete {id}`, which answer both phones with the changed `message`, and `dates {theme?, weather?}`
for the look the two share. Its pictures may be JPEG, PNG, GIF or WebP; one sent as `sticker` stays out of the album.

## Upkeep

A host who drops is given 45 s to come back before the room is handed on. Members away 10 min are forgotten. An empty
room is deleted after 15 min; an ended one after 1 min. Members with `stay`, and a room that has one, are kept 30 days.

## Lines for the status maker

`GET /v1/lines?topic=morning&lang=hi` answers `{"lines": ["...", "..."]}`. Topics are `morning`, `night`,
`suvichar`, `shayari`, `love`, `travel`, `festival`, `birthday`, `attitude` and `friends`; languages are
`hi`, `ro` (Hindi in English letters) and `en`. Anything else is a 404. New lines are written at most twice a day
for each pair and shared by everyone. An empty list means there is nothing new, and the app uses its own.
