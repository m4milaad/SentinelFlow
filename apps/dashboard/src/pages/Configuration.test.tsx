import { screen, waitFor, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { openPage } from "@/test/app";
import { collectDownloads, json, noContent } from "@/test/server";

const config = {
  capacity: 10,
  refillRate: 2,
  cleanupIntervalMs: 60_000,
  algorithm: "TOKEN_BUCKET",
  keyConfigs: { "user:1": { capacity: 100, refillRate: 20, algorithm: "FIXED_WINDOW" } },
  patternConfigs: { "user:*": { capacity: 30, refillRate: 3, algorithm: "SLIDING_WINDOW" } },
};
const KEYS = "/api/ratelimit/config/keys";
const PATTERNS = "/api/ratelimit/config/patterns";
const open = (routes = {}) => openPage("/configuration", "Configuration", { "GET /api/ratelimit/config": config, ...routes });

it("says which limit a key gets and where it comes from", async () => {
  const { user } = await open();
  const input = await screen.findByLabelText("Key");
  await user.type(input, "user:7");
  expect(screen.getByText("30 per second")).toBeTruthy();
  expect(screen.getByText(/from user:\*/)).toBeTruthy();
  await user.clear(input);
  await user.type(input, "user:1");
  expect(screen.getByText("100 per minute")).toBeTruthy();
});

it("offers a window for algorithms that have one", async () => {
  const { user, sent } = await open({ [`POST ${KEYS}/user%3A1`]: noContent });
  await user.click(await screen.findByRole("button", { name: "Edit user:1" }));
  const dialog = within(screen.getByRole("dialog"));
  expect(dialog.queryByLabelText("Refill per second")).toBeNull();
  await user.click(dialog.getByLabelText("Window"));
  await user.click(await screen.findByRole("option", { name: "Per 30 days" }));
  await user.click(screen.getByRole("button", { name: "Save limit" }));
  await waitFor(() => expect(sent("POST")[0]?.body).toMatchObject({ capacity: 100, algorithm: "FIXED_WINDOW", windowSeconds: 2_592_000 }));
});

it("adds a pattern only when it is valid", async () => {
  const { user, sent } = await open({ [`POST ${PATTERNS}/api%3A*`]: noContent });
  await user.click(await screen.findByRole("button", { name: "Add a pattern" }));
  const dialog = within(screen.getByRole("dialog"));
  await user.type(dialog.getByLabelText("Pattern"), "api:");
  await user.clear(dialog.getByLabelText("Capacity"));
  await user.click(dialog.getByRole("button", { name: "Save limit" }));
  await dialog.findByText("Add a * or set a limit for a single key");
  expect(dialog.getByText("Enter a number")).toBeTruthy();
  expect(sent("POST")).toHaveLength(0);

  await user.type(dialog.getByLabelText("Pattern"), "*");
  await user.type(dialog.getByLabelText("Capacity"), "50");
  await user.click(dialog.getByLabelText("Only test this limit"));
  await user.click(dialog.getByRole("button", { name: "Save limit" }));
  await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
  expect(sent("POST")[0].body).toEqual({ capacity: 50, refillRate: 2, algorithm: "TOKEN_BUCKET", testMode: true });
});

it("saves a renamed key under the new name before it removes the old one", async () => {
  const order: string[] = [];
  const { user } = await open({
    [`POST ${KEYS}/user%3A2`]: () => { order.push("save"); return noContent(); },
    [`DELETE ${KEYS}/user%3A1`]: () => { order.push("remove"); return noContent(); },
  });
  await user.click(await screen.findByRole("button", { name: "Edit user:1" }));
  const name = within(screen.getByRole("dialog")).getByLabelText("Key");
  await user.clear(name);
  await user.type(name, "user:2");
  await user.click(screen.getByRole("button", { name: "Save limit" }));
  await waitFor(() => expect(order).toEqual(["save", "remove"]));
});

it("keeps the old key and the dialog when the server refuses the new one", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const { user, sent } = await open({ [`POST ${KEYS}/user%3A1x`]: () => json({ message: "Too many keys" }, 400) });
  await user.click(await screen.findByRole("button", { name: "Edit user:1" }));
  await user.type(within(screen.getByRole("dialog")).getByLabelText("Key"), "x");
  await user.click(screen.getByRole("button", { name: "Save limit" }));
  await screen.findByText("Too many keys");
  expect(screen.getByRole("dialog")).toBeTruthy();
  expect(sent("DELETE")).toHaveLength(0);
});

