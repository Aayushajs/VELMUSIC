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
| `chat {key, kind, text, track?, replyTo?}` | `kind` is `text`, `sticker` or `song` (needs `track`; `scan: true` when it was found with the scanner). ≤ 500 chars; `chat {message}` to all; the last 200 are kept. The same `key` again is the same message. Too many at once: `chat.refused {key}`, to be sent again later. Members who aren't connected get a push. |
| `chat.react {id, emoji}` | One reaction each, `null` takes it back; `chat.update {message}` to all, with `reactions:{memberId: emoji}`. |
| `chat.delete {id}` | Whoever wrote it, the host or the owner; `chat.update` with `deleted:true` and no text. |
| `chat.typing` | `chat.typing {from}` to the others. |
| `chat.got {at}` | Everything up to the message of that time has reached this phone. `chat.mark {id, got, seen}` to all, where `id` is the member; also `got` and `seen` on each member. A phone woken by a push says it with `POST /v1/rooms/:code/got {token, at}`, `at` being the push's. |
| `chat.seen {at}` | The same, and read. |
| `look {name?, theme?}` | The room's name and colours, the same for everyone; `null` clears one. `room {…}` to all. |
| `avatar {avatar}` | The face the app draws for this member: `1` and 8 to 20 numbers with dots between them; `null` clears it. Also in `hello`. `room {…}` to all, with `avatar` on the member. |
| `signal {to, data}` | Passed to one other member as `signal {from, data}` and not kept, so two phones can connect directly. ≤ 8 KB. `error not_here` when they aren't connected. |
| `push {token}` | Where to reach this phone while it isn't connected; empty forgets it. |
| `mode {mode}`, `rename {name}` | Updates the member; `room {…}` to all. |
| `leave` | You leave; if you hosted, the longest-present member becomes host (`notice {kind:"host_changed"}`). |

## Host and owner

The owner is whoever made the room, and keeps these rights while someone else's phone leads the music.

`approve`, `deny`, `kick {id, block}`, `host {id}` (hand over), `settings {approval?, guestsCanAdd?,
guestsCanControl?, votesReorder?}` (opening the door lets everyone waiting in), `end` (everyone gets `ended`).

## Watching together

`room.watch` is what is being watched, or `null`: `{media, playing, positionMs, at, rate, hostId, startedBy, seq}`. It was at
`positionMs` at server time `at` and advances at `rate` while `playing`. The server is the authority: every change is
stamped with its own clock, so nobody's phone has to conduct. `seq` grows with every change.

