import { DurableObject } from "cloudflare:workers";
import { iceServers } from "./call.js";
import { push } from "./push.js";
import { cleanMedia } from "./watch.js";

/** The same rule as in a room (index.js). */
const AVATAR_RE = /^1(\.\d{1,2}){8,20}$/;

/**
 * Two phones linked for good, so one can be told what the other is playing even with the app closed.
 * A pair is one Durable Object; the invite code that joins it is another, used once.
 */

const CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const CODE_RE = /^[A-HJ-NP-Z2-9]{6}$/;
const PAIR_RE = /^[0-9a-f]{32}$/;
const INVITE_TTL_MS = 24 * 60 * 60_000;
/** Silent this long, the next song is a new listening session and makes a sound. */
const SESSION_GAP_MS = 20 * 60_000;
const PAGE = 50;
const KEEP_MESSAGES = 5_000;
/** Messages with a meaning of their own. A song, photo or voice carries something; the rest are gestures. */
const KINDS = ["text", "song", "photo", "voice", "heart", "miss", "sorry", "space", "talk", "hug", "night", "sticker"];
/** One emoji, however many code points it is made of. */
const EMOJI_RE = /^(?=.*[\p{Extended_Pictographic}\p{Regional_Indicator}\u20e3])[^\s<>&"']{1,24}$/u;
/** The room's look and its weather, named by the app. */
const LOOK_RE = /^[A-Za-z]{2,16}$/;
/** These say the two have fallen out. A hug from the other one, or two days, ends it. */
const UPSET = ["sorry", "space", "talk"];
const UPSET_MS = 48 * 60 * 60_000;
/** Asking for some time is answered with quiet: gestures arrive, but don't ring. */
const SPACE_MS = 2 * 60 * 60_000;
/** A phone with a working connection says a message is there well within this. */
const ARRIVE_MS = 2_500;
const PHOTO_MAX_BYTES = 700_000;
/** About three minutes of speech at the rate the app records. */
const VOICE_MAX_BYTES = 1_200_000;
const VOICE_MAX_MS = 5 * 60_000;
const ICE_MOST = 20;
const ICE_EVERY_MS = 10 * 60_000;
const DAY_RE = /^\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])$/;
const SONG_ID_RE = /^[A-Za-z0-9_-]{11}$/;
/** Skipping through songs doesn't send one push each. */
const MIN_GAP_MS = 5_000;

const hex = (bytes) => [...bytes].map((b) => b.toString(16).padStart(2, "0")).join("");
const random = (n) => hex(crypto.getRandomValues(new Uint8Array(n)));
const hash = async (text) => hex(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text))));
const text = (value, max) => (typeof value === "string" ? value.replace(/[\u0000-\u001f\u007f]/g, "").trim().slice(0, max) : "");
const newCode = () => [...crypto.getRandomValues(new Uint8Array(6))].map((b) => CODE_ALPHABET[b % CODE_ALPHABET.length]).join("");
const stub = (env, name) => env.PAIRS.get(env.PAIRS.idFromName(name));

/** What kind of picture [bytes] are, or null for anything else. Keyboards send stickers as WebP, PNG and GIF. */
function pictureType(bytes) {
  const head = new Uint8Array(bytes.slice(0, 12));
  const word = (from, to) => String.fromCharCode(...head.slice(from, to));
  if (head[0] === 0xff && head[1] === 0xd8 && head[2] === 0xff) return "image/jpeg";
  if (head[0] === 0x89 && word(1, 4) === "PNG") return "image/png";
  if (word(0, 4) === "GIF8") return "image/gif";
  if (word(0, 4) === "RIFF" && word(8, 12) === "WEBP") return "image/webp";
  return null;
}

