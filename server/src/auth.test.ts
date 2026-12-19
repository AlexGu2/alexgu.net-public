import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import { LoginLimiter, PasswordStore, fingerprintOf, newToken } from "./auth.ts";

// Cheap settings so the tests run fast; the real server uses much slower, safer ones.
const FAST = { N: 2 ** 10, r: 8, p: 1 };

describe("PasswordStore", () => {
  let root: string;
  let store: PasswordStore;

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-photos-auth-"));
    store = new PasswordStore(path.join(root, "auth.json"), FAST);
  });

  afterEach(async () => {
    await rm(root, { recursive: true, force: true });
  });

  it("starts with no password, then accepts only the right one", async () => {
    assert.equal(store.isSet(), false);
    assert.equal(await store.verify("anything at all"), false);

    await store.set("correct horse battery");
    assert.equal(store.isSet(), true);
    assert.equal(await store.verify("correct horse battery"), true);
    assert.equal(await store.verify("correct horse batterY"), false);
    assert.equal(await store.verify(""), false);
  });

  it("never writes the password itself to the file", async () => {
    await store.set("my secret passphrase");
    const text = readFileSync(path.join(root, "auth.json"), "utf8");
    assert.ok(!text.includes("my secret passphrase"));
    assert.ok(!text.includes("secret"));
  });

  it("gives the same password a different stored form each time", async () => {
    await store.set("same password here");
    const first = readFileSync(path.join(root, "auth.json"), "utf8");
    await store.set("same password here");
    const second = readFileSync(path.join(root, "auth.json"), "utf8");
    assert.notEqual(first, second);
  });

  it("refuses a password that is too short", async () => {
    await assert.rejects(store.set("short"), /at least 8/);
    assert.equal(store.isSet(), false);
  });

  it("lets a new password replace the old one", async () => {
    await store.set("the first password");
    await store.set("the second password");
    assert.equal(await store.verify("the first password"), false);
    assert.equal(await store.verify("the second password"), true);
  });
});

describe("tokens", () => {
  it("are long, different every time, and fingerprinted to something that cannot be turned back", () => {
    const first = newToken();
    const second = newToken();
    assert.notEqual(first, second);
    assert.ok(first.length >= 40);
    assert.equal(fingerprintOf(first).length, 64);
    assert.notEqual(fingerprintOf(first), first);
    assert.equal(fingerprintOf(first), fingerprintOf(first));
  });
});

describe("LoginLimiter", () => {
  it("allows a few wrong tries, then makes the person wait", () => {
    const limiter = new LoginLimiter(3, 60_000);
    assert.equal(limiter.waitMilliseconds("phone", 0), 0);
    limiter.recordFailure("phone", 0);
    limiter.recordFailure("phone", 1_000);
    assert.equal(limiter.waitMilliseconds("phone", 2_000), 0);
    limiter.recordFailure("phone", 2_000);
    assert.equal(limiter.waitMilliseconds("phone", 3_000), 57_000);
  });

  it("lets tries resume once the wait is over", () => {
    const limiter = new LoginLimiter(2, 60_000);
    limiter.recordFailure("phone", 0);
    limiter.recordFailure("phone", 10);
    assert.ok(limiter.waitMilliseconds("phone", 30_000) > 0);
    assert.equal(limiter.waitMilliseconds("phone", 60_001), 0);
  });

  it("keeps different addresses apart and forgets failures after a success", () => {
    const limiter = new LoginLimiter(1, 60_000);
    limiter.recordFailure("stranger", 0);
    assert.ok(limiter.waitMilliseconds("stranger", 1) > 0);
    assert.equal(limiter.waitMilliseconds("alex", 1), 0);
    limiter.recordSuccess("stranger");
    assert.equal(limiter.waitMilliseconds("stranger", 2), 0);
  });
});
