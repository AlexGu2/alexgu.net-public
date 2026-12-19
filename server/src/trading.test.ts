import assert from "node:assert/strict";
import { existsSync } from "node:fs";
import { mkdir, mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import { startServer, type Running } from "./test-support.ts";
import { lastRunFrom, parseCsv, readTrading } from "./trading.ts";

/** Alex's real trading project, when it is on this computer: the reader must handle its files without failing. */
const REAL_TRADING_FOLDER = path.join(process.env.USERPROFILE ?? "", "Documents", "trading");

describe("reading the trading project's files", () => {
  let folder: string;

  beforeEach(async () => {
    folder = await mkdtemp(path.join(tmpdir(), "alex-trading-"));
  });

  afterEach(async () => {
    await rm(folder, { recursive: true, force: true });
  });

  async function write(relative: string, text: string): Promise<void> {
    await mkdir(path.dirname(path.join(folder, relative)), { recursive: true });
    await writeFile(path.join(folder, relative), text);
  }

  it("reads quoted fields with commas in them, as Python writes them", () => {
    assert.deepEqual(parseCsv('a,b\r\n1,"x, y"\r\n2,"say ""hi"""\r\n'), [
      ["a", "b"],
      ["1", "x, y"],
      ["2", 'say "hi"'],
    ]);
  });

  it("makes one book per ledger name, oldest day first, with the newest note", async () => {
    await write(
      "paper/ledger.csv",
      [
        "book,source,date,close,trade_usd,equity,benchmark,weight,next_target,note",
        "vol:SPY,yf,2026-12-01,1,0,100000,100000,0,0,opened",
        "vol:SPY,yf,2026-12-03,1,0,101000,103000,0,0,",
        'vol:SPY,yf,2026-12-02,1,0,100500,102000,0,0,"missed 1 bar(s), order expired"',
      ].join("\n"),
    );
    const report = await readTrading(folder);
    assert.equal(report.found, true);
    assert.equal(report.books.length, 1);
    const [book] = report.books;
    assert.equal(book.name, "vol:SPY");
    assert.equal(book.benchmarkName, "SPY buy and hold");
    assert.deepEqual(
      book.points.map((point) => point.date),
      ["2026-12-01", "2026-12-02", "2026-12-03"],
    );
    assert.deepEqual(book.points[2], { date: "2026-12-03", equity: 101000, benchmark: 103000 });
    assert.equal(book.note, "missed 1 bar(s), order expired");
  });

  it("compares the multi-asset books and the wheel with SPY, and the DCA book with the money put in", async () => {
    await write(
      "paper/portfolio_ledger.csv",
      "book,date,equity,spy_buy_hold,invested,trade_usd,holdings,note\nsixty_forty,2026-12-03,99983.82,100017.59,1,0,SPY:60% IEF:40%,\n",
    );
    await write(
      "paper/wheel_ledger.csv",
      "date,equity,spy_buy_hold,state,spot,option,option_mark,note\n2026-12-03,100003.49,100043.31,cash,739,P724,7.12,\n",
    );
    await write(
      "paper/dca_ledger.csv",
      "date,price,shares_bought,total_shares,invested,value\n2026-12-01,679.33,0.73,0.73,500.0,499.88\n",
    );
    const books = (await readTrading(folder)).books;
    assert.deepEqual(
      books.map((book) => [book.name, book.benchmarkName, book.comparedWithMoneyIn]),
      [
        ["sixty_forty", "SPY buy and hold", false],
        ["wheel", "SPY buy and hold", false],
        ["dca_voo", "Money put in", true],
      ],
    );
    assert.deepEqual(books[2].points[0], { date: "2026-12-01", equity: 499.88, benchmark: 500 });
  });

  it("finds the newest daily run and its FAILED lines", () => {
    const log = [
      "===== 2026-12-02T15:30:01 =====",
      "putcall FAILED: old",
      "===== 2026-12-03T15:30:01 =====",
      "SPY ok",
      "kalshi FAILED: timed out",
    ].join("\r\n");
    assert.deepEqual(lastRunFrom(log), {
      startedAt: "2026-12-03T15:30:01",
      failed: ["kalshi FAILED: timed out"],
    });
    assert.equal(lastRunFrom("no blocks here"), null);
  });

  it("says nothing was found for a missing or empty folder, without failing", async () => {
    assert.deepEqual(await readTrading(null), { found: false, books: [], lastRun: null });
    assert.deepEqual(await readTrading(path.join(folder, "missing")), {
      found: false,
      books: [],
      lastRun: null,
    });
    assert.deepEqual(await readTrading(folder), { found: false, books: [], lastRun: null });
  });

  it("skips rows whose numbers do not read and an empty ledger", async () => {
    await write("paper/ledger.csv", "book,date,equity,benchmark\nvol:SPY,2026-12-01,,100\n");
    await write("paper/wheel_ledger.csv", "");
    assert.deepEqual((await readTrading(folder)).books, []);
  });

  it(
    "reads the real trading project's files on this computer without failing",
    { skip: !existsSync(REAL_TRADING_FOLDER) },
    async () => {
      const report = await readTrading(REAL_TRADING_FOLDER);
      assert.equal(report.found, true);
      assert.ok(report.books.length > 0);
      for (const book of report.books) {
        for (const point of book.points) {
          assert.ok(Number.isFinite(point.equity) && Number.isFinite(point.benchmark), book.name);
        }
      }
    },
  );
});

describe("the Trading tab", () => {
  it("needs the dashboard login for its numbers, and serves its page", async () => {
    const root = await mkdtemp(path.join(tmpdir(), "alex-trading-server-"));
    const running = await startServer(root, { tradingFolder: null });
    try {
      await running.passwords.set("secret-pass-word");
      assert.equal((await fetch(`${running.base}/api/trading`)).status, 401);
      const page = await fetch(`${running.base}/trading`);
      assert.equal(page.status, 200);
      assert.match(await page.text(), /<title>Alex Dashboard: Trading<\/title>/);
    } finally {
      await running.stop();
      await rm(root, { recursive: true, force: true });
    }
  });
});

describe("the research autopilot switch", () => {
  let root: string;
  let running: Running;
  let folder: string;

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-autopilot-"));
    folder = path.join(root, "autopilot");
    running = await startServer(root, { autopilotFolder: folder, tradingFolder: null, now: () => 7_000 });
  });

  afterEach(async () => {
    await running.stop();
    await rm(root, { recursive: true, force: true });
  });

  async function post(body: unknown): Promise<Response> {
    return fetch(`${running.base}/api/trading/autopilot`, { method: "POST", body: JSON.stringify(body) });
  }

  it("leaves an on or off request for the helper and shows it as waiting", async () => {
    assert.equal((await post({ wanted: "on" })).status, 200);
    assert.deepEqual(JSON.parse(await readFile(path.join(folder, "request.json"), "utf8")), {
      wanted: "on",
      at: 7_000,
    });
    const report = (await (await fetch(`${running.base}/api/trading`)).json()) as {
      autopilot: { pending: unknown; helperSeen: boolean };
    };
    assert.deepEqual(report.autopilot.pending, { wanted: "on", at: 7_000 });
    assert.equal(report.autopilot.helperSeen, false);
  });

  it("refuses anything but on and off, so nothing else can reach the PC", async () => {
    for (const body of [{ wanted: "status" }, { wanted: "on; del *" }, {}, null]) {
      assert.equal((await post(body)).status, 400, JSON.stringify(body));
    }
    assert.equal(existsSync(path.join(folder, "request.json")), false);
  });

  it("shows what the helper last reported, including a status file written with a byte-order mark", async () => {
    await mkdir(folder, { recursive: true });
    await writeFile(
      path.join(folder, "status.json"),
      '﻿{"lines":["firm ON (Ready); last run x"],"checkedAt":5000,"lastResult":"firm ON: a research round"}',
    );
    const report = (await (await fetch(`${running.base}/api/trading`)).json()) as { autopilot: unknown };
    assert.deepEqual(report.autopilot, {
      helperSeen: true,
      lines: ["firm ON (Ready); last run x"],
      checkedAt: 5000,
      lastResult: "firm ON: a research round",
      pending: null,
    });
  });

  it("needs the dashboard login to switch", async () => {
    await running.passwords.set("secret-pass-word");
    assert.equal((await post({ wanted: "on" })).status, 401);
  });
});

