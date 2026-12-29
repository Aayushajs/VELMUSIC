/**
 * Every episode of a series on YouTube. YouTube's public feed of a playlist, which the app reads itself, names only
 * fifteen videos; the rest is told by the YouTube Data API to those with a key.
 *
 *   GET /v1/playlists/{id} -> { videos: [{ id, title, channel, by, published, description }] }
 *
 * Needs a key for "YouTube Data API v3" from a Google Cloud project, free up to 10,000 units a day (a page of 50 costs
 * one), kept as a secret: npx wrangler secret put YOUTUBE_API_KEY -c together/wrangler.toml
 * Without it the answer is 503 "not_configured" and the app shows what the feed names.
 */

/** Only the series the app has (`Show` in YouTubeFilms.kt), so that nobody else uses up the key. */
export const PLAYLISTS = new Set([
  "PLcv2nKXeY99g", "PLd1SzjaJXE2s", "PLbQzpZ_nglVE", "PLLno8jY3GdF0", "PLPuzSLSL35iw", "PLHtTKVLgyDAs", "PLNUtJwQEYTP0", "PLHiYlC5JaBpg",
  "PLDIrNhiPrhV8", "PL4_9Aa96xokdjtCOblrYDvMTOU9kLXZlv", "PL4_9Aa96xokeGPdO71cL2ge3It7xY1d_H", "PLlNHEsFhS-kVqTk8wqVacJ4D0zlVUGfCT", "PLlNHEsFhS-kU2ii5JJNbu4U66vJ6IuuU3",
]);
const FRESH_S = 6 * 3600;
const MAX_PAGES = 20;
/** Answers this instance still has. */
const known = new Map();

export async function playlistRoute(env, path) {
  const id = path.match(/^\/v1\/playlists\/([A-Za-z0-9_-]{12,64})$/)?.[1];
  if (!id || !PLAYLISTS.has(id)) return [404, { error: "not_found", message: "Not found" }];
  if (!env.YOUTUBE_API_KEY) return [503, { error: "not_configured", message: "This server has no key for YouTube" }];
  const kept = known.get(id);
  if (kept && Date.now() < kept.until) return [200, kept.body];
  try {
    const body = { videos: await videos(env, id) };
    known.set(id, { body, until: Date.now() + FRESH_S * 1000 });
    return [200, body];
  } catch (error) {
    console.error("playlists", error.message);
    return kept ? [200, kept.body] : [502, { error: "upstream", message: "YouTube can't be reached" }];
  }
}

async function videos(env, playlist) {
  const all = [];
  let next = "";
  for (let page = 0; page < MAX_PAGES; page++) {
    const url = new URL((env.YOUTUBE_URL ?? "https://www.googleapis.com/youtube/v3") + "/playlistItems");
    for (const [name, value] of Object.entries({ part: "snippet,contentDetails", maxResults: "50", playlistId: playlist, ...(next && { pageToken: next }) })) url.searchParams.set(name, value);
    // In a header, so that the key is in nobody's log of addresses.
    const res = await fetch(url, { headers: { "X-Goog-Api-Key": env.YOUTUBE_API_KEY, Accept: "application/json" }, signal: AbortSignal.timeout(10_000) });
    if (!res.ok) throw new Error(`YouTube answered ${res.status}`);
    const answer = await res.json();
    for (const one of answer.items ?? []) {
      const id = one.contentDetails?.videoId;
      const channel = one.snippet?.videoOwnerChannelId;
      // One that was deleted or made private has no owner any more.
      if (!/^[A-Za-z0-9_-]{11}$/.test(id ?? "") || !channel) continue;
      all.push({
        id, title: words(one.snippet.title, 200), channel, by: words(one.snippet.videoOwnerChannelTitle, 100),
        published: words(one.contentDetails.videoPublishedAt, 30), description: words(one.snippet.description, 500),
      });
    }
    next = answer.nextPageToken;
    if (!next) break;
  }
  return all;
}

const words = (value, max) => (typeof value === "string" ? value.trim().slice(0, max) : "");
