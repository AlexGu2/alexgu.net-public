"use strict";

/*
 * The dashboard's Trading tab: one card per paper-trading book from Alex's trading research project, with its
 * value, its return since it started, the same for what it is compared with, and a chart of both. It only reads
 * /api/trading; the trading project's own files are never changed from here. Reloads itself every minute.
 */

const root = document.getElementById("trading");
const REFRESH_SECONDS = 60;
const WAITING_REFRESH_SECONDS = 10;
const SVG_NAMESPACE = "http://www.w3.org/2000/svg";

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

function svgElement(tag, attributes = {}, ...children) {
  const node = document.createElementNS(SVG_NAMESPACE, tag);
  for (const [name, value] of Object.entries(attributes)) node.setAttribute(name, String(value));
  node.append(...children);
  return node;
}

async function api(path, body) {
  const response = await fetch(path, {
    credentials: "same-origin",
    ...(body === undefined ? {} : { method: "POST", body: JSON.stringify(body) }),
  });
  if (response.status === 401) throw new LoginNeeded();
  const answer = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(answer.error || `The server answered with code ${response.status}.`);
  return answer;
}

const dollars = new Intl.NumberFormat(undefined, { style: "currency", currency: "USD" });

/** "+1.4%" or "−0.2%", one decimal, with the sign always shown. */
function percent(fraction) {
  const text = `${Math.abs(fraction * 100).toFixed(1)}%`;
  if (text === "0.0%") return text;
  return `${fraction > 0 ? "+" : "−"}${text}`;
}

/** Green for a gain, red for a loss, nothing for flat: the only colours on the page that mean something. */
function signClass(fraction) {
  if (Math.abs(fraction) < 0.0005) return "";
  return fraction > 0 ? "trading-gain" : "trading-loss";
}

/** A book's numbers: where it and its comparison started and are now. */
function summary(book) {
  const first = book.points[0];
  const last = book.points[book.points.length - 1];
  if (book.comparedWithMoneyIn) {
    const gain = last.benchmark > 0 ? last.equity / last.benchmark - 1 : 0;
    return { last, bookReturn: gain, benchmarkReturn: 0, difference: gain };
  }
  const bookReturn = last.equity / first.equity - 1;
  const benchmarkReturn = last.benchmark / first.benchmark - 1;
  return { last, bookReturn, benchmarkReturn, difference: bookReturn - benchmarkReturn };
}

function numberRow(label, value, valueClass = "") {
  return element(
    "div",
    { class: "trading-row" },
    element("span", {}, label),
    element("span", { class: `trading-number ${valueClass}` }, value),
  );
}

/**
 * The book and its comparison over time, on one scale. Market comparisons are rescaled to start at the book's
 * starting value; the DCA book is drawn against the money put in, as it is.
 */
function chart(book, width) {
  const height = 140;
  const pad = 10;
  const scale = book.comparedWithMoneyIn ? 1 : book.points[0].equity / book.points[0].benchmark;
  const equity = book.points.map((point) => point.equity);
  const benchmark = book.points.map((point) => point.benchmark * scale);
  const low = Math.min(...equity, ...benchmark);
  const high = Math.max(...equity, ...benchmark);
  const span = high - low || 1;
  const x = (index) =>
    book.points.length === 1 ? width / 2 : pad + (index * (width - 2 * pad)) / (book.points.length - 1);
  const y = (value) => height - pad - ((value - low) / span) * (height - 2 * pad);
  const line = (values, kind) =>
    values.length > 1
      ? svgElement("polyline", {
          class: `trading-line ${kind}`,
          points: values.map((value, index) => `${x(index)},${y(value)}`).join(" "),
        })
      : svgElement("circle", { class: `trading-dot ${kind}`, cx: x(0), cy: y(values[0]), r: 4 });
  return svgElement(
    "svg",
    {
      class: "trading-chart",
      width,
      height,
      viewBox: `0 0 ${width} ${height}`,
      role: "img",
      "aria-label": `${book.name} against ${book.benchmarkName}, ${book.points.length} days`,
    },
    line(benchmark, "benchmark"),
    line(equity, "book"),
  );
}

