import { mkdirSync } from "node:fs";
import { createServer } from "node:http";
import path from "node:path";
import { createApp } from "./app.ts";
import { PasswordStore } from "./auth.ts";
import { DashboardStore } from "./dashboardStore.ts";
import { ItemDatabase } from "./database.ts";
import {
  NOT_CONFIGURED,
  loadLastReport,
  runSecondCopy,
  saveLastReport,
  statusOf,
  type CopyReport,
} from "./secondCopy.ts";
import { purgeExpiredTrash } from "./trash.ts";
import { UploadSessions } from "./uploads.ts";

const port = Number(process.env.PORT ?? 8080);
const dataDirectory = path.resolve(process.env.ALEX_PHOTOS_DATA ?? "data");
const photosDirectory = path.join(dataDirectory, "photos");
const tempDirectory = path.join(dataDirectory, "incoming");
const thumbnailsDirectory = path.join(dataDirectory, "thumbnails");
const trashDirectory = path.join(dataDirectory, "trash");
const webDirectory = path.join(import.meta.dirname, "..", "web");

mkdirSync(photosDirectory, { recursive: true });
const passwords = new PasswordStore(path.join(dataDirectory, "auth.json"));
const database = new ItemDatabase(path.join(dataDirectory, "alex-photos.db"));
const dashboard = new DashboardStore(path.join(dataDirectory, "dashboard.db"));

const ONE_WEEK_MILLISECONDS = 7 * 24 * 60 * 60 * 1000;
await new UploadSessions(tempDirectory).removeStale(ONE_WEEK_MILLISECONDS, Date.now());

const trashFolders = { database, photosDirectory, trashDirectory, thumbnailsDirectory };
const ONE_DAY_MILLISECONDS = 24 * 60 * 60 * 1000;
const INTERNET_CHECK_CACHE_MILLISECONDS = 60 * 1000;
async function emptyOldTrash(): Promise<void> {
  const erased = await purgeExpiredTrash(trashFolders, Date.now());
  if (erased > 0) console.log(`Erased ${erased} items that had been in the trash for over 30 days.`);
}
await emptyOldTrash();
setInterval(
  () => void emptyOldTrash().catch((error: unknown) => console.error(error)),
  ONE_DAY_MILLISECONDS,
).unref();

// A second copy of every picture, kept on another drive: set ALEX_PHOTOS_COPY_TO to a folder there.
const copyTarget = process.env.ALEX_PHOTOS_COPY_TO ? path.resolve(process.env.ALEX_PHOTOS_COPY_TO) : null;
const lastCopyFile = path.join(dataDirectory, "second-copy.json");
let lastCopy: CopyReport | null = loadLastReport(lastCopyFile);
let copyRunning = false;
const FIRST_COPY_DELAY_MILLISECONDS = 30 * 1000;

async function updateSecondCopy(): Promise<void> {
  if (copyTarget === null || copyRunning) return;
  copyRunning = true;
  try {
    const report = await runSecondCopy({
      database,
      dashboard,
      photosDirectory,
      thumbnailsDirectory,
      copyDirectory: copyTarget,
      now: Date.now,
    });
    lastCopy = report;
    saveLastReport(lastCopyFile, report);
    console.log(
      `Second copy: ${report.copied} copied, ${report.alreadyThere} already there, ${report.problems.length} problems.`,
    );
    for (const problem of report.problems) console.warn(`Second copy: ${problem}`);
  } catch (error) {
    console.error(`Second copy could not run: ${(error as Error).message}`);
  } finally {
    copyRunning = false;
  }
}
if (copyTarget !== null) {
  setTimeout(() => void updateSecondCopy(), FIRST_COPY_DELAY_MILLISECONDS).unref();
  setInterval(() => void updateSecondCopy(), ONE_DAY_MILLISECONDS).unref();
}

// The status page asks this server's own public address whether it answers, which tests the tunnel and the
// internet connection too. Set ALEX_PHOTOS_PUBLIC_URL to a different address, or to nothing to turn the check off.
const publicAddress = process.env.ALEX_PHOTOS_PUBLIC_URL ?? "https://photos.alexgu.net";

function internetCheck(address: string): (() => Promise<boolean>) | undefined {
  if (address === "") return undefined;
  let lastCheck: { at: number; ok: boolean } | null = null;
  return async () => {
    if (lastCheck !== null && Date.now() - lastCheck.at < INTERNET_CHECK_CACHE_MILLISECONDS)
      return lastCheck.ok;
    let ok = false;
    try {
      const response = await fetch(new URL("/api/health", address), { signal: AbortSignal.timeout(5000) });
      ok = response.ok;
    } catch {
      ok = false;
    }
    lastCheck = { at: Date.now(), ok };
    return ok;
  };
}

const server = createServer(
  createApp({
    database,
    photosDirectory,
    tempDirectory,
    thumbnailsDirectory,
    trashDirectory,
    webDirectory,
    passwords,
    dashboard,
    startedAt: Date.now(),
    // The trading research project's folder, shown read-only on the dashboard's Trading tab.
    autopilotFolder: process.env.ALEX_TRADING_FOLDER ? path.join(dataDirectory, "autopilot") : null,
    tradingFolder: process.env.ALEX_TRADING_FOLDER ? path.resolve(process.env.ALEX_TRADING_FOLDER) : null,
    checkInternet: internetCheck(publicAddress),
    secondCopyStatus: () => (copyTarget === null ? NOT_CONFIGURED : statusOf(lastCopy, copyRunning)),
  }),
);
// Videos are large; never cut an upload off because it is slow.
server.requestTimeout = 0;
// Keep idle connections open longer than the default 5 seconds, so the tunnel reuses them between files.
server.keepAliveTimeout = 65_000;
server.listen(port, "0.0.0.0", () => {
  console.log(`Alex Photos server is running on port ${port}.`);
  if (!passwords.isSet()) {
    console.warn("WARNING: no password is set, so anyone who can reach this server can see the photos.");
    console.warn("Set one with: npm run set-password");
  }
  console.log(`Photos are saved in ${photosDirectory} (${database.count()} backed up so far).`);
  console.log(copyTarget === null ? "No second copy is set up." : `A second copy is kept in ${copyTarget}.`);
});

function shutDown(): void {
  server.close(() => {
    database.close();
    dashboard.close();
    process.exit(0);
  });
}
process.on("SIGINT", shutDown);
process.on("SIGTERM", shutDown);
