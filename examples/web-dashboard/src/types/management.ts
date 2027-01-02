export interface Totals {
  allowed: number;
  rejected: number;
}

export interface TrafficPoint extends Totals {
  at: string;
  /** How long the point covers */
  seconds: number;
}

export interface ApiKey {
  id: string;
  name: string;
  /** First and last characters. Null for keys set with API_KEYS on the server. */
  hint: string | null;
  createdAt: string | null;
  expiresAt: string | null;
  enabled: boolean;
  /** False for keys set with API_KEYS on the server: they can only be changed there */
  managed: boolean;
  lastUsedAt: string | null;
  /** The last 30 days */
  usage: Totals;
  /** The rate limit keys it may be used for. Empty: every key */
  patterns: string[];
}

export interface NewApiKey {
  id: string;
  name: string;
  /** Only ever in this one answer */
  secret: string;
}

export interface AccessLogEntry {
  at: string;
  key: string;
  apiKeyId: string | null;
  address: string;
  status: number;
  tokens: number;
  milliseconds: number;
}

export interface Change {
  at: string;
  user: string;
  address: string;
  method: string;
  path: string;
  status: number;
  /** What was sent, without secrets */
  sent: Record<string, unknown> | null;
}

export interface BlockedKey {
  key: string;
  reason: string;
  blockedAt: string;
  expiresAt: string;
}

export interface AlertTarget {
  id: string;
  name: string;
  /** Only the server of the address. The rest is a secret and never comes back */
  host: string;
  /** How many rejections of one key within 5 minutes are worth an alert */
  rejections: number;
}

export interface TrafficReport {
  from: string;
  to: string;
  totals: Totals;
  /** The equally long period before, null when it is not stored any more */
  previous: Totals | null;
  points: TrafficPoint[];
  algorithms: (Totals & { algorithm: string; averageMs: number })[];
  /** Key null: all keys beyond the ones counted on their own */
  keys: (Totals & { key: string | null; algorithm: string })[];
}

export type ReportFrequency = "DAILY" | "WEEKLY" | "MONTHLY";

export interface NewReportSchedule {
  name: string;
  frequency: ReportFrequency;
  hour: number;
  timeZone: string;
}

export interface ReportSchedule extends NewReportSchedule {
  id: string;
  nextRunAt: string;
}

export interface SavedReport {
  id: string;
  name: string;
  createdAt: string;
  report: TrafficReport;
}

export type LoadPattern = "STEADY" | "RAMP" | "STEPS" | "SPIKE" | "BURST";

export interface LoadTestSettings {
  keyPrefix: string;
  rate: number;
  seconds: number;
  clients: number;
  tokens: number;
  pattern: LoadPattern;
  timeoutMs: number;
  /** Null keeps the configured algorithm */
  algorithm: string | null;
  headers: Record<string, string>;
}

export interface LoadTestState {
  id: string;
  settings: LoadTestSettings;
  status: "RUNNING" | "FINISHED" | "STOPPED";
  startedAt: string;
  updatedAt: string;
  allowed: number;
  rejected: number;
  failed: number;
  lastError: string | null;
  latency: { average: number; p50: number; p95: number; p99: number } | null;
  perSecond: { at: string; allowed: number; rejected: number; failed: number }[];
}

export interface LoadTestSetup {
  name: string;
  settings: LoadTestSettings;
}
