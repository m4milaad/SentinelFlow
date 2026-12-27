import { useState } from "react";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { algorithmName } from "@/lib/format";
import { resolveLimit } from "@/lib/limits";
import { cn } from "@/lib/utils";
import type { RateLimiterConfig } from "@/services/rateLimiterApi";

const levels = [
  { source: "key", text: "A limit for exactly this key" },
  { source: "pattern", text: "The longest matching pattern" },
  { source: "default", text: "The default limit" },
] as const;

export const LimitLookup = ({ config }: { config: RateLimiterConfig }) => {
  const [input, setInput] = useState("");
  const key = input.trim();
  const limit = key ? resolveLimit(key, config) : null;

  return (
    <section
      className="grid gap-x-12 gap-y-6 rounded-2xl bg-card p-5 sm:p-6 lg:grid-cols-2"
      aria-labelledby="lookup-heading"
    >
      <div>
        <h2 id="lookup-heading" className="font-medium">
          Which limit applies?
        </h2>
        <Label htmlFor="lookup-key" className="mb-2 mt-5 block">
          Key
        </Label>
        <Input
          id="lookup-key"
          value={input}
          onChange={(e) => setInput(e.target.value)}
          placeholder="user:4821"
          autoComplete="off"
          className="max-w-sm"
        />
        <output className="mt-4 block min-h-12" htmlFor="lookup-key">
          {limit ? (
            <>
              <span className="block text-xl font-semibold">
                {limit.capacity.toLocaleString()} at once, {limit.refillRate.toLocaleString()} per second
              </span>
              {algorithmName(limit.algorithm)}
              {limit.pattern && `, from ${limit.pattern}`}
              {limit.testMode && ". Only tested, rejects nothing"}
            </>
          ) : (
            "Enter a key to see its limit."
          )}
        </output>
      </div>
      <div>
        <p className="mb-3 text-sm text-muted-foreground">The server checks in this order and takes the first that fits:</p>
        <ol className="space-y-2">
          {levels.map(({ source, text }, i) => (
            <li
              key={source}
              className={cn(
                "flex gap-3 rounded-xl border px-4 py-2.5",
                limit?.source === source ? "border-foreground" : "text-muted-foreground",
              )}
            >
              <span className="tabular-nums">{i + 1}</span>
              {text}
              {limit?.source === source && <span className="sr-only">(used for {key})</span>}
            </li>
          ))}
        </ol>
        <p className="mt-3 text-sm text-muted-foreground">Active schedules and manual overrides come before all of these.</p>
      </div>
    </section>
  );
};
