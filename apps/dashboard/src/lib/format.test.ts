import { expect, it } from "vitest";
import { algorithmName, formatPercent, formatRate } from "./format";

it("names algorithms in both spellings and leaves unknown ones alone", () => {
  expect(algorithmName("TOKEN_BUCKET")).toBe("Token bucket");
  expect(algorithmName("leaky-bucket")).toBe("Leaky bucket");
  expect(algorithmName("NEW_ONE")).toBe("NEW_ONE");
});

it("does not show small shares as nothing, or divide by nothing", () => {
  expect(formatPercent(1, 100_000)).toBe("<0.1%");
  expect(formatPercent(0, 0)).toBe("0%");
  expect(formatPercent(1, 4)).toBe("25%");
});

it("keeps a decimal for slow traffic only", () => {
  expect(formatRate(0.5)).toBe((0.5).toLocaleString());
  expect(formatRate(12.6)).toBe("13");
});