describe("Claude plan usage on the Trading tab", () => {
  it("shows what the status line script last saved, and nothing before it has", async () => {
    const root = await mkdtemp(path.join(tmpdir(), "alex-usage-"));
    const folder = path.join(root, "autopilot");
    const running = await startServer(root, { autopilotFolder: folder, tradingFolder: null });
    try {
      const usage = async (): Promise<unknown> =>
        ((await (await fetch(`${running.base}/api/trading`)).json()) as { claudeUsage: unknown }).claudeUsage;
      assert.equal(await usage(), null);
      await mkdir(folder, { recursive: true });
      await writeFile(
        path.join(folder, "usage.json"),
        '{"fiveHour":{"usedPercent":23.5,"resetsAt":1000},"sevenDay":null,"savedAt":900}',
      );
      assert.deepEqual(await usage(), {
        fiveHour: { usedPercent: 23.5, resetsAt: 1000 },
        sevenDay: null,
        savedAt: 900,
      });
    } finally {
      await running.stop();
      await rm(root, { recursive: true, force: true });
    }
  });
});

describe("The research report on the Trading tab", () => {
  it("passes on results/REPORT.md, and null before the firm has written one", async () => {
    const root = await mkdtemp(path.join(tmpdir(), "alex-report-"));
    const folder = path.join(root, "trading");
    const running = await startServer(root, { tradingFolder: folder });
    try {
      const report = async (): Promise<unknown> =>
        ((await (await fetch(`${running.base}/api/trading`)).json()) as { report: unknown }).report;
      assert.equal(await report(), null);
      await mkdir(path.join(folder, "results"), { recursive: true });
      await writeFile(path.join(folder, "results", "REPORT.md"), "# Report\n\n- nothing beat SPY\n");
      assert.equal(await report(), "# Report\n\n- nothing beat SPY\n");
    } finally {
      await running.stop();
      await rm(root, { recursive: true, force: true });
    }
  });
});
