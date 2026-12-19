import assert from "node:assert/strict";
import { mkdtemp, rm } from "node:fs/promises";
import { DatabaseSync } from "node:sqlite";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import { ItemDatabase } from "./database.ts";
import { OCTOBER_2026, startServer, uploadInPieces, type Running } from "./test-support.ts";

const JPEG_START = Buffer.from([0xff, 0xd8, 0xff, 0xe0]);

async function idOfLatest(running: Running): Promise<number> {
  const { items } = (await (await fetch(`${running.base}/api/items?limit=1`)).json()) as {
    items: { id: number }[];
  };
  return items[0].id;
}

describe("getting photos and videos back from the server", () => {
  let root: string;
  let running: Running;
  const video = Buffer.from("0123456789".repeat(100));

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-photos-browse-"));
    running = await startServer(root);
  });

  afterEach(async () => {
    await running.stop();
    await rm(root, { recursive: true, force: true });
  });

  it("sends the original file with its type and says it can be read in parts", async () => {
    await uploadInPieces(running, "clip.mp4", video, 64);
    const id = await idOfLatest(running);

    const response = await fetch(`${running.base}/api/items/${id}/file`);
    assert.equal(response.status, 200);
    assert.equal(response.headers.get("accept-ranges"), "bytes");
    assert.equal(response.headers.get("content-length"), String(video.length));
    assert.match(response.headers.get("content-disposition") ?? "", /clip\.mp4/);
    assert.deepEqual(Buffer.from(await response.arrayBuffer()), video);
  });

  it("sends just the part a video player asks for, so it can jump around", async () => {
    await uploadInPieces(running, "clip.mp4", video, 64);
    const id = await idOfLatest(running);

    const middle = await fetch(`${running.base}/api/items/${id}/file`, { headers: { Range: "bytes=10-19" } });
    assert.equal(middle.status, 206);
    assert.equal(middle.headers.get("content-range"), `bytes 10-19/${video.length}`);
    assert.deepEqual(Buffer.from(await middle.arrayBuffer()), video.subarray(10, 20));

    const tail = await fetch(`${running.base}/api/items/${id}/file`, { headers: { Range: "bytes=-5" } });
    assert.equal(tail.status, 206);
    assert.deepEqual(Buffer.from(await tail.arrayBuffer()), video.subarray(video.length - 5));

    const pastEnd = await fetch(`${running.base}/api/items/${id}/file`, {
      headers: { Range: "bytes=5000-" },
    });
    assert.equal(pastEnd.status, 416);
    assert.equal(pastEnd.headers.get("content-range"), `bytes */${video.length}`);
  });

  it("answers a HEAD request with the size and no body", async () => {
    await uploadInPieces(running, "clip.mp4", video, 64);
    const id = await idOfLatest(running);
    const response = await fetch(`${running.base}/api/items/${id}/file`, { method: "HEAD" });
    assert.equal(response.status, 200);
    assert.equal(response.headers.get("content-length"), String(video.length));
    assert.equal((await response.arrayBuffer()).byteLength, 0);
  });

  it("sends an empty file without hanging", async () => {
    await uploadInPieces(running, "empty.txt", Buffer.alloc(0));
    const id = await idOfLatest(running);
    const response = await fetch(`${running.base}/api/items/${id}/file`);
    assert.equal(response.status, 200);
    assert.equal((await response.arrayBuffer()).byteLength, 0);
  });

  it("says plainly when a photo or file does not exist", async () => {
    const unknown = await fetch(`${running.base}/api/items/999/file`);
    assert.equal(unknown.status, 404);
    const notANumber = await fetch(`${running.base}/api/items/abc/file`);
    assert.equal(notANumber.status, 404);
  });

  it("says plainly when the file was deleted from the server's folder by hand", async () => {
    await uploadInPieces(running, "gone.jpg", Buffer.from("here today"));
    const id = await idOfLatest(running);
    await rm(path.join(root, "photos", "2026", "10", "gone.jpg"));
    const response = await fetch(`${running.base}/api/items/${id}/file`);
    assert.equal(response.status, 404);
    assert.match(((await response.json()) as { error: string }).error, /missing/);
  });

  it("stores a thumbnail the phone made and serves it back", async () => {
    await uploadInPieces(running, "photo.jpg", Buffer.from("big photo"));
    const id = await idOfLatest(running);
    const before = (await (await fetch(`${running.base}/api/items`)).json()) as {
      items: { hasThumbnail: boolean }[];
    };
    assert.equal(before.items[0].hasThumbnail, false);
    assert.equal((await fetch(`${running.base}/api/items/${id}/thumbnail`)).status, 404);

    const thumbnail = Buffer.concat([JPEG_START, Buffer.from("small picture")]);
    const saved = await fetch(`${running.base}/api/items/${id}/thumbnail`, {
      method: "PUT",
      body: new Uint8Array(thumbnail),
    });
    assert.equal(saved.status, 200);

    const response = await fetch(`${running.base}/api/items/${id}/thumbnail`);
    assert.equal(response.status, 200);
    assert.equal(response.headers.get("content-type"), "image/jpeg");
    assert.deepEqual(Buffer.from(await response.arrayBuffer()), thumbnail);
    const after = (await (await fetch(`${running.base}/api/items`)).json()) as {
      items: { hasThumbnail: boolean }[];
    };
    assert.equal(after.items[0].hasThumbnail, true);
  });

  it("refuses a thumbnail that is not a JPEG or is far too large", async () => {
    await uploadInPieces(running, "photo.jpg", Buffer.from("big photo"));
    const id = await idOfLatest(running);
    const notAnImage = await fetch(`${running.base}/api/items/${id}/thumbnail`, {
      method: "PUT",
      body: "hello",
    });
    assert.equal(notAnImage.status, 400);
    const huge = Buffer.concat([JPEG_START, Buffer.alloc(3 * 1024 * 1024)]);
    const tooLarge = await fetch(`${running.base}/api/items/${id}/thumbnail`, {
      method: "PUT",
      body: new Uint8Array(huge),
    });
    assert.equal(tooLarge.status, 413);
    assert.equal((await fetch(`${running.base}/api/items/${id}/thumbnail`)).status, 404);
  });

  it("lists items a page at a time with the total, newest first", async () => {
    for (let day = 1; day <= 5; day++) {
      await uploadInPieces(running, `day${day}.jpg`, Buffer.from(`photo ${day}`), 64, Date.UTC(2026, 0, day));
    }
    const first = (await (await fetch(`${running.base}/api/items?limit=2`)).json()) as {
      items: { name: string }[];
      total: number;
    };
    assert.deepEqual(
      first.items.map((item) => item.name),
      ["day5.jpg", "day4.jpg"],
    );
    assert.equal(first.total, 5);

    const last = (await (await fetch(`${running.base}/api/items?limit=2&offset=4`)).json()) as {
      items: { name: string }[];
    };
    assert.deepEqual(
      last.items.map((item) => item.name),
      ["day1.jpg"],
    );

    for (const bad of ["limit=0", "limit=5000", "limit=abc", "offset=-1"]) {
      assert.equal((await fetch(`${running.base}/api/items?${bad}`)).status, 400, bad);
    }
  });

  it("reports how much is backed up and how much room is left on the drive", async () => {
    await uploadInPieces(running, "a.jpg", Buffer.from("12345"));
    await uploadInPieces(running, "b.jpg", Buffer.from("1234567890"));
    const status = (await (await fetch(`${running.base}/api/status`)).json()) as Record<string, number>;
    assert.equal(status.items, 2);
    assert.equal(status.backedUpBytes, 15);
    assert.ok(status.diskTotalBytes > 0);
    assert.ok(status.diskFreeBytes > 0 && status.diskFreeBytes <= status.diskTotalBytes);
  });

  it("says in the status that there is no second copy when none is set up", async () => {
    await uploadInPieces(running, "a.jpg", Buffer.from("12345"));
    const status = (await (await fetch(`${running.base}/api/status`)).json()) as {
      secondCopy: { configured: boolean };
    };
    assert.equal(status.secondCopy.configured, false);
  });

  it("opens a database made by the first version of the server and keeps everything in it", async () => {
    const oldRoot = await mkdtemp(path.join(tmpdir(), "alex-photos-old-"));
    try {
      const location = path.join(oldRoot, "old.db");
      const old = new DatabaseSync(location);
      old.exec(`CREATE TABLE items (
        id INTEGER PRIMARY KEY AUTOINCREMENT, sha256 TEXT NOT NULL UNIQUE, name TEXT NOT NULL, mime TEXT NOT NULL,
        size INTEGER NOT NULL, taken_at INTEGER NOT NULL, path TEXT NOT NULL, uploaded_at INTEGER NOT NULL)`);
      old
        .prepare(
          "INSERT INTO items (sha256, name, mime, size, taken_at, path, uploaded_at) VALUES (?,?,?,?,?,?,?)",
        )
        .run("abc", "old.jpg", "image/jpeg", 10, OCTOBER_2026, "2026/10/old.jpg", 1);
      old.close();

      const database = new ItemDatabase(location);
      assert.equal(database.count(), 1);
      assert.equal(database.list(10, 0)[0].hasThumbnail, false);
      database.markThumbnail(1);
      assert.equal(database.findById(1)?.hasThumbnail, true);
      database.close();
      // Opening it a second time must not try to add the column again.
      new ItemDatabase(location).close();
    } finally {
      await rm(oldRoot, { recursive: true, force: true });
    }
  });
});
