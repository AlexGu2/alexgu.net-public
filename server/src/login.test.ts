import assert from "node:assert/strict";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import { afterEach, beforeEach, describe, it } from "node:test";
import { startServer, type Running } from "./test-support.ts";

const PASSWORD = "a long enough password";

async function logIn(running: Running, password: string, deviceName = "Alex's S24"): Promise<Response> {
  return fetch(`${running.base}/api/login`, {
    method: "POST",
    body: JSON.stringify({ password, deviceName }),
  });
}

async function tokenFor(running: Running, deviceName?: string): Promise<string> {
  const response = await logIn(running, PASSWORD, deviceName);
  assert.equal(response.status, 200);
  return ((await response.json()) as { token: string }).token;
}

function withToken(token: string, init: RequestInit = {}): RequestInit {
  return {
    ...init,
    headers: { ...(init.headers as Record<string, string>), Authorization: `Bearer ${token}` },
  };
}

describe("a server with no password set", () => {
  let root: string;
  let running: Running;

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-photos-open-"));
    running = await startServer(root);
  });

  afterEach(async () => {
    await running.stop();
    await rm(root, { recursive: true, force: true });
  });

  it("works for everyone, as it did before passwords existed, and says so", async () => {
    const health = (await (await fetch(`${running.base}/api/health`)).json()) as {
      authRequired: boolean;
      items: number;
    };
    assert.equal(health.authRequired, false);
    assert.equal(health.items, 0);
    assert.equal((await fetch(`${running.base}/api/items`)).status, 200);
  });

  it("has nothing to log in to", async () => {
    const response = await logIn(running, PASSWORD);
    assert.equal(response.status, 400);
  });

  it("starts asking for a login as soon as a password is set, without a restart", async () => {
    assert.equal((await fetch(`${running.base}/api/items`)).status, 200);
    await running.passwords.set(PASSWORD);
    assert.equal((await fetch(`${running.base}/api/items`)).status, 401);
  });
});

