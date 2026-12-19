// A Claude Code status line that also saves your plan usage for the dashboard. Claude Code runs it with a JSON
// description of the session on stdin; for Pro, Max and Ultra plans that includes `rate_limits` (the 5-hour and
// weekly limits: percent used and when each resets). This saves just those numbers, with the time, to usage.json
// in the server's autopilot folder, and prints a short line like "5h 23% · week 41%".
//
// In ~/.claude/settings.json:
//   "statusLine": { "type": "command", "command": "node \"C:\\AlexPhotos\\server\\claude-usage-statusline.cjs\"" }
// Set ALEX_USAGE_FILE to save somewhere else.
"use strict";

const fs = require("node:fs");
const path = require("node:path");

const usageFile = process.env.ALEX_USAGE_FILE || "C:\\AlexPhotosData\\autopilot\\usage.json";

/** Only the two plan windows, and only numbers: nothing else from the session leaves this script. */
function windowFrom(value) {
  if (value === null || typeof value !== "object") return null;
  const used = Number(value.used_percentage);
  const resets = Number(value.resets_at);
  if (!Number.isFinite(used) || !Number.isFinite(resets)) return null;
  return { usedPercent: used, resetsAt: resets * 1000 };
}

function save(input) {
  const limits = input && input.rate_limits;
  if (!limits) return null;
  const usage = {
    fiveHour: windowFrom(limits.five_hour),
    sevenDay: windowFrom(limits.seven_day),
    savedAt: Date.now(),
  };
  if (usage.fiveHour === null && usage.sevenDay === null) return null;
  try {
    fs.mkdirSync(path.dirname(usageFile), { recursive: true });
    fs.writeFileSync(`${usageFile}.part`, JSON.stringify(usage));
    fs.renameSync(`${usageFile}.part`, usageFile);
  } catch {
    // The status line must still show even if the file cannot be written.
  }
  return usage;
}

let text = "";
process.stdin.setEncoding("utf8");
process.stdin.on("data", (chunk) => (text += chunk));
process.stdin.on("end", () => {
  let input = null;
  try {
    input = JSON.parse(text);
  } catch {
    input = null;
  }
  const usage = save(input);
  const parts = [];
  if (usage?.fiveHour) parts.push(`5h ${Math.round(usage.fiveHour.usedPercent)}%`);
  if (usage?.sevenDay) parts.push(`week ${Math.round(usage.sevenDay.usedPercent)}%`);
  const model = input?.model?.display_name;
  process.stdout.write([model, ...parts].filter(Boolean).join(" · "));
});
