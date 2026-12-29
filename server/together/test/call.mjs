// Calls between two linked phones, against a stand-in for Google: `npm run together:test:call`. Starts its own server.
import WebSocket from "ws";
import { spawn } from "node:child_process";
import { createServer } from "node:http";
import { createHmac, generateKeyPairSync, randomUUID } from "node:crypto";
import { mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const PORT = 8794, GOOGLE = 8795;
const BASE = `http://127.0.0.1:${PORT}`;
const TURN_SECRET = "a-secret-only-the-relay-knows";
const RING = 4_000, SETUP = 4_000, LOST = 3_000;
const pushes = [];
const google = createServer((req, res) => {
  let raw = "";
  req.on("data", (d) => (raw += d));
  req.on("end", () => {
    res.setHeader("Content-Type", "application/json");
    if (req.url === "/token") return res.end(JSON.stringify({ access_token: "test-token", expires_in: 3600 }));
    pushes.push(JSON.parse(raw).message);
    res.end("{}");
  });
}).listen(GOOGLE, "127.0.0.1");

const { privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048, privateKeyEncoding: { type: "pkcs8", format: "pem" }, publicKeyEncoding: { type: "spki", format: "pem" } });
const account = JSON.stringify({ project_id: "demo", client_email: "t@demo", private_key: privateKey });
const state = mkdtempSync(join(tmpdir(), "call-"));
const vars = {
  FCM_SERVICE_ACCOUNT: account, FCM_URL: `http://127.0.0.1:${GOOGLE}`, FCM_TOKEN_URL: `http://127.0.0.1:${GOOGLE}/token`,
  TURN_SECRET, TURN_URLS: "turn:turn.example.com:3478?transport=udp,turns:turn.example.com:443?transport=tcp,http://not-a-relay",
  CALL_RING_MS: RING, CALL_SETUP_MS: SETUP, CALL_LOST_MS: LOST,
};
const args = ["node_modules/wrangler/bin/wrangler.js", "dev", "-c", "together/wrangler.toml", "--port", String(PORT), "--inspector-port", "9334", "--persist-to", state,
  ...Object.entries(vars).flatMap(([k, v]) => ["--var", `${k}:${v}`])];
const server = spawn(process.execPath, args, { env: { ...process.env, WRANGLER_SEND_METRICS: "false" } });
let output = "";
server.stdout.on("data", (d) => (output += d));
server.stderr.on("data", (d) => (output += d));

let checks = 0, failures = 0;
const check = (ok, label) => { checks++; if (!ok) failures++; console.log(`  ${ok ? "ok  " : "FAIL"} ${label}`); };
const DUE = 10_000, NOTHING = 700;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const api = async (method, path, who, body) => {
  const res = await fetch(BASE + path, { method, headers: who ? { Authorization: `Bearer ${who.pairId}.${who.secret}` } : {}, body: body && JSON.stringify(body) });
  return { status: res.status, ...(await res.json()) };
};
const couple = async (tokens = true) => {
  const a = await api("POST", "/v1/pairs", null, { name: "Asha" });
  const b = await api("POST", "/v1/pairs/join", null, { code: a.code, name: "Ben" });
  a.phone = `phone-${a.secret.slice(0, 6)}`;
  b.phone = `phone-${b.secret.slice(0, 6)}`;
  if (tokens) for (const who of [a, b]) await api("PUT", "/v1/pairs/token", who, { token: who.phone });
  return [a, b];
};
const phone = async (who) => {
  const ws = new WebSocket(`${BASE.replace("http", "ws")}/v1/pairs/call/socket`, { headers: { Authorization: `Bearer ${who.pairId}.${who.secret}` } });
  const inbox = [];
  const p = {
    ws, inbox, closed: null, token: null,
    send(t, call, more = {}) { ws.send(JSON.stringify({ t, call, token: p.token, ...more })); },
    async next(t, ms = DUE, test = () => true) {
      for (const end = Date.now() + ms; Date.now() < end; await sleep(15)) {
        const i = inbox.findIndex((m) => m.t === t && test(m));
        if (i >= 0) {
          const got = inbox.splice(i, 1)[0];
          if (got.call?.token) p.token = got.call.token;
          return got;
        }
      }
      return null;
    },
  };
  ws.on("message", (d) => inbox.push(d.toString() === "pong" ? { t: "pong" } : JSON.parse(d)));
  ws.on("close", (code) => (p.closed = code));
  await new Promise((resolve, reject) => ws.on("open", resolve).on("error", reject));
  p.hello = await p.next("call.hello");
  return p;
};
const pushTo = async (who, type, call) => {
  for (const end = Date.now() + DUE; Date.now() < end; await sleep(15)) {
    const found = pushes.find((p) => p.token === who.phone && p.data.type === type && p.data.call === call);
    if (found) return found;
  }
  return null;
};
const talk = async (pa, pb, video = false) => {
  const id = randomUUID();
  pa.send("call.invite", id, { video });
  await pa.next("call.invited");
  await pb.next("call.invite");
  pb.send("call.accept", id);
  await pb.next("call.accepted");
  await pa.next("call.accept");
  return id;
};
const SDP = "v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\n";
const CANDIDATE = { mid: "0", line: 0, sdp: "candidate:1 1 udp 2122260223 192.168.1.5 50000 typ host" };

