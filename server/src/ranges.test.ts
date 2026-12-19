import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { parseRange } from "./ranges.ts";

describe("parseRange", () => {
  it("sends everything when there is no Range header", () => {
    assert.equal(parseRange(undefined, 1000), null);
  });

  it("reads a start and an end, counting both bytes", () => {
    assert.deepEqual(parseRange("bytes=0-99", 1000), { start: 0, end: 99 });
    assert.deepEqual(parseRange("bytes=500-500", 1000), { start: 500, end: 500 });
  });

  it("reads an open end as 'to the end of the file'", () => {
    assert.deepEqual(parseRange("bytes=900-", 1000), { start: 900, end: 999 });
  });

  it("reads a negative start as 'the last N bytes'", () => {
    assert.deepEqual(parseRange("bytes=-100", 1000), { start: 900, end: 999 });
    assert.deepEqual(parseRange("bytes=-5000", 1000), { start: 0, end: 999 });
  });

  it("stops at the end of the file when asked for more than there is", () => {
    assert.deepEqual(parseRange("bytes=900-5000", 1000), { start: 900, end: 999 });
  });

  it("says unsatisfiable when the range starts past the end", () => {
    assert.equal(parseRange("bytes=1000-", 1000), "unsatisfiable");
    assert.equal(parseRange("bytes=2000-3000", 1000), "unsatisfiable");
    assert.equal(parseRange("bytes=-0", 1000), "unsatisfiable");
    assert.equal(parseRange("bytes=0-10", 0), "unsatisfiable");
  });

  it("ignores ranges it does not understand, which means sending the whole file", () => {
    assert.equal(parseRange("bytes=0-10,20-30", 1000), null);
    assert.equal(parseRange("items=0-10", 1000), null);
    assert.equal(parseRange("bytes=-", 1000), null);
    assert.equal(parseRange("bytes=50-10", 1000), null);
    assert.equal(parseRange("garbage", 1000), null);
  });
});
