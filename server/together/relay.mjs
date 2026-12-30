// Makes a key for Cloudflare's relay and hands it to the Worker. Run it with server/relay.cmd or `npm run together:relay`.
import { spawnSync } from "node:child_process";

const run = (command, options = {}) => spawnSync(command, { shell: true, encoding: "utf8", ...options });
const cf = "npx --yes cf";

const signedIn = () => /"authenticated":\s*true/.test(run(`${cf} auth whoami`).stdout ?? "");
if (!signedIn()) {
  console.log("Your browser opens now. Log in to the account the server runs in, and press Allow.\n");
  run(`${cf} auth login`, { stdio: "inherit" });
  if (!signedIn()) {
    console.error("\nNot logged in, so nothing was changed. Run this again.");
    process.exit(1);
  }
}

const made = run(`${cf} realtime turn keys create --name sanayu-calls`);
let key = null;
try {
  const answer = JSON.parse(made.stdout.slice(made.stdout.indexOf("{"), made.stdout.lastIndexOf("}") + 1));
  key = answer.result ?? answer;
} catch {}
if (!key?.uid || !key.secret) {
  // What came back is only shown when there is no key in it.
  console.error("\nCloudflare didn't make a key:\n" + (/secret/i.test(made.stdout ?? "") ? "unexpected answer" : `${made.stdout ?? ""}${made.stderr ?? ""}`));
  process.exit(1);
}
for (const [name, value] of [["TURN_KEY_ID", key.uid], ["TURN_KEY_API_TOKEN", key.secret]]) {
  const put = run(`npx wrangler secret put ${name} -c together/wrangler.toml`, { input: value });
  if (put.status !== 0) {
    console.error(`\n${name} wasn't saved:\n${put.stderr}`);
    process.exit(1);
  }
}
console.log("\nDone. Calls use the relay from the next one on, whenever two phones can't reach each other directly.");
