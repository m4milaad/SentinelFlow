import { act, fireEvent, render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { Link, navigate, NavLink, useLocation } from "./router";

const Path = () => <output>{useLocation().pathname}</output>;
const shown = () => screen.getByRole("status").textContent;

/** Whether the link kept the browser from doing its own thing */
const handled = (name: string, init = {}) => !fireEvent.click(screen.getByRole("link", { name }), init);

it("changes the page on a plain click only, and leaves the rest to the browser", () => {
  render(
    <>
      <Path />
      <Link to="/a?x=1#top">plain</Link>
      <Link to="/tab" target="_blank">tab</Link>
      <Link to="/frame" target="other">frame</Link>
    </>,
  );
  // jsdom cannot follow a link itself and says so
  vi.spyOn(console, "error").mockImplementation(() => {});
  for (const init of [{ ctrlKey: true }, { metaKey: true }, { shiftKey: true }, { altKey: true }, { button: 1 }]) {
    expect(handled("plain", init)).toBe(false);
  }
  expect(handled("tab")).toBe(false);
  expect(handled("frame")).toBe(false);
  expect(shown()).toBe("/");

  expect(handled("plain")).toBe(true);
  expect(shown()).toBe("/a");
  expect(window.location.search + window.location.hash).toBe("?x=1#top");
});

it("adds no history entry for the address that is open", () => {
  const push = vi.spyOn(window.history, "pushState");
  navigate("/a");
  navigate("/a");
  navigate("/a?x=1");
  expect(push.mock.calls.map(([, , url]) => url)).toEqual(["/a", "/a?x=1"]);
});

it("marks the current section, also below it, and follows Back", () => {
  render(
    <>
      <NavLink to="/" end>home</NavLink>
      <NavLink to="/keys">keys</NavLink>
    </>,
  );
  const current = () => screen.getAllByRole("link").filter((a) => a.getAttribute("aria-current") === "page").map((a) => a.textContent);
  act(() => navigate("/keys/7"));
  expect(current()).toEqual(["keys"]);
  act(() => navigate("/keyserver"));
  expect(current()).toEqual([]);
  act(() => {
    window.history.replaceState(null, "", "/");
    window.dispatchEvent(new PopStateEvent("popstate"));
  });
  expect(current()).toEqual(["home"]);
});
