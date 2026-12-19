import assert from "node:assert/strict";
import { existsSync } from "node:fs";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import { TRASH_KEEP_MILLISECONDS, purgeExpiredTrash } from "./trash.ts";
import { filesUnder, lookup, metaFor, startServer, uploadInPieces, type Running } from "./test-support.ts";

const PHOTO = Buffer.from("a picture of a rabbit");
const OTHER = Buffer.from("a picture of a carrot!");

async function listed(running: Running): Promise<{ id: number; name: string; deletedAt: number | null }[]> {
  const body = (await (await fetch(`${running.base}/api/items`)).json()) as {
    items: { id: number; name: string; deletedAt: number | null }[];
  };
  return body.items;
}

async function trashed(running: Running): Promise<{ id: number; name: string }[]> {
  return (
    (await (await fetch(`${running.base}/api/trash`)).json()) as { items: { id: number; name: string }[] }
  ).items;
}

describe("the trash", () => {
  let root: string;
  let running: Running;

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-photos-trash-"));
    running = await startServer(root);
  });

  afterEach(async () => {
    await running.stop();
    await rm(root, { recursive: true, force: true });
  });

  it("takes a deleted picture out of the library but keeps its file for 30 days", async () => {
    await uploadInPieces(running, "rabbit.jpg", PHOTO);
    await uploadInPieces(running, "carrot.jpg", OTHER);
    const [carrot, rabbit] = await listed(running);

    const deleted = await fetch(`${running.base}/api/items/${rabbit.id}`, { method: "DELETE" });
    assert.equal(deleted.status, 200);

    assert.deepEqual(
      (await listed(running)).map((item) => item.name),
      ["carrot.jpg"],
    );
    assert.equal(running.database.count(), 1);
    assert.equal((await fetch(`${running.base}/api/items/${rabbit.id}/file`)).status, 404);
    assert.deepEqual(
      (await trashed(running)).map((item) => item.name),
      ["rabbit.jpg"],
    );
    // The file is still on the disk, just not in the library any more.
    assert.equal(filesUnder(path.join(root, "photos")).length, 1);
    assert.equal(filesUnder(path.join(root, "trash")).length, 1);
    assert.equal(carrot.name, "carrot.jpg");
  });

  it("no longer says a deleted picture is backed up, so a phone that still has it can send it again", async () => {
    await uploadInPieces(running, "rabbit.jpg", PHOTO);
    const [rabbit] = await listed(running);
    const key = { name: "rabbit.jpg", size: PHOTO.length, takenAt: metaFor("rabbit.jpg", PHOTO).takenAt };
    assert.deepEqual((await lookup(running, [key])).backedUp, [true]);

    await fetch(`${running.base}/api/items/${rabbit.id}`, { method: "DELETE" });
    assert.deepEqual((await lookup(running, [key])).backedUp, [false]);
  });

  it("deleting twice is harmless", async () => {
    await uploadInPieces(running, "rabbit.jpg", PHOTO);
    const [rabbit] = await listed(running);
    assert.equal((await fetch(`${running.base}/api/items/${rabbit.id}`, { method: "DELETE" })).status, 200);
    assert.equal((await fetch(`${running.base}/api/items/${rabbit.id}`, { method: "DELETE" })).status, 200);
    assert.equal((await trashed(running)).length, 1);
  });

  it("says so when there is nothing to delete", async () => {
    assert.equal((await fetch(`${running.base}/api/items/999`, { method: "DELETE" })).status, 404);
  });

  it("restores a picture to the library with its file back in place", async () => {
    await uploadInPieces(running, "rabbit.jpg", PHOTO);
    const [rabbit] = await listed(running);
    await fetch(`${running.base}/api/items/${rabbit.id}`, { method: "DELETE" });

    const restored = await fetch(`${running.base}/api/trash/${rabbit.id}/restore`, { method: "POST" });
    assert.equal(restored.status, 200);
    assert.deepEqual(
      (await listed(running)).map((item) => item.name),
      ["rabbit.jpg"],
    );
    assert.equal((await trashed(running)).length, 0);
    const file = await fetch(`${running.base}/api/items/${rabbit.id}/file`);
    assert.deepEqual(Buffer.from(await file.arrayBuffer()), PHOTO);
    assert.equal(filesUnder(path.join(root, "trash")).length, 0);
  });

  it("brings a deleted picture back when the same picture is uploaded again", async () => {
    await uploadInPieces(running, "rabbit.jpg", PHOTO);
    const [rabbit] = await listed(running);
    await fetch(`${running.base}/api/items/${rabbit.id}`, { method: "DELETE" });

    const again = await uploadInPieces(running, "rabbit.jpg", PHOTO);
    assert.equal(again.status, 200);
    assert.deepEqual(
      (await listed(running)).map((item) => item.id),
      [rabbit.id],
    );
    assert.equal((await trashed(running)).length, 0);
  });

  it("still lets a deleted picture's preview be seen, so the trash can show what is in it", async () => {
    await uploadInPieces(running, "rabbit.jpg", PHOTO);
    const [rabbit] = await listed(running);
    const jpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3]);
    await fetch(`${running.base}/api/items/${rabbit.id}/thumbnail`, {
      method: "PUT",
      body: new Uint8Array(jpeg),
    });
    await fetch(`${running.base}/api/items/${rabbit.id}`, { method: "DELETE" });

    const preview = await fetch(`${running.base}/api/items/${rabbit.id}/thumbnail`);
    assert.equal(preview.status, 200);
    assert.deepEqual(Buffer.from(await preview.arrayBuffer()), jpeg);
  });

  it("erases what has been in the trash for more than 30 days, and only that", async () => {
    await uploadInPieces(running, "rabbit.jpg", PHOTO);
    await uploadInPieces(running, "carrot.jpg", OTHER);
    const [carrot, rabbit] = await listed(running);
    await fetch(`${running.base}/api/items/${rabbit.id}`, { method: "DELETE" });
    await fetch(`${running.base}/api/items/${carrot.id}`, { method: "DELETE" });
    // Make the rabbit's deletion 31 days old and the carrot's 29.
    const folders = {
      database: running.database,
      photosDirectory: path.join(root, "photos"),
      trashDirectory: path.join(root, "trash"),
      thumbnailsDirectory: path.join(root, "thumbnails"),
    };
    const day = 24 * 60 * 60 * 1000;
    const now = Date.now();
    running.database.markTrashed(rabbit.id, now - 31 * day);
    running.database.markTrashed(carrot.id, now - 29 * day);

    assert.equal(await purgeExpiredTrash(folders, now), 1);
    assert.deepEqual(
      (await trashed(running)).map((item) => item.name),
      ["carrot.jpg"],
    );
    assert.equal(filesUnder(path.join(root, "trash")).length, 1);
    assert.ok(TRASH_KEEP_MILLISECONDS === 30 * day);
    assert.ok(!existsSync(path.join(root, "trash", `${rabbit.id}-rabbit.jpg`)));
  });

  it("is only for people who are logged in", async () => {
    await running.passwords.set("a long enough password");
    assert.equal((await fetch(`${running.base}/api/trash`)).status, 401);
    assert.equal((await fetch(`${running.base}/api/items/1`, { method: "DELETE" })).status, 401);
    assert.equal((await fetch(`${running.base}/api/trash/1/restore`, { method: "POST" })).status, 401);
  });
});
