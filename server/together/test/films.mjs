// New releases, with a stand-in for TMDB. No server needed: node together/test/films.mjs
import { createServer } from "node:http";
import { filmsRoute } from "../src/films.js";

let checks = 0, failures = 0;
const check = (ok, what) => { checks++; if (!ok) failures++; console.log(ok ? "  ok  " : " FAIL ", what); };
const asked = [];
let status = 200;
const tmdb = createServer((req, res) => {
  const url = new URL(req.url, "http://x");
  asked.push({ path: url.pathname, query: Object.fromEntries(url.searchParams), key: req.headers.authorization });
  const film = { id: 7, title: "Naya", release_date: "2026-12-18", original_language: "hi", overview: "About", vote_average: 7.26, vote_count: 50, poster_path: "/abc.jpg", backdrop_path: "/../x.jpg" };
  const body = url.pathname.startsWith("/discover") ? { results: [film, { id: 8, title: "Bad", adult: true }, { title: "no id" }] } : {
    ...film, runtime: 140, genres: [{ name: "Drama" }], credits: { cast: [{ name: "Someone" }] },
    videos: { results: [{ site: "YouTube", official: false, type: "Trailer", key: "aaaaaaaaaaa" }, { site: "YouTube", official: true, type: "Trailer", key: "bbbbbbbbbbb" }] },
    "watch/providers": { results: { IN: { link: "https://www.themoviedb.org/movie/7/watch?locale=IN", flatrate: [{ provider_id: 1, provider_name: "Service", logo_path: "/l.png" }], rent: [{ provider_id: 1, provider_name: "Service" }] } } },
  };
  res.writeHead(status, { "Content-Type": "application/json" }).end(JSON.stringify(body));
}).listen(0);
await new Promise((r) => tmdb.once("listening", r));
const env = { TMDB_TOKEN: "secret", TMDB_URL: `http://127.0.0.1:${tmdb.address().port}` };
const get = (address, with_ = env) => { const url = new URL(address, "http://x"); return filmsRoute(url, with_, url.pathname); };

check((await get("/v1/films?list=cinemas", {}))[0] === 503 && asked.length === 0, "without a key it says so and asks nobody");
const [code, list] = await get("/v1/films?list=cinemas&lang=hi");
check(code === 200 && list.films.length === 1 && list.films[0].title === "Naya" && list.films[0].rating === 7.3, "a list has only whole titles for everyone");
check(list.films[0].poster === "https://image.tmdb.org/t/p/w342/abc.jpg" && list.films[0].backdrop === null, "pictures are only TMDB's own");
check(asked[0].key === "Bearer secret" && asked[0].query.region === "IN" && asked[0].query.with_original_language === "hi", "asked for India, in the language, with the key");
check(!JSON.stringify(list).includes("secret"), "the key stays here");
await get("/v1/films?list=cinemas&lang=hi");
check(asked.length === 1, "the next one costs nothing");
await get("/v1/films?list=series");
check(asked[1].path === "/discover/tv" && asked[1].query.watch_region === "IN", "series come from television");
const { film } = (await get("/v1/films/movie/7"))[1];
check(film.trailer === "bbbbbbbbbbb", "only an official trailer");
check(film.where.length === 1 && film.where[0].how === "flatrate" && film.link.startsWith("https://www.themoviedb.org/"), "each service once, the best way first");
for (const bad of ["/v1/films", "/v1/films?list=all", "/v1/films?list=cinemas&lang=xx", "/v1/films?list=cinemas&region=in%26x", "/v1/films/person/1", "/v1/films/movie/x"]) check((await get(bad))[0] === 404, `refuses ${bad}`);
status = 500;
check((await get("/v1/films/movie/9"))[0] === 502, "says so when TMDB is down");
status = 404;
check((await get("/v1/films/movie/10"))[0] === 404, "and when it has no such film");
tmdb.close();
console.log(`${checks - failures}/${checks}`);
process.exit(failures ? 1 : 0);
