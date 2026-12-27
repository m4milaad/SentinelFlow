import { act, screen, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { json } from "@/test/server";
import { openPage } from "@/test/app";

const metrics = (allowed: number, denied: number) => ({
  keyMetrics: { "user:1": { allowedRequests: allowed, deniedRequests: denied, lastAccessTime: 0 } },
  totalAllowedRequests: allowed,
  totalDeniedRequests: denied,
  redisConnected: true,
});

const card = (label: string) => within(screen.getAllByText(label)[0].parentElement!.parentElement!);

it("shows the traffic between two polls, and says so when the server is gone", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  vi.spyOn(console, "error").mockImplementation(() => {});
  let answer = json(metrics(100, 0));
  await openPage("/", "Dashboard", {
    "GET /metrics": () => answer.clone(),
    "GET /admin/keys": { keys: [{ key: "user:1", capacity: 25, algorithm: "TOKEN_BUCKET", lastAccessTime: 0, active: true }] },
  });
  await screen.findByText("of 1 active keys");

  answer = json(metrics(115, 5)); // 20 requests in 5 seconds, a quarter of them rejected
  await act(() => vi.advanceTimersByTimeAsync(5000));
  // The numbers count up to it
  expect(await card("Requests per second").findByText("4", {}, { timeout: 3000 })).toBeTruthy();
  expect(await card("Rejected").findByText("25%", {}, { timeout: 3000 })).toBeTruthy();
  expect(screen.queryByRole("alert")).toBeNull();

  answer = json({}, 503);
  await act(() => vi.advanceTimersByTimeAsync(5000));
  expect(screen.getByRole("alert").textContent).toContain("Lost the connection");
});
