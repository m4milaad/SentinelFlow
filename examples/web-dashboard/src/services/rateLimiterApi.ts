// Real API Service for SentinelFlow Backend

// Use relative URLs in development (Vite proxy) and production (same origin)
// In development, Vite proxy forwards /api/* and /actuator/* to http://localhost:8080
const API_BASE_URL = import.meta.env.PROD ? '' : '';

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
  keyConfigs: Record<string, { capacity: number; refillRate: number; algorithm?: string; testMode?: boolean }>;
  patternConfigs: Record<string, { capacity: number; refillRate: number; algorithm?: string; testMode?: boolean }>;
}

interface KeyConfig {
  capacity: number;
  refillRate: number;
  algorithm?: string;
  /** Counts, but lets every request through */
  testMode?: boolean;
}

interface PatternConfig {
  capacity: number;
  refillRate: number;
  algorithm?: string;
  /** Counts, but lets every request through */
  testMode?: boolean;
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

class RateLimiterApiService {
  private async request<T>(
    endpoint: string,
    options: RequestInit = {}
  ): Promise<T> {
    const url = `${API_BASE_URL}${endpoint}`;
    const token = getToken();
    
    try {
      const response = await fetch(url, {
        ...options,
        headers: {
          'Content-Type': 'application/json',
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
          ...options.headers,
        },
      });

      if (!response.ok) {
        // Expired or invalid token: back to the login page. Not if a new login replaced it meanwhile.
        if (response.status === 401 && token && token === getToken()) {
          setToken(null);
        }

        if (response.status === 429) {
          const error = (await response.json()) as ErrorResponse;
          throw new Error(error.message || error.error || 'Rate limit exceeded');
        }
        
        if (response.headers.get('content-type')?.includes('application/json')) {
          const error = (await response.json()) as ErrorResponse;
          throw new Error(error.message || error.error || `HTTP ${response.status}`);
        }
        
        throw new Error(`HTTP ${response.status}: ${response.statusText}`);
      }

      if (response.status === 204) {
        return undefined as T;
      }

      const contentType = response.headers.get('content-type') || '';

      if (contentType.includes('application/json') || contentType.includes('+json')) {
        return (await response.json()) as T;
      }

      const text = await response.text();
      return text as T;
    } catch (error) {
      if (error instanceof Error) {
        throw error;
      }
      throw new Error('Network error occurred', { cause: error });
    }
  }

  // ============ LOGIN ============

  async login(username: string, password: string): Promise<void> {
    const response = await this.request<{ token: string }>('/admin/auth/token', {
      method: 'POST',
      body: JSON.stringify({ username, password }),
    });
    setToken(response.token);
  }

  logout(): void {
    setToken(null);
  }

  // ============ CONFIGURATION ============
  
  async getConfig(): Promise<RateLimiterConfig> {
    return this.request<RateLimiterConfig>('/api/ratelimit/config');
  }

  async updateDefaultConfig(config: { capacity: number; refillRate: number; cleanupIntervalMs: number; algorithm: string; testMode?: boolean }): Promise<void> {
    await this.request('/api/ratelimit/config/default', {
      method: 'POST',
      body: JSON.stringify(config),
    });
  }

  async updateKeyConfig(key: string, config: KeyConfig): Promise<void> {
    await this.request(`/api/ratelimit/config/keys/${encodeURIComponent(key)}`, {
      method: 'POST',
      body: JSON.stringify(config),
    });
  }

  async updatePatternConfig(pattern: string, config: PatternConfig): Promise<void> {
    await this.request(`/api/ratelimit/config/patterns/${encodeURIComponent(pattern)}`, {
      method: 'POST',
      body: JSON.stringify(config),
    });
  }

  async deleteKeyConfig(key: string): Promise<void> {
    await this.request(`/api/ratelimit/config/keys/${encodeURIComponent(key)}`, {
      method: 'DELETE',
    });
  }

  async deletePatternConfig(pattern: string): Promise<void> {
    await this.request(`/api/ratelimit/config/patterns/${encodeURIComponent(pattern)}`, {
      method: 'DELETE',
    });
  }

  // ============ ADMIN - ACTIVE KEYS ============
  
  async getActiveKeys(): Promise<AdminKeysResponse> {
    return this.request<AdminKeysResponse>('/admin/keys');
  }

