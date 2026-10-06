const WARN_EVERY_MS = 10_000;

const number = (value) => (value === null ? null : Number(value));

export class SentinelFlow {
  #url;
  #apiKey;
  #timeoutMs;
  #onFailure;
  #lastWarning = -Infinity;

  constructor({ url = "http://localhost:8080", apiKey, timeoutMs = 500, onFailure = "allow" } = {}) {
    if (onFailure !== "allow" && onFailure !== "block") throw new TypeError('onFailure must be "allow" or "block"');
    this.#url = url.replace(/\/+$/, "");
    this.#apiKey = apiKey;
    this.#timeoutMs = timeoutMs;
    this.#onFailure = onFailure;
  }

  async check(key, tokens = 1) {
    if (typeof key !== "string" || !key.trim() || !Number.isInteger(tokens) || tokens < 1) {
      throw new TypeError("Needs a key and at least 1 token");
    }
    let problem;
    try {
      const { status, headers } = await this.#post("/api/ratelimit/check", { key, tokens, apiKey: this.#apiKey });
      if (status === 200 || status === 429) {
        return {
          allowed: status === 200,
          checked: true,
          limit: number(headers.get("x-ratelimit-limit")),
          remaining: number(headers.get("x-ratelimit-remaining")),
          retryAfterSeconds: status === 429 ? number(headers.get("retry-after")) : null,
        };
      }
      problem = status === 401 || status === 403
        ? `the server refuses the API key, or this address (${status})`
        : `the server answered ${status}`;
    } catch (error) {
      problem = error.cause?.message || error.message;
    }
    const allowed = this.#onFailure === "allow";
    if (performance.now() - this.#lastWarning >= WARN_EVERY_MS) {
      this.#lastWarning = performance.now();
      console.warn(`SentinelFlow: rate limits are not checked, all calls are ${allowed ? "allowed" : "blocked"}: ${problem}`);
    }
    return { allowed, checked: false, limit: null, remaining: null, retryAfterSeconds: null };
  }

  async reportHealth(health) {
    const { status } = await this.#post("/api/ratelimit/adaptive/health", health);
    if (status !== 204) throw new Error(`SentinelFlow answered ${status}`);
  }

  middleware(keyOf) {
    return async (req, res, next) => {
      let result;
      try {
        result = await this.check(keyOf(req));
      } catch (error) {
        next(error);
        return;
      }
      if (result.limit !== null) {
        res.setHeader("X-RateLimit-Limit", result.limit);
        res.setHeader("X-RateLimit-Remaining", result.remaining);
      }
      if (result.allowed) {
        next();
        return;
      }
      if (result.retryAfterSeconds !== null) res.setHeader("Retry-After", result.retryAfterSeconds);
      res.statusCode = result.checked ? 429 : 503;
      res.setHeader("Content-Type", "application/json");
      res.end(JSON.stringify({ error: result.checked ? "Too many requests" : "Try again later" }));
    };
  }

  async #post(path, body) {
    const response = await fetch(this.#url + path, {
      method: "POST",
      headers: { "Content-Type": "application/json", ...(this.#apiKey ? { "X-Api-Key": this.#apiKey } : {}) },
      body: JSON.stringify(body),
      signal: AbortSignal.timeout(this.#timeoutMs),
    });
    await response.arrayBuffer(); // only a read connection is used again
    return response;
  }
}
