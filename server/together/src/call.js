import { DurableObject } from "cloudflare:workers";

/**
 * Voice and video calls between the two phones of a linked pair: who rings whom, and the few messages two
 * phones need to find each other. The sound and the picture never come here; they go from phone to phone,
 * or through a TURN relay, encrypted by the phones.
 *
 * One object per pair, apart from the pair's chat (pair.js) and its listening room (index.js), so nothing
 * that happens to a call can touch either. It holds at most one call. PROTOCOL.md, "Calls", has the messages.
 *
 * SDP, ICE candidates and TURN passwords are never logged, and never written to storage.
 */

const PAIR_RE = /^[0-9a-f]{32}$/;
const CALL_RE = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;
const CANDIDATE_RE = /^candidate:[\x20-\x7e]{1,1000}$/;
const ICE_URL_RE = /^(stun|stuns|turn|turns):[A-Za-z0-9.\-:[\]]{1,255}(\?transport=(udp|tcp))?$/;

const TURN_KEY_URL = "https://rtc.live.cloudflare.com";
/** Whoever answered waits for the relay's password this long at most. */
const RELAY_MS = 2_000;

/** How long a phone rings. */
const RING_MS = 45_000;
/** From "accept" to the first sound. */
const SETUP_MS = 45_000;
/** A caller whose phone vanished stops ringing the other one this soon. */
const RING_GONE_MS = 12_000;
/** A phone in a call may lose the server this long: the call itself does not pass through it. */
const LOST_MS = 90_000;
/** How long the two may spend finding each other again. */
const RECONNECT_MS = 90_000;
/** While a call is on, the object looks this often for a phone that went away without saying so. */
const CHECK_MS = 60_000;
/** Phones say "ping" every 20 s. */
const SILENT_MS = 70_000;

const MAX_FRAME = 96_000;
const MAX_SDP = 80_000;
const MAX_CANDIDATES = 40;
/** What is kept for a phone between two connections, in memory only. */
const MAX_WAITING = 80;
const KEEP_CALLS = 200;
const INVITES_A_MINUTE = 6;
const FRAMES_IN_10_S = 150;

const RINGING = ["inviting", "ringing"];
const TALKING = ["accepted", "connected", "reconnecting"];
const FAILURES = ["no_connection", "lost", "media", "permission"];

const CLOSE_REPLACED = 4408;
const CLOSE_UNLINKED = 4410;

const random = (n) => [...crypto.getRandomValues(new Uint8Array(n))].map((b) => b.toString(16).padStart(2, "0")).join("");
const num = (value, fallback) => (Number(value) > 0 ? Number(value) : fallback);
const list = (value) => String(value ?? "").split(",").map((s) => s.trim()).filter((s) => ICE_URL_RE.test(s));

/** Compares without saying, by how long it takes, how much of [a] was right. */
function same(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let different = 0;
  for (let i = 0; i < a.length; i++) different |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return different === 0;
}

/**
 * The servers two phones find each other with. A TURN password is made for this one answer and stops working by
 * itself, so none is ever kept in the app. It comes from Cloudflare's relay with TURN_KEY_ID and TURN_KEY_API_TOKEN,
 * or is made for an own coturn (`use-auth-secret`) with TURN_SECRET. Without either there is only STUN.
 */
export async function iceServers(env, now = Date.now()) {
  const servers = [];
  const stun = list(env.STUN_URLS).filter((url) => url.startsWith("stun"));
  if (stun.length) servers.push({ urls: stun });
  const turn = list(env.TURN_URLS).filter((url) => url.startsWith("turn"));
  const ttl = Math.min(86_400, Math.max(300, num(env.TURN_TTL_SECONDS, 7_200)));
  const hired = env.TURN_KEY_ID && env.TURN_KEY_API_TOKEN ? await cloudflareRelay(env, ttl) : null;
  if (hired) servers.push(hired);
  else if (turn.length && env.TURN_SECRET) {
    const username = `${Math.floor(now / 1000) + ttl}:${random(6)}`;
    const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(env.TURN_SECRET), { name: "HMAC", hash: "SHA-1" }, false, ["sign"]);
    const signed = new Uint8Array(await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(username)));
    servers.push({ urls: turn, username, credential: btoa(String.fromCharCode(...signed)) });
  }
  return { servers, relay: servers.some((s) => s.credential), policy: env.CALL_ICE_POLICY === "relay" ? "relay" : "all", ttl };
}

