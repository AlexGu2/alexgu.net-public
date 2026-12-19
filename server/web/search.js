"use strict";

/*
 * Searching the library from the website, with the same rules as the Android app: every word typed must match the
 * picture's year, month, folder, file name, "video" or "photo", or "favorite".
 */
const LibrarySearch = {
  PHOTO_WORDS: ["photo", "photos", "picture", "pictures", "image", "images"],
  FAVORITE_WORDS: ["favorite", "favorites", "favourite", "favourites", "heart", "hearts"],

  /** How a picture is told apart in the list of favorites (the same as in the Android app). */
  favoriteKey(item) {
    return `${item.name}\t${item.size}\t${item.takenAt}`;
  },

  /** The year and month (1 to 12) a picture was taken in, in [zone] (the browser's own when left out). */
  whenTaken(item, zone) {
    const parts = new Intl.DateTimeFormat("en-US", {
      timeZone: zone,
      year: "numeric",
      month: "numeric",
    }).formatToParts(new Date(item.takenAt));
    const part = (type) => Number(parts.find((entry) => entry.type === type).value);
    return { year: part("year"), month: part("month") };
  },

  /** True if [word] (at least three letters) starts the month's full name or is its short name. */
  monthMatches(month, word, locale) {
    if (word.length < 3) return false;
    const day = new Date(2000, month - 1, 15);
    const full = new Intl.DateTimeFormat(locale, { month: "long" }).format(day).toLowerCase();
    const short = new Intl.DateTimeFormat(locale, { month: "short" })
      .format(day)
      .toLowerCase()
      .replace(/\.$/, "");
    return full.startsWith(word) || short === word;
  },

  matches(item, word, favorites, zone, locale) {
    const isVideo = item.mime.startsWith("video/");
    if (/^\d{4}$/.test(word) && LibrarySearch.whenTaken(item, zone).year === Number(word)) return true;
    if (word === "video" || word === "videos") return isVideo;
    if (LibrarySearch.PHOTO_WORDS.includes(word)) return !isVideo;
    if (LibrarySearch.FAVORITE_WORDS.includes(word)) return favorites.has(LibrarySearch.favoriteKey(item));
    return (
      LibrarySearch.monthMatches(LibrarySearch.whenTaken(item, zone).month, word, locale) ||
      (item.folder || "").toLowerCase().includes(word) ||
      item.name.toLowerCase().includes(word)
    );
  },

  /** The items that match, in their original order. [zone] is a time zone name; leave it out for the browser's own. */
  filter(items, query, favoritesOnly, favorites, zone, locale) {
    const words = query.toLowerCase().split(/\s+/).filter(Boolean);
    if (words.length === 0 && !favoritesOnly) return items;
    return items.filter(
      (item) =>
        (!favoritesOnly || favorites.has(LibrarySearch.favoriteKey(item))) &&
        words.every((word) => LibrarySearch.matches(item, word, favorites, zone, locale)),
    );
  },
};
