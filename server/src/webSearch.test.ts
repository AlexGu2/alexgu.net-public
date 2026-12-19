import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import path from "node:path";
import { describe, it } from "node:test";
import vm from "node:vm";

interface Item {
  id: number;
  name: string;
  mime: string;
  size: number;
  takenAt: number;
  folder: string | null;
}

interface Search {
  favoriteKey(item: Item): string;
  filter(
    items: Item[],
    query: string,
    favoritesOnly: boolean,
    favorites: Set<string>,
    zone: string,
    locale: string,
  ): Item[];
}

function loadSearch(): Search {
  const source = readFileSync(path.join(import.meta.dirname, "..", "web", "search.js"), "utf8");
  const context = vm.createContext({ Intl, Set });
  vm.runInContext(`${source}\nglobalThis.search = LibrarySearch;`, context);
  return (context as { search: Search }).search;
}

const search = loadSearch();

function item(id: number, name: string, year: number, month: number, extra: Partial<Item> = {}): Item {
  return {
    id,
    name,
    mime: "image/jpeg",
    size: 1,
    takenAt: Date.UTC(year, month - 1, 10, 12),
    folder: null,
    ...extra,
  };
}

const juneBeach = item(1, "IMG_1.jpg", 2024, 6, { folder: "DCIM/Camera/" });
const juneVideo = item(2, "clip.mp4", 2024, 6, { mime: "video/mp4", folder: "DCIM/Camera/" });
const decemberSnow = item(3, "snow.jpg", 2023, 12, { folder: "Pictures/Screenshots/" });
const all = [juneBeach, juneVideo, decemberSnow];

const ids = (query: string, favoritesOnly = false, favorites = new Set<string>()) =>
  search.filter(all, query, favoritesOnly, favorites, "UTC", "en").map((entry) => entry.id);

describe("searching the website's library", () => {
  it("keeps everything for an empty or blank search", () => {
    assert.deepEqual(ids(""), [1, 2, 3]);
    assert.deepEqual(ids("   "), [1, 2, 3]);
  });

  it("finds a year, and a month by its full or short name", () => {
    assert.deepEqual(ids("2024"), [1, 2]);
    assert.deepEqual(ids("june"), [1, 2]);
    assert.deepEqual(ids("Jun"), [1, 2]);
    assert.deepEqual(ids("DEC"), [3]);
  });

  it("narrows down when month and year are typed together", () => {
    assert.deepEqual(ids("June 2024"), [1, 2]);
    assert.deepEqual(ids("June 2023"), []);
  });

  it("understands video and photo", () => {
    assert.deepEqual(ids("videos"), [2]);
    assert.deepEqual(ids("photos"), [1, 3]);
    assert.deepEqual(ids("june video"), [2]);
  });

  it("matches folder names and file names", () => {
    assert.deepEqual(ids("screenshots"), [3]);
    assert.deepEqual(ids("camera"), [1, 2]);
    assert.deepEqual(ids("img_1"), [1]);
  });

  it("gives nothing for a word that matches nothing", () => {
    assert.deepEqual(ids("zebra"), []);
  });

  it("tells pictures apart the same way as the Android app", () => {
    assert.equal(search.favoriteKey(juneBeach), `IMG_1.jpg\t1\t${juneBeach.takenAt}`);
  });

  it("shows only favorites when asked, alone or with a search", () => {
    const hearts = new Set([search.favoriteKey(decemberSnow), search.favoriteKey(juneBeach)]);
    assert.deepEqual(ids("", true, hearts), [1, 3]);
    assert.deepEqual(ids("2024", true, hearts), [1]);
    assert.deepEqual(ids("", true), []);
  });

  it("finds favorites by the word favorite", () => {
    const hearts = new Set([search.favoriteKey(decemberSnow)]);
    assert.deepEqual(ids("favorite", false, hearts), [3]);
  });
});
