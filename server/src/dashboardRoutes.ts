import type { IncomingMessage } from "node:http";
import { ChessProblem, fetchChessRatings, isValidChessUsername, type ChessRatings } from "./chess.ts";
import type { DashboardStore, FocusSession, Workout } from "./dashboardStore.ts";
import { RequestProblem, readJson } from "./http.ts";

const DAY_MILLISECONDS = 24 * 60 * 60 * 1000;
const FOCUS_DAYS_SHOWN = 120;
/** A sanity limit against garbage, a year: Focus mode with no timer can run for days. */
const MAX_FOCUS_SECONDS = 366 * 24 * 60 * 60;
const MAX_ID_LENGTH = 80;
const MAX_TEXT_LENGTH = 100;
const MAX_ZETAMAC_SCORE = 1000;
const MAX_EXERCISES = 50;
const MAX_SETS = 100;
const MAX_WEIGHT = 2000;
const MAX_REPS = 200;
/** Nothing Alex does is dated before this (the start of 2020), so a mistaken 1970 date is refused. */
const EARLIEST_DATE = Date.UTC(2020, 0, 1);

export interface DashboardOptions {
  store: DashboardStore;
  now: () => number;
  /** Asks chess.com for a player's ratings. Replaced in tests. */
  fetchChess?: (username: string) => Promise<ChessRatings>;
}

export interface DashboardAnswer {
  status: number;
  body: unknown;
}

function isWholeNumber(value: unknown): value is number {
  return typeof value === "number" && Number.isSafeInteger(value);
}

/** A date or time as milliseconds, not before 2020 and not more than a day ahead of now. */
function parseTime(value: unknown, now: number, what: string): number {
  if (!isWholeNumber(value) || value < EARLIEST_DATE || value > now + DAY_MILLISECONDS) {
    throw new RequestProblem(400, `${what} is not a date this dashboard can use.`);
  }
  return value;
}

function parseText(value: unknown, what: string, { required }: { required: boolean }): string {
  if (value === undefined && !required) return "";
  if (typeof value !== "string") throw new RequestProblem(400, `${what} must be text.`);
  const text = value.trim();
  if (required && text === "") throw new RequestProblem(400, `${what} cannot be empty.`);
  if (text.length > MAX_TEXT_LENGTH) {
    throw new RequestProblem(400, `${what} can be at most ${MAX_TEXT_LENGTH} letters.`);
  }
  return text;
}

function parseFocusSession(body: unknown, now: number): FocusSession {
  const fields = (body ?? {}) as Record<string, unknown>;
  const { id, seconds, plannedSeconds } = fields;
  if (typeof id !== "string" || id === "" || id.length > MAX_ID_LENGTH) {
    throw new RequestProblem(400, "A focus session needs an id of 1 to 80 letters.");
  }
  for (const [value, what] of [
    [seconds, "How long Focus mode lasted"],
    [plannedSeconds, "The timer length"],
  ] as const) {
    if (!isWholeNumber(value) || value < 1 || value > MAX_FOCUS_SECONDS) {
      throw new RequestProblem(400, `${what} must be 1 second to a year.`);
    }
  }
  return {
    id,
    startedAt: parseTime(fields.startedAt, now, "The start time"),
    seconds: seconds as number,
    plannedSeconds: plannedSeconds as number,
  };
}

function parseWorkout(body: unknown, now: number): Workout {
  const fields = (body ?? {}) as Record<string, unknown>;
  const { id, exercises } = fields;
  if (typeof id !== "string" || id === "" || id.length > MAX_ID_LENGTH) {
    throw new RequestProblem(400, "A workout needs an id of 1 to 80 letters.");
  }
  if (!Array.isArray(exercises) || exercises.length > MAX_EXERCISES) {
    throw new RequestProblem(400, "A workout needs a list of exercises.");
  }
  return {
    id,
    startedAt: parseTime(fields.startedAt, now, "The start time"),
    exercises: exercises.map((entry) => {
      const { name, sets } = (entry ?? {}) as Record<string, unknown>;
      if (!Array.isArray(sets) || sets.length > MAX_SETS) {
        throw new RequestProblem(400, "An exercise needs a list of sets.");
      }
      return {
        name: parseText(name, "The exercise", { required: true }),
        sets: sets.map((set) => {
          const { weight, reps } = (set ?? {}) as Record<string, unknown>;
          if (typeof weight !== "number" || !(weight >= 0 && weight <= MAX_WEIGHT)) {
            throw new RequestProblem(400, `A weight is from 0 to ${MAX_WEIGHT} pounds.`);
          }
          if (!isWholeNumber(reps) || reps < 1 || reps > MAX_REPS) {
            throw new RequestProblem(400, `Reps are a whole number from 1 to ${MAX_REPS}.`);
          }
          return { weight, reps };
        }),
      };
    }),
  };
}

