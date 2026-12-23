# Music provider analysis

Audit date: 23 December 2026, at commit `3a5f2b9`. This is an engineering reading of public terms, not legal advice. Have a music-licensing lawyer confirm the points marked **Confirm** before launch.

## Conclusions

1. **The app's current catalogue is large but not licensed for a product.** It plays YouTube Music through YouTube's private API and extracts the audio stream. YouTube's developer policies prohibit that in several ways.
2. **No self-service API gives full popular songs, commercial use and two-person sync together.** The mainstream services each block at least one of the three.
3. **The recommended route is "bring your own subscription" plus open catalogues**, behind one provider interface:
   - Apple Music through MusicKit for Android, as the first candidate for full popular tracks. **Confirm** monetisation and synchronised listening with Apple first.
   - The official YouTube embedded player as the free option, visible and in the foreground.
   - Audius and Jamendo for openly licensed music.
   - A licensed B2B catalogue (Tuned Global, MassiveMusic) once there is a budget.
4. **Matching the Instagram catalogue is not possible through any of these.** Meta negotiates its own licences, and they do not extend to other apps.

## What the app uses today

| Source | Used for | How it connects | Official API? |
| :-- | :-- | :-- | :-- |
| YouTube Music | Search, albums, artists, playlists, charts, home, radio, **full playback** | Private InnerTube API, `youtube/` module | No |
| JioSaavn | Alternative 320 kbps stream | Private web endpoint, and decrypts the stream URL with an embedded key (`JioSaavnSource.kt`) | No |
| "PencariMusic" (`stream.pencarimovie.com`) | FLAC streams | Third-party host of unknown licensing (`PencariSource.kt`) | No |
| Internet Archive, Wikimedia Commons | Openly licensed FLAC | Public APIs | Yes |
| Subsonic, Jellyfin, custom add-ons and JS modules | A user's own server, or any URL they add | User-configured | Depends on the server |
| Spotify | Library and playlist import, not audio | Login cookie plus generated one-time codes against private endpoints (`SpotifyAuth.kt`) | No |
| Apple RSS feeds | Charts and new releases (metadata) | Public feed | Yes |
| Apple Music, Tidal | Animated artwork | Provider web endpoints (`artwork/`) | Not verified |

The `PencariMusic` catalogue is one of the default lossless sources (`defaultSources` in `ProviderSettings.kt`). Whether it is contacted depends on the user's lossless settings.

### How a song is played

`YTPlayerUtils.kt` asks InnerTube for a stream while identifying as an official client (`WEB_REMIX` first, then `VISIONOS`, `ANDROID_VR`, `TVHTML5` and others). It generates a proof-of-origin token, solves the signature cipher, and passes the audio URL to ExoPlayer. NewPipe Extractor is the fallback.

What follows from this:

- **Terms.** It conflicts with the YouTube rules listed below.
- **Adverts.** YouTube's adverts never play, because the audio is fetched outside its player.
- **Reliability.** Playback breaks whenever YouTube changes its player. Comments in the source describe clients that have already stopped working.
- **Distribution.** Google Play removal and takedown requests are realistic risks for a commercial release.

## Provider comparison

| Provider | Catalogue | Full tracks on Android | User needs | Commercial use | Two accounts in sync |
| :-- | :-- | :-- | :-- | :-- | :-- |
| YouTube, embedded player + Data API | Very large | Yes, visible player only | Nothing | Limited: ad-supported apps are possible, charging to watch is not | Not addressed in the policies |
| YouTube, extraction (current) | Very large | Works technically | Nothing | Not permitted | Not permitted, since the playback itself is not |
| Spotify | Very large | Yes, by controlling the Spotify app | Premium | **Not permitted** for streaming apps | **High risk**, see below |
| Apple Music, MusicKit for Android | Very large | Yes, via SDK | Apple Music subscription | Cannot charge for access to Apple Music. **Confirm** | No public ruling found. **Confirm** |
| Deezer | Large | No, 30-second previews | n/a | n/a | n/a |
| Audius | Smaller, independent artists | Yes | Nothing | Governed by the Open Music License. **Confirm** | No rule found. **Confirm** |
| Jamendo | Smaller, independent artists | Yes | Nothing | Paid licence needed | No rule found. **Confirm** |
| Tuned Global, MassiveMusic (formerly 7digital) | Claims major-label coverage | Yes, by contract | Your own subscription product | Yes, by contract | Negotiable in the contract |

## Provider detail

### YouTube

