import assert from "node:assert/strict";
import { mkdir, mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, describe, it } from "node:test";
import { startServer, uploadInPieces, type Running } from "./test-support.ts";

interface Status {
  startedAt: number | null;
  now: number;
  lastBackupAt: number | null;
  internet: string;
}

describe("the server status page", () => {
  let root: string | undefined;
  let running: Running | undefined;

  async function start(extra: Parameters<typeof startServer>[1] = {}): Promise<Running> {
    root = await mkdtemp(path.join(tmpdir(), "alex-photos-status-"));
    await mkdir(path.join(root, "photos")); // the real server makes this folder when it starts
    running = await startServer(root, extra);
    return running;
  }

  async function statusOf(server: Running): Promise<Status> {
    return (await (await fetch(`${server.base}/api/status`)).json()) as Status;
  }

  afterEach(async () => {
    await running?.stop();
    if (root !== undefined) await rm(root, { recursive: true, force: true });
    running = undefined;
  });

  it("says there is no backup yet, then when the newest picture arrived", async () => {
    const server = await start({ now: () => 5_000_000 });
    assert.equal((await statusOf(server)).lastBackupAt, null);
    await uploadInPieces(server, "a.jpg", Buffer.from("12345"));
    assert.equal((await statusOf(server)).lastBackupAt, 5_000_000);
  });

  it("reports when the server started and the time it is now, so the page can say how long it has run", async () => {
    const server = await start({ startedAt: 1_000, now: () => 91_000 });
    const status = await statusOf(server);
    assert.equal(status.startedAt, 1_000);
    assert.equal(status.now, 91_000);
  });

  it("shows red (failed) when the internet check fails and green (ok) when it works", async () => {
    let reachable = true;
    const server = await start({ checkInternet: async () => reachable });
    assert.equal((await statusOf(server)).internet, "ok");
    reachable = false;
    assert.equal((await statusOf(server)).internet, "failed");
  });

  it("says the internet was not checked when nothing checks it", async () => {
    const server = await start();
    assert.equal((await statusOf(server)).internet, "unchecked");
  });

  it("serves the page to anyone, but its numbers need the login", async () => {
    const server = await start();
    await server.passwords.set("secret-pass-word");
    const page = await fetch(`${server.base}/status`);
    assert.equal(page.status, 200);
    assert.match(await page.text(), /<title>Alex Server Status<\/title>/);
    assert.equal((await fetch(`${server.base}/status.js`)).status, 200);
    assert.equal((await fetch(`${server.base}/api/status`)).status, 401);
  });

  it("has a Show button on its password box", async () => {
    const server = await start();
    const script = await (await fetch(`${server.base}/status.js`)).text();
    assert.match(script, /password\.type = hidden \? "text" : "password"/);
  });
});
