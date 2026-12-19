import { DatabaseSync } from "node:sqlite";

export interface Item {
  id: number;
  sha256: string;
  name: string;
  mime: string;
  size: number;
  takenAt: number;
  path: string;
  uploadedAt: number;
  hasThumbnail: boolean;
  /** When it was moved to the trash, or null while it is in the library. */
  deletedAt: number | null;
  /** The folder it was in on the phone (for example "DCIM/Camera/"), once the phone has said, or null. */
  folder: string | null;
}

/** What a phone knows about a photo or video before deciding whether it needs backing up. */
export interface ItemKey {
  name: string;
  size: number;
  takenAt: number;
}

/** One phone (or other device) that has logged in. */
export interface Session {
  id: number;
  deviceName: string;
  createdAt: number;
  lastUsedAt: number;
}

/** The albums made by hand and the hidden (Locked) pictures, each picture named by "name, size and date" joined by tabs. */
export interface Organization {
  albums: Record<string, string[]>;
  locked: string[];
}

export type NewItem = Omit<Item, "id" | "hasThumbnail" | "deletedAt" | "folder">;

interface ItemRow {
  id: number;
  sha256: string;
  name: string;
  mime: string;
  size: number;
  taken_at: number;
  path: string;
  uploaded_at: number;
  has_thumbnail: number;
  deleted_at: number | null;
  folder: string | null;
}

interface SessionRow {
  id: number;
  device_name: string;
  created_at: number;
  last_used_at: number;
}

function toSession(row: SessionRow): Session {
  return {
    id: row.id,
    deviceName: row.device_name,
    createdAt: row.created_at,
    lastUsedAt: row.last_used_at,
  };
}

function toItem(row: ItemRow): Item {
  return {
    id: row.id,
    sha256: row.sha256,
    name: row.name,
    mime: row.mime,
    size: row.size,
    takenAt: row.taken_at,
    path: row.path,
    uploadedAt: row.uploaded_at,
    hasThumbnail: row.has_thumbnail === 1,
    deletedAt: row.deleted_at ?? null,
    folder: row.folder ?? null,
  };
}

export class ItemDatabase {
  private readonly db: DatabaseSync;

  constructor(location: string) {
    this.db = new DatabaseSync(location);
    this.db.exec(`
      CREATE TABLE IF NOT EXISTS items (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        sha256 TEXT NOT NULL UNIQUE,
        name TEXT NOT NULL,
        mime TEXT NOT NULL,
        size INTEGER NOT NULL,
        taken_at INTEGER NOT NULL,
        path TEXT NOT NULL,
        uploaded_at INTEGER NOT NULL
      );
      CREATE INDEX IF NOT EXISTS items_key ON items (name, size, taken_at);
      CREATE TABLE IF NOT EXISTS sessions (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        token_hash TEXT NOT NULL UNIQUE,
        device_name TEXT NOT NULL,
        created_at INTEGER NOT NULL,
        last_used_at INTEGER NOT NULL
      );
      CREATE TABLE IF NOT EXISTS organization (
        id INTEGER PRIMARY KEY CHECK (id = 1),
        body TEXT NOT NULL
      );
    `);
    this.addColumnIfMissing("has_thumbnail", "INTEGER NOT NULL DEFAULT 0");
    this.addColumnIfMissing("deleted_at", "INTEGER");
    this.addColumnIfMissing("folder", "TEXT");
  }

  /** Lets a database created by an older version of the server gain a new column without losing anything. */
  private addColumnIfMissing(column: string, definition: string): void {
    const columns = this.db.prepare("PRAGMA table_info(items)").all() as unknown as { name: string }[];
    if (!columns.some((existing) => existing.name === column)) {
      this.db.exec(`ALTER TABLE items ADD COLUMN ${column} ${definition}`);
    }
  }

  insert(item: NewItem): Item {
    const result = this.db
      .prepare(
        `INSERT INTO items (sha256, name, mime, size, taken_at, path, uploaded_at)
         VALUES (?, ?, ?, ?, ?, ?, ?)`,
      )
      .run(item.sha256, item.name, item.mime, item.size, item.takenAt, item.path, item.uploadedAt);
    return {
      ...item,
      id: Number(result.lastInsertRowid),
      hasThumbnail: false,
      deletedAt: null,
      folder: null,
    };
  }

  findByHash(sha256: string): Item | null {
    const row = this.db.prepare("SELECT * FROM items WHERE sha256 = ?").get(sha256) as ItemRow | undefined;
    return row ? toItem(row) : null;
  }

  hasKey(key: ItemKey): boolean {
    const row = this.db
      .prepare(
        "SELECT 1 AS found FROM items WHERE name = ? AND size = ? AND taken_at = ? AND deleted_at IS NULL LIMIT 1",
      )
      .get(key.name, key.size, key.takenAt);
    return row !== undefined;
  }

