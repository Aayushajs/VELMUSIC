// Watching together, avatars, scans and signals: `npm run together:dev`, then `npm run together:test:watch`.
import WebSocket from "ws";

const BASE = process.env.TOGETHER_URL ?? "http://127.0.0.1:8788";
let failures = 0;
let checks = 0;
const check = (ok, label) => {
  checks++;
  if (!ok) failures++;
  console.log(`  ${ok ? "ok  " : "FAIL"} ${label}`);
};
const wait = (ms) => new Promise((r) => setTimeout(r, ms));

class Phone {
  constructor(url, headers) {
    this.inbox = [];
    this.waiting = [];
    this.ws = new WebSocket(url, { headers });
    this.ws.on("message", (raw) => {
      this.inbox.push(JSON.parse(raw));
      this.waiting.forEach((look) => look());
    });
    this.open = new Promise((done, fail) => this.ws.on("open", done).on("error", fail));
  }
  send(message) {
    this.ws.send(JSON.stringify(message));
  }
  next(t, test = () => true, timeout = 5000) {
    return new Promise((done, fail) => {
      const timer = setTimeout(() => fail(new Error(`no ${t}: ${JSON.stringify(this.inbox).slice(0, 400)}`)), timeout);
      const look = () => {
        const at = this.inbox.findIndex((m) => m.t === t && test(m));
        if (at < 0) return;
        clearTimeout(timer);
        this.waiting = this.waiting.filter((w) => w !== look);
        done(this.inbox.splice(at, 1)[0]);
      };
      this.waiting.push(look);
      look();
    });
  }
}

const { code, hostKey } = await (await fetch(`${BASE}/v1/rooms`, { method: "POST" })).json();
async function enter(hello) {
  const phone = new Phone(`${BASE.replace(/^http/, "ws")}/v1/rooms/${code}/socket`);
  await phone.open;
  phone.send({ t: "hello", mode: "away", stay: true, ...hello });
  phone.me = await phone.next("welcome");
  return phone;
}

const FACE = "1.2.0.4.1.1.3.0.2.5";
const FILM = { kind: "archive", id: "his_girl_friday", episode: "his_girl_friday", title: "His Girl Friday", poster: "https://archive.org/services/img/his_girl_friday", durationMs: 5_520_000 };

console.log("avatars");
const ana = await enter({ name: "Ana", device: "device-ana-0000001", hostKey, avatar: FACE });
check(ana.me.features.includes("watch"), "the server says what it knows");
check(ana.me.room.members[0].avatar === FACE, "an avatar comes with hello");
ana.send({ t: "settings", approval: "open" });
const ben = await enter({ name: "Ben", device: "device-ben-0000001", avatar: "<script>" });
check(ben.me.room.members.find((m) => m.name === "Ben").avatar === undefined, "anything else is not an avatar");
ben.send({ t: "avatar", avatar: "1.1.1.1.1.1.1.1.1" });
check((await ana.next("room", (m) => m.members.some((x) => x.name === "Ben" && x.avatar))).members.length === 2, "a new face reaches the others");
const cara = await enter({ name: "Cara", device: "device-cara-000001" });

console.log("watching");
ben.send({ t: "watch.start", media: { ...FILM, id: "https://evil.example/x.mp4" } });
check((await ben.next("error")).code === "bad_media", "an address is refused");
ben.send({ t: "watch.start", media: { ...FILM, kind: "file", id: "abc" } });
check((await ben.next("error")).code === "bad_media", "a file needs its fingerprint");
ben.send({ t: "watch.here", on: true });
ben.send({ t: "watch.start", media: { ...FILM, extra: 1 }, positionMs: 60_000 });
const put = (await ana.next("watch")).watch;
check(put.playing === false && put.positionMs === 60_000 && put.hostId === ben.me.you.id && !("extra" in put.media), "a guest puts a film on, paused");
for (const phone of [ana, cara]) phone.send({ t: "watch.here", on: true, buffering: phone === cara });
const people = (await ben.next("watch.people", (m) => m.people.length === 3)).people;
check(people.map((p) => p.name).join() === "Ben,Ana,Cara" && people[2].buffering, "who is there and who is loading");

