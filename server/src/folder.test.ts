import assert from "node:assert/strict";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import { startServer, uploadInPieces, type Running } from "./test-support.ts";

interface Listed {
  id: number;
  name: string;
  folder: string | null;
}

async function listed(running: Running): Promise<Listed[]> {
  return ((await (await fetch(`${running.base}/api/items`)).json()) as { items: Listed[] }).items;
}

function putFolder(running: Running, id: number, body: unknown): Promise<Response> {
  return fetch(`${running.base}/api/items/${id}/folder`, { method: "PUT", body: JSON.stringify(body) });
}

describe("which folder a picture came from", () => {
  let root: string;
  let running: Running;

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-photos-folder-"));
    running = await startServer(root);
  });

  afterEach(async () => {
    await running.stop();
    await rm(root, { recursive: true, force: true });
  });

  it("has no folder for a picture until the phone says which", async () => {
    await uploadInPieces(running, "rabbit.jpg", Buffer.from("a rabbit"));
    assert.equal((await listed(running))[0].folder, null);
  });

  it("remembers the folder the phone reports and lists it with the picture", async () => {
    await uploadInPieces(running, "rabbit.jpg", Buffer.from("a rabbit"));
    const [rabbit] = await listed(running);

    const saved = await putFolder(running, rabbit.id, { folder: "DCIM/Camera/" });
    assert.equal(saved.status, 200);
    assert.equal((await listed(running))[0].folder, "DCIM/Camera/");

    await putFolder(running, rabbit.id, { folder: "Pictures/Screenshots/" });
    assert.equal((await listed(running))[0].folder, "Pictures/Screenshots/");
  });

  it("keeps the folder when a picture goes to the trash and comes back", async () => {
    await uploadInPieces(running, "rabbit.jpg", Buffer.from("a rabbit"));
    const [rabbit] = await listed(running);
    await putFolder(running, rabbit.id, { folder: "DCIM/Camera/" });
    await fetch(`${running.base}/api/items/${rabbit.id}`, { method: "DELETE" });
    await fetch(`${running.base}/api/trash/${rabbit.id}/restore`, { method: "POST" });
    assert.equal((await listed(running))[0].folder, "DCIM/Camera/");
  });

  it("refuses an empty, missing or absurdly long folder", async () => {
    await uploadInPieces(running, "rabbit.jpg", Buffer.from("a rabbit"));
    const [rabbit] = await listed(running);
    assert.equal((await putFolder(running, rabbit.id, { folder: "  " })).status, 400);
    assert.equal((await putFolder(running, rabbit.id, {})).status, 400);
    assert.equal((await putFolder(running, rabbit.id, { folder: 42 })).status, 400);
    assert.equal((await putFolder(running, rabbit.id, { folder: "x".repeat(301) })).status, 400);
    assert.equal((await listed(running))[0].folder, null);
  });

  it("says so when the picture does not exist, and is only for people who are logged in", async () => {
    assert.equal((await putFolder(running, 999, { folder: "DCIM/Camera/" })).status, 404);
    await running.passwords.set("a long enough password");
    assert.equal((await putFolder(running, 1, { folder: "DCIM/Camera/" })).status, 401);
  });
});