describe("a server with a password", () => {
  let root: string;
  let running: Running;

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-photos-login-"));
    running = await startServer(root);
    await running.passwords.set(PASSWORD);
  });

  afterEach(async () => {
    await running.stop();
    await rm(root, { recursive: true, force: true });
  });

  it("tells a stranger only that a login is needed, not how many photos there are", async () => {
    const health = (await (await fetch(`${running.base}/api/health`)).json()) as Record<string, unknown>;
    assert.deepEqual(health, { ok: true, authRequired: true });
  });

  it("turns away every other request that has no valid login", async () => {
    const attempts: [string, string][] = [
      ["GET", "/api/items"],
      ["GET", "/api/items/1/file"],
      ["GET", "/api/items/1/thumbnail"],
      ["PUT", "/api/items/1/thumbnail"],
      ["POST", "/api/lookup"],
      ["POST", "/api/uploads"],
      ["PUT", "/api/uploads/00000000000000000000000000000000?offset=0"],
      ["POST", "/api/uploads/00000000000000000000000000000000/finish"],
      ["GET", "/api/sessions"],
      ["GET", "/api/status"],
      ["DELETE", "/api/sessions/1"],
    ];
    for (const [method, address] of attempts) {
      const response = await fetch(`${running.base}${address}`, { method });
      assert.equal(response.status, 401, `${method} ${address}`);
    }
  });

  it("answers 401 even when a whole 3 MB piece is still being sent", async () => {
    const response = await fetch(`${running.base}/api/uploads/00000000000000000000000000000000?offset=0`, {
      method: "PUT",
      body: new Uint8Array(3 * 1024 * 1024),
    });
    assert.equal(response.status, 401);
  });

  it("refuses a wrong password and a missing one", async () => {
    assert.equal((await logIn(running, "not the password")).status, 401);
    assert.equal((await logIn(running, "")).status, 400);
    const noBody = await fetch(`${running.base}/api/login`, { method: "POST", body: "{}" });
    assert.equal(noBody.status, 400);
  });

  it("gives a token for the right password, and the token opens the rest", async () => {
    const token = await tokenFor(running);
    const items = await fetch(`${running.base}/api/items`, withToken(token));
    assert.equal(items.status, 200);
    const health = (await (await fetch(`${running.base}/api/health`, withToken(token))).json()) as {
      items: number;
    };
    assert.equal(health.items, 0);
  });

  it("lets a logged-in phone back up a file and get it back", async () => {
    const token = await tokenFor(running);
    const content = Buffer.from("photo bytes");
    const meta = {
      name: "a.jpg",
      size: content.length,
      takenAt: Date.UTC(2026, 9, 1),
      mimeType: "image/jpeg",
    };
    const started = await fetch(
      `${running.base}/api/uploads`,
      withToken(token, { method: "POST", body: JSON.stringify(meta) }),
    );
    const { uploadId } = (await started.json()) as { uploadId: string };
    const piece = await fetch(
      `${running.base}/api/uploads/${uploadId}?offset=0`,
      withToken(token, { method: "PUT", body: new Uint8Array(content) }),
    );
    assert.equal(piece.status, 200);
    const finished = await fetch(
      `${running.base}/api/uploads/${uploadId}/finish`,
      withToken(token, { method: "POST" }),
    );
    const { id } = (await finished.json()) as { id: number };
    const download = await fetch(`${running.base}/api/items/${id}/file`, withToken(token));
    assert.deepEqual(Buffer.from(await download.arrayBuffer()), content);
  });

  it("rejects tokens that are wrong, damaged, or of another kind", async () => {
    const token = await tokenFor(running);
    for (const header of [`Bearer ${token}x`, "Bearer", `Basic ${token}`, token, "Bearer  "]) {
      const response = await fetch(`${running.base}/api/items`, { headers: { Authorization: header } });
      assert.equal(response.status, 401, header);
    }
  });

  it("keeps only a fingerprint of each token, never the token", async () => {
    const token = await tokenFor(running);
    const raw = new DatabaseSync(path.join(root, "test.db"));
    const rows = raw.prepare("SELECT * FROM sessions").all();
    raw.close();
    assert.equal(rows.length, 1);
    assert.ok(!JSON.stringify(rows).includes(token));
  });

  it("stops a token working once its device logs out", async () => {
    const token = await tokenFor(running);
    assert.equal(
      (await fetch(`${running.base}/api/logout`, withToken(token, { method: "POST" }))).status,
      200,
    );
    assert.equal((await fetch(`${running.base}/api/items`, withToken(token))).status, 401);
  });

  it("lists logged-in devices and lets one be cut off, for example a lost phone", async () => {
    const lostPhone = await tokenFor(running, "Old phone");
    const laptop = await tokenFor(running, "Laptop");

    const listed = (await (await fetch(`${running.base}/api/sessions`, withToken(laptop))).json()) as {
      devices: { id: number; deviceName: string; current: boolean }[];
    };
    assert.deepEqual(
      listed.devices.map((device) => [device.deviceName, device.current]),
      [
        ["Old phone", false],
        ["Laptop", true],
      ],
    );

    const lostId = listed.devices[0].id;
    const removed = await fetch(
      `${running.base}/api/sessions/${lostId}`,
      withToken(laptop, { method: "DELETE" }),
    );
    assert.equal(removed.status, 200);
    assert.equal((await fetch(`${running.base}/api/items`, withToken(lostPhone))).status, 401);
    assert.equal((await fetch(`${running.base}/api/items`, withToken(laptop))).status, 200);
    const again = await fetch(
      `${running.base}/api/sessions/${lostId}`,
      withToken(laptop, { method: "DELETE" }),
    );
    assert.equal(again.status, 404);
  });

  it("names an unnamed device and shortens a ridiculous name", async () => {
    const plain = await tokenFor(running, "");
    const long = await tokenFor(running, "x".repeat(500));
    const listed = (await (await fetch(`${running.base}/api/sessions`, withToken(plain))).json()) as {
      devices: { deviceName: string }[];
    };
    assert.equal(listed.devices[0].deviceName, "Unnamed device");
    assert.equal(listed.devices[1].deviceName.length, 60);
    assert.equal((await fetch(`${running.base}/api/items`, withToken(long))).status, 200);
  });

  it("makes someone wait after five wrong passwords, even if the sixth is right", async () => {
    for (let attempt = 0; attempt < 5; attempt++) {
      assert.equal((await logIn(running, "wrong guess")).status, 401);
    }
    const blocked = await logIn(running, PASSWORD);
    assert.equal(blocked.status, 429);
    assert.ok(Number(blocked.headers.get("retry-after")) > 0);
  });

  it("counts wrong passwords per visitor when a tunnel on this computer says who each one is", async () => {
    const guess = (visitor: string) =>
      fetch(`${running.base}/api/login`, {
        method: "POST",
        headers: { "CF-Connecting-IP": visitor },
        body: JSON.stringify({ password: "wrong guess" }),
      });
    for (let attempt = 0; attempt < 5; attempt++) assert.equal((await guess("203.0.113.7")).status, 401);
    assert.equal((await guess("203.0.113.7")).status, 429);
    // Someone else, arriving through the same tunnel, is not locked out by the stranger's guesses.
    assert.equal((await guess("198.51.100.4")).status, 401);
    const owner = await fetch(`${running.base}/api/login`, {
      method: "POST",
      headers: { "CF-Connecting-IP": "198.51.100.4" },
      body: JSON.stringify({ password: PASSWORD }),
    });
    assert.equal(owner.status, 200);
  });
});
