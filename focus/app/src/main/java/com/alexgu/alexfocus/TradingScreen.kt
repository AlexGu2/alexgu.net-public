package com.alexgu.alexfocus

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val REFRESH_MILLISECONDS = 60_000L
private const val WAITING_REFRESH_MILLISECONDS = 10_000L

/**
 * The Trading tab: the same as the website's Trading tab. The research autopilot's switch, the last daily run, and
 * each paper book against its benchmark. Everything comes from /api/trading; the switch only leaves a request that
 * a helper on the PC carries out within a minute.
 */
@Composable
fun TradingScreen(resumeCount: Int, loginVersion: Int, onOpenSettings: () -> Unit) {
    val app = LocalContext.current.focusApp
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<Trading?>(null) }
    var loadError by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var asking by remember { mutableStateOf<String?>(null) }
    var switchError by remember { mutableStateOf("") }

    LaunchedEffect(resumeCount, loginVersion, reload) {
        if (!app.settings.isLoggedIn) {
            data = null
            return@LaunchedEffect
        }
        while (true) {
            loading = true
            try {
                data = withContext(Dispatchers.IO) { app.settings.client().trading() }
                loadError = ""
            } catch (problem: Exception) {
                loadError = ServerClient.describe(problem)
            }
            loading = false
            // While a switch request waits for the PC, look again sooner, so the result shows up quickly.
            delay(if (data?.autopilot?.pending != null) WAITING_REFRESH_MILLISECONDS else REFRESH_MILLISECONDS)
        }
    }

    fun sendSwitch(wanted: String) {
        asking = null
        switchError = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO) { app.settings.client().switchAutopilot(wanted) }
            } catch (problem: Exception) {
                switchError = ServerClient.describe(problem)
            }
            reload += 1
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val shown = data
        when {
            !app.settings.isLoggedIn -> SectionCard("Trading") {
                Secondary("Log in to your server in Settings to see the paper books and the research autopilot.")
                FilledButton("Open Settings", onClick = onOpenSettings, modifier = Modifier.fillMaxWidth())
            }
            shown == null -> SectionCard("Trading") {
                if (loading) Secondary("Loading…") else Secondary(loadError.ifEmpty { "Nothing to show yet." })
                if (!loading) QuietButton("Try again", onClick = { reload += 1 }, modifier = Modifier.fillMaxWidth())
            }
            !shown.found -> SectionCard("Trading") {
                Secondary("No data yet: the server did not find the trading project's files.")
            }
            else -> {
                if (loadError.isNotEmpty()) SectionCard("Offline") { ErrorLine(loadError) }
                AutopilotCard(shown.autopilot, asking, switchError, onAsk = { asking = it }, onSend = ::sendSwitch)
                UsageCard(shown.claudeUsage)
                RunCard(shown.lastRun)
                if (shown.books.isEmpty()) SectionCard("Paper books") { Secondary("No paper books yet.") }
                shown.books.forEach { BookCard(it) }
                Secondary(
                    "A few weeks of paper trading prove nothing either way.",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun NumberRow(label: String, value: String, sign: Int = 0) {
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = colors.label, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(
            value,
            color = when (sign) {
                1 -> colors.good
                -1 -> colors.red
                else -> colors.secondary
            },
            fontSize = 16.sp,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun AutopilotCard(
    autopilot: Autopilot?,
    asking: String?,
    error: String,
    onAsk: (String?) -> Unit,
    onSend: (String) -> Unit,
) {
    SectionCard("Research autopilot") {
        if (autopilot == null) {
            Secondary("The switch is not set up on this server.")
            return@SectionCard
        }
        if (!autopilot.helperSeen) {
            Secondary("The helper on the PC has not reported yet. Run setup-autopilot-helper.cmd there once.")
        } else {
            NumberRow("Now", if (autopilot.isOn) "On" else "Off")
            Secondary(autopilot.lines.joinToString(" "))
            autopilot.checkedAt?.let { NumberRow("Checked", DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))) }
            if (autopilot.lastResult.isNotEmpty()) Secondary("Last switch: ${autopilot.lastResult}")
        }
        val pending = autopilot.pending
        if (pending != null) {
            Secondary("Waiting for the PC to turn it ${pending.wanted} (up to a minute).")
            return@SectionCard
        }
        val wanted = if (autopilot.isOn) "off" else "on"
        if (asking == wanted) {
            Secondary(
                if (wanted == "on") {
                    "Turn the autopilot on? It runs a research round every 5 hours on your Claude plan until you turn it off."
                } else {
                    "Turn the autopilot off? A round that is running now is stopped."
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledButton("Yes, turn it $wanted", onClick = { onSend(wanted) })
                QuietButton("Cancel", onClick = { onAsk(null) })
            }
        } else {
            FilledButton(if (autopilot.isOn) "Turn off…" else "Turn on…", onClick = { onAsk(wanted) })
        }
        ErrorLine(error)
    }
}

/** Claude plan usage: the 5-hour and weekly limits, as Claude Code's status line last reported them on the PC. */
@Composable
private fun UsageCard(usage: ClaudeUsage?) {
    SectionCard("Claude usage") {
        if (usage == null) {
            Secondary("No usage saved yet. It appears after you next use Claude Code on the PC.")
            return@SectionCard
        }
        val now = System.currentTimeMillis()
        listOf("5-hour limit" to usage.fiveHour, "Weekly limit" to usage.sevenDay).forEach { (label, window) ->
            if (window == null) return@forEach
            // A window whose reset time has passed has started over; the saved percent no longer applies.
            if (window.resetsAt <= now) {
                NumberRow(label, "Reset since")
                return@forEach
            }
            NumberRow(label, "${Math.round(window.usedPercent)}% used", sign = if (window.usedPercent >= 90) -1 else 0)
            val resets = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(window.resetsAt))
            Secondary("Resets $resets (${TradingMath.until(window.resetsAt, now)})")
        }
        Secondary(
            "Updated ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(usage.savedAt))}. " +
                "It refreshes while Claude Code is open on the PC.",
        )
    }
}

@Composable
private fun RunCard(lastRun: LastRun?) {
    SectionCard("Daily run") {
        if (lastRun == null) {
            Secondary("No daily run logged yet.")
            return@SectionCard
        }
        NumberRow("Last run started", lastRun.startedAt.replace("T", " "))
        if (lastRun.failed.isEmpty()) {
            NumberRow("Problems", "None")
        } else {
            NumberRow("Problems", "${lastRun.failed.size} FAILED", sign = -1)
            lastRun.failed.forEach { Text(it, color = colors.red, fontSize = 14.sp) }
        }
    }
}

@Composable
private fun BookCard(book: Book) {
    val summary = TradingMath.summary(book)
    val first = book.points.first()
    SectionCard(book.name) {
        Text(TradingMath.dollars(summary.last.equity), color = colors.label, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        if (book.comparedWithMoneyIn) {
            NumberRow("Money put in", TradingMath.dollars(summary.last.benchmark))
            NumberRow("Gain on money put in", TradingMath.percent(summary.bookReturn), TradingMath.sign(summary.bookReturn))
        } else {
            NumberRow("Return since ${first.date}", TradingMath.percent(summary.bookReturn), TradingMath.sign(summary.bookReturn))
            NumberRow(book.benchmarkName, TradingMath.percent(summary.benchmarkReturn), TradingMath.sign(summary.benchmarkReturn))
            NumberRow("Difference", TradingMath.percent(summary.difference), TradingMath.sign(summary.difference))
        }
        Secondary("${if (book.comparedWithMoneyIn) "Value" else "Equity"} (blue) vs ${book.benchmarkName} (grey)")
        BookChart(book)
        Row(Modifier.fillMaxWidth()) {
            Text(first.date, color = colors.secondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(summary.last.date, color = colors.secondary, fontSize = 12.sp)
        }
        if (book.note.isNotEmpty()) Secondary("Latest note: ${book.note}")
    }
}

/** The book (blue) and its comparison (grey, dashed) on one scale, the comparison rescaled to start where the book did. */
@Composable
private fun BookChart(book: Book) {
    val blue = colors.blue
    val grey = colors.secondary
    val scale = if (book.comparedWithMoneyIn) 1.0 else book.points.first().equity / book.points.first().benchmark
    val equity = book.points.map { it.equity }
    val benchmark = book.points.map { it.benchmark * scale }
    Canvas(Modifier.fillMaxWidth().height(140.dp)) {
        val pad = 8.dp.toPx()
        val low = minOf(equity.min(), benchmark.min())
        val span = (maxOf(equity.max(), benchmark.max()) - low).takeIf { it > 0 } ?: 1.0
        fun point(index: Int, value: Double) = Offset(
            if (book.points.size == 1) size.width / 2 else pad + index * (size.width - 2 * pad) / (book.points.size - 1),
            (size.height - pad - (value - low) / span * (size.height - 2 * pad)).toFloat(),
        )
        fun drawSeries(values: List<Double>, color: Color, dashed: Boolean) {
            if (values.size == 1) {
                drawCircle(color, radius = 4.dp.toPx(), center = point(0, values[0]))
                return
            }
            val path = Path().apply {
                values.forEachIndexed { index, value ->
                    val at = point(index, value)
                    if (index == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y)
                }
            }
            drawPath(
                path,
                color,
                style = Stroke(
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())) else null,
                ),
            )
        }
        drawSeries(benchmark, grey, dashed = true)
        drawSeries(equity, blue, dashed = false)
    }
}
