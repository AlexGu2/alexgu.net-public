import { DatabaseSync } from "node:sqlite";
import type { ChessRatings } from "./chess.ts";

/** One stretch of Focus mode on the phone. The phone makes the id, so sending the same session twice saves it once. */
export interface FocusSession {
  id: string;
  startedAt: number;
  /** How long Focus mode really lasted. */
  seconds: number;
  /** How long the timer was set for. */
  plannedSeconds: number;
}

export interface NewJob {
  company: string;
  role: string;
  appliedAt: number;
}

export interface Job extends NewJob {
  id: number;
}

export interface NewZetamacScore {
  score: number;
  playedAt: number;
}

export interface ZetamacScore extends NewZetamacScore {
  id: number;
}

/** A chess rating as it was on one day. `day` is "2026-11-16". */
export interface ChessSnapshot {
  day: string;
  mode: string;
  rating: number;
}

export interface LatestChess {
  fetchedAt: number;
  ratings: ChessRatings;
}

const CHESS_USERNAME = "chess_username";
const CHESS_LATEST = "chess_latest";

export interface LiftSet {
  weight: number;
  reps: number;
}

/** One visit to the gym, as the phone logged it. */
export interface Workout {
  id: string;
  startedAt: number;
  exercises: { name: string; sets: LiftSet[] }[];
}

/** Everything the dashboard keeps: focus time, lifts, job applications, Zetamac scores and chess ratings. */
export class DashboardStore {
  private readonly db: DatabaseSync;

  constructor(location: string) {
    this.db = new DatabaseSync(location);
    this.db.exec(`
      CREATE TABLE IF NOT EXISTS focus_sessions (
        id TEXT PRIMARY KEY,
        started_at INTEGER NOT NULL,
        seconds INTEGER NOT NULL,
        planned_seconds INTEGER NOT NULL
      );
      CREATE INDEX IF NOT EXISTS focus_sessions_started ON focus_sessions (started_at);
      CREATE TABLE IF NOT EXISTS workouts (
        id TEXT PRIMARY KEY,
        started_at INTEGER NOT NULL,
        exercises TEXT NOT NULL
      );
      CREATE TABLE IF NOT EXISTS jobs (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        company TEXT NOT NULL,
        role TEXT NOT NULL,
        applied_at INTEGER NOT NULL
      );
      CREATE TABLE IF NOT EXISTS zetamac_scores (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        score INTEGER NOT NULL,
        played_at INTEGER NOT NULL
      );
      CREATE TABLE IF NOT EXISTS chess_ratings (
        day TEXT NOT NULL,
        mode TEXT NOT NULL,
        rating INTEGER NOT NULL,
        PRIMARY KEY (day, mode)
      );
      CREATE TABLE IF NOT EXISTS settings (
        name TEXT PRIMARY KEY,
        value TEXT NOT NULL
      );
    `);
  }

  /** Writes a complete copy of the dashboard data to a new file, safe to do while the server is running. */
  snapshotTo(file: string): void {
    this.db.prepare("VACUUM INTO ?").run(file);
  }

  close(): void {
    this.db.close();
  }

  /** Returns false when this session was already saved. */
  addFocusSession(session: FocusSession): boolean {
    const result = this.db
      .prepare(
        `INSERT OR IGNORE INTO focus_sessions (id, started_at, seconds, planned_seconds)
         VALUES (?, ?, ?, ?)`,
      )
      .run(session.id, session.startedAt, session.seconds, session.plannedSeconds);
    return result.changes > 0;
  }

  focusSessionsSince(startedAtOrAfter: number): FocusSession[] {
    const rows = this.db
      .prepare(
        `SELECT id, started_at, seconds, planned_seconds FROM focus_sessions
         WHERE started_at >= ? ORDER BY started_at ASC`,
      )
      .all(startedAtOrAfter) as unknown as {
      id: string;
      started_at: number;
      seconds: number;
      planned_seconds: number;
    }[];
    return rows.map((row) => ({
      id: row.id,
      startedAt: row.started_at,
      seconds: row.seconds,
      plannedSeconds: row.planned_seconds,
    }));
  }

  addJob(job: NewJob): Job {
    const result = this.db
      .prepare("INSERT INTO jobs (company, role, applied_at) VALUES (?, ?, ?)")
      .run(job.company, job.role, job.appliedAt);
    return { id: Number(result.lastInsertRowid), ...job };
  }

