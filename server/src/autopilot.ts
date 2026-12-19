import { mkdir, readFile, rename, writeFile } from "node:fs/promises";
import path from "node:path";

/*
 * The trading research autopilot's On/Off switch on the dashboard. The server never runs it itself: it runs as the
 * Windows SYSTEM account, which is not logged in to Alex's Claude account. Instead it leaves a request in a folder,
 * and autopilot-helper.ps1, a small task running as Alex, carries the request out within a minute and writes back
 * what `firm.ps1 status` says.
 *
 *   request.json  written here:      {"wanted": "on" | "off", "at": <ms>}   deleted by the helper once done
 *   status.json   written by helper: {"lines": [...], "checkedAt": <ms>, "lastResult": "..."}
 */

export type Wanted = "on" | "off";

export interface AutopilotView {
  /** False when the helper has never written a status, so the page can say it is not set up. */
  helperSeen: boolean;
  /** What `firm.ps1 status` said, line by line. */
  lines: string[];
  checkedAt: number | null;
  /** What the helper said when it last turned the autopilot on or off. */
  lastResult: string;
  /** A request the helper has not carried out yet. */
  pending: { wanted: Wanted; at: number } | null;
}

async function readJson(file: string): Promise<unknown> {
  try {
    return JSON.parse((await readFile(file, "utf8")).replace(/^﻿/, ""));
  } catch {
    return null;
  }
}

export function isWanted(value: unknown): value is Wanted {
  return value === "on" || value === "off";
}

export async function readAutopilot(folder: string): Promise<AutopilotView> {
  const status = (await readJson(path.join(folder, "status.json"))) as {
    lines?: unknown;
    checkedAt?: unknown;
    lastResult?: unknown;
  } | null;
  const request = (await readJson(path.join(folder, "request.json"))) as {
    wanted?: unknown;
    at?: unknown;
  } | null;
  const lines = Array.isArray(status?.lines) ? status.lines.filter((line) => typeof line === "string") : [];
  return {
    helperSeen: status !== null,
    lines,
    checkedAt: typeof status?.checkedAt === "number" ? status.checkedAt : null,
    lastResult: typeof status?.lastResult === "string" ? status.lastResult : "",
    pending:
      request !== null && isWanted(request.wanted) && typeof request.at === "number"
        ? { wanted: request.wanted, at: request.at }
        : null,
  };
}

/** Leaves a request for the helper, replacing any it has not carried out yet. */
export async function requestAutopilot(folder: string, wanted: Wanted, now: number): Promise<void> {
  await mkdir(folder, { recursive: true });
  const file = path.join(folder, "request.json");
  await writeFile(`${file}.part`, JSON.stringify({ wanted, at: now }));
  await rename(`${file}.part`, file);
}

/** One Claude plan limit window: how much is used, and when it starts over (ms). */
export interface UsageWindow {
  usedPercent: number;
  resetsAt: number;
}

/** Claude plan usage, as claude-usage-statusline.cjs last saved it from Claude Code's status line. */
export interface ClaudeUsage {
  fiveHour: UsageWindow | null;
  sevenDay: UsageWindow | null;
  savedAt: number;
}

function usageWindow(value: unknown): UsageWindow | null {
  const window = value as { usedPercent?: unknown; resetsAt?: unknown } | null;
  return typeof window?.usedPercent === "number" && typeof window.resetsAt === "number"
    ? { usedPercent: window.usedPercent, resetsAt: window.resetsAt }
    : null;
}

export async function readClaudeUsage(folder: string): Promise<ClaudeUsage | null> {
  const saved = (await readJson(path.join(folder, "usage.json"))) as {
    fiveHour?: unknown;
    sevenDay?: unknown;
    savedAt?: unknown;
  } | null;
  if (saved === null || typeof saved.savedAt !== "number") return null;
  return {
    fiveHour: usageWindow(saved.fiveHour),
    sevenDay: usageWindow(saved.sevenDay),
    savedAt: saved.savedAt,
  };
}
