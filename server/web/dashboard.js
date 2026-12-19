"use strict";

/*
 * Alex Dashboard: one page showing today's focus time and how three goals are going (job applications, Zetamac
 * scores, chess.com rating). It talks to this server's /api/dashboard addresses and logs in the same way the
 * photo library does, so one login covers both.
 */

const root = document.getElementById("dashboard");
const FOCUS_DAYS_SHOWN = 14;
const ZETAMAC_SCORES_SHOWN = 20;
const SVG_NAMESPACE = "http://www.w3.org/2000/svg";
const CHESS_MODES = [
  ["rapid", "Rapid"],
  ["blitz", "Blitz"],
  ["bullet", "Bullet"],
  ["daily", "Daily"],
];

/** What the server last told us, and the small messages shown under each form. */
const state = { data: null, messages: {}, busy: new Set(), refreshingChess: false, drafts: {} };

/** Where the photo library is: on dashboard.alexgu.net that is photos.alexgu.net, otherwise this same address. */
function photosAddress() {
  const prefix = "dashboard.";
  if (!location.hostname.startsWith(prefix)) return "/";
  const port = location.port ? `:${location.port}` : "";
  return `${location.protocol}//photos.${location.hostname.slice(prefix.length)}${port}/`;
}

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

/** A text box that keeps what is typed in `state.drafts`, so redrawing the page never wipes a half-typed entry. */
function field(name, properties) {
  const input = element("input", {
    ...properties,
    name,
    oninput: () => {
      state.drafts[name] = input.value;
    },
    value: name in state.drafts ? state.drafts[name] : (properties.value ?? ""),
  });
  return input;
}

function svgElement(tag, attributes = {}, ...children) {
  const node = document.createElementNS(SVG_NAMESPACE, tag);
  for (const [name, value] of Object.entries(attributes)) node.setAttribute(name, String(value));
  node.append(...children);
  return node;
}

async function api(method, path, body) {
  const response = await fetch(path, {
    method,
    credentials: "same-origin",
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
  });
  if (response.status === 401 && path !== "/api/login") throw new LoginNeeded();
  let answer = {};
  try {
    answer = await response.json();
  } catch {
    // An answer with no readable body keeps the plain message below.
  }
  if (!response.ok) throw new Error(answer.error || `The server answered with code ${response.status}.`);
  return answer;
}

/** Runs a change, shows what went wrong under the form it came from, and redraws. */
async function change(messageKey, work) {
  state.messages[messageKey] = "";
  state.busy.add(messageKey);
  draw();
  try {
    await work();
  } catch (problem) {
    if (problem instanceof LoginNeeded) {
      showLogin("");
      return;
    }
    state.messages[messageKey] = problem.message;
  } finally {
    state.busy.delete(messageKey);
  }
  draw();
}

async function load() {
  try {
    state.data = await api("GET", "/api/dashboard");
  } catch (problem) {
    if (problem instanceof LoginNeeded) {
      showLogin("");
      return;
    }
    root.replaceChildren(
      element("p", { class: "notice" }, `The dashboard could not load: ${problem.message}`),
      element(
        "p",
        { class: "notice" },
        element("button", { class: "dash-button", onclick: load }, "Try again"),
      ),
    );
    return;
  }
  draw();
  if (state.data.chess.username) void refreshChess();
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
          await api("POST", "/api/login", { password: password.value, deviceName: "Dashboard in a browser" });
          await load();
        } catch (problem) {
          error.textContent = problem.message;
          submit.disabled = false;
          password.select();
        }
      },
    },
    password,
    toggle,
    submit,
  );
  root.replaceChildren(
    element("div", { class: "dash-login" }, element("h1", {}, "Alex Dashboard"), form, error),
  );
  password.focus();
}

/** Redraws the page and puts the cursor back in the box it was in. */
function draw() {
  const { data } = state;
  if (data === null) return;
  const focused = document.activeElement;
  const focusedName = focused && root.contains(focused) ? focused.name : "";
  const cursor = focusedName ? focused.selectionStart : null;
  drawPage(data);
  if (focusedName) {
    const again = root.querySelector(`input[name="${focusedName}"]`);
    if (again) {
      again.focus();
      try {
        again.setSelectionRange(cursor, cursor);
      } catch {
        // Number boxes cannot place a cursor; the box is still focused.
      }
    }
  }
}