  /** Gives the key its full limit back. Its configuration stays. */
  async resetCounter(key: string): Promise<void> {
    await this.request(`/admin/keys/reset?key=${encodeURIComponent(key)}`, { method: 'POST' });
  }

  // ============ BLOCKED KEYS ============

  async getBlockedKeys(): Promise<{ blockedKeys: BlockedKey[]; enabled: boolean }> {
    return this.request('/admin/abuse/blocked');
  }

  async unblockKey(key: string): Promise<void> {
    await this.request(`/admin/abuse/unblock?key=${encodeURIComponent(key)}`, { method: 'POST' });
  }

  // ============ ALERTS ============

  async getAlerts(): Promise<AlertTarget[]> {
    return this.request('/api/alerts');
  }

  async addAlert(alert: { name: string; url: string; rejections: number }): Promise<AlertTarget> {
    return this.request('/api/alerts', { method: 'POST', body: JSON.stringify(alert) });
  }

  async testAlert(id: string): Promise<void> {
    await this.request(`/api/alerts/${id}/test`, { method: 'POST' });
  }

  async deleteAlert(id: string): Promise<void> {
    await this.request(`/api/alerts/${id}`, { method: 'DELETE' });
  }

  // ============ API KEYS ============

  async getApiKeys(): Promise<ApiKey[]> {
    return this.request('/admin/api-keys');
  }

  async createApiKey(name: string, expiresAt: string | null, patterns: string[]): Promise<NewApiKey> {
    return this.request('/admin/api-keys', { method: 'POST', body: JSON.stringify({ name, expiresAt, patterns }) });
  }

  async regenerateApiKey(id: string): Promise<NewApiKey> {
    return this.request(`/admin/api-keys/${id}/regenerate`, { method: 'POST' });
  }

  async setApiKeyEnabled(id: string, enabled: boolean): Promise<void> {
    await this.request(`/admin/api-keys/${id}`, { method: 'PATCH', body: JSON.stringify({ enabled }) });
  }

  async setApiKeyPatterns(id: string, patterns: string[]): Promise<void> {
    await this.request(`/admin/api-keys/${id}`, { method: 'PATCH', body: JSON.stringify({ patterns }) });
  }

  async deleteApiKey(id: string): Promise<void> {
    await this.request(`/admin/api-keys/${id}`, { method: 'DELETE' });
  }

  async getApiKeyUsage(id: string): Promise<TrafficPoint[]> {
    return this.request(`/admin/api-keys/${id}/usage`);
  }

  async getAccessLog(filter: { apiKeyId?: string; key?: string; status?: string; limit?: string }): Promise<AccessLogEntry[]> {
    const used = Object.entries(filter).filter(([, value]) => value);
    return this.request(`/admin/access-log?${new URLSearchParams(used)}`);
  }

  async getChanges(): Promise<Change[]> {
    return this.request('/admin/changes?limit=500');
  }

  // ============ LOAD TESTING ============

  async startLoadTest(settings: LoadTestSettings): Promise<LoadTestState> {
    return this.request('/api/load-tests', { method: 'POST', body: JSON.stringify(settings) });
  }

  /** The running or latest test, undefined when there was none yet */
  async getLoadTest(): Promise<LoadTestState | undefined> {
    return this.request('/api/load-tests/current');
  }

  async stopLoadTest(id: string): Promise<void> {
    await this.request(`/api/load-tests/${id}/stop`, { method: 'POST' });
  }

  async getLoadTestResults(): Promise<LoadTestState[]> {
    return this.request('/api/load-tests/results');
  }

  async getLoadTestSetups(): Promise<LoadTestSetup[]> {
    return this.request('/api/load-tests/setups');
  }

  async saveLoadTestSetup(setup: LoadTestSetup): Promise<void> {
    await this.request('/api/load-tests/setups', { method: 'POST', body: JSON.stringify(setup) });
  }

  async deleteLoadTestSetup(name: string): Promise<void> {
    await this.request(`/api/load-tests/setups?${new URLSearchParams({ name })}`, { method: 'DELETE' });
  }

  // ============ ANALYTICS ============

  async getReport(from: Date, to: Date): Promise<TrafficReport> {
    const period = new URLSearchParams({ from: from.toISOString(), to: to.toISOString() });
    return this.request(`/api/analytics/report?${period}`);
  }

  async getReportSchedules(): Promise<ReportSchedule[]> {
    return this.request('/api/analytics/schedules');
  }

