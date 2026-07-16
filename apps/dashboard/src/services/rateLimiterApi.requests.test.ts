import { expect, it, vi } from "vitest";
import { rateLimiterApi as api } from "./rateLimiterApi";

const limit = { capacity: 1, refillRate: 2 };
const defaults = { ...limit, cleanupIntervalMs: 3, algorithm: "TOKEN_BUCKET" };
const alert = { name: "n", url: "u", rejections: 1 };
const settings = { key: "k" } as never;

/** Every call of the client as [call, "METHOD url", body] */
const table: [() => unknown, string, unknown?][] = [
  [() => api.login("u", "p"), "POST /admin/auth/token", { username: "u", password: "p" }],
  [() => api.getConfig(), "GET /api/ratelimit/config"],
  [() => api.updateDefaultConfig(defaults), "POST /api/ratelimit/config/default", defaults],
  [() => api.updateKeyConfig("a/b", limit), "POST /api/ratelimit/config/keys/a%2Fb", limit],
  [() => api.updatePatternConfig("a:*", limit), "POST /api/ratelimit/config/patterns/a%3A*", limit],
  [() => api.deleteKeyConfig("a b"), "DELETE /api/ratelimit/config/keys/a%20b"],
  [() => api.deletePatternConfig("a?"), "DELETE /api/ratelimit/config/patterns/a%3F"],
  [() => api.getActiveKeys(), "GET /admin/keys"],
  [() => api.resetCounter("a&b"), "POST /admin/keys/reset?key=a%26b"],
  [() => api.getBlockedKeys(), "GET /admin/abuse/blocked"],
  [() => api.unblockKey("a&b"), "POST /admin/abuse/unblock?key=a%26b"],
  [() => api.getAlerts(), "GET /api/alerts"],
  [() => api.addAlert(alert), "POST /api/alerts", alert],
  [() => api.testAlert("1"), "POST /api/alerts/1/test"],
  [() => api.deleteAlert("1"), "DELETE /api/alerts/1"],
  [() => api.getApiKeys(), "GET /admin/api-keys"],
  [() => api.createApiKey("n", null, ["a"]), "POST /admin/api-keys", { name: "n", expiresAt: null, patterns: ["a"] }],
  [() => api.regenerateApiKey("1"), "POST /admin/api-keys/1/regenerate"],
  [() => api.setApiKeyEnabled("1", false), "PATCH /admin/api-keys/1", { enabled: false }],
  [() => api.setApiKeyPatterns("1", []), "PATCH /admin/api-keys/1", { patterns: [] }],
  [() => api.deleteApiKey("1"), "DELETE /admin/api-keys/1"],
  [() => api.getApiKeyUsage("1"), "GET /admin/api-keys/1/usage"],
  [() => api.getAccessLog({ key: "a b", status: "" }), "GET /admin/access-log?key=a+b"],
  [() => api.getChanges(), "GET /admin/changes?limit=500"],
  [() => api.startLoadTest(settings), "POST /api/load-tests", settings],
  [() => api.getLoadTest(), "GET /api/load-tests/current"],
  [() => api.stopLoadTest("1"), "POST /api/load-tests/1/stop"],
  [() => api.getLoadTestResults(), "GET /api/load-tests/results"],
  [() => api.getLoadTestSetups(), "GET /api/load-tests/setups"],
  [() => api.saveLoadTestSetup(settings), "POST /api/load-tests/setups", settings],
  [() => api.deleteLoadTestSetup("a b"), "DELETE /api/load-tests/setups?name=a+b"],
  [
    () => api.getReport(new Date(0), new Date(1000)),
    "GET /api/analytics/report?from=1970-01-01T00%3A00%3A00.000Z&to=1970-01-01T00%3A00%3A01.000Z",
  ],
  [() => api.getReportSchedules(), "GET /api/analytics/schedules"],
  [() => api.addReportSchedule(settings), "POST /api/analytics/schedules", settings],
  [() => api.runReportSchedule("1"), "POST /api/analytics/schedules/1/run"],
  [() => api.deleteReportSchedule("1"), "DELETE /api/analytics/schedules/1"],
  [() => api.getSavedReports(), "GET /api/analytics/reports"],
  [() => api.deleteSavedReport("1"), "DELETE /api/analytics/reports/1"],
  [() => api.getMetrics(), "GET /metrics"],
  [() => api.getSchedules(), "GET /api/ratelimit/schedule"],
  [() => api.createSchedule(settings), "POST /api/ratelimit/schedule", settings],
  [() => api.updateSchedule("a b", settings), "PUT /api/ratelimit/schedule/a%20b", settings],
  [() => api.deleteSchedule("a b"), "DELETE /api/ratelimit/schedule/a%20b"],
  [() => api.activateSchedule("a b"), "POST /api/ratelimit/schedule/a%20b/activate"],
  [() => api.deactivateSchedule("a b"), "POST /api/ratelimit/schedule/a%20b/deactivate"],
  [() => api.createEmergencySchedule(settings), "POST /api/ratelimit/schedule/emergency", settings],
  [() => api.getAdaptiveStatus("a/b"), "GET /api/ratelimit/adaptive/a%2Fb/status"],
  [() => api.getAdaptiveConfig(), "GET /api/ratelimit/adaptive/config"],
  [() => api.getHealthReports(), "GET /api/ratelimit/adaptive/health"],
  [() => api.setAdaptiveOverride("a/b", settings), "POST /api/ratelimit/adaptive/a%2Fb/override", settings],
  [() => api.removeAdaptiveOverride("a/b"), "DELETE /api/ratelimit/adaptive/a%2Fb/override"],
];

it.each(table.map(([call, request, body]) => [request, call, body] as const))("sends %s", async (request, call, body) => {
  const fetch = vi.fn((url: string, init: RequestInit = {}) => {
    void url;
    void init;
    return Promise.resolve(new Response("{}", { headers: { "Content-Type": "application/json" } }));
  });
  vi.stubGlobal("fetch", fetch);
  await call();
  const [[url, init]] = fetch.mock.calls;
  expect(`${init?.method ?? "GET"} ${url}`).toBe(request);
  expect(init?.body).toBe(body === undefined ? undefined : JSON.stringify(body));
});

it("covers every call", () => {
  const methods = Object.getOwnPropertyNames(Object.getPrototypeOf(api)).filter(
    (name) => !["constructor", "request", "send", "logout", "getAdaptiveStatusForAllKeys"].includes(name),
  );
  const source = table.map(([call]) => String(call)).join();
  expect(methods.filter((name) => !source.includes(`.${name}(`))).toEqual([]);
});
