import { expect, it } from "vitest";
import { compareMetrics, minuteChange } from "./traffic";

const metrics = (keys: Record<string, [number, number]>) => ({
  redisConnected: true,
  totalAllowedRequests: Object.values(keys).reduce((sum, [allowed]) => sum + allowed, 0),
  totalDeniedRequests: Object.values(keys).reduce((sum, [, denied]) => sum + denied, 0),
  keyMetrics: Object.fromEntries(
    Object.entries(keys).map(([key, [allowedRequests, deniedRequests]]) => [key, { allowedRequests, deniedRequests, lastAccessTime: 0 }]),
  ),
});

it("turns running totals into requests per second and lists what changed, most rejections first", () => {
  const { sample, activity } = compareMetrics(
    { at: 0, metrics: metrics({ a: [10, 0], idle: [5, 5] }) },
    { at: 5000, metrics: metrics({ a: [30, 0], idle: [5, 5], b: [0, 10] }) },
  );
  expect(sample).toEqual({ at: 5000, allowed: 4, rejected: 2 });
  expect(activity.map(({ key, allowed, rejected }) => [key, allowed, rejected])).toEqual([["b", 0, 10], ["a", 20, 0]]);
});

it("does not go negative when a server restart sets the totals back to 0", () => {
  const { sample, activity } = compareMetrics(
    { at: 0, metrics: metrics({ a: [100, 50] }) },
    { at: 1000, metrics: metrics({ a: [3, 1] }) },
  );
  expect(sample).toMatchObject({ allowed: 3, rejected: 1 });
  expect(activity[0]).toMatchObject({ allowed: 3, rejected: 1 });
});

it("compares the last minute with the one before, only when both are known", () => {
  const samples = (count: number, allowed: number) => Array.from({ length: count }, () => ({ at: 0, allowed, rejected: 0 }));
  const value = (s: { allowed: number }) => s.allowed;
  expect(minuteChange(samples(23, 1), value)).toBeNull();
  expect(minuteChange([...samples(12, 0), ...samples(12, 5)], value)).toBeNull();
  expect(minuteChange([...samples(12, 10), ...samples(12, 15)], value)).toBeCloseTo(50);
});
