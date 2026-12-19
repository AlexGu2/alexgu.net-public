import assert from "node:assert/strict";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import { DashboardStore } from "./dashboardStore.ts";

const DAY = 24 * 60 * 60 * 1000;
const NOON = Date.UTC(2026, 10, 16, 12);

describe("the dashboard's saved numbers", () => {
  let root: string;
  let store: DashboardStore;

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-dashboard-"));
    store = new DashboardStore(path.join(root, "dashboard.db"));
  });

  afterEach(async () => {
    store.close();
    await rm(root, { recursive: true, force: true });
  });

  it("keeps a focus session once, even if the phone sends it again after a bad connection", () => {
    const session = { id: "abc-1", startedAt: NOON, seconds: 1500, plannedSeconds: 1800 };
    assert.equal(store.addFocusSession(session), true);
    assert.equal(store.addFocusSession(session), false);
    assert.deepEqual(store.focusSessionsSince(NOON - DAY), [session]);
  });

  it("lists only the focus sessions from the period asked for, oldest first", () => {
    store.addFocusSession({ id: "old", startedAt: NOON - 10 * DAY, seconds: 600, plannedSeconds: 600 });
    store.addFocusSession({ id: "later", startedAt: NOON + 1000, seconds: 300, plannedSeconds: 600 });
    store.addFocusSession({ id: "first", startedAt: NOON, seconds: 900, plannedSeconds: 900 });
    assert.deepEqual(
      store.focusSessionsSince(NOON - DAY).map((session) => session.id),
      ["first", "later"],
    );
  });

  it("keeps job applications, newest first, and can remove one", () => {
    const first = store.addJob({ company: "Acme", role: "Intern", appliedAt: NOON - DAY });
    const second = store.addJob({ company: "Globex", role: "Engineer", appliedAt: NOON });
    assert.deepEqual(
      store.jobs().map((job) => job.company),
      ["Globex", "Acme"],
    );
    assert.equal(store.deleteJob(first.id), true);
    assert.equal(store.deleteJob(first.id), false);
    assert.deepEqual(
      store.jobs().map((job) => job.id),
      [second.id],
    );
  });

  it("keeps Zetamac scores, newest first, and can remove one", () => {
    const low = store.addZetamacScore({ score: 38, playedAt: NOON - DAY });
    store.addZetamacScore({ score: 44, playedAt: NOON });
    assert.deepEqual(
      store.zetamacScores().map((score) => score.score),
      [44, 38],
    );
    assert.equal(store.deleteZetamacScore(low.id), true);
    assert.equal(store.zetamacScores().length, 1);
  });

  it("remembers the chess.com name and the newest ratings", () => {
    assert.equal(store.chessUsername(), null);
    store.setChessUsername("some_player");
    assert.equal(store.chessUsername(), "some_player");
    store.setChessUsername(null);
    assert.equal(store.chessUsername(), null);
  });

  it("keeps one rating per mode per day, and the latest value wins that day", () => {
    store.saveChessRating("2026-11-15", "rapid", 700);
    store.saveChessRating("2026-11-16", "rapid", 710);
    store.saveChessRating("2026-11-16", "rapid", 715);
    store.saveChessRating("2026-11-16", "blitz", 650);
    assert.deepEqual(store.chessHistory(), [
      { day: "2026-11-15", mode: "rapid", rating: 700 },
      { day: "2026-11-16", mode: "blitz", rating: 650 },
      { day: "2026-11-16", mode: "rapid", rating: 715 },
    ]);
  });

  it("keeps everything after the server restarts", () => {
    store.addFocusSession({ id: "x", startedAt: NOON, seconds: 60, plannedSeconds: 60 });
    store.addJob({ company: "Acme", role: "Intern", appliedAt: NOON });
    store.setChessUsername("some_player");
    store.close();
    store = new DashboardStore(path.join(root, "dashboard.db"));
    assert.equal(store.focusSessionsSince(0).length, 1);
    assert.equal(store.jobs().length, 1);
    assert.equal(store.chessUsername(), "some_player");
  });
});