  async addReportSchedule(schedule: NewReportSchedule): Promise<ReportSchedule> {
    return this.request('/api/analytics/schedules', { method: 'POST', body: JSON.stringify(schedule) });
  }

  async runReportSchedule(id: string): Promise<SavedReport> {
    return this.request(`/api/analytics/schedules/${id}/run`, { method: 'POST' });
  }

  async deleteReportSchedule(id: string): Promise<void> {
    await this.request(`/api/analytics/schedules/${id}`, { method: 'DELETE' });
  }

  async getSavedReports(): Promise<SavedReport[]> {
    return this.request('/api/analytics/reports');
  }

  async deleteSavedReport(id: string): Promise<void> {
    await this.request(`/api/analytics/reports/${id}`, { method: 'DELETE' });
  }

  // ============ METRICS ============
  
  async getMetrics(): Promise<SystemMetrics> {
    return this.request<SystemMetrics>('/metrics');
  }

  // ============ SCHEDULING ============
  
  async getSchedules(): Promise<ScheduleResponse[]> {
    return this.request<ScheduleResponse[]>('/api/ratelimit/schedule');
  }

  async createSchedule(request: ScheduleRequest): Promise<void> {
    await this.request('/api/ratelimit/schedule', {
      method: 'POST',
      body: JSON.stringify(request),
    });
  }

  async updateSchedule(name: string, request: ScheduleRequest): Promise<void> {
    await this.request(`/api/ratelimit/schedule/${encodeURIComponent(name)}`, {
      method: 'PUT',
      body: JSON.stringify(request),
    });
  }

  async deleteSchedule(name: string): Promise<void> {
    await this.request(`/api/ratelimit/schedule/${encodeURIComponent(name)}`, {
      method: 'DELETE',
    });
  }

  async activateSchedule(name: string): Promise<void> {
    await this.request(`/api/ratelimit/schedule/${encodeURIComponent(name)}/activate`, {
      method: 'POST',
    });
  }

  async deactivateSchedule(name: string): Promise<void> {
    await this.request(`/api/ratelimit/schedule/${encodeURIComponent(name)}/deactivate`, {
      method: 'POST',
    });
  }

  async createEmergencySchedule(request: EmergencyScheduleRequest): Promise<void> {
    await this.request('/api/ratelimit/schedule/emergency', {
      method: 'POST',
      body: JSON.stringify(request),
    });
  }

  // ============ ADAPTIVE RATE LIMITING ============
  
  async getAdaptiveStatus(key: string): Promise<AdaptiveStatus> {
    return this.request<AdaptiveStatus>(`/api/ratelimit/adaptive/${encodeURIComponent(key)}/status`);
  }

  async getAdaptiveConfig(): Promise<AdaptiveConfig> {
    return this.request<AdaptiveConfig>('/api/ratelimit/adaptive/config');
  }

  async getHealthReports(): Promise<HealthReport[]> {
    return this.request('/api/ratelimit/adaptive/health');
  }

  async setAdaptiveOverride(key: string, override: AdaptiveOverrideRequest): Promise<void> {
    await this.request(`/api/ratelimit/adaptive/${encodeURIComponent(key)}/override`, {
      method: 'POST',
      body: JSON.stringify(override),
    });
  }

  async removeAdaptiveOverride(key: string): Promise<void> {
    await this.request(`/api/ratelimit/adaptive/${encodeURIComponent(key)}/override`, {
      method: 'DELETE',
    });
  }

  // Active keys, and overrides of keys without traffic, which could not be found and removed otherwise
  async getAdaptiveStatusForAllKeys(): Promise<AdaptiveStatus[]> {
    try {
      // First get active keys, then fetch adaptive status for each
      const [active, overridden] = await Promise.all([
        this.getActiveKeys(),
        this.request<string[]>('/api/ratelimit/adaptive/overrides'),
      ]);
      const keys = new Set([...active.keys.map(({ key }) => key), ...overridden]);
      const statusPromises = [...keys].map(key => this.getAdaptiveStatus(key).catch(() => null));
      const results = await Promise.all(statusPromises);
      return results.filter((status): status is AdaptiveStatus => status !== null);
    } catch {
      return [];
    }
  }
}

// Import schedule types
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

// Import adaptive types
import type {
  AdaptiveStatus,
  AdaptiveConfig,
  AdaptiveOverrideRequest,
  HealthReport,
} from '@/types/adaptive';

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
