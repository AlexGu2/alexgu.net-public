"use strict";

/*
 * The Alex Photos website: log in, browse the library (Years, Months, Days, All, Albums), look at a picture full
 * size or play a video, and download it. It only talks to this server, in the same way the Android app does.
 */

const PAGE_SIZE = 1000;
const app = document.getElementById("app");

const state = {
  /** Everything on the server, newest first. */
  items: [],
  loginRequired: true,
  view: "all",
  /** The folder being looked at: { folder, name }, or null. */
  album: null,
  /** The pictures currently shown (everything, or just the open folder), newest first. */
  list: [],
  /** Where each picture of `list` is, by its id. */
  positions: new Map(),
  /** Which period to scroll to after the next draw. */
  scrollTo: null,
  /** Index in `list` of the picture open full size, or -1. */
  viewing: -1,
  /** The upload in progress or just finished: { text, percent, finished }, or null. */
  upload: null,
  /** What is typed in the search box, and whether only favorites are shown. */
  query: "",
  favoritesOnly: false,
  /** Pictures with a heart, by LibrarySearch.favoriteKey. Kept in this browser only. */
  favorites: loadFavorites(),
  /** True while choosing pictures to delete, and which ones (by id). */
  selecting: false,
  selected: new Set(),
  /** The albums made by hand and the Locked pictures, kept on the server so the phone app shows the same ones. */
  organization: Organize.empty(),
};

const FAVORITES_STORAGE_KEY = "alex-photos-favorites";

function loadFavorites() {
  try {
    return new Set(JSON.parse(localStorage.getItem(FAVORITES_STORAGE_KEY) || "[]"));
  } catch {
    return new Set();
  }
}

function toggleFavorite(item) {
  const key = LibrarySearch.favoriteKey(item);
  if (state.favorites.has(key)) state.favorites.delete(key);
  else state.favorites.add(key);
  try {
    localStorage.setItem(FAVORITES_STORAGE_KEY, JSON.stringify([...state.favorites]));
  } catch {
    // Without storage the hearts last until the page is closed.
  }
}

/** Everything except the pictures hidden in Locked. */
const shownItems = () => Organize.visible(state.items, state.organization);

/** The pictures of the album being looked at: one made by hand, Locked, or a folder from the phone. */
function albumItems() {
  const { folder } = state.album;
  if (Organize.isLocked(folder)) return Organize.lockedAlbum(state.items, state.organization)?.items ?? [];
  if (Organize.isCustom(folder)) {
    const made = Organize.albums(shownItems(), state.organization).find((album) => album.folder === folder);
    return made ? made.items : [];
  }
  return shownItems().filter((item) => (item.folder || "") === (folder || ""));
}

/** Every album on the Albums screen: those made by hand, then the phone's folders, then Locked. */
function allAlbums() {
  const locked = Organize.lockedAlbum(state.items, state.organization);
  return [
    ...Organize.albums(shownItems(), state.organization),
    ...groupByAlbum(shownItems()),
    ...(locked ? [locked] : []),
  ];
}

const isFavorite = (item) => state.favorites.has(LibrarySearch.favoriteKey(item));

const VIEWS = [
  ["years", "Years"],
  ["months", "Months"],
  ["days", "Days"],
  ["all", "All"],
  ["albums", "Albums"],
];

class LoginNeeded extends Error {}

/** Builds an element. Text always goes in as text, never as markup, so a picture's name cannot inject anything. */
function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props)) {
    if (value === undefined || value === null || value === false) continue;
    if (key === "class") node.className = value;
    else if (key === "text") node.textContent = value;
    else if (key.startsWith("on")) node.addEventListener(key.slice(2), value);
    else node.setAttribute(key, value === true ? "" : value);
  }
  for (const child of children) if (child) node.append(child);
  return node;
}

async function api(path, options = {}) {
  const response = await fetch(path, { credentials: "same-origin", ...options });
  // The login request itself answers 401 for a wrong password, with the server's own wording.
  if (response.status === 401 && path !== "/api/login") throw new LoginNeeded();
  if (!response.ok) {
    let message = `The server answered with code ${response.status}.`;
    try {
      message = (await response.json()).error || message;
    } catch {
      // Keep the plain message.
    }
    throw new Error(message);
  }
  return response.json();
}

const isVideo = (item) => item.mime.startsWith("video/");
const fileUrl = (item) => `/api/items/${item.id}/file`;
const thumbnailUrl = (item) => `/api/items/${item.id}/thumbnail`;

/* ---------------------------------------------------------------- dates and groups */

const dayText = new Intl.DateTimeFormat(undefined, { weekday: "short", month: "short", day: "numeric" });
const dayWithYearText = new Intl.DateTimeFormat(undefined, {
  year: "numeric",
  month: "short",
  day: "numeric",
});
const monthText = new Intl.DateTimeFormat(undefined, { year: "numeric", month: "long" });
const fullText = new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short" });
const rangeText = new Intl.DateTimeFormat(undefined, { year: "numeric", month: "short" });