/** The local calendar day on this computer, as "2026-11-16". */
function dayOf(time: number): string {
  const date = new Date(time);
  const pad = (number: number): string => String(number).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

/** The dashboard's part of the server: what the phone sends and what the website shows and changes. */
export function createDashboardRoutes(options: DashboardOptions) {
  const { store, now } = options;
  const fetchChess = options.fetchChess ?? ((username: string) => fetchChessRatings(username));

  function overview(): unknown {
    return {
      focus: store.focusSessionsSince(now() - FOCUS_DAYS_SHOWN * DAY_MILLISECONDS),
      lifts: store.workouts(),
      jobs: store.jobs(),
      zetamac: store.zetamacScores(),
      chess: { username: store.chessUsername(), latest: store.chessLatest(), history: store.chessHistory() },
    };
  }

  function idFrom(text: string): number {
    return Number(text);
  }

  async function refreshChess(): Promise<DashboardAnswer> {
    const username = store.chessUsername();
    if (username === null) {
      throw new RequestProblem(400, "Set your chess.com name first.");
    }
    let ratings: ChessRatings;
    try {
      ratings = await fetchChess(username);
    } catch (error) {
      if (error instanceof ChessProblem) throw new RequestProblem(502, error.message);
      throw error;
    }
    const day = dayOf(now());
    for (const [mode, rating] of Object.entries(ratings)) store.saveChessRating(day, mode, rating.rating);
    store.saveChessLatest({ fetchedAt: now(), ratings });
    return { status: 200, body: overview() };
  }

  /** Answers any /api/dashboard address, and nothing else. */
  return async function handle(
    request: IncomingMessage,
    method: string,
    pathname: string,
  ): Promise<DashboardAnswer | null> {
    if (pathname === "/api/dashboard" && method === "GET") return { status: 200, body: overview() };

    if (pathname === "/api/dashboard/focus" && method === "POST") {
      store.addFocusSession(parseFocusSession(await readJson(request), now()));
      return { status: 200, body: { saved: true } };
    }

    if (pathname === "/api/dashboard/lifts" && method === "PUT") {
      store.saveWorkout(parseWorkout(await readJson(request), now()));
      return { status: 200, body: { saved: true } };
    }

    if (pathname === "/api/dashboard/jobs" && method === "POST") {
      const fields = ((await readJson(request)) ?? {}) as Record<string, unknown>;
      const job = store.addJob({
        company: parseText(fields.company, "The company", { required: true }),
        role: parseText(fields.role, "The role", { required: false }),
        appliedAt: fields.appliedAt === undefined ? now() : parseTime(fields.appliedAt, now(), "The date"),
      });
      return { status: 200, body: job };
    }

    if (pathname === "/api/dashboard/zetamac" && method === "POST") {
      const fields = ((await readJson(request)) ?? {}) as Record<string, unknown>;
      const { score } = fields;
      if (!isWholeNumber(score) || score < 0 || score > MAX_ZETAMAC_SCORE) {
        throw new RequestProblem(400, `A Zetamac score is a whole number from 0 to ${MAX_ZETAMAC_SCORE}.`);
      }
      const saved = store.addZetamacScore({
        score,
        playedAt: fields.playedAt === undefined ? now() : parseTime(fields.playedAt, now(), "The date"),
      });
      return { status: 200, body: saved };
    }

    const removing = /^\/api\/dashboard\/(jobs|zetamac)\/(\d+)$/.exec(pathname);
    if (removing && method === "DELETE") {
      const id = idFrom(removing[2]);
      const removed = removing[1] === "jobs" ? store.deleteJob(id) : store.deleteZetamacScore(id);
      if (!removed) throw new RequestProblem(404, "There is nothing to remove there.");
      return { status: 200, body: { removed: true } };
    }

    if (pathname === "/api/dashboard/chess" && method === "PUT") {
      const fields = ((await readJson(request)) ?? {}) as Record<string, unknown>;
      if (typeof fields.username !== "string") {
        throw new RequestProblem(400, "The chess.com name must be text.");
      }
      const username = fields.username.trim();
      if (username !== "" && !isValidChessUsername(username)) {
        throw new RequestProblem(
          400,
          "A chess.com name is 3 to 25 letters, digits, underscores or dashes, with no spaces.",
        );
      }
      store.setChessUsername(username === "" ? null : username);
      return { status: 200, body: overview() };
    }

    if (pathname === "/api/dashboard/chess/refresh" && method === "POST") return refreshChess();

    return null;
  };
}
