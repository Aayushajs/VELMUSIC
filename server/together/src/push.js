import { SignJWT, importPKCS8 } from "jose";

const TOKEN_URL = "https://oauth2.googleapis.com/token";
const FCM_URL = "https://fcm.googleapis.com";

/** A message waits a day for a phone that is off. A call nobody can answer any more is not delivered at all. */
const TTL = { message: "86400s", call: "45s" };

let cached = null;

/** An access token for Firebase Cloud Messaging, reused until shortly before it expires. */
async function accessToken(account, env) {
  const now = Math.floor(Date.now() / 1000);
  if (cached && cached.email === account.client_email && cached.expires > now + 60) return cached.token;
  const tokenUrl = env.FCM_TOKEN_URL || TOKEN_URL;
  const assertion = await new SignJWT({ scope: "https://www.googleapis.com/auth/firebase.messaging" })
    .setProtectedHeader({ alg: "RS256", typ: "JWT" })
    .setIssuer(account.client_email)
    .setAudience(tokenUrl)
    .setIssuedAt(now)
    .setExpirationTime(now + 3600)
    .sign(await importPKCS8(account.private_key, "RS256"));
  const res = await fetch(tokenUrl, {
    method: "POST",
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }),
  });
  if (!res.ok) throw new Error(`Google refused the service account: ${res.status}`);
  const body = await res.json();
  cached = { email: account.client_email, token: body.access_token, expires: now + (body.expires_in ?? 3600) };
  return cached.token;
}

/**
 * Sends [data] to one phone. FCM refuses the keys "from", "message_type" and any starting "google" or "gcm".
 * Answers "sent", "gone" (the app was removed or its token replaced),
 * "off" (no FCM_SERVICE_ACCOUNT secret on this server) or "failed".
 */
export async function push(env, token, data, { urgent, topic }) {
  if (!env.FCM_SERVICE_ACCOUNT) return "off";
  try {
    const account = JSON.parse(env.FCM_SERVICE_ACCOUNT);
    const res = await fetch(`${env.FCM_URL || FCM_URL}/v1/projects/${account.project_id}/messages:send`, {
      method: "POST",
      headers: { Authorization: `Bearer ${await accessToken(account, env)}`, "Content-Type": "application/json" },
      body: JSON.stringify({
        // Data only: the app writes the notification itself, in the phone's language.
        message: { token, data, android: { priority: urgent ? "HIGH" : "NORMAL", ttl: TTL[topic] ?? "600s", ...(topic === "message" ? {} : { collapse_key: topic }) } },
      }),
    });
    if (res.ok) return "sent";
    const text = await res.text();
    if (res.status === 404 || text.includes("UNREGISTERED")) return "gone";
    console.error("push failed", res.status, text.slice(0, 300));
    return "failed";
  } catch (error) {
    console.error("push failed", error.message);
    return "failed";
  }
}
