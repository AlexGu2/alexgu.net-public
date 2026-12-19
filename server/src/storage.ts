import { mkdir, rename, stat } from "node:fs/promises";
import path from "node:path";

/** Keeps only a plain file name: no folders, no characters Windows refuses. */
export function safeFileName(name: string): string {
  const base = name.split(/[\\/]/).pop() ?? "";
  const cleaned = base
    .replace(/[\u0000-\u001f<>:"|?*]/g, "_")
    .replace(/[. ]+$/, "")
    .trim();
  if (cleaned === "" || cleaned === "." || cleaned === "..") return "unnamed";
  return cleaned.length > 150 ? cleaned.slice(-150) : cleaned;
}

/** The year and month folder for a photo, from when it was taken (UTC). */
export function folderFor(takenAt: number): string {
  const date = new Date(takenAt);
  const year = String(date.getUTCFullYear()).padStart(4, "0");
  const month = String(date.getUTCMonth() + 1).padStart(2, "0");
  return path.join(year, month);
}

async function exists(location: string): Promise<boolean> {
  try {
    await stat(location);
    return true;
  } catch {
    return false;
  }
}

/** Moves a received file into its year/month folder, keeping both files if two share a name. */
export async function moveIntoLibrary(
  tempPath: string,
  photosDirectory: string,
  takenAt: number,
  name: string,
): Promise<string> {
  const folder = folderFor(takenAt);
  await mkdir(path.join(photosDirectory, folder), { recursive: true });
  const parsed = path.parse(safeFileName(name));
  for (let attempt = 0; ; attempt++) {
    const fileName = attempt === 0 ? parsed.base : `${parsed.name} (${attempt})${parsed.ext}`;
    const relative = path.join(folder, fileName);
    const destination = path.join(photosDirectory, relative);
    if (await exists(destination)) continue;
    await rename(tempPath, destination);
    return relative.split(path.sep).join("/");
  }
}
