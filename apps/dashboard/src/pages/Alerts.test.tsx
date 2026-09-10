import { screen, waitFor, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { openPage } from "@/test/app";
import { json, noContent } from "@/test/server";

const team = { id: "1", name: "Team", host: "hooks.slack.com", rejections: 1000 };

it("adds an alert and keeps the form open when the server refuses the address", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const { user, sent, routes } = await openPage("/alerts", "Alerts", {
    "GET /api/alerts": [],
    "POST /api/alerts": () => json({ message: "Alerts can only be sent to public addresses" }, 400),
  });
  await screen.findByText(/No alerts yet/);
  await user.click(screen.getByRole("button", { name: "Add an alert" }));
  const dialog = within(screen.getByRole("dialog"));
  await user.type(dialog.getByLabelText("Name"), " Team ");
  await user.type(dialog.getByLabelText("Webhook address"), "https://hooks.slack.com/x");
  await user.type(dialog.getByLabelText("Rejections within 5 minutes"), "0");
  await user.click(dialog.getByRole("button", { name: "Add alert" }));
  await screen.findByText("Alerts can only be sent to public addresses");

  routes["POST /api/alerts"] = team;
  routes["GET /api/alerts"] = [team];
  await user.click(dialog.getByRole("button", { name: "Add alert" }));
  await screen.findByText(/hooks\.slack\.com, from 1,000 rejections/);
  expect(screen.queryByRole("dialog")).toBeNull();
  expect(sent("POST").at(-1)?.body).toEqual({ name: "Team", url: "https://hooks.slack.com/x", rejections: 1000 });
});

it("sends a test, says why it did not arrive, and deletes after a confirmation", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const { user, sent, routes } = await openPage("/alerts", "Alerts", {
    "GET /api/alerts": [team],
    "POST /api/alerts/1/test": () => json({ message: "hooks.slack.com answered 404" }, 502),
    "DELETE /api/alerts/1": noContent,
  });
  await user.click(await screen.findByRole("button", { name: "Send a test" }));
  await screen.findByText("hooks.slack.com answered 404");
  routes["POST /api/alerts/1/test"] = noContent;
  await user.click(screen.getByRole("button", { name: "Send a test" }));
  await screen.findByText("Test sent to Team");

  await user.click(screen.getByRole("button", { name: "Delete Team" }));
  expect(sent("DELETE")).toHaveLength(0);
  await user.click(screen.getByRole("button", { name: "Delete alert" }));
  await waitFor(() => expect(sent("DELETE", "/api/alerts/1")).toHaveLength(1));
});
