import assert from "node:assert/strict";
import { mkdtemp, rm } from "node:fs/promises";
import http from "node:http";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import { startServer, type Running } from "./test-support.ts";

/** Asks for a page as if it were typed with the given address, since a browser's address decides the Host line. */
function get(running: Running, pathname: string, host: string): Promise<{ status: number; body: string }> {
  const { port } = new URL(running.base);
  return new Promise((resolve, reject) => {
    const request = http.request(
      { host: "127.0.0.1", port, path: pathname, headers: { Host: host } },
      (response) => {
        const chunks: Buffer[] = [];
        response.on("data", (chunk: Buffer) => chunks.push(chunk));
        response.on("end", () =>
          resolve({ status: response.statusCode ?? 0, body: Buffer.concat(chunks).toString("utf8") }),
        );
      },
    );
    request.on("error", reject);
    request.end();
  });
}

describe("the alexgu.net home page", () => {
  let root: string;
  let running: Running;

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-photos-home-"));
    running = await startServer(root);
  });

  afterEach(async () => {
    await running.stop();
    await rm(root, { recursive: true, force: true });
  });

  it("is what alexgu.net shows, with the name, the interests and the resume sections", async () => {
    const { status, body } = await get(running, "/", "alexgu.net");
    assert.equal(status, 200);
    assert.match(body, /<title>Alex Gu<\/title>/);
    for (const wanted of [
      "Physics",
      "Timing",
      "Quantum computing",
      "Robotics",
      "Education",
      "Experience",
      "Project",
      "Wang Lab",
      "GNSS-Disciplined Oscillator",
    ]) {
      assert.ok(body.includes(wanted), `missing "${wanted}"`);
    }
  });

  it("keeps the links to photos and the dashboard small, in the footer, not as the main thing on the page", async () => {
    const { body } = await get(running, "/", "alexgu.net");
    const footer = /<footer[\s\S]*<\/footer>/.exec(body)?.[0] ?? "";
    assert.match(footer, /href="https:\/\/dashboard\.alexgu\.net\/?"/);
    assert.match(footer, /href="https:\/\/photos\.alexgu\.net\/?"/);
    const beforeFooter = body.slice(0, body.indexOf("<footer"));
    assert.doesNotMatch(beforeFooter, /photos\.alexgu\.net/);
  });

  it("is a short profile, not a full resume", async () => {
    const { body } = await get(running, "/", "alexgu.net");
    const words = body
      .replace(/<[^>]+>/g, " ")
      .split(/\s+/)
      .filter(Boolean).length;
    assert.ok(words < 330, `${words} words`);
  });

  it("also answers to www and to an address with a port", async () => {
    for (const host of ["www.alexgu.net", "ALEXGU.NET", "alexgu.net:8080"]) {
      const { body } = await get(running, "/", host);
      assert.match(body, /<title>Alex Gu<\/title>/, host);
    }
  });

  it("leaves photos.alexgu.net, and a plain address, showing the photos website", async () => {
    for (const host of ["photos.alexgu.net", "127.0.0.1:8080", "localhost"]) {
      const { body } = await get(running, "/", host);
      assert.match(body, /<title>Alex Photos<\/title>/, host);
    }
  });

  it("can also be opened at /home on any address, so it can be looked at before alexgu.net points here", async () => {
    const { status, body } = await get(running, "/home", "photos.alexgu.net");
    assert.equal(status, 200);
    assert.match(body, /<title>Alex Gu<\/title>/);
  });

  it("is open to anyone, even when the server has a password", async () => {
    await running.passwords.set("secret-pass-word");
    const page = await get(running, "/", "alexgu.net");
    assert.equal(page.status, 200);
    const style = await get(running, "/home.css", "alexgu.net");
    assert.equal(style.status, 200);
  });

  it("does not show a phone number or an email address on the public page", async () => {
    const { body } = await get(running, "/", "alexgu.net");
    assert.doesNotMatch(body, /\d{3}[-. )]\s?\d{3}[-. ]\d{4}/);
    assert.doesNotMatch(body, /[\w.+-]+@[\w-]+\.[\w.]+/);
    assert.doesNotMatch(body, /mailto:/);
  });
});
