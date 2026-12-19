import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { ChessProblem, fetchChessRatings, isValidChessUsername, parseChessStats } from "./chess.ts";

/** Trimmed from what chess.com's public stats address really sends. */
const STATS = {
  chess_daily: { last: { rating: 800, date: 1, rd: 50 }, best: { rating: 850, date: 2 } },
  chess_rapid: {
    last: { rating: 712, date: 1, rd: 40 },
    best: { rating: 745, date: 2, game: "https://www.chess.com/game/live/1" },
    record: { win: 10, loss: 8, draw: 1 },
  },
  chess_blitz: { last: { rating: 655, date: 1, rd: 60 } },
  tactics: { highest: { rating: 1500, date: 3 } },
};

describe("chess.com ratings", () => {
  it("reads the current and best rating for each kind of game the player has played", () => {
    assert.deepEqual(parseChessStats(STATS), {
      rapid: { rating: 712, best: 745 },
      blitz: { rating: 655, best: null },
      daily: { rating: 800, best: 850 },
    });
  });

  it("leaves out kinds of games the player never played, and ignores other things in the answer", () => {
    assert.deepEqual(parseChessStats({ chess_bullet: {}, puzzle_rush: { best: { score: 20 } } }), {});
  });

  it("refuses an answer that is not what chess.com sends", () => {
    assert.throws(() => parseChessStats("nonsense"), ChessProblem);
    assert.throws(() => parseChessStats(null), ChessProblem);
  });

  it("only accepts names chess.com allows, so nothing odd is put into the address", () => {
    for (const good of ["abc", "Some_Player-9", "a".repeat(25)])
      assert.equal(isValidChessUsername(good), true);
    for (const bad of ["", "ab", "a".repeat(26), "a b", "a/b", "a?b=c", "../x", "a.b"]) {
      assert.equal(isValidChessUsername(bad), false, bad);
    }
  });

  it("asks chess.com for the lower-case name and returns the ratings", async () => {
    const asked: string[] = [];
    const fake = (async (address: string) => {
      asked.push(address);
      return new Response(JSON.stringify(STATS), { status: 200 });
    }) as unknown as typeof fetch;
    const ratings = await fetchChessRatings("Some_Player", fake);
    assert.deepEqual(asked, ["https://api.chess.com/pub/player/some_player/stats"]);
    assert.equal(ratings.rapid?.rating, 712);
  });

  it("says plainly when there is no such player", async () => {
    const fake = (async () => new Response("{}", { status: 404 })) as unknown as typeof fetch;
    await assert.rejects(fetchChessRatings("nobody_here", fake), /no chess\.com player/i);
  });

  it("says plainly when chess.com cannot be reached", async () => {
    const fake = (async () => {
      throw new Error("offline");
    }) as unknown as typeof fetch;
    await assert.rejects(fetchChessRatings("some_player", fake), /could not reach chess\.com/i);
  });
});
