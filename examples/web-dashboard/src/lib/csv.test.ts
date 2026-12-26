import { expect, it } from "vitest";
import { parseCsv, toCsv } from "./csv";

it("quotes separators, quotes and line breaks", () => {
  expect(toCsv([["a,b", 'say "hi"', "two\nlines", 5, null]])).toBe('"a,b","say ""hi""","two\nlines",5,\r\n');
});

it.each(["=1+1", "+1", "-1", "@SUM(A1)", "\t=1"])("does not let a spreadsheet run %j", (text) => {
  expect(toCsv([[text]]).replace(/^"/, "")).toMatch(/^'/);
});

it("keeps numbers as numbers, also negative ones", () => {
  expect(toCsv([[-5]])).toBe("-5\r\n");
});

it("reads back what it wrote", () => {
  const rows = [["name", "note"], ["=cmd", 'a "b", c;d'], ["user:*", "x\ny"]];
  expect(parseCsv(toCsv(rows))).toEqual(rows);
});

it("reads semicolons, a byte order mark, Windows line ends and empty lines", () => {
  expect(parseCsv("\uFEFFa;b\r\n\r\n1,5;2\r\n")).toEqual([["a", "b"], ["1,5", "2"]]);
});
