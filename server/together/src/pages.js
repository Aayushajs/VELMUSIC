/** The two pages the Together server serves to people: the invite a link opens, and a plain home. */

export function invitePage(code, preview, origin, env) {
  const host = preview?.host;
  const playing = preview?.playing;
  const title = preview
    ? host ? `Listen with ${host} on Sanayu` : "You're invited to listen together on Sanayu"
    : "This session has ended";
  const description = preview
    ? playing ? `Now playing ${playing.title}${playing.artist ? ` · ${playing.artist}` : ""}` : "Join the session and hear the same song at the same moment."
    : "Ask whoever invited you for a new code.";
  const appLink = `sanayu://listen?code=${code}`;
  const intentLink = `intent://listen?code=${code}#Intent;scheme=sanayu;${env.APP_DOWNLOAD_URL ? `S.browser_fallback_url=${encodeURIComponent(env.APP_DOWNLOAD_URL)};` : ""}end`;
  const art = playing?.thumbnail ? `<img class="art" src="${escapeHtml(playing.thumbnail)}" alt="">` : `<div class="art empty">♪</div>`;
  const listeners = preview?.listeners ?? 0;

  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${escapeHtml(title)}</title>
<meta name="description" content="${escapeHtml(description)}">
<meta property="og:title" content="${escapeHtml(title)}">
<meta property="og:description" content="${escapeHtml(description)}">
${playing?.thumbnail ? `<meta property="og:image" content="${escapeHtml(playing.thumbnail)}">` : ""}
<meta name="theme-color" content="#000000">
<link rel="preconnect" href="https://github.com">
<link rel="preconnect" href="https://release-assets.githubusercontent.com">
<style>
  :root { color-scheme: dark; --rose: #ff375f; --label: #fff; --secondary: rgba(235,235,245,.6); --fill: rgba(118,118,128,.24); }
  * { box-sizing: border-box; }
  body { margin: 0; min-height: 100vh; background: #000; color: var(--label); font: 17px/1.4 -apple-system, "Inter", "Segoe UI", Roboto, sans-serif; display: grid; place-items: center; }
  main { width: min(420px, 100% - 40px); text-align: center; padding: 48px 0; }
  .eyebrow { color: var(--rose); font-weight: 600; font-size: 13px; letter-spacing: .08em; text-transform: uppercase; margin: 0 0 18px; }
  .art { width: 220px; height: 220px; border-radius: 14px; object-fit: cover; box-shadow: 0 24px 60px rgba(255,55,95,.28); margin: 0 auto 24px; display: block; }
  .art.empty { display: grid; place-items: center; background: var(--fill); font-size: 72px; color: var(--secondary); }
  h1 { font-size: 28px; line-height: 1.15; letter-spacing: -.02em; margin: 0 0 8px; }
  p.sub { color: var(--secondary); margin: 0 0 6px; }
  .code { display: inline-block; margin: 18px 0 26px; padding: 10px 18px; border-radius: 14px; background: var(--fill); font: 600 26px/1 ui-monospace, "SF Mono", Menlo, monospace; letter-spacing: .28em; padding-right: 10px; }
  .actions { display: grid; gap: 10px; }
  .btn { display: block; padding: 15px 20px; border-radius: 999px; font-weight: 600; text-decoration: none; color: var(--rose); background: var(--fill); }
  .btn.primary { color: #fff; background: var(--rose); }
  .muted { color: var(--secondary); font-size: 13px; margin-top: 22px; }
</style>
</head>
<body>
<main>
  <p class="eyebrow">Sanayu Together</p>
  ${preview ? art : ""}
  <h1>${escapeHtml(title)}</h1>
  <p class="sub">${escapeHtml(description)}</p>
  ${preview && listeners ? `<p class="sub">${listeners} listening now</p>` : ""}
  ${preview ? `<div class="code">${escapeHtml(code)}</div>` : ""}
  <div class="actions">
    ${preview ? `<a class="btn primary" id="open" href="${escapeHtml(appLink)}">Join in Sanayu</a>` : ""}
    ${env.APP_DOWNLOAD_URL ? `<a class="btn" href="${escapeHtml(env.APP_DOWNLOAD_URL)}">Get Sanayu for Android</a>` : ""}
  </div>
  ${preview ? `<p class="muted">Already in Sanayu? Open Listen Together and enter the code.</p>` : ""}
</main>
<script>
  // Android browsers open the app from an intent link and fall back to the download page.
  var open = document.getElementById("open");
  if (open && /Android/i.test(navigator.userAgent)) {
    open.href = ${JSON.stringify(intentLink)};
    // Straight into the app where the browser allows it; the button stays for where it doesn't.
    location.href = ${JSON.stringify(`intent://listen?code=${code}#Intent;scheme=sanayu;end`)};
  }
</script>
</body>
</html>`;
}

/** What a link to link two phones opens where the app isn't there to take it. */
export function partnerPage(code, env) {
  const download = env.APP_DOWNLOAD_URL ? `S.browser_fallback_url=${encodeURIComponent(env.APP_DOWNLOAD_URL)};` : "";
  return `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Your own room on Sanayu</title>
<meta property="og:title" content="Your own room on Sanayu"><meta property="og:description" content="Link our phones, and listen and talk together.">
<style>body{margin:0;min-height:100vh;display:grid;place-items:center;background:#000;color:#fff;font:17px/1.4 -apple-system,"Inter","Segoe UI",Roboto,sans-serif;text-align:center}main{width:min(420px,100% - 40px)}p{color:rgba(235,235,245,.6)}.code{font:600 30px/1 ui-monospace,Menlo,monospace;letter-spacing:.2em;margin:24px 0}a{display:block;padding:15px 20px;margin-top:10px;border-radius:999px;font-weight:600;text-decoration:none;color:#fff;background:#d81b4a}</style></head>
<body><main><h1>Your own room on Sanayu</h1><p>Link your two phones to listen and talk together.</p><div class="code">${escapeHtml(code)}</div>
<a id="open" href="sanayu://partner?code=${escapeHtml(code)}">Open in Sanayu</a>${env.APP_DOWNLOAD_URL ? `<a style="background:rgba(118,118,128,.24)" href="${escapeHtml(env.APP_DOWNLOAD_URL)}">Get Sanayu for Android</a>` : ""}</main>
<script>if (/Android/i.test(navigator.userAgent)) { document.getElementById("open").href = ${JSON.stringify(`intent://partner?code=${code}#Intent;scheme=sanayu;${download}end`)}; location.href = ${JSON.stringify(`intent://partner?code=${code}#Intent;scheme=sanayu;end`)}; }</script></body></html>`;
}

/** A song someone shared: into the app where it is there, and on YouTube Music for everyone else. */
export function songPage(id, env) {
  const web = `https://music.youtube.com/watch?v=${id}`;
  const intent = (rest) => JSON.stringify(`intent://watch?v=${id}#Intent;scheme=sanayu;${rest}end`);
  const cover = `https://i.ytimg.com/vi/${id}/hqdefault.jpg`;
  return `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>A song for you on Sanayu</title>
<meta property="og:title" content="A song for you on Sanayu"><meta property="og:description" content="Tap to listen."><meta property="og:image" content="${cover}">
<style>body{margin:0;min-height:100vh;display:grid;place-items:center;background:#000;color:#fff;font:17px/1.4 -apple-system,"Inter","Segoe UI",Roboto,sans-serif;text-align:center}main{width:min(420px,100% - 40px)}img{width:220px;height:220px;object-fit:cover;border-radius:14px}a{display:block;padding:15px 20px;margin-top:10px;border-radius:999px;font-weight:600;text-decoration:none;color:#fff;background:rgba(118,118,128,.24)}a#open{background:#d81b4a}</style></head>
<body><main><img src="${cover}" alt=""><h1>A song for you</h1>
<a id="open" href="sanayu://watch?v=${id}">Open in Sanayu</a><a href="${web}">Listen on YouTube Music</a>${env.APP_DOWNLOAD_URL ? `<a href="${escapeHtml(env.APP_DOWNLOAD_URL)}">Get Sanayu for Android</a>` : ""}</main>
<script>if (/Android/i.test(navigator.userAgent)) { document.getElementById("open").href = ${intent(`S.browser_fallback_url=${encodeURIComponent(web)};`)}; location.href = ${intent("")}; }</script></body></html>`;
}

/** Tells Android which apps may open this server's links without asking or showing the page. */
export function assetLinks(env) {
  const list = (value) => String(value ?? "").split(",").map((v) => v.trim()).filter(Boolean);
  const fingerprints = list(env.ANDROID_CERT_SHA256).map((v) => v.toUpperCase());
  if (!fingerprints.length) return [];
  return list(env.ANDROID_PACKAGES).map((name) => ({
    relation: ["delegate_permission/common.handle_all_urls"],
    target: { namespace: "android_app", package_name: name, sha256_cert_fingerprints: fingerprints },
  }));
}

export function homePage(env) {
  return `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Sanayu Together</title>
<link rel="preconnect" href="https://github.com"><link rel="preconnect" href="https://release-assets.githubusercontent.com">
<style>body{margin:0;min-height:100vh;display:grid;place-items:center;background:#000;color:#fff;font:17px/1.4 -apple-system,"Inter","Segoe UI",Roboto,sans-serif;text-align:center}a{color:#ff375f}</style></head>
<body><main><h1>Sanayu Together</h1><p>Group listening for Sanayu.</p></main></body></html>`;
}

function escapeHtml(value) {
  return String(value ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}
