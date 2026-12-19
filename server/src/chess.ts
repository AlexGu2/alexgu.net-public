/** The current rating and the best one ever (null when chess.com does not say) for one kind of game. */
export interface ChessMode {
  rating: number;
  best: number | null;
}

export type ChessRatings = Record<string, ChessMode>;

/** Something to tell Alex in plain words: chess.com could not be reached, or has no such player. */
export class ChessProblem extends Error {}

const MODES = ["rapid", "blitz", "bullet", "daily"] as const;
const USERNAME_PATTERN = /^[A-Za-z0-9_-]{3,25}$/;
const STATS_ADDRESS = "https://api.chess.com/pub/player";
const REQUEST_TIMEOUT_MILLISECONDS = 10_000;

/** chess.com names are letters, digits, "_" and "-", so nothing else is ever put into the address. */
export function isValidChessUsername(username: string): boolean {
  return USERNAME_PATTERN.test(username);
}

function ratingIn(value: unknown): number | null {
  const rating = (value as { rating?: unknown } | null | undefined)?.rating;
  return typeof rating === "number" && Number.isFinite(rating) ? Math.round(rating) : null;
}

/** Picks the ratings out of chess.com's stats answer; kinds of game never played are left out. */
export function parseChessStats(stats: unknown): ChessRatings {
  if (typeof stats !== "object" || stats === null) {
    throw new ChessProblem("chess.com sent something unexpected.");
  }
  const ratings: ChessRatings = {};
  for (const mode of MODES) {
    const entry = (stats as Record<string, unknown>)[`chess_${mode}`] as
      { last?: unknown; best?: unknown } | undefined;
    const rating = ratingIn(entry?.last);
    if (rating !== null) ratings[mode] = { rating, best: ratingIn(entry?.best) };
  }
  return ratings;
}

export async function fetchChessRatings(
  username: string,
  fetchFrom: typeof fetch = fetch,
): Promise<ChessRatings> {
  let response: Response;
  try {
    response = await fetchFrom(`${STATS_ADDRESS}/${username.toLowerCase()}/stats`, {
      headers: { "User-Agent": "alexgu-dashboard", Accept: "application/json" },
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MILLISECONDS),
    });
  } catch {
    throw new ChessProblem("Could not reach chess.com. Try again in a moment.");
  }
  if (response.status === 404) throw new ChessProblem(`There is no chess.com player called ${username}.`);
  if (!response.ok) throw new ChessProblem(`chess.com answered with code ${response.status}.`);
  try {
    return parseChessStats(await response.json());
  } catch (error) {
    if (error instanceof ChessProblem) throw error;
    throw new ChessProblem("chess.com sent something unexpected.");
  }
}
