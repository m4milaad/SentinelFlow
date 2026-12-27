import { screen, waitFor } from "@testing-library/react";
import { expect, it } from "vitest";
import { openPage } from "@/test/app";
import { noContent } from "@/test/server";

const API = "/api/ratelimit/adaptive";
const status = (key: string, mode: string) => ({
  key,
  currentLimits: { capacity: 40, refillRate: 4 },
  adaptiveStatus: { mode, confidence: 0.8, recommendedLimits: { capacity: 40, refillRate: 4 }, reasoning: { load: `Why ${key}` } },
  timestamp: "2026-01-01T00:00:00Z",
});

it("lists changed keys first, sets an override and removes one", async () => {
  const { user, sent } = await openPage("/adaptive", "Adaptive limits", {
    "GET /admin/keys": { keys: [{ key: "plain" }] },
    [`GET ${API}/config`]: {
      enabled: true, evaluationIntervalMs: 300_000, minConfidenceThreshold: 0.7, maxAdjustmentFactor: 2, minCapacity: 10, maxCapacity: 900,
    },
    [`GET ${API}/health`]: [{ keys: "shop:*", instance: "a", cpuUtilization: 0.91, errorRate: null, responseTimeP95Ms: 12.4, reportedAt: "2026-01-01T00:00:00Z" }],
    [`GET ${API}/overrides`]: ["z-fixed"],
    [`GET ${API}/plain/status`]: status("plain", "STATIC"),
    [`GET ${API}/z-fixed/status`]: status("z-fixed", "OVERRIDE"),
    [`POST ${API}/plain/override`]: noContent,
    [`DELETE ${API}/z-fixed/override`]: noContent,
  });
  await screen.findByText("z-fixed");
  expect(screen.getAllByText(/^Why /).map((cell) => cell.textContent)).toEqual(["Why z-fixed", "Why plain"]);

  expect(screen.getByRole("row", { name: "shop:* a 91% Unknown 12 ms" })).toBeTruthy();

  await user.click(screen.getByRole("button", { name: "Override" }));
  const capacity = screen.getByLabelText<HTMLInputElement>("Capacity");
  expect(capacity.value).toBe("40");
  await user.clear(capacity);
  await user.type(capacity, "15");
  await user.type(screen.getByLabelText("Reason"), "Attack");
  await user.click(screen.getByRole("button", { name: "Set override" }));
  await waitFor(() => expect(sent("POST")[0]?.body).toEqual({ capacity: 15, refillRate: 4, reason: "Attack" }));

  await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
  await user.click(screen.getByRole("button", { name: "Remove override" }));
  await waitFor(() => expect(sent("DELETE")).toHaveLength(1));
});