  jobs(): Job[] {
    const rows = this.db
      .prepare("SELECT id, company, role, applied_at FROM jobs ORDER BY applied_at DESC, id DESC")
      .all() as unknown as { id: number; company: string; role: string; applied_at: number }[];
    return rows.map((row) => ({
      id: row.id,
      company: row.company,
      role: row.role,
      appliedAt: row.applied_at,
    }));
  }

  deleteJob(id: number): boolean {
    return this.db.prepare("DELETE FROM jobs WHERE id = ?").run(id).changes > 0;
  }

  addZetamacScore(score: NewZetamacScore): ZetamacScore {
    const result = this.db
      .prepare("INSERT INTO zetamac_scores (score, played_at) VALUES (?, ?)")
      .run(score.score, score.playedAt);
    return { id: Number(result.lastInsertRowid), ...score };
  }

  zetamacScores(): ZetamacScore[] {
    const rows = this.db
      .prepare("SELECT id, score, played_at FROM zetamac_scores ORDER BY played_at DESC, id DESC")
      .all() as unknown as { id: number; score: number; played_at: number }[];
    return rows.map((row) => ({ id: row.id, score: row.score, playedAt: row.played_at }));
  }

  deleteZetamacScore(id: number): boolean {
    return this.db.prepare("DELETE FROM zetamac_scores WHERE id = ?").run(id).changes > 0;
  }

  private setting(name: string): string | null {
    const row = this.db.prepare("SELECT value FROM settings WHERE name = ?").get(name) as
      { value: string } | undefined;
    return row?.value ?? null;
  }

  private saveSetting(name: string, value: string | null): void {
    if (value === null) {
      this.db.prepare("DELETE FROM settings WHERE name = ?").run(name);
    } else {
      this.db
        .prepare(
          "INSERT INTO settings (name, value) VALUES (?, ?) ON CONFLICT (name) DO UPDATE SET value = excluded.value",
        )
        .run(name, value);
    }
  }

  chessUsername(): string | null {
    return this.setting(CHESS_USERNAME);
  }

  /** Changing the name forgets the ratings of the old one, so two players are never mixed. */
  setChessUsername(username: string | null): void {
    if (username !== this.chessUsername()) {
      this.db.exec("DELETE FROM chess_ratings");
      this.saveSetting(CHESS_LATEST, null);
    }
    this.saveSetting(CHESS_USERNAME, username);
  }

  /** One rating per mode per day: saving again the same day replaces the earlier one. */
  saveChessRating(day: string, mode: string, rating: number): void {
    this.db
      .prepare(
        `INSERT INTO chess_ratings (day, mode, rating) VALUES (?, ?, ?)
         ON CONFLICT (day, mode) DO UPDATE SET rating = excluded.rating`,
      )
      .run(day, mode, rating);
  }

  chessHistory(): ChessSnapshot[] {
    const rows = this.db
      .prepare("SELECT day, mode, rating FROM chess_ratings ORDER BY day ASC, mode ASC")
      .all() as unknown as ChessSnapshot[];
    return rows.map((row) => ({ day: row.day, mode: row.mode, rating: row.rating }));
  }

  chessLatest(): LatestChess | null {
    const saved = this.setting(CHESS_LATEST);
    return saved === null ? null : (JSON.parse(saved) as LatestChess);
  }

  saveChessLatest(latest: LatestChess): void {
    this.saveSetting(CHESS_LATEST, JSON.stringify(latest));
  }

  /** Saves a workout, replacing what was there under the same id: the phone sends it again after every set. */
  saveWorkout(workout: Workout): void {
    this.db
      .prepare("INSERT OR REPLACE INTO workouts (id, started_at, exercises) VALUES (?, ?, ?)")
      .run(workout.id, workout.startedAt, JSON.stringify(workout.exercises));
  }

  /** Every workout, newest first. */
  workouts(): Workout[] {
    const rows = this.db
      .prepare("SELECT id, started_at, exercises FROM workouts ORDER BY started_at DESC")
      .all();
    return rows.map((row) => ({
      id: String(row.id),
      startedAt: Number(row.started_at),
      exercises: JSON.parse(String(row.exercises)) as Workout["exercises"],
    }));
  }
}
