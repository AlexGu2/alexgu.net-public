import { createReadStream } from "node:fs";
import { mkdir, readFile, rm, stat, statfs, writeFile } from "node:fs/promises";
import type { IncomingMessage, RequestListener, ServerResponse } from "node:http";
import path from "node:path";
import { pipeline } from "node:stream/promises";
import { LoginLimiter, fingerprintOf, newToken, type PasswordStore } from "./auth.ts";
import type { Item, ItemDatabase, ItemKey, Organization, Session } from "./database.ts";
import type { ChessRatings } from "./chess.ts";
import { createDashboardRoutes } from "./dashboardRoutes.ts";
import { isWanted, readAutopilot, readClaudeUsage, requestAutopilot } from "./autopilot.ts";
import { readReport, readTrading } from "./trading.ts";
import type { DashboardStore } from "./dashboardStore.ts";
import { RequestProblem, readBody, readJson, sendJson } from "./http.ts";
import { parseRange } from "./ranges.ts";
import { NOT_CONFIGURED, type SecondCopyStatus } from "./secondCopy.ts";
import { moveIntoLibrary, safeFileName } from "./storage.ts";
import { moveToTrash, restoreFromTrash, type TrashFolders } from "./trash.ts";
import { UploadProblem, UploadSessions, type UploadMeta } from "./uploads.ts";

const MAX_LOGIN_FAILURES = 5;
const LOGIN_WINDOW_MILLISECONDS = 10 * 60 * 1000;
const MAX_THUMBNAIL_BYTES = 2 * 1024 * 1024;
const MAX_DEVICE_NAME_LENGTH = 60;
const MAX_FOLDER_LENGTH = 300;
const LOGIN_COOKIE = "alex_photos_login";
const COOKIE_LIFETIME_SECONDS = 365 * 24 * 60 * 60;
const SAFE_METHODS = new Set(["GET", "HEAD"]);

/** Typed into a browser, these addresses show the personal home page at "/" instead of the photos website. */
const HOME_PAGE_HOSTS = new Set(["alexgu.net", "www.alexgu.net"]);

/** The files that make up the website, by what they are served as. Only these names are ever served. */
const WEB_FILES: Record<string, string> = {
  "/": "index.html",
  "/index.html": "index.html",
  "/app.js": "app.js",
  "/upload.js": "upload.js",
  "/search.js": "search.js",
  "/organize.js": "organize.js",
  "/slideshow.js": "slideshow.js",
  "/status": "status.html",
  "/status.js": "status.js",
  "/status.css": "status.css",
  "/home": "home.html",
  "/home.css": "home.css",
  "/dashboard": "dashboard.html",
  "/dashboard.js": "dashboard.js",
  "/dashboardData.js": "dashboardData.js",
  "/dashboard.css": "dashboard.css",
  "/trading": "trading.html",
  "/trading.js": "trading.js",
  "/style.css": "style.css",
  "/icon.svg": "icon.svg",
  "/manifest.webmanifest": "manifest.webmanifest",
  "/apple-touch-icon.png": "apple-touch-icon.png",
  "/icon-192.png": "icon-192.png",
  "/icon-512.png": "icon-512.png",
};
const WEB_TYPES: Record<string, string> = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".webmanifest": "application/manifest+json",
};
/** The website may only load its own files, pictures and videos from this server; nothing from anywhere else. */
const WEB_SECURITY_HEADERS = {
  "Content-Security-Policy":
    "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' blob:; media-src 'self'; " +
    "connect-src 'self'; manifest-src 'self'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'",
  "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "no-referrer",
  "Cache-Control": "no-cache",
};
const TOUCH_SESSION_AFTER_MILLISECONDS = 60 * 1000;
const DEFAULT_PAGE_SIZE = 200;
const MAX_PAGE_SIZE = 1000;

