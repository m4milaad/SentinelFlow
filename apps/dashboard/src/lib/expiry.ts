import type { ApiKey } from "@/types/management";

const DAY = 86_400_000;

/** "Expires in 3 days" for a working API key in its last week, otherwise null. */
export const expiresIn = ({ enabled, expiresAt }: Pick<ApiKey, "enabled" | "expiresAt">) => {
  const left = expiresAt ? Date.parse(expiresAt) - Date.now() : Infinity;
  if (!enabled || left <= 0 || left > 7 * DAY) return null;
  const days = Math.floor(left / DAY);
  if (days === 0) return "Expires within a day";
  return `Expires in ${days} ${days === 1 ? "day" : "days"}`;
};
