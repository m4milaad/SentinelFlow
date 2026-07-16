// Real API Service for SentinelFlow Backend

import type { 
  ScheduleRequest, 
  ScheduleResponse, 
  EmergencyScheduleRequest 
} from '@/types/scheduling';
import type {
  AccessLogEntry,
  AlertTarget,
  ApiKey,
  BlockedKey,
  Change,
  LoadTestSettings,
  LoadTestSetup,
  LoadTestState,
  NewApiKey,
  NewReportSchedule,
  ReportSchedule,
  SavedReport,
  TrafficPoint,
  TrafficReport,
} from '@/types/management';
import type {
  AdaptiveStatus,
  AdaptiveConfig,
  AdaptiveOverrideRequest,
  HealthReport,
} from '@/types/adaptive';

// Addresses are relative: the server serves the dashboard, and in development Vite passes the calls on

const TIMEOUT_MS = 30_000;

// sessionStorage: survives a reload, gone when the tab is closed
const TOKEN_KEY = 'adminToken';
const tokenListeners = new Set<() => void>();

function setToken(token: string | null) {
  if (token) {
    sessionStorage.setItem(TOKEN_KEY, token);
  } else {
    sessionStorage.removeItem(TOKEN_KEY);
  }
  tokenListeners.forEach((listener) => listener());
}

export const getToken = () => sessionStorage.getItem(TOKEN_KEY);

export function onTokenChange(listener: () => void) {
  tokenListeners.add(listener);
  return () => {
    tokenListeners.delete(listener);
  };
}

interface RateLimiterConfig {
  capacity: number;
  refillRate: number;
  cleanupIntervalMs: number;
  algorithm: string;
  testMode?: boolean;
  windowSeconds?: number | null;
  keyConfigs: Record<string, { capacity: number; refillRate: number; algorithm?: string; testMode?: boolean; windowSeconds?: number | null }>;
  patternConfigs: Record<string, { capacity: number; refillRate: number; algorithm?: string; testMode?: boolean; windowSeconds?: number | null }>;
}

interface KeyConfig {
  capacity: number;
  refillRate: number;
  algorithm?: string;
  /** Counts, but lets every request through */
  testMode?: boolean;
  windowSeconds?: number | null;
}

interface PatternConfig {
  capacity: number;
  refillRate: number;
  algorithm?: string;
  /** Counts, but lets every request through */
  testMode?: boolean;
  windowSeconds?: number | null;
}

interface ActiveKey {
  key: string;
  capacity: number;
  algorithm: string;
  lastAccessTime: number;
  active: boolean;
}

interface AdminKeysResponse {
  keys: ActiveKey[];
  totalKeys: number;
  activeKeys: number;
}

interface KeyMetric {
  allowedRequests: number;
  deniedRequests: number;
  /** Let through only because the limit is in test mode. Part of allowedRequests */
  wouldBlockRequests?: number;
  lastAccessTime: number;
}

interface SystemMetrics {
  keyMetrics: Record<string, KeyMetric>;
  totalAllowedRequests: number;
  totalDeniedRequests: number;
  redisConnected: boolean;
}

interface ErrorResponse {
  timestamp: string;
  status: number;
  error: string;
  message: string;
  path: string;
}

/** The reason the server gave: {"error": "..."}, see ApiErrorResponse. */
async function failure(response: Response): Promise<Error> {
  const body = response.headers.get('content-type')?.includes('json')
    ? ((await response.json()) as Partial<ErrorResponse>)
    : undefined;
  const status = response.status === 429
    ? 'Rate limit exceeded'
    : `HTTP ${response.status}${body || !response.statusText ? '' : `: ${response.statusText}`}`;
  return new Error(body?.message || body?.error || status);
}

class RateLimiterApiService {
  private async request<T>(method: string, url: string, body?: unknown): Promise<T> {
    const token = getToken();

    try {
      const response = await fetch(url, {
        method,
        body: body === undefined ? undefined : JSON.stringify(body),
        headers: {
          'Content-Type': 'application/json',
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
        },
        signal: AbortSignal.timeout(TIMEOUT_MS),
      });

      if (!response.ok) {
        // Expired or invalid token: back to the login page. Not if a new login replaced it meanwhile.
        if (response.status === 401 && token && token === getToken()) {
          setToken(null);
        }
        throw await failure(response);
      }

      if (response.status === 204) {
        return undefined as T;
      }
      const isJson = response.headers.get('content-type')?.includes('json');
      return (isJson ? await response.json() : await response.text()) as T;
    } catch (error) {
      if ((error as Error | undefined)?.name === 'TimeoutError') {
        throw new Error('The server did not answer in time', { cause: error });
      }
      if (error instanceof Error) {
        throw error;
      }
      throw new Error('Network error occurred', { cause: error });
    }
  }

  // ============ LOGIN ============

  async login(username: string, password: string): Promise<void> {
    const response = await this.request<{ token: string }>('POST', '/admin/auth/token', { username, password });
    setToken(response.token);
  }

