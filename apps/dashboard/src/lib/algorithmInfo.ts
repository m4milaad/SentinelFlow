import type { AlgorithmType } from "@/types/algorithms";

export interface AlgorithmInfo {
  /** One line for the list on the Algorithms page */
  summary: string;
  description: string;
  howItWorks: string[];
  pros: string[];
  cons: string[];
  bestFor: string[];
  redis: string;
  retryAfter: string;
}

const redisBuckets =
  "All instances share the level and refill it by the clock of Redis. Without Redis, each instance counts on its own.";
const redisWindows =
  "All instances share the counts and use the clock of Redis. Without Redis, each instance counts on its own and a restart forgets what was used, which matters for long windows.";

/** What the server does, in the order of the Algorithms page. See RateLimitAlgorithm and check-limits.lua. */
export const algorithms: Record<AlgorithmType, AlgorithmInfo> = {
  "token-bucket": {
    summary: "Lets a burst through, then the refill rate",
    description: "A bucket holds up to the capacity in tokens, and tokens come back at the refill rate.",
    howItWorks: [
      "A new key starts with a full bucket",
      "Tokens come back steadily, fractions included, until the bucket is full",
      "A request takes the tokens it costs, usually one",
      "A request that costs more than the bucket holds now is rejected and takes nothing",
    ],
    pros: ["Unused capacity can be used in one burst", "The average stays at the refill rate"],
    cons: ["A full bucket can be emptied at once"],
    bestFor: ["Nearly everything. It is the default"],
    redis: redisBuckets,
    retryAfter: "The time until enough tokens have come back.",
  },
  "leaky-bucket": {
    summary: "Fills up with a burst, drains at a steady rate",
    description: "A level rises with each accepted request and drains at the refill rate. Nothing waits in a queue.",
    howItWorks: [
      "A new key starts empty",
      "An accepted request raises the level by its tokens and goes on at once",
      "The level drains steadily, fractions included",
      "A request that would raise the level above the capacity is rejected and adds nothing",
    ],
    pros: ["The average stays at the drain rate", "No request is delayed"],
    cons: [
      "It does not space out requests: a burst passes until the level is full",
      "With the same numbers it answers like a token bucket",
    ],
    bestFor: ["Limits you think of as the load on a service that empties a queue"],
    redis: redisBuckets,
    retryAfter: "The time until the level has drained far enough.",
  },
  "sliding-window": {
    summary: "Counts requests in the time just passed",
    description: "At most the capacity within the last window, wherever you start to count. The window can have any length.",
    howItWorks: [
      "A window lasts one second unless you set another length",
      "Requests of the same 60th of the window are counted together",
      "They are given back together, one window after the newest of them",
      "A request is rejected when the capacity is used up",
    ],
    pros: [
      "The limit is never exceeded, also around the start of a minute or day",
      "A long window needs no more memory than a short one",
    ],
    cons: ["What was used can come back up to a 60th of the window late"],
    bestFor: ["No more than a number in any hour or month"],
    redis: redisWindows,
    retryAfter: "The time until enough earlier requests have left the window.",
  },
  "fixed-window": {
    summary: "Counts from zero in every new window",
    description: "At most the capacity in each window. The count starts again when the next window starts.",
    howItWorks: [
      "A window lasts one minute unless you set another length",
      "Windows follow the clock in UTC: a window of an hour starts at the full hour",
      "Requests are counted until the capacity is used up",
      "The next window starts with nothing used",
    ],
    pros: ["Everybody gets the full number back at the same moment", "Only one count is stored per key"],
    cons: ["Twice the capacity can pass around the moment a window starts"],
    bestFor: ["Numbers that start again for everybody, such as 1000 per day"],
    redis: redisWindows,
    retryAfter: "The time until the next window starts.",
  },
  composite: {
    summary: "A token bucket and a one second window of half the capacity",
    description: "Two limits for one request: a token bucket, and a sliding window of one second with half the capacity.",
    howItWorks: [
      "The token bucket has your capacity and refill rate",
      "The window allows half the capacity, rounded down and at least one, in any second",
      "A request passes only when both have room",
      "A rejected request is charged to neither",
    ],
    pros: ["A full bucket cannot be emptied in a single burst"],
    cons: ["Less than the capacity passes at once"],
    bestFor: ["Bursts that should be smaller than what may build up"],
    redis: "All instances share both limits and use the clock of Redis. Without Redis, each instance counts on its own.",
    retryAfter: "The longer wait of the two limits.",
  },
};

export const retryAfterNote =
  "A rejected check answers with retryAfterMs, the wait until the same request would pass if nobody else asks. It is missing when the request costs more than the limit has. A 429 answer has it in the Retry-After header too, in seconds.";