Prohibited for API clients, according to the [developer policies](https://developers.google.com/youtube/terms/developer-policies) and the [compliance guide](https://developers.google.com/youtube/terms/developer-policies-guide):

- playing from a background player, for example with the app minimised
- separating audio from video
- blocking or modifying adverts
- using undocumented APIs, or scraping
- downloading, caching or offline playback without written approval
- charging users to watch content in an embedded player

The player must be at least 200 × 200 px with nothing drawn over it ([minimum functionality](https://developers.google.com/youtube/terms/required-minimum-functionality)).

- **Cost:** the Data API is quota-based. Search is an expensive call, so plan for caching and a quota request.
- **Geography:** availability is set per video by the rights holder.
- **Effect on the product:** a compliant version needs both partners to keep the video on screen. Music stops when the phone locks.

### Spotify

- **Commercial use:** the [Developer Policy](https://developer.spotify.com/policy) says commercial uses are not permitted for streaming apps. That covers selling the app, in-app payments and advertising. The version read takes effect on 7 January 2027.
- **Sync:** the policy prohibits non-interactive webcasting and gives as its example "an application which plays content from a single source to several simultaneous listeners". Two Premium users each streaming from their own account is arguably different, but it is close enough to need written approval.
- **Mixing:** Spotify content may not be integrated with streams or content from another service, including lyrics. A mixed YouTube and Spotify queue would break this.
- **Access:** Development Mode is limited to [five users, and the app owner needs Premium](https://techcrunch.com/2026/02/06/spotify-changes-developer-mode-api-to-require-premium-accounts-limits-test-users/). The [quota page](https://developer.spotify.com/documentation/web-api/guides/development-extended-quota-modes) lists a registered organisation and 250,000 monthly users for extended access. Spotify has since renamed its tiers, so check the current criteria.
- **SDK:** the [Android SDK](https://developer.spotify.com/documentation/android) controls the installed Spotify app. It does not play audio inside yours.
- **Geography and cost:** limited to Spotify's markets. No API fee was found.

Verdict: usable at most for metadata and "open in Spotify" links. Not a base for this product.

### Apple Music

- [MusicKit](https://developer.apple.com/musickit/) officially supports Android, including sign-in and playback inside your app.
- Each partner needs a subscription and streams from their own account.
- Developer forum posts quote section 3.3.6(D) of the developer agreement as forbidding apps to "require payment for or indirectly monetize access to the Apple Music service". The agreement itself was not read for this audit.
- Another developer has [asked Apple about shared listening](https://developer.apple.com/forums/thread/838157). No official answer was found.
- **Cost:** needs a paid Apple Developer Program membership.
- **Geography:** each user sees their own storefront, so a couple in two countries can find a song missing for one of them.

Verdict: the best fit among the mainstream services, subject to Apple's written answer.

### Deezer

Third-party full playback is not offered, and new app registration is closed. A [recent report](https://github.com/murdos/musicbrainz-userscripts/issues/1195) says the public API shuts down in January 2027. Deezer has not been seen to confirm this. Do not build on it.

### Audius and Jamendo

- **Audius** streams full tracks through a public API. Use is governed by its Open Music License, and artists can opt out ([terms](https://audius.co/documents/TermsOfUse.pdf)).
- **Jamendo** is free for non-commercial use only. Any revenue, including advertising, needs a paid licence ([API terms](https://devportal.jamendo.com/api_terms_of_use)).

Both are legitimate, but neither carries most chart hits.

### Licensed B2B catalogues

[Tuned Global](https://www.tunedglobal.com/services-to-build-streaming-app) and [MassiveMusic](https://massivemusic.com/solutions/digital-platforms) advertise major-label catalogues through an API. Prices are not public. Expect platform fees plus label and publisher licences for each country. This is the only route found that could put popular songs, background playback, sync and your own subscription in one contract.

## Synchronised listening

Sending "song X, position Y" between phones moves no audio, and that is what this app's server does. Each phone then fetches the song itself. The open questions are whether each partner is entitled to the song, and whether the provider allows the shared control. Ask each provider in writing:

> Two paired users, each signed in to their own account, play the same track at the same time with shared play, pause and seek. Our server relays only track IDs and timestamps. Is this permitted, and may the app charge for its non-music features?

## Recommended plan

1. **Now, at no cost:** send that question to Apple. Ask Tuned Global and MassiveMusic for quotes covering your launch countries.
2. **First build step:** define a `MusicProvider` interface (search, metadata, playback handle, capabilities). Capabilities should state whether background play, sync and offline are allowed, so the interface can adapt.
3. **Store songs by ISRC plus provider IDs**, not only a YouTube video ID. Partners on different services can then be matched to the same recording.
4. **Before any public or paid release:** leave out YouTube extraction, JioSaavn, PencariMusic and the cookie-based Spotify client.
5. **Keep the existing server protocol.** It relays metadata only, so it can serve any provider once track IDs are generalised.

## Not verified

- The full Apple Developer Program License Agreement and Audius Open Music License texts.
- B2B prices and country coverage. Vendors do not publish them.
- YouTube policy wording was partly read through a summary, so check the linked pages before quoting them.