export interface AppOptions {
  database: ItemDatabase;
  photosDirectory: string;
  tempDirectory: string;
  thumbnailsDirectory: string;
  /** Where deleted pictures wait before they are erased for good. */
  trashDirectory: string;
  /** The folder holding the website's files (index.html, app.js, style.css). */
  webDirectory: string;
  passwords: PasswordStore;
  /** The dashboard's saved focus time, job applications, Zetamac scores and chess ratings. */
  dashboard: DashboardStore;
  /** Asks chess.com for a player's ratings; leave out to ask the real chess.com. */
  fetchChess?: (username: string) => Promise<ChessRatings>;
  /** What the second copy is up to; leave out when there is none. */
  secondCopyStatus?: () => SecondCopyStatus;
  /** Asks whether this server can be reached from the internet; leave out when nobody checks. */
  checkInternet?: () => Promise<boolean>;
  /** The trading research project's folder, read (never written) for the dashboard's Trading tab. */
  tradingFolder?: string | null;
  /** Where on/off requests for the trading autopilot are left for its helper, and its status is read from. */
  autopilotFolder?: string | null;
  /** When the server started, for the status page. */
  startedAt?: number;
  now?: () => number;
}

function isWholeNumber(value: unknown): value is number {
  return typeof value === "number" && Number.isSafeInteger(value) && value >= 0;
}

const MAX_ALBUM_NAME_LENGTH = 100;

function isTextList(value: unknown): value is string[] {
  return Array.isArray(value) && value.every((entry) => typeof entry === "string");
}

/** Checks the albums and Locked list a device sends, so nothing but names and lists of picture keys is ever saved. */
function parseOrganization(body: unknown): Organization {
  const sent = body as { albums?: unknown; locked?: unknown } | null;
  const albums = sent?.albums;
  if (typeof albums !== "object" || albums === null || Array.isArray(albums) || !isTextList(sent?.locked)) {
    throw new RequestProblem(400, "Send the albums as {name: [pictures]} and the locked pictures as a list.");
  }
  const clean: Record<string, string[]> = {};
  for (const [name, pictures] of Object.entries(albums)) {
    if (name.trim() === "" || name.length > MAX_ALBUM_NAME_LENGTH || !isTextList(pictures)) {
      throw new RequestProblem(
        400,
        `An album has a name of 1 to ${MAX_ALBUM_NAME_LENGTH} characters and a list of pictures.`,
      );
    }
    clean[name] = pictures;
  }
  return { albums: clean, locked: sent.locked };
}

function parseKeys(body: unknown): ItemKey[] {
  if (!Array.isArray(body)) throw new RequestProblem(400, "Expected a list of files.");
  return body.map((entry: unknown) => {
    const candidate = entry as Partial<ItemKey> | null;
    if (
      typeof candidate?.name !== "string" ||
      !isWholeNumber(candidate.size) ||
      !isWholeNumber(candidate.takenAt)
    ) {
      throw new RequestProblem(400, "Each file needs a name, size and takenAt.");
    }
    return { name: safeFileName(candidate.name), size: candidate.size, takenAt: candidate.takenAt };
  });
}

function parseUploadMeta(body: unknown): UploadMeta {
  const candidate = body as Partial<UploadMeta> | null;
  if (typeof candidate?.name !== "string" || candidate.name === "") {
    throw new RequestProblem(400, "The upload needs a file name.");
  }
  if (!isWholeNumber(candidate.size) || !isWholeNumber(candidate.takenAt)) {
    throw new RequestProblem(400, "The upload needs a size and a takenAt time (whole numbers).");
  }
  const mimeType =
    typeof candidate.mimeType === "string" && candidate.mimeType !== ""
      ? candidate.mimeType
      : "application/octet-stream";
  return { name: safeFileName(candidate.name), size: candidate.size, takenAt: candidate.takenAt, mimeType };
}

const LOOPBACK_ADDRESSES = new Set(["127.0.0.1", "::1", "::ffff:127.0.0.1"]);

/**
 * Who is really asking. Behind the Cloudflare Tunnel every request arrives from this computer itself, so the wrong-password
 * limit would count everyone as one person. Cloudflare reports the visitor's address in CF-Connecting-IP; it is believed
 * only when the request came from this computer, because anyone else could write that header themselves.
 */
