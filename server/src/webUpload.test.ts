import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import path from "node:path";
import { describe, it } from "node:test";
import vm from "node:vm";

interface FileLike {
  name: string;
  size: number;
  type: string;
  lastModified: number;
}

interface Plan {
  PIECE_BYTES: number;
  isUploadable(file: FileLike): boolean;
  metaFor(file: FileLike): { name: string; size: number; takenAt: number; mimeType: string };
  pieces(size: number, pieceBytes?: number): { offset: number; length: number }[];
  percent(sent: number, total: number): number;
  progressText(position: number, total: number, name: string, percent: number): string;
  summary(uploaded: number, alreadyThere: number, failed: number, skipped: number): string;
}

function loadPlan(): Plan {
  const source = readFileSync(path.join(import.meta.dirname, "..", "web", "upload.js"), "utf8");
  const context = vm.createContext({});
  vm.runInContext(`${source}\nglobalThis.plan = UploadPlan;`, context);
  return (context as { plan: Plan }).plan;
}

const plan = loadPlan();
/** Values made inside the website's own script come from another JavaScript world; copy them to compare. */
const plain = <T>(value: T): T => JSON.parse(JSON.stringify(value)) as T;
const file = (name: string, size = 100, type = "image/jpeg", lastModified = 1_700_000_000_000): FileLike => ({
  name,
  size,
  type,
  lastModified,
});

describe("the website's upload rules", () => {
  it("sends pictures and videos and nothing else", () => {
    assert.equal(plan.isUploadable(file("a.jpg")), true);
    assert.equal(plan.isUploadable(file("b.mp4", 5, "video/mp4")), true);
    assert.equal(plan.isUploadable(file("notes.pdf", 5, "application/pdf")), false);
    assert.equal(plan.isUploadable(file("empty.jpg", 0)), false);
  });

  it("recognises HEIC pictures and videos even when the browser gives no type", () => {
    assert.equal(plan.isUploadable(file("IMG_1.HEIC", 5, "")), true);
    assert.equal(plan.isUploadable(file("clip.MOV", 5, "")), true);
    assert.equal(plan.isUploadable(file("mystery", 5, "")), false);
  });

  it("describes a file the way the server wants it", () => {
    assert.deepEqual(plain(plan.metaFor(file("a.jpg", 1234, "image/jpeg", 1_650_000_000_000))), {
      name: "a.jpg",
      size: 1234,
      takenAt: 1_650_000_000_000,
      mimeType: "image/jpeg",
    });
  });

  it("fills in the type from the name when the browser gives none", () => {
    assert.equal(plan.metaFor(file("IMG_1.HEIC", 5, "")).mimeType, "image/heic");
    assert.equal(plan.metaFor(file("clip.MOV", 5, "")).mimeType, "video/quicktime");
    assert.equal(plan.metaFor(file("a.jpeg", 5, "")).mimeType, "image/jpeg");
  });

  it("uses the current time when a file has no date", () => {
    const meta = plan.metaFor(file("a.jpg", 5, "image/jpeg", 0));
    assert.ok(meta.takenAt > 1_600_000_000_000);
  });

  it("cuts a file into pieces that add up to the whole file", () => {
    const eight = plan.PIECE_BYTES;
    assert.deepEqual(plain(plan.pieces(100)), [{ offset: 0, length: 100 }]);
    assert.deepEqual(plain(plan.pieces(eight)), [{ offset: 0, length: eight }]);
    assert.deepEqual(plain(plan.pieces(eight + 5)), [
      { offset: 0, length: eight },
      { offset: eight, length: 5 },
    ]);
    assert.deepEqual(plain(plan.pieces(10, 4)), [
      { offset: 0, length: 4 },
      { offset: 4, length: 4 },
      { offset: 8, length: 2 },
    ]);
  });

  it("reports whole percentages and never goes over 100", () => {
    assert.equal(plan.percent(0, 200), 0);
    assert.equal(plan.percent(50, 200), 25);
    assert.equal(plan.percent(200, 200), 100);
    assert.equal(plan.percent(999, 200), 100);
    assert.equal(plan.percent(5, 0), 0);
  });

  it("says what is being sent", () => {
    assert.equal(plan.progressText(2, 5, "a.jpg", 40), "Sending 2 of 5: a.jpg (40%)");
  });

  it("summarises the result in plain words", () => {
    assert.equal(plan.summary(3, 0, 0, 0), "3 uploaded.");
    assert.equal(plan.summary(1, 0, 0, 0), "1 uploaded.");
    assert.equal(plan.summary(2, 1, 0, 0), "2 uploaded, 1 already on the server.");
    assert.equal(plan.summary(0, 2, 0, 0), "All 2 were already on the server.");
    assert.equal(plan.summary(2, 0, 1, 0), "2 uploaded, 1 could not be sent. Try again.");
    assert.equal(
      plan.summary(1, 0, 0, 2),
      "1 uploaded. 2 were skipped because they are not pictures or videos.",
    );
    assert.equal(
      plan.summary(0, 0, 0, 1),
      "Nothing was uploaded. 1 was skipped because it is not a picture or video.",
    );
  });
});