it("deletes only after a confirmation", async () => {
  const { user, sent } = await open({ [`DELETE ${PATTERNS}/user%3A*`]: noContent });
  await user.click(await screen.findByRole("button", { name: "Delete user:*" }));
  await user.click(screen.getByRole("button", { name: "Cancel" }));
  expect(sent("DELETE")).toHaveLength(0);
  await user.click(screen.getByRole("button", { name: "Delete user:*" }));
  await user.click(screen.getByRole("button", { name: "Delete limit" }));
  await waitFor(() => expect(sent("DELETE")).toHaveLength(1));
});

const choose = async (user: Awaited<ReturnType<typeof open>>["user"], text: string) =>
  user.upload(await screen.findByLabelText("File with limits"), new File([text], "limits.csv", { type: "text/csv" }));

it("shows what an import replaces, then saves every row and names the ones that failed", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const { user, sent } = await open({ [`POST ${KEYS}/user%3A1`]: noContent });
  await choose(user, "type,name,capacity\nkey,user:1,5\nkey,bad,6");
  await screen.findByText("Add 2 limits from limits.csv?");
  expect(screen.getByText(/1 of them replace a limit you have/)).toBeTruthy();
  expect(sent("POST")).toHaveLength(0);
  await user.click(screen.getByRole("button", { name: "Add limits" }));
  await screen.findByText("1 limit added");
  await screen.findByText("Not added: bad");
});

it("imports nothing from a file with a problem", async () => {
  const { user } = await open();
  await choose(user, "type,name,capacity\nkey,a,5\nkey,b,-1");
  await screen.findByText("limits.csv was not imported");
  expect(screen.getByText("Row 3: Capacity. Enter 1 or more")).toBeTruthy();
  expect(screen.queryByRole("button", { name: "Add limits" })).toBeNull();
});

it("offers to load again after a failure", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const { user, routes } = await open({ "GET /api/ratelimit/config": () => json({}, 500) });
  const again = await screen.findByRole("button", { name: "Load again" });
  routes["GET /api/ratelimit/config"] = config;
  await user.click(again);
  await screen.findByText("Which limit applies?");
});

it("saves the default limit with the clean-up time in milliseconds", async () => {
  const { user, sent } = await open({ "POST /api/ratelimit/config/default": noContent });
  const capacity = await screen.findByLabelText("Capacity");
  await user.clear(capacity);
  await user.type(capacity, "15");
  await user.click(screen.getByRole("button", { name: /^Save/ }));
  await waitFor(() => expect(sent("POST")[0]?.body).toEqual({ capacity: 15, refillRate: 2, algorithm: "TOKEN_BUCKET", cleanupIntervalMs: 60_000 }));
});

it("exports the limits as CSV and JSON, and starts from a template", async () => {
  const files = collectDownloads();
  const { user } = await open();
  await user.click(await screen.findByRole("button", { name: "Export" }));
  await user.click(screen.getByRole("menuitem", { name: "CSV" }));
  await user.click(screen.getByRole("button", { name: "Export" }));
  await user.click(screen.getByRole("menuitem", { name: "JSON" }));
  expect(files.map(([name]) => name)).toEqual(["sentinelflow-limits.csv", "sentinelflow-limits.json"]);
  expect(await files[0][1]).toContain("key,user:1,100,20,FIXED_WINDOW");
  expect(JSON.parse(await files[1][1])).toEqual(config);

  await user.click(screen.getByRole("button", { name: "Templates" }));
  await user.click(screen.getByRole("menuitem", { name: /^SaaS platform/ }));
  await screen.findByText("Add 4 limits from the SaaS platform template?");
});
