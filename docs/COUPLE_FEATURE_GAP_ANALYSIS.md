# Couple feature gap analysis

Audit date: 23 December 2026, at commit `3a5f2b9`. Nothing in this document has been implemented.

**In short:** synchronised listening is mostly there. Accounts and friends are a good starting point. Private chat, media, push notifications and every relationship feature are missing.

Status: **Ready** = works for a couple with little or no change. **Partial** = a base exists. **Missing** = build it.

## Couple music room

| Requirement | Status | Today | Work needed |
| :-- | :-- | :-- | :-- |
| Exactly two partners | Partial | Up to 32 members | Rooms tied to a couple, limited to two accounts |
| Private rooms | Partial | Code plus host approval, no account check | Sign-in on the socket and a membership check |
| Same song at the same time | Ready | Host-led sync with drift correction | None |
| Play, pause, seek | Partial | Guests may control only if the host allows it | Allow both by default |
| Next, previous | Partial | As above. A lone guest cannot pass a skip vote | Direct control for both, no voting |
| Shared queue | Partial | Guests add, and remove their own songs. The host's phone owns the order | Shared editing. A server-owned queue later |
| Shared playlists | Missing | Share links are fixed snapshots | Playlist tables and live updates |
| Song reactions | Partial | Eight emoji, live only | Save reactions if you want history |
| Synchronised lyrics | Partial | Timed lyrics follow each phone's own player, which is in sync | Confirm on two phones. Check lyrics licensing |

## Couple communication

| Requirement | Status | Today | Work needed |
| :-- | :-- | :-- | :-- |
| Private real-time chat | Partial | Room chat, last 60 messages, deleted with the room | Permanent conversation, history and offline delivery |
| Song sharing | Partial | Adding to the queue, and links | Song card message |
| Voice notes | Missing | Microphone permission exists for song recognition | Recorder, upload, player, R2 storage |
| Image sharing | Missing | None | Picker, compression, upload, R2 storage |
| Typing indicators | Missing | None | Short-lived socket event |
| Read receipts | Missing | None | Last-read marker for each partner |
| Notifications | Missing | Local notifications only | Firebase Cloud Messaging and a token table |

## Relationship features

| Requirement | Status | Work needed |
| :-- | :-- | :-- |
| Couple profile and invitation | Partial: friend requests and invite codes can be adapted | `couples` table, one active couple per user, unlink flow |
| Relationship duration counter | Missing | Start date on the couple |
| Anniversary reminders | Missing | Local alarms, plus push |
| Love notes | Missing | Table and screen |
| Miss You button | Missing | Push notification with a rate limit |
| Shared memories | Missing | Media storage and a timeline |
| Daily couple questions | Missing | Question set, answers, daily schedule |

## What to reuse

| Existing code | Use for |
| :-- | :-- |
| `TogetherSession`, `TogetherSocket`, `TogetherSync` | Couple room, almost unchanged |
| `server/together` Durable Object | Couple room and live chat events |
| `server/src` sign-in and sessions | Couple accounts |
| Friend request flow | Partner invitation |
| `TogetherChatScreen.kt` | Starting point for chat UI |
| Presence publisher | "What my partner is playing" |
| Player, lyrics, library, Liquid components | As they are |

## Backend recommendation: stay on Cloudflare

The existing backend can be extended to support couple accounts and permanent chat. A migration is not needed.

| Need | Service | Why |
| :-- | :-- | :-- |
| APIs | Workers | Already used |
| Live room, typing, delivery | One Durable Object per couple | One ordered connection point for two people |
| Accounts, couples, messages, notes, dates | D1 | Already used, relational |
| Images and voice notes | R2 | Private media storage. Currently not configured |
| Push | Firebase Cloud Messaging | The standard way to wake a closed Android app |
| Reminders | Cron Triggers | Runs inside Workers |

PostgreSQL is not needed for this data. Reconsider if you need heavy analytics. Moving chat to Firestore would split accounts across two systems.

**Cost:** the free plans suit development. Published limits include 100,000 Worker requests a day, 5 GB of D1 storage and 10 GB of R2 storage. Check [Workers](https://developers.cloudflare.com/workers/platform/pricing/), [Durable Objects](https://developers.cloudflare.com/durable-objects/platform/pricing/) and [R2](https://developers.cloudflare.com/r2/pricing/) pricing before launch.

### Tables to add

`couples`, `couple_members`, `couple_invites`, `messages`, `message_reads`, `media`, `device_tokens`, `playlists`, `playlist_items`, `notes`, `memories`, `important_dates`, `questions`, `answers`

### Security work before launch

- Require a signed-in session on the room socket. Today the room code is enough to ask to join.
- Keep media private, using short-lived links.
- Decide early whether chat is end-to-end encrypted. Adding it later is hard.
- Define what happens to shared data after a break-up: unlink, export, delete.
- Add blocking and reporting, which app stores expect where users can message each other.

## Suggested order

1. **Own identity:** name, icon, application ID, Cloudflare account, Firebase project, signing key.
2. **Music provider decision.** It shapes everything else. See [MUSIC_PROVIDER_ANALYSIS.md](MUSIC_PROVIDER_ANALYSIS.md).
3. **Couple accounts:** sign-in, invitation, two-person limit.
4. **Couple room:** equal control and a permanent room.
5. **Chat and push:** text first, then images and voice notes.
6. **Relationship features:** counter, dates, Miss You, notes, then memories and questions.