`media` is `{kind, id, title, episode?, name?, poster?, durationMs}`. `kind` is `archive` (an Internet Archive item, with
the episode's key), `wikimedia` (a film on Wikimedia Commons; `id` is its Wikidata number, as in `Q151895`), `blender` (an open movie on video.blender.org; `id` is PeerTube's short one), `youtube` (`episode` is a video's id, `id` the same or that of the playlist it is an episode in) or `file` (a file every phone has its own copy of; `id` is a SHA-256 over its length as eight big-endian bytes and the 2 MB at its beginning, middle and end). An address is never accepted.

| Client → server | Effect |
|---|---|
| `watch.start {media, positionMs?}` | Puts it on, paused. Anyone may when nobody else is watching; otherwise whoever may control. Members who aren't connected get a push the first time. |
| `watch.control {action, positionMs?, rate?}` | `play`, `pause`, `seek` or `rate` (0.5 to 2): the watch host, whoever put it on, whoever runs the room, or anyone when `guestsCanControl`. `watch {watch, s, by, action}` to all. |
| `watch.here {on, buffering?}` | This phone has it open, closed it, or is waiting for it to load. `watch.people {people:[{id, name, buffering}]}` to all. |
| `watch.stop` | Takes it off. `watch {watch: null}` to all. |

Whoever put it on leads while they watch; when they leave or drop, the one who has watched longest leads until they are
back. When nobody is left it pauses where it was and stays in the room. `welcome` carries `room.watch` and
`room.watchPeople`, so a phone that reconnects is where the others are.

A phone corrects itself as with music: it plays a few percent faster or slower, and jumps when it is more than a second off.

### What the room means to watch

`room.films` is the shared list, the newest first: `[{media, by:{id, name}, at}]`, at most 60. `room.night` is the next movie
night, `{at, media, by}` with `at` in server time and `media` possibly `null`, or `null`.

| Client → server | Effect |
|---|---|
| `films.add {media}` | Puts it at the top. `films {films}` to all. `error full` when the list is. |
| `films.remove {media:{kind, id, episode?}}` | Takes it off, whoever added it. `films {films}` to all. |
| `night {at, media?}` | Plans one, up to 90 days ahead; `at: null` calls it off. `night {night}` to all. At that time members who aren't connected get a push. It is gone six hours later. |

`welcome.features` lists what a server knows beyond the first protocol: `watch`, `avatar`, `scan`, `signal`, `marks`, `films`. Don't send
these messages to a server that doesn't list them.

## Pairs

A linked pair's room (`POST /v1/pairs/room` gives both phones its code and key), or any room with
`ROOM_SIZE = "2"`, holds two people and `guestsCanControl` starts on. A partner who
drops keeps their seat until forgotten (see Upkeep), and the same `device` gets its seat back without a token.
Anyone else gets `denied {reason:"full"}`, also when approved after the room filled up. One skip vote is enough.

A pair's own conversation is another socket, `/v1/pairs/socket`, opened with the pair's credential. Besides `send` it takes
`react {id, emoji}` and `delete {id}`, which answer both phones with the changed `message`, and `dates {theme?, weather?}`
for the look the two share,
`got {id}` when a message reached the phone (the other gets `got {id}`, and `got` in its `hello`; after a push it is
`POST /v1/pairs/got {id}`, with the push's `id`; a phone that has said it before and doesn't within 2.5 s is pushed to although it looks connected), and `avatar {avatar}`, which the other phone gets as it is and finds in its `hello`. A `song` may carry `scan: true`. `send` with `kind: "film"` and `film {id, title, episode, name?, poster?, durationMs?}` (an Internet Archive title, or with `kind` `youtube` or `file` as in `watch.start`) invites to watch it; its `text` says so for an app that doesn't know the kind. Its pictures may be JPEG, PNG, GIF or WebP; one sent as `sticker` stays out of the album.

## Calls

Voice and video between the two phones of a pair (`src/call.js`; setting up and limits are in [docs/CALLING.md](../../docs/CALLING.md)). The sound and the picture never come here.

- `GET /v1/pairs/call/socket` (WebSocket) and `GET /v1/pairs/calls` (`{calls: [{id, mine, video, at, duration, outcome}]}`, newest first), both with `Authorization: Bearer <pairId.secret>`. A phone has one call connection; a newer one closes the older with 4408. Unlinking closes both with 4410. `ping` is answered with `pong`.
- Frames are `{t, call, token, …}`. `token` is given to each phone for each call, and every message but `call.invite` needs it. A pair has at most one call.
- States: `inviting` → `ringing` → `accepted` → `connected` ⇄ `reconnecting`. Ringing lasts 45 s, finding each other 45 s, a phone may be away from the server for 90 s.

| Phone says | The server does |
|---|---|
| `call.invite {video}` | Answers `call.invited {call}`, sends the other phone `call.invite {call}` or a push. At most 6 a minute. Said again for the same call it changes nothing. If the other one is calling too, that call is accepted instead: `call.accepted {call, insteadOf}` |
| `call.ringing` | Passes it on |
| `call.accept` | `call.accepted {call}` to this phone, `call.accept {ice}` to the caller. Counts once |
| `call.decline {reason?: "busy"}`, `call.cancel`, `call.end`, `call.failed {reason}` | Ends the call and tells the other phone |
| `call.offer {sdp, round}`, `call.answer {sdp, round}`, `call.ice {round, candidates: [{mid, line, sdp}]}` | Passes them on once the call is accepted, or holds them, in memory only, while the other phone is between two connections. Only the caller offers; `round` counts the offers |
| `call.reconnect` | Asks the caller for a new offer |
| `call.connected` | Notes when the call began |
| `call.media {mic, camera, held, weak}` | Passes it on: muted or not, camera on, its picture paused for the voice's sake, "I can hardly receive" |
| `call.turn` | Answers `call.turn {ice}` with fresh TURN passwords |

On connecting, `call.hello {now, call}` says what is going on, with fresh `ice` if the call is answered. The server also says `call.timeout`, `call.failed {reason: busy | unreachable | no_partner | slow_down | no_connection | lost | media | permission}` and `call.error {code}` for a message it refuses. `ice` is `{servers: [{urls, username, credential}], relay, policy, ttl}`.

Pushes: `call_invite {call, name, video, at, expires, pair}` and `call_over {call, video, at, pair}`. No token, SDP, address or TURN password is ever in one, and none is logged or stored.

## Upkeep

A host who drops is given 45 s to come back before the room is handed on. Members away 10 min are forgotten. An empty
room is deleted after 15 min; an ended one after 1 min. Members with `stay`, and a room that has one, are kept 30 days.

## Whole playlists

`GET /v1/playlists/{id}` answers `{"videos": [{id, title, channel, by, published, description}]}`: every video of a series on
YouTube, where the playlist's public feed names fifteen. `id` is one of the app's own series; any other is a 404. The answer
is kept for six hours. Without the secret `YOUTUBE_API_KEY` it is 503 `not_configured`, and the app uses the feed.

## Lines for the status maker

`GET /v1/lines?topic=morning&lang=hi` answers `{"lines": ["...", "..."]}`. Topics are `morning`, `night`,
`suvichar`, `shayari`, `love`, `travel`, `festival`, `birthday`, `attitude` and `friends`; languages are
`hi`, `ro` (Hindi in English letters) and `en`. Anything else is a 404. New lines are written at most twice a day
for each pair and shared by everyone. An empty list means there is nothing new, and the app uses its own.
