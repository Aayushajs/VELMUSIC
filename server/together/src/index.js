import { DurableObject } from "cloudflare:workers";
import { assetLinks, invitePage, homePage, partnerPage, songPage } from "./pages.js";
import { push } from "./push.js";
import { playlistRoute } from "./playlists.js";
import { linesRoute } from "./lines.js";
import { pairPhoto, pairRoute, pairSocket } from "./pair.js";
import { callRoute } from "./call.js";
import { cleanMedia, controlWatch, sameMedia, startWatch, watchPosition } from "./watch.js";

export { LineBook } from "./lines.js";
export { CouplePair } from "./pair.js";
export { CallRoom } from "./call.js";

/**
 * Sanayu Together — the room server.
 *
 * Every session is one Durable Object named by its code. The host's phone is the conductor:
 * it plays the music and tells the room what is playing and what is next. Everyone else
 * either plays along in sync on their own phone or uses theirs as a remote. The room keeps
 * the part that has to be shared — who is here, who may do what, the queue with who added
 * each song, votes, reactions and chat — and relays the rest.
 *
 * Protocol (JSON text frames, `t` is the type) is documented in PROTOCOL.md next to this file.
 */

const PROTOCOL = 1;

// Six characters that survive being read aloud: no 0/O, no 1/I.
const CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const CODE_LENGTH = 6;
const CODE_RE = /^[A-HJ-NP-Z2-9]{6}$/;

