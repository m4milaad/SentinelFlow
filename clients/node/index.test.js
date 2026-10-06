import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { createServer } from "node:http";
import { once } from "node:events";
import { test } from "node:test";
import { SentinelFlow } from "./index.js";

const listen = async (t, handler) => {
  const server = createServer(handler).listen(0, "127.0.0.1");
  await once(server, "listening");
  t.after(() => { server.closeAllConnections(); server.close(); });
  return `http://127.0.0.1:${server.address().port}`;
};

test("an outage is not mistaken for a limit", async (t) => {
  const warn = t.mock.method(console, "warn", () => {});
  let status = 500;
  const url = await listen(t, (_req, res) => { if (status) { res.statusCode = status; res.end(); } });
  const fallback = { checked: false, limit: null, remaining: null, retryAfterSeconds: null };
  const open = new SentinelFlow({ url, timeoutMs: 200 });
  for (status of [500, 401, 403, 0]) assert.deepEqual(await open.check("a"), { allowed: true, ...fallback });
  assert.equal(warn.mock.callCount(), 1);
  assert.deepEqual(await new SentinelFlow({ url: "http://127.0.0.1:1", onFailure: "block" }).check("a"), { allowed: false, ...fallback });
});

test("refuses an empty key", async () => {
  await assert.rejects(new SentinelFlow().check(" "), TypeError);
});

const real = { skip: !process.env.SENTINELFLOW_URL && "needs SENTINELFLOW_URL" };

test("the middleware answers 429 over the limit of a real server", real, async (t) => {
  const limiter = new SentinelFlow({ url: process.env.SENTINELFLOW_URL, apiKey: process.env.SENTINELFLOW_API_KEY, timeoutMs: 5000 });
  const key = `node:"ü":${randomUUID()}`;
  const middleware = limiter.middleware(() => key);
  const url = await listen(t, (req, res) => middleware(req, res, () => res.end("found")));

  assert.equal(await (await fetch(url)).text(), "found");
  const rest = await limiter.check(key);
  assert.equal(rest.checked, true);
  assert.equal(rest.remaining, rest.limit - 2);
  await limiter.check(key, rest.remaining);
  let refused = await fetch(url);
  for (let i = 0; i < 200 && refused.status === 200; i++) refused = await fetch(url); // the limit refills meanwhile
  assert.equal(refused.status, 429);
  assert.ok(Number(refused.headers.get("retry-after")) >= 1);
});