/** The width inside a card, in pixels, so charts are drawn at the size they are shown (no stretching). */
function cardInnerWidth() {
  return Math.max(200, Math.min(root.clientWidth, 720) - 40);
}

function drawPage(data) {
  const now = Date.now();
  const innerWidth = cardInnerWidth();
  root.replaceChildren(
    element(
      "div",
      { class: "dash-page" },
      element(
        "header",
        { class: "dash-header" },
        element(
          "div",
          {},
          element("h1", {}, "Dashboard"),
          element(
            "p",
            { class: "dash-date" },
            new Date(now).toLocaleDateString(undefined, { weekday: "long", month: "long", day: "numeric" }),
          ),
        ),
        element(
          "nav",
          { class: "dash-links" },
          element("a", { class: "dash-link", href: "/trading" }, "Trading"),
          element("a", { class: "dash-link", href: photosAddress() }, "Photos"),
          element(
            "button",
            {
              class: "dash-link",
              onclick: async () => {
                await api("POST", "/api/logout").catch(() => undefined);
                state.data = null;
                showLogin("");
              },
            },
            "Log out",
          ),
        ),
      ),
      focusCard(data, now, innerWidth),
      liftsCard(data, now, innerWidth),
      jobsCard(data, now),
      zetamacCard(data, innerWidth),
      chessCard(data, innerWidth),
    ),
  );
}

// ---- Charts ----

/** Seconds of focus for each day as bars: today in solid blue, a number over today's bar, a letter under each. */
function barChart(days, now, width) {
  const height = 128;
  const topSpace = 22;
  const baseline = height - 24;
  const slot = width / days.length;
  const barWidth = Math.min(22, slot * 0.64);
  const tallest = Math.max(...days.map((entry) => entry.seconds), 60);
  const todayKey = DashboardData.dayKey(now);
  const chart = svgElement("svg", {
    class: "dash-chart",
    width,
    height,
    viewBox: `0 0 ${width} ${height}`,
    role: "img",
    "aria-label": `Focus time for each of the last ${days.length} days`,
  });
  chart.append(svgElement("line", { class: "grid", x1: 0, x2: width, y1: baseline, y2: baseline }));
  days.forEach((entry, index) => {
    const centre = index * slot + slot / 2;
    const barHeight =
      entry.seconds === 0 ? 0 : Math.max(4, (entry.seconds / tallest) * (baseline - topSpace));
    const isToday = entry.day === todayKey;
    const date = new Date(entry.start);
    const description = `${date.toLocaleDateString(undefined, { weekday: "short", month: "short", day: "numeric" })}: ${DashboardData.formatDuration(entry.seconds)}`;
    chart.append(
      svgElement(
        "rect",
        {
          class: isToday ? "bar today" : "bar",
          x: centre - barWidth / 2,
          y: baseline - barHeight,
          width: barWidth,
          height: barHeight,
          rx: 4,
        },
        svgElement("title", {}, description),
      ),
    );
    if (isToday && entry.seconds > 0) {
      chart.append(
        svgElement(
          "text",
          { class: "value-label", x: centre, y: baseline - barHeight - 6 },
          DashboardData.formatDuration(entry.seconds),
        ),
      );
    }
    chart.append(
      svgElement(
        "text",
        { class: isToday ? "axis-label today" : "axis-label", x: centre, y: height - 6 },
        date.toLocaleDateString(undefined, { weekday: "narrow" }),
      ),
    );
  });
  return chart;
}

