package com.alexgu.alexfocus

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DashboardMathTest {
    private val zone = ZoneId.of("America/Chicago")

    private fun at(month: Int, day: Int, hour: Int = 12): Long =
        ZonedDateTime.of(2026, month, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()

    private val now = at(11, 16, 15) // Monday 16 November 2026, 3 pm

    private fun session(id: String, startedAt: Long, seconds: Int) = FocusSession(id, startedAt, seconds, seconds)

    @Test
    fun addsUpFocusTimePerDayWithZeroForQuietDays() {
        val sessions = listOf(
            session("a", at(11, 16, 9), 1500),
            session("b", at(11, 16, 13), 900),
            session("c", at(11, 14, 20), 600),
        )
        val days = DashboardMath.focusByDay(sessions, 4, now, zone)
        assertEquals(
            listOf(
                LocalDate.of(2026, 11, 13) to 0,
                LocalDate.of(2026, 11, 14) to 600,
                LocalDate.of(2026, 11, 15) to 0,
                LocalDate.of(2026, 11, 16) to 2400,
            ),
            days.map { it.day to it.seconds },
        )
    }

    @Test
    fun goesBackAcrossAMonthEnd() {
        val days = DashboardMath.focusByDay(emptyList(), 3, at(12, 1, 10), zone)
        assertEquals(listOf("2026-11-29", "2026-11-30", "2026-12-01"), days.map { it.day.toString() })
    }

    @Test
    fun aLateNightSessionCountsForThatEveningNotTheNextDay() {
        val sessions = listOf(session("late", ZonedDateTime.of(2026, 11, 15, 23, 30, 0, 0, zone).toInstant().toEpochMilli(), 600))
        assertEquals(0, DashboardMath.todaySeconds(sessions, now, zone))
        assertEquals(600, DashboardMath.focusByDay(sessions, 2, now, zone)[0].seconds)
    }

    @Test
    fun countsTodaysSessionsAndTime() {
        val sessions = listOf(
            session("a", at(11, 16, 8), 1200),
            session("b", at(11, 16, 11), 300),
            session("y", at(11, 15, 22), 5000),
        )
        assertEquals(1500, DashboardMath.todaySeconds(sessions, now, zone))
        assertEquals(2, DashboardMath.sessionsToday(sessions, now, zone))
    }

    @Test
    fun theWeekStartsOnMondayEvenWhenTodayIsSunday() {
        val sessions = listOf(session("sun", at(11, 15, 10), 100), session("mon", at(11, 16, 10), 200), session("wed", at(11, 18, 10), 300))
        assertEquals(200, DashboardMath.weekSeconds(sessions.take(2), at(11, 16, 15), zone))
        assertEquals(500, DashboardMath.weekSeconds(sessions, at(11, 22, 23), zone))
    }

    @Test
    fun showsDurationsInHoursAndMinutes() {
        assertEquals("0m", DashboardMath.formatDuration(59))
        assertEquals("25m", DashboardMath.formatDuration(25 * 60))
        assertEquals("1h", DashboardMath.formatDuration(3600))
        assertEquals("1h 25m", DashboardMath.formatDuration(85 * 60 + 30))
    }

    @Test
    fun countsApplicationsThisWeek() {
        val jobs = listOf(Job(1, "A", "", at(11, 16, 9)), Job(2, "B", "", at(11, 15, 9)), Job(3, "C", "", at(11, 10, 9)))
        assertEquals(1, DashboardMath.jobsThisWeek(jobs, now, zone))
    }

    @Test
    fun summarisesZetamacScores() {
        assertNull(DashboardMath.zetamacSummary(emptyList()))
        val scores = listOf(
            ZetamacScore(1, 30, at(11, 1)),
            ZetamacScore(2, 50, at(11, 2)),
            ZetamacScore(3, 40, at(11, 10)),
            ZetamacScore(4, 42, at(11, 11)),
            ZetamacScore(5, 44, at(11, 12)),
            ZetamacScore(6, 46, at(11, 13)),
            ZetamacScore(7, 48, at(11, 14)),
        )
        // The newest five are 40, 42, 44, 46 and 48, which average 44. The older 50 only counts as the best.
        assertEquals(ZetamacSummary(best = 50, last = 48, averageOfLastFive = 44.0), DashboardMath.zetamacSummary(scores))
    }

    @Test
    fun roundsTheZetamacAverageToOneDecimal() {
        val scores = listOf(ZetamacScore(1, 41, 1), ZetamacScore(2, 47, 2), ZetamacScore(3, 45, 3))
        assertEquals(44.3, DashboardMath.zetamacSummary(scores)!!.averageOfLastFive, 0.0001)
    }

    @Test
    fun listsTheNewestScoresOldestFirst() {
        val scores = listOf(ZetamacScore(3, 40, 3), ZetamacScore(1, 30, 1), ZetamacScore(2, 35, 2))
        assertEquals(listOf(35, 40), DashboardMath.recentZetamac(scores, 2))
    }

    @Test
    fun followsOneKindOfChessGameAndSaysHowFarItMoved() {
        val history = listOf(
            ChessSnapshot("2026-11-14", "rapid", 700),
            ChessSnapshot("2026-11-14", "blitz", 600),
            ChessSnapshot("2026-11-16", "rapid", 712),
        )
        assertEquals(12, DashboardMath.ratingChange(DashboardMath.ratingSeries(history, "rapid")))
        assertEquals(0, DashboardMath.ratingChange(DashboardMath.ratingSeries(history, "blitz")))
        assertEquals(0, DashboardMath.ratingChange(emptyList()))
    }

    @Test
    fun saysTodayAndYesterdayForRecentDays() {
        assertEquals("Today", DashboardMath.friendlyDay(at(11, 16, 9), now, zone))
        assertEquals("Yesterday", DashboardMath.friendlyDay(at(11, 15, 23), now, zone))
        assertEquals("Nov 10", DashboardMath.friendlyDay(at(11, 10, 9), now, zone).replace("Nov. ", "Nov "))
    }

    @Test
    fun countsASessionOnceWhenTheServerAndThePhoneBothHaveIt() {
        val fromServer = listOf(session("a", 1, 60), session("b", 2, 60))
        val onPhone = listOf(session("b", 2, 60), session("c", 3, 60))
        assertEquals(listOf("a", "b", "c"), DashboardMath.mergeFocus(fromServer, onPhone).map { it.id })
    }
}
