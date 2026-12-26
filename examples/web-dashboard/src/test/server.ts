import { vi } from "vitest";

interface Call {
  method: string;
  path: string;
  query: Record<string, string>;
  body: unknown;
  headers: Record<string, string>;
}

export const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

export const noContent = () => new Response(null, { status: 204 });

/**
 * Stands in for the server at the network edge, so the real API client is tested too.
 * Routes are written "GET /metrics". An answer is a JSON value, or a function that may return a Response.
 */
export const mockServer = (routes: Record<string, unknown>) => {
  const calls: Call[] = [];
  vi.stubGlobal("fetch", async (input: string, init: RequestInit = {}) => {
    const url = new URL(input, "http://localhost");
    const call: Call = {
      method: init.method ?? "GET",
      path: url.pathname,
      query: Object.fromEntries(url.searchParams),
      body: typeof init.body === "string" ? JSON.parse(init.body) : undefined,
      headers: init.headers as Record<string, string>,
    };
    calls.push(call);
    const route = `${call.method} ${call.path}`;
    if (!(route in routes)) return json({ message: `No answer for ${route}` }, 500);
    const answer = routes[route];
    const result: unknown = typeof answer === "function" ? await (answer as (call: Call) => unknown)(call) : answer;
    return result instanceof Response ? result : json(result);
  });
  return {
    routes,
    sent: (method: string, path?: string) => calls.filter((c) => c.method === method && (!path || c.path === path)),
  };
};

/** Collects what the page would save, as [file name, text]. */
export const collectDownloads = () => {
  const files: [string, Promise<string>][] = [];
  let blob = new Blob();
  URL.createObjectURL = (data) => {
    blob = data as Blob;
    return "blob:test";
  };
  URL.revokeObjectURL = () => {};
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (this: HTMLAnchorElement) {
    files.push([this.download, blob.text()]);
  });
  return files;
};
