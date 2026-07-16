import { act, render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { json, mockServer } from "@/test/server";
import { AppProvider, useApp } from "./AppContext";

const Shown = () => {
  const { isConnected, samples, realtimeMetrics } = useApp();
  return <p>{`${isConnected} ${samples.length} ${realtimeMetrics?.totalAllowedRequests ?? "-"}`}</p>;
};
const open = () => render(<AppProvider><Shown /></AppProvider>);
const metrics = (total: number) => ({ keyMetrics: {}, totalAllowedRequests: total, totalDeniedRequests: 0, redisConnected: true });
const wait = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms));

it("asks again only after the answer, so answers cannot overtake each other", async () => {
  vi.useFakeTimers();
  let answer: (body: unknown) => void = () => {};
  const server = mockServer({ "GET /metrics": () => new Promise((resolve) => (answer = resolve)) });
  open();
  await wait(12_000);
  expect(server.sent("GET")).toHaveLength(1);

  await act(() => Promise.resolve(answer(metrics(1))));
  await wait(5000);
  expect(server.sent("GET")).toHaveLength(2);
});

it("keeps asking after a failure, and stops when it is closed", async () => {
  vi.useFakeTimers();
  vi.spyOn(console, "error").mockImplementation(() => {});
  const server = mockServer({ "GET /metrics": () => json({}, 500) });
  const page = open();
  await wait(0);
  expect(screen.getByText("false 0 -")).toBeTruthy();

  server.routes["GET /metrics"] = metrics(2);
  await wait(5000);
  expect(screen.getByText("true 0 2")).toBeTruthy();
  await wait(5000);
  expect(screen.getByText("true 1 2")).toBeTruthy();

  page.unmount();
  await wait(20_000);
  expect(server.sent("GET")).toHaveLength(3);
});

it("asks no more when closed while an answer is on its way", async () => {
  vi.useFakeTimers();
  let answer: (body: unknown) => void = () => {};
  const server = mockServer({ "GET /metrics": () => new Promise((resolve) => (answer = resolve)) });
  open().unmount();
  await act(() => Promise.resolve(answer(metrics(1))));
  await wait(20_000);
  expect(server.sent("GET")).toHaveLength(1);
});

it("does not ask when refreshing was switched off", () => {
  localStorage.setItem("appPreferences", JSON.stringify({ autoRefresh: false }));
  const server = mockServer({});
  open();
  expect(server.sent("GET")).toHaveLength(0);
});
