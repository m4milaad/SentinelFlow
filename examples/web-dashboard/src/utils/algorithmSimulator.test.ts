import { describe, expect, it, vi } from "vitest";
import type { AlgorithmType } from "@/types/algorithms";
import { AlgorithmSimulator, generateTrafficPattern } from "./algorithmSimulator";

const start = (algorithm: AlgorithmType, config = { capacity: 3, refillRate: 1, timeWindow: 10 }) => {
  const simulator = new AlgorithmSimulator(config);
  simulator.initialize([algorithm]);
  /** Which of `count` requests at that moment get through */
  return (at: number, count = 1) =>
    Array.from({ length: count }, () => simulator.processRequest(algorithm, at)).filter((r) => r.allowed).length;
};

describe.each<AlgorithmType>(["token-bucket", "sliding-window", "fixed-window", "leaky-bucket"])("%s", (algorithm) => {
  it("lets the capacity through at once and rejects the rest", () => {
    expect(start(algorithm)(0, 5)).toBe(3);
  });
});

it("token bucket refills with time, up to the capacity", () => {
  const send = start("token-bucket");
  send(0, 3);
  expect(send(500)).toBe(0);
  expect(send(2000, 5)).toBe(2);
  expect(send(60_000, 5)).toBe(3);
});

it("leaky bucket makes room with time, down to empty", () => {
  const send = start("leaky-bucket");
  send(0, 3);
  expect(send(1000, 5)).toBe(1);
  expect(send(60_000, 5)).toBe(3);
});

it("sliding window frees each request exactly one window later", () => {
  const send = start("sliding-window");
  send(0, 1);
  send(5000, 2);
  expect(send(9999)).toBe(0);
  expect(send(10_000, 3)).toBe(1);
});

it("fixed window starts again at the window border", () => {
  const send = start("fixed-window");
  expect(send(9999, 5)).toBe(3);
  expect(send(10_000, 5)).toBe(3);
});

it("rejects an algorithm that was not started", () => {
  expect(new AlgorithmSimulator({ capacity: 1, refillRate: 1, timeWindow: 1 }).processRequest("token-bucket", 0).allowed).toBe(false);
});

it("makes the three traffic patterns", () => {
  expect(generateTrafficPattern("steady", 1)).toBe(3);
  expect([9, 10, 11, 30].map((time) => generateTrafficPattern("spike", time))).toEqual([1, 50, 1, 50]);
  vi.spyOn(Math, "random").mockReturnValueOnce(0.5).mockReturnValueOnce(0.9).mockReturnValueOnce(0);
  expect(generateTrafficPattern("bursty", 1)).toBe(1);
  expect(generateTrafficPattern("bursty", 1)).toBe(5);
});