/** A line through the values, oldest first, ending in a dot. `area` also tints the space under the line. */
function lineChart(values, description, { width, height = 72, area = false }) {
  const pad = 8;
  const low = Math.min(...values);
  const high = Math.max(...values);
  const span = high - low || 1;
  const points = values.map((value, index) => [
    values.length === 1 ? width / 2 : pad + (index * (width - 2 * pad)) / (values.length - 1),
    height - pad - ((value - low) / span) * (height - 2 * pad),
  ]);
  const chart = svgElement("svg", {
    class: "dash-chart",
    width,
    height,
    viewBox: `0 0 ${width} ${height}`,
    role: "img",
    "aria-label": description,
  });
  if (points.length > 1) {
    const path = points.map((point) => point.join(",")).join(" ");
    if (area) {
      const first = points[0][0];
      const last = points[points.length - 1][0];
      chart.append(
        svgElement("polygon", { class: "area", points: `${first},${height} ${path} ${last},${height}` }),
      );
    }
    chart.append(svgElement("polyline", { class: "line", points: path }));
  }
  const [lastX, lastY] = points[points.length - 1];
  chart.append(svgElement("circle", { class: "dot", cx: lastX, cy: lastY, r: 5 }));
  return chart;
}

// ---- Cards ----

function errorLine(key) {
  return element("p", { class: "dash-error", role: "alert" }, state.messages[key] || "");
}

function removeButton(label, onremove) {
  return element("button", { class: "dash-remove", "aria-label": label, onclick: onremove }, "Remove");
}

function focusCard(data, now, innerWidth) {
  const days = DashboardData.focusByDay(data.focus, FOCUS_DAYS_SHOWN, now);
  const today = DashboardData.todaySeconds(data.focus, now);
  const weekStart = DashboardData.startOfWeek(now);
  const week = data.focus
    .filter((session) => session.startedAt >= weekStart)
    .reduce((total, session) => total + session.seconds, 0);
  const sessionsToday = data.focus.filter(
    (session) => DashboardData.dayKey(session.startedAt) === DashboardData.dayKey(now),
  );
  return element(
    "section",
    { class: "dash-card" },
    element("h2", {}, "Focus today"),
    element("p", { class: "dash-big" }, DashboardData.formatDuration(today)),
    element(
      "p",
      { class: "dash-sub" },
      data.focus.length === 0
        ? "No focus time yet. It shows up here after a Focus session on your phone."
        : `${sessionsToday.length} ${sessionsToday.length === 1 ? "session" : "sessions"} today · ${DashboardData.formatDuration(week)} this week`,
    ),
    barChart(days, now, innerWidth),
  );
}

/** What the phone logged: recent workouts and, for each exercise, its heaviest weight over time. Read only here. */
function liftsCard(data, now, innerWidth) {
  const workouts = (data.lifts ?? []).filter((workout) => workout.exercises.length > 0);
  const heaviest = new Map();
  for (const workout of [...workouts].reverse()) {
    for (const { name, sets } of workout.exercises) {
      if (sets.length === 0) continue;
      heaviest.set(name, [...(heaviest.get(name) ?? []), Math.max(...sets.map((set) => set.weight))]);
    }
  }
  const exercises = [...heaviest].map(([name, values]) =>
    element(
      "div",
      {},
      element("p", { class: "dash-sub" }, `${name}: best ${Math.max(...values)} lb`),
      values.length > 1
        ? lineChart(values, `Heaviest ${name} in each workout`, { width: innerWidth, height: 56 })
        : null,
    ),
  );
  return element(
    "section",
    { class: "dash-card" },
    element("h2", {}, "Lifting"),
    workouts.length === 0
      ? element("p", { class: "dash-empty" }, "No lifts yet. Log them in the Lifting tab of the phone app.")
      : element(
          "ul",
          { class: "dash-list" },
          ...workouts
            .slice(0, 5)
            .map((workout) =>
              element(
                "li",
                {},
                element(
                  "span",
                  { class: "what" },
                  workout.exercises
                    .map(
                      ({ name, sets }) =>
                        `${name}: ${sets.map((set) => `${set.weight} × ${set.reps}`).join(", ")}`,
                    )
                    .join(" · "),
                  element("span", { class: "when" }, DashboardData.friendlyDay(workout.startedAt, now)),
                ),
              ),
            ),
        ),
    ...exercises,
  );
}