const dayKey = (date) => `${date.getFullYear()}-${date.getMonth() + 1}-${date.getDate()}`;
const monthKey = (date) => `${date.getFullYear()}-${date.getMonth() + 1}`;

function dayLabel(date) {
  const today = new Date();
  const yesterday = new Date(today.getFullYear(), today.getMonth(), today.getDate() - 1);
  if (dayKey(date) === dayKey(today)) return "Today";
  if (dayKey(date) === dayKey(yesterday)) return "Yesterday";
  return (date.getFullYear() === today.getFullYear() ? dayText : dayWithYearText).format(date);
}

/** Groups pictures in the order given: [{ key, label, items }]. */
function groupBy(items, keyOf, labelOf) {
  const groups = new Map();
  for (const item of items) {
    const date = new Date(item.takenAt);
    const key = keyOf(date);
    if (!groups.has(key)) groups.set(key, { key, label: labelOf(date), items: [] });
    groups.get(key).items.push(item);
  }
  return [...groups.values()];
}

/** The last part of a folder path: "DCIM/Camera/" is "Camera". */
function albumName(folder) {
  if (!folder) return "Other";
  const last = folder
    .replace(/^\/+|\/+$/g, "")
    .split("/")
    .pop();
  return last || "Other";
}

/** Folders with their pictures, the folder with the newest picture first. Same-named folders get their whole path. */
function groupByAlbum(items) {
  const folders = new Map();
  for (const item of items) {
    const key = item.folder || "";
    if (!folders.has(key)) folders.set(key, []);
    folders.get(key).push(item);
  }
  const nameCount = new Map();
  for (const key of folders.keys()) nameCount.set(albumName(key), (nameCount.get(albumName(key)) || 0) + 1);
  return [...folders.entries()]
    .map(([folder, members]) => {
      const shared = nameCount.get(albumName(folder)) > 1 && folder;
      return { folder, name: shared ? folder.replace(/^\/+|\/+$/g, "") : albumName(folder), items: members };
    })
    .sort((a, b) => b.items[0].takenAt - a.items[0].takenAt);
}

const plural = (count, word) => `${count} ${word}${count === 1 ? "" : "s"}`;

function countsText(items) {
  const videos = items.filter(isVideo).length;
  const photos = items.length - videos;
  if (videos === 0) return plural(photos, "Photo");
  if (photos === 0) return plural(videos, "Video");
  return `${plural(photos, "Photo")}, ${plural(videos, "Video")}`;
}

/* ---------------------------------------------------------------- log in */

function showLogin(message = "") {
  closeViewer();
  state.items = [];
  const password = el("input", {
    type: "password",
    autocomplete: "current-password",
    required: true,
    "aria-label": "Server password",
    placeholder: "Server password",
  });
  const toggle = el("button", {
    type: "button",
    class: "link",
    text: "Show",
    onclick: () => {
      const hidden = password.type === "password";
      password.type = hidden ? "text" : "password";
      toggle.textContent = hidden ? "Hide" : "Show";
    },
  });
  const error = el("p", { class: "error", role: "alert", text: message });
  const submit = el("button", { type: "submit", class: "primary", text: "Log in" });
  const form = el(
    "form",
    {
      class: "login",
      onsubmit: async (event) => {
        event.preventDefault();
        submit.disabled = true;
        error.textContent = "";
        try {
          await api("/api/login", {
            method: "POST",
            body: JSON.stringify({
              password: password.value,
              deviceName: `Web browser (${navigator.platform || "unknown"})`,
            }),
          });
          await loadLibrary();
        } catch (problem) {
          error.textContent = problem.message;
          submit.disabled = false;
          password.select();
        }
      },
    },
    el("img", { src: "/icon.svg", alt: "" }),
    el("h1", { text: "Alex Photos" }),
    el("p", { text: "Log in to see your pictures." }),
    el("div", { class: "password-row" }, password, toggle),
    error,
    submit,
  );
  app.replaceChildren(el("main", { class: "login-page" }, form));
  password.focus();
}

async function logOut() {
  try {
    await api("/api/logout", { method: "POST", body: "{}" });
  } catch {
    // Even if the server cannot be reached, show the login page.
  }
  showLogin();
}

/* ---------------------------------------------------------------- albums and Locked */

/** Fetches the albums and Locked list. A server that does not know them yet just leaves them empty. */
async function loadOrganization() {
  try {
    const saved = await api("/api/organization");
    state.organization = { albums: saved.albums, locked: saved.locked };
  } catch (problem) {
    if (problem instanceof LoginNeeded) throw problem;
    state.organization = Organize.empty();
  }
}

/**
 * Changes the albums or Locked list and saves them on the server. It starts from the server's latest copy, so a
 * change made on the phone a moment ago is not lost. Returns whether it was saved.
 */
