import type { RateLimiterConfig } from "@/services/rateLimiterApi";

export interface Limit {
  capacity: number;
  refillRate: number;
  algorithm: string;
  /** Counts, but lets every request through */
  testMode?: boolean;
  /** Only for algorithms with windows. Missing for their usual length */
  windowSeconds?: number | null;
}

/** Same as RateLimitAlgorithm on the server. */
const usualWindows: Record<string, number> = { SLIDING_WINDOW: 1, FIXED_WINDOW: 60 };

/** Undefined for algorithms that refill instead. */
export const windowOf = ({ algorithm, windowSeconds }: Pick<Limit, "algorithm" | "windowSeconds">): number | undefined =>
  usualWindows[algorithm] && (windowSeconds || usualWindows[algorithm]);

const units = [
  [86_400, "day"],
  [3600, "hour"],
  [60, "minute"],
  [1, "second"],
] as const;

/** 60 is "minute", 7200 is "2 hours". */
export const windowText = (seconds: number): string => {
  const [length, unit] = units.find(([length]) => seconds % length === 0)!;
  const count = seconds / length;
  return count === 1 ? unit : `${count.toLocaleString()} ${unit}s`;
};

export const refillText = (limit: Limit): string => {
  const seconds = windowOf(limit);
  return seconds ? `per ${windowText(seconds)}` : `${limit.refillRate.toLocaleString()} per second`;
};

export const limitText = (limit: Limit): string =>
  `${limit.capacity.toLocaleString()}${windowOf(limit) ? " " : " at once, "}${refillText(limit)}`;

export interface ResolvedLimit extends Limit {
  source: "key" | "pattern" | "default";
  /** The matching pattern, for source "pattern" */
  pattern?: string;
}

/** Same rule as WildcardPatternMatcher on the server: "*" stands for any text, everything else is literal. */
export const matchesPattern = (key: string, pattern: string): boolean => {
  const parts = pattern.split("*");
  if (parts.length === 1) return key === pattern;
  const first = parts[0];
  const last = parts[parts.length - 1];
  if (key.length < first.length + last.length || !key.startsWith(first) || !key.endsWith(last)) return false;

  const end = key.length - last.length;
  let position = first.length;
  for (const part of parts.slice(1, -1)) {
    const found = key.indexOf(part, position);
    if (found === -1 || found + part.length > end) return false;
    position = found + part.length;
  }
  return true;
};

export const withDefaults = (limit: Partial<Limit>, defaults: Limit): Limit => ({
  capacity: limit.capacity || defaults.capacity,
  refillRate: limit.refillRate || defaults.refillRate,
  algorithm: limit.algorithm || defaults.algorithm,
  testMode: limit.testMode, // not taken from the default limit, as on the server
  // The window belongs to the algorithm
  windowSeconds: limit.windowSeconds ?? (limit.algorithm ? undefined : defaults.windowSeconds) ?? undefined,
});

/** Same order as ConfigurationResolver on the server, without schedules and overrides. */
export const resolveLimit = (key: string, config: RateLimiterConfig): ResolvedLimit => {
  const own = config.keyConfigs?.[key];
  if (own) return { ...withDefaults(own, config), source: "key" };

  const [match] = Object.entries(config.patternConfigs ?? {})
    .filter(([pattern]) => matchesPattern(key, pattern))
    .sort(([a], [b]) => b.length - a.length || (a < b ? 1 : -1));
  if (match) return { ...withDefaults(match[1], config), source: "pattern", pattern: match[0] };

  return { ...withDefaults(config, config), source: "default" };
};