ben.send({ t: "watch.control", action: "play", positionMs: 60_200 });
const on = await ana.next("watch", (m) => m.watch.playing);
check(on.watch.positionMs === 60_200 && Math.abs(on.watch.at - on.s) < 100 && on.by.name === "Ben", "play is stamped with the server's clock");
await wait(1200);
ben.send({ t: "watch.control", action: "pause" });
const off = (await ana.next("watch", (m) => !m.watch.playing)).watch;
check(off.positionMs > 61_300 && off.positionMs < 62_200, `pause is where the clock says (${off.positionMs})`);
ben.send({ t: "watch.control", action: "play", positionMs: 5 });
check((await ana.next("watch", (m) => m.watch.playing)).watch.positionMs > 61_000, "a phone that lost its place doesn't move the others");
cara.send({ t: "watch.control", action: "seek", positionMs: 5 });
check((await cara.next("error")).code === "not_allowed", "a guest can't seek");
cara.send({ t: "watch.start", media: FILM });
check((await cara.next("error")).code === "not_allowed", "nor put on something else over it");
ana.send({ t: "watch.control", action: "seek", positionMs: 99_999_999 });
check((await cara.next("watch", (m) => m.action === "seek")).watch.positionMs === FILM.durationMs, "whoever runs the room can, up to the end");
ana.send({ t: "watch.control", action: "seek", positionMs: 100_000 });
ana.send({ t: "watch.control", action: "explode" });
check((await ana.next("error")).code === "bad_control", "an unknown control is refused");

console.log("coming and going");
cara.inbox = [];
ben.ws.close();
const handed = await cara.next("watch", (m) => m.watch.hostId === ana.me.you.id);
check(handed.watch.playing, "the lead passes on and the film goes on");
const back = await enter({ name: "Ben", device: "device-ben-0000001", token: ben.me.you.token });
check(back.me.room.watch.playing && back.me.room.watch.positionMs >= 100_000 && back.me.room.watchPeople.length === 2, "coming back finds it where it is");
back.send({ t: "watch.here", on: true });
check((await cara.next("watch", (m) => m.watch.hostId === ben.me.you.id)).watch.seq > 0, "and whoever put it on leads again");
ana.send({ t: "watch.start", media: { ...FILM, episode: "two", title: "Next" } });
const second = (await cara.next("watch", (m) => m.watch.media.title === "Next")).watch;
check(second.hostId === ben.me.you.id && second.positionMs === 0, "the next episode keeps the lead");
back.send({ t: "watch.control", action: "play" });
await cara.next("watch", (m) => m.watch.playing);
const preview = await (await fetch(`${BASE}/v1/rooms/${code}`)).json();
check(preview.watching?.title === "Next" && preview.watching.people === 3, "the preview says what is on");
for (const phone of [ana, back]) phone.send({ t: "watch.here", on: false });
cara.send({ t: "watch.here", on: false });
check((await cara.next("watch", (m) => !m.watch.playing)).watch.media.title === "Next", "with nobody left it waits where it was");
back.send({ t: "watch.stop" });
check((await cara.next("watch", (m) => m.watch === null)).watch === null, "and is taken off");

console.log("scans and signals");
cara.send({ t: "chat", key: "k1", kind: "song", scan: true, track: { id: "dQw4w9WgXcQ", title: "Song", artist: "Someone" } });
check((await ana.next("chat")).message.scan === true, "a scanned song says so");
cara.send({ t: "chat", key: "k2", text: "hi", scan: true });
check(!("scan" in (await ana.next("chat")).message), "words are never a scan");
ana.send({ t: "signal", to: cara.me.you.id, data: { offer: 1 } });
const signal = await cara.next("signal");
check(signal.data.offer === 1 && signal.from.name === "Ana", "a signal reaches one phone");
await wait(200);
check(!back.inbox.some((m) => m.t === "signal"), "and no other");
ana.send({ t: "signal", to: cara.me.you.id, data: "x".repeat(33_000) });
check((await ana.next("error")).code === "bad_message", "a long one is refused");