async function changeOrganization(change) {
  try {
    const latest = await api("/api/organization");
    const next = change({ albums: latest.albums, locked: latest.locked });
    await api("/api/organization", {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(next),
    });
    state.organization = next;
    return true;
  } catch (problem) {
    if (problem instanceof LoginNeeded) showLogin();
    else showUpload({ text: `Could not save that. ${problem.message}`, percent: 0, finished: true });
    return false;
  }
}

const chosenPictures = () => state.items.filter((item) => state.selected.has(item.id));

function stopChoosing() {
  state.selecting = false;
  state.selected = new Set();
}

/** Asks which album the pictures go to: one that exists, or a new name. Resolves to the name, or null if cancelled. */
function askAlbum(count) {
  return new Promise((resolve) => {
    const close = (name) => {
      overlay.remove();
      resolve(name);
    };
    const field = el("input", {
      type: "text",
      maxlength: "100",
      "aria-label": "New album name",
      placeholder: "New album name",
    });
    const names = Object.keys(state.organization.albums).sort((a, b) => a.localeCompare(b));
    const overlay = el(
      "div",
      { class: "sheet-backdrop", onclick: (event) => event.target === overlay && close(null) },
      el(
        "form",
        {
          class: "sheet",
          role: "dialog",
          "aria-modal": "true",
          "aria-label": "Add to album",
          onsubmit: (event) => {
            event.preventDefault();
            if (Organize.cleanName(field.value) !== "") close(Organize.cleanName(field.value));
          },
        },
        el("h2", { text: `Add ${plural(count, "picture")} to…` }),
        ...names.map((name) =>
          el("button", { class: "sheet-choice", type: "button", text: name, onclick: () => close(name) }),
        ),
        el(
          "div",
          { class: "sheet-new" },
          field,
          el("button", { class: "primary", type: "submit", text: "Create" }),
        ),
        el("button", { class: "link", type: "button", text: "Cancel", onclick: () => close(null) }),
      ),
    );
    document.body.append(overlay);
    field.focus();
  });
}

async function addToAlbum() {
  const pictures = chosenPictures();
  if (pictures.length === 0) return;
  const name = await askAlbum(pictures.length);
  if (name === null) return;
  if (await changeOrganization((organization) => Organize.add(organization, name, pictures))) stopChoosing();
  draw();
}

async function removeFromAlbum() {
  const pictures = chosenPictures();
  const name = Organize.nameOf(state.album.folder);
  if (pictures.length === 0) return;
  if (await changeOrganization((organization) => Organize.remove(organization, name, pictures)))
    stopChoosing();
  draw();
}

async function deleteAlbum() {
  const name = Organize.nameOf(state.album.folder);
  if (!confirm(`Delete the album "${name}"? The pictures in it stay in your library.`)) return;
  if (!(await changeOrganization((organization) => Organize.deleteAlbum(organization, name)))) return;
  state.album = null;
  state.view = "albums";
  draw();
}

async function hideSelected() {
  const pictures = chosenPictures();
  if (pictures.length === 0) return;
  if (await changeOrganization((organization) => Organize.lock(organization, pictures))) stopChoosing();
  draw();
}

async function unhideSelected() {
  const pictures = chosenPictures();
  if (pictures.length === 0) return;
  if (await changeOrganization((organization) => Organize.unlock(organization, pictures))) stopChoosing();
  draw();
}

/* ---------------------------------------------------------------- the library */

async function loadLibrary() {
  app.replaceChildren(el("p", { class: "message", text: "Loading your pictures…" }));
  try {
    const items = [];
    for (;;) {
      const page = await api(`/api/items?limit=${PAGE_SIZE}&offset=${items.length}`);
      items.push(...page.items);
      if (page.items.length === 0 || items.length >= page.total) break;
    }
    state.items = items;
    await loadOrganization();
    state.view = "all";
    state.album = null;
    draw();
  } catch (problem) {
    if (problem instanceof LoginNeeded) {
      showLogin();
      return;
    }
    app.replaceChildren(
      el("p", { class: "message", role: "alert", text: `Could not load your pictures. ${problem.message}` }),
      el(
        "p",
        { class: "message" },
        el("button", { class: "primary", type: "button", text: "Try again", onclick: loadLibrary }),
      ),
    );
  }
}

function thumbnail(item) {
  return item.hasThumbnail
    ? el("img", { src: thumbnailUrl(item), alt: "", loading: "lazy", decoding: "async" })
    : el("span", { class: "missing" });
}

