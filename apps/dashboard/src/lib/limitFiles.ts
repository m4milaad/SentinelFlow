import * as z from "zod";
import { limitSchema } from "@/components/limits/LimitFields";
import { windowOf, withDefaults, type Limit } from "@/lib/limits";
import type { RateLimiterConfig } from "@/services/rateLimiterApi";
import { parseCsv, type Cell } from "./csv";

export interface LimitEntry extends Limit {
  kind: "key" | "pattern";
  name: string;
}

export interface ParsedLimits {
  entries: LimitEntry[];
  /** One text per problem. With any problem nothing should be imported. */
  problems: string[];
}

const entrySchema = limitSchema
  .extend({
    kind: z.enum(["key", "pattern"], { error: "Type must be key or pattern" }),
    name: z.string().min(1, "Name is missing").max(255, "Name is longer than 255 characters"),
  })
  .refine(({ kind, name }) => kind === "key" || name.includes("*"), "A pattern needs a *");

const labels: Record<string, string> = { capacity: "Capacity", refillRate: "Refill per second", algorithm: "Algorithm", testMode: "Test mode", windowSeconds: "Window in seconds" };

const validate = (rows: { where: string; value: Record<string, unknown> }[]): ParsedLimits => {
  const entries: LimitEntry[] = [];
  const problems: string[] = [];
  const seen = new Set<string>();
  for (const { where, value } of rows) {
    const parsed = entrySchema.safeParse(value);
    if (!parsed.success) {
      for (const issue of parsed.error.issues) {
        const label = labels[String(issue.path[0])];
        problems.push(`${where}: ${label ? `${label}. ` : ""}${issue.message}`);
      }
      continue;
    }
    const entry = parsed.data as LimitEntry;
    const id = `${entry.kind} ${entry.name}`;
    if (seen.has(id)) problems.push(`${where}: ${entry.name} is in the file twice`);
    seen.add(id);
    entries.push(entry);
  }
  return { entries, problems };
};

export const csvColumns = ["type", "name", "capacity", "refillRate", "algorithm", "testMode", "windowSeconds"];

/** Without an algorithm of its own, a limit has the default one with its window. */
const window = (own: unknown, algorithm: unknown, defaults: Limit) =>
  own ?? (algorithm ? undefined : defaults.windowSeconds) ?? undefined;

const parseLimitsCsv = (text: string, defaults: Limit): ParsedLimits => {
  const [header = [], ...rows] = parseCsv(text);
  const simple = (column: string) => column.toLowerCase().replace(/[^a-z]/g, "");
  const names = header.map(simple);
  const missing = ["type", "name", "capacity"].filter((column) => !names.includes(column));
  if (missing.length > 0) {
    return { entries: [], problems: [`The first line must name the columns ${csvColumns.join(", ")}. Missing: ${missing.join(", ")}`] };
  }
  return validate(
    rows.map((row, i) => {
      const cell = (column: string) => row[names.indexOf(simple(column))] ?? "";
      const number = (column: "capacity" | "refillRate") => (cell(column) ? Number(cell(column)) : defaults[column]);
      const testMode = cell("testMode").toLowerCase();
      return {
        where: `Row ${i + 2}`,
        value: {
          kind: cell("type").toLowerCase(),
          name: cell("name"),
          capacity: number("capacity"),
          refillRate: number("refillRate"),
          algorithm: cell("algorithm").toUpperCase().replace(/[\s-]+/g, "_") || defaults.algorithm,
          testMode: { "": undefined, true: true, false: false }[testMode] ?? (testMode || undefined),
          windowSeconds: window(cell("windowSeconds") ? Number(cell("windowSeconds")) : undefined, cell("algorithm"), defaults),
        },
      };
    }),
  );
};

const isMap = (value: unknown): value is Record<string, unknown> =>
  typeof value === "object" && value !== null && !Array.isArray(value);

