import { createHash, timingSafeEqual } from "node:crypto";

class RequestError extends Error {
  status: number;
  constructor(status: number, message: string) { super(message); this.status = status; }
}
function reply(status: number, data: object, headers: Record<string, string> = {}) {
  return Response.json(data, { status, headers: { "cache-control": "no-store", ...headers } });
}

async function readJson(source: Request | Response, max: number, signal: AbortSignal) {
  const reader = source.body?.getReader();
  if (!reader) throw new RequestError(400, "Empty body.");
  const stop = () => { void reader.cancel().catch(() => {}); };
  signal.addEventListener("abort", stop, { once: true });
  const chunks: Uint8Array[] = [];
  let size = 0;
  try {
    while (true) {
      signal.throwIfAborted();
      const { done, value } = await reader.read();
      signal.throwIfAborted();
      if (done) break;
      size += value.length;
      if (size > max) { stop(); throw new RequestError(413, "Body too large."); }
      chunks.push(value);
    }
    try { return JSON.parse(Buffer.concat(chunks).toString("utf8")); }
    catch { throw new RequestError(400, "Invalid JSON."); }
  } finally { signal.removeEventListener("abort", stop); reader.releaseLock(); }
}

// Optional task labels and prerequisites let the scheduler order dependent work.
function checklist(text: string) {
  const items = text.split(/(?:\r?\n|;|\s+then\s+)/i)
    .map(line => line.replace(/^\s*(?:[-*]|\d+[.)])\s+/, "").trim()).filter(Boolean);
  if (!items.length || items.length > 30) throw new RequestError(422, "Provide 1 to 30 steps.");
  let total = 0;
  const tasks = items.map(item => {
    const match = /^(?:@([a-z0-9_-]+)\s+)?(.+?)(?:\s+after\s+@([a-z0-9_-]+))?$/i.exec(item);
    if (!match) throw new RequestError(422, "Invalid task.");
    return { id: match[1]?.toLowerCase(), label: match[2], after: match[3]?.toLowerCase() };
  });
  const labels = tasks.flatMap(task => task.id ? [task.id] : []);
  if (new Set(labels).size !== labels.length || tasks.some(task => task.after && !labels.includes(task.after)))
    throw new RequestError(422, "Use unique task labels and existing prerequisites.");
  const ordered: string[] = [];
  const done = new Set<string>();
  while (tasks.length) {
    const ready = tasks.findIndex(task => !task.after || done.has(task.after));
    if (ready < 0) throw new RequestError(422, "Tasks contain a circular dependency.");
    const [task] = tasks.splice(ready, 1);
    ordered.push(task.label);
    if (task.id) done.add(task.id);
  }
  const steps = ordered.map((item, i) => {
    const minutes = item.match(/\b(\d{1,4})\s*(?:min(?:ute)?s?)\b/i);
    if (minutes) total += Number(minutes[1]);
    return (i + 1) + ". " + item;
  });
  if (total) steps.push("Estimated time for timed steps: " + total + " min.");
  return steps.join("\n");
}

type Env = Readonly<Record<string, string | undefined>>;
async function reason(text: string, env: Env, send: typeof fetch, signal: AbortSignal) {
  const { CASPER_OLLAMA_ORIGIN: origin, CASPER_OLLAMA_MODEL: model, CASPER_OLLAMA_TOKEN: token } = env;
  if (!origin || !model || !token) throw new RequestError(503, "Private Ollama is not configured.");
  const url = new URL(origin);
  if (url.protocol !== "https:" || url.origin !== origin || /(?:-cloud|:cloud)/i.test(model))
    throw new RequestError(503, "Private Ollama configuration is invalid.");
  const post = async (path: string, data: object, maxBytes: number) => {
    const response = await send(new URL(path, origin), {
      method: "POST", redirect: "error", cache: "no-store", signal,
      headers: { "authorization": "Bearer " + token, "content-type": "application/json" },
      body: JSON.stringify(data)
    });
    if (!response.ok) { await response.body?.cancel(); throw new Error("Upstream failed"); }
    try { return await readJson(response, maxBytes, signal); }
    catch { throw new Error("Invalid upstream response"); }
  };
  const info = await post("/api/show", { model }, 2_000_000);
  if (!info?.details || info.remote_host || info.remote_model)
    throw new RequestError(503, "A locally installed Ollama model is required.");
  const result = await post("/api/chat", { model, stream: false, options: { num_predict: 400 }, messages: [
    { role: "system", content: "Give a concise answer or a practical plan. You can suggest steps but cannot execute actions." },
    { role: "user", content: text }
  ] }, 65_536);
  const answer = result?.message?.content;
  if (result?.done !== true || typeof answer !== "string" || !answer.trim()) throw new Error("Incomplete response");
  return answer.trim().slice(0, 12000);
}

// Single enrolled device. Constant memory, 12 admitted requests/minute per warm instance.
export function createAssist(env: Env, send: typeof fetch = fetch, now = Date.now, deadlineMs = 20000) {
  let resetAt = 0;
  let admitted = 0;
  return async (request: Request) => {
    if (request.method !== "POST") return reply(405, { error: "Use POST." }, { allow: "POST" });
    const digest = env.CASPER_DEVICE_SHA256;
    if (!digest || !/^[0-9a-f]{64}$/.test(digest)) return reply(503, { error: "Device enrollment required." });
    const token = /^Bearer ([A-Za-z0-9_-]{43})$/.exec(request.headers.get("authorization") ?? "")?.[1];
    if (!token || !timingSafeEqual(createHash("sha256").update(token).digest(), Buffer.from(digest, "hex")))
      return reply(401, { error: "Device authorization rejected." });
    const time = now();
    if (time >= resetAt) { admitted = 0; resetAt = time + 60000; }
    if (admitted >= 12) return reply(429, { error: "Try again later." }, { "retry-after": String(Math.ceil((resetAt - time) / 1000)) });
    admitted++;
    if (request.headers.get("content-type")?.split(";")[0].trim().toLowerCase() !== "application/json")
      return reply(415, { error: "Use application/json." });
    const signal = AbortSignal.any([request.signal, AbortSignal.timeout(deadlineMs)]);
    try {
      const body = await readJson(request, 16384, signal);
      if (!body || typeof body !== "object" || Object.keys(body).sort().join(",") !== "consent,mode,text" ||
          !["plan","reason"].includes(body.mode) || body.consent !== true ||
          typeof body.text !== "string" || !body.text.trim() || body.text.length > 4000)
        throw new RequestError(422, "Expected consent, mode and a message up to 4000 characters.");
      const answer = body.mode === "plan" ? checklist(body.text) : await reason(body.text, env, send, signal);
      return reply(200, { mode: body.mode, answer });
    } catch (error) {
      if (signal.aborted) return reply(504, { error: "Request timed out or cancelled." });
      if (error instanceof RequestError) return reply(error.status, { error: error.message });
      return reply(502, { error: "Private model unavailable." });
    }
  };
}