function bookCard(book, width) {
  const { last, bookReturn, benchmarkReturn, difference } = summary(book);
  const first = book.points[0];
  return element(
    "section",
    { class: "dash-card" },
    element("h2", {}, book.name),
    element("p", { class: "trading-big" }, dollars.format(last.equity)),
    book.comparedWithMoneyIn
      ? element(
          "div",
          {},
          numberRow("Money put in", dollars.format(last.benchmark)),
          numberRow("Gain on money put in", percent(bookReturn), signClass(bookReturn)),
        )
      : element(
          "div",
          {},
          numberRow(`Return since ${first.date}`, percent(bookReturn), signClass(bookReturn)),
          numberRow(book.benchmarkName, percent(benchmarkReturn), signClass(benchmarkReturn)),
          numberRow("Difference", percent(difference), signClass(difference)),
        ),
    element(
      "p",
      { class: "trading-chart-title" },
      `${book.comparedWithMoneyIn ? "Value" : "Equity"} (blue) vs ${book.benchmarkName} (grey)`,
    ),
    chart(book, width),
    element(
      "p",
      { class: "trading-chart-dates" },
      element("span", {}, first.date),
      element("span", {}, last.date),
    ),
    book.note ? element("p", { class: "trading-note" }, `Latest note: ${book.note}`) : null,
  );
}

function runCard(lastRun) {
  return element(
    "section",
    { class: "dash-card" },
    element("h2", {}, "Daily run"),
    lastRun === null
      ? element("p", { class: "trading-note" }, "No daily run logged yet.")
      : element(
          "div",
          {},
          numberRow("Last run started", lastRun.startedAt.replace("T", " ")),
          lastRun.failed.length === 0
            ? numberRow("Problems", "None")
            : element(
                "div",
                {},
                numberRow("Problems", `${lastRun.failed.length} FAILED`, "trading-loss"),
                element(
                  "ul",
                  { class: "trading-failed" },
                  ...lastRun.failed.map((line) => element("li", {}, line)),
                ),
              ),
        ),
  );
}

/** What the page is waiting on or last heard from the autopilot switch. */
const switchState = { asking: null, message: "" };

/**
 * The research autopilot's switch. The server only leaves a request; a helper running as Alex on the PC carries it
 * out within a minute, so the card says when a request is still waiting. Both directions need a second, confirm tap.
 */
function autopilotCard(autopilot) {
  const card = element("section", { class: "dash-card" }, element("h2", {}, "Research autopilot"));
  if (autopilot === null || autopilot === undefined) {
    card.append(element("p", { class: "trading-note" }, "The switch is not set up on this server."));
    return card;
  }
  const statusText = autopilot.lines.join(" ");
  const isOn = /firm ON/.test(statusText);
  if (!autopilot.helperSeen) {
    card.append(
      element(
        "p",
        { class: "trading-note" },
        "The helper on the PC has not reported yet. Run setup-autopilot-helper.cmd there once.",
      ),
    );
  } else {
    card.append(
      numberRow("Now", isOn ? "On" : "Off"),
      element("p", { class: "trading-note" }, statusText),
      numberRow(
        "Checked",
        autopilot.checkedAt === null ? "never" : new Date(autopilot.checkedAt).toLocaleTimeString(),
      ),
    );
    if (autopilot.lastResult)
      card.append(element("p", { class: "trading-note" }, `Last switch: ${autopilot.lastResult}`));
  }
  if (autopilot.pending !== null) {
    card.append(
      element(
        "p",
        { class: "trading-note" },
        `Waiting for the PC to turn it ${autopilot.pending.wanted} (up to a minute).`,
      ),
    );
    return card;
  }
  const wanted = isOn ? "off" : "on";
  if (switchState.asking === wanted) {
    card.append(
      element(
        "p",
        { class: "trading-note" },
        wanted === "on"
          ? "Turn the autopilot on? It runs a research round every 5 hours on your Claude plan until you turn it off."
          : "Turn the autopilot off? A round that is running now is stopped.",
      ),
      element(
        "div",
        { class: "dash-form" },
        element(
          "button",
          { class: "dash-button", onclick: () => sendSwitch(wanted) },
          `Yes, turn it ${wanted}`,
        ),
        element(
          "button",
          {
            class: "dash-button quiet",
            onclick: () => {
              switchState.asking = null;
              void load();
            },
          },
          "Cancel",
        ),
      ),
    );
  } else {
    card.append(
      element(
        "div",
        { class: "dash-form" },
        element(
          "button",
          {
            class: "dash-button",
            onclick: () => {
              switchState.asking = wanted;
              void load();
            },
          },
          isOn ? "Turn off…" : "Turn on…",
        ),
      ),
    );
  }
  if (switchState.message) card.append(element("p", { class: "dash-error" }, switchState.message));
  return card;
}

