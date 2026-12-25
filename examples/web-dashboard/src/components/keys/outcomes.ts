export const outcomes: Record<number, { label: string; dot: string }> = {
  200: { label: "Allowed", dot: "bg-allowed" },
  429: { label: "Rejected", dot: "bg-denied" },
  401: { label: "Wrong API key", dot: "bg-caution" },
  403: { label: "Address blocked", dot: "bg-caution" },
};