const MAX_MEMBERS = 32;
const MAX_QUEUE = 200;
const MAX_CHAT = 200;
const HOST_GRACE_MS = 45_000;
/** In a couple's own room either of the two can carry on, so there is less to wait for. */
const PAIR_GRACE_MS = 8_000;
const MEMBER_FORGET_MS = 10 * 60_000;
const EMPTY_ROOM_TTL_MS = 15 * 60_000;
/** Someone who keeps the room on their list stays a member this long without opening it, and so does the room. */
const STAY_MS = 30 * 24 * 60 * 60_000;
/** Everyone who belongs to a group, listening or not. */
const MAX_BELONGING = 100;
const PENDING_ADD_TTL_MS = 8_000;
const REACTIONS = ["🔥", "❤️", "😂", "😍", "👏", "🎉", "🥹", "💃"];
/** "away": in the room and its chat, but this phone plays its owner's own music. */
const MODES = ["phone", "remote", "away"];
const CHAT_KINDS = ["text", "sticker", "song"];
const THEME_RE = /^[a-z]{2,16}$/;
/** One emoji, however many code points it is made of. */
const EMOJI_RE = /^(?=.*[\p{Extended_Pictographic}\p{Regional_Indicator}\u20e3])[^\s<>&"']{1,24}$/u;
const APPROVALS = ["ask", "open"];
/** An avatar is a list of small numbers the app draws a face from, never a picture. */
export const AVATAR_RE = /^1(\.\d{1,2}){8,20}$/;
/** What this server knows beyond the first protocol, so a newer app doesn't ask an older one for it. */
const FEATURES = ["watch", "avatar", "scan", "signal", "marks", "films"];
const MAX_FILMS = 60;
/** How far ahead a movie night can be, and how long it stays up once it has begun. */
const NIGHT_AHEAD_MS = 90 * 24 * 3600_000;
const NIGHT_OVER_MS = 6 * 3600_000;
/** A connection described with every way to it: many on a phone with Wi-Fi, mobile data and IPv6. */
const MAX_SIGNAL = 32_768;

const TRACK_ID_RE = /^[A-Za-z0-9_\-.:]{1,64}$/;
const IMAGE_RE = /^https:\/\/[^\s"'<>]{1,500}$/;

export default {
  async fetch(request, env) {
    try {
      return await route(request, env);
    } catch (error) {
      if (error instanceof HttpError) return json({ error: error.code, message: error.message }, error.status);
      console.error(error);
      return json({ error: "internal", message: "Something went wrong" }, 500);
    }
  },
};

async function route(request, env) {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  const method = request.method;
  if (method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });

  if (path === "/" && method === "GET") return html(homePage(env));
  if (path === "/.well-known/assetlinks.json" && method === "GET") return json(assetLinks(env));
  if (path === "/v1/health") return json({ ok: true, protocol: PROTOCOL, time: Date.now() });
  if (path === "/v1/lines" && method === "GET") {
    const [status, body] = await linesRoute(url, env);
    return json(body, status);
  }
  if (path.startsWith("/v1/playlists/") && method === "GET") {
    const [status, body] = await playlistRoute(env, path);
    return json(body, status);
  }
  if (path === "/v1/rooms" && method === "POST") return createRoom(url, env);

  if (path === "/v1/pairs/socket" && method === "GET") return pairSocket(request, env);
  if (path.startsWith("/v1/pairs/photos") || path.startsWith("/v1/pairs/voices")) return pairPhoto(request, env, path);
  if (path.startsWith("/v1/pairs/call")) {
    const answer = await callRoute(request, env, path);
    if (answer) return answer;
  }
  if (path.startsWith("/v1/pairs")) {
    const answer = await pairRoute(request, env, path);
    if (answer) return json(answer[1], answer[0]);
  }

  let match;
  if ((match = path.match(/^\/v1\/rooms\/([A-Za-z0-9]+)$/)) && method === "GET") {
    const code = normalizeCode(match[1]);
    const res = await roomStub(env, code).fetch("https://room/preview");
    return res.ok ? json(await res.json()) : json({ error: "not_found", message: "No session with that code" }, 404);
  }
  if ((match = path.match(/^\/v1\/rooms\/([A-Za-z0-9]+)\/socket$/))) {
    if (request.headers.get("Upgrade") !== "websocket") return json({ error: "upgrade_required" }, 426);
    const code = normalizeCode(match[1]);
    return roomStub(env, code).fetch(new Request(`https://room/socket?code=${code}`, request));
  }
  // A phone woken by a push says the message arrived, without joining.
  if ((match = path.match(/^\/v1\/rooms\/([A-Za-z0-9]+)\/got$/)) && method === "POST") {
    const raw = await request.text();
    if (raw.length > 1_024) return json({ error: "too_large" }, 413);
    return roomStub(env, normalizeCode(match[1])).fetch("https://room/got", { method: "POST", body: raw });
  }
  if ((match = path.match(/^\/j\/([A-Za-z0-9]+)$/)) && method === "GET") {
    const code = normalizeCode(match[1]);
    const res = await roomStub(env, code).fetch("https://room/preview");
    const preview = res.ok ? await res.json() : null;
    return html(invitePage(code, preview, url.origin, env));
  }
  // A partner's invite. Opening the page must not use the code up, so it isn't looked at here.
  if ((match = path.match(/^\/c\/([A-Za-z0-9]+)$/)) && method === "GET") return html(partnerPage(normalizeCode(match[1]), env));
  if ((match = path.match(/^\/s\/([A-Za-z0-9_-]{11})$/)) && method === "GET") return html(songPage(match[1], env));
  return json({ error: "not_found", message: "Not found" }, 404);
}

function normalizeCode(raw) {
  const code = String(raw).toUpperCase();
  if (!CODE_RE.test(code)) throw new HttpError(404, "not_found", "No session with that code");
  return code;
}

function roomStub(env, code) {
  return env.ROOMS.get(env.ROOMS.idFromName(code));
}

async function createRoom(url, env) {
  for (let attempt = 0; attempt < 8; attempt++) {
    const code = randomCode();
    const res = await roomStub(env, code).fetch(`https://room/claim?code=${code}`, { method: "POST" });
    if (res.status === 409) continue;
    if (!res.ok) throw new HttpError(503, "unavailable", "Couldn't start a session");
    const { hostKey } = await res.json();
    return json({ code, hostKey, invite: `${url.origin}/j/${code}`, protocol: PROTOCOL }, 201);
  }
  throw new HttpError(503, "busy", "Couldn't find a free session code");
}

export class TogetherRoom extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    /** Loaded lazily: after hibernation the object wakes with nothing in memory. */
    this.room = undefined;
    /** Per-member rate limit buckets; losing them on hibernation only forgives a burst. */
    this.buckets = new Map();
  }

  /** A linked pair's room (it has a key) holds two. Any other holds ROOM_SIZE. */
  get size() {
    if (this.room?.key) return 2;
    return clamp(Math.floor(num(this.env.ROOM_SIZE)) || MAX_MEMBERS, 2, MAX_MEMBERS);
  }

  get isPair() {
    return this.size === 2;
  }

  /**
   * Whether [device] would be one too many. In a pair a seat stays taken while its owner is
   * briefly offline, so nobody slips in; the same phone always gets its own seat back.
   */
  isFull(device) {
    const members = Object.values(this.room.members);
    if (!this.isPair) return members.filter((m) => m.connected).length >= this.size || members.length >= MAX_BELONGING;
    return members.filter((m) => !device || m.device !== device).length >= this.size;
  }

  async load() {
    if (this.room === undefined) this.room = (await this.ctx.storage.get("room")) ?? null;
    return this.room;
  }

  async save() {
    await this.ctx.storage.put("room", this.room);
  }

  async fetch(request) {
    const url = new URL(request.url);
    await this.load();
    if (url.pathname === "/claim") return this.claim(url.searchParams.get("code"), url.searchParams.get("key"));
    if (url.pathname === "/preview") {
      if (!this.room || this.room.ended) return json({ error: "not_found" }, 404);
      return json(this.preview());
    }
    if (url.pathname === "/got") {
      const body = await request.json().catch(() => null);
      const member = this.room && !this.room.ended && typeof body?.token === "string" && Object.values(this.room.members).find((m) => m.token === body.token);
      if (!member) return json({ error: "unauthorized" }, 401);
      await this.mark(member, { got: body.at });
      return json({ got: member.got ?? 0 });
    }
    if (url.pathname === "/socket") {
      if (!this.room || this.room.ended) {
        // Accept and explain, so the app can say "that session has ended" rather than a
        // generic failure.
        const pair = new WebSocketPair();
        pair[1].accept();
        pair[1].send(JSON.stringify({ t: "error", code: this.room?.ended ? "ended" : "no_room", message: "No session with that code" }));
        pair[1].close(4404, "no room");
        return new Response(null, { status: 101, webSocket: pair[0] });
      }
      const pair = new WebSocketPair();
      this.ctx.acceptWebSocket(pair[1]);
      pair[1].serializeAttachment({ memberId: null, pendingId: null, connectedAt: Date.now() });
      return new Response(null, { status: 101, webSocket: pair[0] });
    }
    return json({ error: "not_found" }, 404);
  }

  /** With a [key] the room belongs to a linked pair: whoever has it walks in, nobody else can ask. */
  async claim(code, key = null) {
    // A code is free if it was never used or its session is over.
    if (this.room && !this.room.ended) return json({ error: "taken" }, 409);
    await this.ctx.storage.deleteAll();
    this.room = {
      code,
      createdAt: Date.now(),
      hostKey: randomToken(16),
      key,
      hostId: null,
      ownerId: null,
      name: null,
      theme: null,
      ended: false,
      settings: { approval: key ? "open" : "ask", guestsCanAdd: true, guestsCanControl: !!key || this.isPair, votesReorder: true },
      members: {},
      pending: {},
      banned: [],
      playback: null,
      watch: null,
      queue: [],
      votes: {},
      skip: { trackId: null, voters: [] },
      pendingAdds: [],
      chat: [],
      hostGoneSince: null,
      emptySince: Date.now(),
    };
    await this.save();
    await this.scheduleAlarm();
    return json({ hostKey: this.room.hostKey });
  }

  preview() {
    const room = this.room;
    const host = room.members[room.hostId];
    const track = room.playback?.track;
    return {
      code: room.code,
      host: host?.name ?? null,
      listeners: Object.values(room.members).filter((m) => m.connected).length,
      approval: room.settings.approval,
      name: room.name ?? null,
      lastChat: room.chat.at(-1)?.at ?? 0,
      playing: track ? { title: track.title, artist: track.artist, thumbnail: track.thumbnail ?? null } : null,
      watching: room.watch ? { title: room.watch.media.title, poster: room.watch.media.poster ?? null, people: this.watchers().length } : null,
    };
  }

  async webSocketMessage(ws, data) {
    await this.load();
    if (!this.room || this.room.ended) {
      safeSend(ws, { t: "ended", reason: "over" });
      ws.close(4410, "ended");
      return;
    }
    let msg;
    try {
      msg = JSON.parse(typeof data === "string" ? data : new TextDecoder().decode(data));
    } catch {
      return this.error(ws, "bad_message", "Messages are JSON");
    }
    if (!msg || typeof msg.t !== "string") return this.error(ws, "bad_message", "Missing type");

    const attachment = ws.deserializeAttachment() ?? {};
    if (msg.t === "ping") {
      safeSend(ws, { t: "pong", c: num(msg.c), s: Date.now() });
      if (attachment.memberId) this.touch(attachment.memberId);
      return;
    }
    if (msg.t === "hello") return this.hello(ws, attachment, msg);

    const member = attachment.memberId ? this.room.members[attachment.memberId] : null;
    if (!member) return this.error(ws, "not_joined", "Say hello first");
    this.touch(member.id);

    const handler = this.handlers[msg.t];
    if (!handler) return this.error(ws, "unknown_type", `Unknown message ${msg.t}`);
    await handler.call(this, ws, member, msg);
  }

  async webSocketClose(ws) {
    await this.load();
    await this.dropSocket(ws);
  }

  async webSocketError(ws) {
    await this.load();
    await this.dropSocket(ws);
  }

  async dropSocket(ws) {
    const room = this.room;
    if (!room) return;
    const attachment = ws.deserializeAttachment() ?? {};
    if (attachment.pendingId && room.pending[attachment.pendingId]) {
      delete room.pending[attachment.pendingId];
      this.sendToManagers({ t: "request.cancel", id: attachment.pendingId });
      await this.save();
      return;
    }
    const member = attachment.memberId ? room.members[attachment.memberId] : null;
    if (!member) return;
    // Another socket of the same member (a quick reconnect) keeps them present.
    const watched = attachment.watching;
    if (watched) ws.serializeAttachment({ ...attachment, watching: null });
    const stillHere = this.socketsOf(member.id).some((other) => other !== ws);
    if (watched) {
      this.settleWatch(ws);
      if (stillHere) await this.save();
    }
    if (stillHere) return;
    member.connected = false;
    member.lastSeen = Date.now();
    if (member.id === room.hostId) room.hostGoneSince = Date.now();
    this.dropSkipVote(member.id);
    this.markEmptiness();
    await this.save();
    await this.scheduleAlarm();
    this.broadcastRoom();
  }

  async hello(ws, attachment, msg) {
    const room = this.room;
    if (attachment.memberId) return this.welcome(ws, room.members[attachment.memberId]);

    const name = cleanName(msg.name);
    const device = typeof msg.device === "string" ? msg.device.slice(0, 64) : "";
    const mode = MODES.includes(msg.mode) ? msg.mode : "phone";

    // Coming back: the token is the member's identity for the life of the session. In a group a phone that
    // lost its token is still the same member; a pair gives such a phone its seat back further down.
    const known = Object.values(room.members).find((m) => typeof msg.token === "string" && m.token === msg.token)
      ?? (!this.isPair && device.length >= 16 ? Object.values(room.members).find((m) => m.device === device) : null);
    if (known) {
      known.connected = true;
      known.lastSeen = Date.now();
      if (name) known.name = name;
      if (MODES.includes(msg.mode)) known.mode = msg.mode;
      if (msg.stay === true) known.stay = true;
      if (AVATAR_RE.test(msg.avatar)) known.avatar = msg.avatar;
      if (known.id === room.hostId) room.hostGoneSince = null;
      ws.serializeAttachment({ ...attachment, memberId: known.id });
      room.emptySince = null;
      this.takeOver(known);
      this.ensureHost();
      await this.save();
      await this.scheduleAlarm();
      this.welcome(ws, known);
      this.broadcastRoom(ws);
      return;
    }

    if (device && room.banned.includes(device)) {
      safeSend(ws, { t: "denied", reason: "blocked" });
      ws.close(4403, "blocked");
      return;
    }

    if (room.key && msg.key !== room.key) {
      safeSend(ws, { t: "denied", reason: "declined" });
      ws.close(4403, "declined");
      return;
    }

    const isCreator = typeof msg.hostKey === "string" && msg.hostKey === room.hostKey;
    // Only the two have a linked pair's key. One who comes back without a token or a device can't be told from a
    // third, and would find the own seat still taken.
    if (room.key && this.isFull(device)) this.freeSeat(name);
    if (!isCreator && this.isFull(device)) {
      safeSend(ws, { t: "denied", reason: "full" });
      ws.close(4409, "full");
      return;
    }

    const hostPresent = room.hostId && room.members[room.hostId]?.connected;
    const needsApproval = !isCreator && room.settings.approval === "ask" && room.hostId;
    if (needsApproval) {
      const id = randomId("p");
      room.pending[id] = { id, name: name || "Guest", device, mode, at: Date.now() };
      if (AVATAR_RE.test(msg.avatar)) room.pending[id].avatar = msg.avatar;
      ws.serializeAttachment({ ...attachment, pendingId: id });
      await this.save();
      safeSend(ws, { t: "waiting", host: room.members[room.hostId]?.name ?? null, hostPresent: !!hostPresent });
      this.sendToManagers({ t: "request", id, name: room.pending[id].name });
      const managers = [...new Set([room.hostId, room.ownerId])].map((m) => room.members[m]).filter(Boolean);
      if (!managers.some((m) => m.connected)) {
        await this.pushTo(managers, { type: "room_request", name: room.pending[id].name, text: "" }, "request");
      }
      return;
    }

    const member = this.addMember(name || "Guest", device, mode, msg.stay === true);
    if (AVATAR_RE.test(msg.avatar)) member.avatar = msg.avatar;
    if (isCreator || !room.hostId) {
      room.hostId = member.id;
      room.hostGoneSince = null;
    }
    if (isCreator) room.ownerId = member.id;
    this.takeOver(member);
    this.ensureHost();
    ws.serializeAttachment({ ...attachment, memberId: member.id });
    await this.save();
    await this.scheduleAlarm();
    this.welcome(ws, member);
    this.broadcastRoom(ws);
  }

  get hostGrace() {
    return this.room.key ? PAIR_GRACE_MS : HOST_GRACE_MS;
  }

  /** Someone walking into their pair's room after the other has gone leads it at once. */
  takeOver(member) {
    const room = this.room;
    if (!room.key || room.hostId === member.id) return;
    const host = room.members[room.hostId];
    if (host?.connected || (host && Date.now() - (room.hostGoneSince ?? 0) < PAIR_GRACE_MS)) return;
    room.hostId = member.id;
    room.hostGoneSince = null;
  }

  /** The host left for good or plays their own music: whoever is here to listen leads instead. */
  ensureHost() {
    const room = this.room;
    const host = room.members[room.hostId];
    const gone = !host || (!host.connected && room.hostGoneSince && Date.now() - room.hostGoneSince >= this.hostGrace);
    return gone || host?.mode === "away" ? this.promoteHost() : false;
  }

  /** Those who could lead the room now, whoever has been here longest first; a phone that plays goes before a remote. */
  successors() {
    const room = this.room;
    return Object.values(room.members)
      .filter((m) => m.connected && m.mode !== "away" && m.id !== room.hostId)
      .sort((a, b) => (a.mode === "remote") - (b.mode === "remote") || a.joinedAt - b.joinedAt);
  }

  /** Gives up the seat of whoever isn't here: of someone called [name] first, then of who has been away longest. */
  freeSeat(name) {
    const room = this.room;
    const [away] = Object.values(room.members).filter((m) => !m.connected)
      .sort((a, b) => (b.name === name) - (a.name === name) || a.lastSeen - b.lastSeen);
    if (!away) return;
    delete room.members[away.id];
    this.dropSkipVote(away.id);
    if (room.ownerId === away.id) room.ownerId = null;
    if (room.hostId === away.id) {
      room.hostId = null;
      this.promoteHost();
    }
  }

  addMember(name, device, mode, stay = false) {
    const room = this.room;
    const id = randomId("m");
    // The same phone coming back to a pair without its token takes over its old seat.
    const before = this.isPair && device ? Object.values(room.members).find((m) => m.device === device) : null;
    if (before) {
      delete room.members[before.id];
      if (room.hostId === before.id) {
        room.hostId = id;
        room.hostGoneSince = null;
      }
      for (const s of this.socketsOf(before.id)) {
        s.serializeAttachment({ memberId: null, pendingId: null });
        s.close(4403, "replaced");
      }
    }
    const member = { id, name, device, mode, token: randomToken(24), joinedAt: Date.now(), lastSeen: Date.now(), connected: true, stay };
    room.members[id] = member;
    room.emptySince = null;
    return member;
  }

  welcome(ws, member) {
    safeSend(ws, {
      t: "welcome",
      protocol: PROTOCOL,
      features: FEATURES,
      you: { id: member.id, token: member.token },
      room: this.snapshot(member),
      s: Date.now(),
    });
  }

  get handlers() {
    return {
      playback: this.onPlayback,
      queue: this.onQueue,
      add: this.onAdd,
      remove: this.onRemove,
      vote: this.onVote,
      skip: this.onSkip,
      control: this.onControl,
      react: this.onReact,
      chat: this.onChat,
      "chat.react": this.onChatReact,
      "chat.delete": this.onChatDelete,
      "chat.typing": this.onChatTyping,
      "chat.got": this.onChatGot,
      "chat.seen": this.onChatSeen,
      look: this.onLook,
      avatar: this.onAvatar,
      signal: this.onSignal,
      "watch.start": this.onWatchStart,
      "watch.control": this.onWatchControl,
      "watch.here": this.onWatchHere,
      "watch.stop": this.onWatchStop,
      "films.add": this.onFilmsAdd,
      "films.remove": this.onFilmsRemove,
      night: this.onNight,
      push: this.onPush,
      mode: this.onMode,
      rename: this.onRename,
      approve: this.onApprove,
      deny: this.onDeny,
      kick: this.onKick,
      host: this.onHost,
      settings: this.onSettings,
      leave: this.onLeave,
      end: this.onEnd,
    };
  }

  /** The host reports what is playing and where, as a position at a moment of server time. */
  async onPlayback(ws, member, msg) {
    if (!this.isHost(member)) return this.error(ws, "not_host", "Only the host sets playback");
    const room = this.room;
    const track = msg.track == null ? null : cleanTrack(msg.track);
    if (msg.track != null && !track) return this.error(ws, "bad_track", "That song can't be shared");
    const previous = room.playback;
    const previousId = previous?.track?.id ?? null;
    room.playback = {
      track,
      playing: !!msg.playing && !!track,
      buffering: !!msg.buffering,
      positionMs: Math.max(0, num(msg.positionMs)),
      at: num(msg.at) || Date.now(),
      rate: clamp(num(msg.rate) || 1, 0.25, 4),
    };
    let queueChanged = false;
    if ((track?.id ?? null) !== previousId) {
      room.skip = { trackId: track?.id ?? null, voters: [] };
      if (track) delete room.votes[track.id];
      this.broadcast({ t: "skip", skip: this.skipState() });
      // A pick that's already playing has arrived, whether or not it passed through Up Next.
      const before = room.pendingAdds.length;
      if (track) room.pendingAdds = room.pendingAdds.filter((p) => p.track.id !== track.id);
      queueChanged = room.pendingAdds.length !== before;
    }
    // A heartbeat (same song, same state, position where the last report said it would be)
    // is relayed but not stored: the stored anchor still predicts the position, and skipping
    // the write keeps storage use to real changes.
    const next = room.playback;
    const heartbeat = previous && !queueChanged &&
      previousId === (next.track?.id ?? null) &&
      previous.playing === next.playing &&
      previous.buffering === next.buffering &&
      previous.rate === next.rate &&
      Math.abs(expectedAt(previous, next.at) - next.positionMs) < 1500;
    if (!heartbeat) await this.save();
    this.broadcast({ t: "playback", playback: room.playback }, ws);
    if (queueChanged) this.broadcast({ t: "queue", queue: this.mergedQueue() });
  }

  /** The host's upcoming songs, in order, with who added each. */
  async onQueue(ws, member, msg) {
    if (!this.isHost(member)) return this.error(ws, "not_host", "Only the host sets the queue");
    const room = this.room;
    const items = Array.isArray(msg.items) ? msg.items.slice(0, MAX_QUEUE) : [];
    const seen = new Map();
    room.queue = [];
    for (const raw of items) {
      const track = cleanTrack(raw?.track);
      if (!track) continue;
      const n = (seen.get(track.id) ?? 0) + 1;
      seen.set(track.id, n);
      room.queue.push({ uid: `${track.id}#${n}`, track, addedBy: cleanPerson(raw.addedBy) });
    }
    // An add the host has now put in its player is acknowledged by appearing here.
    const now = Date.now();
    room.pendingAdds = room.pendingAdds.filter((p) => now - p.at < PENDING_ADD_TTL_MS && !seen.has(p.track.id));
    await this.save();
    this.broadcast({ t: "queue", queue: this.mergedQueue() });
  }

  async onAdd(ws, member, msg) {
    const room = this.room;
    if (!this.isHost(member) && !room.settings.guestsCanAdd) {
      return this.error(ws, "not_allowed", "The host has turned off adding songs");
    }
    if (!this.allow(member.id, "add", 30, 60_000)) return this.error(ws, "slow_down", "Too many songs at once");
    const track = cleanTrack(msg.track);
    if (!track || track.local) return this.error(ws, "bad_track", "That song can't be shared");
    const add = { uid: randomId("a"), track, addedBy: { id: member.id, name: member.name }, next: !!msg.next, at: Date.now() };
    room.pendingAdds.push(add);
    await this.save();
    this.sendToHost({ t: "add", uid: add.uid, track, addedBy: add.addedBy, next: add.next });
    safeSend(ws, { t: "added", track: { id: track.id, title: track.title }, next: add.next });
    this.broadcast({ t: "queue", queue: this.mergedQueue() });
  }

  async onRemove(ws, member, msg) {
    const room = this.room;
    const uid = String(msg.uid ?? "");
    const item = this.mergedQueue().find((q) => q.uid === uid);
    if (!item) return;
    const mine = item.addedBy?.id === member.id;
    if (!this.isHost(member) && !mine) return this.error(ws, "not_allowed", "Only the host or whoever added it can remove a song");
    const pending = room.pendingAdds.findIndex((p) => p.uid === uid);
    if (pending >= 0) room.pendingAdds.splice(pending, 1);
    await this.save();
    this.sendToHost({ t: "remove", uid, trackId: item.track.id, index: this.mergedQueue().findIndex((q) => q.uid === uid) });
    this.broadcast({ t: "queue", queue: this.mergedQueue() });
  }

  async onVote(ws, member, msg) {
    const room = this.room;
    const trackId = String(msg.trackId ?? "");
    if (!TRACK_ID_RE.test(trackId)) return;
    if (!this.allow(member.id, "vote", 40, 60_000)) return;
    const voters = new Set(room.votes[trackId] ?? []);
    if (msg.on === false) voters.delete(member.id);
    else voters.add(member.id);
    if (voters.size) room.votes[trackId] = [...voters];
    else delete room.votes[trackId];
    await this.save();
    this.broadcast({ t: "votes", votes: room.votes });
  }

  async onSkip(ws, member, msg) {
    const room = this.room;
    const current = room.playback?.track?.id;
    if (!current) return;
    if (this.isHost(member)) {
      // The host doesn't vote; the host skips.
      this.sendToHost({ t: "control", action: "next", from: { id: member.id, name: member.name } });
      return;
    }
    if (room.skip.trackId !== current) room.skip = { trackId: current, voters: [] };
    const voters = new Set(room.skip.voters);
    if (msg.on === false) voters.delete(member.id);
    else voters.add(member.id);
    room.skip.voters = [...voters];
    const state = this.skipState();
    if (state.voters.length >= state.needed) {
      room.skip = { trackId: current, voters: [] };
      this.sendToHost({ t: "control", action: "next", from: null, reason: "vote" });
      this.broadcast({ t: "skip", skip: this.skipState(), passed: true });
    } else {
      this.broadcast({ t: "skip", skip: state });
    }
    await this.save();
  }

  async onControl(ws, member, msg) {
    const room = this.room;
    const actions = ["play", "pause", "seek", "next", "prev"];
    if (!actions.includes(msg.action)) return this.error(ws, "bad_control", "Unknown control");
    if (this.isHost(member)) return;
    if (!room.settings.guestsCanControl) return this.error(ws, "not_allowed", "Only the host controls playback");
    if (!this.allow(member.id, "control", 20, 10_000)) return;
    this.sendToHost({
      t: "control",
      action: msg.action,
      positionMs: msg.action === "seek" ? Math.max(0, num(msg.positionMs)) : undefined,
      from: { id: member.id, name: member.name },
    });
  }

  async onReact(ws, member, msg) {
    if (!REACTIONS.includes(msg.emoji)) return;
    if (!this.allow(member.id, "react", 8, 4_000)) return;
    this.broadcast({ t: "react", emoji: msg.emoji, from: { id: member.id, name: member.name }, at: Date.now() });
  }

  async onChat(ws, member, msg) {
    const room = this.room;
    const kind = CHAT_KINDS.includes(msg.kind) ? msg.kind : "text";
    const track = kind === "song" ? cleanTrack(msg.track) : null;
    if (kind === "song" && (!track || track.local)) return this.error(ws, "bad_track", "That song can't be shared");
    // Line breaks are part of a message; other control characters aren't.
    const text = typeof msg.text === "string" ? msg.text.replace(/[\u0000-\u0009\u000b-\u001f\u007f]/g, "").trim().slice(0, 500) : "";
    if (!text && !track) return;
    const key = typeof msg.key === "string" ? msg.key.slice(0, 40) : null;
    // Sent again after a lost connection, it is the same message.
    const known = key && room.chat.find((m) => m.key === key && m.from.id === member.id);
    if (known) return safeSend(ws, { t: "chat", message: known });
    if (!this.allow(member.id, "chat", 12, 10_000)) {
      safeSend(ws, { t: "chat.refused", key });
      return this.error(ws, "slow_down", "You're sending messages too fast");
    }
    const reply = msg.replyTo && typeof msg.replyTo === "object"
      ? { id: String(msg.replyTo.id ?? "").slice(0, 40), name: cleanName(msg.replyTo.name) ?? "", text: String(msg.replyTo.text ?? "").slice(0, 140) }
      : null;
    const message = { id: randomId("c"), from: { id: member.id, name: member.name }, text, at: Date.now(), replyTo: reply };
    if (key) message.key = key;
    if (kind !== "text") message.kind = kind;
    if (track) message.track = track;
    // Found by listening with the scanner, not picked from a list.
    if (track && msg.scan === true) message.scan = true;
    room.chat.push(message);
    if (room.chat.length > MAX_CHAT) room.chat.splice(0, room.chat.length - MAX_CHAT);
    await this.save();
    this.broadcast({ t: "chat", message });
    const absent = Object.values(room.members).filter((m) => !m.connected);
    await this.pushTo(absent, { type: "room_message", name: member.name, kind, text: (text || track.title).slice(0, 300), at: String(message.at) }, "message");
  }

  /** One reaction each; the same again, or none, takes it back. */
  async onChatReact(ws, member, msg) {
    const message = this.room.chat.find((m) => m.id === msg.id);
    if (!message || message.deleted || !this.allow(member.id, "chat.react", 20, 10_000)) return;
    const reactions = { ...(message.reactions ?? {}) };
    if (typeof msg.emoji === "string" && EMOJI_RE.test(msg.emoji)) reactions[member.id] = msg.emoji;
    else delete reactions[member.id];
    if (Object.keys(reactions).length) message.reactions = reactions;
    else delete message.reactions;
    await this.save();
    this.broadcast({ t: "chat.update", message });
  }

  /** Whoever wrote it, or who runs the room. What it said is gone from the server too. */
  async onChatDelete(ws, member, msg) {
    const room = this.room;
    const at = room.chat.findIndex((m) => m.id === msg.id);
    const message = room.chat[at];
    if (!message || (message.from.id !== member.id && !this.manages(member))) return;
    room.chat[at] = { id: message.id, key: message.key, from: message.from, at: message.at, text: "", deleted: true };
    // Answers quote what they answer.
    const quoting = room.chat.filter((m) => m.replyTo?.id === message.id);
    for (const answer of quoting) answer.replyTo = { ...answer.replyTo, text: "" };
    await this.save();
    for (const changed of [room.chat[at], ...quoting]) this.broadcast({ t: "chat.update", message: changed });
  }

  async onChatGot(ws, member, msg) {
    await this.mark(member, { got: msg.at });
  }

  async onChatSeen(ws, member, msg) {
    await this.mark(member, { got: msg.at, seen: msg.at });
  }

  /** How far [member] has received and read the chat: the time of the last message, never backwards or past it. */
  async mark(member, marks) {
    const newest = this.room.chat.at(-1)?.at ?? 0;
    let changed = false;
    for (const [name, at] of Object.entries(marks)) {
      const upTo = Math.min(Number(at) || 0, newest);
      if (!(upTo > (member[name] ?? 0))) continue;
      member[name] = upTo;
      changed = true;
    }
    if (!changed || !this.allow(member.id, "mark", 60, 60_000)) return;
    await this.save();
    this.broadcast({ t: "chat.mark", id: member.id, got: member.got ?? 0, seen: member.seen ?? 0 });
  }

  async onChatTyping(ws, member) {
    if (!this.allow(member.id, "typing", 6, 10_000)) return;
    this.broadcast({ t: "chat.typing", from: { id: member.id, name: member.name } }, ws);
  }

  /** What the room is called and how it looks, the same for everyone. */
  async onLook(ws, member, msg) {
    const room = this.room;
    if (!this.allow(member.id, "look", 20, 60_000)) return;
    if (msg.name === null) room.name = null;
    else if (typeof msg.name === "string") room.name = cleanName(msg.name, 30) ?? room.name;
    if (msg.theme === null) room.theme = null;
    else if (typeof msg.theme === "string" && THEME_RE.test(msg.theme)) room.theme = msg.theme;
    await this.save();
    this.broadcastRoom();
  }

  async onAvatar(ws, member, msg) {
    if (!this.allow(member.id, "look", 20, 60_000)) return;
    if (msg.avatar === null) delete member.avatar;
    else if (AVATAR_RE.test(msg.avatar)) member.avatar = msg.avatar;
    else return;
    await this.save();
    this.broadcastRoom();
  }

  /** Something one phone tells another so the two can connect directly. Passed on, never kept. */
  async onSignal(ws, member, msg) {
    if (!this.allow(member.id, "signal", 60, 60_000)) return this.error(ws, "slow_down", "Too much at once");
    const target = this.room.members[msg.to];
    if (!target || target.id === member.id || msg.data == null) return;
    if (JSON.stringify(msg.data).length > MAX_SIGNAL) return this.error(ws, "bad_message", "Too long");
    if (!target.connected) return this.error(ws, "not_here", "They aren't in the room");
    for (const other of this.socketsOf(target.id)) safeSend(other, { t: "signal", from: { id: member.id, name: member.name }, data: msg.data });
  }

  /** Those with the film open now, one entry each. */
  watchers(except) {
    const people = new Map();
    for (const ws of this.ctx.getWebSockets()) {
      const { memberId, watching } = ws.deserializeAttachment() ?? {};
      const member = ws !== except && watching && this.room.members[memberId];
      if (member) people.set(member.id, { id: member.id, name: member.name, buffering: !!watching.buffering, at: watching.at });
    }
    return [...people.values()].sort((a, b) => a.at - b.at).map(({ at, ...person }) => person);
  }

  canDriveWatch(member) {
    const { watch } = this.room;
    return watch?.hostId === member.id || watch?.startedBy === member.id || this.manages(member) || this.room.settings.guestsCanControl;
  }

  tellWatch() {
    this.broadcast({ t: "watch", watch: this.room.watch, s: Date.now() });
  }

  /**
   * After someone opened or closed the film: who is there, and who leads it. Whoever put it on leads while
   * they are watching. With nobody left it waits where it was, to go on another day.
   */
  settleWatch(except) {
    const { watch } = this.room;
    if (!watch) return;
    const people = this.watchers(except);
    const host = people.find((p) => p.id === watch.startedBy) ?? people.find((p) => p.id === watch.hostId) ?? people[0];
    const now = Date.now();
    let changed = false;
    if (host && host.id !== watch.hostId) {
      watch.hostId = host.id;
      changed = true;
    }
    if (!people.length && watch.playing) {
      Object.assign(watch, { positionMs: watchPosition(watch, now), at: now, playing: false, seq: watch.seq + 1 });
      changed = true;
    }
    this.broadcast({ t: "watch.people", people }, except);
    if (changed) this.tellWatch();
  }

  async onWatchStart(ws, member, msg) {
    const room = this.room;
    const media = cleanMedia(msg.media);
    if (!media) return this.error(ws, "bad_media", "That can't be watched together");
    if (room.watch && this.watchers().some((p) => p.id !== member.id) && !this.canDriveWatch(member)) return this.error(ws, "not_allowed", "Someone else is already showing something");
    if (!this.allow(member.id, "watch.start", 12, 60_000)) return this.error(ws, "slow_down", "Too many at once");
    const fresh = !room.watch;
    const leader = room.watch?.startedBy;
    room.watch = startWatch(media, member, msg.positionMs, Date.now());
    // The next episode, put on by someone else, leaves the lead where it was.
    if (leader && room.members[leader] && this.watchers().some((p) => p.id === leader)) Object.assign(room.watch, { startedBy: leader, hostId: leader });
    await this.save();
    this.tellWatch();
    if (!fresh) return;
    const absent = Object.values(room.members).filter((m) => !m.connected);
    await this.pushTo(absent, { type: "room_message", name: member.name, kind: "watch", text: `🎬 ${media.title}` }, "message");
  }

  async onWatchControl(ws, member, msg) {
    const room = this.room;
    if (!room.watch) return;
    if (!this.canDriveWatch(member)) return this.error(ws, "not_allowed", "Only the host controls the film");
    if (!this.allow(member.id, "watch.control", 30, 10_000)) return;
    const next = controlWatch(room.watch, msg, Date.now());
    if (!next) return this.error(ws, "bad_control", "Unknown control");
    room.watch = next;
    await this.save();
    this.broadcast({ t: "watch", watch: room.watch, s: Date.now(), by: { id: member.id, name: member.name }, action: msg.action });
  }

  /** This phone opened the film, closed it, or is waiting for it to load. */
  async onWatchHere(ws, member, msg) {
    if (!this.allow(member.id, "watch.here", 60, 60_000)) return;
    const attachment = ws.deserializeAttachment() ?? {};
    const on = msg.on !== false;
    ws.serializeAttachment({ ...attachment, watching: on ? { buffering: !!msg.buffering, at: attachment.watching?.at ?? Date.now() } : null });
    this.settleWatch();
    await this.save();
  }

  async onWatchStop(ws, member) {
    const room = this.room;
    if (!room.watch) return;
    if (!this.canDriveWatch(member)) return this.error(ws, "not_allowed", "Only the host can stop the film");
    room.watch = null;
    await this.save();
    this.tellWatch();
  }

  /** Where to reach this phone while it isn't connected. */
  async onPush(ws, member, msg) {
    const token = typeof msg.token === "string" ? msg.token.slice(0, 4096) : "";
    if ((member.push ?? "") === token) return;
    if (token) member.push = token;
    else delete member.push;
    await this.save();
  }

  /** The list of films the room means to watch. Anyone adds to it; the newest comes first. */
  async onFilmsAdd(ws, member, msg) {
    const room = this.room;
    const media = cleanMedia(msg.media);
    if (!media) return this.error(ws, "bad_media", "That can't be put on the list");
    if (!this.allow(member.id, "films", 40, 60_000)) return this.error(ws, "slow_down", "Too many at once");
    const others = (room.films ?? []).filter((f) => !sameMedia(f.media, media));
    if (others.length >= MAX_FILMS) return this.error(ws, "full", "The list is full");
    room.films = [{ media, by: { id: member.id, name: member.name }, at: Date.now() }, ...others];
    await this.save();
    this.broadcast({ t: "films", films: room.films });
  }

  async onFilmsRemove(ws, member, msg) {
    const room = this.room;
    const media = cleanMedia({ title: "-", ...msg.media });
    if (!media || !this.allow(member.id, "films", 40, 60_000)) return;
    room.films = (room.films ?? []).filter((f) => !sameMedia(f.media, media));
    await this.save();
    this.broadcast({ t: "films", films: room.films });
  }

  /** When the room meets for a film. Everyone who isn't there then is told so. */
  async onNight(ws, member, msg) {
    const room = this.room;
    if (!this.allow(member.id, "look", 20, 60_000)) return this.error(ws, "slow_down", "Too many at once");
    if (msg.at === null) room.night = null;
    else {
      const at = Number(msg.at);
      const now = Date.now();
      if (!Number.isFinite(at) || at < now - 60_000 || at > now + NIGHT_AHEAD_MS) return this.error(ws, "bad_time", "That time can't be planned");
      room.night = { at: Math.round(at), media: cleanMedia(msg.media), by: { id: member.id, name: member.name } };
    }
    await this.save();
    this.broadcast({ t: "night", night: room.night });
    await this.scheduleAlarm();
  }

  /** Rings when it begins, and is gone some hours later. True when something changed. */
  async nightFalls(now) {
    const room = this.room;
    const { night } = room;
    if (!night || now < night.at) return false;
    if (now >= night.at + NIGHT_OVER_MS) {
      room.night = null;
      this.broadcast({ t: "night", night: null });
      return true;
    }
    if (night.told) return false;
    night.told = true;
    const words = `🍿 ${night.media?.title ?? "Movie night"}`;
    await this.pushTo(Object.values(room.members).filter((m) => !m.connected), { type: "room_message", name: night.by.name, kind: "watch", text: words }, "message");
    this.broadcast({ t: "night", night });
    return true;
  }

  async pushTo(members, data, topic) {
    const room = this.room;
    const reachable = members.filter((m) => m.push);
    if (!reachable.length) return;
    const full = { at: String(Date.now()), ...data, code: room.code, room: room.name ?? "" };
    const results = await Promise.all(reachable.map((m) => push(this.env, m.push, full, { urgent: true, topic })));
    const gone = reachable.filter((_, i) => results[i] === "gone");
    for (const member of gone) delete member.push;
    if (gone.length) await this.save();
  }

  async onMode(ws, member, msg) {
    if (!MODES.includes(msg.mode)) return;
    member.mode = msg.mode;
    if (msg.mode === "away") {
      this.dropSkipVote(member.id);
      // Nobody left to lead it: the music waits where it was.
      if (this.isHost(member) && !this.successors().length && this.room.playback?.playing) {
        const now = Date.now();
        this.room.playback = { ...this.room.playback, playing: false, buffering: false, positionMs: expectedAt(this.room.playback, now), at: now };
        this.broadcast({ t: "playback", playback: this.room.playback });
      }
    }
    this.ensureHost();
    await this.save();
    this.broadcastRoom();
  }

  async onRename(ws, member, msg) {
    const name = cleanName(msg.name);
    if (!name) return;
    member.name = name;
    await this.save();
    this.broadcastRoom();
  }

  async onApprove(ws, member, msg) {
    if (!this.manages(member)) return;
    const room = this.room;
    const request = room.pending[msg.id];
    if (!request) return;
    delete room.pending[msg.id];
    const sockets = this.ctx.getWebSockets().filter((s) => s.deserializeAttachment()?.pendingId === request.id);
    if (!sockets.length) {
      await this.save();
      this.broadcastRoom();
      return;
    }
    // Two people may have asked at once: the room can have filled up since this one did.
    if (this.isFull(request.device)) {
      for (const s of sockets) {
        s.serializeAttachment({ ...(s.deserializeAttachment() ?? {}), pendingId: null });
        safeSend(s, { t: "denied", reason: "full" });
        s.close(4409, "full");
      }
      await this.save();
      this.broadcastRoom();
      return;
    }
    const joined = this.addMember(request.name, request.device, request.mode);
    if (request.avatar) joined.avatar = request.avatar;
    for (const s of sockets) {
      s.serializeAttachment({ ...(s.deserializeAttachment() ?? {}), pendingId: null, memberId: joined.id });
      this.welcome(s, joined);
    }
    await this.save();
    this.broadcastRoom();
  }

  async onDeny(ws, member, msg) {
    if (!this.manages(member)) return;
    const room = this.room;
    const request = room.pending[msg.id];
    if (!request) return;
    delete room.pending[msg.id];
    if (msg.block && request.device) room.banned.push(request.device);
    await this.save();
    for (const s of this.ctx.getWebSockets()) {
      if (s.deserializeAttachment()?.pendingId === request.id) {
        safeSend(s, { t: "denied", reason: msg.block ? "blocked" : "declined" });
        s.close(4403, "declined");
      }
    }
    this.broadcastRoom();
  }

  async onKick(ws, member, msg) {
    if (!this.manages(member)) return;
    const room = this.room;
    const target = room.members[msg.id];
    if (!target || target.id === member.id) return;
    delete room.members[target.id];
    if (target.id === room.hostId) this.promoteHost();
    if (msg.block && target.device) room.banned.push(target.device);
    this.dropSkipVote(target.id);
    await this.save();
    for (const s of this.socketsOf(target.id)) {
      safeSend(s, { t: "removed", blocked: !!msg.block });
      s.close(4403, "removed");
    }
    this.broadcastRoom();
  }

  async onHost(ws, member, msg) {
    if (!this.manages(member)) return;
    const target = this.room.members[msg.id];
    if (!target || !target.connected || target.mode === "away") return;
    this.room.hostId = target.id;
    this.room.hostGoneSince = null;
    await this.save();
    this.broadcastRoom();
  }

  async onSettings(ws, member, msg) {
    if (!this.manages(member)) return;
    const settings = this.room.settings;
    if (APPROVALS.includes(msg.approval)) settings.approval = msg.approval;
    for (const key of ["guestsCanAdd", "guestsCanControl", "votesReorder"]) {
      if (typeof msg[key] === "boolean") settings[key] = msg[key];
    }
    // Opening the door lets in everyone who was waiting at it.
    if (settings.approval === "open") {
      for (const id of Object.keys(this.room.pending)) await this.onApprove(ws, member, { id });
    }
    await this.save();
    this.broadcastRoom();
  }

  async onLeave(ws, member) {
    const room = this.room;
    delete room.members[member.id];
    this.dropSkipVote(member.id);
    if (room.ownerId === member.id) room.ownerId = null;
    if (room.hostId === member.id) {
      room.hostId = null;
      this.promoteHost();
    }
    room.ownerId ??= room.hostId;
    this.markEmptiness();
    ws.serializeAttachment({ memberId: null, pendingId: null });
    this.settleWatch();
    await this.save();
    await this.scheduleAlarm();
    safeSend(ws, { t: "left" });
    ws.close(1000, "left");
    this.broadcastRoom();
  }

  async onEnd(ws, member) {
    if (!this.manages(member)) return;
    this.room.ended = true;
    this.room.playback = null;
    this.room.watch = null;
    await this.save();
    this.broadcast({ t: "ended", reason: "host" });
    for (const s of this.ctx.getWebSockets()) s.close(1000, "ended");
    await this.ctx.storage.setAlarm(Date.now() + 60_000);
  }

  async alarm() {
    await this.load();
    const room = this.room;
    if (!room) return;
    const now = Date.now();
    if (room.ended || (room.emptySince && now - room.emptySince >= this.emptyFor)) {
      await this.ctx.storage.deleteAll();
      this.room = null;
      return;
    }
    let changed = false;
    for (const member of Object.values(room.members)) {
      if (!member.connected && now - member.lastSeen >= forgetAfter(member) && member.id !== room.hostId) {
        delete room.members[member.id];
        changed = true;
      }
    }
    if (this.ensureHost()) changed = true;
    if (await this.nightFalls(now)) await this.save();
    if (changed) {
      await this.save();
      this.broadcastRoom();
    }
    await this.scheduleAlarm();
  }

  async scheduleAlarm() {
    const room = this.room;
    if (!room) return;
    const times = [];
    if (room.ended) times.push(Date.now() + 60_000);
    if (room.emptySince) times.push(room.emptySince + this.emptyFor);
    // Only what the alarm can act on, or it would ring every second for as long as the room is empty.
    if (room.hostGoneSince && this.successors().length) times.push(room.hostGoneSince + this.hostGrace);
    for (const m of Object.values(room.members)) if (!m.connected && m.id !== room.hostId) times.push(m.lastSeen + forgetAfter(m));
    if (room.night) times.push(room.night.told ? room.night.at + NIGHT_OVER_MS : room.night.at);
    if (!times.length) return;
    await this.ctx.storage.setAlarm(Math.max(Date.now() + 1_000, Math.min(...times)));
  }

  /** Hands the room to whoever has been here longest, so the music outlives the host leaving. */
  promoteHost() {
    const room = this.room;
    const next = this.successors()[0];
    if (!next) return false;
    const previous = room.members[room.hostId];
    room.hostId = next.id;
    room.hostGoneSince = null;
    this.broadcast({ t: "notice", kind: "host_changed", name: next.name, previous: previous?.name ?? null });
    return true;
  }

  /** How long the room is kept with nobody in it: while it is on someone's list, or has plans, a month. */
  get emptyFor() {
    const { members, films, night } = this.room;
    return films?.length || night || Object.values(members).some((m) => m.stay) ? STAY_MS : EMPTY_ROOM_TTL_MS;
  }

  markEmptiness() {
    const room = this.room;
    const anyone = Object.values(room.members).some((m) => m.connected);
    room.emptySince = anyone ? null : room.emptySince ?? Date.now();
  }

  snapshot(forMember) {
    const room = this.room;
    return {
      code: room.code,
      hostId: room.hostId,
      ownerId: room.ownerId ?? null,
      name: room.name ?? null,
      theme: room.theme ?? null,
      settings: room.settings,
      members: Object.values(room.members)
        .sort((a, b) => a.joinedAt - b.joinedAt)
        .map((m) => ({ id: m.id, name: m.name, mode: m.mode, connected: m.connected, joinedAt: m.joinedAt, avatar: m.avatar, got: m.got, seen: m.seen })),
      playback: room.playback,
      watch: room.watch ?? null,
      watchPeople: this.watchers(),
      films: room.films ?? [],
      night: room.night ?? null,
      queue: this.mergedQueue(),
      votes: room.votes,
      skip: this.skipState(),
      chat: room.chat,
      requests: forMember && this.manages(forMember) ? Object.values(room.pending).map((p) => ({ id: p.id, name: p.name })) : [],
    };
  }

  /** The host's queue with guests' adds already in place while the host catches up. */
  mergedQueue() {
    const room = this.room;
    const now = Date.now();
    const pending = room.pendingAdds.filter((p) => now - p.at < PENDING_ADD_TTL_MS);
    const next = pending.filter((p) => p.next).reverse();
    const later = pending.filter((p) => !p.next);
    const view = (p) => ({ uid: p.uid, track: p.track, addedBy: p.addedBy, pending: true });
    return [...next.map(view), ...room.queue, ...later.map(view)];
  }

  skipState() {
    const room = this.room;
    const connected = Object.values(room.members).filter((m) => m.connected && m.mode !== "away").length;
    return {
      trackId: room.skip.trackId,
      voters: room.skip.voters,
      // The host never votes, so in a pair the partner's vote has to be enough.
      needed: this.isPair ? 1 : Math.max(2, Math.ceil(connected / 2)),
    };
  }

  dropSkipVote(memberId) {
    const skip = this.room.skip;
    skip.voters = skip.voters.filter((id) => id !== memberId);
  }

  broadcastRoom(except) {
    const room = this.room;
    for (const ws of this.ctx.getWebSockets()) {
      if (ws === except) continue;
      const memberId = ws.deserializeAttachment()?.memberId;
      const member = memberId ? room.members[memberId] : null;
      if (!member) continue;
      safeSend(ws, {
        t: "room",
        hostId: room.hostId,
        ownerId: room.ownerId ?? null,
        name: room.name ?? null,
        theme: room.theme ?? null,
        settings: room.settings,
        members: this.snapshot(member).members,
        requests: this.manages(member) ? Object.values(room.pending).map((p) => ({ id: p.id, name: p.name })) : [],
        skip: this.skipState(),
      });
    }
  }

  broadcast(message, except) {
    const text = JSON.stringify(message);
    for (const ws of this.ctx.getWebSockets()) {
      if (ws === except) continue;
      if (!ws.deserializeAttachment()?.memberId) continue;
      try {
        ws.send(text);
      } catch {}
    }
  }

  sendToHost(message) {
    const hostId = this.room.hostId;
    if (!hostId) return;
    for (const ws of this.socketsOf(hostId)) safeSend(ws, message);
  }

  sendToManagers(message) {
    for (const id of new Set([this.room.hostId, this.room.ownerId])) if (id) for (const ws of this.socketsOf(id)) safeSend(ws, message);
  }

  socketsOf(memberId) {
    return this.ctx.getWebSockets().filter((ws) => ws.deserializeAttachment()?.memberId === memberId);
  }

  isHost(member) {
    return member.id === this.room.hostId;
  }

  /** Who runs the room: its host, and whoever made it even while someone else's phone leads the music. */
  manages(member) {
    return this.isHost(member) || member.id === this.room.ownerId;
  }

  touch(memberId) {
    const member = this.room.members[memberId];
    if (member) member.lastSeen = Date.now();
  }

  allow(memberId, kind, limit, windowMs) {
    const key = `${memberId}:${kind}`;
    const now = Date.now();
    const bucket = (this.buckets.get(key) ?? []).filter((t) => now - t < windowMs);
    if (bucket.length >= limit) {
      this.buckets.set(key, bucket);
      return false;
    }
    bucket.push(now);
    this.buckets.set(key, bucket);
    return true;
  }

  error(ws, code, message) {
    safeSend(ws, { t: "error", code, message });
  }
}

