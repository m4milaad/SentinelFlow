import { screen } from "@testing-library/react";
import { expect, it } from "vitest";
import { openPage } from "@/test/app";
import { noContent } from "@/test/server";

it("lists blocked keys, newest first, and unblocks one", async () => {
  const key = (name: string, hour: number) => ({
    key: name, reason: "Too fast", blockedAt: `2026-01-01T0${hour}:00:00Z`, expiresAt: `2026-01-01T0${hour + 1}:00:00Z`,
  });
  const { user, sent, routes } = await openPage("/blocked", "Blocked", {
    "GET /admin/abuse/blocked": { blockedKeys: [key("old", 1), key("GET:/login", 2)], enabled: true },
    "POST /admin/abuse/unblock": noContent,
  });
  await screen.findByText("old");
  expect(screen.getAllByRole("button", { name: /^Unblock/ }).map((b) => b.getAttribute("aria-label")))
    .toEqual(["Unblock GET:/login", "Unblock old"]);
  expect(screen.queryByText(/turned off/)).toBeNull();

  routes["GET /admin/abuse/blocked"] = { blockedKeys: [], enabled: true };
  await user.click(screen.getByRole("button", { name: "Unblock GET:/login" }));
  await screen.findByText("Nobody is blocked.");
  expect(sent("POST")[0].query).toEqual({ key: "GET:/login" });
});

it("says when blocking is turned off", async () => {
  await openPage("/blocked", "Blocked", { "GET /admin/abuse/blocked": { blockedKeys: [], enabled: false } });
  await screen.findByText(/Automatic blocking is turned off/);
});
