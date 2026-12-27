// Whole playlists, with a stand-in for the YouTube Data API. No server needed: node together/test/playlists.mjs
import { createServer } from "node:http";
import { readFileSync } from "node:fs";
import { PLAYLISTS, playlistRoute } from "../src/playlists.js";

let checks = 0, failures = 0;
const check = (ok, what) => { checks++; if (!ok) failures++; console.log(ok ? "  ok  " : " FAIL ", what); };
const asked = [];
let status = 200;
const one = (n, more = {}) => ({ snippet: { title: `Episode ${n}`, description: "About", videoOwnerChannelId: "UCowner", videoOwnerChannelTitle: "Owner", ...more }, contentDetails: { videoId: `video${String(n).padStart(6, "0")}`, videoPublishedAt: "2026-01-01T00:00:00Z" } });
const youTube = createServer((req, res) => {
  const url = new URL(req.url, "http://x");
  asked.push({ path: url.pathname, query: Object.fromEntries(url.searchParams), key: req.headers["x-goog-api-key"] });
  const first = !url.searchParams.get("pageToken");
  const body = first ? { nextPageToken: "two", items: Array.from({ length: 50 }, (_, i) => one(i + 1)) } : { items: [one(51), one(52, { videoOwnerChannelId: undefined, title: "Private video" })] };
  res.writeHead(status, { "Content-Type": "application/json" }).end(JSON.stringify(body));
}).listen(0);
await new Promise((r) => youTube.once("listening", r));
const env = { YOUTUBE_API_KEY: "secret", YOUTUBE_URL: `http://127.0.0.1:${youTube.address().port}` };
const [cid, crime, city] = PLAYLISTS;

check((await playlistRoute({}, `/v1/playlists/${cid}`))[0] === 503 && asked.length === 0, "without a key it says so and asks nobody");
const [code, list] = await playlistRoute(env, `/v1/playlists/${cid}`);
check(code === 200 && list.videos.length === 51, "every page is read, without what is private");
check(asked.length === 2 && asked[0].path === "/playlistItems" && asked[0].query.playlistId === cid && asked[1].query.pageToken === "two", "one page after the other");
check(asked[0].key === "secret" && !("key" in asked[0].query) && !JSON.stringify(list).includes("secret"), "the key goes in a header and stays here");
check(list.videos[0].id === "video000001" && list.videos[0].channel === "UCowner" && list.videos[0].by === "Owner", "each video says whose it is");
await playlistRoute(env, `/v1/playlists/${cid}`);
check(asked.length === 2, "the next one costs nothing");
for (const bad of ["/v1/playlists", "/v1/playlists/PLsomebodyelses00", "/v1/playlists/../x"]) check((await playlistRoute(env, bad))[0] === 404, `refuses ${bad}`);
check(asked.length === 2, "and asks nobody for those");
status = 403;
check((await playlistRoute(env, `/v1/playlists/${crime}`))[0] === 502, "says so when YouTube refuses");
status = 200;
check((await playlistRoute(env, `/v1/playlists/${crime}`))[0] === 200, "and doesn't remember it");
const app = readFileSync(new URL("../../../cinema/src/main/kotlin/com/sanayu/music/cinema/YouTubeFilms.kt", import.meta.url), "utf8");
const shows = [...app.split("internal enum class Show(")[1].split("\n}\n".replace(/\n/g, app.includes("\r\n") ? "\r\n" : "\n"))[0].matchAll(/"(PL[A-Za-z0-9_-]+)"/g)].map((m) => m[1]);
check(shows.length === PLAYLISTS.size && shows.every((id) => PLAYLISTS.has(id)), "the app's series and the server's are the same");
youTube.close();
console.log(`${checks - failures}/${checks}`);
process.exit(failures ? 1 : 0);