console.log("a pair");
const call = async (path, body, credential) => (await fetch(`${BASE}/v1/pairs${path}`, { method: "POST", headers: { "Content-Type": "application/json", ...(credential && { Authorization: `Bearer ${credential}` }) }, body: JSON.stringify(body) })).json();
const one = await call("", { name: "Ana" });
const two = await call("/join", { code: one.code, name: "Ben" });
const link = (l) => new Phone(`${BASE.replace(/^http/, "ws")}/v1/pairs/socket`, { Authorization: `Bearer ${l.pairId}.${l.secret}` });
const left = link(one);
const right = link(two);
check((await left.next("hello")).features.includes("avatar"), "a pair's server says what it knows");
await right.next("hello");
left.send({ t: "avatar", avatar: FACE });
check((await right.next("avatar")).avatar === FACE, "a face reaches the partner");
check((await link(two).next("hello")).avatar === FACE, "and is there next time");
left.send({ t: "send", key: "s1", kind: "song", song: { id: "dQw4w9WgXcQ", title: "Song", scan: true } });
check((await right.next("message")).message.song.scan === true, "a scanned song says so here too");

left.send({ t: "send", key: "f1", kind: "film", film: { id: "night_of_the_living_dead", title: "Night", episode: "Night.mp4", poster: "https://archive.org/services/img/x" } });
const film = (await right.next("message")).message;
check(film.kind === "film" && film.film.episode === "Night.mp4" && film.song === null && film.text === "🎬 Night", "an invitation to a film arrives, readable for an older app too");
await left.next("message");
const print = "ab".repeat(32);
left.send({ t: "send", key: "f3", kind: "film", film: { kind: "file", id: print, title: "Our trip" } });
const own = (await right.next("message")).message;
check(own.film.kind === "file" && own.film.id === print, "a film from someone's own phone can be the invitation, told by its fingerprint");
await left.next("message");
left.send({ t: "send", key: "f4", kind: "film", film: { kind: "youtube", id: "JtRBRHIiDdg", episode: "JtRBRHIiDdg", title: "A film" } });
const tube = (await right.next("message")).message;
check(tube.film.kind === "youtube" && tube.film.episode === "JtRBRHIiDdg", "and so can a video on YouTube");
await left.next("message");
left.send({ t: "send", key: "f6", kind: "film", film: { kind: "wikimedia", id: "Q858681", episode: "x", title: "Awaara" } });
const awaara = (await right.next("message")).message;
check(awaara.film.kind === "wikimedia" && awaara.film.id === "Q858681" && awaara.film.episode === "Q858681", "and a film on Wikimedia Commons, by its number");
await left.next("message");
left.send({ t: "send", key: "f7", kind: "film", text: "no", film: { kind: "wikimedia", id: "File:Awaara.webm", title: "x" } });
check((await right.next("message")).message.kind === "text", "only by its number");
await left.next("message");
left.send({ t: "send", key: "f8", kind: "film", film: { kind: "blender", id: "2PcJe5aZqozRvH7MJ8BTmC", title: "Sintel" } });
const sintel = (await right.next("message")).message;
check(sintel.film?.kind === "blender" && sintel.film.episode === "2PcJe5aZqozRvH7MJ8BTmC", "and one of Blender's open movies");
await left.next("message");
left.send({ t: "send", key: "f5", kind: "film", text: "no", film: { kind: "youtube", id: "https://x.example/a", episode: "JtRBRHIiDdg", title: "x" } });
check((await right.next("message")).message.kind === "text", "but never an address");
await left.next("message");
left.send({ t: "send", key: "f2", kind: "film", text: "look", film: { id: "../etc", title: "x" } });
check((await right.next("message")).message.kind === "text", "what isn't in the Archive is only words");
await left.next("message");

console.log("ticks");
const sent = (await left.next("message")).message;
right.send({ t: "got", id: sent.id + 50 });
check((await left.next("got")).id === sent.id, "a second tick when it reached the partner, and not for more than was written");
check((await link(one).next("hello")).got === sent.id, "still there after coming back");
right.ws.close();
await wait(300);
left.send({ t: "send", key: "s2", text: "later" });
const later = (await left.next("message")).message;
check((await call("/got", { id: later.id }, `${two.pairId}.${two.secret}`)).got === later.id && (await left.next("got")).id === later.id, "a phone woken by a push says so without a connection");
check((await call("/got", { id: 1 }, `${two.pairId}.wrong`)).error === "unauthorized", "nobody else can");

