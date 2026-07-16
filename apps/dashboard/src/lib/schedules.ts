import type { ScheduleResponse } from "@/types/scheduling";

export const DAYS = ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"];

/** The same hours on some days of the week. Times like 09:30. */
export interface Weekly {
  days: string[];
  from: string;
  to: string;
}

const DAY = 24 * 60;
const minutes = (time: string) => Number(time.slice(0, 2)) * 60 + Number(time.slice(3, 5));
const clock = (total: number) =>
  `${String(Math.floor(total / 60) % 24).padStart(2, "0")}:${String(total % 60).padStart(2, "0")}`;

/** An end at or before the start is on the next day. */
export const toCron = ({ days, from, to }: Weekly) => {
  const start = minutes(from);
  const chosen = DAYS.filter((day) => days.includes(day));
  return {
    cronExpression: `0 ${start % 60} ${Math.floor(start / 60)} * * ${chosen.length === DAYS.length ? "*" : chosen.join(",")}`,
    durationMinutes: (minutes(to) - start + DAY) % DAY || DAY,
  };
};

/** Null for a cron expression that the day and time fields cannot show */
export const fromCron = (cron?: string | null, duration?: number | null): Weekly | null => {
  const match = /^0 (\d{1,2}) (\d{1,2}) \* \* (\*|[A-Z]{3}(?:,[A-Z]{3})*)$/.exec(cron ?? "");
  if (!match || !duration || duration > DAY) return null;
  const days = match[3] === "*" ? DAYS : match[3].split(",");
  if (!days.every((day) => DAYS.includes(day))) return null;
  const start = Number(match[2]) * 60 + Number(match[1]);
  return { days, from: clock(start), to: clock(start + duration) };
};

const dayName = (day: string) => day[0] + day.slice(1).toLowerCase();

const describeDays = (days: string[]) => {
  if (days.length === DAYS.length) return "Every day";
  const first = DAYS.indexOf(days[0]);
  const inARow = days.every((day, i) => day === DAYS[first + i]);
  return inARow && days.length > 2
    ? `${dayName(days[0])} to ${dayName(days[days.length - 1])}`
    : days.map(dayName).join(", ");
};

const dateTime = (iso: string) => new Date(iso).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" });

export const describeTimes = (schedule: ScheduleResponse) => {
  if (schedule.type !== "RECURRING") {
    return `${dateTime(schedule.startTime ?? "")} until ${dateTime(schedule.endTime ?? "")}`;
  }
  const weekly = fromCron(schedule.cronExpression, schedule.durationMinutes);
  const times = weekly
    ? `${describeDays(weekly.days)}, ${weekly.from} to ${weekly.to}`
    : `Cron ${schedule.cronExpression}, each time for ${schedule.durationMinutes ?? 1} min`;
  return `${times} (${schedule.timezone})`;
};
