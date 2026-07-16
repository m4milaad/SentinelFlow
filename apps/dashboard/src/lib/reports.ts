import type { Sample } from "@/lib/traffic";
import type { Totals, TrafficPoint, TrafficReport } from "@/types/management";
import type { Cell } from "./csv";

export const toSamples = (points: TrafficPoint[]): Sample[] =>
  points.map(({ at, seconds, allowed, rejected }) => ({
    at: Date.parse(at),
    allowed: allowed / seconds,
    rejected: rejected / seconds,
  }));

const requests = ({ allowed, rejected }: Totals) => allowed + rejected;
const share = (totals: Totals) => (requests(totals) > 0 ? totals.rejected / requests(totals) : 0);
const change = (now: number, before: number) => (before > 0 ? (now / before - 1) * 100 : null);

/** Percent against the period before, null when there is nothing to compare with. */
export const reportChanges = ({ totals, previous }: TrafficReport) => ({
  requests: previous && change(requests(totals), requests(previous)),
  rejected: previous && change(share(totals), share(previous)),
});

export interface Warning {
  key: string;
  share: number;
  rejected: number;
}

/** Keys that lose at least a fifth of their requests, the most rejected ones first. */
export const warnings = (report: TrafficReport): Warning[] =>
  report.keys
    .flatMap((row) => (row.key !== null && row.rejected >= 10 && share(row) >= 0.2
      ? [{ key: row.key, share: share(row), rejected: row.rejected }]
      : []))
    .sort((a, b) => b.rejected - a.rejected)
    .slice(0, 6);

export const trafficRows = (report: TrafficReport): Cell[][] => [
  ["from", "seconds", "allowed", "rejected"],
  ...report.points.map((p) => [p.at, p.seconds, p.allowed, p.rejected]),
];

export const keyRows = (report: TrafficReport): Cell[][] => [
  ["key", "algorithm", "allowed", "rejected"],
  ...report.keys.map((k) => [k.key ?? "(all other keys)", k.algorithm, k.allowed, k.rejected]),
];
