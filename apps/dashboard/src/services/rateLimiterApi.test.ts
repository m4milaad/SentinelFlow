import { expect, it, vi } from "vitest";
import { json, mockServer, noContent } from "@/test/server";
import { getToken, onTokenChange, rateLimiterApi } from "./rateLimiterApi";

const signIn = () => sessionStorage.setItem("adminToken", "test-token");

it("keeps the token after a login, sends it, and forgets it on logout", async () => {
  const server = mockServer({ "POST /admin/auth/token": { token: "fresh" }, "GET /metrics": {} });
  const changed = vi.fn();
  const stop = onTokenChange(changed);

  await rateLimiterApi.login("admin", "secret");
  await rateLimiterApi.getMetrics();
  expect(server.sent("POST")[0].headers).not.toHaveProperty("Authorization");
  expect(server.sent("GET")[0].headers.Authorization).toBe("Bearer fresh");

  rateLimiterApi.logout();
  expect(getToken()).toBeNull();
  expect(changed).toHaveBeenCalledTimes(2);

  stop();
  rateLimiterApi.logout();
  expect(changed).toHaveBeenCalledTimes(2);
});

it("drops an expired token", async () => {
  signIn();
  mockServer({ "GET /metrics": () => json({ message: "Expired" }, 401) });
  await expect(rateLimiterApi.getMetrics()).rejects.toThrow("Expired");
  expect(getToken()).toBeNull();
});

it("keeps a newer token when an old request is refused late", async () => {
  signIn();
  mockServer({
    "GET /metrics": () => {
      sessionStorage.setItem("adminToken", "newer");
      return json({}, 401);
    },
  });
  await expect(rateLimiterApi.getMetrics()).rejects.toThrow("HTTP 401");
  expect(getToken()).toBe("newer");
});

it.each([
  [json({ message: "Name is taken", error: "Conflict" }, 409), "Name is taken"],
  [json({ error: "Conflict" }, 409), "Conflict"],
  [json({}, 429), "Rate limit exceeded"],
  [new Response("<html>", { status: 502, statusText: "Bad Gateway" }), "HTTP 502: Bad Gateway"],
  [new Response("Slow down", { status: 429 }), "Rate limit exceeded"],
])("turns an error answer into a message", async (response, message) => {
  mockServer({ "GET /metrics": () => response });
  await expect(rateLimiterApi.getMetrics()).rejects.toThrow(message);
});

it("explains a failure that is not an Error", async () => {
  vi.stubGlobal("fetch", () => {
    throw "offline"; // eslint-disable-line @typescript-eslint/only-throw-error -- the case under test
  });
  await expect(rateLimiterApi.getMetrics()).rejects.toThrow("Network error occurred");
});

it("gives up on a server that does not answer", async () => {
  const limit = vi.spyOn(AbortSignal, "timeout").mockReturnValue(AbortSignal.abort(new DOMException("", "TimeoutError")));
  vi.stubGlobal("fetch", (_: string, { signal }: RequestInit) => Promise.reject(signal!.reason as Error));
  await expect(rateLimiterApi.getMetrics()).rejects.toThrow("The server did not answer in time");
  expect(limit).toHaveBeenCalledWith(30_000);
});

it("fails when the keys cannot be listed, instead of showing none", async () => {
  mockServer({ "GET /admin/keys": () => json({ error: "Down" }, 503), "GET /api/ratelimit/adaptive/overrides": [] });
  await expect(rateLimiterApi.getAdaptiveStatusForAllKeys()).rejects.toThrow("Down");
});

it("returns nothing for an empty answer and text for plain text", async () => {
  mockServer({ "GET /api/load-tests/current": noContent, "GET /metrics": () => new Response("up") });
  await expect(rateLimiterApi.getLoadTest()).resolves.toBeUndefined();
  await expect(rateLimiterApi.getMetrics()).resolves.toBe("up");
});

it("escapes names in addresses", async () => {
  const limit = { capacity: 1, refillRate: 1 };
  const server = mockServer({ "DELETE /api/ratelimit/config/keys/a%2Fb%3Fc": noContent, "POST /api/ratelimit/config/patterns/a%2F*": noContent });
  await rateLimiterApi.deleteKeyConfig("a/b?c");
  await rateLimiterApi.updatePatternConfig("a/*", limit);
  expect(server.sent("POST")[0].body).toEqual(limit);
});

it("sends only the filters that are set", async () => {
  const server = mockServer({ "GET /admin/access-log": [] });
  await rateLimiterApi.getAccessLog({ key: "", status: "429", limit: "10" });
  expect(server.sent("GET")[0].query).toEqual({ status: "429", limit: "10" });
});

it("leaves out keys whose adaptive status cannot be read", async () => {
  mockServer({
    "GET /admin/keys": { keys: [{ key: "a" }, { key: "b" }] },
    "GET /api/ratelimit/adaptive/overrides": [],
    "GET /api/ratelimit/adaptive/a/status": { key: "a" },
  });
  await expect(rateLimiterApi.getAdaptiveStatusForAllKeys()).resolves.toEqual([{ key: "a" }]);
});
