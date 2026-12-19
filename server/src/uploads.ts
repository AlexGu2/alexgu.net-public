import { createHash, type Hash } from "node:crypto";
import { createReadStream, createWriteStream } from "node:fs";
import { appendFile, mkdir, readFile, readdir, rm, stat, writeFile } from "node:fs/promises";
import path from "node:path";
import { Transform, type Readable } from "node:stream";
import { pipeline } from "node:stream/promises";

/** What the phone says about a file before sending it. */
export interface UploadMeta {
  name: string;
  size: number;
  takenAt: number;
  mimeType: string;
}

export interface UploadStatus {
  uploadId: string;
  offset: number;
  size: number;
}

export interface FinishedUpload {
  meta: UploadMeta;
  tempPath: string;
  sha256: string;
}

/** A refusal the web layer turns into an error reply; `offset` tells the phone where to continue. */
export class UploadProblem extends Error {
  readonly status: number;
  readonly offset?: number;

  constructor(status: number, message: string, offset?: number) {
    super(message);
    this.status = status;
    this.offset = offset;
  }
}

/**
 * Files arrive in pieces and are kept in a temporary folder until every byte is there. Each upload has an id
 * made from the file's name, size and date, so asking again after a dropped connection (or a server restart)
 * finds the same half-finished upload and says how much is already safe.
 */
export class UploadSessions {
  private readonly directory: string;
  private readonly busy = new Set<string>();
  /**
   * Fingerprints worked out while the pieces arrive, so finishing a big video does not have to read it all again.
   * Only kept while every piece came in order in this run of the server; otherwise `finish` reads the file instead.
   */
  private readonly fingerprints = new Map<string, { hash: Hash; bytes: number }>();

  constructor(tempDirectory: string) {
    this.directory = tempDirectory;
  }

  static idFor(meta: UploadMeta): string {
    return createHash("sha256")
      .update(`${meta.name}\n${meta.size}\n${meta.takenAt}`)
      .digest("hex")
      .slice(0, 32);
  }

  private partPath(id: string): string {
    return path.join(this.directory, `${id}.part`);
  }

  private metaPath(id: string): string {
    return path.join(this.directory, `${id}.json`);
  }

  private async savedBytes(id: string): Promise<number> {
    try {
      return (await stat(this.partPath(id))).size;
    } catch {
      return 0;
    }
  }

  private async loadMeta(id: string): Promise<UploadMeta> {
    if (!/^[0-9a-f]{32}$/.test(id)) throw new UploadProblem(404, "There is no such upload.");
    try {
      return JSON.parse(await readFile(this.metaPath(id), "utf8")) as UploadMeta;
    } catch {
      throw new UploadProblem(404, "There is no such upload. Start it again.");
    }
  }

  async start(meta: UploadMeta): Promise<UploadStatus> {
    await mkdir(this.directory, { recursive: true });
    const uploadId = UploadSessions.idFor(meta);
    await writeFile(this.metaPath(uploadId), JSON.stringify(meta));
    // An empty file never receives a piece, so make sure its temporary file exists.
    await appendFile(this.partPath(uploadId), "");
    return { uploadId, offset: await this.savedBytes(uploadId), size: meta.size };
  }

  /** Adds one piece at the position the phone expects, or says where the upload really is. */
  async append(id: string, offset: number, pieceLength: number, piece: Readable): Promise<number> {
    const meta = await this.loadMeta(id);
    if (this.busy.has(id)) throw new UploadProblem(409, "That upload is already receiving data.");
    this.busy.add(id);
    try {
      const saved = await this.savedBytes(id);
      if (offset !== saved)
        throw new UploadProblem(409, `The server has ${saved} bytes, not ${offset}.`, saved);
      if (offset + pieceLength > meta.size)
        throw new UploadProblem(400, "That piece goes past the end of the file.", saved);
      const running = this.fingerprintAt(id, offset);
      const fingerprinter = new Transform({
        transform(chunk: Buffer, _encoding, done) {
          running?.hash.update(chunk);
          if (running) running.bytes += chunk.length;
          done(null, chunk);
        },
      });
      try {
        await pipeline(piece, fingerprinter, createWriteStream(this.partPath(id), { flags: "a" }));
      } catch {
        this.fingerprints.delete(id);
        throw new UploadProblem(400, "The upload was interrupted.", await this.savedBytes(id));
      }
      const savedNow = await this.savedBytes(id);
      if (running?.bytes !== savedNow) this.fingerprints.delete(id);
      return savedNow;
    } finally {
      this.busy.delete(id);
    }
  }

  /** Checks that every byte arrived and fingerprints the file. The caller moves or discards the temporary file. */
  async finish(id: string): Promise<FinishedUpload> {
    const meta = await this.loadMeta(id);
    const saved = await this.savedBytes(id);
    if (saved !== meta.size) {
      throw new UploadProblem(400, `Only ${saved} of ${meta.size} bytes have arrived.`, saved);
    }
    const running = this.fingerprints.get(id);
    this.fingerprints.delete(id);
    if (running?.bytes === meta.size) {
      return { meta, tempPath: this.partPath(id), sha256: running.hash.digest("hex") };
    }
    const hash = createHash("sha256");
    await pipeline(createReadStream(this.partPath(id)), async (chunks) => {
      for await (const chunk of chunks) hash.update(chunk as Buffer);
    });
    return { meta, tempPath: this.partPath(id), sha256: hash.digest("hex") };
  }

  /** The running fingerprint to add a piece starting at [offset] to: a new one at the start, the same one if in order, else none. */
  private fingerprintAt(id: string, offset: number): { hash: Hash; bytes: number } | undefined {
    if (offset === 0) {
      const fresh = { hash: createHash("sha256"), bytes: 0 };
      this.fingerprints.set(id, fresh);
      return fresh;
    }
    const existing = this.fingerprints.get(id);
    if (existing?.bytes === offset) return existing;
    this.fingerprints.delete(id);
    return undefined;
  }

  /** Removes the bookkeeping for an upload that is now saved or was a duplicate (and the partial file, if still there). */
  async discard(id: string): Promise<void> {
    this.fingerprints.delete(id);
    await rm(this.partPath(id), { force: true });
    await rm(this.metaPath(id), { force: true });
  }

  /** Removes files of uploads nobody has continued for a long time, so abandoned partial files don't pile up. */
  async removeStale(maxAgeMilliseconds: number, now: number): Promise<number> {
    let removed = 0;
    let names: string[];
    try {
      names = await readdir(this.directory);
    } catch {
      return 0;
    }
    for (const name of names) {
      const location = path.join(this.directory, name);
      const age = now - (await stat(location)).mtimeMs;
      if (age > maxAgeMilliseconds) {
        await rm(location, { force: true });
        removed++;
      }
    }
    // Dropping fingerprints is always safe: an upload that is continued later just gets read once at the end.
    if (removed > 0) this.fingerprints.clear();
    return removed;
  }
}
