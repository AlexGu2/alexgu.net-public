import assert from "node:assert/strict";
import { mkdtemp, rm } from "node:fs/promises";
import http from "node:http";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, it } from "node:test";
import { ChessProblem, type ChessRatings } from "./chess.ts";
import { startServer, type Running } from "./test-support.ts";

const PASSWORD = "a long enough password";
const NOW = Date.UTC(2026, 10, 16, 18);
const DAY = 24 * 60 * 60 * 1000;

interface Overview {
  focus: { id: string; startedAt: number; seconds: number; plannedSeconds: number }[];
  jobs: { id: number; company: string; role: string; appliedAt: number }[];
  zetamac: { id: number; score: number; playedAt: number }[];
  chess: {
    username: string | null;
    latest: { fetchedAt: number; ratings: ChessRatings } | null;
    history: { day: string; mode: string; rating: number }[];
  };
}

describe("the dashboard's addresses", () => {
  let root: string;
  let running: Running;
  let chessAnswer: () => Promise<ChessRatings>;
  let chessAsked: string[];
  let headers: Record<string, string>;

  const send = (method: string, address: string, body?: unknown): Promise<Response> =>
    fetch(`${running.base}${address}`, {
      method,
      headers,
      ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    });

  const overview = async (): Promise<Overview> =>
    (await send("GET", "/api/dashboard")).json() as Promise<Overview>;

  beforeEach(async () => {
    root = await mkdtemp(path.join(tmpdir(), "alex-dashboard-api-"));
    chessAsked = [];
    chessAnswer = async () => ({ rapid: { rating: 712, best: 745 } });
    running = await startServer(root, {
      now: () => NOW,
      fetchChess: async (username) => {
        chessAsked.push(username);
        return chessAnswer();
      },
    });
    await running.passwords.set(PASSWORD);
    const login = await fetch(`${running.base}/api/login`, {
      method: "POST",
      body: JSON.stringify({ password: PASSWORD, deviceName: "Phone" }),
    });
    const { token } = (await login.json()) as { token: string };
    headers = { Authorization: `Bearer ${token}` };
  });

  afterEach(async () => {
    await running.stop();
    await rm(root, { recursive: true, force: true });
  });

  it("keeps one copy of a workout the phone sends again after each set, and refuses nonsense", async () => {
    const workout = (sets: unknown[]): unknown => ({
      id: "w1",
      startedAt: NOW,
      exercises: [{ name: "Bench press", sets }],
    });
    assert.equal(
      (await send("PUT", "/api/dashboard/lifts", workout([{ weight: 135, reps: 8 }]))).status,
      200,
    );
    const both = [
      { weight: 135, reps: 8 },
      { weight: 137.5, reps: 6 },
    ];
    await send("PUT", "/api/dashboard/lifts", workout(both));
    assert.equal((await send("PUT", "/api/dashboard/lifts", workout([{ weight: -5, reps: 8 }]))).status, 400);
    const { lifts } = (await (await send("GET", "/api/dashboard")).json()) as { lifts: unknown };
    assert.deepEqual(lifts, [workout(both)]);
  });

  it("is private: nothing is shown or saved without a login", async () => {
    for (const [method, address] of [
      ["GET", "/api/dashboard"],
      ["POST", "/api/dashboard/focus"],
      ["POST", "/api/dashboard/jobs"],
      ["PUT", "/api/dashboard/lifts"],
      ["POST", "/api/dashboard/zetamac"],
      ["PUT", "/api/dashboard/chess"],
      ["POST", "/api/dashboard/chess/refresh"],
    ]) {
      const response = await fetch(`${running.base}${address}`, {
        method,
        ...(method === "GET" ? {} : { body: "{}" }),
      });
      assert.equal(response.status, 401, `${method} ${address}`);
    }
  });

  it("serves the dashboard page and its files to anyone, with strict security headers, but no numbers", async () => {
    const page = await fetch(`${running.base}/dashboard`);
    assert.equal(page.status, 200);
    assert.match(page.headers.get("content-type") ?? "", /^text\/html/);
    assert.match(page.headers.get("content-security-policy") ?? "", /script-src 'self'/);
    const html = await page.text();
    assert.match(html, /Alex Dashboard/);
    assert.doesNotMatch(html, /<script>|style="/);
    for (const file of ["/dashboard.js", "/dashboardData.js", "/dashboard.css"]) {
      assert.equal((await fetch(`${running.base}${file}`)).status, 200, file);
    }
  });

  it("shows the dashboard as the front page on an address that starts with dashboard., and the photos elsewhere", async () => {
    const frontPageFor = (host: string): Promise<string> =>
      new Promise((resolve, reject) => {
        const request = http.request(`${running.base}/`, { headers: { Host: host } }, (response) => {
          const chunks: Buffer[] = [];
          response.on("data", (chunk: Buffer) => chunks.push(chunk));
          response.on("end", () => resolve(Buffer.concat(chunks).toString("utf8")));
        });
        request.on("error", reject);
        request.end();
      });
    assert.match(await frontPageFor("dashboard.alexgu.net"), /<title>Alex Dashboard<\/title>/);
    assert.match(await frontPageFor("photos.alexgu.net"), /<title>Alex Photos<\/title>/);
    assert.match(await frontPageFor("DASHBOARD.alexgu.net"), /<title>Alex Dashboard<\/title>/);
  });

  it("starts empty", async () => {
    assert.deepEqual(await overview(), {
      focus: [],
      lifts: [],
      jobs: [],
      zetamac: [],
      chess: { username: null, latest: null, history: [] },
    });
  });

  it("saves a focus session from the phone once, however many times it is sent", async () => {
    const session = { id: "phone-1", startedAt: NOW - 3600_000, seconds: 1500, plannedSeconds: 1800 };
    assert.equal((await send("POST", "/api/dashboard/focus", session)).status, 200);
    assert.equal((await send("POST", "/api/dashboard/focus", session)).status, 200);
    assert.deepEqual((await overview()).focus, [session]);
  });

  it("only shows the last 120 days of focus sessions", async () => {
    await send("POST", "/api/dashboard/focus", {
      id: "ancient",
      startedAt: NOW - 200 * DAY,
      seconds: 600,
      plannedSeconds: 600,
    });
    await send("POST", "/api/dashboard/focus", {
      id: "recent",
      startedAt: NOW - 100 * DAY,
      seconds: 600,
      plannedSeconds: 600,
    });
    assert.deepEqual(
      (await overview()).focus.map((session) => session.id),
      ["recent"],
    );
  });

  it("refuses focus sessions that make no sense", async () => {
    const good = { id: "x", startedAt: NOW - 1000, seconds: 60, plannedSeconds: 60 };
    const bad = [
      { ...good, id: "" },
      { ...good, id: "a".repeat(81) },
      { ...good, id: 5 },
      { ...good, seconds: 0 },
      { ...good, seconds: 366 * 86400 + 1 },
      { ...good, seconds: 1.5 },
      { ...good, plannedSeconds: -1 },
      { ...good, startedAt: NOW + 2 * DAY },
      { ...good, startedAt: 1000 },
      { ...good, startedAt: "yesterday" },
    ];
    for (const session of bad) {
      assert.equal(
        (await send("POST", "/api/dashboard/focus", session)).status,
        400,
        JSON.stringify(session),
      );
    }
    assert.deepEqual((await overview()).focus, []);
  });

  it("keeps job applications, dated today unless a date is given, and can remove one", async () => {
    const first = (await (
      await send("POST", "/api/dashboard/jobs", { company: "  Acme ", role: "Intern" })
    ).json()) as {
      id: number;
      appliedAt: number;
    };
    assert.equal(first.appliedAt, NOW);
    await send("POST", "/api/dashboard/jobs", { company: "Globex", role: "", appliedAt: NOW - DAY });
    const jobs = (await overview()).jobs;
    assert.deepEqual(
      jobs.map((job) => [job.company, job.role]),
      [
        ["Acme", "Intern"],
        ["Globex", ""],
      ],
    );
    assert.equal((await send("DELETE", `/api/dashboard/jobs/${first.id}`)).status, 200);
    assert.equal((await send("DELETE", `/api/dashboard/jobs/${first.id}`)).status, 404);
    assert.equal((await overview()).jobs.length, 1);
  });

  it("refuses a job with no company or an absurd one", async () => {
    for (const job of [
      { company: "", role: "x" },
      { company: "   " },
      { role: "x" },
      { company: "a".repeat(101) },
    ]) {
      assert.equal((await send("POST", "/api/dashboard/jobs", job)).status, 400, JSON.stringify(job));
    }
    assert.equal(
      (await send("POST", "/api/dashboard/jobs", { company: "A", role: "r".repeat(101) })).status,
      400,
    );
  });

  it("keeps Zetamac scores and can remove one", async () => {
    const saved = (await (await send("POST", "/api/dashboard/zetamac", { score: 41 })).json()) as {
      id: number;
    };
    await send("POST", "/api/dashboard/zetamac", { score: 47, playedAt: NOW - DAY });
    assert.deepEqual(
      (await overview()).zetamac.map((entry) => entry.score),
      [41, 47],
    );
    assert.equal((await send("DELETE", `/api/dashboard/zetamac/${saved.id}`)).status, 200);
    assert.equal((await overview()).zetamac.length, 1);
  });

  it("refuses Zetamac scores that cannot be real", async () => {
    for (const score of [-1, 1001, 4.5, "41", null]) {
      assert.equal((await send("POST", "/api/dashboard/zetamac", { score })).status, 400, String(score));
    }
  });

  it("looks up chess.com when asked, and keeps a rating for the day", async () => {
    assert.equal((await send("POST", "/api/dashboard/chess/refresh")).status, 400);
    assert.equal((await send("PUT", "/api/dashboard/chess", { username: " Some_Player " })).status, 200);
    const refreshed = await send("POST", "/api/dashboard/chess/refresh");
    assert.equal(refreshed.status, 200);
    assert.deepEqual(chessAsked, ["Some_Player"]);

    const { chess } = await overview();
    assert.equal(chess.username, "Some_Player");
    assert.deepEqual(chess.latest, { fetchedAt: NOW, ratings: { rapid: { rating: 712, best: 745 } } });
    assert.equal(chess.history.length, 1);
    assert.equal(chess.history[0].mode, "rapid");
    assert.equal(chess.history[0].rating, 712);
  });

  it("keeps the last known rating and says what went wrong when chess.com cannot be reached", async () => {
    await send("PUT", "/api/dashboard/chess", { username: "some_player" });
    await send("POST", "/api/dashboard/chess/refresh");
    chessAnswer = async () => {
      throw new ChessProblem("Could not reach chess.com. Try again in a moment.");
    };
    const failed = await send("POST", "/api/dashboard/chess/refresh");
    assert.equal(failed.status, 502);
    assert.match(((await failed.json()) as { error: string }).error, /could not reach chess\.com/i);
    assert.equal((await overview()).chess.latest?.ratings.rapid?.rating, 712);
  });

  it("refuses chess.com names that are not valid, and can forget the name", async () => {
    for (const username of ["a b", "a/b", "ab", 5, "../x"]) {
      assert.equal((await send("PUT", "/api/dashboard/chess", { username })).status, 400, String(username));
    }
    await send("PUT", "/api/dashboard/chess", { username: "some_player" });
    assert.equal((await send("PUT", "/api/dashboard/chess", { username: "" })).status, 200);
    assert.equal((await overview()).chess.username, null);
  });

  it("refuses a change that another website tries to make with the browser's login", async () => {
    const login = await fetch(`${running.base}/api/login`, {
      method: "POST",
      body: JSON.stringify({ password: PASSWORD }),
    });
    const cookie = (login.headers.get("set-cookie") ?? "").split(";")[0];
    const response = await fetch(`${running.base}/api/dashboard/jobs`, {
      method: "POST",
      headers: { Cookie: cookie, Origin: "https://evil.example" },
      body: JSON.stringify({ company: "Acme" }),
    });
    assert.equal(response.status, 403);
  });
});
