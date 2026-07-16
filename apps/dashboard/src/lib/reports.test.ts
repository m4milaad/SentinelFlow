import { expect, it } from "vitest";
import type { TrafficReport } from "@/types/management";
import { keyRows, reportChanges, toSamples, trafficRows, warnings } from "./reports";

const key = (name: string | null, allowed: number, rejected: number) => ({ key: name, algorithm: "TOKEN_BUCKET", allowed, rejected });
const report = (change: Partial<TrafficReport>): TrafficReport => ({
  from: "2026-01-01T00:00:00Z",
  to: "2026-01-02T00:00:00Z",
  totals: { allowed: 150, rejected: 50 },
  previous: { allowed: 90, rejected: 10 },
  points: [{ at: "2026-01-01T00:00:00Z", seconds: 60, allowed: 120, rejected: 6 }],
  algorithms: [],
  keys: [],
  ...change,
});

it("shows points as requests per second", () => {
  expect(toSamples(report({}).points)).toEqual([{ at: Date.parse("2026-01-01T00:00:00Z"), allowed: 2, rejected: 0.1 }]);
});

it("compares requests and the rejected share with the period before", () => {
  const changes = reportChanges(report({}));
  expect(changes.requests).toBeCloseTo(100);
  expect(changes.rejected).toBeCloseTo(150); // 10% to 25%
  expect(reportChanges(report({ previous: null }))).toEqual({ requests: null, rejected: null });
  expect(reportChanges(report({ previous: { allowed: 0, rejected: 0 } }))).toEqual({ requests: null, rejected: null });
});

it("warns about keys that lose a fifth or more, but not about a handful of requests or the rest group", () => {
  const keys = [key("fine", 100, 24), key("few", 1, 9), key(null, 0, 500), key("fifth", 80, 20), key("worst", 10, 90)];
  expect(warnings(report({ keys }))).toEqual([
    { key: "worst", share: 0.9, rejected: 90 },
    { key: "fifth", share: 0.2, rejected: 20 },
  ]);
});

it("exports points and keys", () => {
  expect(trafficRows(report({}))[1]).toEqual(["2026-01-01T00:00:00Z", 60, 120, 6]);
  expect(keyRows(report({ keys: [key(null, 1, 2)] }))[1]).toEqual(["(all other keys)", "TOKEN_BUCKET", 1, 2]);
});
