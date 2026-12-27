// Types for Adaptive Rate Limiting API responses

export interface CurrentLimits {
  capacity: number;
  refillRate: number;
}

export interface RecommendedLimits {
  capacity: number;
  refillRate: number;
}

export interface AdaptiveStatusInfo {
  mode: 'STATIC' | 'ADAPTIVE' | 'LEARNING' | 'OVERRIDE';
  confidence: number;
  recommendedLimits: RecommendedLimits;
  reasoning: Record<string, string>;
}

export interface AdaptiveStatus {
  key: string;
  currentLimits: CurrentLimits;
  adaptiveStatus: AdaptiveStatusInfo;
  timestamp: string;
}

export interface AdaptiveConfig {
  enabled: boolean;
  evaluationIntervalMs: number;
  minConfidenceThreshold: number;
  maxAdjustmentFactor: number;
  minCapacity: number;
  maxCapacity: number;
}

/** What a protected service said about itself in the last minute. Null: not reported */
export interface HealthReport {
  keys: string;
  instance: string | null;
  cpuUtilization: number | null;
  errorRate: number | null;
  responseTimeP95Ms: number | null;
  reportedAt: string;
}

export interface AdaptiveOverrideRequest {
  capacity: number;
  refillRate: number;
  reason: string;
}
