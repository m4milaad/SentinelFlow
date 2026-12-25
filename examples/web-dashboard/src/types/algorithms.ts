export type AlgorithmType = "token-bucket" | "sliding-window" | "fixed-window" | "leaky-bucket";

export type TrafficPattern = "steady" | "bursty" | "spike";

export interface AlgorithmConfig {
  capacity: number;
  refillRate: number;
  timeWindow: number;
}

export interface AlgorithmState {
  tokens: number;
  requestsInWindow: number[];
  lastRefill: number;
}
