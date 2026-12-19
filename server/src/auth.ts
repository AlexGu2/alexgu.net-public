import { createHash, randomBytes, scrypt, timingSafeEqual, type BinaryLike } from "node:crypto";
import { existsSync } from "node:fs";
import { mkdir, readFile, writeFile } from "node:fs/promises";
import path from "node:path";

export const MINIMUM_PASSWORD_LENGTH = 8;

export interface ScryptCost {
  N: number;
  r: number;
  p: number;
}

/** Slow on purpose: each guess costs about a tenth of a second, which makes guessing a password impractical. */
const DEFAULT_COST: ScryptCost = { N: 2 ** 15, r: 8, p: 1 };
const KEY_BYTES = 64;
const SALT_BYTES = 16;

interface StoredPassword {
  version: 1;
  salt: string;
  hash: string;
  N: number;
  r: number;
  p: number;
}

function derive(password: BinaryLike, salt: Buffer, cost: ScryptCost): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    scrypt(password, salt, KEY_BYTES, { ...cost, maxmem: 256 * cost.N * cost.r }, (error, key) => {
      if (error) reject(error);
      else resolve(key);
    });
  });
}

/** The server's one password, kept in a file as a salted hash, never as the password itself. */
export class PasswordStore {
  private readonly file: string;
  private readonly cost: ScryptCost;

  constructor(file: string, cost: ScryptCost = DEFAULT_COST) {
    this.file = file;
    this.cost = cost;
  }

  /** Checked on every request, so setting a password takes effect without restarting the server. */
  isSet(): boolean {
    return existsSync(this.file);
  }

  async set(password: string): Promise<void> {
    if (password.length < MINIMUM_PASSWORD_LENGTH) {
      throw new Error(`The password must be at least ${MINIMUM_PASSWORD_LENGTH} characters.`);
    }
    const salt = randomBytes(SALT_BYTES);
    const hash = await derive(password, salt, this.cost);
    const stored: StoredPassword = {
      version: 1,
      salt: salt.toString("hex"),
      hash: hash.toString("hex"),
      ...this.cost,
    };
    await mkdir(path.dirname(this.file), { recursive: true });
    await writeFile(this.file, JSON.stringify(stored, null, 2), { mode: 0o600 });
  }

  async verify(password: string): Promise<boolean> {
    let stored: StoredPassword;
    try {
      stored = JSON.parse(await readFile(this.file, "utf8")) as StoredPassword;
    } catch {
      return false;
    }
    const expected = Buffer.from(stored.hash, "hex");
    const actual = await derive(password, Buffer.from(stored.salt, "hex"), {
      N: stored.N,
      r: stored.r,
      p: stored.p,
    });
    return expected.length === actual.length && timingSafeEqual(expected, actual);
  }
}

/** A new random login token for a phone. Only its fingerprint is kept on the server. */
export function newToken(): string {
  return randomBytes(32).toString("base64url");
}

export function fingerprintOf(token: string): string {
  return createHash("sha256").update(token).digest("hex");
}

/** Slows down password guessing: after a few wrong tries from one address, further tries are refused for a while. */
export class LoginLimiter {
  private readonly failures = new Map<string, number[]>();
  private readonly maxFailures: number;
  private readonly windowMilliseconds: number;

  constructor(maxFailures: number, windowMilliseconds: number) {
    this.maxFailures = maxFailures;
    this.windowMilliseconds = windowMilliseconds;
  }

  private recent(key: string, now: number): number[] {
    const recent = (this.failures.get(key) ?? []).filter((time) => now - time < this.windowMilliseconds);
    if (recent.length === 0) this.failures.delete(key);
    else this.failures.set(key, recent);
    return recent;
  }

  /** Milliseconds until another try is allowed, or 0 if a try is allowed now. */
  waitMilliseconds(key: string, now: number): number {
    const recent = this.recent(key, now);
    if (recent.length < this.maxFailures) return 0;
    return recent[0] + this.windowMilliseconds - now;
  }

  recordFailure(key: string, now: number): void {
    this.failures.set(key, [...this.recent(key, now), now]);
  }

  recordSuccess(key: string): void {
    this.failures.delete(key);
  }
}