async function sendSwitch(wanted) {
  switchState.asking = null;
  switchState.message = "";
  try {
    await api("/api/trading/autopilot", { wanted });
  } catch (problem) {
    switchState.message = problem.message;
  }
  await load();
}

/** "in 2 h 5 min", "in 40 min": how long until a time, for when a limit starts over. */
function until(time, now) {
  const minutes = Math.max(0, Math.round((time - now) / 60000));
  if (minutes < 60) return `in ${minutes} min`;
  const hours = Math.floor(minutes / 60);
  if (hours < 48) return `in ${hours} h ${minutes % 60} min`;
  return `in ${Math.round(hours / 24)} days`;
}

/** Claude plan usage: the 5-hour and weekly limits, as Claude Code's status line last reported them. */
function usageCard(usage) {
  const card = element("section", { class: "dash-card" }, element("h2", {}, "Claude usage"));
  if (usage === null || usage === undefined) {
    card.append(
      element(
        "p",
        { class: "trading-note" },
        "No usage saved yet. It appears after you next use Claude Code on the PC.",
      ),
    );
    return card;
  }
  const now = Date.now();
  const windows = [
    ["5-hour limit", usage.fiveHour],
    ["Weekly limit", usage.sevenDay],
  ];
  for (const [label, window] of windows) {
    if (window === null) continue;
    // A window whose reset time has passed has started over; the saved percent no longer applies.
    if (window.resetsAt <= now) {
      card.append(numberRow(label, "Reset since"));
      continue;
    }
    const resets = new Date(window.resetsAt);
    const when = resets.toLocaleString(undefined, { weekday: "short", hour: "numeric", minute: "2-digit" });
    card.append(
      numberRow(
        label,
        `${window.usedPercent.toFixed(0)}% used`,
        window.usedPercent >= 90 ? "trading-loss" : "",
      ),
      element("p", { class: "trading-note" }, `Resets ${when} (${until(window.resetsAt, now)})`),
    );
  }
  card.append(
    element(
      "p",
      { class: "trading-note" },
      `Updated ${new Date(usage.savedAt).toLocaleString()}. It refreshes while Claude Code is open on the PC.`,
    ),
  );
  return card;
}

/** Turns **bold**, `code` and _italic_ in one line of the report into elements, as text only (never HTML). */
function inline(text) {
  const parts = [];
  const pattern = /\*\*(.+?)\*\*|`(.+?)`|(?<![A-Za-z0-9])_(.+?)_(?![A-Za-z0-9])/g;
  let last = 0;
  for (const match of text.matchAll(pattern)) {
    if (match.index > last) parts.push(text.slice(last, match.index));
    if (match[1] !== undefined) parts.push(element("strong", {}, match[1]));
    else if (match[2] !== undefined) parts.push(element("code", {}, match[2]));
    else parts.push(element("em", {}, match[3]));
    last = match.index + match[0].length;
  }
  if (last < text.length) parts.push(text.slice(last));
  return parts;
}

function tableCells(line) {
  return line
    .trim()
    .replace(/^\|/, "")
    .replace(/\|$/, "")
    .split("|")
    .map((cell) => cell.trim());
}

