import type { RateLimiterConfig } from "@/services/rateLimiterApi";

export interface Limit {
  capacity: number;
  refillRate: number;
  algorithm: string;
  /** Counts, but lets every request through */
  testMode?: boolean;
}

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

/** Same order as ConfigurationResolver on the server, without schedules and overrides. */
export const resolveLimit = (key: string, config: RateLimiterConfig): ResolvedLimit => {
  const withDefaults = (limit: Partial<Limit>): Limit => ({
    capacity: limit.capacity || config.capacity,
    refillRate: limit.refillRate || config.refillRate,
    algorithm: limit.algorithm || config.algorithm,
    testMode: limit.testMode, // not taken from the default limit, as on the server
  });

  const own = config.keyConfigs?.[key];
  if (own) return { ...withDefaults(own), source: "key" };

  const [match] = Object.entries(config.patternConfigs ?? {})
    .filter(([pattern]) => matchesPattern(key, pattern))
    .sort(([a], [b]) => b.length - a.length || (a < b ? 1 : -1));
  if (match) return { ...withDefaults(match[1]), source: "pattern", pattern: match[0] };

  return { ...withDefaults(config), source: "default" };
};
