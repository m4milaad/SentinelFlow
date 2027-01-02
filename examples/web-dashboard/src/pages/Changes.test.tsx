import { screen, within } from "@testing-library/react";
import { expect, it } from "vitest";
import { openPage } from "@/test/app";

const change = (user: string, path: string, sent: unknown, status = 200) => ({
  at: "2026-01-01T00:00:00Z", user, address: "10.0.0.1", method: "PUT", path, status, sent,
});

it("shows who changed what and finds a change by its values", async () => {
  const { user } = await openPage("/changes", "Changes", {
    "GET /admin/changes": [
      change("maria", "/admin/limits/shop:1", { capacity: 777, algorithm: null, limits: [1] }),
      change("tom", "/admin/limits/bank:1", null, 503),
      { ...change("ann", "/api/ratelimit/geographic/rules/de", null), method: "DELETE" },
      change("ann", "/admin/new-thing", null),
      change("ann", "/admin/keys/reset?key=a/b", null),
    ],
  });
  const row = within((await screen.findByText("maria")).closest("tr")!);
  expect(row.getByText("capacity: 777, limits: [1]")).toBeTruthy();
  expect(row.getByText("Limit for shop:1")).toBeTruthy();
  expect(screen.getByText("Country rule de deleted")).toBeTruthy();
  expect(screen.getByText("PUT /admin/new-thing")).toBeTruthy();
  expect(screen.getByText("Counter reset for a/b")).toBeTruthy();
  expect(screen.getByText(/failed, may be half done/)).toBeTruthy();

  await user.type(screen.getByLabelText("Find a change"), "777");
  expect(screen.queryByText("tom")).toBeNull();
  await user.type(screen.getByLabelText("Find a change"), "x");
  expect(screen.getByText("No change contains “777x”.")).toBeTruthy();
});