/** The research firm's own results/REPORT.md, drawn from its Markdown: headings, lists, tables and paragraphs. */
function reportCard(markdown) {
  const card = element("section", { class: "dash-card trading-report" });
  const lines = markdown.split(/\r?\n/);
  let index = 0;
  while (index < lines.length) {
    const line = lines[index];
    const heading = /^(#{1,3})\s+(.*)$/.exec(line);
    if (heading) {
      card.append(element(heading[1].length === 1 ? "h2" : "h3", {}, ...inline(heading[2])));
      index += 1;
    } else if (/^\s*[-*]\s+/.test(line)) {
      const list = element("ul");
      while (index < lines.length && /^\s*[-*]\s+/.test(lines[index])) {
        list.append(element("li", {}, ...inline(lines[index].replace(/^\s*[-*]\s+/, ""))));
        index += 1;
      }
      card.append(list);
    } else if (line.trim().startsWith("|")) {
      const rows = [];
      while (index < lines.length && lines[index].trim().startsWith("|")) {
        rows.push(lines[index]);
        index += 1;
      }
      const table = element("table");
      const body = rows.filter((row) => !/^\s*\|[\s|:-]+\|\s*$/.test(row));
      body.forEach((row, rowIndex) => {
        const tag = rowIndex === 0 ? "th" : "td";
        table.append(element("tr", {}, ...tableCells(row).map((cell) => element(tag, {}, ...inline(cell)))));
      });
      card.append(element("div", { class: "trading-report-table" }, table));
    } else if (line.trim() === "") {
      index += 1;
    } else {
      card.append(element("p", {}, ...inline(line)));
      index += 1;
    }
  }
  return card;
}

function header() {
  return element(
    "header",
    { class: "dash-header" },
    element(
      "div",
      {},
      element("h1", {}, "Trading"),
      element("p", { class: "dash-date" }, "Paper books and the research autopilot"),
    ),
    element(
      "nav",
      { class: "dash-links" },
      element("a", { class: "dash-link", href: "/dashboard" }, "Dashboard"),
    ),
  );
}

function draw(report) {
  const width = Math.max(200, Math.min(root.clientWidth, 720) - 40);
  const page = element("div", { class: "dash-page" }, header());
  if (!report.found) {
    page.append(
      element(
        "section",
        { class: "dash-card" },
        element("p", { class: "trading-note" }, "No data yet: the trading project's files were not found."),
      ),
    );
  } else {
    page.append(autopilotCard(report.autopilot));
    page.append(usageCard(report.claudeUsage));
    if (report.report) page.append(reportCard(report.report));
    page.append(runCard(report.lastRun));
    if (report.books.length === 0) {
      page.append(
        element(
          "section",
          { class: "dash-card" },
          element("p", { class: "trading-note" }, "No paper books yet."),
        ),
      );
    }
    for (const book of report.books) page.append(bookCard(book, width));
    page.append(
      element(
        "p",
        { class: "trading-footer" },
        `Updated ${new Date().toLocaleTimeString()}. A few weeks of paper trading prove nothing either way.`,
      ),
    );
  }
  root.replaceChildren(page);
}

let refreshTimer = null;

async function load() {
  clearTimeout(refreshTimer);
  let seconds = REFRESH_SECONDS;
  try {
    const report = await api("/api/trading");
    draw(report);
    // While a switch request waits for the PC, look again sooner, so the result shows up quickly.
    if (report.autopilot?.pending) seconds = WAITING_REFRESH_SECONDS;
  } catch (problem) {
    const page = element("div", { class: "dash-page" }, header());
    page.append(
      problem instanceof LoginNeeded
        ? element(
            "p",
            { class: "notice" },
            "Log in on the ",
            element("a", { href: "/dashboard" }, "Dashboard"),
            " first, then come back.",
          )
        : element("p", { class: "notice" }, `The trading results could not load: ${problem.message}`),
    );
    root.replaceChildren(page);
    if (problem instanceof LoginNeeded) return;
  }
  refreshTimer = setTimeout(load, seconds * 1000);
}

void load();