const scenarios = {
  async "a call that is answered"() {
    const [a, b] = await couple();
    const [pa, pb] = await Promise.all([phone(a), phone(b)]);
    check(pa.hello.call === null, "nothing is going on to begin with");
    const id = randomUUID();
    pa.send("call.invite", id, { video: true });
    const invited = await pa.next("call.invited");
    check(invited?.call.id === id && invited.call.mine && invited.call.state === "inviting", "the caller hears that it rings");
    check(!("ice" in invited.call), "and gets no relay password before anyone answers");
    const invite = await pb.next("call.invite");
    check(invite?.call.id === id && invite.call.video && !invite.call.mine, "the other phone is told");
    check(invite.call.token && invite.call.token !== invited.call.token, "each phone has its own token for the call");
    const push = await pushTo(b, "call_invite", id);
    check(push?.data.name === "Asha" && push.data.video === "1" && push.android.priority === "HIGH" && push.android.ttl === "45s", "and woken by an urgent push that dies with the ringing");
    check(!/v=0|candidate|credential|turn:/.test(JSON.stringify(push)) && !JSON.stringify(push).includes(invite.call.token), "which carries nothing secret");
    pb.send("call.ringing", id);
    check((await pa.next("call.ringing"))?.call === id, "the caller sees it ringing");
    pb.send("call.ringing", id);
    check((await pa.next("call.ringing", NOTHING)) === null, "once");
    pa.send("call.offer", id, { sdp: SDP, round: 1 });
    check((await pa.next("call.error"))?.code === "not_answered" && (await pb.next("call.offer", NOTHING)) === null, "nothing is passed on before it is answered");
    pb.send("call.accept", id);
    const accepted = await pb.next("call.accepted");
    const accept = await pa.next("call.accept");
    const turn = accept?.ice.servers.find((s) => s.credential);
    check(accepted?.call.ice.relay && turn, "both get their relay");
    check(turn.urls.length === 2 && turn.urls.every((u) => /^turns?:/.test(u)), "at the addresses that make sense");
    const [expires] = turn.username.split(":");
    check(turn.credential === createHmac("sha1", TURN_SECRET).update(turn.username).digest("base64"), "with a password coturn will accept");
    check(Math.abs(Number(expires) - Date.now() / 1000 - 7200) < 30, "for two hours");
    check(!JSON.stringify([accept, accepted]).includes(TURN_SECRET), "and never the secret itself");
    pb.send("call.accept", id);
    check((await pb.next("call.accepted"))?.call.state === "accepted" && (await pa.next("call.accept", NOTHING)) === null, "answering twice answers once");
    pa.send("call.offer", id, { sdp: SDP, round: 1 });
    pb.send("call.offer", id, { sdp: SDP, round: 1 });
    check((await pb.next("call.offer"))?.sdp === SDP && (await pb.next("call.error"))?.code === "not_yours", "only the caller offers");
    pb.send("call.answer", id, { sdp: SDP, round: 1 });
    check((await pa.next("call.answer"))?.round === 1, "the other one answers");
    pa.send("call.ice", id, { round: 1, candidates: [CANDIDATE] });
    check((await pb.next("call.ice"))?.candidates[0].sdp === CANDIDATE.sdp, "candidates are passed on");
    for (const bad of [[{ mid: "0", line: 0, sdp: "a=evil\r\n" }], [], "x", Array(41).fill(CANDIDATE), [{ ...CANDIDATE, line: -1 }]]) pa.send("call.ice", id, { round: 1, candidates: bad });
    pa.send("call.offer", id, { sdp: "not sdp", round: 2 });
    let refused = 0;
    while (refused < 6 && (await pa.next("call.error", 2_000))?.code === "bad_message") refused++;
    check(refused === 6 && (await pb.next("call.ice", NOTHING)) === null, "unless they aren't any");
    pa.send("call.connected", id);
    pb.send("call.connected", id);
    check((await pb.next("call.connected")) !== null, "they are connected");
    pa.send("call.media", id, { mic: true, camera: true, held: true, extra: "x" });
    const media = await pb.next("call.media");
    check(media?.camera === true && media.held === true && media.weak === false && !("extra" in media), "turning a camera on, and its being paused, is told");
    pa.send("call.turn", id);
    const fresh = (await pa.next("call.turn"))?.ice.servers.find((s) => s.credential);
    check(fresh && fresh.username !== turn.username, "a new relay password can be had during the call");
    await sleep(1_100);
    pb.send("call.end", id);
    check((await pa.next("call.end"))?.reason === "ended", "either may end it");
    pa.send("call.end", id);
    check((await pa.next("call.end"))?.reason === "over", "ending it again does nothing");
    const [mine] = (await api("GET", "/v1/pairs/calls", a)).calls;
    const [theirs] = (await api("GET", "/v1/pairs/calls", b)).calls;
    check(mine.mine && !theirs.mine && mine.outcome === "answered" && mine.duration >= 1_000 && mine.video, "and it is on both lists");
    pa.send("call.invite", id);
    check((await pa.next("call.end"))?.reason === "over" && (await pb.next("call.invite", NOTHING)) === null, "a late copy of the invitation starts nothing");
  },

  async "a call that isn't"() {
    const [a, b] = await couple();
    const [pa, pb] = await Promise.all([phone(a), phone(b)]);
    let id = randomUUID();
    pa.send("call.invite", id);
    await pa.next("call.invited"); await pb.next("call.invite");
    pb.send("call.decline", id);
    check((await pa.next("call.decline"))?.reason === "declined", "declining is told");
    id = randomUUID();
    pa.send("call.invite", id);
    await pa.next("call.invited"); await pb.next("call.invite");
    pa.send("call.accept", id);
    check((await pa.next("call.error"))?.code === "not_yours", "a caller can't answer for the other");
    pa.send("call.decline", id);
    check((await pa.next("call.error"))?.code === "not_yours", "nor decline");
    pa.send("call.cancel", id);
    check((await pb.next("call.cancel"))?.missed === true, "hanging up stops the ringing");
    pb.send("call.accept", id);
    check((await pb.next("call.end"))?.reason === "over", "answering too late says so");
    id = randomUUID();
    pa.send("call.invite", id);
    await pa.next("call.invited"); await pb.next("call.invite");
    pb.send("call.decline", id, { reason: "busy" });
    check((await pa.next("call.decline"))?.reason === "busy", "a phone in another call says it is busy");
    id = randomUUID();
    const at = Date.now();
    pa.send("call.invite", id);
    await pa.next("call.invited"); await pb.next("call.invite");
    const timeout = await pa.next("call.timeout");
    check(timeout && Date.now() - at > RING - 500 && (await pb.next("call.timeout"))?.missed, "nobody answering ends it by itself, on both");
    const { calls } = await api("GET", "/v1/pairs/calls", b);
    check(calls.map((c) => c.outcome).join() === "missed,missed,missed,declined" && calls.every((c) => c.duration === 0), "the list says what became of each");
  },

  async "who may call"() {
    const [a, b] = await couple();
    const [c] = await couple();
    const [pa, pb, pc] = await Promise.all([phone(a), phone(b), phone(c)]);
    const refused = await phone({ ...a, secret: "wrong" }).catch((e) => e.message);
    check(/401/.test(refused), "a wrong secret opens nothing");
    check((await api("GET", "/v1/pairs/calls", { ...a, secret: "wrong" })).status === 401, "nor shows the list");
    check(/401/.test(await phone({ ...c, pairId: a.pairId }).catch((e) => e.message)), "nor does another couple's");
    const id = randomUUID();
    pa.send("call.invite", id);
    await pa.next("call.invited");
    check((await pc.next("call.invite", NOTHING)) === null, "another couple hears nothing of it");
    pc.token = pa.token;
    pc.send("call.accept", id);
    check((await pc.next("call.end"))?.reason === "over", "and can't answer it");
    await pb.next("call.invite");
    const right = pb.token;
    pb.token = "0".repeat(right.length);
    pb.send("call.accept", id);
    check((await pb.next("call.error"))?.code === "unauthorized", "without the call's token it can't be answered");
    pb.token = right;
    pb.ws.send("not json"); pb.ws.send(JSON.stringify({ t: "call.accept", call: "../x" })); pb.ws.send("x".repeat(100_000));
    const codes = [(await pb.next("call.error"))?.code, (await pb.next("call.error"))?.code, (await pb.next("call.error"))?.code];
    check(codes.join() === "bad_message,bad_message,too_large", "nonsense is refused");
    pa.send("call.invite", randomUUID());
    check((await pa.next("call.failed"))?.reason === "busy", "one call at a time");
    pa.send("call.cancel", id);
    await pb.next("call.cancel");
    for (let i = 0; i < 5; i++) {
      const next = randomUUID();
      pa.send("call.invite", next);
      await pa.next("call.invited"); pa.send("call.cancel", next); await pb.next("call.cancel", DUE, (m) => m.call === next);
    }
    pa.send("call.invite", randomUUID());
    check((await pa.next("call.failed"))?.reason === "slow_down", "ringing again and again is stopped");
    const alone = await api("POST", "/v1/pairs", null, { name: "Solo" });
    const ps = await phone(alone);
    ps.send("call.invite", randomUUID());
    check((await ps.next("call.failed"))?.reason === "no_partner", "without a partner there is nobody to call");
    const live = randomUUID();
    pb.send("call.invite", live);
    await pa.next("call.invite", DUE, (m) => m.call.id === live);
    await api("DELETE", "/v1/pairs/me", a);
    check((await pb.next("call.end")) !== null, "unlinking ends a call");
    for (const end = Date.now() + DUE; pb.closed === null && Date.now() < end; ) await sleep(15);
    check(pb.closed === 4410, "and the connection");
  },

  async "both at once"() {
    const [a, b] = await couple();
    const [pa, pb] = await Promise.all([phone(a), phone(b)]);
    const [ia, ib] = [randomUUID(), randomUUID()];
    pa.send("call.invite", ia);
    pb.send("call.invite", ib);
    const first = await Promise.race([pa.next("call.accept").then((m) => m && ["a", m]), pb.next("call.accept").then((m) => m && ["b", m])]);
    const [winner, other, id, lost] = first[0] === "a" ? [pa, pb, ia, ib] : [pb, pa, ib, ia];
    const accepted = await other.next("call.accepted");
    check(first[1].call === id && accepted?.call.id === id && accepted.insteadOf === lost && !accepted.call.mine, "two people calling each other are in one call");
    check(accepted.call.state === "accepted" && accepted.call.ice, "that is already answered");
    await winner.next("call.invited");
    winner.send("call.offer", id, { sdp: SDP, round: 1 });
    check((await other.next("call.offer"))?.call === id, "and goes on as any other");
  },

  async "a phone whose app is closed"() {
    const [a, b] = await couple();
    const pa = await phone(a);
    let id = randomUUID();
    pa.send("call.invite", id);
    await pa.next("call.invited");
    check((await pushTo(b, "call_invite", id)) !== null, "is woken");
    const pb = await phone(b);
    pb.token = pb.hello.call?.token;
    check(pb.hello.call?.id === id && pb.hello.call.state === "inviting" && !pb.hello.call.mine, "and finds the call when it connects");
    pb.send("call.accept", id);
    check((await pa.next("call.accept"))?.call === id, "in time to answer");
    pa.send("call.end", id);
    await pb.next("call.end");
    pb.ws.close();
    await sleep(300);
    id = randomUUID();
    pa.send("call.invite", id);
    await pa.next("call.invited");
    await pushTo(b, "call_invite", id);
    pa.send("call.cancel", id);
    check((await pushTo(b, "call_over", id)) !== null, "is told when there is nothing left to answer");
    const [c, d] = await couple(false);
    const pc = await phone(c);
    pc.send("call.invite", randomUUID());
    check((await pc.next("call.failed"))?.reason === "unreachable", "without push the caller hears at once that it can't be reached");
    check((await api("GET", "/v1/pairs/calls", d)).calls[0]?.outcome === "missed", "and the other finds a missed call later");
  },

  async "a bad connection"() {
    const [a, b] = await couple();
    let [pa, pb] = await Promise.all([phone(a), phone(b)]);
    const id = await talk(pa, pb);
    pa.send("call.connected", id);
    await pb.next("call.connected");
    const token = pb.token;
    pb.ws.terminate();
    await sleep(400);
    pa.send("call.offer", id, { sdp: SDP + "old", round: 1 });
    pa.send("call.ice", id, { round: 1, candidates: [CANDIDATE] });
    pa.send("call.offer", id, { sdp: SDP, round: 2 });
    pa.send("call.ice", id, { round: 2, candidates: [CANDIDATE] });
    await sleep(200);
    pb = await phone(b);
    check(pb.hello.call?.id === id && pb.hello.call.state === "connected" && pb.hello.call.token === token && pb.hello.call.ice, "a phone that comes back is still in its call");
    const offer = await pb.next("call.offer");
    check(offer?.round === 2 && (await pb.next("call.ice"))?.round === 2 && (await pb.next("call.offer", NOTHING)) === null, "and gets what it missed, the newest only");
    pb.token = token;
    pb.send("call.reconnect", id);
    check((await pa.next("call.reconnect"))?.call === id, "it can ask to be found again");
    pb.send("call.connected", id);
    await pa.next("call.connected");
    const twin = await phone(b);
    for (const end = Date.now() + DUE; pb.closed === null && Date.now() < end; ) await sleep(15);
    check(pb.closed === 4408 && twin.hello.call.id === id, "a second connection takes the place of the first");
    twin.ws.terminate();
    const failed = await pa.next("call.failed");
    check(failed?.reason === "lost", "a phone that never comes back ends the call");
    check((await api("GET", "/v1/pairs/calls", a)).calls[0]?.outcome === "answered", "which was a call all the same");
    pb = await phone(b);
    check(pb.hello.call === null, "and is gone when it does");
  },

  async "two phones that can't reach each other"() {
    const [a, b] = await couple();
    const [pa, pb] = await Promise.all([phone(a), phone(b)]);
    let id = await talk(pa, pb);
    pa.send("call.failed", id, { reason: "<script>" });
    check((await pb.next("call.failed"))?.reason === "no_connection", "one says so and both stop");
    id = await talk(pa, pb);
    check((await pa.next("call.failed"))?.reason === "no_connection" && (await pb.next("call.failed")) !== null, "or neither does, and it ends by itself");
    check((await api("GET", "/v1/pairs/calls", a)).calls.every((c) => c.outcome === "failed"), "the list says it failed");
    pa.ws.send("ping");
    check((await pa.next("pong")) !== null, "keep-alive answers");
  },
};

try {
  for (let i = 0; i < 60; i++) {
    if (await fetch(`${BASE}/v1/health`).then((r) => r.ok, () => false)) break;
    await sleep(500);
  }
  // Wrangler itself prints the variables it starts with; what counts is what the server writes from here on.
  const started = output.length;
  // Each has a couple of its own, so they can all go at once.
  await Promise.all(Object.entries(scenarios).map(([name, run]) => run().catch((error) => { failures++; console.error(name, error); })));
  const said = output.slice(started);
  check(said.includes("/v1/pairs/call/socket") && !/v=0|candidate:|credential/.test(said) && !said.includes(TURN_SECRET), "nothing private is in the log");
} catch (error) {
  failures++;
  console.error(error, output.slice(-1500));
}
writeFileSync(join(state, "log.txt"), output);
if (failures) console.log(output.slice(-2500));
console.log(`\n${checks - failures}/${checks} checks passed`);
google.close();
if (process.platform === "win32") spawn("taskkill", ["/pid", String(server.pid), "/T", "/F"]).on("exit", () => process.exit(failures ? 1 : 0));
else { server.kill(); process.exit(failures ? 1 : 0); }
