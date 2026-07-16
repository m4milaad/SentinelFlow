import { describe, expect, it } from "vitest";
import { toCsv } from "./csv";
import { limitsToCsv, parseLimitFile, templates } from "./limitFiles";

const defaults = { capacity: 10, refillRate: 2, algorithm: "TOKEN_BUCKET" };
const entry = { kind: "pattern", name: "user:*", capacity: 60, refillRate: 5, algorithm: "SLIDING_WINDOW" };

describe("CSV", () => {
  it("accepts other spellings of columns and algorithms", () => {
    const { entries, problems } = parseLimitFile("a.csv", "Type,Name,Capacity,Refill rate,Algorithm\nPattern,user:*,60,5,sliding-window", defaults);
    expect(problems).toEqual([]);
    expect(entries).toEqual([entry]);
  });

  it("uses the default limit for empty cells and missing columns", () => {
    expect(parseLimitFile("a.csv", "type,name,capacity\nkey,a,", defaults).entries).toEqual([{ kind: "key", name: "a", ...defaults }]);
  });

  it("names the row and the reason of every problem", () => {
    const text = "type,name,capacity,refillRate,algorithm\ngroup,a,1,1,\nkey,,1,1,\npattern,a,1,1,\nkey,b,0,x,MAGIC\nkey,c,1.5,1,\nkey,d,1,1,\nkey,d,2,1,";
    expect(parseLimitFile("a.csv", text, defaults).problems).toEqual([
      "Row 2: Type must be key or pattern",
      "Row 3: Name is missing",
      "Row 4: A pattern needs a *",
      "Row 5: Capacity. Enter 1 or more",
      "Row 5: Refill per second. Enter a number",
      "Row 5: Algorithm. Choose an algorithm",
      "Row 6: Capacity. Enter a whole number",
      "Row 8: d is in the file twice",
    ]);
  });

  it("does not guess what an unknown test mode means", () => {
    expect(parseLimitFile("a.csv", "type,name,capacity,testMode\nkey,a,1,yes", defaults).problems).toEqual(["Row 2: Test mode. Must be true or false"]);
  });

  it("says which columns are missing", () => {
    expect(parseLimitFile("a.csv", "name,limit\na,1", defaults).problems[0]).toMatch(/Missing: type, capacity$/);
  });
});

describe("JSON", () => {
  it("reads an export and fills in the zeros of the server", () => {
    const text = JSON.stringify({ keyConfigs: { a: { capacity: 0, refillRate: 0 } }, patternConfigs: { "user:*": entry } });
    expect(parseLimitFile("a.JSON", text, defaults).entries).toEqual([{ kind: "key", name: "a", ...defaults }, entry]);
  });

  it.each([
    ["{", "This is not a JSON file"],
    ["[]", "There are no limits in it. Use a file from “Export”"],
    ['{"keyConfigs":{}}', "There are no limits in it"],
  ])("explains what is wrong with %s", (text, problem) => {
    expect(parseLimitFile("a.json", text, defaults)).toEqual({ entries: [], problems: [problem] });
  });
});

it("imports its own CSV export without a change", () => {
  const config = {
    ...defaults,
    cleanupIntervalMs: 1000,
    keyConfigs: { "=formula": { capacity: 7, refillRate: 1, algorithm: "LEAKY_BUCKET", testMode: true } },
    patternConfigs: {
      "a,b:*": { capacity: 0, refillRate: 0 },
      "month:*": { capacity: 9, refillRate: 1, algorithm: "SLIDING_WINDOW", windowSeconds: 2_592_000 },
    },
  };
  const { entries, problems } = parseLimitFile("x.csv", toCsv(limitsToCsv(config)), defaults);
  expect(problems).toEqual([]);
  expect(entries).toEqual([
    { kind: "key", name: "=formula", capacity: 7, refillRate: 1, algorithm: "LEAKY_BUCKET", testMode: true },
    { kind: "pattern", name: "a,b:*", ...defaults, testMode: false },
    { kind: "pattern", name: "month:*", capacity: 9, refillRate: 1, algorithm: "SLIDING_WINDOW", testMode: false, windowSeconds: 2_592_000 },
  ]);
});

it.each(templates)("the $name template passes the import checks", ({ entries }) => {
  const text = JSON.stringify({ patternConfigs: Object.fromEntries(entries.map((e) => [e.name, e])) });
  expect(parseLimitFile("t.json", text, defaults)).toEqual({ entries, problems: [] });
});
