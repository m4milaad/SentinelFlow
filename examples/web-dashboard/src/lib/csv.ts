import { downloadText } from "./download";

export type Cell = string | number | null;

/** Spreadsheets run text that starts like a formula. Keys come from callers, so a leading ' keeps them text. */
const formula = /^[=+\-@\t\r]/;

const writeCell = (cell: Cell) => {
  if (cell === null) return "";
  if (typeof cell === "number") return String(cell);
  const text = formula.test(cell) ? `'${cell}` : cell;
  return /[",;\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
};

export const toCsv = (rows: Cell[][]) => rows.map((row) => row.map(writeCell).join(",")).join("\r\n") + "\r\n";

/** The first character makes Excel read it as UTF-8. */
export const downloadCsv = (name: string, rows: Cell[][]) => downloadText(name, `\uFEFF${toCsv(rows)}`, "text/csv");

/** Reads commas or semicolons, whichever the first line uses. Empty lines are left out. */
export const parseCsv = (source: string): string[][] => {
  const text = source.replace(/^\uFEFF/, "");
  const firstLine = text.split(/\r?\n/, 1)[0];
  const separator = firstLine.split(";").length > firstLine.split(",").length ? ";" : ",";

  const rows: string[][] = [];
  let row: string[] = [];
  let cell = "";
  let quoted = false;
  const endCell = () => {
    const value = cell.trim();
    row.push(value[0] === "'" && formula.test(value.slice(1)) ? value.slice(1) : value);
    cell = "";
  };
  const endRow = () => {
    endCell();
    if (row.some((value) => value !== "")) rows.push(row);
    row = [];
  };

  for (let i = 0; i < text.length; i++) {
    const char = text[i];
    if (quoted) {
      if (char !== '"') cell += char;
      else if (text[i + 1] === '"') {
        cell += '"';
        i++;
      } else quoted = false;
    } else if (char === '"' && cell.trim() === "") {
      cell = "";
      quoted = true;
    } else if (char === separator) endCell();
    else if (char === "\n") endRow();
    else if (char !== "\r") cell += char;
  }
  endRow();
  return rows;
};
