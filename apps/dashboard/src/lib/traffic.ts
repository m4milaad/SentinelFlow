import type { SystemMetrics } from "@/services/rateLimiterApi";

/** 5 minutes at one poll every 5 seconds */
export const MAX_SAMPLES = 60;

export interface Sample {
  at: number;
  allowed: number;
  rejected: number;
}

export interface KeyActivity {
  at: number;
  key: string;
  allowed: number;
  rejected: number;
}

interface Poll {
  at: number;
  metrics: SystemMetrics;
}

/** The server only has running totals. The difference between two polls is the traffic in between. */
export const compareMetrics = (previous: Poll, current: Poll): { sample: Sample; activity: KeyActivity[] } => {
  const seconds = Math.max(0.001, (current.at - previous.at) / 1000);
  // Totals start at 0 again after a server restart
  const grown = (now: number, before = 0) => (now >= before ? now - before : now);

  return {
    sample: {
      at: current.at,
      allowed: grown(current.metrics.totalAllowedRequests, previous.metrics.totalAllowedRequests) / seconds,
      rejected: grown(current.metrics.totalDeniedRequests, previous.metrics.totalDeniedRequests) / seconds,
    },
    activity: Object.entries(current.metrics.keyMetrics)
      .map(([key, metric]) => {
        const before = previous.metrics.keyMetrics[key];
        return {
          at: current.at,
          key,
          allowed: grown(metric.allowedRequests, before?.allowedRequests),
          rejected: grown(metric.deniedRequests, before?.deniedRequests),
        };
      })
      .filter(({ allowed, rejected }) => allowed + rejected > 0)
      .sort((a, b) => b.rejected - a.rejected || b.allowed - a.allowed),
  };
};

const MINUTE = 12; // samples

const average = (samples: Sample[], value: (sample: Sample) => number) =>
  samples.reduce((sum, sample) => sum + value(sample), 0) / samples.length;

/** Change in percent of the last minute against the minute before, or null when that is not known. */
export const minuteChange = (samples: Sample[], value: (sample: Sample) => number): number | null => {
  if (samples.length < 2 * MINUTE) return null;
  const before = average(samples.slice(-2 * MINUTE, -MINUTE), value);
  return before > 0 ? (average(samples.slice(-MINUTE), value) / before - 1) * 100 : null;
};
