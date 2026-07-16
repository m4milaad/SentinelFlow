export type ScheduleType = "RECURRING" | "ONE_TIME" | "EVENT_DRIVEN";

export interface ScheduleLimits {
  capacity: number;
  refillRate: number;
  algorithm?: string;
  windowSeconds?: number | null;
}

interface ScheduleTimes {
  type: ScheduleType;
  /** RECURRING: when it starts, each time for durationMinutes (1 if not set) */
  cronExpression?: string | null;
  durationMinutes?: number | null;
  timezone: string;
  /** The other types: ISO 8601 */
  startTime?: string | null;
  endTime?: string | null;
}

export interface ScheduleRequest extends ScheduleTimes {
  name: string;
  keyPattern: string;
  limits: ScheduleLimits;
  priority: number;
}

export interface ScheduleResponse extends ScheduleRequest {
  /** In force right now */
  active: boolean;
  enabled: boolean;
}

export interface EmergencyScheduleRequest {
  keyPattern: string;
  /** ISO 8601, like PT15M */
  duration: string;
  capacity: number;
  refillRate: number;
}
