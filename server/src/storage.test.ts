import assert from "node:assert/strict";
import path from "node:path";
import { describe, it } from "node:test";
import { folderFor, safeFileName } from "./storage.ts";

describe("safeFileName", () => {
  it("keeps an ordinary photo name", () => {
    assert.equal(safeFileName("IMG_20261023_153000.jpg"), "IMG_20261023_153000.jpg");
  });

  it("drops any folder part so a name can never escape the photos folder", () => {
    assert.equal(safeFileName("../../Windows/evil.jpg"), "evil.jpg");
    assert.equal(safeFileName("C:\\Users\\Alex\\pic.jpg"), "pic.jpg");
  });

  it("replaces characters Windows refuses and never returns an empty name", () => {
    assert.equal(safeFileName('a<b>c:d"e|f?g*.jpg'), "a_b_c_d_e_f_g_.jpg");
    assert.equal(safeFileName(""), "unnamed");
    assert.equal(safeFileName(".."), "unnamed");
    assert.equal(safeFileName("..."), "unnamed");
  });
});

describe("folderFor", () => {
  it("uses the year and two-digit month a photo was taken", () => {
    assert.equal(folderFor(Date.UTC(2026, 9, 23, 12)), path.join("2026", "10"));
    assert.equal(folderFor(Date.UTC(2019, 0, 5)), path.join("2019", "01"));
  });
});
