"use strict";

/*
 * Server status page: whether the server answers from the internet, when the last picture was backed up, how
 * full the drive is and what the second copy is up to. It reads /api/status, which needs the same login as the
 * rest of the site, and refreshes itself every 30 seconds.
 */

const root = document.getElementById("status");
const REFRESH_SECONDS = 30;
const LOW_DISK_FRACTION = 0.1;
const STALE_BACKUP_DAYS = 3;

class LoginNeeded extends Error {}

function element(tag, properties = {}, ...children) {
  const node = document.createElement(tag);
  for (const [name, value] of Object.entries(properties)) {
    if (name === "class") node.className = value;
    else if (name.startsWith("on")) node.addEventListener(name.slice(2), value);
    else node[name] = value;
  }
  node.append(...children.filter((child) => child !== null && child !== undefined));
  return node;
}

async function api(method, path, body) {
  const response = await fetch(path, {
    method,
    credentials: "same-origin",
    headers: body === undefined ? {} : { "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (response.status === 401 && path !== "/api/login") throw new LoginNeeded();
  const answer = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(answer.error ?? `The server answered ${response.status}.`);
  return answer;
}

function formatBytes(bytes) {
  const units = ["bytes", "KB", "MB", "GB", "TB"];
  let value = bytes;
  let unit = 0;
  while (value >= 1000 && unit < units.length - 1) {
    value /= 1000;
    unit += 1;
  }
  return `${unit === 0 ? value : value.toFixed(value >= 100 ? 0 : 1)} ${units[unit]}`;
}

/** "5 minutes ago", "3 hours ago", "2 days ago". */
function ago(milliseconds) {
  const seconds = Math.max(0, Math.round(milliseconds / 1000));
  if (seconds < 60) return "just now";
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes} minute${minutes === 1 ? "" : "s"} ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 48) return `${hours} hour${hours === 1 ? "" : "s"} ago`;
  const days = Math.round(hours / 24);
  return `${days} days ago`;
}

/** "3 hours", "2 days": how long something has been going. */
function lasting(milliseconds) {
  return ago(milliseconds).replace(" ago", "").replace("just now", "under a minute");
}

/** One row: a name on the left, a coloured light and plain words on the right (never colour alone). */
function row(label, tone, words) {
  return element(
    "div",
    { class: "status-row" },
    element("span", { class: "status-label" }, label),
    element(
      "span",
      { class: "status-value" },
      tone === null ? null : element("span", { class: `status-light ${tone}`, "aria-hidden": "true" }),
      words,
    ),
  );
}

function serverCard(status) {
  const since = status.startedAt === null ? null : lasting(status.now - status.startedAt);
  return element(
    "section",
    { class: "dash-card" },
    element("h2", {}, "Server"),
    row("This computer", "good", since === null ? "Running" : `Running for ${since}`),
    row(
      "From the internet",
      { ok: "good", failed: "bad", unchecked: null }[status.internet],
      {
        ok: "Reachable",
        failed: "Not reachable",
        unchecked: "Not checked",
      }[status.internet],
    ),
  );
}

function backupCard(status) {
  const age = status.lastBackupAt === null ? null : status.now - status.lastBackupAt;
  const stale = age !== null && age > STALE_BACKUP_DAYS * 24 * 60 * 60 * 1000;
  return element(
    "section",
    { class: "dash-card" },
    element("h2", {}, "Backups"),
    row(
      "Pictures and videos",
      null,
      `${status.items.toLocaleString()} (${formatBytes(status.backedUpBytes)})`,
    ),
    row(
      "Last backup",
      age === null ? "warn" : stale ? "warn" : "good",
      age === null ? "Nothing backed up yet" : ago(age),
    ),
  );
}

function diskCard(status) {
  const usedFraction = 1 - status.diskFreeBytes / status.diskTotalBytes;
  const low = status.diskFreeBytes / status.diskTotalBytes < LOW_DISK_FRACTION;
  const fill = element("div", { class: `status-bar-fill${low ? " warn" : ""}` });
  fill.style.width = `${Math.round(usedFraction * 100)}%`;
  return element(
    "section",
    { class: "dash-card" },
    element("h2", {}, "Drive"),
    row(
      "Free space",
      low ? "warn" : "good",
      `${formatBytes(status.diskFreeBytes)} of ${formatBytes(status.diskTotalBytes)}`,
    ),
    element(
      "div",
      { class: "status-bar", role: "img", "aria-label": `${Math.round(usedFraction * 100)}% full` },
      fill,
    ),
  );
}

function secondCopyCard(status) {
  const copy = status.secondCopy;
  let tone;
  let words;
  if (!copy.configured) {
    tone = null;
    words = "Not set up";
  } else if (copy.running) {
    tone = "good";
    words = "Copying now";
  } else if (copy.finishedAt === null) {
    tone = "warn";
    words = "Has not run yet";
  } else if (copy.problems > 0) {
    tone = "bad";
    words = `${copy.problems} problem${copy.problems === 1 ? "" : "s"}${copy.firstProblem ? `: ${copy.firstProblem}` : ""}`;
  } else {
    tone = "good";
    words = `Finished ${ago(status.now - copy.finishedAt)}`;
  }
  return element(
    "section",
    { class: "dash-card" },
    element("h2", {}, "Second copy"),
    row("Other drive", tone, words),
  );
}

function draw(status) {
  root.replaceChildren(
    element(
      "div",
      { class: "dash-page" },
      element(
        "header",
        { class: "dash-header" },
        element("div", {}, element("h1", {}, "Server status")),
        element("a", { class: "dash-link", href: "/" }, "Photos"),
      ),
      serverCard(status),
      backupCard(status),
      diskCard(status),
      secondCopyCard(status),
      element(
        "p",
        { class: "status-updated" },
        `Updated ${new Date().toLocaleTimeString()}. Refreshes by itself.`,
      ),
    ),
  );
}

function showLogin(errorText) {
  const password = element("input", {
    type: "password",
    autocomplete: "current-password",
    placeholder: "Password",
    required: true,
  });
  const toggle = element(
    "button",
    {
      class: "dash-button quiet",
      type: "button",
      onclick: () => {
        const hidden = password.type === "password";
        password.type = hidden ? "text" : "password";
        toggle.textContent = hidden ? "Hide" : "Show";
      },
    },
    "Show",
  );
  const error = element("p", { class: "dash-error" }, errorText);
  const submit = element("button", { class: "dash-button", type: "submit" }, "Log in");
  const form = element(
    "form",
    {
      class: "dash-form",
      onsubmit: async (event) => {
        event.preventDefault();
        submit.disabled = true;
        error.textContent = "";
        try {
          await api("POST", "/api/login", {
            password: password.value,
            deviceName: "Status page in a browser",
          });
          await load();
        } catch (problem) {
          error.textContent = problem.message;
          submit.disabled = false;
          password.select();
        }
      },
    },
    element("div", { class: "status-password" }, password, toggle),
    submit,
  );
  root.replaceChildren(
    element("div", { class: "dash-login" }, element("h1", {}, "Server status"), form, error),
  );
  password.focus();
}

let refreshTimer = null;

async function load() {
  clearTimeout(refreshTimer);
  try {
    draw(await api("GET", "/api/status"));
  } catch (problem) {
    if (problem instanceof LoginNeeded) {
      showLogin("");
      return;
    }
    root.replaceChildren(
      element("p", { class: "notice" }, `The status could not load: ${problem.message}`),
      element(
        "p",
        { class: "notice" },
        element("button", { class: "dash-button", onclick: load }, "Try again"),
      ),
    );
    return;
  }
  refreshTimer = setTimeout(load, REFRESH_SECONDS * 1000);
}

void load();
