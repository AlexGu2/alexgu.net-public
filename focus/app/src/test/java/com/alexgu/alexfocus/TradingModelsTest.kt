package com.alexgu.alexfocus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TradingModelsTest {
    private val answer = """
        {"found":true,
         "books":[
           {"name":"vol_target_long:SPY","benchmarkName":"SPY buy and hold","comparedWithMoneyIn":false,
            "points":[{"date":"2026-11-25","equity":100000,"benchmark":100000},
                      {"date":"2026-12-03","equity":100664.96,"benchmark":103136.6}],
            "note":"missed 1 bar(s), order expired"},
           {"name":"dca_voo","benchmarkName":"Money put in","comparedWithMoneyIn":true,
            "points":[{"date":"2026-12-01","equity":499.88,"benchmark":500}],"note":""},
           {"name":"empty","benchmarkName":"x","comparedWithMoneyIn":false,"points":[],"note":""}],
         "lastRun":{"startedAt":"2026-12-03T15:30:01","failed":["kalshi FAILED"]},
         "autopilot":{"helperSeen":true,"lines":["firm ON (Ready); last run x"],"checkedAt":5000,
                      "lastResult":"","pending":{"wanted":"off","at":7000}}}
    """.trimIndent()

    @Test
    fun readsTheServersAnswerAndDropsBooksWithNoDays() {
        val trading = TradingJson.parse(answer)
        assertTrue(trading.found)
        assertEquals(listOf("vol_target_long:SPY", "dca_voo"), trading.books.map { it.name })
        assertEquals(BookPoint("2026-12-03", 100664.96, 103136.6), trading.books[0].points.last())
        assertEquals(listOf("kalshi FAILED"), trading.lastRun?.failed)
        val autopilot = trading.autopilot!!
        assertTrue(autopilot.isOn)
        assertEquals(AutopilotRequest("off", 7000), autopilot.pending)
    }

    @Test
    fun readsClaudeUsageWithAMissingWindow() {
        val trading = TradingJson.parse(
            """{"found":true,"books":[],"lastRun":null,"autopilot":null,
               "claudeUsage":{"fiveHour":{"usedPercent":23.5,"resetsAt":1000},"sevenDay":null,"savedAt":900}}""",
        )
        assertEquals(ClaudeUsage(UsageWindow(23.5, 1000), null, 900), trading.claudeUsage)
    }

    @Test
    fun saysHowLongUntilALimitResets() {
        assertEquals("in 40 min", TradingMath.until(40 * 60_000L, 0))
        assertEquals("in 2 h 5 min", TradingMath.until(125 * 60_000L, 0))
        assertEquals("in 3 days", TradingMath.until(72 * 3_600_000L, 0))
        assertEquals("in 0 min", TradingMath.until(0, 5_000))
    }

    @Test
    fun aServerWithoutTheSwitchOrAnyFilesStillReads() {
        val trading = TradingJson.parse("""{"found":false,"books":[],"lastRun":null,"autopilot":null}""")
        assertFalse(trading.found)
        assertNull(trading.lastRun)
        assertNull(trading.autopilot)
    }

    @Test
    fun returnsMatchTheWebsite() {
        val book = TradingJson.parse(answer).books[0]
        val summary = TradingMath.summary(book)
        assertEquals("+0.7%", TradingMath.percent(summary.bookReturn))
        assertEquals("+3.1%", TradingMath.percent(summary.benchmarkReturn))
        assertEquals("−2.5%", TradingMath.percent(summary.difference))
        assertEquals(-1, TradingMath.sign(summary.difference))
    }

    @Test
    fun theDcaBookIsMeasuredAgainstTheMoneyPutIn() {
        val summary = TradingMath.summary(TradingJson.parse(answer).books[1])
        assertEquals("0.0%", TradingMath.percent(summary.bookReturn))
        assertEquals(0, TradingMath.sign(summary.bookReturn))
    }
}
