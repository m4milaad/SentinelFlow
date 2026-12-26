import { expect, it } from "vitest";
import { headersToText, parseHeaders } from "./loadTests";

it("reads headers and writes them back", () => {
  const headers = parseHeaders("X-Tenant: demo\n\n  X-Url : http://a:80 \nX-Empty:");
  expect(headers).toEqual({ "X-Tenant": "demo", "X-Url": "http://a:80", "X-Empty": "" });
  expect(parseHeaders(headersToText(headers))).toEqual(headers);
});

it.each(["no colon", ": value", "bad name: x"])("rejects %j", (line) => {
  expect(() => parseHeaders(line)).toThrow(line.trim());
});
