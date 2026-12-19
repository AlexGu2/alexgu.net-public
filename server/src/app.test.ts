import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { existsSync, readdirSync, readFileSync, utimesSync } from "node:fs";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import {
  OCTOBER_2026,
  filesUnder,
  finish,
  lookup,
  metaFor,
  sendPiece,
  startServer,
  startUpload,
  uploadInPieces,
  type Running,
} from "./test-support.ts";
import { UploadSessions } from "./uploads.ts";

describe("the Alex Photos server", () => {
  let root: string;
  let running: Running;

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-photos-test-"));
    running = await startServer(root);
  });

  afterEach(async () => {
    await running.stop();
    await rm(root, { recursive: true, force: true });
  });

  it("saves a file sent in pieces, byte for byte, in a year/month folder", async () => {
    const content = Buffer.from("pretend this is a photo, long enough to need several pieces");
    const response = await uploadInPieces(running, "IMG_1.jpg", content, 7);
    const body = (await response.json()) as { id: number; duplicate: boolean; sha256: string };
    assert.equal(response.status, 201);
    assert.equal(body.duplicate, false);
    assert.equal(body.sha256, createHash("sha256").update(content).digest("hex"));

    assert.deepEqual(readFileSync(path.join(root, "photos", "2026", "10", "IMG_1.jpg")), content);
    const found = await lookup(running, [{ name: "IMG_1.jpg", size: content.length, takenAt: OCTOBER_2026 }]);
    assert.deepEqual(found, { backedUp: [true] });
    assert.deepEqual(filesUnder(path.join(root, "incoming")), []);
  });

  it("carries on from where it stopped after the connection drops", async () => {
    const content = Buffer.from("0123456789abcdefghijklmnopqrstuvwxyz");
    const meta = metaFor("video.mp4", content);
    const first = await startUpload(running, meta);
    await sendPiece(running, first.uploadId, 0, content.subarray(0, 10));

    const again = await startUpload(running, meta);
    assert.equal(again.uploadId, first.uploadId);
    assert.equal(again.offset, 10);

    await sendPiece(running, again.uploadId, 10, content.subarray(10));
    const response = await finish(running, again.uploadId);
    assert.equal(response.status, 201);
    assert.deepEqual(readFileSync(path.join(root, "photos", "2026", "10", "video.mp4")), content);
  });

  it("carries on after the server itself is restarted in the middle of an upload", async () => {
    const content = Buffer.from("a long video that the server restarts during");
    const meta = metaFor("long.mp4", content);
    const first = await startUpload(running, meta);
    await sendPiece(running, first.uploadId, 0, content.subarray(0, 12));
    await running.stop();

    running = await startServer(root);
    const resumed = await startUpload(running, meta);
    assert.equal(resumed.offset, 12);
    await sendPiece(running, resumed.uploadId, 12, content.subarray(12));
    const finished = await finish(running, resumed.uploadId);
    assert.equal(finished.status, 201);
    // The first part arrived before the restart, so the fingerprint has to come from reading the whole file.
    assert.equal(
      ((await finished.json()) as { sha256: string }).sha256,
      createHash("sha256").update(content).digest("hex"),
    );
    assert.deepEqual(readFileSync(path.join(root, "photos", "2026", "10", "long.mp4")), content);
  });

  it("still fingerprints a file correctly after pieces were refused or sent twice along the way", async () => {
    const content = Buffer.from("0123456789abcdefghij");
    const { uploadId } = await startUpload(running, metaFor("messy.jpg", content));
    await sendPiece(running, uploadId, 0, content.subarray(0, 6));
    assert.equal((await sendPiece(running, uploadId, 10, content.subarray(10, 14))).status, 409);
    assert.equal((await sendPiece(running, uploadId, 0, content.subarray(0, 6))).status, 409);
    await sendPiece(running, uploadId, 6, content.subarray(6, 13));
    await sendPiece(running, uploadId, 13, content.subarray(13));

    const finished = await finish(running, uploadId);
    assert.equal(finished.status, 201);
    assert.equal(
      ((await finished.json()) as { sha256: string }).sha256,
      createHash("sha256").update(content).digest("hex"),
    );
  });

  it("refuses a piece that does not start where the server stopped, and says where that is", async () => {
    const content = Buffer.from("0123456789");
    const { uploadId } = await startUpload(running, metaFor("a.jpg", content));
    await sendPiece(running, uploadId, 0, content.subarray(0, 4));

    const wrong = await sendPiece(running, uploadId, 6, content.subarray(6));
    assert.equal(wrong.status, 409);
    assert.equal(((await wrong.json()) as { offset: number }).offset, 4);

    const repeated = await sendPiece(running, uploadId, 0, content.subarray(0, 4));
    assert.equal(repeated.status, 409);
    assert.equal(((await repeated.json()) as { offset: number }).offset, 4);
  });

  it("refuses to finish a file that has not fully arrived, and saves nothing", async () => {
    const content = Buffer.from("0123456789");
    const { uploadId } = await startUpload(running, metaFor("half.jpg", content));
    await sendPiece(running, uploadId, 0, content.subarray(0, 5));

    const response = await finish(running, uploadId);
    assert.equal(response.status, 400);
    assert.equal(((await response.json()) as { offset: number }).offset, 5);
    assert.equal(running.database.count(), 0);
    assert.deepEqual(filesUnder(path.join(root, "photos")), []);
  });

  it("refuses data beyond the size the phone announced", async () => {
    const { uploadId } = await startUpload(running, metaFor("small.jpg", Buffer.from("12345")));
    const response = await sendPiece(running, uploadId, 0, Buffer.from("123456789"));
    assert.equal(response.status, 400);
    assert.deepEqual(filesUnder(path.join(root, "photos")), []);
  });

  it("still knows about uploads after the server is restarted", async () => {
    const content = Buffer.from("survives a restart");
    await uploadInPieces(running, "keep.jpg", content);
    await running.stop();

    running = await startServer(root);
    const found = await lookup(running, [
      { name: "keep.jpg", size: content.length, takenAt: OCTOBER_2026 },
      { name: "other.jpg", size: 5, takenAt: OCTOBER_2026 },
    ]);
    assert.deepEqual(found, { backedUp: [true, false] });
    const health = (await (await fetch(`${running.base}/api/health`)).json()) as { items: number };
    assert.equal(health.items, 1);
  });

  it("stores identical content once, even when it arrives under another name", async () => {
    const content = Buffer.from("the same picture");
    const first = await uploadInPieces(running, "a.jpg", content);
    const second = await uploadInPieces(running, "copy of a.jpg", content);
    assert.equal(first.status, 201);
    assert.equal(second.status, 200);
    assert.equal(((await second.json()) as { duplicate: boolean }).duplicate, true);
    assert.equal(filesUnder(path.join(root, "photos")).length, 1);
    assert.equal(running.database.count(), 1);
    assert.deepEqual(filesUnder(path.join(root, "incoming")), []);
  });

  it("keeps two different photos that share a file name", async () => {
    await uploadInPieces(running, "IMG_1.jpg", Buffer.from("first"));
    await uploadInPieces(running, "IMG_1.jpg", Buffer.from("second, different"));
    const names = filesUnder(path.join(root, "photos"))
      .map((file) => path.basename(file))
      .sort();
    assert.deepEqual(names, ["IMG_1 (1).jpg", "IMG_1.jpg"]);
  });

  it("accepts an empty file", async () => {
    const response = await uploadInPieces(running, "empty.txt", Buffer.alloc(0));
    assert.equal(response.status, 201);
  });

  it("keeps a hostile file name inside the photos folder", async () => {
    await uploadInPieces(running, "../../../escape.jpg", Buffer.from("sneaky"));
    assert.ok(existsSync(path.join(root, "photos", "2026", "10", "escape.jpg")));
    assert.equal(filesUnder(root).filter((file) => path.basename(file) === "escape.jpg").length, 1);
  });

  it("rejects uploads with missing details and unknown upload ids", async () => {
    const missing = await fetch(`${running.base}/api/uploads`, { method: "POST", body: '{"name":"x.jpg"}' });
    assert.equal(missing.status, 400);
    const unknown = await sendPiece(running, "0".repeat(32), 0, Buffer.from("x"));
    assert.equal(unknown.status, 404);
    const nonsense = await finish(running, "../../etc/passwd");
    assert.equal(nonsense.status, 404);
    assert.equal(running.database.count(), 0);
  });

  it("lists items newest first, without revealing where they are stored", async () => {
    await uploadInPieces(running, "old.jpg", Buffer.from("old"), 4, Date.UTC(2020, 0, 1));
    await uploadInPieces(running, "new.jpg", Buffer.from("new"), 4, Date.UTC(2026, 5, 1));
    const { items } = (await (await fetch(`${running.base}/api/items`)).json()) as {
      items: { name: string; path?: string }[];
    };
    assert.deepEqual(
      items.map((item) => item.name),
      ["new.jpg", "old.jpg"],
    );
    assert.ok(items.every((item) => item.path === undefined));
  });

  it("answers bad lookups and unknown addresses with a clear error, not a crash", async () => {
    const bad = await fetch(`${running.base}/api/lookup`, { method: "POST", body: "not json" });
    assert.equal(bad.status, 400);
    const wrongShape = await fetch(`${running.base}/api/lookup`, { method: "POST", body: '[{"name":5}]' });
    assert.equal(wrongShape.status, 400);
    const missing = await fetch(`${running.base}/api/nothing-here`);
    assert.equal(missing.status, 404);
    assert.ok(((await missing.json()) as { error: string }).error.length > 0);
  });
});

describe("abandoned uploads", () => {
  it("are removed once nobody has continued them for the allowed time", async () => {
    const root = await mkdtemp(path.join(tmpdir(), "alex-photos-stale-"));
    try {
      const incoming = path.join(root, "incoming");
      const sessions = new UploadSessions(incoming);
      const old = await sessions.start({ name: "old.mp4", size: 10, takenAt: 1, mimeType: "video/mp4" });
      const recent = await sessions.start({
        name: "recent.mp4",
        size: 10,
        takenAt: 2,
        mimeType: "video/mp4",
      });
      const longAgo = new Date(Date.now() - 10 * 24 * 3600 * 1000);
      for (const file of readdirSync(incoming).filter((name) => name.startsWith(old.uploadId))) {
        utimesSync(path.join(incoming, file), longAgo, longAgo);
      }

      const removed = await sessions.removeStale(7 * 24 * 3600 * 1000, Date.now());
      assert.equal(removed, 2); // the old upload's data file and its notes file
      const left = readdirSync(incoming);
      assert.ok(left.every((name) => name.startsWith(recent.uploadId)));
    } finally {
      await rm(root, { recursive: true, force: true });
    }
  });
});
