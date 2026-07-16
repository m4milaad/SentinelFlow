const names: Record<string, string> = {
  TOKEN_BUCKET: "Token bucket",
  SLIDING_WINDOW: "Sliding window",
  FIXED_WINDOW: "Fixed window",
  LEAKY_BUCKET: "Leaky bucket",
  COMPOSITE: "Composite",
};

/** Accepts both spellings in use: TOKEN_BUCKET and token-bucket. */
export const algorithmName = (algorithm: string) =>
  names[algorithm.toUpperCase().replace("-", "_")] ?? algorithm;

/** Requests per second: one decimal while small, so slow traffic does not show as 0. */
export const formatRate = (rate: number) =>
  rate.toLocaleString(undefined, { maximumFractionDigits: rate < 10 ? 1 : 0 });

export const formatPercent = (part: number, total: number) => {
  const percent = total > 0 ? (part / total) * 100 : 0;
  return percent > 0 && percent < 0.1 ? "<0.1%" : `${percent.toLocaleString(undefined, { maximumFractionDigits: 1 })}%`;
};

export const formatTime = (at: number) => new Date(at).toLocaleTimeString();
