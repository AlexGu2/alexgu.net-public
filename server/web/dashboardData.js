"use strict";

/*
 * The arithmetic behind the dashboard: which day a focus session belongs to, how long today's focus was, how
 * many applications this week, the best Zetamac score, a chess rating over time. No page, no network, so it can
 * be tested on its own. Days are the viewer's own calendar days (the browser's time zone).
 */
const DashboardData = (() => {
  const DAY_MILLISECONDS = 24 * 60 * 60 * 1000;

  function pad(number) {
    return String(number).padStart(2, "0");
  }

  /** The calendar day a moment falls on, like "2026-11-16". */
  function dayKey(time) {
    const date = new Date(time);
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
  }

  /** Midnight at the start of the day a moment falls on. */
  function startOfDay(time) {
    const date = new Date(time);
    return new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime();
  }

  /** The day `count` days before the day of `time`, as midnight. Steps by calendar day, so clock changes cannot skip one. */
  function daysBefore(time, count) {
    const date = new Date(time);
    return new Date(date.getFullYear(), date.getMonth(), date.getDate() - count).getTime();
  }

  /** Seconds of Focus mode on each of the last `days` days, oldest first, with 0 for days with none. */
  function focusByDay(sessions, days, now) {
    const totals = new Map();
    for (const session of sessions) {
      const key = dayKey(session.startedAt);
      totals.set(key, (totals.get(key) || 0) + session.seconds);
    }
    const result = [];
    for (let back = days - 1; back >= 0; back -= 1) {
      const start = daysBefore(now, back);
      const key = dayKey(start);
      result.push({ day: key, start, seconds: totals.get(key) || 0 });
    }
    return result;
  }

  function todaySeconds(sessions, now) {
    const today = dayKey(now);
    return sessions
      .filter((session) => dayKey(session.startedAt) === today)
      .reduce((total, session) => total + session.seconds, 0);
  }

  /** "1h 25m", "25m", "0m". Seconds are dropped: under a minute reads as "0m". */
  function formatDuration(seconds) {
    const minutes = Math.floor(seconds / 60);
    if (minutes < 60) return `${minutes}m`;
    const rest = minutes % 60;
    return rest === 0 ? `${Math.floor(minutes / 60)}h` : `${Math.floor(minutes / 60)}h ${rest}m`;
  }

  /** Monday 00:00 of the week `now` is in. */
  function startOfWeek(now) {
    const date = new Date(now);
    const sinceMonday = (date.getDay() + 6) % 7;
    return new Date(date.getFullYear(), date.getMonth(), date.getDate() - sinceMonday).getTime();
  }

  function countSince(items, field, since) {
    return items.filter((item) => item[field] >= since).length;
  }

  /** The best score, the newest one, and the average of the newest five (rounded to one decimal), or null with no scores. */
  function zetamacSummary(scores) {
    if (scores.length === 0) return null;
    const newestFirst = [...scores].sort((a, b) => b.playedAt - a.playedAt || b.id - a.id);
    const lastFive = newestFirst.slice(0, 5);
    const average = lastFive.reduce((total, entry) => total + entry.score, 0) / lastFive.length;
    return {
      best: Math.max(...scores.map((entry) => entry.score)),
      last: newestFirst[0].score,
      averageOfLastFive: Math.round(average * 10) / 10,
    };
  }

  /** The newest `count` scores, oldest first, ready to draw left to right. */
  function recentZetamac(scores, count) {
    return [...scores]
      .sort((a, b) => a.playedAt - b.playedAt || a.id - b.id)
      .slice(-count)
      .map((entry) => entry.score);
  }

  /** One rating per day for a kind of game, oldest first. */
  function ratingSeries(history, mode) {
    return history
      .filter((entry) => entry.mode === mode)
      .map((entry) => ({ day: entry.day, rating: entry.rating }));
  }

  /** How a rating moved since the first one saved: +12, -5, or 0. */
  function ratingChange(series) {
    if (series.length < 2) return 0;
    return series[series.length - 1].rating - series[0].rating;
  }

  /** "Today", "Yesterday", or "Nov 14", for the list of applications. */
  function friendlyDay(time, now) {
    if (dayKey(time) === dayKey(now)) return "Today";
    if (dayKey(time) === dayKey(daysBefore(now, 1))) return "Yesterday";
    return new Date(time).toLocaleDateString(undefined, { month: "short", day: "numeric" });
  }

  return {
    DAY_MILLISECONDS,
    dayKey,
    startOfDay,
    daysBefore,
    focusByDay,
    todaySeconds,
    formatDuration,
    startOfWeek,
    countSince,
    zetamacSummary,
    recentZetamac,
    ratingSeries,
    ratingChange,
    friendlyDay,
  };
})();