  logout(): void {
    setToken(null);
  }

  // ============ CONFIGURATION ============
  
  async getConfig(): Promise<RateLimiterConfig> {
    return this.request<RateLimiterConfig>('GET', '/api/ratelimit/config');
  }

  async updateDefaultConfig(config: { capacity: number; refillRate: number; cleanupIntervalMs: number; algorithm: string; testMode?: boolean; windowSeconds?: number | null }): Promise<void> {
    await this.request('POST', '/api/ratelimit/config/default', config);
  }

  async updateKeyConfig(key: string, config: KeyConfig): Promise<void> {
    await this.request('POST', `/api/ratelimit/config/keys/${encodeURIComponent(key)}`, config);
  }

  async updatePatternConfig(pattern: string, config: PatternConfig): Promise<void> {
    await this.request('POST', `/api/ratelimit/config/patterns/${encodeURIComponent(pattern)}`, config);
  }

  async deleteKeyConfig(key: string): Promise<void> {
    await this.request('DELETE', `/api/ratelimit/config/keys/${encodeURIComponent(key)}`);
  }

  async deletePatternConfig(pattern: string): Promise<void> {
    await this.request('DELETE', `/api/ratelimit/config/patterns/${encodeURIComponent(pattern)}`);
  }

  // ============ ADMIN - ACTIVE KEYS ============
  
  async getActiveKeys(): Promise<AdminKeysResponse> {
    return this.request<AdminKeysResponse>('GET', '/admin/keys');
  }

  /** Gives the key its full limit back. Its configuration stays. */
  async resetCounter(key: string): Promise<void> {
    await this.request('POST', `/admin/keys/reset?key=${encodeURIComponent(key)}`);
  }

  // ============ BLOCKED KEYS ============

  async getBlockedKeys(): Promise<{ blockedKeys: BlockedKey[]; enabled: boolean }> {
    return this.request('GET', '/admin/abuse/blocked');
  }

  async unblockKey(key: string): Promise<void> {
    await this.request('POST', `/admin/abuse/unblock?key=${encodeURIComponent(key)}`);
  }

  // ============ ALERTS ============

  async getAlerts(): Promise<AlertTarget[]> {
    return this.request('GET', '/api/alerts');
  }

  async addAlert(alert: { name: string; url: string; rejections: number }): Promise<AlertTarget> {
    return this.request('POST', '/api/alerts', alert);
  }

  async testAlert(id: string): Promise<void> {
    await this.request('POST', `/api/alerts/${id}/test`);
  }

  async deleteAlert(id: string): Promise<void> {
    await this.request('DELETE', `/api/alerts/${id}`);
  }

  // ============ API KEYS ============

  async getApiKeys(): Promise<ApiKey[]> {
    return this.request('GET', '/admin/api-keys');
  }

  async createApiKey(name: string, expiresAt: string | null, patterns: string[]): Promise<NewApiKey> {
    return this.request('POST', '/admin/api-keys', { name, expiresAt, patterns });
  }

  async regenerateApiKey(id: string): Promise<NewApiKey> {
    return this.request('POST', `/admin/api-keys/${id}/regenerate`);
  }

  async setApiKeyEnabled(id: string, enabled: boolean): Promise<void> {
    await this.request('PATCH', `/admin/api-keys/${id}`, { enabled });
  }

  async setApiKeyPatterns(id: string, patterns: string[]): Promise<void> {
    await this.request('PATCH', `/admin/api-keys/${id}`, { patterns });
  }

  async deleteApiKey(id: string): Promise<void> {
    await this.request('DELETE', `/admin/api-keys/${id}`);
  }

  async getApiKeyUsage(id: string): Promise<TrafficPoint[]> {
    return this.request('GET', `/admin/api-keys/${id}/usage`);
  }

  async getAccessLog(filter: { apiKeyId?: string; key?: string; status?: string; limit?: string }): Promise<AccessLogEntry[]> {
    const used = Object.entries(filter).filter(([, value]) => value);
    return this.request('GET', `/admin/access-log?${new URLSearchParams(used)}`);
  }

  async getChanges(): Promise<Change[]> {
    return this.request('GET', '/admin/changes?limit=500');
  }

  // ============ LOAD TESTING ============

  async startLoadTest(settings: LoadTestSettings): Promise<LoadTestState> {
    return this.request('POST', '/api/load-tests', settings);
  }

  /** The running or latest test, undefined when there was none yet */
  async getLoadTest(): Promise<LoadTestState | undefined> {
    return this.request('GET', '/api/load-tests/current');
  }

  async stopLoadTest(id: string): Promise<void> {
    await this.request('POST', `/api/load-tests/${id}/stop`);
  }

  async getLoadTestResults(): Promise<LoadTestState[]> {
    return this.request('GET', '/api/load-tests/results');
  }

  async getLoadTestSetups(): Promise<LoadTestSetup[]> {
    return this.request('GET', '/api/load-tests/setups');
  }

