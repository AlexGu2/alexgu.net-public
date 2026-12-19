export interface ByteRange {
  start: number;
  /** Inclusive, like the HTTP Range header. */
  end: number;
}

/**
 * Reads an HTTP Range header for a file of the given size. Video players ask for parts of a file ("bytes=1000-")
 * so they can seek without downloading everything first.
 *
 * Returns `null` when the whole file should be sent (no header, or a kind of range this server ignores),
 * `"unsatisfiable"` when the range lies outside the file, or the range to send.
 */
export function parseRange(header: string | undefined, size: number): ByteRange | "unsatisfiable" | null {
  if (header === undefined) return null;
  const match = /^bytes=(\d*)-(\d*)$/.exec(header.trim());
  if (!match) return null; // Several ranges or another unit: sending the whole file is always allowed.
  const [, first, last] = match;
  if (first === "" && last === "") return null;

  if (first === "") {
    // "bytes=-500" means the last 500 bytes.
    const length = Number(last);
    if (length === 0 || size === 0) return "unsatisfiable";
    return { start: Math.max(0, size - length), end: size - 1 };
  }

  const start = Number(first);
  if (start >= size) return "unsatisfiable";
  const end = last === "" ? size - 1 : Math.min(Number(last), size - 1);
  if (end < start) return null; // Not a valid range; the standard says to ignore it.
  return { start, end };
}