function pictureTile(item, index) {
  const when = fullText.format(new Date(item.takenAt));
  const tile = el(
    "button",
    {
      class: "tile",
      type: "button",
      "aria-label": `${isVideo(item) ? "Video" : "Photo"}, ${when}`,
      "aria-pressed": state.selecting ? String(state.selected.has(item.id)) : null,
      onclick: () => {
        if (!state.selecting) {
          openViewer(index);
          return;
        }
        if (state.selected.has(item.id)) state.selected.delete(item.id);
        else state.selected.add(item.id);
        tile.classList.toggle("selected", state.selected.has(item.id));
        tile.setAttribute("aria-pressed", String(state.selected.has(item.id)));
        app.querySelector(".selection-bar")?.replaceWith(selectionBar());
      },
    },
    thumbnail(item),
  );
  if (state.selected.has(item.id)) tile.classList.add("selected");
  if (isVideo(item)) tile.append(el("span", { class: "badge", text: "▶" }));
  if (!state.selecting && isFavorite(item)) tile.append(el("span", { class: "heart-badge", text: "♥" }));
  return tile;
}

function pictureGrid(items) {
  return el(
    "div",
    { class: "grid" },
    ...items.map((item) => pictureTile(item, state.positions.get(item.id))),
  );
}

function periodTile(group, onclick, key) {
  return el(
    "button",
    { class: "period", type: "button", "data-key": key, onclick },
    el("span", { class: "cover" }, thumbnail(group.items[0])),
    el("span", { class: "name", text: group.label }),
    el("span", { class: "count", text: String(group.items.length) }),
  );
}

function header() {
  const inAlbum = state.album !== null;
  const title = inAlbum ? state.album.name : state.view === "albums" ? "Albums" : "Library";
  let subtitle = countsText(state.list);
  if (state.view === "albums" && !inAlbum) {
    const count = allAlbums().length;
    subtitle = count === 1 ? "1 Album" : `${count} Albums`;
  } else if (state.list.length > 0 && (state.view === "days" || state.view === "all")) {
    const newest = rangeText.format(new Date(state.list[0].takenAt));
    const oldest = rangeText.format(new Date(state.list[state.list.length - 1].takenAt));
    subtitle = newest === oldest ? newest : `${oldest} – ${newest}`;
  }
  const tabs = VIEWS.filter(([view]) => !(inAlbum && view === "albums")).map(([view, label]) =>
    el("button", {
      class: "tab",
      type: "button",
      text: label,
      "aria-pressed": String(state.view === view),
      onclick: () => {
        state.view = view;
        if (view === "albums") state.album = null;
        draw();
      },
    }),
  );
  return el(
    "header",
    { class: "bar" },
    el(
      "div",
      { class: "bar-top" },
      inAlbum
        ? el("button", {
            class: "back",
            type: "button",
            "aria-label": "Back to albums",
            text: "‹",
            onclick: () => {
              state.album = null;
              state.view = "albums";
              draw();
            },
          })
        : null,
      el(
        "div",
        { class: "titles" },
        el("h1", { text: title }),
        el("p", { class: "subtitle", text: subtitle }),
      ),
      inAlbum && Organize.isCustom(state.album.folder)
        ? el("button", { class: "link", type: "button", text: "Delete album", onclick: deleteAlbum })
        : null,
      el("button", { class: "link", type: "button", text: "Upload", onclick: chooseFilesToUpload }),
      el("button", {
        class: "link",
        type: "button",
        text: state.selecting ? "Cancel" : "Select",
        onclick: () => {
          state.selecting = !state.selecting;
          state.selected = new Set();
          draw();
        },
      }),
      state.loginRequired
        ? el("button", { class: "link", type: "button", text: "Log out", onclick: logOut })
        : null,
    ),
    el("nav", { class: "tabs", "aria-label": "How to show the library" }, ...tabs),
    searchRow(),
  );
}

/** The search box and the favorites heart. Typing redraws only the pictures, so the box keeps its focus. */
function searchRow() {
  const input = el("input", {
    type: "search",
    class: "search",
    placeholder: "Search: June 2024, video, camera",
    "aria-label": "Search",
    autocomplete: "off",
    value: state.query,
  });
  input.addEventListener("input", () => {
    state.query = input.value;
    redrawPictures();
  });
  const heart = el("button", {
    class: "heart-filter",
    type: "button",
    "aria-label": "Favorites only",
    "aria-pressed": String(state.favoritesOnly),
    text: state.favoritesOnly ? "♥" : "♡",
    onclick: () => {
      state.favoritesOnly = !state.favoritesOnly;
      draw();
    },
  });
  return el("div", { class: "search-row" }, input, heart);
}

/** Redraws the pictures and the counts for the current search, leaving the header (and the search box) alone. */
function redrawPictures() {
  computeList();
  const main = app.querySelector("main");
  const footer = app.querySelector(".footer");
  const message = app.querySelector(".message");
  const replacement =
    state.list.length === 0 && filterActive() && state.view !== "albums"
      ? noMatchesMessage()
      : el("main", {}, body());
  if (main) main.replaceWith(replacement);
  else if (message) message.replaceWith(replacement);
  if (replacement.tagName === "MAIN" && !footer) {
    app.append(el("p", { class: "footer", text: countsText(state.list) }));
  } else if (footer) {
    if (replacement.tagName === "MAIN") footer.textContent = countsText(state.list);
    else footer.remove();
  }
  const subtitle = app.querySelector(".subtitle");
  if (subtitle) subtitle.textContent = countsText(state.list);
}

