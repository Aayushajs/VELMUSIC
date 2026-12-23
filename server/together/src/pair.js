import { DurableObject } from "cloudflare:workers";
import { push } from "./push.js";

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
/** Skipping through songs doesn't send one push each. */
const MIN_GAP_MS = 5_000;

const hex = (bytes) => [...bytes].map((b) => b.toString(16).padStart(2, "0")).join("");
const random = (n) => hex(crypto.getRandomValues(new Uint8Array(n)));
const hash = async (text) => hex(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text))));
const text = (value, max) => (typeof value === "string" ? value.replace(/[\u0000-\u001f\u007f]/g, "").trim().slice(0, max) : "");
const newCode = () => [...crypto.getRandomValues(new Uint8Array(6))].map((b) => CODE_ALPHABET[b % CODE_ALPHABET.length]).join("");
const stub = (env, name) => env.PAIRS.get(env.PAIRS.idFromName(name));

/** Answers [status, body] for /v1/pairs requests, or null when the path isn't one. */
export async function pairRoute(request, env, path) {
  const key = `${request.method} ${path}`;
  const known = ["POST /v1/pairs", "POST /v1/pairs/join", "GET /v1/pairs/me", "DELETE /v1/pairs/me", "PUT /v1/pairs/token", "POST /v1/pairs/playing", "POST /v1/pairs/invite"];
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
    const secret = await stub(env, id).create(text(body.name, 24) || "Partner");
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
  if (key === "DELETE /v1/pairs/me") return pair.unlink(secret);
  if (key === "PUT /v1/pairs/token") return pair.setToken(secret, text(body.token, 4096));
  if (key === "POST /v1/pairs/invite") return pair.invite(secret, text(body.code, 12).toUpperCase());
  return pair.playing(secret, {
    id: text(body.id, 64),
    title: text(body.title, 200),
    artist: text(body.artist, 200),
    thumbnail: /^https:\/\/[^\s"'<>]{1,500}$/.test(body.thumbnail) ? body.thumbnail : "",
  });
}

export class CouplePair extends DurableObject {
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

  async create(name) {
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

  async unlink(secret) {
    if (!(await this.sides(secret))) return [401, { error: "unauthorized" }];
    await this.ctx.storage.deleteAll();
    return [200, { unlinked: true }];
  }

  async setToken(secret, token) {
    const s = await this.sides(secret);
    if (!s) return [401, { error: "unauthorized" }];
    s.me.token = token || null;
    await this.ctx.storage.put("members", s.members);
    return [200, { saved: true }];
  }

  async playing(secret, track) {
    const s = await this.sides(secret);
    if (!s) return [401, { error: "unauthorized" }];
    if (!/^[A-Za-z0-9_-]{11}$/.test(track.id) || !track.title) return [400, { error: "bad_track" }];
    const now = Date.now();
    const last = s.me.last;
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
    const data = { type: "partner_playing", from: s.me.name, alert: fresh ? "1" : "0", at: String(now), ...track };
    return [200, { result: await this.deliver(secret, s.partner.token, data, fresh), alert: fresh }];
  }

  /** Asks the partner into a room that has just been opened. */
  async invite(secret, code) {
    const s = await this.sides(secret);
    if (!s) return [401, { error: "unauthorized" }];
    if (!CODE_RE.test(code)) return [400, { error: "bad_code" }];
    if (!s.partner?.token) return [200, { result: "no_partner" }];
    const now = Date.now();
    if (now - (s.me.invitedAt ?? 0) < MIN_GAP_MS) return [200, { result: "skipped" }];
    s.me.invitedAt = now;
    await this.ctx.storage.put("members", s.members);
    return [200, { result: await this.deliver(secret, s.partner.token, { type: "partner_invite", from: s.me.name, code }, true) }];
  }

  async deliver(secret, token, data, urgent) {
    const result = await push(this.env, token, data, { urgent });
    if (result === "gone") {
      const again = await this.sides(secret);
      if (again?.partner?.token === token) {
        again.partner.token = null;
        await this.ctx.storage.put("members", again.members);
      }
    }
    return result;
  }
}
