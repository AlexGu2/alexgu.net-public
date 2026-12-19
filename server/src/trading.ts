import { readFile } from "node:fs/promises";
import path from "node:path";

/*
 * Reads the paper-trading results that Alex's trading research project writes to its own folder, for the Trading
 * tab of the dashboard. Read only: it opens a few files in that folder and never writes, runs or downloads anything.
 * A missing or empty file means that book is left out, never an error.
 */

/** One day of a paper book: its value and the value of what it is compared with, both in dollars. */
export interface BookPoint {
  date: string;
  equity: number;
  benchmark: number;
}

export interface Book {
  name: string;
  /** What the book is compared with, as shown on the page. */
  benchmarkName: string;
  /** True for the DCA book, whose comparison is the money put in rather than a market. */
  comparedWithMoneyIn: boolean;
  points: BookPoint[];
  /** The newest note the trading code wrote for this book, or "" when there is none. */
  note: string;
}

export interface TradingReport {
  /** False when the trading folder is not set up or not found, so the page can say "no data yet". */
  found: boolean;
  books: Book[];
  /** The newest daily run: when it started, and its lines that say FAILED. */
  lastRun: { startedAt: string; failed: string[] } | null;
}

/** Splits CSV text into rows of fields, following quotes the way Python's csv module writes them. */
export function parseCsv(text: string): string[][] {
  const rows: string[][] = [];
  let row: string[] = [];
  let field = "";
  let quoted = false;
  for (let index = 0; index < text.length; index++) {
    const character = text[index];
    if (quoted) {
      if (character === '"' && text[index + 1] === '"') {
        field += '"';
        index++;
      } else if (character === '"') {
        quoted = false;
      } else {
        field += character;
      }
    } else if (character === '"') {
      quoted = true;
    } else if (character === ",") {
      row.push(field);
      field = "";
    } else if (character === "\n" || character === "\r") {
      if (character === "\r" && text[index + 1] === "\n") index++;
      row.push(field);
      if (row.length > 1 || row[0] !== "") rows.push(row);
      row = [];
      field = "";
    } else {
      field += character;
    }
  }
  row.push(field);
  if (row.length > 1 || row[0] !== "") rows.push(row);
  return rows;
}

/** The rows of a CSV file as records keyed by its header, or none when the file is missing. */
async function readRecords(file: string): Promise<Record<string, string>[]> {
  let text: string;
  try {
    text = await readFile(file, "utf8");
  } catch {
    return [];
  }
  const [header, ...rows] = parseCsv(text);
  if (header === undefined) return [];
  return rows.map((fields) =>
    Object.fromEntries(header.map((name, index) => [name.trim(), fields[index] ?? ""])),
  );
}

function numberFrom(text: string | undefined): number | null {
  if (text === undefined || text.trim() === "") return null;
  const value = Number(text);
  return Number.isFinite(value) ? value : null;
}

/**
 * Turns ledger rows into books, one per value of `nameOf`. A row whose numbers do not read is skipped; when a date
 * appears twice (a rerun of the same day) the later row wins.
 */
function booksFrom(
  rows: Record<string, string>[],
  nameOf: (row: Record<string, string>) => string,
  equityColumn: string,
  benchmarkColumn: string,
  benchmarkName: (name: string) => string,
): Book[] {
  const byName = new Map<string, { points: Map<string, BookPoint>; note: string }>();
  for (const row of rows) {
    const name = nameOf(row);
    const equity = numberFrom(row[equityColumn]);
    const benchmark = numberFrom(row[benchmarkColumn]);
    const date = row.date ?? "";
    if (name === "" || date === "" || equity === null || benchmark === null) continue;
    const book = byName.get(name) ?? { points: new Map<string, BookPoint>(), note: "" };
    book.points.set(date, { date, equity, benchmark });
    if ((row.note ?? "").trim() !== "") book.note = row.note.trim();
    byName.set(name, book);
  }
  return [...byName].map(([name, book]) => ({
    name,
    benchmarkName: benchmarkName(name),
    comparedWithMoneyIn: false,
    points: [...book.points.values()].sort((a, b) => a.date.localeCompare(b.date)),
    note: book.note,
  }));
}

/** The newest block of the daily log (blocks start with "===== <time> =====") and its FAILED lines. */
export function lastRunFrom(log: string): TradingReport["lastRun"] {
  const lines = log.split(/\r?\n/);
  let start = -1;
  for (let index = lines.length - 1; index >= 0; index--) {
    if (/^=====\s.*\s=====$/.test(lines[index].trim())) {
      start = index;
      break;
    }
  }
  if (start === -1) return null;
  const startedAt = lines[start]
    .trim()
    .replace(/^=+\s*/, "")
    .replace(/\s*=+$/, "");
  const failed = lines.slice(start + 1).filter((line) => line.includes("FAILED"));
  return { startedAt, failed };
}

export async function readTrading(folder: string | null): Promise<TradingReport> {
  if (folder === null) return { found: false, books: [], lastRun: null };
  const paper = path.join(folder, "paper");
  const [single, portfolios, wheel, dca] = await Promise.all([
    readRecords(path.join(paper, "ledger.csv")),
    readRecords(path.join(paper, "portfolio_ledger.csv")),
    readRecords(path.join(paper, "wheel_ledger.csv")),
    readRecords(path.join(paper, "dca_ledger.csv")),
  ]);
  const books = [
    ...booksFrom(
      single,
      (row) => row.book ?? "",
      "equity",
      "benchmark",
      (name) => `${name.split(":")[1] ?? "the same ETF"} buy and hold`,
    ),
    ...booksFrom(
      portfolios,
      (row) => row.book ?? "",
      "equity",
      "spy_buy_hold",
      () => "SPY buy and hold",
    ),
    ...booksFrom(
      wheel,
      () => "wheel",
      "equity",
      "spy_buy_hold",
      () => "SPY buy and hold",
    ),
    ...booksFrom(
      dca,
      () => "dca_voo",
      "value",
      "invested",
      () => "Money put in",
    ).map((book) => ({
      ...book,
      comparedWithMoneyIn: true,
    })),
  ].filter((book) => book.points.length > 0);
  let lastRun: TradingReport["lastRun"] = null;
  try {
    lastRun = lastRunFrom(await readFile(path.join(folder, "logs", "daily.log"), "utf8"));
  } catch {
    lastRun = null;
  }
  const found = books.length > 0 || lastRun !== null;
  return { found, books, lastRun };
}

/** The research firm's own summary, results/REPORT.md, as Markdown text; null when it has not written one yet. */
export async function readReport(folder: string | null): Promise<string | null> {
  if (folder === null) return null;
  try {
    return await readFile(path.join(folder, "results", "REPORT.md"), "utf8");
  } catch {
    return null;
  }
}
