# Voice and video calls

Two phones that are linked as partners can call each other over the internet, with or without video. This page is for whoever runs the server or works on the code: how a call is made, what to set up, and what it can't do.

## How it works

```
 phone A ──── signalling (who, SDP, ICE) ──── Worker + CallRoom object ──── signalling ──── phone B
    │                                              │ push: "there is a call" (gms builds)       ▲
    │                                              └──────────── Firebase ──────────────────────┘
    └═══════════ sound and picture, DTLS-SRTP, phone to phone or through your TURN relay ═══════┘
```

- **Sound and picture** go straight from phone to phone with WebRTC, or through a TURN relay when the two networks don't allow that. They never pass through the Worker, a Durable Object or Firebase. Nothing is recorded.
- **Signalling** is one Durable Object per pair, `CallRoom` in [server/together/src/call.js](../server/together/src/call.js). It is separate from the pair's chat and its listening room, so a call can't disturb either. [PROTOCOL.md](../server/together/PROTOCOL.md#calls) lists the messages.
- **On the phone** everything is in `call/`: `CallManager` decides, and four parts around it do. `CallLines` talks to the server, `WebRtcMedia` is the sound and picture, `CallPhone` is Android (Telecom, audio, notifications, the service), and `CallActivity` is the page.

Encryption is what WebRTC gives: DTLS-SRTP, with keys the two phones agree on themselves. A TURN relay can't read what it passes on. The keys' fingerprints do travel through the signalling server, so whoever runs that server is trusted not to swap them. There is no key verification between the two people, and this isn't an audited end-to-end protocol like Signal's.

## Server settings

In [server/together/wrangler.toml](../server/together/wrangler.toml), or per deployment:

| Name | Kind | Default | What it does |
|---|---|---|---|
| `STUN_URLS` | variable | `stun:stun.cloudflare.com:3478` | Tells a phone its own public address. Comma-separated. |
| `TURN_URLS` | variable | empty | Your relay's addresses. Comma-separated, the preferred one first. |
| `TURN_SECRET` | **secret** | none | The relay's `static-auth-secret`. |
| `TURN_TTL_SECONDS` | variable | `7200` | How long one TURN password works (300 to 86400). |
| `CALL_ICE_POLICY` | variable | `all` | `relay` sends every call through TURN, which hides the phones' addresses from each other. |

`CALL_RING_MS`, `CALL_SETUP_MS` and `CALL_LOST_MS` exist for the tests. Ringing for incoming calls while the app is closed uses the Firebase settings that partner notifications already have (`FCM_SERVICE_ACCOUNT`).

Deploying adds the Durable Object class `CallRoom` (migration `v4`). An app that is newer than its server shows "No connection to the server" when a call is tried, and everything else goes on working.

```bash
cd server
npx wrangler secret put TURN_SECRET -c together/wrangler.toml
npm run together:deploy
```

## A TURN relay

**Without a relay some calls can't connect.** Two phones on strict networks (many mobile carriers, offices, hotels) can't reach each other directly. The app then says so instead of ringing for ever. For real use, run one.

**The easy way: Cloudflare's relay.** It costs nothing up to 1,000 GB a month, then $0.05 per GB (as of December 2026). A relayed voice call uses about 45 MB an hour, a video call up to about 2 GB. Cloudflare only sees encrypted packets.

On Windows, double-click `server/relay.cmd`: it opens the browser once to log in to Cloudflare, creates the key and gives it to the Worker, without showing it. Or by hand:

1. In the Cloudflare dashboard open *Realtime → TURN Server* and create a key. The secret is shown once.
2. In `server/`, give both to the Worker. Each command asks for the value, so it doesn't end up in a file:

   ```bash
   npx wrangler secret put TURN_KEY_ID -c together/wrangler.toml
   npx wrangler secret put TURN_KEY_API_TOKEN -c together/wrangler.toml
   ```

The Worker then asks Cloudflare for a new username and password for each phone when a call is answered. If Cloudflare doesn't answer within two seconds the call goes on without a relay.

**Or your own coturn.** A small virtual server with a public address is enough: a relayed voice call takes about 100 kbit/s of traffic in all, a video call up to about 5 Mbit/s.

1. Point a name at the server, for example `turn.example.com`, and get a certificate for it (`certbot certonly --standalone -d turn.example.com`).

2. Install coturn (`apt install coturn`) and write `/etc/turnserver.conf`:

   ```
   listening-port=3478
   # TLS on 443 gets through networks that only allow web traffic. Nothing else may use 443 here.
   tls-listening-port=443
   # Only behind NAT, as on most cloud servers: public/private
   # external-ip=203.0.113.10/10.0.0.5
   min-port=49160
   max-port=49360

   realm=turn.example.com
   fingerprint
   use-auth-secret
   static-auth-secret=PUT-THE-OUTPUT-OF-openssl-rand-hex-32-HERE

   cert=/etc/letsencrypt/live/turn.example.com/fullchain.pem
   pkey=/etc/letsencrypt/live/turn.example.com/privkey.pem
   no-tlsv1
   no-tlsv1_1

   # A relay must not become a way into your own network.
   no-multicast-peers
   denied-peer-ip=0.0.0.0-0.255.255.255
   denied-peer-ip=10.0.0.0-10.255.255.255
   denied-peer-ip=100.64.0.0-100.127.255.255
   denied-peer-ip=127.0.0.0-127.255.255.255
   denied-peer-ip=169.254.0.0-169.254.255.255
   denied-peer-ip=172.16.0.0-172.31.255.255
   denied-peer-ip=192.168.0.0-192.168.255.255
   denied-peer-ip=::1
   denied-peer-ip=fc00::-fdff:ffff:ffff:ffff:ffff:ffff:ffff:ffff
   denied-peer-ip=fe80::-febf:ffff:ffff:ffff:ffff:ffff:ffff:ffff

   no-cli
   user-quota=12
   total-quota=200
   ```

   When both phones use the relay, it talks to itself at its own public address, which these rules allow. On a server behind NAT that may arrive as the private address: then add `allowed-peer-ip=` with exactly that address.

3. Open the firewall for 3478 (UDP and TCP), 443 (TCP) and 49160–49360 (UDP). Let coturn use port 443 and read the certificate, then restart it. A certificate renewal needs a restart too.

4. Tell the Worker. The secret is the same string as `static-auth-secret`:

   ```toml
   TURN_URLS = "turn:turn.example.com:3478?transport=udp,turn:turn.example.com:3478?transport=tcp,turns:turn.example.com:443?transport=tcp"
   ```

   ```bash
   npx wrangler secret put TURN_SECRET -c together/wrangler.toml
   ```

5. Check it: set `CALL_ICE_POLICY = "relay"` on a test deployment and make a call. It can only connect through the relay.

**Passwords.** The Worker makes a new username and password for each phone when a call is answered (`expiry:random` and its HMAC-SHA1, coturn's own scheme). Only a linked phone in an answered call gets one. The app renews it during long calls, and it stops working by itself. No TURN password is in the app, in a push or in a log.

**Changing the secret.** coturn accepts several `static-auth-secret` lines. Add the new one and restart coturn, change `TURN_SECRET` in the Worker, and remove the old line after `TURN_TTL_SECONDS`.

## On a weak network

The voice comes first, everything else gives way:

- Opus with in-band error correction and silence suppression, at 32 kbit/s and down to 12. Packets get longer when the link is thin. WebRTC conceals lost packets and sizes its own jitter buffer, and echo cancellation, noise suppression and gain control are on.
- Video starts at 320×240 and 15 frames a second. Every two seconds it is measured again: it steps down at once when the link is tight and up slowly when it isn't, from 240×180 at 10 frames to 1280×720 at 24. When even the smallest is too much, or the other phone reports it can hardly receive, video stops and the voice goes on. It returns by itself, waiting longer after each time that fails.
- When the connection breaks, or the phone moves between Wi-Fi and mobile data, the phones look for each other again (ICE restart) after 2, 4, 8 and then every 12 seconds, for up to a minute. Then the call ends and says why.

No internet at all means no call. Below roughly 15–20 kbit/s in each direction, or with much more than 30 % loss, even the voice won't be understandable.

## Ringing when the app is closed

| | `gms` build | `foss` build |
|---|---|---|
| App on screen | rings | rings |
| App in the background or closed | rings, by a Firebase push | **doesn't ring** |
| Missed calls | notification | in the pair's list of calls |

The push only says that there is a call. The app then connects to the server as this pair and asks for the rest. A `gms` build without its own `google-services.json`, a phone without Google services, and a phone whose maker stops apps from waking behave like `foss`. When the other phone can't be told at all, the caller hears that at once.

The `foss` build has no Google code and so no push. Keeping a connection open in the background all day just in case would cost battery and still be stopped by Android, so it doesn't pretend to. UnifiedPush would be the way to add it.

## Android

- Settings → Calls → Internet calls turns all of this off for one phone (`InternetCallsKey`, on by default). The internet calls go from the call sheet, and a call from the partner is declined at once: no ringing, no missed call. The server isn't told in advance, so the caller sees "declined".
- The call button in the room and on the Calls page opens a sheet (`CallSheet.kt`): *Normal Call*, *Internet Call* or *Video Call*. The partner's number is asked for in the sheet the first time, and *Make way for other calls* there is the switch of SIM Call Priority. A normal call isn't one of the calls described here. Android places it over the SIM (`TelecomManager.placeCall`) and always has the owner's own Phone app show it. Sanayu's page for it (`SimOwnCallActivity`) then comes back in front, twice at most in the first eight seconds, and closes when the call ends or somebody else rings. Android doesn't tell it when the call is answered and gives it no microphone or speaker, so it has *End Call* and a way to the Phone app. A call made in the Phone app stays there. It needs `CALL_PHONE`, `READ_PHONE_STATE` and `ANSWER_PHONE_CALLS`, asked as one at the first call; after a no, that Phone app opens with the number in it. The number is the one SIM Call Priority uses ([SIM_PRIORITY.md](SIM_PRIORITY.md)): asked once, kept encrypted on the phone, and never sent. Saving it doesn't turn SIM Call Priority on.
- The app registers as a *self-managed* calling app with Telecom. It isn't a dialler, and doesn't ask to be one. Android then handles headset and car buttons and keeps app calls and mobile calls apart. On phones where Telecom refuses, the app does its own audio routing.
- `RECORD_AUDIO` and `CAMERA` are asked for at the first call that needs them. Without the camera a call goes on by voice. `USE_FULL_SCREEN_INTENT` may be off on Android 14 and later; the call then shows as a notification, and the Calls page offers the setting.
- Music pauses through audio focus while a call rings and lasts, and comes back afterwards. `CallAudioPolicy` is unchanged.
- [SIM Call Priority](SIM_PRIORITY.md) is something else: it is about calls over the mobile network, and works beside the phone's own Phone app.

## The WebRTC library

`io.github.webrtc-sdk:android` **150.7871.10** (December 2026). Google no longer publishes WebRTC for Android, so everyone uses a rebuild. This one follows Chromium's releases, and LiveKit's SDK depends on the same version. The alternative, `io.getstream:stream-webrtc-android`, was last released in September 2025.

| | |
|---|---|
| Licence | BSD-3-Clause (WebRTC), MIT (the packaging) |
| ABIs | armeabi-v7a, arm64-v8a, x86, x86_64: every one Sanayu builds |
| 16 KB pages | aligned on arm64-v8a and x86_64 |
| Size | about 7 to 16 MB of native code per ABI |
| Lowest Android | 5.0 (Sanayu needs 8.0) |

It is a large native library that parses data from the network, so it needs keeping up to date: look for a new release with each release of the app.

## Tests

```bash
cd server && npm run together:test:call        # signalling, against a real local Worker
./gradlew :app:testUniversalFossDebugUnitTest --tests "com.sanayu.music.call.*"
```