ana.inbox = [];
ana.send({ t: "chat", key: "t1", text: "tick" });
const tick = (await ana.next("chat")).message;
cara.send({ t: "chat.got", at: tick.at + 5000 });
const mark = await ana.next("chat.mark");
check(mark.id === cara.me.you.id && mark.got === tick.at && mark.seen === 0, "a room hears whom it reached");
cara.send({ t: "chat.seen", at: tick.at });
check((await ana.next("chat.mark")).seen === tick.at, "and who read it");
cara.send({ t: "chat.got", at: tick.at - 1 });
const gotIt = await fetch(`${BASE}/v1/rooms/${code}/got`, { method: "POST", body: JSON.stringify({ token: ben.me.you.token, at: tick.at }) });
check(gotIt.status === 200 && (await ana.next("chat.mark")).id === ben.me.you.id, "a member's phone can say it after a push, and no mark goes back");
check((await fetch(`${BASE}/v1/rooms/${code}/got`, { method: "POST", body: JSON.stringify({ token: "x", at: 1 }) })).status === 401, "a stranger can't");
const again = await enter({ name: "Cara", device: "device-cara-000001", token: cara.me.you.token });
check(again.me.room.members.find((m) => m.name === "Cara").seen === tick.at, "marks are there on coming back");

console.log("plans");
check(again.me.room.films.length === 0 && again.me.room.night === null, "a room begins without plans");
const dan = await enter({ name: "Dan", device: "device-dan-0000001" });
ana.send({ t: "films.add", media: FILM });
check((await dan.next("films")).films[0].by.name === "Ana", "a film on the list reaches everyone");
dan.send({ t: "films.add", media: { ...FILM, id: "nosferatu", episode: "", title: "Nosferatu" } });
await dan.next("films");
dan.send({ t: "films.add", media: FILM });
const list = (await dan.next("films")).films;
check(list.length === 2 && list[0].media.id === FILM.id && list[0].by.name === "Dan", "the same film is there once, at the top");
dan.send({ t: "films.add", media: { ...FILM, id: "../x" } });
check((await dan.next("error")).code === "bad_media", "nothing else gets on it");
ana.inbox = [];
ana.send({ t: "films.remove", media: { kind: FILM.kind, id: FILM.id, episode: FILM.episode } });
check((await ana.next("films")).films.map((f) => f.media.id).join() === "nosferatu", "and off again");
dan.send({ t: "night", at: Date.now() - 3600_000 });
check((await dan.next("error")).code === "bad_time", "a night in the past can't be planned");
dan.send({ t: "night", at: Date.now() + 1500, media: FILM });
const night = (await ana.next("night")).night;
check(night.media.id === FILM.id && night.by.name === "Dan" && !night.told, "a movie night is known to all");
check((await ana.next("night", (m) => m.night?.told, 8000)).night.at === night.at, "it rings when it begins");
const late = await enter({ name: "Cara", device: "device-cara-000001", token: cara.me.you.token });
check(late.me.room.night.at === night.at && late.me.room.films.length === 1, "whoever comes later finds both");
ana.send({ t: "night", at: null });
check((await ana.next("night")).night === null, "and it can be called off");

console.log("a pair's room, again");
const seat = async (who, name) => {
  const room = await call("/room", {}, `${who.pairId}.${who.secret}`);
  const phone = new Phone(`${BASE.replace(/^http/, "ws")}/v1/rooms/${room.code}/socket`);
  await phone.open;
  phone.send({ t: "hello", v: 1, name, device: "", mode: "away", key: room.key });
  return phone;
};
const early = await seat(one, "Ana");
await early.next("welcome");
const other = await seat(two, "Ben");
await other.next("welcome");
const extra = await seat(two, "Ben");
check((await extra.next("denied")).reason === "full", "two seats, and both are taken while both are here");
other.ws.close();
await wait(300);
const returned = await seat(two, "Ben");
const seats = (await returned.next("welcome")).room.members.map((m) => m.name).sort();
check(seats.join() === "Ana,Ben", "a phone that says nothing of itself gets in again after leaving");
early.ws.close();
returned.ws.close();
await wait(300);
await (await seat(one, "Ana")).next("welcome");
check((await (await seat(two, "Ben")).next("welcome")).room.members.length === 2, "and so do both");

console.log(`${checks - failures}/${checks} passed`);
process.exit(failures ? 1 : 0);
