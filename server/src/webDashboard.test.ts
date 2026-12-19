import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import path from "node:path";
import { describe, it } from "node:test";
import vm from "node:vm";

interface Series {
  day: string;
  rating: number;
}

interface DashboardData {
  dayKey(time: number): string;
  focusByDay(
    sessions: { startedAt: number; seconds: number }[],
    days: number,
    now: number,
  ): { day: string; seconds: number }[];
  todaySeconds(sessions: { startedAt: number; seconds: number }[], now: number): number;
  formatDuration(seconds: number): string;
  startOfWeek(now: number): number;
  countSince(items: Record<string, number>[], field: string, since: number): number;
  zetamacSummary(
    scores: { id: number; score: number; playedAt: number }[],
  ): { best: number; last: number; averageOfLastFive: number } | null;
  recentZetamac(scores: { id: number; score: number; playedAt: number }[], count: number): number[];
  ratingSeries(history: { day: string; mode: string; rating: number }[], mode: string): Series[];
  ratingChange(series: Series[]): number;
  friendlyDay(time: number, now: number): string;
}

function loadDashboardData(): DashboardData {
  const source = readFileSync(path.join(import.meta.dirname, "..", "web", "dashboardData.js"), "utf8");
  const context = vm.createContext({});
  vm.runInContext(`${source}\nglobalThis.dashboardData = DashboardData;`, context);
  return (context as { dashboardData: DashboardData }).dashboardData;
}

const data = loadDashboardData();

// Results come from another JavaScript realm, so compare plain copies.
const plain = <T>(value: T): T => JSON.parse(JSON.stringify(value)) as T;

// Times are built from local calendar parts, so these tests give the same answers in any time zone.
const at = (month: number, day: number, hour = 12): number => new Date(2026, month - 1, day, hour).getTime();
const NOW = at(11, 16, 15); // Monday 16 November 2026, 3 pm

describe("the dashboard's arithmetic", () => {
  it("names a day by the viewer's calendar, so a late-night session counts for that evening", () => {
    assert.equal(data.dayKey(at(11, 16, 23)), "2026-11-16");
    assert.equal(data.dayKey(at(11, 17, 0)), "2026-11-17");
  });

  it("adds up focus time per day for the last days, with zero for days with none", () => {
    const sessions = [
      { startedAt: at(11, 16, 9), seconds: 1500 },
      { startedAt: at(11, 16, 13), seconds: 900 },
      { startedAt: at(11, 14, 20), seconds: 600 },
    ];
    const days = data.focusByDay(sessions, 4, NOW);
    assert.deepEqual(plain(days.map((entry) => [entry.day, entry.seconds])), [
      ["2026-11-13", 0],
      ["2026-11-14", 600],
      ["2026-11-15", 0],
      ["2026-11-16", 2400],
    ]);
  });

  it("goes back across a month end without skipping or repeating a day", () => {
    const days = data.focusByDay([], 3, at(12, 1, 10));
    assert.deepEqual(plain(days.map((entry) => entry.day)), ["2026-11-29", "2026-11-30", "2026-12-01"]);
  });

  it("finds today's focus time only", () => {
    const sessions = [
      { startedAt: at(11, 16, 8), seconds: 1200 },
      { startedAt: at(11, 15, 22), seconds: 5000 },
    ];
    assert.equal(data.todaySeconds(sessions, NOW), 1200);
    assert.equal(data.todaySeconds([], NOW), 0);
  });

  it("shows durations in hours and minutes", () => {
    assert.equal(data.formatDuration(0), "0m");
    assert.equal(data.formatDuration(59), "0m");
    assert.equal(data.formatDuration(25 * 60), "25m");
    assert.equal(data.formatDuration(60 * 60), "1h");
    assert.equal(data.formatDuration(85 * 60 + 30), "1h 25m");
  });

  it("starts the week on Monday, including when today is Sunday", () => {
    assert.equal(data.startOfWeek(at(11, 16, 15)), at(11, 16, 0)); // a Monday
    assert.equal(data.startOfWeek(at(11, 19, 8)), at(11, 16, 0)); // that Thursday
    assert.equal(data.startOfWeek(at(11, 22, 23)), at(11, 16, 0)); // the Sunday after
  });

  it("counts applications from a date on", () => {
    const jobs = [{ appliedAt: at(11, 16, 9) }, { appliedAt: at(11, 15, 9) }, { appliedAt: at(11, 10, 9) }];
    assert.equal(data.countSince(jobs, "appliedAt", at(11, 16, 0)), 1);
    assert.equal(data.countSince(jobs, "appliedAt", at(11, 1, 0)), 3);
  });

  it("summarises Zetamac scores: best, newest, and the average of the newest five", () => {
    assert.equal(data.zetamacSummary([]), null);
    const scores = [
      { id: 1, score: 30, playedAt: at(11, 1) },
      { id: 2, score: 50, playedAt: at(11, 2) },
      { id: 3, score: 40, playedAt: at(11, 10) },
      { id: 4, score: 42, playedAt: at(11, 11) },
      { id: 5, score: 44, playedAt: at(11, 12) },
      { id: 6, score: 46, playedAt: at(11, 13) },
      { id: 7, score: 48, playedAt: at(11, 14) },
    ];
    // The newest five are 40, 42, 44, 46 and 48, which average 44. The older 50 only counts as the best.
    assert.deepEqual(plain(data.zetamacSummary(scores)), { best: 50, last: 48, averageOfLastFive: 44 });
  });

  it("lists the newest scores oldest first, for drawing left to right", () => {
    const scores = [
      { id: 3, score: 40, playedAt: at(11, 3) },
      { id: 1, score: 30, playedAt: at(11, 1) },
      { id: 2, score: 35, playedAt: at(11, 2) },
    ];
    assert.deepEqual(plain(data.recentZetamac(scores, 2)), [35, 40]);
  });

  it("follows one kind of chess game over time and says how far it moved", () => {
    const history = [
      { day: "2026-11-14", mode: "rapid", rating: 700 },
      { day: "2026-11-14", mode: "blitz", rating: 600 },
      { day: "2026-11-16", mode: "rapid", rating: 712 },
    ];
    const rapid = data.ratingSeries(history, "rapid");
    assert.deepEqual(plain(rapid.map((point) => point.rating)), [700, 712]);
    assert.equal(data.ratingChange(rapid), 12);
    assert.equal(data.ratingChange(data.ratingSeries(history, "blitz")), 0);
    assert.equal(data.ratingChange([]), 0);
  });

  it("says Today and Yesterday for recent days", () => {
    assert.equal(data.friendlyDay(at(11, 16, 9), NOW), "Today");
    assert.equal(data.friendlyDay(at(11, 15, 23), NOW), "Yesterday");
    assert.notEqual(data.friendlyDay(at(11, 10, 9), NOW), "Today");
  });
});