function jobsCard(data, now) {
  const company = field("company", {
    placeholder: "Company",
    required: true,
    maxLength: 100,
    autocomplete: "off",
  });
  const role = field("role", { placeholder: "Role (optional)", maxLength: 100, autocomplete: "off" });
  const weekStart = DashboardData.startOfWeek(now);
  const thisWeek = DashboardData.countSince(data.jobs, "appliedAt", weekStart);
  const form = element(
    "form",
    {
      class: "dash-form",
      onsubmit: (event) => {
        event.preventDefault();
        void change("jobs", async () => {
          await api("POST", "/api/dashboard/jobs", { company: company.value, role: role.value });
          delete state.drafts.company;
          delete state.drafts.role;
          state.data = await api("GET", "/api/dashboard");
        });
      },
    },
    company,
    role,
    element("button", { class: "dash-button", type: "submit", disabled: state.busy.has("jobs") }, "Add"),
  );
  return element(
    "section",
    { class: "dash-card" },
    element("h2", {}, "Job applications"),
    element(
      "div",
      { class: "dash-stats" },
      element(
        "div",
        { class: "dash-stat" },
        element("strong", {}, String(data.jobs.length)),
        element("span", {}, "total"),
      ),
      element(
        "div",
        { class: "dash-stat" },
        element("strong", {}, String(thisWeek)),
        element("span", {}, "this week"),
      ),
    ),
    form,
    errorLine("jobs"),
    data.jobs.length === 0
      ? element("p", { class: "dash-empty" }, "No applications yet. Add one above after you apply.")
      : element(
          "ul",
          { class: "dash-list" },
          ...data.jobs.slice(0, 10).map((job) =>
            element(
              "li",
              {},
              element(
                "span",
                { class: "what" },
                job.role ? `${job.company}: ${job.role}` : job.company,
                element("span", { class: "when" }, DashboardData.friendlyDay(job.appliedAt, now)),
              ),
              removeButton(`Remove the application to ${job.company}`, () => {
                if (!confirm(`Remove the application to ${job.company}?`)) return;
                void change("jobs", async () => {
                  await api("DELETE", `/api/dashboard/jobs/${job.id}`);
                  state.data = await api("GET", "/api/dashboard");
                });
              }),
            ),
          ),
        ),
  );
}

function zetamacCard(data, innerWidth) {
  const summary = DashboardData.zetamacSummary(data.zetamac);
  const score = field("score", {
    type: "number",
    inputMode: "numeric",
    min: 0,
    max: 1000,
    step: 1,
    placeholder: "Score",
    required: true,
  });
  const form = element(
    "form",
    {
      class: "dash-form",
      onsubmit: (event) => {
        event.preventDefault();
        void change("zetamac", async () => {
          await api("POST", "/api/dashboard/zetamac", { score: Number(score.value) });
          delete state.drafts.score;
          state.data = await api("GET", "/api/dashboard");
        });
      },
    },
    score,
    element(
      "button",
      { class: "dash-button", type: "submit", disabled: state.busy.has("zetamac") },
      "Add score",
    ),
  );
  const recent = DashboardData.recentZetamac(data.zetamac, ZETAMAC_SCORES_SHOWN);
  return element(
    "section",
    { class: "dash-card" },
    element("h2", {}, "Zetamac"),
    summary === null
      ? element("p", { class: "dash-empty" }, "No scores yet. Play a round, then add your score here.")
      : element(
          "div",
          { class: "dash-stats" },
          element(
            "div",
            { class: "dash-stat" },
            element("strong", {}, String(summary.best)),
            element("span", {}, "best"),
          ),
          element(
            "div",
            { class: "dash-stat" },
            element("strong", {}, String(summary.last)),
            element("span", {}, "last"),
          ),
          element(
            "div",
            { class: "dash-stat" },
            element("strong", {}, String(summary.averageOfLastFive)),
            element("span", {}, "average of last 5"),
          ),
        ),
    recent.length > 0
      ? lineChart(recent, `Your last ${recent.length} Zetamac scores`, {
          width: innerWidth,
          height: 88,
          area: true,
        })
      : null,
    form,
    errorLine("zetamac"),
    data.zetamac.length === 0
      ? null
      : element(
          "ul",
          { class: "dash-list" },
          ...data.zetamac.slice(0, 5).map((entry) =>
            element(
              "li",
              {},
              element(
                "span",
                { class: "what" },
                String(entry.score),
                element("span", { class: "when" }, DashboardData.friendlyDay(entry.playedAt, Date.now())),
              ),
              removeButton(`Remove the score ${entry.score}`, () => {
                if (!confirm(`Remove the score ${entry.score}?`)) return;
                void change("zetamac", async () => {
                  await api("DELETE", `/api/dashboard/zetamac/${entry.id}`);
                  state.data = await api("GET", "/api/dashboard");
                });
              }),
            ),
          ),
        ),
  );
}

