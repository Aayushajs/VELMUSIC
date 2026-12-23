// Partner notifications, against a stand-in for Google: `npm run together:test:pair`. Starts its own server.
import { spawn } from "node:child_process";
import { createServer } from "node:http";
import { generateKeyPairSync } from "node:crypto";
import { mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const BASE = "http://127.0.0.1:8790";
const pushes = [];
let gone = false;
const google = createServer((req, res) => {
  let raw = "";
  req.on("data", (d) => (raw += d));
  req.on("end", () => {
    res.setHeader("Content-Type", "application/json");
    if (req.url === "/token") return res.end(JSON.stringify({ access_token: "test-token", expires_in: 3600 }));
    pushes.push({ url: req.url, auth: req.headers.authorization, ...JSON.parse(raw).message });
    if (gone) res.statusCode = 404;
    res.end("{}");
  });
}).listen(8791, "127.0.0.1");

const { privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048, privateKeyEncoding: { type: "pkcs8", format: "pem" }, publicKeyEncoding: { type: "spki", format: "pem" } });
const account = JSON.stringify({ project_id: "demo", client_email: "t@demo", private_key: privateKey });
const state = mkdtempSync(join(tmpdir(), "pair-"));
const args = ["node_modules/wrangler/bin/wrangler.js", "dev", "-c", "together/wrangler.toml", "--port", "8790", "--inspector-port", "9332", "--persist-to", state,
  "--var", `FCM_SERVICE_ACCOUNT:${account}`, "--var", "FCM_URL:http://127.0.0.1:8791", "--var", "FCM_TOKEN_URL:http://127.0.0.1:8791/token"];
const log = join(state, "log.txt");
const server = spawn(process.execPath, args, { env: { ...process.env, WRANGLER_SEND_METRICS: "false" } });
let output = "";
server.stdout.on("data", (d) => (output += d));
server.stderr.on("data", (d) => (output += d));

let checks = 0, failures = 0;
const check = (ok, label) => { checks++; if (!ok) failures++; console.log(`  ${ok ? "ok  " : "FAIL"} ${label}`); };
const call = async (method, path, who, body) => {
  const res = await fetch(BASE + path, { method, headers: who ? { Authorization: `Bearer ${who.pairId}.${who.secret}` } : {}, body: body && JSON.stringify(body) });
  return { status: res.status, ...(await res.json()) };
};
const song = (id, title) => ({ id, title, artist: "Artist", thumbnail: "https://i.ytimg.com/vi/x/hq.jpg" });

try {
  for (let i = 0; i < 40; i++) {
    if (await fetch(`${BASE}/v1/health`).then((r) => r.ok, () => false)) break;
    await new Promise((r) => setTimeout(r, 500));
  }
  const a = await call("POST", "/v1/pairs", null, { name: "Asha" });
  check(a.status === 201 && a.code?.length === 6, "a phone starts a pair and gets a code");
  check((await call("POST", "/v1/pairs/playing", a, song("aaaaaaaaaaa", "One"))).result === "no_partner", "nothing is sent before a partner joins");
  const b = await call("POST", "/v1/pairs/join", null, { code: a.code.toLowerCase(), name: "Ben" });
  check(b.status === 200 && b.partner === "Asha", "the partner joins with the code");
  check((await call("POST", "/v1/pairs/join", null, { code: a.code, name: "X" })).status === 404, "a code works once");
  check((await call("GET", "/v1/pairs/me", { ...a, secret: "wrong" })).status === 401, "a wrong secret is refused");
  await call("PUT", "/v1/pairs/token", a, { token: "phone-a" });
  await call("PUT", "/v1/pairs/token", b, { token: "phone-b" });
  const me = await call("GET", "/v1/pairs/me", a);
  check(me.partner === "Ben" && me.partnerReachable, "each sees the other");

  const first = await call("POST", "/v1/pairs/playing", a, song("aaaaaaaaaaa", "One"));
  const p = pushes[0];
  check(first.result === "sent" && p?.token === "phone-b", "the partner's phone gets the push, not the sender's");
  check(p?.data.title === "One" && p.data.from === "Asha" && p.data.alert === "1" && p.android.priority === "HIGH", "it says who and what, with sound");
  check(p?.auth === "Bearer test-token" && p.url === "/v1/projects/demo/messages:send", "it is signed for the right project");
  check((await call("POST", "/v1/pairs/playing", a, song("aaaaaaaaaaa", "One"))).result === "skipped", "pause and resume doesn't notify again");
  check((await call("POST", "/v1/pairs/playing", a, song("bbbbbbbbbbb", "Two"))).result === "skipped" && pushes.length === 1, "skipping quickly doesn't flood");
  await new Promise((r) => setTimeout(r, 5_200));
  const second = await call("POST", "/v1/pairs/playing", a, song("bbbbbbbbbbb", "Two"));
  check(second.result === "sent" && second.alert === false && pushes[1]?.data.alert === "0", "the next song updates silently");
  await call("POST", "/v1/pairs/playing", b, song("ccccccccccc", "Three"));
  check(pushes[2]?.token === "phone-a" && pushes[2].data.from === "Ben", "it works the other way round");
  check((await call("POST", "/v1/pairs/playing", a, { id: "bad", title: "x" })).status === 400, "a bad song is refused");

  const invited = await call("POST", "/v1/pairs/invite", a, { code: "ABC234" });
  check(invited.result === "sent" && pushes.at(-1).token === "phone-b" && pushes.at(-1).data.code === "ABC234", "opening a room invites the partner");

  const c = await call("POST", "/v1/pairs", null, { name: "C" });
  const d = await call("POST", "/v1/pairs/join", null, { code: c.code, name: "D" });
  await call("PUT", "/v1/pairs/token", d, { token: "phone-d" });
  gone = true;
  check((await call("POST", "/v1/pairs/playing", c, song("aaaaaaaaaaa", "One"))).result === "gone", "an uninstalled app is noticed");
  check((await call("GET", "/v1/pairs/me", c)).partnerReachable === false, "and no longer pushed to");
  check(pushes.at(-1).token === "phone-d", "another couple's push stays with them");
  await call("DELETE", "/v1/pairs/me", b);
  check((await call("GET", "/v1/pairs/me", a)).status === 401, "unlinking ends it for both");
} catch (error) {
  failures++;
  console.error(error, output.slice(-1500));
}
writeFileSync(log, output);
console.log(`\n${checks - failures}/${checks} checks passed`);
google.close();
if (process.platform === "win32") spawn("taskkill", ["/pid", String(server.pid), "/T", "/F"]).on("exit", () => process.exit(failures ? 1 : 0));
else { server.kill(); process.exit(failures ? 1 : 0); }
