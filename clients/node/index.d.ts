import type { IncomingMessage, ServerResponse } from "node:http";

export interface Options {
  /** Default: http://localhost:8080 */
  url?: string;
  apiKey?: string;
  /** How long a call may be held up at most. Default: 500 */
  timeoutMs?: number;
  /** What to answer when the server cannot be reached, takes too long or refuses the API key. Default: "allow" */
  onFailure?: "allow" | "block";
}

export interface Result {
  /** Whether to go on with the call */
  allowed: boolean;
  /** False when the server gave no answer, so `allowed` is only the configured fallback */
  checked: boolean;
  limit: number | null;
  remaining: number | null;
  /** When to try again. Null if unknown or if the call is allowed */
  retryAfterSeconds: number | null;
}

export interface Health {
  /** The rate limit keys whose requests end up at this service, such as "shop:*" */
  keys: string;
  /** Tells several instances of the service apart */
  instance?: string;
  /** 0 to 1 */
  cpuUtilization?: number;
  /** Share of failed requests, 0 to 1 */
  errorRate?: number;
  responseTimeP95Ms?: number;
}

export class SentinelFlow {
  constructor(options?: Options);
  /** Takes `tokens` from the limit of `key`, if there are that many. Never rejects for a server problem. */
  check(key: string, tokens?: number): Promise<Result>;
  /** For adaptive limits. Send it about every 15 seconds. Rejects if the server did not take it. */
  reportHealth(health: Health): Promise<void>;
  /** For Express and other frameworks with (req, res, next). Answers 429 over the limit. */
  middleware<Req extends IncomingMessage>(
    keyOf: (req: Req) => string,
  ): (req: Req, res: ServerResponse, next: (error?: unknown) => void) => Promise<void>;
}
