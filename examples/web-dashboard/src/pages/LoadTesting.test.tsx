import { screen, waitFor } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { defaultSettings } from "@/lib/loadTests";
import { openPage } from "@/test/app";
import { collectDownloads, json, noContent } from "@/test/server";

const state = (status: string) => ({
  id: "t1", settings: defaultSettings, status, startedAt: "2026-01-01T00:00:00Z", updatedAt: "2026-01-01T00:00:05Z",
  allowed: 75, rejected: 25, failed: 0, lastError: null, latency: { average: 1, p50: 1, p95: 2, p99: 3 }, perSecond: [],
});

it("checks the headers, starts a test, stops it and shows the result", async () => {
  const { user, sent, routes } = await openPage("/load-testing", "Load testing", {
    "GET /api/load-tests/current": noContent,
    "GET /api/load-tests/results": [],
    "GET /api/load-tests/setups": [],
    "POST /api/load-tests": state("RUNNING"),
    "POST /api/load-tests/t1/stop": noContent,
  });
  await user.type(screen.getByLabelText("Headers (optional)"), "broken");
  await user.click(screen.getByRole("button", { name: "Start load test" }));
  await screen.findByText(/Write headers as Name: value/);
  expect(sent("POST")).toHaveLength(0);

  await user.type(screen.getByLabelText("Headers (optional)"), ": yes");
  await user.click(screen.getByRole("button", { name: "Start load test" }));
  await screen.findByText("Testing load-test");
  expect(sent("POST")[0].body).toEqual({ ...defaultSettings, headers: { broken: "yes" } });

  routes["GET /api/load-tests/current"] = state("STOPPED");
  await user.click(screen.getByRole("button", { name: "Stop test" }));
  await waitFor(() => expect(screen.getByText("75% of the requests got through")).toBeTruthy(), { timeout: 4000 });
  expect(sent("POST", "/api/load-tests/t1/stop")).toHaveLength(1);
});

it("saves, loads and deletes a setup, and exports earlier results", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const files = collectDownloads();
  const peak = { name: "Peak", settings: { ...defaultSettings, rate: 900, headers: { "X-A": "1" } } };
  const { user, sent, routes } = await openPage("/load-testing", "Load testing", {
    "GET /api/load-tests/current": noContent,
    "GET /api/load-tests/results": [state("FINISHED")],
    "GET /api/load-tests/setups": [peak],
    "POST /api/load-tests/setups": () => json({ message: "Too many setups" }, 400),
    "POST /api/load-tests": () => json({ message: "Already running" }, 409),
    "DELETE /api/load-tests/setups": noContent,
  });
  await user.click(await screen.findByLabelText("Saved setup"));
  await user.click(await screen.findByRole("option", { name: "Peak" }));
  expect(screen.getByLabelText<HTMLInputElement>("Requests per second").value).toBe("900");
  expect(screen.getByLabelText<HTMLTextAreaElement>("Headers (optional)").value).toBe("X-A: 1");

  await user.click(screen.getByRole("button", { name: "Save" }));
  await screen.findByText("Too many setups");
  routes["POST /api/load-tests/setups"] = noContent;
  await user.click(screen.getByRole("button", { name: "Save" }));
  await screen.findByText("Peak saved");
  expect(sent("POST").at(-1)?.body).toEqual(peak);

  await user.click(screen.getByRole("button", { name: "Start load test" }));
  await screen.findByText("Already running");

  vi.stubGlobal("confirm", () => true);
  await user.click(screen.getByRole("button", { name: "Delete the setup Peak" }));
  await waitFor(() => expect(sent("DELETE")[0]?.query).toEqual({ name: "Peak" }));

  await user.click(screen.getByRole("button", { name: "Export CSV" }));
  expect(files[0][0]).toBe("load-tests.csv");
  expect(await files[0][1]).toContain("FINISHED,load-test,STEADY,100,10,10,1,2000,configured,,75,25,0,1,1,2,3");
});
