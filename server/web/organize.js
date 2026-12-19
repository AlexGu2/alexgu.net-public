"use strict";

/*
 * Albums made by hand and the hidden ("Locked") pictures, the same way the Android app keeps them. Both are lists of
 * pictures named by their file name, size and date, so they mean the same on the phone and on the website. The
 * server stores them (see /api/organization); this file only works out what to show.
 */
const Organize = {
  /** The marker at the start of a custom album's folder, so it can never be mistaken for a phone folder. */
  FOLDER_PREFIX: "mine:",
  LOCKED_FOLDER: "locked:",

  empty() {
    return { albums: {}, locked: [] };
  },

  /** How a picture is named in an album (the same as the favorites key and the Android app). */
  keyOf(item) {
    return `${item.name}\t${item.size}\t${item.takenAt}`;
  },

  cleanName(typed) {
    return typed.replace(/[\u0000-\u001f\u007f-\u009f]/g, "").trim();
  },

  /** Adds [items] to the album called [name], making it if it is new. A blank name changes nothing. */
  add(organization, name, items) {
    const clean = Organize.cleanName(name);
    if (clean === "") return organization;
    const keys = new Set(organization.albums[clean] || []);
    for (const item of items) keys.add(Organize.keyOf(item));
    return { ...organization, albums: { ...organization.albums, [clean]: [...keys] } };
  },

  remove(organization, name, items) {
    if (!organization.albums[name]) return organization;
    const gone = new Set(items.map(Organize.keyOf));
    const left = organization.albums[name].filter((key) => !gone.has(key));
    return { ...organization, albums: { ...organization.albums, [name]: left } };
  },

  deleteAlbum(organization, name) {
    const albums = { ...organization.albums };
    delete albums[name];
    return { ...organization, albums };
  },

  lock(organization, items) {
    const keys = new Set(organization.locked);
    for (const item of items) keys.add(Organize.keyOf(item));
    return { ...organization, locked: [...keys] };
  },

  unlock(organization, items) {
    const gone = new Set(items.map(Organize.keyOf));
    return { ...organization, locked: organization.locked.filter((key) => !gone.has(key)) };
  },

  /** The pictures that stay visible everywhere except the Locked album. */
  visible(items, organization) {
    const hidden = new Set(organization.locked);
    return items.filter((item) => !hidden.has(Organize.keyOf(item)));
  },

  /** The albums made by hand, newest picture first; an album with no picture left is left out. */
  albums(items, organization) {
    return Object.entries(organization.albums)
      .map(([name, keys]) => {
        const wanted = new Set(keys);
        const members = items
          .filter((item) => wanted.has(Organize.keyOf(item)))
          .sort((a, b) => b.takenAt - a.takenAt);
        return { folder: Organize.FOLDER_PREFIX + name, name, items: members };
      })
      .filter((album) => album.items.length > 0)
      .sort((a, b) => b.items[0].takenAt - a.items[0].takenAt);
  },

  /** The Locked album, or null when nothing is hidden. */
  lockedAlbum(items, organization) {
    const hidden = new Set(organization.locked);
    const members = items
      .filter((item) => hidden.has(Organize.keyOf(item)))
      .sort((a, b) => b.takenAt - a.takenAt);
    return members.length === 0 ? null : { folder: Organize.LOCKED_FOLDER, name: "Locked", items: members };
  },

  isCustom(folder) {
    return typeof folder === "string" && folder.startsWith(Organize.FOLDER_PREFIX);
  },

  isLocked(folder) {
    return folder === Organize.LOCKED_FOLDER;
  },

  nameOf(folder) {
    return folder.slice(Organize.FOLDER_PREFIX.length);
  },
};
