import { screen, waitFor, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { openPage } from "@/test/app";
import { collectDownloads, json, noContent } from "@/test/server";

const key = (id: string, name: string, change = {}) => ({
  id, name, hint: "sf_1…9", createdAt: "2026-01-01T00:00:00Z", expiresAt: null, enabled: true, managed: true, lastUsedAt: null,
  usage: { allowed: 1, rejected: 2 }, patterns: [], ...change,
});
const KEYS = "/admin/api-keys";
const open = async (routes = {}) => {
  const page = await openPage("/api-keys", "Keys", {
    [`GET ${KEYS}`]: [
      key("1", "Shop"),
      key("2", "Old", { expiresAt: "2020-01-01T00:00:00Z" }),
      key("3", "Server", { managed: false, enabled: false }),
    ],
    "GET /admin/access-log": [],
    ...routes,
  });
  await screen.findByRole("button", { name: "Actions for Shop" });
  return page;
};
const row = (name: string) => within(screen.getByRole("button", { name: `Actions for ${name}` }).closest("tr")!);

it("tells active, expired and disabled keys apart, and leaves keys of the server alone", async () => {
  const { user } = await open();
  expect(row("Shop").getByText("Active")).toBeTruthy();
  expect(row("Old").getByText("Expired")).toBeTruthy();
  expect(row("Server").getByText("Disabled")).toBeTruthy();
  expect(row("Server").queryByRole("checkbox")).toBeNull();
  await user.click(row("Server").getByRole("button"));
  expect(screen.getAllByRole("menuitem").map((item) => item.textContent)).toEqual(["Show usage"]);
});

it("creates a key that works until the end of the chosen day and shows its secret once", async () => {
  const { user, sent } = await open({ [`POST ${KEYS}`]: { id: "4", name: "App", secret: "only-now" } });
  await user.click(screen.getByRole("button", { name: "Create key" }));
  const dialog = within(screen.getByRole("dialog"));
  await user.type(dialog.getByLabelText("Name"), " App ");
  await user.type(dialog.getByLabelText("Last day (optional)"), "2099-05-06");
  await user.type(dialog.getByLabelText("Works for these keys"), "shop:*, cart:*");
  await user.click(dialog.getByRole("button", { name: "Create key" }));
  expect(await screen.findByDisplayValue("only-now")).toBeTruthy();
  expect(sent("POST")[0].body).toEqual({ name: "App", expiresAt: new Date(2099, 4, 6, 23, 59, 59).toISOString(), patterns: ["shop:*", "cart:*"] });
  await user.click(screen.getByRole("button", { name: "Done" }));
  expect(screen.queryByDisplayValue("only-now")).toBeNull();
});

it("deletes the selected keys after a confirmation and names the ones that stay", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const { user, sent } = await open({ [`DELETE ${KEYS}/1`]: noContent });
  await user.click(screen.getByRole("checkbox", { name: "Select all API keys" }));
  expect(screen.getByText("2 selected")).toBeTruthy();
  await user.click(within(screen.getByRole("group", { name: "Selected API keys" })).getByRole("button", { name: "Delete" }));
  expect(sent("DELETE")).toHaveLength(0);
  await user.click(screen.getByRole("button", { name: "Delete keys" }));
  await screen.findByText("Shop deleted");
  await screen.findByText("Not deleted: Old");
});

it("shows and changes the keys an API key works for", async () => {
  const { user, sent } = await open({
    [`GET ${KEYS}`]: [key("1", "Shop", { patterns: ["shop:*"] })],
    [`PATCH ${KEYS}/1`]: noContent,
  });
  expect(row("Shop").getByText("Only shop:*")).toBeTruthy();
  await user.click(row("Shop").getByRole("button"));
  await user.click(screen.getByRole("menuitem", { name: "Change its keys" }));
  await user.clear(screen.getByLabelText("Works for these keys"));
  await user.click(screen.getByRole("button", { name: "Save" }));
  await waitFor(() => expect(sent("PATCH")[0]?.body).toEqual({ patterns: [] }));
});

it("disables a key", async () => {
  const { user, sent } = await open({ [`PATCH ${KEYS}/1`]: noContent });
  await user.click(row("Shop").getByRole("button"));
  await user.click(screen.getByRole("menuitem", { name: "Disable" }));
  await waitFor(() => expect(sent("PATCH")[0]?.body).toEqual({ enabled: false }));
});

it("filters the latest requests on the server", async () => {
  const { user, sent } = await open();
  await user.click(screen.getByRole("tab", { name: "Access log" }));
  await user.type(await screen.findByLabelText("Find a key"), "user:9");
  await waitFor(() => expect(sent("GET", "/admin/access-log").at(-1)?.query).toEqual({ key: "user:9", limit: "200" }));
  await screen.findByText("No request matches these filters.");
});

const request = { at: "2026-01-01T00:00:00Z", key: "=user", apiKeyId: "1", address: "10.0.0.1", status: 429, tokens: 1, milliseconds: 0.4 };

it("names the API key of each request, also of a deleted one, and exports them safely", async () => {
  const files = collectDownloads();
  const { user } = await open({ "GET /admin/access-log": [request, { ...request, apiKeyId: "gone", status: 200 }] });
  await user.click(screen.getByRole("tab", { name: "Access log" }));
  await screen.findByText("Deleted key");
  expect(screen.getByRole("cell", { name: "Shop" })).toBeTruthy();
  await user.click(screen.getByRole("button", { name: "Export CSV" }));
  expect(files[0][0]).toBe("access-log.csv");
  expect((await files[0][1]).split("\r\n")[1]).toBe("2026-01-01T00:00:00Z,'=user,Shop,10.0.0.1,429,1,0.4");
});

