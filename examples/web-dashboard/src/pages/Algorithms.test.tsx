import { act, screen, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { openPage } from "@/test/app";

it("sends the same traffic through each chosen algorithm and starts over when a setting changes", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  const { user } = await openPage("/algorithms", "Algorithms");
  const result = (name: string) => within(screen.getByRole("heading", { level: 2, name }).closest("section")!);

  await user.click(screen.getByRole("button", { name: "Start simulation" }));
  // 10 seconds at 4x. The spike: 9 single requests, then 50 at once against a capacity of 20
  await act(() => vi.advanceTimersByTimeAsync(2500));
  expect(result("Token bucket").getByText(/ of 59 requests/)).toBeTruthy();
  expect(result("Fixed window").getByText("got through, 29 of 59 requests")).toBeTruthy();

  await user.click(screen.getByRole("checkbox", { name: /^Token bucket/ }));
  expect(screen.queryByRole("heading", { level: 2, name: "Token bucket" })).toBeNull();
  expect(result("Fixed window").getByText(/^Start the simulation/)).toBeTruthy();

  await user.click(screen.getByRole("checkbox", { name: /^Fixed window/ }));
  expect(screen.getByText("Choose at least one algorithm to compare.")).toBeTruthy();
});

it("explains an algorithm", async () => {
  const { user } = await openPage("/algorithms", "Algorithms");
  await user.click(screen.getByRole("button", { name: "How Leaky bucket works" }));
  expect(within(screen.getByRole("dialog")).getByRole("heading", { name: "How it works" })).toBeTruthy();
});
