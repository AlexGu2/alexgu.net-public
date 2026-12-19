package com.alexgu.alexfocus

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

data class DayTotal(val day: LocalDate, val seconds: Int)

data class ZetamacSummary(val best: Int, val last: Int, val averageOfLastFive: Double)

/** The arithmetic behind the dashboard screens: days are the phone's own calendar days. */
object DashboardMath {
    private fun dayOf(time: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

    /** Focus seconds on each of the last [days] days, oldest first, with 0 for days with none. */
    fun focusByDay(
        sessions: List<FocusSession>,
        days: Int,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<DayTotal> {
        val totals = sessions.groupBy { dayOf(it.startedAt, zone) }.mapValues { entry -> entry.value.sumOf { it.seconds } }
        val today = dayOf(now, zone)
        return (days - 1 downTo 0).map { back ->
            val day = today.minusDays(back.toLong())
            DayTotal(day, totals[day] ?: 0)
        }
    }

    fun todaySeconds(sessions: List<FocusSession>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        val today = dayOf(now, zone)
        return sessions.filter { dayOf(it.startedAt, zone) == today }.sumOf { it.seconds }
    }

    fun sessionsToday(sessions: List<FocusSession>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        val today = dayOf(now, zone)
        return sessions.count { dayOf(it.startedAt, zone) == today }
    }

    /** Focus seconds since Monday of this week. */
    fun weekSeconds(sessions: List<FocusSession>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        val monday = dayOf(now, zone).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return sessions.filter { !dayOf(it.startedAt, zone).isBefore(monday) }.sumOf { it.seconds }
    }

    /** "1h 25m", "25m", "0m". Under a minute reads as "0m". */
    fun formatDuration(seconds: Int): String {
        val minutes = seconds / 60
        if (minutes < 60) return "${minutes}m"
        val rest = minutes % 60
        return if (rest == 0) "${minutes / 60}h" else "${minutes / 60}h ${rest}m"
    }

    fun jobsThisWeek(jobs: List<Job>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        val monday = dayOf(now, zone).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return jobs.count { !dayOf(it.appliedAt, zone).isBefore(monday) }
    }

    /** Best, newest, and the average of the newest five (one decimal); null with no scores. */
    fun zetamacSummary(scores: List<ZetamacScore>): ZetamacSummary? {
        if (scores.isEmpty()) return null
        val newestFirst = scores.sortedWith(compareByDescending<ZetamacScore> { it.playedAt }.thenByDescending { it.id })
        val lastFive = newestFirst.take(5)
        val average = lastFive.sumOf { it.score }.toDouble() / lastFive.size
        return ZetamacSummary(scores.maxOf { it.score }, newestFirst.first().score, Math.round(average * 10) / 10.0)
    }

    /** The newest [count] scores, oldest first, ready to draw left to right. */
    fun recentZetamac(scores: List<ZetamacScore>, count: Int): List<Int> =
        scores.sortedWith(compareBy<ZetamacScore> { it.playedAt }.thenBy { it.id }).takeLast(count).map { it.score }

    fun ratingSeries(history: List<ChessSnapshot>, mode: String): List<ChessSnapshot> = history.filter { it.mode == mode }

    /** How a rating moved since the first one saved. */
    fun ratingChange(series: List<ChessSnapshot>): Int = if (series.size < 2) 0 else series.last().rating - series.first().rating

    /** "Today", "Yesterday", or "Nov 14", for the lists of applications and scores. */
    fun friendlyDay(time: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val day = dayOf(time, zone)
        val today = dayOf(now, zone)
        return when (day) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> day.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
        }
    }

    /** Sessions from the server plus any not yet sent, each counted once (by id). */
    fun mergeFocus(fromServer: List<FocusSession>, onPhone: List<FocusSession>): List<FocusSession> =
        (fromServer + onPhone).distinctBy { it.id }
}
