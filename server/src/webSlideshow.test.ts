import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import path from "node:path";
import { describe, it } from "node:test";
import vm from "node:vm";

interface Show {
  nextPage(current: number, isVideo: boolean[]): number | null;
}

function loadShow(): Show {
  const source = readFileSync(path.join(import.meta.dirname, "..", "web", "slideshow.js"), "utf8");
  const context = vm.createContext({});
  vm.runInContext(`${source}\nglobalThis.show = Slideshow;`, context);
  return (context as { show: Show }).show;
}

const show = loadShow();

describe("the website's slideshow", () => {
  it("goes to the next photo and wraps round after the last", () => {
    assert.equal(show.nextPage(0, [false, false, false]), 1);
    assert.equal(show.nextPage(2, [false, false, false]), 0);
  });

  it("skips videos", () => {
    assert.equal(show.nextPage(0, [false, true, true, false]), 3);
    assert.equal(show.nextPage(3, [false, true, true, false]), 0);
  });

  it("starting on a video still finds the next photo", () => {
    assert.equal(show.nextPage(0, [true, false]), 1);
  });

  it("has nowhere to go with one photo, only videos, or nothing", () => {
    assert.equal(show.nextPage(0, [false]), null);
    assert.equal(show.nextPage(1, [true, false, true]), null);
    assert.equal(show.nextPage(0, [true, true]), null);
    assert.equal(show.nextPage(0, []), null);
  });
});