function cleanSong(raw) {
  const id = text(raw?.id, 64);
  const title = text(raw?.title, 200);
  if (!SONG_ID_RE.test(id) || !title) return null;
  return { id, title, artist: text(raw.artist, 200), thumbnail: /^https:\/\/[^\s"'<>]{1,500}$/.test(raw.thumbnail) ? raw.thumbnail : "" };
}

/** The pair's live connection: messages, typing, seen, and what the partner plays. */
export function pairSocket(request, env) {
  const [id, secret] = (request.headers.get("Authorization") ?? "").replace(/^Bearer /, "").split(".");
  if (!PAIR_RE.test(id) || !secret) return new Response("unauthorized", { status: 401 });
  if (request.headers.get("Upgrade") !== "websocket") return new Response("upgrade required", { status: 426 });
  return stub(env, id).fetch(request);
}

/** One picture, sent as bytes and kept with the pair. Answers a Response. */
export async function pairPhoto(request, env, path) {
  const [id, secret] = (request.headers.get("Authorization") ?? "").replace(/^Bearer /, "").split(".");
  const refuse = (status, error) => new Response(JSON.stringify({ error }), { status, headers: { "Content-Type": "application/json" } });
  if (!PAIR_RE.test(id) || !secret) return refuse(401, "unauthorized");
  const pair = stub(env, id);
  if (request.method === "POST" && path === "/v1/pairs/photos") {
    if (Number(request.headers.get("Content-Length")) > PHOTO_MAX_BYTES) return refuse(413, "too_large");
    const bytes = await request.arrayBuffer();
    if (bytes.byteLength > PHOTO_MAX_BYTES) return refuse(413, "too_large");
    if (!pictureType(bytes)) return refuse(400, "not_a_picture");
    const saved = await pair.savePhoto(secret, bytes);
    return saved ? Response.json({ photo: saved }, { status: 201 }) : refuse(401, "unauthorized");
  }
  if (request.method === "GET" && path === "/v1/pairs/photos") {
    const photos = await pair.album(secret);
    return photos ? Response.json({ photos }) : refuse(401, "unauthorized");
  }
  if (request.method === "POST" && path === "/v1/pairs/voices") {
    if (Number(request.headers.get("Content-Length")) > VOICE_MAX_BYTES) return refuse(413, "too_large");
    const bytes = await request.arrayBuffer();
    if (bytes.byteLength > VOICE_MAX_BYTES) return refuse(413, "too_large");
    // An MP4 file names its kind right after its first length: "ftyp".
    if (new TextDecoder().decode(bytes.slice(4, 8)) !== "ftyp") return refuse(400, "not_audio");
    const saved = await pair.saveVoice(secret, bytes);
    return saved ? Response.json({ voice: saved }, { status: 201 }) : refuse(401, "unauthorized");
  }
  const spoken = path.match(/^\/v1\/pairs\/voices\/(\d{1,12})$/);
  if (request.method === "GET" && spoken) {
    const bytes = await pair.voice(secret, Number(spoken[1]));
    return bytes ? new Response(bytes, { headers: { "Content-Type": "audio/mp4", "Cache-Control": "private, max-age=31536000, immutable" } }) : refuse(404, "not_found");
  }
  const match = path.match(/^\/v1\/pairs\/photos\/(\d{1,12})$/);
  if (request.method !== "GET" || !match) return refuse(404, "not_found");
  const bytes = await pair.photo(secret, Number(match[1]));
  if (!bytes) return refuse(404, "not_found");
  return new Response(bytes, { headers: { "Content-Type": pictureType(bytes) ?? "image/jpeg", "X-Content-Type-Options": "nosniff", "Cache-Control": "private, max-age=31536000, immutable" } });
}

/** Answers [status, body] for /v1/pairs requests, or null when the path isn't one. */
export async function pairRoute(request, env, path) {
  const key = `${request.method} ${path}`;
  const known = ["POST /v1/pairs", "POST /v1/pairs/join", "GET /v1/pairs/me", "DELETE /v1/pairs/me", "PUT /v1/pairs/token", "POST /v1/pairs/playing", "POST /v1/pairs/room", "POST /v1/pairs/heard", "POST /v1/pairs/got", "GET /v1/pairs/ice"];
  if (!known.includes(key)) return null;
  let body = {};
  if (request.method === "POST" || request.method === "PUT") {
    const raw = await request.text();
    if (raw.length > 8_192) return [413, { error: "too_large" }];
    try {
      body = JSON.parse(raw || "{}") ?? {};
    } catch {
      return [400, { error: "bad_request" }];
    }
  }

  if (key === "POST /v1/pairs") {
    const id = random(16);
    const secret = await stub(env, id).create(text(body.name, 24) || "Partner", id);
    for (let attempt = 0; attempt < 8; attempt++) {
      const code = newCode();
      if (await stub(env, `code:${code}`).reserve(id)) return [201, { pairId: id, secret, code }];
    }
    return [503, { error: "busy" }];
  }
  if (key === "POST /v1/pairs/join") {
    const code = text(body.code, 12).toUpperCase();
    const id = CODE_RE.test(code) ? await stub(env, `code:${code}`).redeem() : null;
    if (!id) return [404, { error: "bad_code" }];
    const joined = await stub(env, id).join(text(body.name, 24) || "Partner");
    return joined ? [200, { pairId: id, ...joined }] : [409, { error: "full" }];
  }

  const [id, secret] = (request.headers.get("Authorization") ?? "").replace(/^Bearer /, "").split(".");
  if (!PAIR_RE.test(id) || !secret) return [401, { error: "unauthorized" }];
  const pair = stub(env, id);
  if (key === "GET /v1/pairs/me") return pair.view(secret);
  if (key === "GET /v1/pairs/ice") return pair.ice(secret);
  if (key === "DELETE /v1/pairs/me") return pair.unlink(secret);
  if (key === "PUT /v1/pairs/token") return pair.setToken(secret, text(body.token, 4096), id);
  if (key === "POST /v1/pairs/room") return pair.room(secret);
  if (key === "POST /v1/pairs/heard") return pair.heard(secret, cleanSong(body));
  if (key === "POST /v1/pairs/got") return pair.arrived(secret, Number(body.id) || 0);
  return pair.playing(secret, cleanSong(body));
}

export class CouplePair extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    // Answered without waking the object, so an open chat that says nothing costs nothing.
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
    this.sent = new Map();
    /** Who waits to hear that a message arrived, by the phone it went to. */
    this.waiting = new Map();
    /** Phones that let the last message go unanswered although their connection looks open. */
    this.silent = new Set();
  }

  // The chat

  /** Created on first use: an invite code's object never needs it. */
  table() {
    this.ctx.storage.sql.exec(
      "CREATE TABLE IF NOT EXISTS messages (id INTEGER PRIMARY KEY AUTOINCREMENT, side TEXT NOT NULL, key TEXT NOT NULL UNIQUE, kind TEXT NOT NULL, text TEXT NOT NULL, song TEXT, at INTEGER NOT NULL)",
    );
    // Added after the first pairs had messages.
    if (!this.ctx.storage.sql.exec("SELECT 1 FROM pragma_table_info('messages') WHERE name = 'reply'").toArray().length) {
      this.ctx.storage.sql.exec("ALTER TABLE messages ADD COLUMN reply INTEGER");
    }
    if (!this.ctx.storage.sql.exec("SELECT 1 FROM pragma_table_info('messages') WHERE name = 'photo'").toArray().length) {
      this.ctx.storage.sql.exec("ALTER TABLE messages ADD COLUMN photo INTEGER");
    }
    this.ctx.storage.sql.exec("CREATE TABLE IF NOT EXISTS photos (id INTEGER PRIMARY KEY AUTOINCREMENT, side TEXT NOT NULL, bytes BLOB NOT NULL, at INTEGER NOT NULL)");
    if (!this.ctx.storage.sql.exec("SELECT 1 FROM pragma_table_info('messages') WHERE name = 'voice'").toArray().length) {
      this.ctx.storage.sql.exec("ALTER TABLE messages ADD COLUMN voice INTEGER");
      this.ctx.storage.sql.exec("ALTER TABLE messages ADD COLUMN length INTEGER");
    }
    if (!this.ctx.storage.sql.exec("SELECT 1 FROM pragma_table_info('messages') WHERE name = 'reactions'").toArray().length) {
      this.ctx.storage.sql.exec("ALTER TABLE messages ADD COLUMN reactions TEXT");
    }
    this.ctx.storage.sql.exec("CREATE TABLE IF NOT EXISTS voices (id INTEGER PRIMARY KEY AUTOINCREMENT, side TEXT NOT NULL, bytes BLOB NOT NULL, at INTEGER NOT NULL)");
    this.ctx.storage.sql.exec("CREATE TABLE IF NOT EXISTS heard (id TEXT PRIMARY KEY, song TEXT NOT NULL, times INTEGER NOT NULL, at INTEGER NOT NULL)");
  }

  page(me, before = Number.MAX_SAFE_INTEGER) {
    this.table();
    return this.ctx.storage.sql
      .exec("SELECT * FROM messages WHERE id < ? ORDER BY id DESC LIMIT ?", before, PAGE)
      .toArray()
      .reverse()
      .map((row) => this.messageFor(row, me));
  }

  messageFor(row, member) {
    const quoted = row.reply ? this.ctx.storage.sql.exec("SELECT * FROM messages WHERE id = ?", row.reply).toArray()[0] : null;
    const reply = quoted && {
      id: quoted.id,
      mine: quoted.side === member.hash,
      kind: quoted.kind,
      text: (quoted.text || (quoted.song ? JSON.parse(quoted.song).title : "")).slice(0, 140),
    };
    return { reply, id: row.id, key: row.key, mine: row.side === member.hash, kind: row.kind, text: row.text, song: row.song && row.kind !== "film" ? JSON.parse(row.song) : null, ...(row.kind === "film" && { film: JSON.parse(row.song) }), photo: row.photo ?? null, voice: row.voice ?? null, length: row.length ?? null, reactions: Object.entries(JSON.parse(row.reactions ?? "{}")).map(([side, emoji]) => ({ emoji, mine: side === member.hash })), at: row.at };
  }

  async savePhoto(secret, bytes) {
    const s = await this.sides(secret);
    if (!s) return null;
    this.table();
    return this.ctx.storage.sql.exec("INSERT INTO photos (side, bytes, at) VALUES (?, ?, ?) RETURNING id", s.me.hash, bytes, Date.now()).one().id;
  }

  async saveVoice(secret, bytes) {
    const s = await this.sides(secret);
    if (!s) return null;
    this.table();
    return this.ctx.storage.sql.exec("INSERT INTO voices (side, bytes, at) VALUES (?, ?, ?) RETURNING id", s.me.hash, bytes, Date.now()).one().id;
  }

  async voice(secret, id) {
    if (!(await this.sides(secret))) return null;
    this.table();
    return this.ctx.storage.sql.exec("SELECT bytes FROM voices WHERE id = ?", id).toArray()[0]?.bytes ?? null;
  }

  /** Every photo sent, newest first, without the pictures themselves. */
  async album(secret) {
    const s = await this.sides(secret);
    if (!s) return null;
    this.table();
    return this.ctx.storage.sql
      .exec("SELECT photo, side, text, at FROM messages WHERE photo IS NOT NULL AND kind = 'photo' ORDER BY id DESC LIMIT 1000")
      .toArray()
      .map((row) => ({ id: row.photo, mine: row.side === s.me.hash, text: row.text, at: row.at }));
  }

  async photo(secret, id) {
    if (!(await this.sides(secret))) return null;
    this.table();
    return this.ctx.storage.sql.exec("SELECT bytes FROM photos WHERE id = ?", id).toArray()[0]?.bytes ?? null;
  }

  /** Counts a song the two heard together, for "our song". */
  async heard(secret, song) {
    if (!(await this.sides(secret))) return [401, { error: "unauthorized" }];
    if (!song) return [400, { error: "bad_track" }];
    this.table();
    const now = Date.now();
    this.ctx.storage.sql.exec(
      "INSERT INTO heard (id, song, times, at) VALUES (?1, ?2, 1, ?3) ON CONFLICT(id) DO UPDATE SET times = times + 1, song = ?2, at = ?3 WHERE at < ?3 - 60000",
      song.id, JSON.stringify(song), now,
    );
    return [200, { ourSong: this.ourSong() }];
  }

  ourSong() {
    this.table();
    const row = this.ctx.storage.sql.exec("SELECT * FROM heard WHERE times > 1 ORDER BY times DESC, at DESC LIMIT 1").toArray()[0];
    return row ? { ...JSON.parse(row.song), times: row.times } : null;
  }

  /** How things stand between them, as [member] sees it. */
  moodFor(mood, member) {
    return mood && Date.now() - mood.at < UPSET_MS ? { kind: mood.kind, mine: mood.by === member.hash, at: mood.at } : null;
  }

  socketsOf(member) {
    return member ? this.ctx.getWebSockets(member.hash) : [];
  }

  tell(member, message) {
    const frame = JSON.stringify(message);
    for (const ws of this.socketsOf(member)) {
      try {
        ws.send(frame);
      } catch {}
    }
  }

  async fetch(request) {
    const secret = (request.headers.get("Authorization") ?? "").split(".")[1] ?? "";
    const s = await this.sides(secret);
    if (!s) return new Response("unauthorized", { status: 401 });
    await this.knowId((request.headers.get("Authorization") ?? "").replace(/^Bearer /, "").split(".")[0]);
    const pair = new WebSocketPair();
    this.ctx.acceptWebSocket(pair[1], [s.me.hash]);
    this.silent.delete(s.me.hash);
    pair[1].send(JSON.stringify({
      t: "hello",
      you: s.me.name,
      partner: s.partner?.name ?? null,
      avatar: s.partner?.avatar ?? null,
      features: ["avatar", "scan", "got", "film"],
      online: this.socketsOf(s.partner).length > 0,
      last: s.partner?.last ?? 0,
      seen: s.partner?.seen ?? 0,
      got: Math.max(s.partner?.got ?? 0, s.partner?.seen ?? 0),
      playing: s.partner?.song ?? null,
      messages: this.page(s.me),
      dates: (await this.ctx.storage.get("dates")) ?? {},
      mood: this.moodFor(await this.ctx.storage.get("mood"), s.me),
      ourSong: this.ourSong(),
    }));
    this.tell(s.partner, { t: "online", online: true });
    return new Response(null, { status: 101, webSocket: pair[0] });
  }

  async webSocketMessage(ws, raw) {
    const [digest] = this.ctx.getTags(ws);
    const members = (await this.ctx.storage.get("members")) ?? [];
    const me = members.find((m) => m.hash === digest);
    if (!me) return ws.close(4410, "unlinked");
    const partner = members.find((m) => m !== me) ?? null;
    this.silent.delete(me.hash);
    if (typeof raw !== "string" || raw.length > 8_192) return;
    let msg;
    try {
      msg = JSON.parse(raw);
    } catch {
      return;
    }
    if (msg?.t === "typing") return this.tell(partner, { t: "typing" });
    if (msg?.t === "history") return ws.send(JSON.stringify({ t: "history", messages: this.page(me, Number(msg.before) || 0) }));
    if (msg?.t === "name") {
      const name = text(msg.name, 24);
      if (!name || name === me.name) return;
      me.name = name;
      await this.ctx.storage.put("members", members);
      return this.tell(partner, { t: "name", name });
    }
    if (msg?.t === "avatar") {
      if (msg.avatar !== null && !AVATAR_RE.test(msg.avatar)) return;
      if ((me.avatar ?? null) === msg.avatar) return;
      if (msg.avatar) me.avatar = msg.avatar;
      else delete me.avatar;
      await this.ctx.storage.put("members", members);
      return this.tell(partner, { t: "avatar", avatar: msg.avatar });
    }
    if (msg?.t === "got") return this.got(members, me, partner, Number(msg.id) || 0);
    if (msg?.t === "seen") {
      const id = Number(msg.id) || 0;
      if (id <= (me.seen ?? 0)) return;
      me.seen = id;
      await this.ctx.storage.put("members", members);
      return this.tell(partner, { t: "seen", id });
    }
    if (msg?.t === "dates") {
      // Either may set any: the day they got together, the day they next meet, and what they call their room.
      const dates = { ...((await this.ctx.storage.get("dates")) ?? {}) };
      for (const key of ["since", "meet"]) {
        if (msg[key] === null) delete dates[key];
        else if (typeof msg[key] === "string" && DAY_RE.test(msg[key])) dates[key] = msg[key];
      }
      for (const key of ["theme", "weather"]) {
        if (msg[key] === null) delete dates[key];
        else if (typeof msg[key] === "string" && LOOK_RE.test(msg[key])) dates[key] = msg[key];
      }
      if (msg.room === null) delete dates.room;
      else if (text(msg.room, 30)) dates.room = text(msg.room, 30);
      await this.ctx.storage.put("dates", dates);
      for (const member of members) this.tell(member, { t: "dates", dates });
      return;
    }
    if (msg?.t === "okay") {
      // Whoever asked may let it go; the other one answers with a hug instead.
      const mood = await this.ctx.storage.get("mood");
      if (mood?.by !== me.hash) return;
      await this.ctx.storage.delete("mood");
      for (const member of members) this.tell(member, { t: "mood", mood: null });
      return;
    }
    if (msg?.t === "react") return this.react(me, partner, msg);
    if (msg?.t === "delete") return this.takeBack(me, partner, Number(msg.id) || 0);
    if (msg?.t === "send") return this.say(ws, me, partner, msg);
  }

  /** A phone says a message reached it, over its connection or after a push; its writer sees a second tick. */
  async got(members, me, partner, id) {
    this.table();
    // No phone has what wasn't written yet.
    const newest = this.ctx.storage.sql.exec("SELECT MAX(id) AS id FROM messages").one().id ?? 0;
    const upTo = Math.min(Math.floor(id), newest);
    if (!(upTo > (me.got ?? 0))) return;
    me.got = upTo;
    this.tell(partner, { t: "got", id: upTo });
    this.waiting.get(me.hash)?.forEach((heard) => heard(upTo));
    await this.ctx.storage.put("members", members);
  }

  /** Whether [member] says within [ARRIVE_MS] that message [id] is there. */
  arrives(member, id) {
    return new Promise((resolve) => {
      const waiting = this.waiting.get(member.hash) ?? new Set();
      this.waiting.set(member.hash, waiting);
      const done = (there) => {
        clearTimeout(timer);
        waiting.delete(heard);
        resolve(there);
      };
      const heard = (upTo) => { if (upTo >= id) done(true); };
      const timer = setTimeout(done, ARRIVE_MS, false);
      waiting.add(heard);
    });
  }

  async arrived(secret, id) {
    const s = await this.sides(secret);
    if (!s) return [401, { error: "unauthorized" }];
    await this.got(s.members, s.me, s.partner, id);
    return [200, { got: s.me.got ?? 0 }];
  }

  /** One reaction each; none takes it back. */
  async react(me, partner, msg) {
    this.table();
    const sql = this.ctx.storage.sql;
    const row = sql.exec("SELECT * FROM messages WHERE id = ?", Number(msg.id) || 0).toArray()[0];
    if (!row || row.kind === "deleted") return;
    const reactions = JSON.parse(row.reactions ?? "{}");
    const emoji = typeof msg.emoji === "string" && EMOJI_RE.test(msg.emoji) ? msg.emoji : null;
    if ((reactions[me.hash] ?? null) === emoji) return;
    if (emoji) reactions[me.hash] = emoji;
    else delete reactions[me.hash];
    const now = sql.exec("UPDATE messages SET reactions = ? WHERE id = ? RETURNING *", JSON.stringify(reactions), row.id).one();
    for (const member of [me, partner]) if (member) this.tell(member, { t: "message", message: this.messageFor(now, member) });
    if (emoji && partner?.token && row.side === partner.hash && !this.socketsOf(partner).length) {
      const said = (row.text || (row.song ? JSON.parse(row.song).title : "")).slice(0, 80);
      await this.deliverTo(partner, { type: "partner_message", name: me.name, kind: "reaction", text: `${emoji} ${said}`.trim(), at: String(Date.now()), quiet: "0" }, true, "message");
    }
  }

  /** Whoever wrote it takes it back from both phones; what it said, showed or played is gone here too. */
  async takeBack(me, partner, id) {
    this.table();
    const sql = this.ctx.storage.sql;
    const row = sql.exec("SELECT * FROM messages WHERE id = ? AND side = ?", id, me.hash).toArray()[0];
    if (!row || row.kind === "deleted") return;
    if (row.photo) sql.exec("DELETE FROM photos WHERE id = ?", row.photo);
    if (row.voice) sql.exec("DELETE FROM voices WHERE id = ?", row.voice);
    sql.exec("UPDATE messages SET kind = 'deleted', text = '', song = NULL, photo = NULL, voice = NULL, length = NULL, reply = NULL, reactions = NULL WHERE id = ?", id);
    const changed = sql.exec("SELECT * FROM messages WHERE id = ? OR reply = ?", id, id).toArray();
    for (const member of [me, partner]) {
      if (member) for (const each of changed) this.tell(member, { t: "message", message: this.messageFor(each, member) });
    }
  }

  async say(ws, me, partner, msg) {
    const key = text(msg.key, 40);
    // An invitation to watch it together; kept where a song would be.
    const film = msg.kind === "film" ? cleanMedia({ ...msg.film, kind: ["file", "youtube", "wikimedia", "blender"].includes(msg.film?.kind) ? msg.film.kind : "archive" }) : null;
    const song = film ? null : cleanSong(msg.song);
    // Found by listening with the scanner, not picked from a list.
    if (song && msg.song.scan === true) song.scan = true;
    const photo = Number.isSafeInteger(msg.photo) ? msg.photo : null;
    const voice = !photo && Number.isSafeInteger(msg.voice) ? msg.voice : null;
    const length = voice ? Math.min(VOICE_MAX_MS, Math.max(0, Number(msg.length) || 0)) : null;
    const kind = film ? "film" : photo ? (msg.kind === "sticker" ? "sticker" : "photo") : voice ? "voice" : song ? "song" : KINDS.includes(msg.kind) && !["photo", "voice", "song"].includes(msg.kind) ? msg.kind : "text";
    // Line breaks are part of a message; other control characters aren't.
    const body = typeof msg.text === "string" ? msg.text.replace(/[\u0000-\u0009\u000b-\u001f\u007f]/g, "").trim().slice(0, 1000) || (film ? `🎬 ${film.title}` : "") : film ? `🎬 ${film.title}` : "";
    if (!key || ((kind === "text" || kind === "sticker") && !body && !photo)) return;
    const now = Date.now();
    const recent = (this.sent.get(me.hash) ?? []).filter((at) => now - at < 10_000);
    if (recent.length >= 20) return ws.send(JSON.stringify({ t: "slow_down", key }));
    this.sent.set(me.hash, [...recent, now]);

    this.table();
    const sql = this.ctx.storage.sql;
    if (photo && !sql.exec("SELECT 1 FROM photos WHERE id = ? AND side = ?", photo, me.hash).toArray().length) return;
    if (voice && !sql.exec("SELECT 1 FROM voices WHERE id = ? AND side = ?", voice, me.hash).toArray().length) return;
    // A resend after a lost connection carries the same key and is the same message.
    const known = sql.exec("SELECT * FROM messages WHERE key = ?", key).toArray()[0];
    if (known) return known.side === me.hash ? ws.send(JSON.stringify({ t: "message", message: this.messageFor(known, me) })) : undefined;
    const reply = Number.isSafeInteger(msg.reply) && sql.exec("SELECT 1 FROM messages WHERE id = ?", msg.reply).toArray().length ? msg.reply : null;
    const row = sql
      .exec("INSERT INTO messages (side, key, kind, text, song, at, reply, photo, voice, length) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING *", me.hash, key, kind, body, film || song ? JSON.stringify(film ?? song) : null, now, reply, photo, voice, length)
      .one();
    sql.exec("DELETE FROM messages WHERE id <= ?", row.id - KEEP_MESSAGES);
    this.tell(me, { t: "message", message: this.messageFor(row, me) });
    if (!partner) return;
    const before = await this.ctx.storage.get("mood");
    const open = before && now - before.at < UPSET_MS ? before : null;
    let mood = open;
    if (UPSET.includes(kind)) mood = { kind, by: me.hash, at: now };
    // Made up when the one who was asked gives the hug, not the one who asked.
    else if (kind === "hug" && open && open.by !== me.hash) mood = null;
    if (mood !== open) {
      if (mood) await this.ctx.storage.put("mood", mood);
      else await this.ctx.storage.delete("mood");
      for (const member of [me, partner]) this.tell(member, { t: "mood", mood: this.moodFor(mood, member) });
    }
    if (this.socketsOf(partner).length > 0) {
      // A phone that lost its network looks connected for minutes. One that says when a message arrived, and
      // doesn't, is pushed to as well; apps from before that never say.
      const answers = partner.got !== undefined && !this.silent.has(partner.hash);
      const there = answers ? this.arrives(partner, row.id) : null;
      this.tell(partner, { t: "message", message: this.messageFor(row, partner) });
      if (partner.got === undefined || (await there)) return;
      this.silent.add(partner.hash);
      // Taken back, or unlinked, in the meantime.
      partner = ((await this.ctx.storage.get("members")) ?? []).find((m) => m.hash === partner.hash);
      if (!partner || !sql.exec("SELECT 1 FROM messages WHERE id = ? AND kind != 'deleted'", row.id).toArray().length) return;
    }
    if (partner.token) {
      const data = { type: "partner_message", id: String(row.id), name: me.name, kind, text: (body || song?.title || "").slice(0, 300), at: String(now) };
      const quiet = open?.kind === "space" && open.by === partner.hash && now - open.at < SPACE_MS;
      await this.deliverTo(partner, { ...data, quiet: quiet ? "1" : "0" }, !quiet, "message");
    }
  }

  async webSocketClose(ws, _code, _reason, clean = false) {
    const [digest] = this.ctx.getTags(ws);
    const members = (await this.ctx.storage.get("members")) ?? [];
    const me = members.find((m) => m.hash === digest);
    if (!me || this.socketsOf(me).some((other) => other !== ws)) return;
    // A phone that lost its network is only noticed later: it was last here when it last said something.
    const heard = clean ? 0 : this.ctx.getWebSocketAutoResponseTimestamp(ws)?.getTime();
    me.last = heard || Date.now();
    await this.ctx.storage.put("members", members);
    this.tell(members.find((m) => m !== me), { t: "online", online: false, last: me.last });
  }

  async webSocketError(ws) {
    await this.webSocketClose(ws);
  }

  // As an invite code

  async reserve(pairId) {
    const held = await this.ctx.storage.get("invite");
    if (held && held.expires > Date.now()) return false;
    const expires = Date.now() + INVITE_TTL_MS;
    await this.ctx.storage.put("invite", { pairId, expires });
    await this.ctx.storage.setAlarm(expires);
    return true;
  }

  async redeem() {
    const held = await this.ctx.storage.get("invite");
    await this.ctx.storage.deleteAll();
    return held && held.expires > Date.now() ? held.pairId : null;
  }

  async alarm() {
    if (await this.ctx.storage.get("invite")) await this.ctx.storage.deleteAll();
  }

  // As a pair

  async member(name) {
    const secret = random(24);
    return { secret, member: { hash: await hash(secret), name, token: null, last: null } };
  }

  /** This pair's own number, which a push carries so the phone knows which of its rooms it is about. */
  async knowId(id) {
    if (PAIR_RE.test(id ?? "") && !(await this.ctx.storage.get("id"))) await this.ctx.storage.put("id", id);
  }

  async create(name, id) {
    await this.knowId(id);
    const { secret, member } = await this.member(name);
    await this.ctx.storage.put("members", [member]);
    return secret;
  }

  async join(name) {
    const { secret, member } = await this.member(name);
    const members = await this.ctx.storage.get("members");
    if (members?.length !== 1) return null;
    await this.ctx.storage.put("members", [...members, member]);
    return { secret, partner: members[0].name };
  }

  /** The members as [me, partner], or null for a wrong secret or a pair that was unlinked. */
  async sides(secret) {
    const digest = await hash(secret);
    const members = (await this.ctx.storage.get("members")) ?? [];
    const me = members.find((m) => m.hash === digest);
    return me ? { members, me, partner: members.find((m) => m !== me) ?? null } : null;
  }

  async view(secret) {
    const s = await this.sides(secret);
    if (!s) return [401, { error: "unauthorized" }];
    return [200, { you: s.me.name, partner: s.partner?.name ?? null, partnerReachable: !!s.partner?.token }];
  }

  /** What a linked phone finds another with, to stream a film from it. As short-lived as in a call, and only so many. */
  async ice(secret) {
    const s = await this.sides(secret);
    if (!s) return [401, { error: "unauthorized" }];
    if (!s.partner) return [409, { error: "no_partner" }];
    const now = Date.now();
    this.iceAsked = (this.iceAsked ?? []).filter((at) => now - at < ICE_EVERY_MS);
    if (this.iceAsked.length >= ICE_MOST) return [429, { error: "slow_down" }];
    this.iceAsked.push(now);
    return [200, await iceServers(this.env)];
  }

  async unlink(secret) {
    if (!(await this.sides(secret))) return [401, { error: "unauthorized" }];
    const id = await this.ctx.storage.get("id");
    await this.ctx.storage.deleteAll();
    if (id) await this.env.CALLS.get(this.env.CALLS.idFromName(id)).forget();
    for (const ws of this.ctx.getWebSockets()) ws.close(4410, "unlinked");
    return [200, { unlinked: true }];
  }

  async setToken(secret, token, id) {
    const s = await this.sides(secret);
    if (!s) return [401, { error: "unauthorized" }];
    await this.knowId(id);
    s.me.token = token || null;
    await this.ctx.storage.put("members", s.members);
    return [200, { saved: true }];
  }

  async playing(secret, track) {
    const s = await this.sides(secret);
    if (!s) return [401, { error: "unauthorized" }];
    if (!track) return [400, { error: "bad_track" }];
    const now = Date.now();
    const last = s.me.last;
    if (s.me.song?.id !== track.id) {
      s.me.song = { ...track, at: now };
      await this.ctx.storage.put("members", s.members);
      this.tell(s.partner, { t: "playing", song: s.me.song });
    }
    if (!s.partner?.token) return [200, { result: "no_partner" }];
    const fresh = !last || now - last.at > SESSION_GAP_MS;
    if (!fresh && (last.id === track.id || now - last.at < MIN_GAP_MS)) {
      // Still listening: keeps the session open without a push.
      if (last.id === track.id) {
        last.at = now;
        await this.ctx.storage.put("members", s.members);
      }
      return [200, { result: "skipped" }];
    }
    s.me.last = { id: track.id, at: now };
    await this.ctx.storage.put("members", s.members);
    const data = { type: "partner_playing", name: s.me.name, alert: fresh ? "1" : "0", at: String(now), ...track };
    // An open chat already shows the song.
    if (this.socketsOf(s.partner).length > 0) return [200, { result: "shown", alert: false }];
    return [200, { result: await this.deliverTo(s.partner, data, fresh, "playing"), alert: fresh }];
  }

  /**
   * The pair's one listening room: the live one, or a new one when that has emptied out. The two
   * never see its code; they hold its key because they are linked.
   */
  async room(secret) {
    if (!(await this.sides(secret))) return [401, { error: "unauthorized" }];
    // Both phones may ask at the same moment and must get the same room.
    return this.ctx.blockConcurrencyWhile(async () => {
      const at = (code) => this.env.ROOMS.get(this.env.ROOMS.idFromName(code));
      const held = await this.ctx.storage.get("room");
      if (held && (await at(held.code).fetch("https://room/preview")).ok) return [200, held];
      for (let attempt = 0; attempt < 8; attempt++) {
        const room = { code: newCode(), key: random(16) };
        const claimed = await at(room.code).fetch(`https://room/claim?code=${room.code}&key=${room.key}`, { method: "POST" });
        if (!claimed.ok) continue;
        await this.ctx.storage.put("room", room);
        return [200, room];
      }
      return [503, { error: "busy" }];
    });
  }

  // For the pair's calls (call.js)

  /** Which of the two [secret] belongs to, or null. */
  async callSide(secret, id) {
    const s = await this.sides(secret);
    if (!s) return null;
    await this.knowId(id);
    return s.me.hash;
  }

  async callMembers() {
    return ((await this.ctx.storage.get("members")) ?? []).map(({ hash, name }) => ({ hash, name }));
  }

  /** Wakes the phone of [side] for a call; answers what push() does, or "off" without an address for it. */
  async ring(side, data) {
    const member = ((await this.ctx.storage.get("members")) ?? []).find((m) => m.hash === side);
    return member?.token ? this.deliverTo(member, data, true, "call") : "off";
  }

  async deliverTo(member, data, urgent, topic) {
    const { token } = member;
    const pair = await this.ctx.storage.get("id");
    const result = await push(this.env, token, pair ? { ...data, pair } : data, { urgent, topic });
    if (result === "gone") {
      const members = (await this.ctx.storage.get("members")) ?? [];
      const now = members.find((m) => m.token === token);
      if (now) {
        now.token = null;
        await this.ctx.storage.put("members", members);
      }
    }
    return result;
  }
}