const parseLimitsJson = (text: string, defaults: Limit): ParsedLimits => {
  let data: unknown;
  try {
    data = JSON.parse(text);
  } catch {
    return { entries: [], problems: ["This is not a JSON file"] };
  }
  if (!isMap(data) || (!isMap(data.keyConfigs) && !isMap(data.patternConfigs))) {
    return { entries: [], problems: ["There are no limits in it. Use a file from “Export”"] };
  }
  const rows = (kind: LimitEntry["kind"], limits: unknown) =>
    Object.entries(isMap(limits) ? limits : {}).map(([name, limit]) => {
      const values = isMap(limit) ? limit : {};
      return {
        where: name,
        // The server exports 0 for values that come from the default limit
        value: {
          kind,
          name,
          capacity: values.capacity || defaults.capacity,
          refillRate: values.refillRate || defaults.refillRate,
          algorithm: values.algorithm || defaults.algorithm,
          testMode: values.testMode,
          windowSeconds: window(values.windowSeconds, values.algorithm, defaults),
        },
      };
    });
  return validate([...rows("key", data.keyConfigs), ...rows("pattern", data.patternConfigs)]);
};

export const parseLimitFile = (fileName: string, text: string, defaults: Limit): ParsedLimits => {
  const parsed = (fileName.toLowerCase().endsWith(".json") ? parseLimitsJson : parseLimitsCsv)(text, defaults);
  return parsed.entries.length + parsed.problems.length > 0
    ? parsed
    : { entries: [], problems: ["There are no limits in it"] };
};

export const limitsToCsv = (config: RateLimiterConfig): Cell[][] => {
  const rows = (kind: LimitEntry["kind"], limits: RateLimiterConfig["keyConfigs"] = {}) =>
    Object.entries(limits).map(([name, limit]) => [
      kind,
      name,
      limit.capacity || config.capacity,
      limit.refillRate || config.refillRate,
      limit.algorithm || config.algorithm,
      String(limit.testMode ?? false),
      windowOf(withDefaults(limit, config)) ?? "",
    ]);
  return [csvColumns, ...rows("key", config.keyConfigs), ...rows("pattern", config.patternConfigs)];
};

/** A fixed window counts per minute, unless it has a length, and does not use the refill. */
const pattern = (name: string, capacity: number, refillRate: number, algorithm = "TOKEN_BUCKET"): LimitEntry => ({
  kind: "pattern",
  name,
  capacity,
  refillRate,
  algorithm,
});

export const templates: { name: string; description: string; entries: LimitEntry[] }[] = [
  {
    name: "E-commerce",
    description: "Roomy for browsing, strict for checkout and login",
    entries: [
      pattern("product:*", 120, 20),
      pattern("search:*", 30, 5),
      pattern("cart:*", 60, 10),
      pattern("checkout:*", 10, 1),
      pattern("login:*", 10, 1, "FIXED_WINDOW"),
    ],
  },
  {
    name: "API gateway",
    description: "One limit per address, user and service behind the gateway",
    entries: [
      pattern("ip:*", 100, 20),
      pattern("user:*", 60, 10),
      pattern("service:*", 1000, 500, "LEAKY_BUCKET"),
      pattern("auth:*", 10, 1, "FIXED_WINDOW"),
    ],
  },
  {
    name: "SaaS platform",
    description: "More room with every plan",
    entries: [
      pattern("free:*", 20, 2),
      pattern("pro:*", 200, 20),
      pattern("enterprise:*", 2000, 200),
      pattern("login:*", 10, 1, "FIXED_WINDOW"),
    ],
  },
  {
    name: "Mobile app",
    description: "Allows a burst when the app opens, holds back retries",
    entries: [
      pattern("device:*", 60, 5),
      pattern("sync:*", 10, 1),
      pattern("upload:*", 5, 1),
      pattern("otp:*", 5, 1, "FIXED_WINDOW"),
    ],
  },
];