function body() {
  if (state.view === "albums" && state.album === null) {
    return el(
      "div",
      { class: "albums" },
      ...allAlbums().map((album) =>
        el(
          "button",
          {
            class: "album",
            type: "button",
            onclick: () => {
              state.album = { folder: album.folder, name: album.name };
              state.view = "all";
              draw();
            },
          },
          el("span", { class: "cover" }, thumbnail(album.items[0])),
          el("span", { class: "name", text: album.name }),
          el("span", { class: "count", text: String(album.items.length) }),
        ),
      ),
    );
  }
  if (state.view === "years") {
    return el(
      "div",
      { class: "periods" },
      ...groupBy(
        state.list,
        (date) => String(date.getFullYear()),
        (date) => String(date.getFullYear()),
      ).map((group) =>
        periodTile(
          group,
          () => {
            state.view = "months";
            state.scrollTo = monthKey(new Date(group.items[0].takenAt));
            draw();
          },
          group.key,
        ),
      ),
    );
  }
  if (state.view === "months") {
    return el(
      "div",
      { class: "periods" },
      ...groupBy(state.list, monthKey, (date) => monthText.format(date)).map((group) =>
        periodTile(
          group,
          () => {
            state.view = "days";
            state.scrollTo = dayKey(new Date(group.items[0].takenAt));
            draw();
          },
          group.key,
        ),
      ),
    );
  }
  if (state.view === "days") {
    const sections = groupBy(state.list, dayKey, dayLabel).flatMap((group) => [
      el("h2", { class: "day-heading", "data-key": group.key, text: group.label }),
      pictureGrid(group.items),
    ]);
    return el("div", {}, ...sections);
  }
  return pictureGrid(state.list);
}

/** Draws the whole page for the current view. */
function computeList() {
  const inView = state.album === null ? shownItems() : albumItems();
  state.list = LibrarySearch.filter(inView, state.query, state.favoritesOnly, state.favorites);
  state.positions = new Map(state.list.map((item, index) => [item.id, index]));
}

const filterActive = () => state.query.trim() !== "" || state.favoritesOnly;

function noMatchesMessage() {
  return el("p", {
    class: "message",
    text:
      state.favoritesOnly && state.query.trim() === ""
        ? "No favorites yet. Open a picture and tap the heart."
        : "Nothing matches what you typed. Try a year, a month, a folder, or the word video.",
  });
}

function draw() {
  computeList();
  if (state.album !== null && state.list.length === 0 && !filterActive()) {
    // The last picture left the album (or was deleted), so there is nothing to look at here.
    state.album = null;
    state.view = "albums";
    computeList();
  }
  const children = [header()];
  if (state.upload !== null) children.push(uploadPanel());
  if (state.items.length === 0) {
    children.push(el("p", { class: "message", text: "Nothing has been backed up yet." }));
  } else if (state.list.length === 0 && filterActive() && state.view !== "albums") {
    children.push(noMatchesMessage());
  } else {
    children.push(el("main", {}, body()));
    if (state.view !== "albums" || state.album !== null)
      children.push(el("p", { class: "footer", text: countsText(state.list) }));
  }
  if (state.selecting) children.push(selectionBar());
  app.replaceChildren(...children);
  if (state.scrollTo !== null) {
    app.querySelector(`[data-key="${state.scrollTo}"]`)?.scrollIntoView();
    state.scrollTo = null;
  } else {
    window.scrollTo(0, 0);
  }
}

/* ---------------------------------------------------------------- choosing and deleting */

/** The buttons of the bar at the bottom while choosing pictures; what fits depends on the album that is open. */
function selectionActions(count) {
  const action = (text, onclick, danger = false) =>
    el("button", {
      class: danger ? "danger" : "action",
      type: "button",
      text,
      disabled: count === 0,
      onclick,
    });
  const inLocked = state.album !== null && Organize.isLocked(state.album.folder);
  const inMine = state.album !== null && Organize.isCustom(state.album.folder);
  return [
    ...(inLocked ? [action("Unhide", unhideSelected)] : []),
    ...(inLocked ? [] : [action("Add to Album", addToAlbum)]),
    ...(inMine ? [action("Remove from Album", removeFromAlbum)] : []),
    ...(inLocked ? [] : [action("Hide in Locked", hideSelected)]),
    action("Delete", () => deletePictures(chosenPictures()), true),
  ];
}

function selectionBar() {
  const count = state.selected.size;
  return el(
    "div",
    { class: "selection-bar" },
    el("span", { class: "count-text", text: count === 0 ? "Select items" : `${count} selected` }),
    el("div", { class: "actions" }, ...selectionActions(count)),
  );
}

