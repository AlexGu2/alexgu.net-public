import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import { DatabaseSync } from "node:sqlite";
import { DashboardStore } from "./dashboardStore.ts";
import { ItemDatabase } from "./database.ts";
import { NOT_CONFIGURED, loadLastReport, runSecondCopy, saveLastReport, statusOf } from "./secondCopy.ts";

describe("second copy", () => {
  let root: string;
  let photos: string;
  let thumbnails: string;
  let copy: string;
  let database: ItemDatabase;
  let dashboard: DashboardStore;
  const now = () => 1_800_000_000_000;

  beforeEach(() => {
    root = mkdtempSync(path.join(tmpdir(), "alex-photos-copy-"));
    photos = path.join(root, "photos");
    thumbnails = path.join(root, "thumbnails");
    copy = path.join(root, "external-drive", "alex-photos-copy");
    mkdirSync(photos, { recursive: true });
    mkdirSync(thumbnails, { recursive: true });
    database = new ItemDatabase(path.join(root, "alex-photos.db"));
    dashboard = new DashboardStore(path.join(root, "dashboard.db"));
  });

  afterEach(() => {
    database.close();
    dashboard.close();
    rmSync(root, { recursive: true, force: true });
  });

  function addPicture(relative: string, content: string, claimedSha?: string) {
    const location = path.join(photos, relative);
    mkdirSync(path.dirname(location), { recursive: true });
    writeFileSync(location, content);
    const sha256 = claimedSha ?? createHash("sha256").update(content).digest("hex");
    return database.insert({
      sha256,
      name: path.basename(relative),
      mime: "image/jpeg",
      size: Buffer.byteLength(content),
      takenAt: 1,
      path: relative,
      uploadedAt: 1,
    });
  }

  const run = () =>
    runSecondCopy({
      database,
      dashboard,
      photosDirectory: photos,
      thumbnailsDirectory: thumbnails,
      copyDirectory: copy,
      now,
    });

  it("copies every picture, checks it, and reports the counts", async () => {
    addPicture("2026/10/a.jpg", "first picture");
    addPicture("2026/11/b.jpg", "second picture");

    const report = await run();

    assert.equal(report.copied, 2);
    assert.equal(report.alreadyThere, 0);
    assert.deepEqual(report.problems, []);
    assert.equal(report.finishedAt, now());
    assert.equal(readFileSync(path.join(copy, "photos", "2026/10/a.jpg"), "utf8"), "first picture");
    assert.equal(readFileSync(path.join(copy, "photos", "2026/11/b.jpg"), "utf8"), "second picture");
  });

  it("copies only what is new on the next run", async () => {
    addPicture("2026/10/a.jpg", "first picture");
    await run();
    addPicture("2026/10/c.jpg", "third picture");

    const report = await run();

    assert.equal(report.copied, 1);
    assert.equal(report.alreadyThere, 1);
  });

  it("replaces a copy that has the wrong size", async () => {
    addPicture("2026/10/a.jpg", "first picture");
    await run();
    writeFileSync(path.join(copy, "photos", "2026/10/a.jpg"), "cut off");

    const report = await run();

    assert.equal(report.copied, 1);
    assert.equal(readFileSync(path.join(copy, "photos", "2026/10/a.jpg"), "utf8"), "first picture");
  });

  it("reports a picture whose file is missing on the server instead of stopping", async () => {
    addPicture("2026/10/a.jpg", "first picture");
    const lost = addPicture("2026/10/lost.jpg", "lost picture");
    rmSync(path.join(photos, lost.path));

    const report = await run();

    assert.equal(report.copied, 1);
    assert.equal(report.problems.length, 1);
    assert.match(report.problems[0], /lost\.jpg/);
  });

  it("never leaves a copy that does not match the stored fingerprint", async () => {
    addPicture("2026/10/odd.jpg", "picture whose record is wrong", "0".repeat(64));

    const report = await run();

    assert.equal(report.copied, 0);
    assert.equal(report.problems.length, 1);
    assert.match(report.problems[0], /odd\.jpg/);
    assert.equal(existsSync(path.join(copy, "photos", "2026/10/odd.jpg")), false);
    assert.equal(existsSync(path.join(copy, "photos", "2026/10/odd.jpg.part")), false);
  });

  it("keeps the copy of a picture after it is deleted from the library", async () => {
    const item = addPicture("2026/10/a.jpg", "first picture");
    await run();

    database.markTrashed(item.id, 5);
    rmSync(path.join(photos, item.path));
    const report = await run();

    assert.equal(report.problems.length, 0);
    assert.equal(readFileSync(path.join(copy, "photos", "2026/10/a.jpg"), "utf8"), "first picture");
  });

  it("copies previews that exist and saves a readable snapshot of the database", async () => {
    const item = addPicture("2026/10/a.jpg", "first picture");
    writeFileSync(path.join(thumbnails, `${item.id}.jpg`), "tiny");
    database.markThumbnail(item.id);

    await run();
    await run();

    assert.equal(readFileSync(path.join(copy, "thumbnails", `${item.id}.jpg`), "utf8"), "tiny");
    const snapshot = new DatabaseSync(path.join(copy, "alex-photos.db"));
    const row = snapshot.prepare("SELECT COUNT(*) AS total FROM items").get() as { total: number };
    snapshot.close();
    assert.equal(row.total, 1);
  });

  it("saves the dashboard data too, bringing it up to date on each run", async () => {
    const sessions = () => {
      const snapshot = new DatabaseSync(path.join(copy, "dashboard.db"));
      const row = snapshot.prepare("SELECT COUNT(*) AS total FROM focus_sessions").get() as { total: number };
      snapshot.close();
      return row.total;
    };
    dashboard.addFocusSession({ id: "one", startedAt: 1, seconds: 60, plannedSeconds: 60 });
    await run();
    assert.equal(sessions(), 1);

    dashboard.addFocusSession({ id: "two", startedAt: 2, seconds: 60, plannedSeconds: 60 });
    const report = await run();

    assert.equal(sessions(), 2);
    assert.deepEqual(report.problems, []);
  });

  it("fails clearly when the second copy's folder cannot be made", async () => {
    writeFileSync(path.join(root, "external-drive"), "a file, not a folder");
    addPicture("2026/10/a.jpg", "first picture");

    await assert.rejects(run);
  });

  it("describes the second copy for the status page", () => {
    assert.equal(NOT_CONFIGURED.configured, false);
    const waiting = statusOf(null, false);
    assert.deepEqual([waiting.configured, waiting.finishedAt, waiting.running], [true, null, false]);

    const done = statusOf(
      { finishedAt: 7, alreadyThere: 3, copied: 2, problems: ["a.jpg is odd", "b.jpg is odd"] },
      true,
    );
    assert.deepEqual(
      [done.running, done.finishedAt, done.copied, done.alreadyThere, done.problems, done.firstProblem],
      [true, 7, 2, 3, 2, "a.jpg is odd"],
    );
  });

  it("remembers the last report across a restart and ignores a damaged file", () => {
    const file = path.join(root, "second-copy.json");
    assert.equal(loadLastReport(file), null);

    saveLastReport(file, { finishedAt: 9, alreadyThere: 1, copied: 4, problems: [] });
    assert.deepEqual(loadLastReport(file), { finishedAt: 9, alreadyThere: 1, copied: 4, problems: [] });

    writeFileSync(file, "{ not json");
    assert.equal(loadLastReport(file), null);
  });
});
