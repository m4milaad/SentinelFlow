import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import App from "@/App";
import { mockServer } from "./server";

const metrics = { keyMetrics: {}, totalAllowedRequests: 0, totalDeniedRequests: 0, redisConnected: true };

/** Opens the whole app on one page, signed in. */
export const openPage = async (path: string, title: string, routes: Record<string, unknown> = {}) => {
  sessionStorage.setItem("adminToken", "test-token");
  window.history.replaceState(null, "", path);
  const server = mockServer({ "GET /metrics": metrics, "GET /admin/keys": { keys: [] }, ...routes });
  const user = userEvent.setup();
  render(<App />);
  await screen.findByRole("heading", { level: 1, name: title }, { timeout: 10_000 });
  return { ...server, user };
};
