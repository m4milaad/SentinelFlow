import type { LoadPattern, LoadTestSettings } from "@/types/management";

export const patterns: Record<LoadPattern, { name: string; hint: string }> = {
  STEADY: { name: "Steady", hint: "The same rate from start to end" },
  RAMP: { name: "Ramp up", hint: "Grows evenly from zero to the full rate" },
  STEPS: { name: "Steps", hint: "Five steps, each a fifth of the rate higher" },
  SPIKE: { name: "Spike", hint: "A fifth of the rate, with the full rate in the middle" },
  BURST: { name: "Burst", hint: "All requests as fast as the clients can send them" },
};

export const headersToText = (headers: Record<string, string>) =>
  Object.entries(headers).map(([name, value]) => `${name}: ${value}`).join("\n");

/** One "Name: value" per line. Throws with a text for the user. */
export const parseHeaders = (text: string): Record<string, string> => {
  const headers: Record<string, string> = {};
  for (const line of text.split("\n").map((l) => l.trim()).filter(Boolean)) {
    const colon = line.indexOf(":");
    const name = line.slice(0, Math.max(0, colon)).trim();
    if (!/^[\w!#$%&'*+.^`|~-]+$/.test(name)) throw new Error(`Write headers as Name: value. Check “${line}”`);
    headers[name] = line.slice(colon + 1).trim();
  }
  return headers;
};

export const defaultSettings: LoadTestSettings = {
  keyPrefix: "load-test",
  rate: 100,
  seconds: 10,
  clients: 10,
  tokens: 1,
  pattern: "STEADY",
  timeoutMs: 2000,
  algorithm: null,
  headers: {},
};
