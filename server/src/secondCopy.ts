import { createHash } from "node:crypto";
import { createReadStream, readFileSync, writeFileSync } from "node:fs";
import { copyFile, mkdir, rename, rm, stat } from "node:fs/promises";
import path from "node:path";
import type { DashboardStore } from "./dashboardStore.ts";
import type { Item, ItemDatabase } from "./database.ts";

/** What one run of the second copy did. */
export interface CopyReport {
  finishedAt: number;
  /** Files that were already in the second copy with the right size. */
  alreadyThere: number;
  /** Files copied this run and checked against their fingerprint. */
  copied: number;
  /** One sentence for each thing that went wrong; empty when everything worked. */
  problems: string[];
}

export interface SecondCopyFolders {
  database: ItemDatabase;
  dashboard: DashboardStore;
  photosDirectory: string;
  thumbnailsDirectory: string;
  /** Where the second copy lives (in practice a folder on an external drive). */
  copyDirectory: string;
  now: () => number;
}

const PAGE_SIZE = 500;

async function sizeOf(location: string): Promise<number | null> {
  try {
    return (await stat(location)).size;
  } catch {
    return null;
  }
}

async function fingerprintOf(location: string): Promise<string> {
  const hash = createHash("sha256");
  for await (const chunk of createReadStream(location)) hash.update(chunk as Buffer);
  return hash.digest("hex");
}

/**
 * Brings the second copy up to date: every picture in the library that is missing from it (or has the wrong size) is
 * copied and checked against the fingerprint the server stored, and snapshots of the photo database and the
 * dashboard data are saved beside it. Nothing is ever deleted from the second copy, so deleting a picture from the
 * library cannot erase its backup.
 */
export async function runSecondCopy(folders: SecondCopyFolders): Promise<CopyReport> {
  const { database, photosDirectory, thumbnailsDirectory, copyDirectory } = folders;
  await mkdir(copyDirectory, { recursive: true });
  const report: CopyReport = { finishedAt: 0, alreadyThere: 0, copied: 0, problems: [] };

  for (let offset = 0; ; offset += PAGE_SIZE) {
    const page = database.list(PAGE_SIZE, offset);
    for (const item of page) {
      await copyPicture(item, photosDirectory, copyDirectory, report);
      if (item.hasThumbnail) await copyPreview(item, thumbnailsDirectory, copyDirectory);
    }
    if (page.length < PAGE_SIZE) break;
  }

  // The list of pictures is what makes the files useful, so it is copied too.
  await copySnapshot(database, path.join(copyDirectory, "alex-photos.db"), "The list of pictures", report);
  await copySnapshot(
    folders.dashboard,
    path.join(copyDirectory, "dashboard.db"),
    "The dashboard data",
    report,
  );

  report.finishedAt = folders.now();
  return report;
}

/** Saves a database to a temporary name first, so a failed run never damages the snapshot already there. */
async function copySnapshot(
  source: { snapshotTo(file: string): void },
  destination: string,
  what: string,
  report: CopyReport,
): Promise<void> {
  try {
    await rm(`${destination}.part`, { force: true });
    source.snapshotTo(`${destination}.part`);
    await rename(`${destination}.part`, destination);
  } catch (error) {
    report.problems.push(`${what} could not be copied: ${(error as Error).message}`);
  }
}

async function copyPicture(
  item: Item,
  photosDirectory: string,
  copyDirectory: string,
  report: CopyReport,
): Promise<void> {
  const source = path.join(photosDirectory, item.path);
  const destination = path.join(copyDirectory, "photos", item.path);
  if ((await sizeOf(source)) === null) {
    report.problems.push(`${item.path} is missing on the server's disk, so it could not be copied.`);
    return;
  }
  if ((await sizeOf(destination)) === item.size) {
    report.alreadyThere++;
    return;
  }
  const partial = `${destination}.part`;
  try {
    await mkdir(path.dirname(destination), { recursive: true });
    await copyFile(source, partial);
    if ((await fingerprintOf(partial)) !== item.sha256) {
      await rm(partial, { force: true });
      report.problems.push(`${item.path} did not match its fingerprint after copying, so it was not kept.`);
      return;
    }
    await rename(partial, destination);
    report.copied++;
  } catch (error) {
    await rm(partial, { force: true });
    report.problems.push(`${item.path} could not be copied: ${(error as Error).message}`);
  }
}

/** Previews can be made again, so a failure here is not worth reporting. */
async function copyPreview(item: Item, thumbnailsDirectory: string, copyDirectory: string): Promise<void> {
  const source = path.join(thumbnailsDirectory, `${item.id}.jpg`);
  const destination = path.join(copyDirectory, "thumbnails", `${item.id}.jpg`);
  try {
    if ((await sizeOf(destination)) === (await sizeOf(source))) return;
    await mkdir(path.dirname(destination), { recursive: true });
    await copyFile(source, destination);
  } catch {
    // Left out on purpose: see above.
  }
}

/** What the status page tells the app about the second copy. */
export interface SecondCopyStatus {
  configured: boolean;
  running: boolean;
  /** When the last run finished, or null if none has. */
  finishedAt: number | null;
  copied: number;
  alreadyThere: number;
  problems: number;
  firstProblem: string | null;
}

export const NOT_CONFIGURED: SecondCopyStatus = {
  configured: false,
  running: false,
  finishedAt: null,
  copied: 0,
  alreadyThere: 0,
  problems: 0,
  firstProblem: null,
};

export function statusOf(last: CopyReport | null, running: boolean): SecondCopyStatus {
  return {
    configured: true,
    running,
    finishedAt: last?.finishedAt ?? null,
    copied: last?.copied ?? 0,
    alreadyThere: last?.alreadyThere ?? 0,
    problems: last?.problems.length ?? 0,
    firstProblem: last?.problems[0] ?? null,
  };
}

export function loadLastReport(file: string): CopyReport | null {
  try {
    const report = JSON.parse(readFileSync(file, "utf8")) as Partial<CopyReport>;
    if (
      typeof report.finishedAt === "number" &&
      typeof report.copied === "number" &&
      typeof report.alreadyThere === "number" &&
      Array.isArray(report.problems)
    ) {
      return report as CopyReport;
    }
  } catch {
    // No report yet, or one that cannot be read: the next run writes a new one.
  }
  return null;
}

export function saveLastReport(file: string, report: CopyReport): void {
  writeFileSync(file, JSON.stringify(report));
}
