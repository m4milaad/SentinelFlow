import { expect, it } from "vitest";
import { limitText, matchesPattern, resolveLimit } from "./limits";

it.each([
  ["user:1", "user:*", true],
  ["user:", "user:*", true],
  ["admin:1", "user:*", false],
  ["api:v1:read", "api:*:read", true],
  ["api:read", "api:*:read", false],
  ["a-b-c", "*b*", true],
  ["a1b2c", "a*b*c", true],
  ["a1c2b", "a*b*c", false],
  ["aba", "ab*ba", false],
  ["user.1", "user?1", false],
  ["exact", "exact", true],
  ["exactly", "exact", false],
])("matches %s against %s: %s", (key, pattern, expected) => {
  expect(matchesPattern(key, pattern)).toBe(expected);
});

const limit = (capacity: number) => ({ capacity, refillRate: 1, algorithm: "FIXED_WINDOW" });
const config = {
  capacity: 10,
  refillRate: 2,
  cleanupIntervalMs: 1000,
  algorithm: "TOKEN_BUCKET",
  keyConfigs: { "user:1": limit(100) },
  patternConfigs: { "user:*": limit(20), "user:vip:*": limit(50), "zero:*": { capacity: 0, refillRate: 0 } },
};

it("takes the exact key first, then the longest pattern, then the default", () => {
  expect(resolveLimit("user:1", config)).toMatchObject({ source: "key", capacity: 100 });
  expect(resolveLimit("user:vip:1", config)).toMatchObject({ source: "pattern", pattern: "user:vip:*", capacity: 50 });
  expect(resolveLimit("user:2", config)).toMatchObject({ source: "pattern", pattern: "user:*", capacity: 20 });
  expect(resolveLimit("other", config)).toEqual({ source: "default", capacity: 10, refillRate: 2, algorithm: "TOKEN_BUCKET" });
});

it("takes the default window only together with the default algorithm", () => {
  const daily = { ...config, algorithm: "FIXED_WINDOW", windowSeconds: 86_400 };
  expect(limitText(resolveLimit("zero:1", daily))).toBe("10 per day");
  expect(limitText(resolveLimit("user:1", daily))).toBe("100 per minute");
});

it.each([
  ["SLIDING_WINDOW", null, "1,000 per second"],
  ["SLIDING_WINDOW", 7200, "1,000 per 2 hours"],
  ["FIXED_WINDOW", 90, "1,000 per 90 seconds"],
  ["FIXED_WINDOW", 2_592_000, "1,000 per 30 days"],
  ["TOKEN_BUCKET", 3600, "1,000 at once, 5 per second"],
])("describes %s with window %s", (algorithm, windowSeconds, text) => {
  expect(limitText({ capacity: 1000, refillRate: 5, algorithm, windowSeconds })).toBe(text);
});

it("fills values the server sends as 0 from the default limit", () => {
  expect(resolveLimit("zero:1", config)).toMatchObject({ capacity: 10, refillRate: 2, algorithm: "TOKEN_BUCKET" });
});
