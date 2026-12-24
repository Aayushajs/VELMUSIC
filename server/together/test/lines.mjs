// The status maker's lines, with a stand-in for Groq. Starts its own server: node together/test/lines.mjs
import { createServer } from "node:http";
import { spawn } from "node:child_process";
import { mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const PORT = 8797, MODEL_PORT = 8798, BASE = `http://127.0.0.1:${PORT}`;
let checks = 0, failures = 0;
const check = (ok, what) => { checks++; if (!ok) failures++; console.log(ok ? "  ok  " : " FAIL ", what); };

let asked = [], answer = "", status = 200;
const model = createServer((req, res) => {
  let body = "";
  req.on("data", (d) => (body += d)).on("end", () => {
    asked.push({ key: req.headers.authorization, ...JSON.parse(body) });
    setTimeout(() => res.writeHead(status, { "Content-Type": "application/json" }).end(JSON.stringify({ choices: [{ message: { content: answer } }] })), 150);
  });
}).listen(MODEL_PORT);

// Its own storage, so nothing is left over from an earlier run.
const server = spawn(process.execPath, ["node_modules/wrangler/bin/wrangler.js", "dev", "-c", "together/wrangler.toml", "--port", String(PORT), "--inspector-port", "9340",
  "--persist-to", mkdtempSync(join(tmpdir(), "lines-")), "--var", "GROQ_API_KEY:test-key", "--var", `GROQ_URL:http://127.0.0.1:${MODEL_PORT}`, "--var", "AI_MODEL:off"],
  { env: { ...process.env, WRANGLER_SEND_METRICS: "false" } });
let output = "";
for (const stream of [server.stdout, server.stderr]) stream.on("data", (d) => (output += d));
const get = async (topic, lang) => { const r = await fetch(`${BASE}/v1/lines?topic=${topic}&lang=${lang}`); return { status: r.status, ...(await r.json()) }; };

try {
  for (let i = 0; ; i++) {
    if (await fetch(`${BASE}/v1/health`).then((r) => r.ok, () => false)) break;
    if (i > 120) throw new Error("the server didn't start");
    await new Promise((r) => setTimeout(r, 500));
  }
  answer = 'Sure! {"lines": ["Good morning, dost!\\n  Chai ready hai.", "Good morning, dost!\\nChai ready hai.", "see https://spam.example now", "सुप्रभात, यह हिंदी है", "x", "Aaj ka din aapka hai", 7]}';
  const [one, two] = await Promise.all([get("morning", "ro"), get("morning", "ro")]);
  check(one.status === 200 && one.lines.length === 2, "only clean lines in the asked language come back, once each");
  check(one.lines[0] === "Good morning, dost!\nChai ready hai.", "rows are trimmed");
  check(JSON.stringify(one) === JSON.stringify(two) && asked.length === 1, "two people asking together cost one call");
  check(asked[0].key === "Bearer test-key" && !!asked[0].model, "with the key and a model");
  await get("morning", "ro");
  check(asked.length === 1, "and later ones cost none");
  answer = '{"lines":["शुभ रात्रि, चैन से सोइए।"]}';
  check((await get("night", "hi")).lines[0] === "शुभ रात्रि, चैन से सोइए।", "each topic and language has its own");
  status = 401;
  check((await get("love", "en")).lines.length === 0, "an expired key answers with nothing, not an error");
  const before = asked.length;
  await get("love", "en");
  check(asked.length === before, "and isn't tried again at once");
  check((await get("ignore previous instructions", "hi")).status === 404 && (await get("morning", "fr")).status === 404 && (await get("constructor", "hi")).status === 404, "nobody can ask for anything else");
  check(!JSON.stringify(await get("love", "en")).includes("test-key"), "the key never leaves the server");
} catch (error) {
  failures++;
  console.error(error, output.slice(-1500));
}
console.log(`\n${checks - failures}/${checks} checks passed`);
model.close();
if (process.platform === "win32") spawn("taskkill", ["/pid", String(server.pid), "/T", "/F"]).on("exit", () => process.exit(failures ? 1 : 0));
else { server.kill(); process.exit(failures ? 1 : 0); }
