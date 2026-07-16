import { expect, it } from "vitest";
import { planDemo } from "./algorithmDemo";

const passed = (algorithm: string) => planDemo(algorithm).map(({ place }) => place !== null);

it("rejects what does not fit, and frees places the way each algorithm does", () => {
  const burst = [true, true, true, true, false, false];
  expect(passed("token-bucket")).toEqual([...burst, true, true]);
  expect(passed("leaky-bucket")).toEqual([...burst, true, true]);
  expect(passed("fixed-window")).toEqual([...burst, true, true]);
  // The first request is still within the window when the seventh comes
  expect(passed("sliding-window")).toEqual([...burst, false, true]);
});
