export type AlgorithmType = "token-bucket" | "sliding-window" | "fixed-window" | "leaky-bucket" | "composite";

export type TrafficPattern = "steady" | "bursty" | "spike";

export interface AlgorithmConfig {
  capacity: number;
  refillRate: number;
  /** Seconds, for the windows. Missing for their usual length */
  timeWindow?: number;
}