/** Cloudflare's relay with a password for one phone, or null when it can't be had soon: the call then goes on without. */
async function cloudflareRelay(env, ttl) {
  try {
    const res = await fetch(`${env.TURN_KEY_URL || TURN_KEY_URL}/v1/turn/keys/${env.TURN_KEY_ID}/credentials/generate-ice-servers`, {
      method: "POST",
      headers: { Authorization: `Bearer ${env.TURN_KEY_API_TOKEN}`, "Content-Type": "application/json" },
      body: JSON.stringify({ ttl }),
      signal: AbortSignal.timeout(RELAY_MS),
    });
    if (!res.ok) throw new Error(String(res.status));
    const { username, credential, urls } = (await res.json()).iceServers.find((s) => s.credential);
    const relays = [urls].flat().filter((url) => ICE_URL_RE.test(url) && url.startsWith("turn"));
    if (!relays.length || !username) throw new Error("no address");
    return { urls: relays, username, credential };
  } catch (error) {
    console.error("no relay:", error.name === "TimeoutError" ? "too slow" : error.message);
    return null;
  }
}

/** /v1/pairs/call/socket and /v1/pairs/calls. Answers a Response, or null when the path is neither. */
export async function callRoute(request, env, path) {
  const socket = path === "/v1/pairs/call/socket";
  if (request.method !== "GET" || (!socket && path !== "/v1/pairs/calls")) return null;
  const [id, secret] = (request.headers.get("Authorization") ?? "").replace(/^Bearer /, "").split(".");
  if (!PAIR_RE.test(id) || !secret) return Response.json({ error: "unauthorized" }, { status: 401 });
  const side = await env.PAIRS.get(env.PAIRS.idFromName(id)).callSide(secret, id);
  if (!side) return Response.json({ error: "unauthorized" }, { status: 401 });
  const room = env.CALLS.get(env.CALLS.idFromName(id));
  if (!socket) return Response.json({ calls: await room.history(side) });
  if (request.headers.get("Upgrade") !== "websocket") return Response.json({ error: "upgrade_required" }, { status: 426 });
  // Only this Worker can reach the object, so what it says about who is calling is trusted there.
  return room.fetch("https://call/socket", { headers: { Upgrade: "websocket", "X-Side": side, "X-Pair": id } });
}

