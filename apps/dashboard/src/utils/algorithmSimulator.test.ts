import { describe, expect, it, vi } from "vitest";
import type { AlgorithmConfig, AlgorithmType } from "@/types/algorithms";
import { createLimiter, generateTrafficPattern } from "./algorithmSimulator";

/** [time in ms, allowed?, what is left, or the wait in ms when refused] */
type Step = [number, boolean, number];

// Worked out from TokenBucket, LeakyBucket, FixedWindow, SlidingWindow and CompositeRateLimiter on the server
const bucketSteps: Step[] = [
  [0, true, 2], [0, true, 1], [0, true, 0], [0, false, 500],
  [250, false, 250], [500, true, 0], // half a second gives one back
  [60_000, true, 2], // never more than the capacity
];
const sequences: [string, AlgorithmType, AlgorithmConfig, Step[]][] = [
  ["token bucket", "token-bucket", { capacity: 3, refillRate: 2 }, bucketSteps],
  ["leaky bucket, which never queues", "leaky-bucket", { capacity: 3, refillRate: 2 }, bucketSteps],
  ["fixed window on the clock", "fixed-window", { capacity: 2, refillRate: 1, timeWindow: 10 }, [
    [9000, true, 1], [9000, true, 0], [9999, false, 1], [10_000, true, 1], [25_000, true, 1],
  ]],
  ["fixed window of the usual minute", "fixed-window", { capacity: 1, refillRate: 1 }, [
    [1000, true, 0], [59_999, false, 1], [60_000, true, 0],
  ]],
  ["sliding window, slices of 100 ms", "sliding-window", { capacity: 3, refillRate: 1, timeWindow: 6 }, [
    [0, true, 2], [50, true, 1], [3000, true, 0], [3000, false, 3051],
    [6000, false, 51], // the first one leaves with the newest of its slice
    [6050, false, 1], [6051, true, 1],
  ]],
  ["sliding window of the usual second", "sliding-window", { capacity: 1, refillRate: 1 }, [
    [0, true, 0], [1000, false, 1], [1001, true, 0],
  ]],
  ["composite: a bucket and half of it per second", "composite", { capacity: 4, refillRate: 1 }, [
    [0, true, 1], [0, true, 0], [0, false, 1001],
    [1001, true, 1], [1001, true, 0], [1001, false, 1001], // the refusals took nothing from the bucket
    [2002, true, 1], [2002, true, 0], [2002, false, 1001],
  ]],
  ["composite of one", "composite", { capacity: 1, refillRate: 1, timeWindow: 30 }, [
    [0, true, 0], [500, false, 501], [1001, true, 0],
  ]],
];

it.each(sequences)("%s", (_, algorithm, config, steps) => {
  const limiter = createLimiter(algorithm, config);
  const answers = steps.map(([at]): Step => {
    const { allowed, remaining, retryAfterMs } = limiter(at);
    return [at, allowed, allowed ? remaining : retryAfterMs];
  });
  expect(answers).toEqual(steps);
});

it.each<AlgorithmType>(["token-bucket", "leaky-bucket", "sliding-window", "fixed-window", "composite"])(
  "%s only looks when asked not to charge",
  (algorithm) => {
    const limiter = createLimiter(algorithm, { capacity: 2, refillRate: 1 });
    limiter(0, false);
    limiter(0, false);
    expect(limiter(0)).toEqual({ allowed: true, remaining: algorithm === "composite" ? 0 : 1, retryAfterMs: 0 });
  },
);

/** The same numbers in [0, 1) every run */
const seeded = (seed: number) => () => (seed = (seed * 48_271) % 2_147_483_647) / 2_147_483_647;

describe.each<AlgorithmType>(["token-bucket", "leaky-bucket", "sliding-window", "fixed-window", "composite"])(
  "%s",
  (algorithm) => {
    it("never lets more through than its limit, whatever the traffic", () => {
      const random = seeded(7);
      const capacity = 5;
      const rate = 3;
      const windowMs = algorithm === "composite" ? 1000 : 2000;
      const limiter = createLimiter(algorithm, { capacity, refillRate: rate, timeWindow: 2 });
      const passed: number[] = [];
      for (let now = 0, i = 0; i < 2000; i++) {
        now += random() < 0.5 ? 0 : Math.floor(random() * 700);
        if (limiter(now).allowed) passed.push(now);
      }
      expect(passed.length).toBeGreaterThan(100);

      const broken = passed.some((at, j) => {
        const until = passed.slice(0, j + 1);
        const refilled = until.some((from, i) => j - i + 1 > capacity + (rate * (at - from)) / 1000 + 1e-6);
        const inWindow = until.filter((from) => from >= at - windowMs).length;
        const inSameWindow = until.filter((from) => Math.floor(from / windowMs) === Math.floor(at / windowMs)).length;
        if (algorithm === "sliding-window") return inWindow > capacity;
        if (algorithm === "fixed-window") return inSameWindow > capacity;
        if (algorithm === "composite") return refilled || inWindow > Math.floor(capacity / 2);
        return refilled;
      });
      expect(broken).toBe(false);
    });
  },
);

it("makes the three traffic patterns", () => {
  expect(generateTrafficPattern("steady", 1)).toBe(3);
  expect([9, 10, 11, 30].map((time) => generateTrafficPattern("spike", time))).toEqual([1, 50, 1, 50]);
  vi.spyOn(Math, "random").mockReturnValueOnce(0.5).mockReturnValueOnce(0.9).mockReturnValueOnce(0);
  expect(generateTrafficPattern("bursty", 1)).toBe(1);
  expect(generateTrafficPattern("bursty", 1)).toBe(5);
});