const DELETE_WARNING_ONE = "It moves to the server's trash and is erased for good after 30 days.";
const DELETE_WARNING_MANY = "They move to the server's trash and are erased for good after 30 days.";

/** Asks first, then moves the pictures to the server's trash. Returns how many could not be deleted. */
async function deletePictures(pictures) {
  if (pictures.length === 0) return 0;
  const what = pictures.length === 1 ? "this picture" : `these ${pictures.length} pictures`;
  const warning = pictures.length === 1 ? DELETE_WARNING_ONE : DELETE_WARNING_MANY;
  if (!confirm(`Delete ${what} from the server? ${warning}`)) return 0;
  let failed = 0;
  for (const picture of pictures) {
    try {
      await api(`/api/items/${picture.id}`, { method: "DELETE" });
      state.items = state.items.filter((item) => item.id !== picture.id);
    } catch (problem) {
      if (problem instanceof LoginNeeded) {
        showLogin();
        return failed;
      }
      failed++;
    }
  }
  state.selecting = false;
  state.selected = new Set();
  draw();
  if (failed > 0) {
    showUpload({
      text: `${failed} could not be deleted. Try again when the server is reachable.`,
      percent: 0,
      finished: true,
    });
  }
  return failed;
}

/* ---------------------------------------------------------------- uploading */

function uploadPanel() {
  const upload = state.upload;
  return el(
    "section",
    { class: "upload-panel", "aria-live": "polite" },
    el("p", { class: "upload-text", text: upload.text }),
    upload.finished
      ? el("button", {
          class: "link",
          type: "button",
          text: "Dismiss",
          onclick: () => {
            state.upload = null;
            draw();
          },
        })
      : el("progress", { max: "100", value: String(upload.percent) }),
  );
}

/** Updates the panel in place, so the picture grid is not redrawn (and does not jump) at every step. */
function showUpload(update) {
  state.upload = { ...state.upload, ...update };
  const panel = app.querySelector(".upload-panel");
  if (panel) panel.replaceWith(uploadPanel());
  else draw();
}

function chooseFilesToUpload() {
  if (state.upload !== null && !state.upload.finished) return;
  const input = el("input", { type: "file", multiple: true, accept: "image/*,video/*", hidden: true });
  input.addEventListener("change", () => {
    if (input.files.length > 0) uploadFiles([...input.files]);
    input.remove();
  });
  document.body.append(input);
  input.click();
}

async function refreshItems() {
  const items = [];
  for (;;) {
    const page = await api(`/api/items?limit=${PAGE_SIZE}&offset=${items.length}`);
    items.push(...page.items);
    if (page.items.length === 0 || items.length >= page.total) break;
  }
  state.items = items;
  await loadOrganization();
  draw();
}

async function uploadFiles(chosen) {
  const files = chosen.filter(UploadPlan.isUploadable);
  const skipped = chosen.length - files.length;
  state.upload = { text: "Checking what is already on the server…", percent: 0, finished: false };
  draw();
  let uploaded = 0;
  let alreadyThere = 0;
  let failed = 0;
  try {
    const known = await alreadyOnServer(files);
    let position = 0;
    for (const [index, file] of files.entries()) {
      if (known[index]) {
        alreadyThere++;
        continue;
      }
      position++;
      const total = files.length - alreadyThere;
      try {
        const reply = await sendFile(file, (percent) =>
          showUpload({ text: UploadPlan.progressText(position, total, file.name, percent), percent }),
        );
        if (reply.duplicate) alreadyThere++;
        else uploaded++;
      } catch (problem) {
        if (problem instanceof LoginNeeded) throw problem;
        failed++;
      }
    }
    showUpload({
      text: UploadPlan.summary(uploaded, alreadyThere, failed, skipped),
      percent: 100,
      finished: true,
    });
    if (uploaded > 0) await refreshItems();
  } catch (problem) {
    if (problem instanceof LoginNeeded) {
      state.upload = null;
      showLogin();
      return;
    }
    showUpload({ text: `The upload stopped. ${problem.message}`, percent: 0, finished: true });
  }
}

/** For each file, whether the server already has one with the same name, size and date. */
async function alreadyOnServer(files) {
  const answers = [];
  const keys = files.map((file) => {
    const { name, size, takenAt } = UploadPlan.metaFor(file);
    return { name, size, takenAt };
  });
  for (let start = 0; start < keys.length; start += 500) {
    const reply = await api("/api/lookup", {
      method: "POST",
      body: JSON.stringify(keys.slice(start, start + 500)),
    });
    answers.push(...reply.backedUp);
  }
  return answers;
}

