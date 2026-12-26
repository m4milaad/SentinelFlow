import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { expect, it, vi } from "vitest";
import App from "./App";
import { ErrorBoundary } from "./components/ErrorBoundary";
import { openPage } from "./test/app";
import { json, mockServer } from "./test/server";

it("shows the sign-in page first, the reason of a refusal, and then the dashboard", async () => {
  const server = mockServer({
    "POST /admin/auth/token": () => json({ message: "Wrong username or password" }, 401),
    "GET /metrics": { keyMetrics: {}, totalAllowedRequests: 0, totalDeniedRequests: 0, redisConnected: true },
    "GET /admin/keys": { keys: [] },
  });
  const user = userEvent.setup();
  render(<App />);
  await user.type(screen.getByLabelText("Username"), "admin");
  await user.type(screen.getByLabelText("Password"), "wrong");
  await user.click(screen.getByRole("button", { name: "Sign in" }));
  expect(await screen.findByRole("alert")).toHaveProperty("textContent", "Wrong username or password");
  expect(server.sent("GET")).toHaveLength(0);

  server.routes["POST /admin/auth/token"] = { token: "t" };
  await user.click(screen.getByRole("button", { name: "Sign in" }));
  await screen.findByRole("heading", { level: 1, name: "Dashboard" }, { timeout: 10_000 });
  expect(server.sent("POST")[1].body).toEqual({ username: "admin", password: "wrong" });
});

it("goes back to the sign-in page when the token has expired", async () => {
  sessionStorage.setItem("adminToken", "old");
  mockServer({ "GET /metrics": () => json({}, 401), "GET /admin/keys": () => json({}, 401) });
  vi.spyOn(console, "error").mockImplementation(() => {});
  render(<App />);
  await screen.findByLabelText("Password");
});

it("changes pages without a reload, and finds them by other words", async () => {
  const { user } = await openPage("/", "Dashboard", { "GET /api/ratelimit/schedule": [], "GET /api/ratelimit/adaptive/config": {} });
  await user.click(screen.getByRole("link", { name: "Scheduling" }));
  await screen.findByRole("heading", { level: 1, name: "Scheduling" }, { timeout: 10_000 });
  expect(window.location.pathname).toBe("/scheduling");

  await user.keyboard("{Control>}k{/Control}");
  await user.type(await screen.findByPlaceholderText("Go to a page"), "simulation{Enter}");
  await waitFor(() => expect(window.location.pathname).toBe("/algorithms"));

  window.history.back();
  await waitFor(() => expect(window.location.pathname).toBe("/scheduling"));
  await screen.findByRole("heading", { level: 1, name: "Scheduling" });
});

it("explains an unknown address", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  await openPage("/nope", "This page does not exist");
  expect(screen.getByRole("link", { name: "Go to the dashboard" }).getAttribute("href")).toBe("/");
});

it("collapses the menu, switches the theme and logs out", async () => {
  const { user } = await openPage("/", "Dashboard");
  await screen.findByText("Limits shared through Redis");
  await user.click(screen.getByRole("button", { name: "Collapse sidebar" }));
  expect(screen.getByRole("link", { name: "Scheduling" }).title).toBe("Scheduling");
  await user.click(screen.getByRole("button", { name: "Light mode" }));
  expect(document.documentElement.className).toBe("light");
  await user.click(screen.getByRole("button", { name: "Log out" }));
  await screen.findByLabelText("Password");
  expect(sessionStorage.getItem("adminToken")).toBeNull();
});

it("shows what went wrong instead of an empty page", () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const Broken = () => {
    throw new Error("Chart failed");
  };
  render(<ErrorBoundary><Broken /></ErrorBoundary>);
  expect(screen.getByText("Chart failed")).toBeTruthy();
  expect(screen.getByRole("button", { name: "Refresh Page" })).toBeTruthy();
});

it("keeps saved preferences instead of replacing them with the defaults", async () => {
  const saved = { theme: "dark", defaultTimeRange: "7d", autoRefresh: true };
  localStorage.setItem("appPreferences", JSON.stringify(saved));
  await openPage("/", "Dashboard");
  expect(JSON.parse(localStorage.getItem("appPreferences")!)).toEqual(saved);
});