  findById(id: number): Item | null {
    const row = this.db.prepare("SELECT * FROM items WHERE id = ?").get(id) as ItemRow | undefined;
    return row ? toItem(row) : null;
  }

  /** One page of items in the library (not the trash), newest first. */
  list(limit: number, offset: number): Item[] {
    const rows = this.db
      .prepare(
        "SELECT * FROM items WHERE deleted_at IS NULL ORDER BY taken_at DESC, id DESC LIMIT ? OFFSET ?",
      )
      .all(limit, offset) as unknown as ItemRow[];
    return rows.map(toItem);
  }

  /** Everything in the trash, most recently deleted first. */
  listTrash(): Item[] {
    const rows = this.db
      .prepare("SELECT * FROM items WHERE deleted_at IS NOT NULL ORDER BY deleted_at DESC, id DESC")
      .all() as unknown as ItemRow[];
    return rows.map(toItem);
  }

  /** Items that have been in the trash since before [cutoff]. */
  trashedBefore(cutoff: number): Item[] {
    const rows = this.db
      .prepare("SELECT * FROM items WHERE deleted_at IS NOT NULL AND deleted_at < ?")
      .all(cutoff) as unknown as ItemRow[];
    return rows.map(toItem);
  }

  markTrashed(id: number, when: number): void {
    this.db.prepare("UPDATE items SET deleted_at = ? WHERE id = ?").run(when, id);
  }

  markRestored(id: number): void {
    this.db.prepare("UPDATE items SET deleted_at = NULL WHERE id = ?").run(id);
  }

  /** Forgets an item for good; its files must be removed separately. */
  remove(id: number): void {
    this.db.prepare("DELETE FROM items WHERE id = ?").run(id);
  }

  setFolder(id: number, folder: string): void {
    this.db.prepare("UPDATE items SET folder = ? WHERE id = ?").run(folder, id);
  }

  markThumbnail(id: number): void {
    this.db.prepare("UPDATE items SET has_thumbnail = 1 WHERE id = ?").run(id);
  }

  count(): number {
    const row = this.db.prepare("SELECT COUNT(*) AS total FROM items WHERE deleted_at IS NULL").get() as {
      total: number;
    };
    return row.total;
  }

  /** Remembers a logged-in device by the fingerprint of its token; the token itself is never stored. */
  createSession(tokenHash: string, deviceName: string, now: number): Session {
    const result = this.db
      .prepare("INSERT INTO sessions (token_hash, device_name, created_at, last_used_at) VALUES (?, ?, ?, ?)")
      .run(tokenHash, deviceName, now, now);
    return { id: Number(result.lastInsertRowid), deviceName, createdAt: now, lastUsedAt: now };
  }

  findSession(tokenHash: string): Session | null {
    const row = this.db.prepare("SELECT * FROM sessions WHERE token_hash = ?").get(tokenHash) as
      SessionRow | undefined;
    return row ? toSession(row) : null;
  }

  touchSession(id: number, now: number): void {
    this.db.prepare("UPDATE sessions SET last_used_at = ? WHERE id = ?").run(now, id);
  }

  listSessions(): Session[] {
    const rows = this.db.prepare("SELECT * FROM sessions ORDER BY id").all() as unknown as SessionRow[];
    return rows.map(toSession);
  }

  /** Returns false if there was no such device. */
  deleteSession(id: number): boolean {
    return Number(this.db.prepare("DELETE FROM sessions WHERE id = ?").run(id).changes) > 0;
  }

  /** When the newest picture still in the library was backed up, or null when there are none. */
  lastUploadedAt(): number | null {
    const row = this.db
      .prepare("SELECT MAX(uploaded_at) AS latest FROM items WHERE deleted_at IS NULL")
      .get() as {
      latest: number | null;
    };
    return row.latest;
  }

  /** The combined size of everything backed up, in bytes. */
  totalBytes(): number {
    const row = this.db
      .prepare("SELECT COALESCE(SUM(size), 0) AS total FROM items WHERE deleted_at IS NULL")
      .get() as { total: number };
    return row.total;
  }

  /** The saved albums and Locked list, or null if no device has saved any yet. */
  organization(): Organization | null {
    const row = this.db.prepare("SELECT body FROM organization WHERE id = 1").get() as
      { body: string } | undefined;
    return row ? (JSON.parse(row.body) as Organization) : null;
  }

  saveOrganization(organization: Organization): void {
    this.db
      .prepare(
        "INSERT INTO organization (id, body) VALUES (1, ?) ON CONFLICT (id) DO UPDATE SET body = excluded.body",
      )
      .run(JSON.stringify(organization));
  }

  /** Writes a consistent copy of the whole database to [file], which must not exist yet. */
  snapshotTo(file: string): void {
    this.db.prepare("VACUUM INTO ?").run(file);
  }

  close(): void {
    this.db.close();
  }
}
