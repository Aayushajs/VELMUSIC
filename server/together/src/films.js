/**
 * What is new in cinemas and on streaming services, and where it can be watched. Only facts and pictures from
 * TMDB (themoviedb.org), whose where-to-watch data is JustWatch's; both have to be named where this is shown.
 * There is no film here: the app opens the service that has it.
 *
 *   GET /v1/films?list=cinemas|streaming|series&lang=hi|ta|te|ml|kn|en&region=IN -> { films: [...] }
 *   GET /v1/films/movie/123?region=IN, /v1/films/tv/123 -> { film }
 *
 * Needs a free TMDB key kept as a secret: npx wrangler secret put TMDB_TOKEN -c together/wrangler.toml
 * Without it the answer is 503 "not_configured" and the app leaves the row out.
 */
const LISTS = ["cinemas", "streaming", "series"];
const LANGUAGES = ["hi", "ta", "te", "ml", "kn", "en"];
const FRESH_S = 6 * 3600;
const DAY_MS = 24 * 3600_000;
const KEEP = 200;
/** Answers this instance still has. TMDB is asked at most once in six hours for each. */
const known = new Map();

export async function filmsRoute(url, env, path) {
  const match = path.match(/^\/v1\/films(?:\/(movie|tv)\/(\d{1,9}))?$/);
  const region = url.searchParams.get("region") ?? "IN";
  if (!match || !/^[A-Z]{2}$/.test(region)) return notFound;
  const [, kind, id] = match;
  const list = url.searchParams.get("list");
  const lang = url.searchParams.get("lang") ?? "";
  if (!kind && (!LISTS.includes(list) || (lang && !LANGUAGES.includes(lang)))) return notFound;
  if (!env.TMDB_TOKEN) return [503, { error: "not_configured", message: "This server has no key for new releases" }];

  const key = [kind ?? list, id ?? lang, region].join("/");
  const kept = known.get(key);
  if (kept && Date.now() < kept.until) return [200, kept.body];
  try {
    const body = kind ? { film: await film(env, kind, id, region) } : { films: await films(env, list, lang, region) };
    if (known.size >= KEEP) known.delete(known.keys().next().value);
    known.set(key, { body, until: Date.now() + FRESH_S * 1000 });
    return [200, body];
  } catch (error) {
    if (error.status === 404) return notFound;
    console.error("films", error.message);
    return kept ? [200, kept.body] : [502, { error: "upstream", message: "New releases can't be reached" }];
  }
}

const notFound = [404, { error: "not_found", message: "Not found" }];

const day = (at) => new Date(at).toISOString().slice(0, 10);

async function films(env, list, lang, region) {
  const now = Date.now();
  const tv = list === "series";
  const query = { sort_by: "popularity.desc", include_adult: "false", region, ...(lang && { with_original_language: lang }) };
  if (list === "cinemas") Object.assign(query, { "release_date.gte": day(now - 45 * DAY_MS), "release_date.lte": day(now), with_release_type: "2|3" });
  else {
    const date = tv ? "first_air_date" : "primary_release_date";
    Object.assign(query, { [`${date}.gte`]: day(now - 365 * DAY_MS), [`${date}.lte`]: day(now), watch_region: region, with_watch_monetization_types: "flatrate|free|ads" });
  }
  const answer = await ask(env, `/discover/${tv ? "tv" : "movie"}`, query);
  return (answer.results ?? []).map((one) => brief(one, tv ? "tv" : "movie")).filter(Boolean);
}

async function film(env, kind, id, region) {
  const one = await ask(env, `/${kind}/${id}`, { append_to_response: "videos,watch/providers,credits", include_video_language: "hi,en,ta,te,ml,kn,null" });
  const where = one["watch/providers"]?.results?.[region];
  const trailer = (one.videos?.results ?? []).filter((v) => v.site === "YouTube" && v.official && v.type === "Trailer" && /^[A-Za-z0-9_-]{11}$/.test(v.key))[0];
  const services = new Map();
  for (const how of ["free", "ads", "flatrate", "rent", "buy"]) {
    for (const p of where?.[how] ?? []) if (!services.has(p.provider_id)) services.set(p.provider_id, { name: words(p.provider_name, 60), logo: picture(p.logo_path, "w92"), how });
  }
  return {
    ...brief(one, kind),
    minutes: Number(one.runtime) || null,
    genres: (one.genres ?? []).map((g) => words(g.name, 40)).slice(0, 5),
    cast: (one.credits?.cast ?? []).slice(0, 8).map((c) => words(c.name, 80)),
    trailer: trailer?.key ?? null,
    where: [...services.values()].slice(0, 12),
    // TMDB's own page of the services; it doesn't give their addresses.
    link: typeof where?.link === "string" && where.link.startsWith("https://www.themoviedb.org/") ? where.link : null,
  };
}

function brief(one, kind) {
  const title = words(one.title ?? one.name, 200);
  if (!title || !Number.isSafeInteger(one.id) || one.adult) return null;
  const date = one.release_date || one.first_air_date || "";
  return {
    kind, id: one.id, title,
    released: /^\d{4}-\d\d-\d\d$/.test(date) ? date : null,
    language: words(one.original_language, 8),
    about: words(one.overview, 1500),
    rating: one.vote_count >= 10 ? Math.round(one.vote_average * 10) / 10 : null,
    poster: picture(one.poster_path, "w342"),
    backdrop: picture(one.backdrop_path, "w780"),
  };
}

const words = (value, max) => (typeof value === "string" ? value.trim().slice(0, max) : "");
const picture = (path, size) => (/^\/[A-Za-z0-9]+\.(jpg|png)$/.test(path ?? "") ? `https://image.tmdb.org/t/p/${size}${path}` : null);

async function ask(env, path, query) {
  const url = new URL((env.TMDB_URL ?? "https://api.themoviedb.org/3") + path);
  for (const [name, value] of Object.entries(query)) url.searchParams.set(name, value);
  const res = await fetch(url, { headers: { Authorization: `Bearer ${env.TMDB_TOKEN}`, Accept: "application/json" }, signal: AbortSignal.timeout(10_000), cf: { cacheTtl: FRESH_S, cacheEverything: true } });
  if (!res.ok) throw Object.assign(new Error(`TMDB answered ${res.status}`), { status: res.status });
  return res.json();
}
