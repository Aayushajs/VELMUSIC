# MovieBox Provider Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add an opt-in, authorization-safe MovieBox provider to Cinema.

**Architecture:** Use a typed H5 client for live-known public request shapes and a separately typed mobile client that cannot make a request without caller-supplied authorized request material. Map safe catalogue data through the existing `FilmSource` and Cinema models; block playback unless bounded resource validation passes.

**Tech Stack:** Kotlin, kotlinx.serialization JSON, OkHttp, JUnit, existing Media3 player.

**Spec:** `docs/superpowers/specs/2026-12-26-moviebox-design.md`

## Global Constraints

- Keep MovieBox disabled by default and all hosts/configuration externalized.
- Do not implement guest authentication, client impersonation, or signing.
- Keep mobile and H5 formats separate.
- Never persist or blindly accept a signed stream URL.

## Review Focus

- Missing mobile authorization must fail before transport invocation; Task 1 test.
- H5 data missing optional fields must not yield malformed titles; Task 2 test.
- An episode selector must remain in a resource identity; Task 3 test.
- Update/placeholder length or CDN must be rejected even after HTTP 200; Task 4 test.
- Existing Archive/YouTube searches must remain unchanged while MovieBox is disabled; Task 5 test.

---

### Task 1: Typed transport and authorization boundary

**Files:**
- Create: `cinema/src/main/kotlin/com/sanayu/music/cinema/MovieBoxClient.kt`
- Test: `cinema/src/test/kotlin/com/sanayu/music/cinema/MovieBoxClientTest.kt`

**Interfaces:**
- Produces `MovieBoxTransport`, `MovieBoxResult`, `MovieBoxAuthProvider`, and separately typed H5/mobile clients.

- [ ] Write a failing test proving unauthorised mobile requests return `AUTH_CONFIGURATION_REQUIRED` and do not invoke transport.
- [ ] Implement the minimal transport/result/auth interfaces and mobile endpoint methods.
- [ ] Run `:cinema:test` and verify the test passes.

### Task 2: H5 catalogue parsing

**Files:**
- Create: `cinema/src/main/kotlin/com/sanayu/music/cinema/MovieBoxCatalogue.kt`
- Test: `cinema/src/test/kotlin/com/sanayu/music/cinema/MovieBoxCatalogueTest.kt`

**Interfaces:**
- Consumes `MovieBoxH5Client`.
- Produces `MovieBoxCatalogue : FilmSource`.

- [ ] Write failing fixture tests for documented H5 search construction, title mapping, detail path, pagination and incomplete cards.
- [ ] Implement H5 request construction and JSON mapping without accepting media links.
- [ ] Run `:cinema:test` and verify the tests pass.

### Task 3: Seasons, subtitles, and resource identity

**Files:**
- Modify: `cinema/src/main/kotlin/com/sanayu/music/cinema/MovieBoxClient.kt`
- Test: `cinema/src/test/kotlin/com/sanayu/music/cinema/MovieBoxClientTest.kt`

- [ ] Write failing tests for selected season/episode propagation and subtitle field mapping.
- [ ] Implement resource/caption request descriptors with no invented mobile payload.
- [ ] Run `:cinema:test` and verify the tests pass.

### Task 4: Resource validator

**Files:**
- Create: `cinema/src/main/kotlin/com/sanayu/music/cinema/MovieBoxResourceValidator.kt`
- Test: `cinema/src/test/kotlin/com/sanayu/music/cinema/MovieBoxResourceValidatorTest.kt`

- [ ] Write failing tests for valid MP4 metadata, bad content type, expired URL, placeholder duration, disallowed CDN, and mismatched episode identity.
- [ ] Implement pure bounded-probe validation.
- [ ] Run `:cinema:test` and verify the tests pass.

### Task 5: Opt-in application wiring and verification

**Files:**
- Modify: `app/build.gradle.kts`, `local.properties.template`, `app/src/main/kotlin/com/sanayu/music/watch/CinemaRepository.kt`, `cinema/src/main/kotlin/com/sanayu/music/cinema/FilmSource.kt`
- Test: `cinema/src/test/kotlin/com/sanayu/music/cinema/MovieBoxCatalogueTest.kt`

- [ ] Write a failing test proving disabled MovieBox does not alter existing source routing.
- [ ] Add BuildConfig configuration, construct MovieBox only when enabled, and preserve existing providers.
- [ ] Run cinema and app unit tests, then build the Android debug variant.