export class CallRoom extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    // Answered without waking the object: a phone that only waits for a call costs nothing.
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
    /** Offers, answers and candidates for a phone that is between two connections. */
    this.waiting = new Map();
    this.bursts = new Map();
  }

  // The connections

  async fetch(request) {
    const side = request.headers.get("X-Side");
    const pairId = request.headers.get("X-Pair");
    if (!side || !pairId) return new Response("unauthorized", { status: 401 });
    if ((await this.ctx.storage.get("pair")) !== pairId) await this.ctx.storage.put("pair", pairId);
    // A phone has one connection. An older one is what is left of a network it has moved away from.
    for (const old of this.ctx.getWebSockets(side)) this.shut(old, CLOSE_REPLACED, "replaced");
    const pair = new WebSocketPair();
    this.ctx.acceptWebSocket(pair[1], [side]);
    pair[1].serializeAttachment({ side, at: Date.now() });
    const call = await this.call();
    if (call?.gone[side]) {
      delete call.gone[side];
      await this.keep(call);
    }
    pair[1].send(JSON.stringify({ t: "call.hello", now: Date.now(), call: call ? await this.view(call, side) : null }));
    for (const frame of this.waiting.get(side) ?? []) if (frame.call === call?.id) pair[1].send(JSON.stringify(frame));
    this.waiting.delete(side);
    return new Response(null, { status: 101, webSocket: pair[0] });
  }

  shut(ws, code, reason) {
    try {
      ws.serializeAttachment({ side: null });
      ws.close(code, reason);
    } catch {}
  }

  socketsOf(side) {
    return this.ctx.getWebSockets(side).filter((ws) => ws.readyState === WebSocket.OPEN && ws.deserializeAttachment()?.side === side);
  }

  tell(side, frame) {
    const text = JSON.stringify(frame);
    let told = false;
    for (const ws of this.socketsOf(side)) {
      try {
        ws.send(text);
        told = true;
      } catch {}
    }
    return told;
  }

  /** For what one phone needs from the other to connect: kept a moment when it isn't here. */
  pass(side, frame) {
    if (this.tell(side, frame)) return;
    const kept = this.waiting.get(side) ?? [];
    // A new description makes everything before it worthless.
    const still = frame.t === "call.ice" ? kept : kept.filter((f) => f.t !== frame.t && f.t !== "call.ice");
    this.waiting.set(side, [...still, frame].slice(-MAX_WAITING));
  }

  async webSocketClose(ws) {
    await this.left(ws);
  }

  async webSocketError(ws) {
    await this.left(ws);
  }

  async left(ws) {
    const side = ws.deserializeAttachment()?.side;
    if (!side || this.socketsOf(side).some((other) => other !== ws)) return;
    this.bursts.delete(side);
    const call = await this.call();
    if (!call || call.gone[side]) return;
    call.gone[side] = Date.now();
    await this.keep(call);
  }

  // The one call

  async call() {
    return (await this.ctx.storage.get("call")) ?? null;
  }

  async keep(call) {
    await this.ctx.storage.put("call", call);
    await this.ctx.storage.setAlarm(Math.max(Date.now() + 50, this.due(call)));
  }

  /** The moment something has to happen to [call] if nobody does anything. */
  due(call) {
    const { caller, gone } = call;
    if (RINGING.includes(call.state)) {
      const rung = call.at + num(this.env.CALL_RING_MS, RING_MS);
      return gone[caller] ? Math.min(rung, gone[caller] + RING_GONE_MS) : rung;
    }
    if (call.state === "accepted") return call.answeredAt + num(this.env.CALL_SETUP_MS, SETUP_MS);
    const ends = Object.values(gone).map((at) => at + num(this.env.CALL_LOST_MS, LOST_MS));
    if (call.state === "reconnecting") ends.push(call.lostAt + RECONNECT_MS);
    return Math.min(Date.now() + CHECK_MS, ...ends);
  }

  async alarm() {
    const call = await this.call();
    if (!call) return;
    const now = Date.now();
    for (const side of [call.caller, call.callee]) {
      for (const ws of this.socketsOf(side)) {
        const heard = Math.max(this.ctx.getWebSocketAutoResponseTimestamp(ws)?.getTime() ?? 0, ws.deserializeAttachment()?.at ?? 0);
        if (now - heard < SILENT_MS) continue;
        this.shut(ws, CLOSE_REPLACED, "silent");
        call.gone[side] ??= now;
      }
    }
    if (this.due(call) > now) return this.keep(call);
    if (RINGING.includes(call.state)) {
      if (call.gone[call.caller] && now < call.at + num(this.env.CALL_RING_MS, RING_MS)) return this.finish(call, "missed", { t: "call.cancel" });
      return this.finish(call, "missed", { t: "call.timeout" });
    }
    return this.finish(call, call.connectedAt ? "answered" : "failed", { t: "call.failed", reason: call.connectedAt ? "lost" : "no_connection" });
  }

  /** What [side] may know of [call]. The token is that phone's alone and dies with the call. */
  async view(call, side) {
    return {
      id: call.id,
      token: call.tokens[side],
      mine: call.caller === side,
      video: call.video,
      state: call.state,
      at: call.at,
      expires: call.at + num(this.env.CALL_RING_MS, RING_MS),
      connectedAt: call.connectedAt ?? null,
      ...(TALKING.includes(call.state) && { ice: await iceServers(this.env) }),
    };
  }

  /** The call is over: both phones hear why, and it goes into the list. */
  async finish(call, outcome, frame, { except = null } = {}) {
    await this.ctx.storage.delete("call");
    await this.ctx.storage.deleteAlarm();
    this.waiting.clear();
    const now = Date.now();
    this.table();
    const sql = this.ctx.storage.sql;
    sql.exec(
      "INSERT OR IGNORE INTO calls (id, caller, video, at, connected, ended, outcome) VALUES (?, ?, ?, ?, ?, ?, ?)",
      call.id, call.caller, call.video ? 1 : 0, call.at, call.connectedAt ?? null, now, outcome,
    );
    sql.exec("DELETE FROM calls WHERE id NOT IN (SELECT id FROM calls ORDER BY at DESC LIMIT ?)", KEEP_CALLS);
    const said = { ...frame, call: call.id, missed: outcome === "missed" };
    let calleeKnows = except === call.callee;
    for (const side of [call.caller, call.callee]) {
      if (side !== except && this.tell(side, said) && side === call.callee) calleeKnows = true;
    }
    // A phone that was woken by a push, and has no connection, must stop ringing.
    if (RINGING.includes(call.state) && !calleeKnows) await this.push(call.callee, { type: "call_over", call: call.id, video: call.video ? "1" : "0", at: String(call.at) });
  }

  async push(side, data) {
    const id = await this.ctx.storage.get("pair");
    if (!id) return "off";
    try {
      return await this.env.PAIRS.get(this.env.PAIRS.idFromName(id)).ring(side, data);
    } catch (error) {
      console.error("call push failed", error.message);
      return "failed";
    }
  }

  // What a phone says

  async webSocketMessage(ws, raw) {
    const side = ws.deserializeAttachment()?.side;
    if (!side) return;
    if (typeof raw !== "string" || raw.length > MAX_FRAME) return this.refuse(ws, null, "too_large");
    if (!this.allowed(side)) return this.refuse(ws, null, "slow_down");
    let msg;
    try {
      msg = JSON.parse(raw);
    } catch {
      return this.refuse(ws, null, "bad_message");
    }
    if (typeof msg?.t !== "string" || typeof msg.call !== "string" || !CALL_RE.test(msg.call)) return this.refuse(ws, null, "bad_message");
    if (msg.t === "call.invite") return this.invite(ws, side, msg);

    const call = await this.call();
    // An answer to a call that is no longer there: the phone puts it away.
    if (!call || call.id !== msg.call) return ws.send(JSON.stringify({ t: "call.end", call: msg.call, reason: "over" }));
    if (!call.tokens[side] || !same(msg.token, call.tokens[side])) return this.refuse(ws, msg.call, "unauthorized");
    const other = side === call.caller ? call.callee : call.caller;
    switch (msg.t) {
      case "call.ringing":
        return this.ringing(ws, call, side);
      case "call.accept":
        return this.accept(ws, call, side);
      case "call.decline":
        if (side !== call.callee) return this.refuse(ws, call.id, "not_yours");
        if (!RINGING.includes(call.state)) return this.over(call, side, { t: "call.end", reason: "ended" });
        return this.finish(call, msg.reason === "busy" ? "missed" : "declined", { t: "call.decline", reason: msg.reason === "busy" ? "busy" : "declined" }, { except: side });
      case "call.cancel":
        if (side !== call.caller) return this.refuse(ws, call.id, "not_yours");
        // It was answered at the same moment.
        if (!RINGING.includes(call.state)) return this.over(call, side, { t: "call.end", reason: "ended" });
        return this.finish(call, "missed", { t: "call.cancel" }, { except: side });
      case "call.end":
        if (RINGING.includes(call.state)) {
          return side === call.caller
            ? this.finish(call, "missed", { t: "call.cancel" }, { except: side })
            : this.finish(call, "declined", { t: "call.decline", reason: "declined" }, { except: side });
        }
        return this.over(call, side, { t: "call.end", reason: "ended" });
      case "call.failed":
        return this.finish(call, call.connectedAt ? "answered" : "failed", { t: "call.failed", reason: FAILURES.includes(msg.reason) ? msg.reason : "no_connection" }, { except: side });
    }
    if (!TALKING.includes(call.state)) return this.refuse(ws, call.id, "not_answered");
    switch (msg.t) {
      case "call.offer":
      case "call.answer": {
        // One side always offers, so two offers can never cross.
        if ((msg.t === "call.offer") !== (side === call.caller)) return this.refuse(ws, call.id, "not_yours");
        if (typeof msg.sdp !== "string" || !msg.sdp.startsWith("v=0") || msg.sdp.length > MAX_SDP || !Number.isSafeInteger(msg.round)) return this.refuse(ws, call.id, "bad_message");
        return this.pass(other, { t: msg.t, call: call.id, sdp: msg.sdp, round: msg.round });
      }
      case "call.ice": {
        const candidates = this.candidates(msg.candidates);
        if (!candidates || !Number.isSafeInteger(msg.round)) return this.refuse(ws, call.id, "bad_message");
        return this.pass(other, { t: "call.ice", call: call.id, round: msg.round, candidates });
      }
      case "call.connected":
        call.connectedAt ??= Date.now();
        call.state = "connected";
        delete call.lostAt;
        await this.keep(call);
        return this.tell(other, { t: "call.connected", call: call.id });
      case "call.reconnect":
        if (call.connectedAt && call.state !== "reconnecting") {
          call.state = "reconnecting";
          call.lostAt = Date.now();
          await this.keep(call);
        }
        return this.pass(other, { t: "call.reconnect", call: call.id });
      case "call.media":
        return this.pass(other, { t: "call.media", call: call.id, mic: msg.mic === true, camera: msg.camera === true, held: msg.held === true, weak: msg.weak === true });
      case "call.turn":
        return ws.send(JSON.stringify({ t: "call.turn", call: call.id, ice: await iceServers(this.env) }));
    }
    return this.refuse(ws, call.id, "unknown_type");
  }

  over(call, side, frame) {
    return this.finish(call, call.connectedAt ? "answered" : "failed", frame, { except: side });
  }

  refuse(ws, call, code) {
    ws.send(JSON.stringify({ t: "call.error", call, code }));
  }

  allowed(side) {
    const now = Date.now();
    const recent = (this.bursts.get(side) ?? []).filter((at) => now - at < 10_000);
    recent.push(now);
    this.bursts.set(side, recent);
    return recent.length <= FRAMES_IN_10_S;
  }

  candidates(raw) {
    if (!Array.isArray(raw) || !raw.length || raw.length > MAX_CANDIDATES) return null;
    const clean = [];
    for (const each of raw) {
      if (typeof each?.sdp !== "string" || !CANDIDATE_RE.test(each.sdp)) return null;
      if (!Number.isSafeInteger(each.line) || each.line < 0 || each.line > 8) return null;
      clean.push({ mid: typeof each.mid === "string" ? each.mid.slice(0, 16) : "", line: each.line, sdp: each.sdp });
    }
    return clean;
  }

  async invite(ws, side, msg) {
    const failed = (reason) => ws.send(JSON.stringify({ t: "call.failed", call: msg.call, reason }));
    const pairId = await this.ctx.storage.get("pair");
    const members = await this.env.PAIRS.get(this.env.PAIRS.idFromName(pairId)).callMembers();
    const me = members.find((m) => m.hash === side);
    const partner = members.find((m) => m.hash !== side);
    if (!me) return this.shut(ws, CLOSE_UNLINKED, "unlinked");
    if (!partner) return failed("no_partner");

    const open = await this.call();
    if (open) {
      // Asked again after a lost connection.
      if (open.id === msg.call && open.caller === side) return ws.send(JSON.stringify({ t: "call.invited", call: await this.view(open, side) }));
      // Both pressed "call" at the same moment. The first one stands, and the second is its answer.
      if (open.callee === side && RINGING.includes(open.state)) return this.accept(ws, open, side, msg.call);
      return failed("busy");
    }
    const now = Date.now();
    this.table();
    const sql = this.ctx.storage.sql;
    // A call that has ended can't be started again by a late message.
    if (sql.exec("SELECT 1 FROM calls WHERE id = ?", msg.call).toArray().length) return ws.send(JSON.stringify({ t: "call.end", call: msg.call, reason: "over" }));
    if (sql.exec("SELECT COUNT(*) AS n FROM calls WHERE caller = ? AND at > ?", side, now - 60_000).one().n >= INVITES_A_MINUTE) return failed("slow_down");

    const call = {
      id: msg.call,
      caller: side,
      callee: partner.hash,
      video: msg.video === true,
      state: "inviting",
      at: now,
      tokens: { [side]: random(24), [partner.hash]: random(24) },
      gone: {},
    };
    this.waiting.clear();
    await this.keep(call);
    ws.send(JSON.stringify({ t: "call.invited", call: await this.view(call, side) }));
    const shown = this.tell(partner.hash, { t: "call.invite", call: await this.view(call, partner.hash) });
    // Also when it seems connected: that connection may have died without anybody noticing yet. The phone
    // knows the call by its id, and rings once.
    const pushed = await this.push(partner.hash, {
      type: "call_invite",
      call: call.id,
      name: me.name,
      video: call.video ? "1" : "0",
      at: String(now),
      expires: String(now + num(this.env.CALL_RING_MS, RING_MS)),
    });
    if (shown || pushed === "sent") return;
    const still = await this.call();
    // It opened its app in the meantime.
    if (still?.id !== call.id || still.state !== "inviting" || this.socketsOf(partner.hash).length) return;
    return this.finish(still, "missed", { t: "call.failed", reason: "unreachable" });
  }

  async ringing(ws, call, side) {
    if (side !== call.callee) return this.refuse(ws, call.id, "not_yours");
    if (call.state !== "inviting") return;
    call.state = "ringing";
    await this.keep(call);
    this.tell(call.caller, { t: "call.ringing", call: call.id });
  }

  /** [insteadOf] is the call this phone was itself starting when the other one's arrived. */
  async accept(ws, call, side, insteadOf = null) {
    if (side !== call.callee) return this.refuse(ws, call.id, "not_yours");
    // Said twice, by a second tap or after a lost connection: it is answered once.
    if (!RINGING.includes(call.state)) return ws.send(JSON.stringify({ t: "call.accepted", call: await this.view(call, side) }));
    call.state = "accepted";
    call.answeredAt = Date.now();
    await this.keep(call);
    const [accepted, ice] = await Promise.all([this.view(call, side), iceServers(this.env)]);
    // Hung up while the relay was being asked.
    if ((await this.call())?.id !== call.id) return;
    ws.send(JSON.stringify({ t: "call.accepted", call: accepted, ...(insteadOf && { insteadOf }) }));
    this.pass(call.caller, { t: "call.accept", call: call.id, ice });
  }

  // The list

  table() {
    this.ctx.storage.sql.exec(
      "CREATE TABLE IF NOT EXISTS calls (id TEXT PRIMARY KEY, caller TEXT NOT NULL, video INTEGER NOT NULL, at INTEGER NOT NULL, connected INTEGER, ended INTEGER NOT NULL, outcome TEXT NOT NULL)",
    );
  }

  /** Newest first, as [side] sees them. */
  async history(side) {
    this.table();
    return this.ctx.storage.sql
      .exec("SELECT * FROM calls ORDER BY at DESC LIMIT ?", KEEP_CALLS)
      .toArray()
      .map((row) => ({
        id: row.id,
        mine: row.caller === side,
        video: row.video === 1,
        at: row.at,
        duration: row.connected ? row.ended - row.connected : 0,
        outcome: row.outcome,
      }));
  }

  /** The two are no longer linked. */
  async forget() {
    const call = await this.call();
    if (call) for (const side of [call.caller, call.callee]) this.tell(side, { t: "call.end", call: call.id, reason: "ended" });
    await this.ctx.storage.deleteAlarm();
    await this.ctx.storage.deleteAll();
    this.waiting.clear();
    for (const ws of this.ctx.getWebSockets()) this.shut(ws, CLOSE_UNLINKED, "unlinked");
  }
}
