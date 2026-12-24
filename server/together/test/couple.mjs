// Two-person rooms (ROOM_SIZE = "2"): `npm run together:dev:two`, then `npm run together:test`.
import WebSocket from "ws";

const BASE = process.env.TOGETHER_URL ?? "http://127.0.0.1:8789";
let failures = 0;
let checks = 0;
const check = (ok, label) => {
  checks++;
  if (!ok) failures++;
  console.log(`  ${ok ? "ok  " : "FAIL"} ${label}`);
};

const opened = [];
async function join(code, hello) {
  const ws = new WebSocket(`${BASE.replace(/^http/, "ws")}/v1/rooms/${code}/socket`);
  const inbox = [];
  ws.on("message", (data) => inbox.push(JSON.parse(data.toString())));
  await new Promise((resolve, reject) => ws.on("open", resolve).on("error", reject));
  const client = {
    ws,
    send: (msg) => ws.send(JSON.stringify(msg)),
    /** The next message of one of [types] that passes [test], or null after two seconds. */
    async next(types, test = () => true) {
      for (const end = Date.now() + 2000; Date.now() < end; await new Promise((r) => setTimeout(r, 15))) {
        const i = inbox.findIndex((m) => [types].flat().includes(m.t) && test(m));
        if (i >= 0) return inbox.splice(i, 1)[0];
      }
      return null;
    },
  };
  client.send({ t: "hello", mode: "phone", ...hello });
  opened.push(ws);
  return client;
}
const newRoom = async () => (await fetch(`${BASE}/v1/rooms`, { method: "POST" })).json();

const room = await newRoom();
const a = await join(room.code, { name: "A", device: "dev-a", hostKey: room.hostKey });
const aw = await a.next("welcome");
check(aw?.room.settings.guestsCanControl === true, "both partners can control from the start");

// Two people ask at once: only one of them can be let in.
const b = await join(room.code, { name: "B", device: "dev-b" });
const c = await join(room.code, { name: "C", device: "dev-c" });
const reqB = await a.next("request", (m) => m.name === "B");
const reqC = await a.next("request", (m) => m.name === "C");
a.send({ t: "approve", id: reqB?.id });
const bw = await b.next("welcome");
check(bw?.room.members.length === 2, "the partner is let in");
a.send({ t: "approve", id: reqC?.id });
check((await c.next(["denied", "welcome"]))?.reason === "full", "a second approval can't make it three");

const d = await join(room.code, { name: "D", device: "dev-d" });
check((await d.next(["denied", "waiting", "welcome"]))?.reason === "full", "a third person is told the room is full");

a.send({ t: "settings", approval: "open" });
await a.next("room", (m) => m.settings.approval === "open");
const e = await join(room.code, { name: "E", device: "dev-e" });
check((await e.next(["denied", "welcome"]))?.reason === "full", "an open door doesn't make it three");

a.send({ t: "playback", track: { id: "dQw4w9WgXcQ", title: "Song", durationMs: 200000 }, playing: true, positionMs: 0, at: Date.now() });
await b.next("playback");
for (const action of ["pause", "play", "next", "prev"]) {
  b.send({ t: "control", action });
  check((await a.next("control", (m) => m.action === action)) !== null, `the partner can ${action}`);
}
b.send({ t: "control", action: "seek", positionMs: 42000 });
check((await a.next("control", (m) => m.action === "seek"))?.positionMs === 42000, "the partner can seek");
b.send({ t: "skip" });
check((await a.next("control", (m) => m.reason === "vote"))?.action === "next", "one skip vote is enough");

// A dropped connection keeps the seat, and the partner gets back in.
b.ws.close();
await a.next("room", (m) => m.members.some((x) => x.name === "B" && !x.connected));
const f = await join(room.code, { name: "F", device: "dev-f" });
check((await f.next(["denied", "welcome"]))?.reason === "full", "nobody takes a dropped partner's seat");
const b2 = await join(room.code, { name: "B", device: "dev-b", token: bw?.you.token });
check((await b2.next("welcome"))?.you.id === bw?.you.id, "the partner comes back to the same seat");
b2.ws.close();
await a.next("room", (m) => m.members.some((x) => x.name === "B" && !x.connected));
const b3 = await join(room.code, { name: "B", device: "dev-b" });
check((await b3.next(["welcome", "denied"]))?.room?.members.length === 2, "the same phone gets its seat back without a token");

// Another couple at the same time.
const other = await newRoom();
const x = await join(other.code, { name: "X", device: "dev-x", hostKey: other.hostKey });
const xw = await x.next("welcome");
check(other.code !== room.code && xw?.room.members.length === 1, "another couple gets a separate room");
a.send({ t: "chat", text: "just us" });
check((await b3.next("chat"))?.message.text === "just us", "the partner gets the message");
check((await x.next("chat")) === null, "the other couple doesn't");

console.log(`\n${checks - failures}/${checks} checks passed`);
opened.forEach((ws) => ws.terminate());
process.exit(failures ? 1 : 0);
