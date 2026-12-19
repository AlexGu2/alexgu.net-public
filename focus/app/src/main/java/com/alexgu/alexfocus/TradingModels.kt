package com.alexgu.alexfocus

import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/** One day of a paper-trading book: its value and the value of what it is compared with, in dollars. */
data class BookPoint(val date: String, val equity: Double, val benchmark: Double)

data class Book(
    val name: String,
    val benchmarkName: String,
    /** True for the DCA book, compared with the money put in rather than a market. */
    val comparedWithMoneyIn: Boolean,
    val points: List<BookPoint>,
    val note: String,
)

data class LastRun(val startedAt: String, val failed: List<String>)

data class AutopilotRequest(val wanted: String, val at: Long)

/** The research autopilot as the helper on the PC last reported it. */
data class Autopilot(
    val helperSeen: Boolean,
    val lines: List<String>,
    val checkedAt: Long?,
    val lastResult: String,
    val pending: AutopilotRequest?,
) {
    val isOn: Boolean get() = lines.any { "firm ON" in it }
}

/** One Claude plan limit: percent used, and when it starts over (ms since 1970). */
data class UsageWindow(val usedPercent: Double, val resetsAt: Long)

/** Claude plan usage as Claude Code's status line last reported it on the PC. */
data class ClaudeUsage(val fiveHour: UsageWindow?, val sevenDay: UsageWindow?, val savedAt: Long)

/** What /api/trading answers: the trading research project's paper books, last daily run and autopilot. */
data class Trading(
    val found: Boolean,
    val books: List<Book>,
    val lastRun: LastRun?,
    val autopilot: Autopilot?,
    val claudeUsage: ClaudeUsage? = null,
)

/** A book's headline numbers, as fractions: 0.012 is +1.2%. */
data class BookSummary(val last: BookPoint, val bookReturn: Double, val benchmarkReturn: Double, val difference: Double)

object TradingMath {
    fun summary(book: Book): BookSummary {
        val first = book.points.first()
        val last = book.points.last()
        if (book.comparedWithMoneyIn) {
            val gain = if (last.benchmark > 0) last.equity / last.benchmark - 1 else 0.0
            return BookSummary(last, gain, 0.0, gain)
        }
        val bookReturn = last.equity / first.equity - 1
        val benchmarkReturn = last.benchmark / first.benchmark - 1
        return BookSummary(last, bookReturn, benchmarkReturn, bookReturn - benchmarkReturn)
    }

    /** "+1.4%" or "−0.2%", one decimal, the sign always shown except on 0.0%. */
    fun percent(fraction: Double): String {
        val text = "%.1f%%".format(abs(fraction * 100))
        if (text == "0.0%") return text
        return (if (fraction > 0) "+" else "−") + text
    }

    /** 1 for a gain worth showing in green, -1 for a loss in red, 0 for flat. */
    fun sign(fraction: Double): Int = if (abs(fraction) < 0.0005) 0 else if (fraction > 0) 1 else -1

    fun dollars(amount: Double): String = "$%,.2f".format(amount)

    /** "in 40 min", "in 2 h 5 min", "in 3 days": how long until a limit starts over. */
    fun until(time: Long, now: Long): String {
        val minutes = ((time - now) / 60_000.0).let { Math.round(it) }.coerceAtLeast(0)
        if (minutes < 60) return "in $minutes min"
        val hours = minutes / 60
        if (hours < 48) return "in $hours h ${minutes % 60} min"
        return "in ${Math.round(hours / 24.0)} days"
    }
}

object TradingJson {
    fun parse(text: String): Trading {
        val root = JSONObject(text)
        val books = objects(root.optJSONArray("books")).map { book ->
            Book(
                name = book.getString("name"),
                benchmarkName = book.getString("benchmarkName"),
                comparedWithMoneyIn = book.optBoolean("comparedWithMoneyIn"),
                points = objects(book.optJSONArray("points")).map {
                    BookPoint(it.getString("date"), it.getDouble("equity"), it.getDouble("benchmark"))
                },
                note = book.optString("note"),
            )
        }.filter { it.points.isNotEmpty() }
        val lastRun = root.optJSONObject("lastRun")?.let {
            LastRun(it.getString("startedAt"), strings(it.optJSONArray("failed")))
        }
        val autopilot = root.optJSONObject("autopilot")?.let { json ->
            Autopilot(
                helperSeen = json.optBoolean("helperSeen"),
                lines = strings(json.optJSONArray("lines")),
                checkedAt = if (json.isNull("checkedAt")) null else json.optLong("checkedAt"),
                lastResult = json.optString("lastResult"),
                pending = json.optJSONObject("pending")?.let { AutopilotRequest(it.getString("wanted"), it.getLong("at")) },
            )
        }
        val claudeUsage = root.optJSONObject("claudeUsage")?.let {
            ClaudeUsage(window(it.optJSONObject("fiveHour")), window(it.optJSONObject("sevenDay")), it.getLong("savedAt"))
        }
        return Trading(root.optBoolean("found"), books, lastRun, autopilot, claudeUsage)
    }

    private fun window(json: JSONObject?): UsageWindow? =
        json?.let { UsageWindow(it.getDouble("usedPercent"), it.getLong("resetsAt")) }

    private fun objects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else (0 until array.length()).map { array.getJSONObject(it) }

    private fun strings(array: JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).map { array.getString(it) }
}