/** Sends one file in pieces, carrying on from where the server says it is after a hiccup. */
async function sendFile(file, onPercent) {
  const meta = UploadPlan.metaFor(file);
  let lastProblem = null;
  for (let attempt = 0; attempt < 4; attempt++) {
    try {
      const started = await api("/api/uploads", { method: "POST", body: JSON.stringify(meta) });
      let offset = started.offset;
      onPercent(UploadPlan.percent(offset, file.size));
      while (offset < file.size) {
        const length = Math.min(UploadPlan.PIECE_BYTES, file.size - offset);
        const reply = await api(`/api/uploads/${started.uploadId}?offset=${offset}`, {
          method: "PUT",
          headers: { "Content-Type": "application/octet-stream" },
          body: file.slice(offset, offset + length),
        });
        offset = reply.offset;
        onPercent(UploadPlan.percent(offset, file.size));
      }
      const finished = await api(`/api/uploads/${started.uploadId}/finish`, { method: "POST", body: "{}" });
      if (!finished.duplicate) await addPreviewAndFolder(finished.id, file);
      return finished;
    } catch (problem) {
      if (problem instanceof LoginNeeded) throw problem;
      lastProblem = problem;
    }
  }
  throw lastProblem;
}

async function addPreviewAndFolder(id, file) {
  try {
    await api(`/api/items/${id}/folder`, {
      method: "PUT",
      body: JSON.stringify({ folder: UploadPlan.FALLBACK_FOLDER }),
    });
    const preview = await makePreview(file);
    if (preview) {
      await api(`/api/items/${id}/thumbnail`, {
        method: "PUT",
        headers: { "Content-Type": "image/jpeg" },
        body: preview,
      });
    }
  } catch (problem) {
    // The picture is safely on the server; a missing preview or folder is only a nicety.
    if (problem instanceof LoginNeeded) throw problem;
  }
}

const PREVIEW_SIDE = 384;

/** A small JPEG of a picture or a video's first moment, made in the browser; null if the browser cannot read it. */
async function makePreview(file) {
  try {
    const source = UploadPlan.typeOf(file).startsWith("video/")
      ? await videoFrame(file)
      : await createImageBitmap(file);
    const scale = Math.min(1, PREVIEW_SIDE / Math.max(source.width, source.height));
    const canvas = document.createElement("canvas");
    canvas.width = Math.max(1, Math.round(source.width * scale));
    canvas.height = Math.max(1, Math.round(source.height * scale));
    canvas.getContext("2d").drawImage(source, 0, 0, canvas.width, canvas.height);
    return await new Promise((resolve) => canvas.toBlob(resolve, "image/jpeg", 0.8));
  } catch {
    return null;
  }
}

function videoFrame(file) {
  return new Promise((resolve, reject) => {
    const video = document.createElement("video");
    const address = URL.createObjectURL(file);
    const finish = (action) => {
      URL.revokeObjectURL(address);
      action();
    };
    const timer = setTimeout(() => finish(() => reject(new Error("The video took too long to read."))), 8000);
    video.muted = true;
    video.playsInline = true;
    video.preload = "metadata";
    video.onerror = () => finish(() => reject(new Error("The video could not be read.")));
    video.onloadedmetadata = () => {
      video.currentTime = Math.min(1, (video.duration || 2) / 2);
    };
    video.onseeked = () => {
      clearTimeout(timer);
      finish(() => resolve(video));
    };
    video.src = address;
  });
}

/* ---------------------------------------------------------------- the full-size viewer */

let viewerRoot = null;

function openViewer(index) {
  if (viewerRoot === null) {
    history.pushState({ viewer: true }, "");
    document.addEventListener("keydown", onKey);
  }
  state.viewing = index;
  showPicture();
}

let slideshowTimer = null;

function stopSlideshow() {
  if (slideshowTimer === null) return;
  clearInterval(slideshowTimer);
  slideshowTimer = null;
  viewerRoot?.classList.remove("playing");
  viewerRoot?.querySelector("[data-play]")?.replaceChildren("Play");
}

function startSlideshow() {
  const advance = () => {
    const next = Slideshow.nextPage(state.viewing, state.list.map(isVideo));
    if (next === null) {
      stopSlideshow();
      return;
    }
    state.viewing = next;
    showPicture();
  };
  slideshowTimer = setInterval(advance, Slideshow.SECONDS_PER_PICTURE * 1000);
  viewerRoot.classList.add("playing");
  viewerRoot.querySelector("[data-play]")?.replaceChildren("Stop");
}

function closeViewer() {
  stopSlideshow();
  if (viewerRoot === null) return;
  document.removeEventListener("keydown", onKey);
  viewerRoot.querySelector("video")?.pause();
  viewerRoot.remove();
  viewerRoot = null;
  state.viewing = -1;
  document.body.style.overflow = "";
}

function step(direction) {
  if (slideshowTimer !== null && direction !== 0) stopSlideshow();
  const next = state.viewing + direction;
  if (next >= 0 && next < state.list.length) {
    state.viewing = next;
    showPicture();
  }
}

function onKey(event) {
  if (event.key === "ArrowLeft" || event.key === "ArrowRight") stopSlideshow();
  if (event.key === "ArrowLeft") step(-1);
  else if (event.key === "ArrowRight") step(1);
  else if (event.key === "Escape") history.back();
}