it("exports only the selected keys, without any secret", async () => {
  const files = collectDownloads();
  const { user } = await open();
  await user.click(screen.getByRole("checkbox", { name: "Select Shop" }));
  await user.click(screen.getByRole("button", { name: "Export" }));
  expect((await files[0][1]).trim().split("\r\n").slice(1)).toEqual(["Shop,sf_1…9,Active,2026-01-01T00:00:00Z,,,1,2"]);
});

it("regenerates a key only after a warning, and lets the user copy the new one", async () => {
  const { user, sent } = await open({ [`POST ${KEYS}/1/regenerate`]: { id: "1", name: "Shop", secret: "second" } });
  await user.click(row("Shop").getByRole("button"));
  await user.click(screen.getByRole("menuitem", { name: "Regenerate" }));
  expect(sent("POST")).toHaveLength(0);
  await user.click(screen.getByRole("button", { name: "Regenerate key" }));
  await screen.findByDisplayValue("second");
  await user.click(screen.getByRole("button", { name: "Copy" }));
  await screen.findByRole("button", { name: "Copied" });
  expect(await navigator.clipboard.readText()).toBe("second");
});

it("shows the usage of one key", async () => {
  const { user, sent } = await open({ [`GET ${KEYS}/1/usage`]: [], "GET /admin/access-log": [request] });
  await user.click(row("Shop").getByRole("button"));
  await user.click(screen.getByRole("menuitem", { name: "Show usage" }));
  await within(await screen.findByRole("dialog")).findByText("10.0.0.1");
  expect(sent("GET", "/admin/access-log")[0].query).toEqual({ apiKeyId: "1", limit: "10" });
});

it("warns that keys are lost on a restart when there is no Redis", async () => {
  await open({ "GET /metrics": { keyMetrics: {}, totalAllowedRequests: 0, totalDeniedRequests: 0, redisConnected: false } });
  await screen.findByText("No Redis.");
});

it("lists active keys, busiest first, and gives one a limit of its own", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const active = (name: string) => ({ key: name, capacity: 10, algorithm: "TOKEN_BUCKET", lastAccessTime: 0, active: true });
  const { user, sent, routes } = await open({
    "GET /metrics": {
      keyMetrics: { busy: { allowedRequests: 30, deniedRequests: 10, wouldBlockRequests: 8, lastAccessTime: 0 } },
      totalAllowedRequests: 30, totalDeniedRequests: 10, redisConnected: true,
    },
    "GET /admin/keys": { keys: [active("quiet"), active("busy")] },
    "GET /api/ratelimit/config": {
      capacity: 10, refillRate: 2, cleanupIntervalMs: 1, algorithm: "TOKEN_BUCKET", keyConfigs: {}, patternConfigs: { "b*": { capacity: 33, refillRate: 3 } },
    },
    "POST /api/ratelimit/config/keys/busy": () => json({}, 500),
  });
  await user.click(screen.getByRole("tab", { name: "Active keys" }));
  await screen.findByText("25% of their requests");
  expect(screen.getAllByRole("cell", { name: /^(busy|quiet)$/ }).map((cell) => cell.textContent)).toEqual(["busy", "quiet"]);

  await user.click(screen.getAllByRole("button", { name: /limit/i })[0]);
  expect(screen.getByLabelText<HTMLInputElement>("Capacity").value).toBe("33");
  await user.click(screen.getByRole("button", { name: "Save limit" }));
  await screen.findByText("The limit for busy was not saved");
  expect(screen.getByRole("dialog")).toBeTruthy();
  routes["POST /api/ratelimit/config/keys/busy"] = noContent;
  await user.click(screen.getByRole("button", { name: "Save limit" }));
  await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
  expect(sent("POST").at(-1)?.body).toEqual({ capacity: 33, refillRate: 3, algorithm: "TOKEN_BUCKET" });
});

it("warns in the last week of an API key, in the list and on the dashboard", async () => {
  const inDays = (days: number) => new Date(Date.now() + days * 86_400_000 + 60_000).toISOString();
  const keys = [
    key("1", "Shop", { expiresAt: inDays(3) }),
    key("2", "Later", { expiresAt: inDays(8) }),
    key("3", "Off", { expiresAt: inDays(1), enabled: false }),
    key("4", "Now", { expiresAt: inDays(0) }),
  ];
  const { user } = await open({ [`GET ${KEYS}`]: keys });
  expect(row("Shop").getByText("Expires in 3 days")).toBeTruthy();
  expect(row("Now").getByText("Expires within a day")).toBeTruthy();
  expect(row("Later").getByText(/^until/)).toBeTruthy();
  expect(row("Off").getByText(/^until/)).toBeTruthy();
  await user.click(screen.getByRole("link", { name: "Dashboard" }));
  await screen.findByText("2 API keys expire within a week: Shop, Now.");
});

it("resets the counter of a key", async () => {
  const { user, sent } = await open({
    "GET /admin/keys": { keys: [{ key: "a/b", capacity: 10, algorithm: "TOKEN_BUCKET", lastAccessTime: 0, active: true }] },
    "GET /api/ratelimit/config": { capacity: 10, refillRate: 2, cleanupIntervalMs: 1, algorithm: "TOKEN_BUCKET", keyConfigs: {}, patternConfigs: {} },
    "POST /admin/keys/reset": noContent,
  });
  await user.click(screen.getByRole("tab", { name: "Active keys" }));
  await user.click(await screen.findByRole("button", { name: "Reset the counter of a/b" }));
  await screen.findByText("a/b has its full limit again");
  expect(sent("POST")[0].query).toEqual({ key: "a/b" });
});
