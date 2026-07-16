import { windowOf } from "@/lib/limits";
import type { AlgorithmConfig, AlgorithmType, TrafficPattern } from "@/types/algorithms";

export interface Verdict {
  allowed: boolean;
  remaining: number;
  /** 0 when allowed */
  retryAfterMs: number;
}

/** One request of one token at `now`, in milliseconds that never go back. A refused one changes nothing. */
export type Limiter = (now: number, charge?: boolean) => Verdict;

/** Both buckets: the room of a token bucket is what a leaky bucket has not filled yet, as in check-limits.lua. */
const bucket = (capacity: number, perSecond: number): Limiter => {
  let free = capacity;
  let since = 0;
  return (now, charge = true) => {
    const before = Math.min(capacity, free + ((now - since) / 1000) * perSecond);
    const allowed = before >= 1;
    const after = allowed && charge ? before - 1 : before;
    if (allowed && charge) [free, since] = [after, now];
    const retryAfterMs = allowed ? 0 : Math.ceil(((1 - before) / perSecond) * 1000);
    return { allowed, remaining: Math.floor(after), retryAfterMs };
  };
};

/** Windows start with each full window length of the clock, as in FixedWindow.java. */
const fixedWindow = (capacity: number, windowMs: number): Limiter => {
  let start = 0;
  let used = 0;
  return (now, charge = true) => {
    const current = Math.floor(now / windowMs) * windowMs;
    if (current > start) [start, used] = [current, 0];
    const allowed = used < capacity;
    if (allowed && charge) used++;
    return { allowed, remaining: capacity - used, retryAfterMs: allowed ? 0 : start + windowMs - now };
  };
};

const SLICES = 60;

/** Requests of one 60th of the window leave together, with the newest of them, as in SlidingWindow.java. */
const slidingWindow = (capacity: number, windowMs: number): Limiter => {
  const slices: { newest: number; count: number }[] = [];
  let used = 0;
  const slice = (at: number) => Math.floor((at * SLICES) / windowMs);
  return (now, charge = true) => {
    while (slices.length && slices[0].newest < now - windowMs) used -= slices.shift()!.count;
    const allowed = used < capacity;
    if (allowed && charge) {
      const last = slices[slices.length - 1];
      if (last && slice(now) <= slice(last.newest)) {
        last.newest = now;
        last.count++;
      } else {
        slices.push({ newest: now, count: 1 });
      }
      used++;
    }
    const retryAfterMs = allowed ? 0 : slices[0].newest + windowMs - now + 1;
    return { allowed, remaining: capacity - used, retryAfterMs };
  };
};

/** All of them must have room, and only then are all charged, as in CompositeRateLimiter.java. */
const together =
  (...limiters: Limiter[]): Limiter =>
  (now, charge = true) => {
    let verdicts = limiters.map((limiter) => limiter(now, false));
    const allowed = verdicts.every((verdict) => verdict.allowed);
    if (allowed && charge) verdicts = limiters.map((limiter) => limiter(now));
    return {
      allowed,
      remaining: Math.min(...verdicts.map((verdict) => verdict.remaining)),
      retryAfterMs: Math.max(...verdicts.map((verdict) => verdict.retryAfterMs)),
    };
  };

/** A new, unused limit that answers like the server does. */
export const createLimiter = (algorithm: AlgorithmType, config: AlgorithmConfig): Limiter => {
  const { capacity, refillRate, timeWindow } = config;
  const windowMs = (name: string) => windowOf({ algorithm: name, windowSeconds: timeWindow })! * 1000;
  switch (algorithm) {
    case "token-bucket":
    case "leaky-bucket":
      return bucket(capacity, refillRate);
    case "sliding-window":
      return slidingWindow(capacity, windowMs("SLIDING_WINDOW"));
    case "fixed-window":
      return fixedWindow(capacity, windowMs("FIXED_WINDOW"));
    case "composite":
      return together(bucket(capacity, refillRate), slidingWindow(Math.max(1, Math.floor(capacity / 2)), 1000));
  }
};

/** Requests in one second */
export const generateTrafficPattern = (pattern: TrafficPattern, time: number): number => {
  switch (pattern) {
    case "steady":
      return 3;
    case "bursty":
      return Math.random() > 0.7 ? Math.floor(Math.random() * 10) + 5 : 1;
    case "spike":
      return time % 20 === 10 ? 50 : 1;
  }
};
