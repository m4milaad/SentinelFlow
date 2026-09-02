import { fireEvent, screen, waitFor, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { openPage } from "@/test/app";
import { json, noContent } from "@/test/server";

const API = "/api/ratelimit/schedule";
const limits = { capacity: 500, refillRate: 50, algorithm: "SLIDING_WINDOW" };
const sale = {
  name: "sale", keyPattern: "user:*", type: "ONE_TIME", timezone: "UTC", active: true, enabled: true, priority: 5,
  startTime: "2099-01-01T10:00:00.000Z", endTime: "2099-01-02T10:00:00.000Z", limits,
};
const office = {
  name: "office", keyPattern: "api:*", type: "RECURRING", timezone: "Europe/Berlin", active: false, enabled: true, priority: 0,
  cronExpression: "0 0 9 * * MON,TUE", durationMinutes: 480, limits,
};
const monthly = { ...office, name: "monthly", cronExpression: "0 0 0 1 * *", durationMinutes: null, enabled: false };

const open = async (routes = {}) => {
  const page = await openPage("/scheduling", "Scheduling", { [`GET ${API}`]: [sale, office, monthly], ...routes });
  await screen.findByText("user:*");
  return page;
};
const click = (name: string) => screen.getByRole("button", { name });

it("sorts schedules by whether they apply now", async () => {
  await open();
  expect(within(screen.getByRole("list", { name: "In force now" })).getByText("sale")).toBeTruthy();
  expect(within(screen.getByRole("list", { name: "Waiting for their time" })).getByText(/^Mon, Tue, 09:00 to 17:00/)).toBeTruthy();
  expect(within(screen.getByRole("list", { name: "Paused" })).getByText(/^Cron 0 0 0 1/)).toBeTruthy();
});

it("adds a schedule for days of the week", async () => {
  const { user, sent } = await open({ [`POST ${API}`]: noContent });
  await user.click(click("Add a schedule"));
  await user.type(screen.getByLabelText("Name"), "nights");
  await user.type(screen.getByLabelText("Key or pattern"), "batch:*");
  await user.click(click("Fri"));
  fireEvent.change(screen.getByLabelText("From"), { target: { value: "22:30" } });
  fireEvent.change(screen.getByLabelText("To"), { target: { value: "06:00" } });
  await user.click(click("Save schedule"));
  await screen.findByText("nights saved");
  expect(sent("POST")[0].body).toMatchObject({
    name: "nights", keyPattern: "batch:*", type: "RECURRING", cronExpression: "0 30 22 * * MON,TUE,WED,THU", durationMinutes: 450,
  });
});

it("does not save a schedule without a day", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const { user, sent } = await open({ [`PUT ${API}/office`]: noContent });
  await user.click(click("Edit office"));
  await user.click(click("Mon"));
  await user.click(click("Tue"));
  await user.click(click("Save schedule"));
  await screen.findByText("Choose at least one day");
  expect(sent("PUT")).toHaveLength(0);
});

it("keeps what was not edited", async () => {
  const { user, sent } = await open({ [`PUT ${API}/sale`]: noContent, [`PUT ${API}/monthly`]: noContent });
  await user.click(click("Edit sale"));
  await user.click(click("Save schedule"));
  await waitFor(() => expect(sent("PUT")).toHaveLength(1));
  expect(sent("PUT")[0].body).toMatchObject({ type: "ONE_TIME", startTime: sale.startTime, endTime: sale.endTime, limits, priority: 5 });

  await user.click(click("Edit monthly"));
  fireEvent.change(screen.getByLabelText("Lasts, in minutes"), { target: { value: "90" } });
  await user.click(click("Save schedule"));
  await waitFor(() => expect(sent("PUT")).toHaveLength(2));
  expect(sent("PUT")[1].body).toMatchObject({ cronExpression: "0 0 0 1 * *", durationMinutes: 90, timezone: "Europe/Berlin" });
});

it("reads a start and end as local time, and shows why saving failed", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const { user, sent } = await open({ [`POST ${API}`]: () => json({ error: "A schedule needs a start and a later end" }, 400) });
  await user.click(click("Add a schedule"));
  await user.type(screen.getByLabelText("Name"), "launch");
  await user.type(screen.getByLabelText("Key or pattern"), "*");
  await user.click(screen.getByLabelText("When"));
  await user.click(await screen.findByRole("option", { name: "Once" }));
  fireEvent.change(screen.getByLabelText("Start, your local time"), { target: { value: "2099-03-01T09:30" } });
  fireEvent.change(screen.getByLabelText("End, your local time"), { target: { value: "2099-03-01T08:00" } });
  await user.click(click("Save schedule"));
  await screen.findByText("A schedule needs a start and a later end");
  expect(screen.getByRole("dialog")).toBeTruthy();
  expect(sent("POST")[0].body).toMatchObject({ type: "ONE_TIME", startTime: new Date(2099, 2, 1, 9, 30).toISOString() });
});

it("pauses, resumes, and deletes only after a confirmation", async () => {
  const { user, sent } = await open({
    [`POST ${API}/sale/deactivate`]: noContent, [`POST ${API}/monthly/activate`]: noContent, [`DELETE ${API}/sale`]: noContent,
  });
  await user.click(click("Pause sale"));
  await screen.findByText("sale paused");
  await user.click(click("Resume monthly"));
  await screen.findByText("monthly resumed");
  await user.click(click("Delete sale"));
  await user.click(click("Cancel"));
  expect(sent("DELETE")).toHaveLength(0);
  await user.click(click("Delete sale"));
  await user.click(click("Delete schedule"));
  await waitFor(() => expect(sent("DELETE")).toHaveLength(1));
});

it("sets an emergency limit", async () => {
  const { user, sent } = await open({ [`POST ${API}/emergency`]: noContent });
  await user.click(click("Set emergency limit"));
  await user.click(screen.getByLabelText("Ends after"));
  await user.click(await screen.findByRole("option", { name: "15 minutes" }));
  await user.click(click("Set emergency limit"));
  await screen.findByText("Emergency limit set");
  expect(sent("POST")[0].body).toEqual({ keyPattern: "*", duration: "PT15M", capacity: 100, refillRate: 10 });
});