  async saveLoadTestSetup(setup: LoadTestSetup): Promise<void> {
    await this.request('POST', '/api/load-tests/setups', setup);
  }

  async deleteLoadTestSetup(name: string): Promise<void> {
    await this.request('DELETE', `/api/load-tests/setups?${new URLSearchParams({ name })}`);
  }

  // ============ ANALYTICS ============

  async getReport(from: Date, to: Date): Promise<TrafficReport> {
    const period = new URLSearchParams({ from: from.toISOString(), to: to.toISOString() });
    return this.request('GET', `/api/analytics/report?${period}`);
  }

  async getReportSchedules(): Promise<ReportSchedule[]> {
    return this.request('GET', '/api/analytics/schedules');
  }

  async addReportSchedule(schedule: NewReportSchedule): Promise<ReportSchedule> {
    return this.request('POST', '/api/analytics/schedules', schedule);
  }

  async runReportSchedule(id: string): Promise<SavedReport> {
    return this.request('POST', `/api/analytics/schedules/${id}/run`);
  }

  async deleteReportSchedule(id: string): Promise<void> {
    await this.request('DELETE', `/api/analytics/schedules/${id}`);
  }

  async getSavedReports(): Promise<SavedReport[]> {
    return this.request('GET', '/api/analytics/reports');
  }

  async deleteSavedReport(id: string): Promise<void> {
    await this.request('DELETE', `/api/analytics/reports/${id}`);
  }

  // ============ METRICS ============
  
  async getMetrics(): Promise<SystemMetrics> {
    return this.request<SystemMetrics>('GET', '/metrics');
  }

  // ============ SCHEDULING ============
  
  async getSchedules(): Promise<ScheduleResponse[]> {
    return this.request<ScheduleResponse[]>('GET', '/api/ratelimit/schedule');
  }

  async createSchedule(request: ScheduleRequest): Promise<void> {
    await this.request('POST', '/api/ratelimit/schedule', request);
  }

  async updateSchedule(name: string, request: ScheduleRequest): Promise<void> {
    await this.request('PUT', `/api/ratelimit/schedule/${encodeURIComponent(name)}`, request);
  }

  async deleteSchedule(name: string): Promise<void> {
    await this.request('DELETE', `/api/ratelimit/schedule/${encodeURIComponent(name)}`);
  }

  async activateSchedule(name: string): Promise<void> {
    await this.request('POST', `/api/ratelimit/schedule/${encodeURIComponent(name)}/activate`);
  }

  async deactivateSchedule(name: string): Promise<void> {
    await this.request('POST', `/api/ratelimit/schedule/${encodeURIComponent(name)}/deactivate`);
  }

  async createEmergencySchedule(request: EmergencyScheduleRequest): Promise<void> {
    await this.request('POST', '/api/ratelimit/schedule/emergency', request);
  }

  // ============ ADAPTIVE RATE LIMITING ============
  
  async getAdaptiveStatus(key: string): Promise<AdaptiveStatus> {
    return this.request<AdaptiveStatus>('GET', `/api/ratelimit/adaptive/${encodeURIComponent(key)}/status`);
  }

  async getAdaptiveConfig(): Promise<AdaptiveConfig> {
    return this.request<AdaptiveConfig>('GET', '/api/ratelimit/adaptive/config');
  }

  async getHealthReports(): Promise<HealthReport[]> {
    return this.request('GET', '/api/ratelimit/adaptive/health');
  }

  async setAdaptiveOverride(key: string, override: AdaptiveOverrideRequest): Promise<void> {
    await this.request('POST', `/api/ratelimit/adaptive/${encodeURIComponent(key)}/override`, override);
  }

  async removeAdaptiveOverride(key: string): Promise<void> {
    await this.request('DELETE', `/api/ratelimit/adaptive/${encodeURIComponent(key)}/override`);
  }

  // Active keys, and overrides of keys without traffic, which could not be found and removed otherwise
  async getAdaptiveStatusForAllKeys(): Promise<AdaptiveStatus[]> {
    // First get active keys, then fetch adaptive status for each
    const [active, overridden] = await Promise.all([
      this.getActiveKeys(),
      this.request<string[]>('GET', '/api/ratelimit/adaptive/overrides'),
    ]);
    const keys = new Set([...active.keys.map(({ key }) => key), ...overridden]);
    const statusPromises = [...keys].map(key => this.getAdaptiveStatus(key).catch(() => null));
    const results = await Promise.all(statusPromises);
    return results.filter((status): status is AdaptiveStatus => status !== null);
  }
}

export const rateLimiterApi = new RateLimiterApiService();

// Export types for use in components
export type {
  RateLimiterConfig,
  KeyConfig,
  PatternConfig,
  ActiveKey,
  AdminKeysResponse,
  KeyMetric,
  SystemMetrics,
  ErrorResponse,
  ScheduleRequest,
  ScheduleResponse,
  EmergencyScheduleRequest,
  AdaptiveStatus,
  AdaptiveConfig,
  AdaptiveOverrideRequest,
};
