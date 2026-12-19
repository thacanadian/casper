import test from "node:test";
import assert from "node:assert/strict";
import { createHash, randomBytes } from "node:crypto";
import status from "../api/status.ts";
import { createAssist } from "../lib/assist.ts";
const token = randomBytes(32).toString("base64url");
const env = { CASPER_DEVICE_SHA256: createHash("sha256").update(token).digest("hex") };
const model = { ...env, CASPER_OLLAMA_ORIGIN: "https://model.example", CASPER_OLLAMA_MODEL: "gemma", CASPER_OLLAMA_TOKEN: "fixture" };
const plan = { mode: "plan", consent: true, text: "@send Send report 2 min after @edit; @edit Edit report 8 min" };
function req(body = plan, options = {}) {
  return new Request("https://casper.example/api/assist", {
    method: "POST", headers: { authorization: "Bearer " + token, "content-type": "application/json" },
    body: JSON.stringify(body), ...options
  });
}
test("status is public, minimal, uncached and GET-only", async () => {
  const result = status.fetch(new Request("https://casper.example/api/status"));
  assert.deepEqual(await result.json(), { service: "casper", version: 1, status: "ok" });
  assert.equal(result.headers.get("cache-control"), "no-store");
  assert.equal(status.fetch(req()).status, 405);
});
test("requires configured enrollment and a matching device", async () => {
  assert.equal((await createAssist({})(req())).status, 503);
  assert.equal((await createAssist(env)(req(plan, { headers: {} }))).status, 401);
  assert.equal((await createAssist(env)(req(plan, { headers: { authorization: "Bearer " + "Z".repeat(43) } }))).status, 401);
});
test("orders dependent tasks and totals estimates without an upstream call", async () => {
  const answer = await createAssist(env, assert.fail)(req());
  assert.equal(answer.status, 200);
  assert.equal((await answer.json()).answer, "1. Edit report 8 min\n2. Send report 2 min\nEstimated time for timed steps: 10 min.");
});
test("rejects cycles, missing prerequisites and duplicate task labels", async () => {
  for (const text of ["@a A after @b; @b B after @a", "A after @n", "@x A; @x B"]) {
    assert.equal((await createAssist(env)(req({ ...plan, text }))).status, 422);
  }
});
test("validates method, content type, bounded JSON and explicit consent", async () => {
  const handle = createAssist(env);
  assert.equal((await handle(new Request("https://example.org"))).status, 405);
  assert.equal((await handle(req(plan, { headers: { authorization: "Bearer " + token } }))).status, 415);
  assert.equal((await handle(req(plan, { body: "{" }))).status, 400);
  assert.equal((await handle(req(plan, { body: " ".repeat(16385) }))).status, 413);
  for (const body of [null, { ...plan, mode: "tools" }, { ...plan, consent: false }, { ...plan, history: [] }, { ...plan, text: "x".repeat(4001) }]) {
    assert.equal((await handle(req(body))).status, 422);
  }
});
test("throttles concurrent calls and reopens the window", async () => {
  let time = 100;
  const handle = createAssist(env, assert.fail, () => time);
  const results = await Promise.all(Array.from({ length: 13 }, () => handle(req())));
  assert.equal(results.filter(r => r.status === 200).length, 12);
  assert.equal(results[12].status, 429);
  assert.equal(results[12].headers.get("retry-after"), "60");
  time += 60000;
  assert.equal((await handle(req())).status, 200);
});
const question = { consent: true, mode: "reason", text: "Explain the schedule." };
test("unconfigured and remote models never receive the prompt", async () => {
  assert.equal((await createAssist(env, assert.fail)(req(question))).status, 503);
  assert.equal((await createAssist({ ...model, CASPER_OLLAMA_MODEL: "foo:cloud" }, assert.fail)(req(question))).status, 503);
  const check = (url, init) => {
    assert.equal(url.pathname, "/api/show");
    assert.deepEqual(JSON.parse(init.body), { model: "gemma" });
    return Response.json({ details: {}, remote_host: "remote.example" });
  };
  assert.equal((await createAssist(model, check)(req(question))).status, 503);
});
test("reason uses only the approved turn and scoped upstream credentials", async () => {
  const calls = [];
  const send = async (url, init) => {
    calls.push(url.pathname);
    assert.equal(init.redirect, "error");
    assert.equal(init.headers.authorization, "Bearer fixture");
    if (url.pathname === "/api/show") return Response.json({ details: {} });
    const payload = JSON.parse(init.body);
    assert.equal(payload.tools, undefined);
    assert.deepEqual(payload.messages.slice(1), [{ role: "user", content: question.text }]);
    return Response.json({ done: true, message: { content: "Fixture answer" } });
  };
  const result = await createAssist(model, send)(req(question));
  assert.deepEqual(await result.json(), { mode: "reason", answer: "Fixture answer" });
  assert.deepEqual(calls, ["/api/show", "/api/chat"]);
});
test("upstream error details stay server-side and deadlines cancel reads", async () => {
  const result = await createAssist(model, async () => { throw Error("sensitive detail"); })(req(question));
  assert.equal(result.status, 502);
  assert.doesNotMatch(await result.text(), /sensitive detail/);
  const timer = setTimeout(() => {}, 500);
  try {
    const slow = () => new Response(new ReadableStream({ start() {} }));
    assert.equal((await createAssist(model, slow, Date.now, 15)(req(question))).status, 504);
  } finally { clearTimeout(timer); }
});