async function refreshChess() {
  state.refreshingChess = true;
  state.messages.chess = "";
  draw();
  try {
    state.data = await api("POST", "/api/dashboard/chess/refresh");
  } catch (problem) {
    if (problem instanceof LoginNeeded) {
      showLogin("");
      return;
    }
    state.messages.chess = problem.message;
  }
  state.refreshingChess = false;
  draw();
}

function chessCard(data, innerWidth) {
  const tileGap = 12;
  const columns = Math.max(1, Math.floor((innerWidth + tileGap) / (150 + tileGap)));
  const tileChartWidth = Math.floor((innerWidth + tileGap) / columns - tileGap - 32);
  const { chess } = data;
  const name = field("chess_username", {
    placeholder: "chess.com username",
    required: true,
    maxLength: 25,
    autocomplete: "off",
    autocapitalize: "none",
    value: chess.username || "",
  });
  const form = element(
    "form",
    {
      class: "dash-form",
      onsubmit: (event) => {
        event.preventDefault();
        void change("chess", async () => {
          state.data = await api("PUT", "/api/dashboard/chess", { username: name.value });
          delete state.drafts.chess_username;
          void refreshChess();
        });
      },
    },
    name,
    element(
      "button",
      { class: "dash-button", type: "submit", disabled: state.busy.has("chess") },
      chess.username ? "Change" : "Save",
    ),
  );
  const ratings = chess.latest ? chess.latest.ratings : {};
  const shown = CHESS_MODES.filter(([mode]) => ratings[mode]);
  return element(
    "section",
    { class: "dash-card" },
    element("h2", {}, "Chess.com rating"),
    chess.username === null
      ? element(
          "p",
          { class: "dash-empty" },
          "Enter your chess.com username to see your ratings here. It is a public name, not a password.",
        )
      : shown.length === 0
        ? element(
            "p",
            { class: "dash-empty" },
            state.refreshingChess ? "Checking chess.com…" : "No ratings yet. Press Refresh.",
          )
        : element(
            "div",
            { class: "dash-ratings" },
            ...shown.map(([mode, label]) => {
              const series = DashboardData.ratingSeries(chess.history, mode);
              const moved = DashboardData.ratingChange(series);
              return element(
                "div",
                { class: "dash-rating" },
                element("span", { class: "dash-sub" }, label),
                element("strong", {}, String(ratings[mode].rating)),
                element(
                  "span",
                  { class: `dash-pill ${moved > 0 ? "up" : moved < 0 ? "down" : ""}` },
                  series.length < 2
                    ? "tracking starts today"
                    : `${moved > 0 ? "+" : ""}${moved} since ${series[0].day}`,
                ),
                ratings[mode].best === null
                  ? null
                  : element("span", { class: "best" }, `best ${ratings[mode].best}`),
                series.length > 1
                  ? lineChart(
                      series.map((point) => point.rating),
                      `${label} rating over time`,
                      { width: tileChartWidth, height: 44 },
                    )
                  : null,
              );
            }),
          ),
    form,
    chess.username === null
      ? null
      : element(
          "button",
          { class: "dash-button quiet", disabled: state.refreshingChess, onclick: () => void refreshChess() },
          state.refreshingChess ? "Checking…" : "Refresh",
        ),
    errorLine("chess"),
  );
}

let resizeTimer = 0;
window.addEventListener("resize", () => {
  clearTimeout(resizeTimer);
  resizeTimer = setTimeout(draw, 150);
});

void load();
