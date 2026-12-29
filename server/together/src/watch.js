/**
 * Watching a film together. The room keeps where the film is, as a position at a moment of its own clock,
 * and everybody's player follows that. No video passes through here.
 */

const ARCHIVE_ID_RE = /^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$/;
// A video, or a playlist whose videos are the episodes.
const YOUTUBE_ID_RE = /^[A-Za-z0-9_-]{11,64}$/;
const YOUTUBE_VIDEO_RE = /^[A-Za-z0-9_-]{11}$/;
// A film on Wikimedia Commons, by its number on Wikidata.
const WIKIDATA_ID_RE = /^Q[1-9][0-9]{0,11}$/;
// An open movie on Blender's PeerTube server.
const PEERTUBE_ID_RE = /^[1-9A-HJ-NP-Za-km-z]{22}$/;
const FINGERPRINT_RE = /^[0-9a-f]{64}$/;
const IMAGE_RE = /^https:\/\/[^\s"'<>]{1,500}$/;
const MAX_MS = 24 * 3600_000;

const words = (value, max) => (typeof value === "string" ? value.replace(/[\u0000-\u001f\u007f]/g, "").trim().slice(0, max) : "");
const ms = (value) => Math.min(MAX_MS, Math.max(0, Number.isFinite(Number(value)) ? Number(value) : 0));

/**
 * What can be watched: an episode of an Internet Archive title, a YouTube video, a film on Wikimedia Commons or one of Blender's, named so that every phone finds it itself,
 * or a file each phone has its own copy of, told by its SHA-256. Never an address: nobody can make the
 * others' phones open one.
 */
export function cleanMedia(raw) {
  if (!raw || typeof raw !== "object") return null;
  const title = words(raw.title, 200);
  if (!title) return null;
  const media = { kind: raw.kind, id: String(raw.id ?? ""), title, durationMs: ms(raw.durationMs) };
  if (raw.kind === "archive") {
    if (!ARCHIVE_ID_RE.test(media.id)) return null;
    media.episode = words(raw.episode, 200);
  } else if (raw.kind === "youtube") {
    media.episode = String(raw.episode ?? "");
    if (!YOUTUBE_ID_RE.test(media.id) || !YOUTUBE_VIDEO_RE.test(media.episode)) return null;
  } else if (raw.kind === "wikimedia") {
    if (!WIKIDATA_ID_RE.test(media.id)) return null;
    media.episode = media.id;
  } else if (raw.kind === "blender") {
    if (!PEERTUBE_ID_RE.test(media.id)) return null;
    media.episode = media.id;
  } else if (raw.kind === "file") {
    if (!FINGERPRINT_RE.test(media.id)) return null;
  } else return null;
  const name = words(raw.name, 200);
  if (name) media.name = name;
  if (typeof raw.poster === "string" && IMAGE_RE.test(raw.poster)) media.poster = raw.poster;
  return media;
}

export const sameMedia = (a, b) => a.kind === b.kind && a.id === b.id && (a.episode ?? "") === (b.episode ?? "");

/** Where [watch] is at server time [at]. */
export function watchPosition(watch, at) {
  const position = watch.playing ? watch.positionMs + Math.max(0, at - watch.at) * watch.rate : watch.positionMs;
  return watch.media.durationMs > 0 ? Math.min(position, watch.media.durationMs) : position;
}

export const startWatch = (media, member, positionMs, now) => ({
  media, playing: false, positionMs: ms(positionMs), at: now, rate: 1, hostId: member.id, startedBy: member.id, seq: 1,
});

/** [watch] after [msg], or null for something that isn't a control. */
export function controlWatch(watch, msg, now) {
  const here = watchPosition(watch, now);
  const next = { ...watch, positionMs: here, at: now, seq: watch.seq + 1 };
  switch (msg.action) {
    case "play":
      next.playing = true;
      break;
    case "pause":
      next.playing = false;
      break;
    case "seek":
      next.positionMs = ms(msg.positionMs);
      break;
    case "rate":
      next.rate = Math.min(2, Math.max(0.5, Number(msg.rate) || 1));
      break;
    default:
      return null;
  }
  // Whoever presses pause or play says where they saw it, unless that is plainly somewhere else.
  if ((msg.action === "play" || msg.action === "pause") && msg.positionMs != null && Math.abs(ms(msg.positionMs) - here) < 5_000) next.positionMs = ms(msg.positionMs);
  if (watch.media.durationMs > 0) next.positionMs = Math.min(next.positionMs, watch.media.durationMs);
  return next;
}