function cleanTrack(raw) {
  if (!raw || typeof raw !== "object") return null;
  const id = String(raw.id ?? "");
  if (!TRACK_ID_RE.test(id)) return null;
  const title = String(raw.title ?? "").trim().slice(0, 200);
  if (!title) return null;
  const track = {
    id,
    title,
    artist: String(raw.artist ?? "").trim().slice(0, 200),
    durationMs: Math.max(0, Math.min(num(raw.durationMs), 24 * 3600_000)),
  };
  if (raw.album) track.album = String(raw.album).trim().slice(0, 200);
  if (typeof raw.thumbnail === "string" && IMAGE_RE.test(raw.thumbnail)) track.thumbnail = raw.thumbnail;
  if (raw.artistId) track.artistId = String(raw.artistId).slice(0, 64);
  if (raw.explicit) track.explicit = true;
  if (raw.local) track.local = true;
  return track;
}

function cleanPerson(raw) {
  if (!raw || typeof raw !== "object") return null;
  const name = cleanName(raw.name);
  if (!name) return null;
  return { id: String(raw.id ?? "").slice(0, 40) || null, name };
}

const forgetAfter = (member) => (member.stay ? STAY_MS : MEMBER_FORGET_MS);

function cleanName(raw, max = 24) {
  if (typeof raw !== "string") return null;
  const name = raw.replace(/[\u0000-\u001f\u007f]/g, "").trim().slice(0, max);
  return name || null;
}

