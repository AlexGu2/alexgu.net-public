import assert from "node:assert/strict";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import { startServer, uploadInPieces, type Running } from "./test-support.ts";

const PASSWORD = "a long enough password";
const PHOTO = Buffer.from("a picture of a rabbit");

/** The login cookie the server handed out, as a browser would send it back. */
function cookieFrom(response: Response): string {
  const header = response.headers.get("set-cookie") ?? "";
  return header.split(";")[0];
}

async function logInAsABrowser(running: Running): Promise<{ cookie: string; response: Response }> {
  const response = await fetch(`${running.base}/api/login`, {
    method: "POST",
    body: JSON.stringify({ password: PASSWORD, deviceName: "Web browser" }),
  });
  assert.equal(response.status, 200);
  return { cookie: cookieFrom(response), response };
}

describe("the website", () => {
  let root: string;
  let running: Running;

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-photos-web-"));
    running = await startServer(root);
  });

  afterEach(async () => {
    await running.stop();
    await rm(root, { recursive: true, force: true });
  });

  it("serves its page and files to anyone, even when a password is set, with strict security headers", async () => {
    await running.passwords.set(PASSWORD);
    const page = await fetch(`${running.base}/`);
    assert.equal(page.status, 200);
    assert.match(page.headers.get("content-type") ?? "", /text\/html/);
    assert.match(await page.text(), /Alex Photos/);
    const policy = page.headers.get("content-security-policy") ?? "";
    assert.match(policy, /script-src 'self'/);
    assert.match(policy, /frame-ancestors 'none'/);
    assert.equal(page.headers.get("x-content-type-options"), "nosniff");

    for (const file of ["/app.js", "/style.css", "/icon.svg"]) {
      assert.equal((await fetch(`${running.base}${file}`)).status, 200, file);
    }
  });

  it("can be added to an iPhone's home screen and opens like an app", async () => {
    const page = await (await fetch(`${running.base}/`)).text();
    assert.match(page, /rel="manifest" href="\/manifest\.webmanifest"/);
    assert.match(page, /rel="apple-touch-icon" href="\/apple-touch-icon\.png"/);
    assert.match(page, /name="apple-mobile-web-app-capable" content="yes"/);
    assert.match(page, /name="apple-mobile-web-app-title" content="Alex Photos"/);
    assert.match(page, /viewport-fit=cover/);

    const manifestResponse = await fetch(`${running.base}/manifest.webmanifest`);
    assert.equal(manifestResponse.status, 200);
    assert.match(manifestResponse.headers.get("content-type") ?? "", /application\/manifest\+json/);
    const manifest = (await manifestResponse.json()) as {
      name: string;
      start_url: string;
      display: string;
      icons: { src: string; sizes: string }[];
    };
    assert.equal(manifest.name, "Alex Photos");
    assert.equal(manifest.start_url, "/");
    assert.equal(manifest.display, "standalone");
    assert.ok(manifest.icons.length >= 2);

    for (const icon of [...manifest.icons.map((entry) => entry.src), "/apple-touch-icon.png"]) {
      const response = await fetch(`${running.base}${icon}`);
      assert.equal(response.status, 200, icon);
      assert.equal(response.headers.get("content-type"), "image/png", icon);
      const bytes = Buffer.from(await response.arrayBuffer());
      assert.equal(bytes.subarray(1, 4).toString("ascii"), "PNG", `${icon} is a real PNG`);
    }
  });

  it("serves only its own files, never anything else on the computer", async () => {
    for (const attempt of [
      "/server.log",
      "/auth.json",
      "/../src/app.ts",
      "/%2e%2e/src/app.ts",
      "/web/app.js",
      "/photos/x.jpg",
    ]) {
      assert.equal((await fetch(`${running.base}${attempt}`)).status, 404, attempt);
    }
  });

  it("keeps the pictures behind the login even though the page is open", async () => {
    await uploadInPieces(running, "rabbit.jpg", PHOTO);
    await running.passwords.set(PASSWORD);
    assert.equal((await fetch(`${running.base}/api/items`)).status, 401);
    assert.equal((await fetch(`${running.base}/api/items/1/file`)).status, 401);
    assert.equal((await fetch(`${running.base}/api/items/1/thumbnail`)).status, 401);
  });

  it("logs a browser in with a cookie that pictures and downloads can use", async () => {
    await uploadInPieces(running, "rabbit.jpg", PHOTO);
    await running.passwords.set(PASSWORD);
    const { cookie, response } = await logInAsABrowser(running);

    const setCookie = response.headers.get("set-cookie") ?? "";
    assert.match(setCookie, /HttpOnly/);
    assert.match(setCookie, /SameSite=Strict/);
    assert.doesNotMatch(setCookie, /Secure/, "plain http on this computer cannot carry a Secure cookie");

    const listed = await fetch(`${running.base}/api/items`, { headers: { Cookie: cookie } });
    assert.equal(listed.status, 200);

    const shown = await fetch(`${running.base}/api/items/1/file`, { headers: { Cookie: cookie } });
    assert.match(shown.headers.get("content-disposition") ?? "", /^inline/);
    assert.deepEqual(Buffer.from(await shown.arrayBuffer()), PHOTO);

    const saved = await fetch(`${running.base}/api/items/1/file?download=1`, { headers: { Cookie: cookie } });
    assert.match(
      saved.headers.get("content-disposition") ?? "",
      /^attachment; filename\*=UTF-8''rabbit\.jpg/,
    );
  });

  it("marks the cookie Secure when the visit came in over https, as it does through the tunnel", async () => {
    await running.passwords.set(PASSWORD);
    const response = await fetch(`${running.base}/api/login`, {
      method: "POST",
      headers: { "X-Forwarded-Proto": "https" },
      body: JSON.stringify({ password: PASSWORD }),
    });
    assert.match(response.headers.get("set-cookie") ?? "", /; Secure/);
  });

  it("still works for the app, which sends its token in a header", async () => {
    await running.passwords.set(PASSWORD);
    const { response } = await logInAsABrowser(running);
    const { token } = (await response.json()) as { token: string };
    const listed = await fetch(`${running.base}/api/items`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(listed.status, 200);
  });

  it("logging out clears the cookie and ends that browser's login", async () => {
    await uploadInPieces(running, "rabbit.jpg", PHOTO);
    await running.passwords.set(PASSWORD);
    const { cookie } = await logInAsABrowser(running);

    const out = await fetch(`${running.base}/api/logout`, { method: "POST", headers: { Cookie: cookie } });
    assert.equal(out.status, 200);
    assert.match(out.headers.get("set-cookie") ?? "", /Max-Age=0/);
    assert.equal((await fetch(`${running.base}/api/items`, { headers: { Cookie: cookie } })).status, 401);
  });

  it("refuses a change that another website made with the visitor's cookie", async () => {
    await uploadInPieces(running, "rabbit.jpg", PHOTO);
    await running.passwords.set(PASSWORD);
    const { cookie } = await logInAsABrowser(running);

    const fromElsewhere = await fetch(`${running.base}/api/items/1`, {
      method: "DELETE",
      headers: { Cookie: cookie, Origin: "https://evil.example" },
    });
    assert.equal(fromElsewhere.status, 403);
    assert.equal(running.database.count(), 1);

    const fromHere = await fetch(`${running.base}/api/items/1`, {
      method: "DELETE",
      headers: { Cookie: cookie, Origin: running.base },
    });
    assert.equal(fromHere.status, 200);
  });
});
