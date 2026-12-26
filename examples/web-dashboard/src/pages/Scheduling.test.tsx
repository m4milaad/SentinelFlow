import { fireEvent, screen, waitFor } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { openPage } from "@/test/app";
import { json, noContent } from "@/test/server";

const API = "/api/ratelimit/schedule";
const schedule = {
  name: "sale", keyPattern: "user:*", type: "ONE_TIME", timezone: "UTC", active: true, enabled: true, priority: 5,
  startTime: "2099-01-01T10:00:00.000Z", endTime: "2099-01-02T10:00:00.000Z",
  limits: { capacity: 500, refillRate: 50, algorithm: "TOKEN_BUCKET" },
};
const open = async (routes = {}) => {
  const page = await openPage("/scheduling", "Scheduling", { [`GET ${API}`]: [schedule], ...routes });
  await screen.findByText("for user:*");
  return page;
};

it("adds a repeating schedule", async () => {
  const { user, sent } = await open({ [`POST ${API}`]: noContent });
  await user.click(screen.getByRole("button", { name: "Add a schedule" }));
  await user.type(screen.getByLabelText("Name"), "office");
  await user.type(screen.getByLabelText("Key or pattern"), "api:*");
  await user.click(screen.getByRole("button", { name: /^(Add|Save)/ }));
  await waitFor(() => expect(sent("POST")).toHaveLength(1));
  expect(sent("POST")[0].body).toMatchObject({ name: "office", keyPattern: "api:*", type: "RECURRING", limits: { capacity: 100 } });
});

it("keeps the times of a schedule that is edited", async () => {
  const { user, sent } = await open({ [`PUT ${API}/sale`]: noContent });
  await user.click(screen.getByRole("button", { name: "Edit sale" }));
  await user.click(screen.getByRole("button", { name: /^Save/ }));
  await waitFor(() => expect(sent("PUT")).toHaveLength(1));
  expect(sent("PUT")[0].body).toMatchObject({ startTime: schedule.startTime, endTime: schedule.endTime, limits: schedule.limits, priority: 5 });
});

it("pauses a schedule, and deletes it only after a confirmation", async () => {
  const { user, sent } = await open({ [`POST ${API}/sale/deactivate`]: noContent, [`DELETE ${API}/sale`]: noContent });
  await user.click(screen.getByRole("button", { name: "Pause sale" }));
  await screen.findByText("sale paused");
  const confirm = vi.fn().mockReturnValueOnce(false).mockReturnValueOnce(true);
  vi.stubGlobal("confirm", confirm);
  await user.click(screen.getByRole("button", { name: "Delete sale" }));
  expect(sent("DELETE")).toHaveLength(0);
  await user.click(screen.getByRole("button", { name: "Delete sale" }));
  await waitFor(() => expect(sent("DELETE")).toHaveLength(1));
});

it("sets an emergency limit", async () => {
  const { user, sent } = await open({ [`POST ${API}/emergency`]: noContent });
  await user.click(screen.getByRole("button", { name: "Set emergency limit" }));
  await user.selectOptions(screen.getByLabelText("Ends after"), "15 minutes");
  await user.click(screen.getByRole("button", { name: "Set emergency limit" }));
  await screen.findByText("Emergency limit set");
  expect(sent("POST")[0].body).toMatchObject({ keyPattern: "*", duration: "PT15M", capacity: 100, refillRate: 10 });
});

it("reads the start and end of a one-time schedule as local time, and stays open when saving fails", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const { user, sent } = await open({ [`POST ${API}`]: () => json({}, 400) });
  await user.click(screen.getByRole("button", { name: "Add a schedule" }));
  await user.type(screen.getByLabelText("Name"), "launch");
  await user.type(screen.getByLabelText("Key or pattern"), "*");
  await user.click(screen.getByLabelText("Repeats"));
  await user.click(await screen.findByRole("option", { name: "Once" }));
  fireEvent.change(screen.getByLabelText("Start, your local time"), { target: { value: "2099-03-01T09:30" } });
  fireEvent.change(screen.getByLabelText("End, your local time"), { target: { value: "2099-03-01T18:00" } });
  await user.click(screen.getByRole("button", { name: /^(Add|Save)/ }));
  await screen.findByText("The schedule was not saved");
  expect(screen.getByRole("dialog")).toBeTruthy();
  expect(sent("POST")[0].body).toMatchObject({
    type: "ONE_TIME", startTime: new Date(2099, 2, 1, 9, 30).toISOString(), endTime: new Date(2099, 2, 1, 18).toISOString(),
  });
});