function clientAddress(request: IncomingMessage): string {
  const direct = request.socket.remoteAddress ?? "unknown";
  const reported = request.headers["cf-connecting-ip"];
  return LOOPBACK_ADDRESSES.has(direct) && typeof reported === "string" && reported.trim() !== ""
    ? reported.trim()
    : direct;
}

/** The server's behavior as a request handler, separate from the network so tests can call it directly. */
export function createApp(options: AppOptions): RequestListener {
  const {
    database,
    photosDirectory,
    tempDirectory,
    thumbnailsDirectory,
    trashDirectory,
    webDirectory,
    passwords,
  } = options;
  const now = options.now ?? Date.now;
  const dashboard = createDashboardRoutes({ store: options.dashboard, now, fetchChess: options.fetchChess });
  const trashFolders: TrashFolders = { database, photosDirectory, trashDirectory, thumbnailsDirectory };
  const sessions = new UploadSessions(tempDirectory);
  const limiter = new LoginLimiter(MAX_LOGIN_FAILURES, LOGIN_WINDOW_MILLISECONDS);

  /**
   * The login token a request carries: the app sends it in a header, the website's browser in a cookie (so that
   * pictures and videos, which a browser fetches without any script, are allowed too).
   */
  function tokenFrom(request: IncomingMessage): { token: string; viaCookie: boolean } | null {
    const bearer = /^Bearer (\S+)$/.exec(request.headers.authorization ?? "");
    if (bearer) return { token: bearer[1], viaCookie: false };
    const cookie = new RegExp(`(?:^|;\\s*)${LOGIN_COOKIE}=([\\w-]+)`).exec(request.headers.cookie ?? "");
    return cookie ? { token: cookie[1], viaCookie: true } : null;
  }

  /** The logged-in device making this request, if its token is known. */
  function sessionFor(request: IncomingMessage): Session | null {
    const carried = tokenFrom(request);
    if (!carried) return null;
    const session = database.findSession(fingerprintOf(carried.token));
    if (session && now() - session.lastUsedAt > TOUCH_SESSION_AFTER_MILLISECONDS)
      database.touchSession(session.id, now());
    return session;
  }

  function isSecureConnection(request: IncomingMessage): boolean {
    return (
      /https/i.test(String(request.headers["x-forwarded-proto"] ?? "")) ||
      /https/i.test(String(request.headers["cf-visitor"] ?? ""))
    );
  }

  /** The cookie that keeps a browser logged in. Not readable by scripts on the page, and not sent from other sites. */
  function loginCookie(request: IncomingMessage, token: string, lifetimeSeconds: number): string {
    return `${LOGIN_COOKIE}=${token}; Path=/; HttpOnly; SameSite=Strict; Max-Age=${lifetimeSeconds}${isSecureConnection(request) ? "; Secure" : ""}`;
  }

  /**
   * The front page depends on the address: dashboard.alexgu.net shows the dashboard, and alexgu.net (and www.)
   * shows the short public home page. Any other address shows the photos website.
   */
  function webPathFor(request: IncomingMessage, pathname: string): string {
    if (pathname !== "/" && pathname !== "/index.html") {
      return pathname;
    }
    const host = (request.headers.host ?? "").toLowerCase().replace(/:[0-9]+$/, "");
    if (host.startsWith("dashboard.")) {
      return "/dashboard";
    }
    return HOME_PAGE_HOSTS.has(host) ? "/home" : pathname;
  }

  /** Sends one of the website's files, or a 404 for anything that is not one of them. */
  async function sendWebFile(
    request: IncomingMessage,
    response: ServerResponse,
    pathname: string,
  ): Promise<void> {
    const name = WEB_FILES[pathname];
    if (!name) throw new RequestProblem(404, "There is nothing at that address.");
    let content: Buffer;
    try {
      content = await readFile(path.join(webDirectory, name));
    } catch {
      throw new RequestProblem(404, "The website's files are missing on the server.");
    }
    response.writeHead(200, {
      ...WEB_SECURITY_HEADERS,
      "Content-Type": WEB_TYPES[path.extname(name)] ?? "application/octet-stream",
      "Content-Length": content.length,
    });
    response.end(request.method === "HEAD" ? undefined : content);
  }

  async function logIn(request: IncomingMessage, response: ServerResponse): Promise<void> {
    if (!passwords.isSet())
      throw new RequestProblem(400, "This server has no password set, so no login is needed.");
    const address = clientAddress(request);
    const wait = limiter.waitMilliseconds(address, now());
    if (wait > 0) {
      const seconds = Math.ceil(wait / 1000);
      throw new RequestProblem(429, `Too many wrong passwords. Try again in ${seconds} seconds.`, {
        "Retry-After": String(seconds),
      });
    }
    const body = (await readJson(request)) as { password?: unknown; deviceName?: unknown } | null;
    if (typeof body?.password !== "string" || body.password === "") {
      throw new RequestProblem(400, "A password is needed to log in.");
    }
    if (!(await passwords.verify(body.password))) {
      limiter.recordFailure(address, now());
      throw new RequestProblem(401, "That password is not right.");
    }
    limiter.recordSuccess(address);
    const named =
      typeof body.deviceName === "string" ? body.deviceName.trim().slice(0, MAX_DEVICE_NAME_LENGTH) : "";
    const token = newToken();
    const session = database.createSession(fingerprintOf(token), named || "Unnamed device", now());
    sendJson(
      response,
      200,
      { token, deviceId: session.id },
      { "Set-Cookie": loginCookie(request, token, COOKIE_LIFETIME_SECONDS) },
    );
  }

  /** What a phone is told about an item: everything except where the server keeps it. */
  function describe(item: Item) {
    const { path: _path, ...visible } = item;
    return visible;
  }

  function requireItem(idText: string): Item {
    const item = database.findById(Number(idText));
    if (!item) throw new RequestProblem(404, "There is no such photo or video.");
    return item;
  }

  function thumbnailPath(item: Item): string {
    return path.join(thumbnailsDirectory, `${item.id}.jpg`);
  }

  function pageFrom(url: URL): { limit: number; offset: number } {
    const limitText = url.searchParams.get("limit");
    const offsetText = url.searchParams.get("offset");
    const limit = limitText === null ? DEFAULT_PAGE_SIZE : Number(limitText);
    const offset = offsetText === null ? 0 : Number(offsetText);
    if (!isWholeNumber(limit) || limit < 1 || limit > MAX_PAGE_SIZE || !isWholeNumber(offset)) {
      throw new RequestProblem(400, `limit must be 1 to ${MAX_PAGE_SIZE} and offset 0 or more.`);
    }
    return { limit, offset };
  }

  async function sizeOf(location: string, missingMessage: string): Promise<number> {
    try {
      return (await stat(location)).size;
    } catch {
      throw new RequestProblem(404, missingMessage);
    }
  }

  async function sendOriginal(
    request: IncomingMessage,
    response: ServerResponse,
    item: Item,
    asDownload: boolean,
  ): Promise<void> {
    if (item.deletedAt !== null)
      throw new RequestProblem(404, "This item is in the trash. Restore it to see it.");
    const location = path.join(photosDirectory, item.path);
    const size = await sizeOf(location, "The file for this item is missing on the server.");
    const range = parseRange(request.headers.range, size);
    const headers = {
      "Content-Type": item.mime,
      "Accept-Ranges": "bytes",
      "Content-Disposition":
        `${asDownload ? "attachment" : "inline"}; filename*=UTF-8''` + encodeURIComponent(item.name),
      "Cache-Control": "private, max-age=86400",
    };
    if (range === "unsatisfiable") {
      response.writeHead(416, { "Content-Range": `bytes */${size}` });
      response.end();
      return;
    }
    if (range === null) {
      response.writeHead(200, { ...headers, "Content-Length": size });
    } else {
      response.writeHead(206, {
        ...headers,
        "Content-Length": range.end - range.start + 1,
        "Content-Range": `bytes ${range.start}-${range.end}/${size}`,
      });
    }
    if (request.method === "HEAD" || size === 0) {
      response.end();
      return;
    }
    const part = range === null ? {} : { start: range.start, end: range.end };
    // A player closing the connection part-way through a video is normal, not an error.
    await pipeline(createReadStream(location, part), response).catch(() => undefined);
  }

  async function saveThumbnail(
    request: IncomingMessage,
    response: ServerResponse,
    item: Item,
  ): Promise<void> {
    const bytes = await readBody(request, MAX_THUMBNAIL_BYTES);
    const looksLikeJpeg = bytes.length > 3 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff;
    if (!looksLikeJpeg) throw new RequestProblem(400, "A thumbnail must be a JPEG image.");
    await mkdir(thumbnailsDirectory, { recursive: true });
    await writeFile(thumbnailPath(item), bytes);
    database.markThumbnail(item.id);
    sendJson(response, 200, { id: item.id, hasThumbnail: true });
  }

  /** Remembers which folder on the phone a picture came from, so the phone can group the library by folder. */
  async function saveFolder(request: IncomingMessage, response: ServerResponse, item: Item): Promise<void> {
    const body = (await readJson(request)) as { folder?: unknown } | null;
    const folder = typeof body?.folder === "string" ? body.folder.trim() : "";
    if (folder === "" || folder.length > MAX_FOLDER_LENGTH) {
      throw new RequestProblem(400, `A folder is a name of 1 to ${MAX_FOLDER_LENGTH} characters.`);
    }
    database.setFolder(item.id, folder);
    sendJson(response, 200, { id: item.id, folder });
  }

  async function sendThumbnail(response: ServerResponse, item: Item): Promise<void> {
    const location = thumbnailPath(item);
    const size = await sizeOf(location, "This item has no thumbnail yet.");
    response.writeHead(200, {
      "Content-Type": "image/jpeg",
      "Content-Length": size,
      "Cache-Control": "private, max-age=86400",
    });
    await pipeline(createReadStream(location), response).catch(() => undefined);
  }

  async function finishUpload(uploadId: string, response: ServerResponse): Promise<void> {
    const finished = await sessions.finish(uploadId);
    const existing = database.findByHash(finished.sha256);
    if (existing) {
      await sessions.discard(uploadId);
      // A picture sent again after it was deleted is wanted again: bring it back from the trash.
      await restoreFromTrash(trashFolders, existing);
      sendJson(response, 200, { id: existing.id, duplicate: true, sha256: existing.sha256 });
      return;
    }
    const relative = await moveIntoLibrary(
      finished.tempPath,
      photosDirectory,
      finished.meta.takenAt,
      finished.meta.name,
    );
    try {
      const item = database.insert({
        sha256: finished.sha256,
        name: finished.meta.name,
        mime: finished.meta.mimeType,
        size: finished.meta.size,
        takenAt: finished.meta.takenAt,
        path: relative,
        uploadedAt: now(),
      });
      await sessions.discard(uploadId);
      sendJson(response, 201, { id: item.id, duplicate: false, sha256: item.sha256 });
    } catch (error) {
      await rm(path.join(photosDirectory, relative), { force: true });
      const winner = database.findByHash(finished.sha256);
      if (!winner) throw error;
      await sessions.discard(uploadId);
      sendJson(response, 200, { id: winner.id, duplicate: true, sha256: winner.sha256 });
    }
  }

  async function route(request: IncomingMessage, response: ServerResponse): Promise<void> {
    const url = new URL(request.url ?? "/", "http://localhost");
    const method = request.method ?? "GET";
    const uploadPath = /^\/api\/uploads\/([^/]+)(\/finish)?$/.exec(url.pathname);
    const itemPath = /^\/api\/items\/(\d+)\/(file|thumbnail|folder)$/.exec(url.pathname);
    const wholeItemPath = /^\/api\/items\/(\d+)$/.exec(url.pathname);
    const restorePath = /^\/api\/trash\/(\d+)\/restore$/.exec(url.pathname);

    const loginNeeded = passwords.isSet();
    const session = sessionFor(request);
    const signedIn = !loginNeeded || session !== null;
    // The website's own files hold nothing private (the page asks for a login before showing any picture).
    const isWebFile = SAFE_METHODS.has(method) && !url.pathname.startsWith("/api/");
    const openToAnyone =
      isWebFile ||
      (method === "GET" && url.pathname === "/api/health") ||
      (method === "POST" && url.pathname === "/api/login");
    if (!signedIn && !openToAnyone) throw new RequestProblem(401, "Please log in.");
    // A browser attaches its login cookie to requests that another website makes, so a change made with the cookie
    // must come from this website itself.
    if (session && tokenFrom(request)?.viaCookie && !SAFE_METHODS.has(method)) {
      const origin = request.headers.origin;
      if (origin !== undefined && new URL(origin).host !== request.headers.host) {
        throw new RequestProblem(403, "That request came from another website.");
      }
    }

    if (isWebFile) {
      await sendWebFile(request, response, webPathFor(request, url.pathname));
    } else if (method === "GET" && url.pathname === "/api/health") {
      sendJson(response, 200, {
        ok: true,
        authRequired: loginNeeded,
        ...(signedIn ? { items: database.count() } : {}),
      });
    } else if (method === "GET" && url.pathname === "/api/trading") {
      const autopilotFolder = options.autopilotFolder ?? null;
      sendJson(response, 200, {
        ...(await readTrading(options.tradingFolder ?? null)),
        autopilot: autopilotFolder === null ? null : await readAutopilot(autopilotFolder),
        claudeUsage: autopilotFolder === null ? null : await readClaudeUsage(autopilotFolder),
        report: await readReport(options.tradingFolder ?? null),
      });
    } else if (method === "POST" && url.pathname === "/api/trading/autopilot") {
      const autopilotFolder = options.autopilotFolder ?? null;
      if (autopilotFolder === null)
        throw new RequestProblem(404, "The autopilot switch is not set up on this server.");
      const wanted = ((await readJson(request)) as { wanted?: unknown } | null)?.wanted;
      if (!isWanted(wanted)) throw new RequestProblem(400, 'Send {"wanted": "on"} or {"wanted": "off"}.');
      await requestAutopilot(autopilotFolder, wanted, now());
      sendJson(response, 200, await readAutopilot(autopilotFolder));
    } else if (method === "GET" && url.pathname === "/api/status") {
      const disk = await statfs(photosDirectory);
      sendJson(response, 200, {
        items: database.count(),
        backedUpBytes: database.totalBytes(),
        diskFreeBytes: disk.bavail * disk.bsize,
        diskTotalBytes: disk.blocks * disk.bsize,
        lastBackupAt: database.lastUploadedAt(),
        startedAt: options.startedAt ?? null,
        now: now(),
        internet:
          options.checkInternet === undefined
            ? "unchecked"
            : (await options.checkInternet())
              ? "ok"
              : "failed",
        secondCopy: options.secondCopyStatus?.() ?? NOT_CONFIGURED,
      });
    } else if (method === "POST" && url.pathname === "/api/login") {
      await logIn(request, response);
    } else if (method === "POST" && url.pathname === "/api/logout") {
      if (session) database.deleteSession(session.id);
      sendJson(response, 200, { ok: true }, { "Set-Cookie": loginCookie(request, "", 0) });
    } else if (method === "GET" && url.pathname === "/api/sessions") {
      sendJson(response, 200, {
        devices: database.listSessions().map((device) => ({ ...device, current: device.id === session?.id })),
      });
    } else if (method === "DELETE" && /^\/api\/sessions\/\d+$/.test(url.pathname)) {
      const removed = database.deleteSession(Number(url.pathname.split("/")[3]));
      if (!removed) throw new RequestProblem(404, "There is no such device.");
      sendJson(response, 200, { ok: true });
    } else if (method === "POST" && url.pathname === "/api/lookup") {
      const keys = parseKeys(await readJson(request));
      sendJson(response, 200, { backedUp: keys.map((key) => database.hasKey(key)) });
    } else if (method === "POST" && url.pathname === "/api/uploads") {
      sendJson(response, 200, await sessions.start(parseUploadMeta(await readJson(request))));
    } else if (method === "PUT" && uploadPath && !uploadPath[2]) {
      const offsetText = url.searchParams.get("offset") ?? "";
      const length = Number(request.headers["content-length"]);
      const offset = Number(offsetText);
      if (offsetText === "" || !isWholeNumber(offset) || !isWholeNumber(length)) {
        throw new RequestProblem(400, "A piece needs an offset and a Content-Length.");
      }
      const saved = await sessions.append(uploadPath[1], offset, length, request);
      sendJson(response, 200, { offset: saved });
    } else if (method === "POST" && uploadPath?.[2]) {
      await finishUpload(uploadPath[1], response);
    } else if (method === "GET" && url.pathname === "/api/items") {
      const { limit, offset } = pageFrom(url);
      sendJson(response, 200, { items: database.list(limit, offset).map(describe), total: database.count() });
    } else if ((method === "GET" || method === "HEAD") && itemPath?.[2] === "file") {
      await sendOriginal(
        request,
        response,
        requireItem(itemPath[1]),
        url.searchParams.get("download") === "1",
      );
    } else if (method === "GET" && itemPath?.[2] === "thumbnail") {
      await sendThumbnail(response, requireItem(itemPath[1]));
    } else if (method === "PUT" && itemPath?.[2] === "thumbnail") {
      await saveThumbnail(request, response, requireItem(itemPath[1]));
    } else if (method === "PUT" && itemPath?.[2] === "folder") {
      await saveFolder(request, response, requireItem(itemPath[1]));
    } else if (method === "DELETE" && wholeItemPath) {
      // Moved to the trash, not erased: it can be restored for 30 days.
      await moveToTrash(trashFolders, requireItem(wholeItemPath[1]), now());
      sendJson(response, 200, { id: Number(wholeItemPath[1]), inTrash: true });
    } else if (method === "GET" && url.pathname === "/api/organization") {
      const saved = database.organization();
      sendJson(response, 200, {
        saved: saved !== null,
        albums: saved?.albums ?? {},
        locked: saved?.locked ?? [],
      });
    } else if (method === "PUT" && url.pathname === "/api/organization") {
      database.saveOrganization(parseOrganization(await readJson(request)));
      sendJson(response, 200, { saved: true });
    } else if (url.pathname.startsWith("/api/dashboard")) {
      const answer = await dashboard(request, method, url.pathname);
      if (answer === null) throw new RequestProblem(404, "There is nothing at that address.");
      sendJson(response, answer.status, answer.body);
    } else if (method === "GET" && url.pathname === "/api/trash") {
      sendJson(response, 200, { items: database.listTrash().map(describe) });
    } else if (method === "POST" && restorePath) {
      const item = requireItem(restorePath[1]);
      if (!(await restoreFromTrash(trashFolders, item))) {
        throw new RequestProblem(
          409,
          "Something else is already in this picture's place, so it was not restored.",
        );
      }
      sendJson(response, 200, { id: item.id, inTrash: false });
    } else {
      throw new RequestProblem(404, "There is nothing at that address.");
    }
  }

  return (request, response) => {
    route(request, response).catch((error: unknown) => {
      const problem = error instanceof RequestProblem || error instanceof UploadProblem ? error : null;
      const status = problem?.status ?? 500;
      if (!problem) console.error(error);
      if (response.headersSent) {
        response.destroy();
        return;
      }
      // Read and discard whatever the phone is still sending, so it receives this answer instead of a dropped connection.
      request.resume();
      const offset = error instanceof UploadProblem ? error.offset : undefined;
      const headers = error instanceof RequestProblem ? error.headers : {};
      sendJson(
        response,
        status,
        {
          error: problem?.message ?? "The server hit a problem.",
          ...(offset === undefined ? {} : { offset }),
        },
        headers,
      );
    });
  };
}
