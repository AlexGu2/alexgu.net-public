import assert from "node:assert/strict";
import { existsSync, readdirSync } from "node:fs";
import { createServer } from "node:http";
import type { AddressInfo } from "node:net";
import path from "node:path";
import { createApp, type AppOptions } from "./app.ts";
import { PasswordStore } from "./auth.ts";
import { DashboardStore } from "./dashboardStore.ts";
import { ItemDatabase } from "./database.ts";

export const OCTOBER_2026 = Date.UTC(2026, 9, 23, 12);

export interface Running {
  base: string;
  database: ItemDatabase;
  passwords: PasswordStore;
  stop: () => Promise<void>;
}

/** Starts a real server on a free port. `extra` replaces parts of it, for example the clock. */
export async function startServer(root: string, extra: Partial<AppOptions> = {}): Promise<Running> {
  const database = new ItemDatabase(path.join(root, "test.db"));
  const dashboard = new DashboardStore(path.join(root, "dashboard.db"));
  const passwords = new PasswordStore(path.join(root, "auth.json"), { N: 2 ** 10, r: 8, p: 1 });
  const server = createServer(
    createApp({
      database,
      photosDirectory: path.join(root, "photos"),
      tempDirectory: path.join(root, "incoming"),
      thumbnailsDirectory: path.join(root, "thumbnails"),
      trashDirectory: path.join(root, "trash"),
      webDirectory: path.join(import.meta.dirname, "..", "web"),
      passwords,
      dashboard,
      ...extra,
    }),
  );
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const { port } = server.address() as AddressInfo;
  return {
    base: `http://127.0.0.1:${port}`,
    database,
    passwords,
    stop: async () => {
      await new Promise<void>((resolve) => server.close(() => resolve()));
      database.close();
      dashboard.close();
    },
  };
}

export interface Meta {
  name: string;
  size: number;
  takenAt: number;
  mimeType: string;
}

export function metaFor(name: string, content: Buffer, takenAt = OCTOBER_2026): Meta {
  return { name, size: content.length, takenAt, mimeType: "image/jpeg" };
}

export async function startUpload(
  running: Running,
  meta: Meta,
): Promise<{ uploadId: string; offset: number }> {
  const response = await fetch(`${running.base}/api/uploads`, { method: "POST", body: JSON.stringify(meta) });
  assert.equal(response.status, 200);
  return (await response.json()) as { uploadId: string; offset: number };
}

export function sendPiece(
  running: Running,
  uploadId: string,
  offset: number,
  piece: Buffer,
): Promise<Response> {
  return fetch(`${running.base}/api/uploads/${uploadId}?offset=${offset}`, {
    method: "PUT",
    body: new Uint8Array(piece),
  });
}

export function finish(running: Running, uploadId: string): Promise<Response> {
  return fetch(`${running.base}/api/uploads/${uploadId}/finish`, { method: "POST" });
}

/** Does what the phone does: start, send the pieces from wherever the server says, finish. */
export async function uploadInPieces(
  running: Running,
  name: string,
  content: Buffer,
  pieceSize = 4,
  takenAt = OCTOBER_2026,
): Promise<Response> {
  const { uploadId, offset } = await startUpload(running, metaFor(name, content, takenAt));
  for (let position = offset; position < content.length; position += pieceSize) {
    const reply = await sendPiece(
      running,
      uploadId,
      position,
      content.subarray(position, position + pieceSize),
    );
    assert.equal(reply.status, 200);
  }
  return finish(running, uploadId);
}

export async function lookup(
  running: Running,
  files: { name: string; size: number; takenAt: number }[],
): Promise<{ backedUp: boolean[] }> {
  const response = await fetch(`${running.base}/api/lookup`, { method: "POST", body: JSON.stringify(files) });
  return (await response.json()) as { backedUp: boolean[] };
}

export function filesUnder(directory: string): string[] {
  if (!existsSync(directory)) return [];
  return readdirSync(directory, { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => path.join(entry.parentPath, entry.name));
}
