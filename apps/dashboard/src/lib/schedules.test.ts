import { expect, it } from "vitest";
import type { ScheduleResponse } from "@/types/scheduling";
import { DAYS, describeTimes, fromCron, toCron } from "./schedules";

it.each([
  [{ days: ["MON", "FRI"], from: "09:30", to: "17:00" }, "0 30 9 * * MON,FRI", 450],
  [{ days: DAYS, from: "22:00", to: "06:00" }, "0 0 22 * * *", 480],
  [{ days: ["SUN"], from: "00:00", to: "00:00" }, "0 0 0 * * SUN", 1440],
])("turns days and times into cron and back: %j", (weekly, cronExpression, durationMinutes) => {
  expect(toCron(weekly)).toEqual({ cronExpression, durationMinutes });
  expect(fromCron(cronExpression, durationMinutes)).toEqual(weekly);
});

it("leaves other cron expressions alone", () => {
  expect(fromCron("0 0 9-17 * * MON-FRI", 60)).toBeNull();
  expect(fromCron("0 0 9 1 * *", 60)).toBeNull();
  expect(fromCron("0 0 9 * * ABC", 60)).toBeNull();
  expect(fromCron("0 0 9 * * *", null)).toBeNull();
  expect(fromCron("0 0 9 * * *", 2000)).toBeNull();
});

it("says when a schedule applies", () => {
  const recurring = { type: "RECURRING", timezone: "UTC", cronExpression: "0 0 9 * * MON,TUE,WED,THU,FRI", durationMinutes: 480 } as ScheduleResponse;
  expect(describeTimes(recurring)).toBe("Mon to Fri, 09:00 to 17:00 (UTC)");
  expect(describeTimes({ ...recurring, cronExpression: "0 0 9 * * MON,WED" })).toBe("Mon, Wed, 09:00 to 17:00 (UTC)");
  expect(describeTimes({ ...recurring, cronExpression: "0 0 9 * * *" })).toBe("Every day, 09:00 to 17:00 (UTC)");
  expect(describeTimes({ ...recurring, cronExpression: "0 0 9 1 * *", durationMinutes: null })).toBe(
    "Cron 0 0 9 1 * *, each time for 1 min (UTC)",
  );
});
