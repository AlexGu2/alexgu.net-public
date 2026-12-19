import assert from "node:assert/strict";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import { startServer, type Running } from "./test-support.ts";

const KEY = "IMG_1.jpg\t1000\t1700000000000";
const OTHER_KEY = "IMG_2.jpg\t2000\t1700000001000";

describe("keeping albums and the Locked list on the server", () => {
  let root: string;
  let running: Running;

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-photos-organization-"));
    running = await startServer(root);
  });

  afterEach(async () => {
    await running.stop();
    await rm(root, { recursive: true, force: true });
  });

  const save = (body: unknown) =>
    fetch(`${running.base}/api/organization`, {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });

  it("says nothing has been saved yet, so a phone knows to send its own albums", async () => {
    const reply = (await (await fetch(`${running.base}/api/organization`)).json()) as Record<string, unknown>;
    assert.deepEqual(reply, { saved: false, albums: {}, locked: [] });
  });

  it("gives back exactly the albums and locked pictures that were saved", async () => {
    const response = await save({ albums: { Trip: [KEY, OTHER_KEY], Pets: [KEY] }, locked: [OTHER_KEY] });
    assert.equal(response.status, 200);

    const reply = (await (await fetch(`${running.base}/api/organization`)).json()) as Record<string, unknown>;
    assert.deepEqual(reply, {
      saved: true,
      albums: { Trip: [KEY, OTHER_KEY], Pets: [KEY] },
      locked: [OTHER_KEY],
    });
  });

  it("replaces what was saved, so removing a picture from an album sticks", async () => {
    await save({ albums: { Trip: [KEY, OTHER_KEY] }, locked: [KEY] });
    await save({ albums: { Trip: [OTHER_KEY] }, locked: [] });

    const reply = (await (await fetch(`${running.base}/api/organization`)).json()) as Record<string, unknown>;
    assert.deepEqual(reply, { saved: true, albums: { Trip: [OTHER_KEY] }, locked: [] });
  });

  it("keeps an empty list as saved, so an emptied phone does not look like a new one", async () => {
    await save({ albums: {}, locked: [] });
    const reply = (await (await fetch(`${running.base}/api/organization`)).json()) as { saved: boolean };
    assert.equal(reply.saved, true);
  });

  it("refuses things that are not albums and locked lists", async () => {
    for (const bad of [
      null,
      "text",
      { albums: [], locked: [] },
      { albums: { Trip: "x" }, locked: [] },
      { albums: { Trip: [1] }, locked: [] },
      { albums: {}, locked: "x" },
      { albums: {}, locked: [3] },
      { albums: { "": [KEY] }, locked: [] },
    ]) {
      const response = await save(bad);
      assert.equal(response.status, 400, JSON.stringify(bad));
    }
  });

  it("is not read by someone who has not logged in", async () => {
    await running.passwords.set("secret-pass-word");
    const response = await fetch(`${running.base}/api/organization`);
    assert.equal(response.status, 401);
  });
});
