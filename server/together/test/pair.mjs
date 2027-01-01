// Partner notifications, against a stand-in for Google: `npm run together:test:pair`. Starts its own server.
import WebSocket from "ws";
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
    // The real service turns these keys away, so the stand-in does too.
    if (Object.keys(JSON.parse(raw).message.data).some((k) => /^(from$|message_type$|google|gcm)/.test(k))) {
      res.statusCode = 400;
      return res.end('{"error":{"status":"INVALID_ARGUMENT"}}');
    }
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
// Long enough for a busy computer when something is due; short when nothing should come.
const DUE = 10_000, NOTHING = 1500;
const until = async (test) => { for (const end = Date.now() + DUE; !test() && Date.now() < end; ) await new Promise((r) => setTimeout(r, 15)); };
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
  check(p?.data.title === "One" && p.data.name === "Asha" && p.data.alert === "1" && p.android.priority === "HIGH", "it says who and what, with sound");
  check(p?.auth === "Bearer test-token" && p.url === "/v1/projects/demo/messages:send", "it is signed for the right project");
  check((await call("POST", "/v1/pairs/playing", a, song("aaaaaaaaaaa", "One"))).result === "skipped", "pause and resume doesn't notify again");
  check((await call("POST", "/v1/pairs/playing", a, song("bbbbbbbbbbb", "Two"))).result === "skipped" && pushes.length === 1, "skipping quickly doesn't flood");
  await new Promise((r) => setTimeout(r, 5_200));
  const second = await call("POST", "/v1/pairs/playing", a, song("bbbbbbbbbbb", "Two"));
  check(second.result === "sent" && second.alert === false && pushes[1]?.data.alert === "0", "the next song updates silently");
  await call("POST", "/v1/pairs/playing", b, song("ccccccccccc", "Three"));
  check(pushes[2]?.token === "phone-a" && pushes[2].data.name === "Ben", "it works the other way round");
  check((await call("POST", "/v1/pairs/playing", a, { id: "bad", title: "x" })).status === 400, "a bad song is refused");

  // Their own room: no codes, no asking
  const [ra, rb] = await Promise.all([call("POST", "/v1/pairs/room", a), call("POST", "/v1/pairs/room", b)]);
  check(ra.status === 200 && ra.code === rb.code && ra.key === rb.key, "both phones are given the same room");
  const enter = async (hello) => {
    const ws = new WebSocket(`${BASE.replace("http", "ws")}/v1/rooms/${ra.code}/socket`);
    const inbox = [];
    ws.on("message", (d) => inbox.push(JSON.parse(d)));
    await new Promise((resolve, reject) => ws.on("open", resolve).on("error", reject));
    ws.send(JSON.stringify({ t: "hello", mode: "phone", ...hello }));
    const next = async (t, test = () => true, ms = DUE) => {
      for (const end = Date.now() + ms; Date.now() < end; await new Promise((r) => setTimeout(r, 15))) {
        const i = inbox.findIndex((m) => m.t === t && test(m));
        if (i >= 0) return inbox.splice(i, 1)[0];
      }
      return null;
    };
    return { ws, next, send: (m) => ws.send(JSON.stringify(m)) };
  };
  const thief = await enter({ name: "X", device: "dx" });
  check((await thief.next("denied")) !== null, "a stranger with the code is turned away");
  const pa = await enter({ name: "Asha", device: "da", key: ra.key });
  const wa = await pa.next("welcome");
  check(wa?.room.hostId === wa?.you.id, "the first one in leads");
  pa.send({ t: "playback", track: song("aaaaaaaaaaa", "One"), playing: true, positionMs: 5000, at: Date.now() });
  const pb = await enter({ name: "Ben", device: "db", key: rb.key });
  const wb = await pb.next("welcome");
  check(wb?.room.playback?.track.title === "One" && wb.room.playback.playing, "the other walks straight in, onto the playing song");
  pb.send({ t: "control", action: "pause" });
  check((await pa.next("control"))?.action === "pause", "and can control it");
  pa.ws.terminate();
  await pb.next("room", (m) => m.members.some((x) => !x.connected));
  check((await pb.next("room", (m) => m.hostId === wb.you.id, 11_000)) !== null, "if the leader's phone drops out, the other takes over in seconds");
  pb.ws.terminate();
  check((await call("POST", "/v1/pairs/room", a)).code === ra.code, "it is still their room afterwards");

  // The chat
  const chat = async (who) => {
    const ws = new WebSocket(`${BASE.replace("http", "ws")}/v1/pairs/socket`, { headers: { Authorization: `Bearer ${who.pairId}.${who.secret}` } });
    const inbox = [];
    ws.on("message", (d) => inbox.push(d.toString() === "pong" ? { t: "pong" } : JSON.parse(d)));
    await new Promise((resolve, reject) => ws.on("open", resolve).on("error", reject));
    return {
      ws,
      send: (m) => ws.send(typeof m === "string" ? m : JSON.stringify(m)),
      async next(t, ms = DUE) {
        for (const end = Date.now() + ms; Date.now() < end; await new Promise((r) => setTimeout(r, 15))) {
          const i = inbox.findIndex((m) => m.t === t);
          if (i >= 0) return inbox.splice(i, 1)[0];
        }
        return null;
      },
    };
  };
  const before = pushes.length;
  const ca = await chat(a);
  const helloA = await ca.next("hello");
  check(helloA.partner === "Ben" && helloA.online === false && helloA.messages.length === 0, "the chat opens empty, partner away");
  check(helloA.playing?.title === "Three", "it shows what the partner last played");
  ca.send({ t: "send", key: "k1", text: "  good night\nlove  " });
  const own = await ca.next("message");
  check(own?.message.mine && own.message.text === "good night\nlove", "the sender sees it saved, line break kept");
  await until(() => pushes.length > before);
  check(pushes.at(-1).data.pair === a.pairId, "the push says which pair it is about");
  check(pushes.at(-1).android.collapse_key === undefined, "one message never replaces another on its way");
  check(pushes.length === before + 1 && pushes.at(-1).data.type === "partner_message" && pushes.at(-1).token === "phone-b", "a partner who is away gets a push");
  ca.send({ t: "send", key: "k1", text: "good night" });
  check((await ca.next("message"))?.message.id === own.message.id, "a resend is the same message");
  const cb = await chat(b);
  const helloB = await cb.next("hello");
  check(helloB.online && helloB.messages.length === 1 && helloB.messages[0].mine === false, "the partner finds it later, as theirs to read");
  check((await ca.next("online"))?.online === true, "coming online is shown");
  cb.send({ t: "seen", id: helloB.messages[0].id });
  check((await ca.next("seen"))?.id === own.message.id, "seen reaches the sender");
  cb.send({ t: "typing" });
  check((await ca.next("typing")) !== null, "typing is shown");
  cb.send({ t: "send", key: "k2", song: song("ddddddddddd", "Our song") });
  const got = await ca.next("message");
  check(got?.message.kind === "song" && got.message.song.title === "Our song" && !got.message.mine, "a song can be sent");
  await cb.next("message"); // their own copy of the song
  ca.send({ t: "send", key: "r1", text: "love it", reply: got.message.id });
  const answer = await cb.next("message");
  check(answer?.message.text === "love it" && answer.message.reply?.text === "Our song" && answer.message.reply.mine === true, "a reply carries what it answers");
  ca.send({ t: "send", key: "r2", text: "hm", reply: 99999 });
  check((await cb.next("message"))?.message.reply === null, "a reply to nothing is a plain message");
  await ca.next("message");
  await ca.next("message");
  cb.send({ t: "send", key: "k3", kind: "heart" });
  check((await ca.next("message"))?.message.kind === "heart", "so can a heart");
  check(pushes.length === before + 1, "nobody in the chat is also pushed");
  // Photos
  const jpeg = new Uint8Array(5_000).fill(7);
  jpeg.set([0xff, 0xd8, 0xff]);
  const auth = (who) => ({ Authorization: `Bearer ${who.pairId}.${who.secret}` });
  const up = await fetch(`${BASE}/v1/pairs/photos`, { method: "POST", headers: auth(b), body: jpeg });
  const { photo } = await up.json();
  cb.send({ t: "send", key: "p1", photo, text: "today" });
  const seenPhoto = await ca.next("message");
  check(up.status === 201 && seenPhoto?.message.kind === "photo" && seenPhoto.message.photo === photo, "a photo can be sent");
  const down = await fetch(`${BASE}/v1/pairs/photos/${photo}`, { headers: auth(a) });
  check((await down.arrayBuffer()).byteLength === 5_000, "and opened by the partner");
  check((await fetch(`${BASE}/v1/pairs/photos/${photo}`, { headers: auth({ ...a, secret: "x" }) })).status === 404, "but by nobody else");
  const album = await (await fetch(`${BASE}/v1/pairs/photos`, { headers: auth(a) })).json();
  check(album.photos?.length === 1 && album.photos[0].text === "today" && !album.photos[0].mine, "the album lists it");
  check((await fetch(`${BASE}/v1/pairs/photos`, { method: "POST", headers: auth(b), body: "<html>" })).status === 400, "only pictures are kept");
  ca.send({ t: "send", key: "p2", photo, text: "mine?" });
  check((await cb.next("nothing", NOTHING)) === null && !(await ca.next("message", NOTHING)), "nobody can send the other's photo as their own");

  // Voice
  const m4a = new Uint8Array(4_000).fill(9);
  m4a.set(new TextEncoder().encode("ftyp"), 4);
  const said = await (await fetch(`${BASE}/v1/pairs/voices`, { method: "POST", headers: auth(a), body: m4a })).json();
  ca.send({ t: "send", key: "v1", voice: said.voice, length: 4200 });
  let spoken;
  do spoken = await cb.next("message");
  while (spoken && spoken.message.kind !== "voice"); // past copies of their own
  check(spoken?.message.kind === "voice" && spoken.message.length === 4200, "a voice message can be sent");
  const played = await fetch(`${BASE}/v1/pairs/voices/${said.voice}`, { headers: auth(b) });
  check((await played.arrayBuffer()).byteLength === 4_000 && played.headers.get("Content-Type") === "audio/mp4", "and played by the partner");
  check((await fetch(`${BASE}/v1/pairs/voices`, { method: "POST", headers: auth(a), body: "nope" })).status === 400, "only recordings are kept");
  await ca.next("message");

  // Stickers the keyboard hands over
  const webp = new Uint8Array(3_000).fill(1);
  webp.set(new TextEncoder().encode("RIFF"), 0);
  webp.set(new TextEncoder().encode("WEBP"), 8);
  const sticker = await (await fetch(`${BASE}/v1/pairs/photos`, { method: "POST", headers: auth(a), body: webp })).json();
  while (await cb.next("message", NOTHING));
  ca.send({ t: "send", key: "s1", kind: "sticker", photo: sticker.photo });
  check((await cb.next("message"))?.message.kind === "sticker", "a sticker from the keyboard can be sent");
  const shown = await fetch(`${BASE}/v1/pairs/photos/${sticker.photo}`, { headers: auth(b) });
  check(shown.headers.get("Content-Type") === "image/webp", "and comes back as what it is");
  check((await (await fetch(`${BASE}/v1/pairs/photos`, { headers: auth(a) })).json()).photos.length === 1, "stickers stay out of the album");
  ca.send({ t: "send", key: "s2", kind: "sticker", text: "🤗 Jaldi milo" });
  check((await cb.next("message"))?.message.text === "🤗 Jaldi milo", "so can one of the app's own");

  // Reactions and taking a message back
  while (await ca.next("message", NOTHING));
  ca.send({ t: "send", key: "x1", text: "secret plan" });
  const plan = (await cb.next("message")).message;
  await ca.next("message");
  cb.send({ t: "react", id: plan.id, emoji: "😂" });
  const laughed = (await ca.next("message"))?.message;
  check(laughed?.key === "x1" && laughed.reactions.length === 1 && laughed.reactions[0].emoji === "😂" && !laughed.reactions[0].mine, "a reaction reaches the other");
  check((await cb.next("message"))?.message.reactions[0].mine === true, "and is the reacter's own on theirs");
  cb.send({ t: "react", id: plan.id, emoji: "<b>" });
  check((await ca.next("message"))?.message.reactions.length === 0, "anything but an emoji takes it off");
  await cb.next("message");
  cb.send({ t: "send", key: "x2", text: "haha", reply: plan.id });
  await ca.next("message");
  await cb.next("message");
  cb.send({ t: "delete", id: plan.id });
  check((await ca.next("message", NOTHING)) === null, "nobody can delete the other's message");
  ca.send({ t: "delete", id: plan.id });
  const taken = (await cb.next("message"))?.message;
  const quoting = (await cb.next("message"))?.message;
  check(taken?.kind === "deleted" && taken.text === "" && taken.id === plan.id, "a message can be taken back");
  check(quoting?.reply.kind === "deleted" && quoting.reply.text === "", "also where it was quoted");
  while (await ca.next("message", NOTHING));
  ca.send({ t: "delete", id: (await chat(a).then(async (x) => { const m = (await x.next("hello")).messages.find((y) => y.key === "s1"); x.ws.close(); return m; })).id });
  await cb.next("message");
  check((await fetch(`${BASE}/v1/pairs/photos/${sticker.photo}`, { headers: auth(b) })).status === 404, "a deleted picture is gone from the server");
  while (await ca.next("message", NOTHING));
  while (await ca.next("online", NOTHING));

  // The look of the room
  ca.send({ t: "dates", theme: "ocean", weather: "Rain" });
  const looks = (await cb.next("dates"))?.dates;
  check(looks?.theme === "ocean" && looks.weather === "Rain", "one changes the theme and both have it");
  await ca.next("dates");
  cb.send({ t: "dates", theme: null, weather: "<x>" });
  const plain = (await ca.next("dates"))?.dates;
  check(plain?.theme === undefined && plain.weather === "Rain", "and it can go back");
  await cb.next("dates");

  // Dates
  ca.send({ t: "dates", since: "2024-02-14", meet: "2027-01-10" });
  const dates = (await cb.next("dates"))?.dates;
  check(dates?.since === "2024-02-14" && dates.meet === "2027-01-10", "dates are shared");
  await ca.next("dates");
  cb.send({ t: "dates", meet: null, since: "yesterday" });
  const later = (await ca.next("dates"))?.dates;
  check(later?.since === "2024-02-14" && later.meet === undefined, "one can be cleared, and nonsense is ignored");

  cb.send({ t: "dates", room: "  Chai & Songs  " });
  check((await ca.next("dates"))?.dates.room === "Chai & Songs", "either can name the room");
  await cb.next("dates");
  await cb.next("dates");
  ca.send({ t: "dates", room: "" });
  check((await cb.next("dates"))?.dates.room === "Chai & Songs", "a blank name changes nothing");
  await ca.next("dates");
  ca.send({ t: "dates", room: null });
  check((await cb.next("dates"))?.dates.room === undefined, "and it can be taken off");
  await ca.next("dates");

  // Falling out and making up
  ca.send({ t: "send", key: "m1", kind: "sorry" });
  check((await cb.next("mood"))?.mood?.mine === false, "a sorry is seen as the other's");
  await ca.next("mood");
  ca.send({ t: "send", key: "m2", kind: "hug" });
  check((await cb.next("mood", NOTHING)) === null, "the one who asked can't answer for both");
  cb.send({ t: "send", key: "m3", kind: "hug" });
  check((await ca.next("mood"))?.mood === null, "a hug back makes up");
  await cb.next("mood");
  ca.send({ t: "send", key: "m4", kind: "space" });
  await ca.next("mood");
  await cb.next("mood");
  cb.send({ t: "okay" });
  check((await ca.next("mood", NOTHING)) === null, "the other can't call it settled");
  ca.send({ t: "okay" });
  check((await cb.next("mood"))?.mood === null, "whoever asked may let it go");
  await ca.next("mood");

  // Our song
  await call("POST", "/v1/pairs/heard", a, song("eeeeeeeeeee", "Kabira"));
  const once = await call("POST", "/v1/pairs/heard", b, song("eeeeeeeeeee", "Kabira"));
  check(once.ourSong === null, "both phones reporting one listen count once");

  while (await ca.next("message", NOTHING)); // nothing from above left waiting
  cb.send({ t: "name", name: "Benny" });
  check((await ca.next("name"))?.name === "Benny", "a new name is shown");
  ca.send("ping");
  check((await ca.next("pong")) !== null, "keep-alive answers");
  ca.send({ t: "history", before: got.message.id });
  check((await ca.next("history"))?.messages.length === 1, "older messages load");

  // The second tick, and a phone that lost its network without saying so
  while (await cb.next("message", NOTHING));
  const write = async (key) => {
    const from = pushes.length, at = Date.now();
    ca.send({ t: "send", key, text: key });
    let mine;
    do mine = await ca.next("message"); while (mine && mine.message.key !== key);
    return { id: mine.message.id, from, at };
  };
  const t1 = await write("t1");
  await cb.next("message");
  cb.send({ t: "got", id: t1.id });
  check((await ca.next("got"))?.id === t1.id, "a phone in the chat says the message is there");
  const t2 = await write("t2");
  await cb.next("message");
  cb.send({ t: "got", id: t2.id });
  await ca.next("got");
  console.log(`       second tick after ${Date.now() - t2.at} ms`);
  await new Promise((r) => setTimeout(r, 3_000));
  check(pushes.length === t2.from, "one that answers isn't pushed to");
  const t3 = await write("t3");
  await until(() => pushes.length > t3.from);
  check(pushes.at(-1).data.id === String(t3.id) && Date.now() - t3.at < 4_000, "one that looks connected but doesn't answer is pushed to");
  check((await call("POST", "/v1/pairs/got", b, { id: t3.id })).got === t3.id && (await ca.next("got"))?.id === t3.id, "and its answer to the push gives the tick");
  const t4 = await write("t4");
  await until(() => pushes.length > t4.from);
  check(pushes.at(-1).data.id === String(t4.id) && Date.now() - t4.at < 1_000, "the next one doesn't wait for it again");
  cb.send({ t: "got", id: t4.id });
  await ca.next("got");
  const t5 = await write("t5");
  ca.send({ t: "delete", id: t5.id });
  await new Promise((r) => setTimeout(r, 3_000));
  check(pushes.length === t5.from, "nothing is pushed once it is taken back");
  cb.ws.close();
  const left = await ca.next("online");
  check(left?.online === false, "leaving is shown");
  check(Math.abs(Date.now() - left.last) < 60_000, "with when they were last here");
  // What a film is streamed with from another network
  const ice = (who) => fetch(`${BASE}/v1/pairs/ice`, { headers: { Authorization: `Bearer ${who.pairId}.${who.secret}` } });
  const found = await (await ice(a)).json();
  check(found.servers?.length > 0 && found.ttl > 0, "a linked phone is told how to find the other");
  check((await ice({ ...a, secret: "wrong" })).status === 401, "a stranger isn't");
  const many = await Promise.all(Array.from({ length: 20 }, () => ice(a).then((r) => r.status)));
  check(many.includes(429), "nor is anyone without end");
  const bad = await fetch(`${BASE}/v1/pairs/socket`, { headers: { Authorization: `Bearer ${a.pairId}.wrong` } });
  check(bad.status === 401 || bad.status === 426, "a wrong secret can't listen in");
  const intruder = await chat({ ...a, secret: "wrong" }).then(() => true, () => false);
  check(!intruder, "nor open a connection");

  // Group rooms reach members who aren't connected
  const group = await (await fetch(`${BASE}/v1/rooms`, { method: "POST" })).json();
  const visit = async (hello) => {
    const ws = new WebSocket(`${BASE.replace("http", "ws")}/v1/rooms/${group.code}/socket`);
    const inbox = [];
    ws.on("message", (d) => inbox.push(JSON.parse(d)));
    await new Promise((resolve, reject) => ws.on("open", resolve).on("error", reject));
    ws.send(JSON.stringify({ t: "hello", mode: "phone", stay: true, ...hello }));
    return { ws, inbox, send: (m) => ws.send(JSON.stringify(m)), wait: () => new Promise((r) => setTimeout(r, 1000)) };
  };
  const ga = await visit({ name: "Asha", device: "group-phone-of-asha", hostKey: group.hostKey });
  await ga.wait();
  ga.send({ t: "settings", approval: "open" });
  ga.send({ t: "look", name: "Hostel" });
  const gb = await visit({ name: "Ben", device: "group-phone-of-ben" });
  gb.send({ t: "push", token: "group-b" });
  await gb.wait();
  const quiet = pushes.length;
  ga.send({ t: "chat", key: "g1", text: "here?" });
  await ga.wait();
  check(pushes.length === quiet, "someone in the group isn't pushed to");
  gb.ws.close();
  await ga.wait();
  ga.send({ t: "chat", key: "g2", text: "kal milte hai" });
  await until(() => pushes.length > quiet);
  const gp = pushes.at(-1);
  check(pushes.length === quiet + 1 && gp.token === "group-b" && gp.data.type === "room_message" && gp.data.code === group.code && gp.data.room === "Hostel" && gp.data.name === "Asha", "someone away is, and told which group");
  ga.send({ t: "settings", approval: "ask" });
  ga.send({ t: "push", token: "group-a" });
  await ga.wait();
  ga.ws.close();
  await ga.wait();
  const knock = await visit({ name: "Cara", device: "group-phone-of-cara" });
  await until(() => pushes.at(-1).data.type === "room_request");
  check(pushes.at(-1).data.type === "room_request" && pushes.at(-1).token === "group-a", "a knock reaches a host who isn't there");
  knock.ws.close();

  const c = await call("POST", "/v1/pairs", null, { name: "C" });
  const d = await call("POST", "/v1/pairs/join", null, { code: c.code, name: "D" });
  await call("PUT", "/v1/pairs/token", d, { token: "phone-d" });
  gone = true;
  check((await call("POST", "/v1/pairs/playing", c, song("aaaaaaaaaaa", "One"))).result === "gone", "an uninstalled app is noticed");
  check((await call("GET", "/v1/pairs/me", c)).partnerReachable === false, "and no longer pushed to");
  check(pushes.at(-1).token === "phone-d", "another couple's push stays with them");
  await call("DELETE", "/v1/pairs/me", b);
  check((await call("GET", "/v1/pairs/me", a)).status === 401, "unlinking ends it for both");
  await until(() => ca.ws.readyState === WebSocket.CLOSED);
  check(ca.ws.readyState === WebSocket.CLOSED, "and closes the chat");
} catch (error) {
  failures++;
  console.error(error, output.slice(-1500));
}
writeFileSync(log, output);
console.log(`\n${checks - failures}/${checks} checks passed`);
google.close();
if (process.platform === "win32") spawn("taskkill", ["/pid", String(server.pid), "/T", "/F"]).on("exit", () => process.exit(failures ? 1 : 0));
else { server.kill(); process.exit(failures ? 1 : 0); }
