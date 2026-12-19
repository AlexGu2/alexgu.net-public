import { mkdir, rename, rm, stat } from "node:fs/promises";
import path from "node:path";
import type { Item, ItemDatabase } from "./database.ts";

/** Deleted pictures wait this long in the trash before they are erased for good. */
export const TRASH_KEEP_MILLISECONDS = 30 * 24 * 60 * 60 * 1000;

export interface TrashFolders {
  database: ItemDatabase;
  photosDirectory: string;
  trashDirectory: string;
  thumbnailsDirectory: string;
}

/** Where an item's file waits while it is in the trash. The id keeps two files with the same name apart. */
export function trashPathOf(trashDirectory: string, item: Item): string {
  return path.join(trashDirectory, `${item.id}-${path.basename(item.path)}`);
}

async function exists(location: string): Promise<boolean> {
  try {
    await stat(location);
    return true;
  } catch {
    return false;
  }
}

/** Moves an item's file out of the library into the trash and hides the item. Does nothing if it is already there. */
export async function moveToTrash(folders: TrashFolders, item: Item, now: number): Promise<void> {
  if (item.deletedAt !== null) return;
  const from = path.join(folders.photosDirectory, item.path);
  if (await exists(from)) {
    await mkdir(folders.trashDirectory, { recursive: true });
    await rename(from, trashPathOf(folders.trashDirectory, item));
  }
  folders.database.markTrashed(item.id, now);
}

/** Puts a trashed item's file back where it was and shows the item again. Returns false if something is in the way. */
export async function restoreFromTrash(folders: TrashFolders, item: Item): Promise<boolean> {
  if (item.deletedAt === null) return true;
  const from = trashPathOf(folders.trashDirectory, item);
  const to = path.join(folders.photosDirectory, item.path);
  if (await exists(from)) {
    if (await exists(to)) return false;
    await mkdir(path.dirname(to), { recursive: true });
    await rename(from, to);
  }
  folders.database.markRestored(item.id);
  return true;
}

/** Erases what has been in the trash longer than [TRASH_KEEP_MILLISECONDS]. Returns how many items went. */
export async function purgeExpiredTrash(folders: TrashFolders, now: number): Promise<number> {
  const expired = folders.database.trashedBefore(now - TRASH_KEEP_MILLISECONDS);
  for (const item of expired) {
    await rm(trashPathOf(folders.trashDirectory, item), { force: true });
    await rm(path.join(folders.thumbnailsDirectory, `${item.id}.jpg`), { force: true });
    folders.database.remove(item.id);
  }
  return expired.length;
}
