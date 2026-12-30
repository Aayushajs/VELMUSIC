// Where a relay's password comes from, against a stand-in for Cloudflare: `npm run together:test:turn`.
import { createServer } from "node:http";
import { register } from "node:module";

// call.js only needs the name of this one outside of Cloudflare.
register("data:text/javascript," + encodeURIComponent(`export async function resolve(name, context, next) {
  return name === "cloudflare:workers" ? { url: "data:text/javascript,export class DurableObject {}", shortCircuit: true } : next(name, context);
}`));
const { iceServers } = await import("../src/call.js");

let checks = 0, failures = 0;
const check = (ok, label) => { checks++; if (!ok) failures++; console.log(`  ${ok ? "ok  " : "FAIL"} ${label}`); };
const said = [];
console.error = (...words) => said.push(words.join(" "));

let mode = "ok", asked;
const relay = createServer((req, res) => {
  let raw = "";
  req.on("data", (d) => (raw += d));
  req.on("end", () => {
    asked = { url: req.url, auth: req.headers.authorization, body: JSON.parse(raw) };
    if (mode === "slow") return;
    res.statusCode = mode === "refuse" ? 401 : 201;
    res.end(mode === "odd" ? "{}" : JSON.stringify({ iceServers: [
      { urls: ["stun:stun.cloudflare.com:3478"] },
      { urls: ["turn:turn.cloudflare.com:3478?transport=udp", "turns:turn.cloudflare.com:443?transport=tcp", "http://nowhere"], username: "u1", credential: "c1" },
    ] }));
  });
}).listen(0, "127.0.0.1");
await new Promise((r) => relay.on("listening", r));
const env = { STUN_URLS: "stun:stun.example.com:3478", TURN_KEY_ID: "key1", TURN_KEY_API_TOKEN: "k1-private", TURN_KEY_URL: `http://127.0.0.1:${relay.address().port}` };

const good = await iceServers(env);
check(asked.url === "/v1/turn/keys/key1/credentials/generate-ice-servers" && asked.auth === "Bearer k1-private" && asked.body.ttl === 7200, "the relay is asked with the key, for two hours");
check(good.relay && good.servers[1].username === "u1" && good.servers[1].credential === "c1" && good.servers[1].urls.length === 2, "its password and addresses go to the phone");
check(!JSON.stringify(good).includes("k1-private"), "the key itself doesn't");
for (const [how, label] of [["refuse", "refuses"], ["odd", "answers nonsense"], ["slow", "doesn't answer"]]) {
  mode = how;
  const from = Date.now(), without = await iceServers(env);
  check(!without.relay && without.servers.length === 1 && Date.now() - from < 3_000, `when it ${label}, the call goes on without it`);
}
check((await iceServers({ ...env, TURN_SECRET: "s", TURN_URLS: "turn:own.example.com:3478" })).servers[1].urls[0] === "turn:own.example.com:3478", "or over the own relay, if there is one");
check((await iceServers({ STUN_URLS: env.STUN_URLS })).relay === false, "without a key nobody is asked");
check(said.length > 0 && !said.join().includes("k1-private") && !said.join().includes("key1"), "nothing private is in the log");
console.log(`\n${checks - failures}/${checks} checks passed`);
process.exit(failures ? 1 : 0);
