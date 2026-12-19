import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import path from "node:path";
import { describe, it } from "node:test";
import vm from "node:vm";

interface Item {
  id: number;
  name: string;
  size: number;
  takenAt: number;
  folder: string | null;
}

interface Organization {
  albums: Record<string, string[]>;
  locked: string[];
}

interface Shown {
  folder: string;
  name: string;
  items: Item[];
}

interface Organize {
  FOLDER_PREFIX: string;
  LOCKED_FOLDER: string;
  empty(): Organization;
  keyOf(item: Item): string;
  cleanName(typed: string): string;
  add(organization: Organization, name: string, items: Item[]): Organization;
  remove(organization: Organization, name: string, items: Item[]): Organization;
  deleteAlbum(organization: Organization, name: string): Organization;
  lock(organization: Organization, items: Item[]): Organization;
  unlock(organization: Organization, items: Item[]): Organization;
  visible(items: Item[], organization: Organization): Item[];
  albums(items: Item[], organization: Organization): Shown[];
  lockedAlbum(items: Item[], organization: Organization): Shown | null;
  isCustom(folder: string | null): boolean;
  isLocked(folder: string | null): boolean;
  nameOf(folder: string): string;
}

function loadOrganize(): Organize {
  const source = readFileSync(path.join(import.meta.dirname, "..", "web", "organize.js"), "utf8");
  const context = vm.createContext({});
  vm.runInContext(`${source}\nglobalThis.organize = Organize;`, context);
  return (context as { organize: Organize }).organize;
}

const organize = loadOrganize();

// Results come from another JavaScript realm, so compare plain copies.
const plain = <T>(value: T): T => JSON.parse(JSON.stringify(value)) as T;

const item = (id: number, takenAt: number, folder: string | null = "DCIM/Camera/"): Item => ({
  id,
  name: `IMG_${id}.jpg`,
  size: 1000 + id,
  takenAt,
  folder,
});

const [a, b, c] = [item(1, 100), item(2, 300), item(3, 200)];

describe("albums and the Locked list on the website", () => {
  it("names a picture the same way the Android app does, so both agree on what is in an album", () => {
    assert.equal(organize.keyOf(a), "IMG_1.jpg\t1001\t100");
  });

  it("makes an album when pictures are added to a new name, and adds to it when it exists", () => {
    const first = organize.add(organize.empty(), "Trip", [a]);
    const both = organize.add(first, "Trip", [b]);
    assert.deepEqual(plain(both.albums), { Trip: [organize.keyOf(a), organize.keyOf(b)] });
  });

  it("ignores a blank name and strips control characters from a typed one", () => {
    assert.deepEqual(plain(organize.add(organize.empty(), "   ", [a])), plain(organize.empty()));
    assert.equal(organize.cleanName("  Summer\t\n2026 "), "Summer2026");
  });

  it("does not add the same picture twice", () => {
    const twice = organize.add(organize.add(organize.empty(), "Trip", [a]), "Trip", [a]);
    assert.deepEqual(plain(twice.albums), { Trip: [organize.keyOf(a)] });
  });

  it("takes pictures out of an album and deletes an album without touching the pictures", () => {
    const trip = organize.add(organize.empty(), "Trip", [a, b]);
    assert.deepEqual(plain(organize.remove(trip, "Trip", [a]).albums), { Trip: [organize.keyOf(b)] });
    assert.deepEqual(plain(organize.deleteAlbum(trip, "Trip").albums), {});
  });

  it("shows an album with its pictures newest first and leaves out pictures that are gone", () => {
    const trip = organize.add(organize.empty(), "Trip", [a, b, item(9, 50)]);
    const [album] = organize.albums([a, b, c], trip);
    assert.equal(album.folder, "mine:Trip");
    assert.equal(album.name, "Trip");
    assert.deepEqual(plain(album.items.map((shown) => shown.id)), [2, 1]);
  });

  it("does not list an album that has no pictures left, and lists the newest album first", () => {
    let organization = organize.add(organize.empty(), "Old", [a]);
    organization = organize.add(organization, "New", [b]);
    organization = organize.add(organization, "Empty", [item(9, 1)]);
    assert.deepEqual(plain(organize.albums([a, b, c], organization).map((album) => album.name)), [
      "New",
      "Old",
    ]);
  });

  it("hides locked pictures from the library and collects them in a Locked album", () => {
    const hidden = organize.lock(organize.empty(), [b]);
    assert.deepEqual(plain(organize.visible([a, b, c], hidden).map((shown) => shown.id)), [1, 3]);
    const locked = organize.lockedAlbum([a, b, c], hidden);
    assert.equal(locked?.folder, "locked:");
    assert.equal(locked?.name, "Locked");
    assert.deepEqual(plain(locked?.items.map((shown) => shown.id)), [2]);
  });

  it("has no Locked album when nothing is locked, and brings pictures back when they are unlocked", () => {
    assert.equal(organize.lockedAlbum([a, b], organize.empty()), null);
    const back = organize.unlock(organize.lock(organize.empty(), [a, b]), [a]);
    assert.deepEqual(plain(back.locked), [organize.keyOf(b)]);
  });

  it("keeps a locked picture out of the custom albums too, as the phone does", () => {
    let organization = organize.add(organize.empty(), "Trip", [a, b]);
    organization = organize.lock(organization, [b]);
    const [album] = organize.albums(organize.visible([a, b, c], organization), organization);
    assert.deepEqual(plain(album.items.map((shown) => shown.id)), [1]);
  });

  it("tells custom albums and the Locked album from phone folders by their marker", () => {
    assert.equal(organize.isCustom("mine:Trip"), true);
    assert.equal(organize.isCustom("DCIM/Camera/"), false);
    assert.equal(organize.isLocked("locked:"), true);
    assert.equal(organize.isLocked("mine:Trip"), false);
    assert.equal(organize.nameOf("mine:Trip"), "Trip");
  });
});
