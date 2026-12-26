# Product evolution plan

From a music player with rooms to a place to listen, watch and talk together. Progress is in [IMPLEMENTATION_TRACKER.md](IMPLEMENTATION_TRACKER.md); the design is in [NEW_ARCHITECTURE.md](NEW_ARCHITECTURE.md).

## Principles

- Extend what exists. Every new server message is optional, and a phone without it keeps working.
- No fake content. Films and series come from a real catalogue whose items carry a public-domain or Creative Commons licence, with the licence and source shown on the page.
- No DRM is bypassed and no commercial service is imitated.
- A feature is "done" when it has been run, not when its screen exists.

## Order

| Step | Content | Specification |
| :-- | :-- | :-- |
| 1 | Audit and plan | Phase 1 |
| 2 | Spacing tokens, one page margin | Phases 2, 15 |
| 3 | Network quality, shared by images and video | Phase 8 |
| 4 | Song picker: filters, preview, choose then send, real error state | Phases 10, 11 |
| 5 | Scanner results sent to a partner or a room | Phase 9 |
| 6 | Chat bubbles that move with real message states | Phase 12 |
| 7 | Avatar studio, and avatars in rooms and chat | Phase 3 |
| 8 | Cinema: catalogue, details, player, downloads, watchlist, resume | Phases 4, 5 |
| 9 | Watch party in rooms and couples | Phase 6 |
| 10 | Local file sharing between two phones | Phase 7 |
| 11 | Shared watchlists, movie nights, activity feed | Phase 13 |

## Decisions

- **Catalogue: Internet Archive.** Free, needs no key, states a licence per item, and gives MD5 sums for files. The licence is what the uploader declared, so the app shows it and links to the source. A commercial catalogue would need a contract and DRM keys.
- **No new backend.** Watch parties are part of the existing room object. No film ever passes through the server.
- **WebRTC is not added yet.** It adds a native library per ABI and does not work between most mobile networks without a paid TURN relay. Phones on one Wi-Fi or hotspot can connect directly without either.