function showPicture() {
  const index = state.viewing;
  const item = state.list[index];
  viewerRoot?.querySelector("video")?.pause();
  const stage = el("div", { class: "stage" });
  if (isVideo(item)) {
    stage.append(
      el("video", {
        controls: true,
        autoplay: true,
        playsinline: true,
        preload: "metadata",
        poster: item.hasThumbnail ? thumbnailUrl(item) : null,
        src: fileUrl(item),
      }),
    );
  } else {
    const picture = el("img", {
      alt: item.name,
      src: item.hasThumbnail ? thumbnailUrl(item) : fileUrl(item),
    });
    // Show the small preview at once, then swap in the full picture when it has arrived.
    if (item.hasThumbnail) {
      const full = new Image();
      full.onload = () => {
        if (state.viewing === index) picture.src = full.src;
      };
      full.onerror = () => {
        if (state.viewing === index)
          stage.replaceChildren(el("p", { class: "problem", text: "This picture could not be loaded." }));
      };
      full.src = fileUrl(item);
    }
    stage.append(picture);
  }
  stage.append(
    el("button", {
      class: "arrow previous",
      type: "button",
      "aria-label": "Previous picture",
      text: "‹",
      disabled: index === 0,
      onclick: () => step(-1),
    }),
    el("button", {
      class: "arrow next",
      type: "button",
      "aria-label": "Next picture",
      text: "›",
      disabled: index === state.list.length - 1,
      onclick: () => step(1),
    }),
  );
  stage.addEventListener("click", stopSlideshow);
  let touchStart = null;
  stage.addEventListener("touchstart", (event) => {
    touchStart = event.touches.length === 1 ? event.touches[0].clientX : null;
  });
  stage.addEventListener("touchend", (event) => {
    if (touchStart === null) return;
    const distance = event.changedTouches[0].clientX - touchStart;
    if (Math.abs(distance) > 60) step(distance < 0 ? 1 : -1);
    touchStart = null;
  });

  const bar = el(
    "div",
    { class: "viewer-bar" },
    el("button", {
      class: "viewer-button",
      type: "button",
      "aria-label": "Close",
      text: "✕",
      onclick: () => history.back(),
    }),
    el(
      "div",
      { class: "title" },
      el("strong", { text: item.name }),
      el("span", {
        text: `${fullText.format(new Date(item.takenAt))} · ${index + 1} of ${state.list.length}`,
      }),
    ),
    el("span", { class: "viewer-spacer" }),
  );
  const heart = el("button", {
    class: "viewer-button",
    type: "button",
    "aria-label": isFavorite(item) ? "Remove from favorites" : "Add to favorites",
    text: isFavorite(item) ? "♥ Favorite" : "♡ Favorite",
    onclick: () => {
      toggleFavorite(item);
      showPicture();
    },
  });
  const play = el("button", {
    class: "viewer-button",
    type: "button",
    "data-play": true,
    text: slideshowTimer === null ? "Play" : "Stop",
    onclick: () => (slideshowTimer === null ? startSlideshow() : stopSlideshow()),
  });
  const actions = el(
    "div",
    { class: "viewer-actions" },
    play,
    heart,
    el("a", {
      class: "viewer-button",
      href: `${fileUrl(item)}?download=1`,
      download: item.name,
      text: "Download",
    }),
    el("button", {
      class: "viewer-button danger",
      type: "button",
      text: "Delete",
      onclick: async () => {
        const failed = await deletePictures([item]);
        if (failed > 0 || state.items.some((entry) => entry.id === item.id)) return;
        if (state.list.length === 0) {
          history.back();
          return;
        }
        state.viewing = Math.min(index, state.list.length - 1);
        showPicture();
      },
    }),
  );
  const root = el(
    "div",
    { class: "viewer", role: "dialog", "aria-modal": "true", "aria-label": "Picture" },
    bar,
    stage,
    actions,
  );
  if (viewerRoot === null) {
    document.body.append(root);
    document.body.style.overflow = "hidden";
  } else {
    viewerRoot.replaceWith(root);
  }
  viewerRoot = root;
  root.querySelector(".viewer-button").focus();
}

// The browser's Back button (and a phone's back gesture) closes the viewer instead of leaving the site.
window.addEventListener("popstate", closeViewer);

/* ---------------------------------------------------------------- start */

async function start() {
  try {
    const health = await api("/api/health");
    state.loginRequired = health.authRequired;
    if (health.authRequired && health.items === undefined) {
      showLogin();
      return;
    }
    await loadLibrary();
  } catch (problem) {
    app.replaceChildren(
      el("p", { class: "message", role: "alert", text: `Could not reach the server. ${problem.message}` }),
      el(
        "p",
        { class: "message" },
        el("button", { class: "primary", type: "button", text: "Try again", onclick: start }),
      ),
    );
  }
}

start();
