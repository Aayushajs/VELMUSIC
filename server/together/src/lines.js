import { DurableObject } from "cloudflare:workers";

/**
 * New lines for the app's status maker: GET /v1/lines?topic=morning&lang=hi -> { lines: [...] }
 *
 * The app ships with lines of its own, so an empty answer is never an error. What is written here is
 * shared by everyone and kept for half a day: however many people ask, a model is called at most
 * twice a day for each topic and language. Topics and languages are fixed, so nobody can use this
 * to put their own words in front of the model.
 *
 * Groq writes them when there is a key (npx wrangler secret put GROQ_API_KEY -c together/wrangler.toml);
 * otherwise Workers AI does, which needs none.
 */
const TOPICS = {
  morning: "warm good-morning wishes for family groups",
  night: "calm good-night wishes",
  suvichar: "short, wise everyday thoughts (suvichar)",
  shayari: "tender two or three line shayari about love, longing or time",
  love: "sweet, simple lines for someone far away whom you love",
  travel: "light, slightly witty captions for travel photos in India",
  festival: "festival wishes that suit any Indian festival, without naming a god",
  birthday: "cheerful birthday wishes",
  attitude: "confident one-liners that insult nobody",
  friends: "funny or fond lines about old friends",
};
const LANGUAGES = {
  hi: "Hindi, in Devanagari script",
  ro: "Hinglish: everyday Hindi written in English letters, the way friends text",
  en: "simple English",
};
const FRESH_MS = 12 * 60 * 60_000;
const RETRY_MS = 30 * 60_000;
const KEEP = 40;
const WANTED = 12;

export async function linesRoute(url, env) {
  const topic = url.searchParams.get("topic");
  const lang = url.searchParams.get("lang");
  if (!Object.hasOwn(TOPICS, topic ?? "") || !Object.hasOwn(LANGUAGES, lang ?? "")) return [404, { error: "not_found", message: "No such topic" }];
  const book = env.LINES.get(env.LINES.idFromName(`${topic}/${lang}`));
  return [200, { lines: await book.read(topic, lang) }];
}

export class LineBook extends DurableObject {
  /** One writer at a time: everyone who asks meanwhile gets the same new lines. */
  writing = null;

  async read(topic, lang) {
    const book = (await this.ctx.storage.get("book")) ?? { lines: [], next: 0 };
    if (Date.now() < book.next) return book.lines;
    this.writing ??= this.write(topic, lang, book).finally(() => (this.writing = null));
    // With something to show already, nobody has to wait for the model.
    return book.lines.length ? book.lines : this.writing;
  }

  async write(topic, lang, book) {
    let lines = book.lines;
    let next = Date.now() + RETRY_MS;
    try {
      const fresh = clean(await ask(this.env, prompt(topic, lang, book.lines)), lang);
      if (fresh.length) {
        lines = [...new Set([...fresh, ...book.lines])].slice(0, KEEP);
        next = Date.now() + FRESH_MS;
      }
    } catch (error) {
      console.error("lines", topic, lang, error.message);
    }
    await this.ctx.storage.put("book", { lines, next });
    return lines;
  }
}

function prompt(topic, lang, old) {
  return [
    {
      role: "system",
      content:
        "You write short lines people put on pictures they share. Every line is your own: never quote or adapt a known poem, song, film dialogue or proverb. " +
        "Family friendly. No religion against another, no politics, no health or money advice, no names of real people, no hashtags. " +
        'Answer only with JSON: {"lines": ["...", "..."]}. Inside a line use \\n to break it into 1 to 3 rows.',
    },
    {
      role: "user",
      content:
        `Write ${WANTED} ${TOPICS[topic]}. Language: ${LANGUAGES[lang]}. Each at most 110 characters, natural and grammatically right, all different, at most one emoji.` +
        (old.length ? ` Do not repeat these: ${JSON.stringify(old.slice(0, 15))}` : ""),
    },
  ];
}

async function ask(env, messages) {
  if (env.GROQ_API_KEY) {
    const res = await fetch(env.GROQ_URL || "https://api.groq.com/openai/v1/chat/completions", {
      method: "POST",
      headers: { Authorization: `Bearer ${env.GROQ_API_KEY}`, "Content-Type": "application/json" },
      body: JSON.stringify({ model: env.GROQ_MODEL, messages, temperature: 0.9, max_tokens: 2500, response_format: { type: "json_object" } }),
      signal: AbortSignal.timeout(20_000),
    });
    if (res.ok) return (await res.json()).choices?.[0]?.message?.content;
    // An old key or a used-up allowance: fall through to the model that needs no key.
    console.error("groq", res.status);
  }
  if (!env.AI || env.AI_MODEL === "off") return null;
  // Thinking first would use up the whole answer and take most of a minute.
  const out = await env.AI.run(env.AI_MODEL, { messages, temperature: 0.8, max_tokens: 2500, chat_template_kwargs: { enable_thinking: false } });
  return out?.response ?? out?.choices?.[0]?.message?.content;
}

/** Only what fits on a page and is in the language asked for. Exported for the tests. */
export function clean(answer, lang) {
  let list = answer;
  if (typeof answer === "string") {
    const from = answer.indexOf("{");
    const to = answer.lastIndexOf("}");
    if (from < 0 || to < from) return [];
    try {
      list = JSON.parse(answer.slice(from, to + 1));
    } catch {
      return [];
    }
  }
  list = Array.isArray(list) ? list : list?.lines;
  if (!Array.isArray(list)) return [];
  const seen = new Set();
  return list
    .filter((line) => typeof line === "string")
    .map((line) => line.replace(/\\n/g, "\n").split("\n").map((row) => row.trim()).filter(Boolean).slice(0, 4).join("\n").replace(/^["“]+|["”]+$/g, ""))
    .filter((line) => {
      const hindi = /[\u0900-\u097F]/.test(line);
      if (line.length < 8 || line.length > 160 || /https?:|www\.|#|@|<|>/.test(line) || hindi !== (lang === "hi") || seen.has(line)) return false;
      seen.add(line);
      return true;
    });
}