/** Where [playback] puts the song at server time [at]. */
function expectedAt(playback, at) {
  if (!playback.playing || playback.buffering) return playback.positionMs;
  return playback.positionMs + Math.max(0, at - playback.at) * (playback.rate || 1);
}

function num(value) {
  const n = Number(value);
  return Number.isFinite(n) ? n : 0;
}

function clamp(value, min, max) {
  return Math.min(max, Math.max(min, value));
}

function safeSend(ws, message) {
  try {
    ws.send(JSON.stringify(message));
  } catch {}
}

function randomCode() {
  const bytes = crypto.getRandomValues(new Uint8Array(CODE_LENGTH));
  return [...bytes].map((b) => CODE_ALPHABET[b % CODE_ALPHABET.length]).join("");
}

function randomToken(bytes) {
  return [...crypto.getRandomValues(new Uint8Array(bytes))].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function randomId(prefix) {
  return `${prefix}_${randomToken(5)}`;
}

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
  "Access-Control-Allow-Headers": "Authorization, Content-Type",
};

class HttpError extends Error {
  constructor(status, code, message) {
    super(message ?? code);
    this.status = status;
    this.code = code;
  }
}

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", ...CORS },
  });
}

function html(body, status = 200) {
  return new Response(body, { status, headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-cache" } });
}
