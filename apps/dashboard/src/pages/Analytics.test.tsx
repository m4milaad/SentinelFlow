import { fireEvent, screen, waitFor, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { openPage } from "@/test/app";
import { collectDownloads, json, noContent } from "@/test/server";

const report = {
  from: "2026-01-01T00:00:00Z", to: "2026-01-02T00:00:00Z",
  totals: { allowed: 60, rejected: 40 }, previous: null,
  points: [{ at: "2026-01-01T00:00:00Z", seconds: 10, allowed: 60, rejected: 40 }],
  algorithms: [{ algorithm: "TOKEN_BUCKET", allowed: 60, rejected: 40, averageMs: 0.5 }],
  keys: [{ key: "noisy", algorithm: "TOKEN_BUCKET", allowed: 10, rejected: 40 }, { key: null, algorithm: "TOKEN_BUCKET", allowed: 50, rejected: 0 }],
};
const REPORT = "/api/analytics/report";
const open = (routes = {}) =>
  openPage("/analytics", "Analytics", {
    [`GET ${REPORT}`]: report, "GET /api/analytics/schedules": [], "GET /api/analytics/reports": [], ...routes,
  });
const length = ({ from, to }: Record<string, string>) => (Date.parse(to) - Date.parse(from)) / 3_600_000;

it("shows a day, points out keys in trouble and changes the period", async () => {
  const { user, sent } = await open();
  await screen.findByText("40 rejected, 80%");
  expect(screen.getByText("All other keys")).toBeTruthy();
  expect(length(sent("GET", REPORT)[0].query)).toBe(24);
  await user.click(screen.getByRole("radio", { name: "Week" }));
  await waitFor(() => expect(length(sent("GET", REPORT).at(-1)!.query)).toBe(168));
});

it("does not ask for a period that ends before it starts", async () => {
  const { user, sent } = await open();
  await user.click(screen.getByRole("radio", { name: "Custom" }));
  fireEvent.change(screen.getByLabelText("From"), { target: { value: "2026-01-02T00:00" } });
  fireEvent.change(screen.getByLabelText("To"), { target: { value: "2026-01-01T00:00" } });
  expect(screen.getByRole("button", { name: "Show period" })).toHaveProperty("disabled", true);
  expect(screen.getByText("The start must be before the end.")).toBeTruthy();
  expect(sent("GET", REPORT)).toHaveLength(1);
});

it("schedules a report in the time zone of the browser", async () => {
  const { user, sent } = await open({ "POST /api/analytics/schedules": {} });
  await user.click(await screen.findByRole("button", { name: "Schedule a report" }));
  await user.click(screen.getByRole("button", { name: "Schedule report" }));
  await waitFor(() => expect(sent("POST")).toHaveLength(1));
  expect(sent("POST")[0].body).toEqual({
    name: "Weekly traffic", frequency: "WEEKLY", hour: 8, timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
  });
});

it("passes on why the numbers are missing", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  await open({ [`GET ${REPORT}`]: () => json({ message: "History is off" }, 400) });
  await screen.findByText(/History is off/);
});

it("makes a scheduled report now, exports a saved one and deletes both after a confirmation", async () => {
  const files = collectDownloads();
  const { user, sent } = await open({
    "GET /api/analytics/schedules": [{ id: "s", name: "Daily", frequency: "DAILY", hour: 8, timeZone: "UTC", nextRunAt: "2099-01-01T08:00:00Z" }],
    "GET /api/analytics/reports": [{ id: "r", name: "Saved", createdAt: "2026-01-02T08:00:00Z", report }],
    "POST /api/analytics/schedules/s/run": {},
    "DELETE /api/analytics/schedules/s": noContent,
    "DELETE /api/analytics/reports/r": noContent,
  });
  await user.click(await screen.findByRole("button", { name: "Make now" }));
  await screen.findByText("Daily made");

  await user.click(screen.getByRole("button", { name: /^Export Saved/ }));
  await user.click(screen.getByRole("menuitem", { name: "Busiest keys as CSV" }));
  expect(files[0][0]).toBe("keys-2026-01-01-to-2026-01-02.csv");
  expect(await files[0][1]).toContain("noisy,TOKEN_BUCKET,10,40");

  await user.click(screen.getByRole("button", { name: /^Delete the report Saved/ }));
  expect(sent("DELETE")).toHaveLength(0);
  await user.click(within(screen.getByRole("alertdialog")).getByRole("button", { name: "Delete report" }));
  await screen.findByText("Saved deleted");
  await user.click(screen.getByRole("button", { name: "Delete the schedule Daily" }));
  await user.click(screen.getByRole("button", { name: "Delete schedule" }));
  await screen.findByText("Daily deleted");
  expect(sent("DELETE").map(({ path }) => path)).toEqual(["/api/analytics/reports/r", "/api/analytics/schedules/s"]);
});
