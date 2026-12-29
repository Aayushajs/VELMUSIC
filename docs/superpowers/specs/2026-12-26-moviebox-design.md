# MovieBox Provider Design

## Intent

Add MovieBox as an opt-in Cinema provider without changing the existing UI, Room
models, download flow, or Media3 player. The default build remains disabled.

## Constraints

- Mobile and H5 BFF formats are separate clients.
- The app must not emulate the official Android client, generate guest tokens, or
  implement reverse-engineered signing.
- A mobile call needs an explicit, configured authorization provider. Missing
  authorization returns `AUTH_CONFIGURATION_REQUIRED` before any network call.
- No media URL is accepted until bounded validation establishes that it is a
  credible, non-placeholder video for the selected title/episode.
- Signed resource URLs are transient and are never persisted as download URLs.

## Evidence

The H5 `/home` endpoint was live-probed on 2026-12-26: HTTP 200,
`application/json`, `{"code":0,"message":"ok","data":...}`. The response
contains subject cards with `subjectId`, `subjectType`, `title`, `releaseDate`,
`cover.url`, `detailPath`, and `updateInfo`.

Public sources document H5 `POST /subject/search` with `keyword`, `page`,
`perPage`, and `subjectType`; `GET /detail?detailPath=...`; and
`GET /subject/download` with `subjectId`, `detailPath`, `se`, and `ep`.
Mobile routes and their methods are known, but their authenticated request
schemas must be supplied by the configured authorization integration rather
than guessed.

## Architecture

`MovieBoxH5Client` owns the known H5 request shapes and response mapping.
`MovieBoxMobileClient` names every requested mobile endpoint, but requires an
authorized request factory to supply its documented headers/query/body.
`MovieBoxCatalogue` implements the existing `FilmSource` interface and maps
H5 cards/details into `Title` and `TitleDetails`; it is only constructed when
the app configuration enables MovieBox.

`MovieBoxResourceValidator` performs deterministic validation over bounded
metadata/probe results. The Android transport may provide those probes later;
without authorized mobile resource resolution it accepts no resource.

## Non-goals

No credential acquisition, request signing, DRM circumvention, membership
bypass, proxy service, download implementation, database migration, or UI
redesign is included.
