package com.alexgu.alexfocus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ZETAMAC_SCORES_SHOWN = 20
private val CHESS_MODES = listOf("rapid" to "Rapid", "blitz" to "Blitz", "bullet" to "Bullet", "daily" to "Daily")

/** What a row's Remove button is about to remove, waiting for Alex to confirm. */
private data class Removal(val what: String, val action: () -> Unit)

@Composable
fun DashboardScreen(page: Page, resumeCount: Int, loginVersion: Int, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val app = context.focusApp
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<Dashboard?>(null) }
    var loadError by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var chessChecked by remember { mutableStateOf(false) }
    var refreshingChess by remember { mutableStateOf(false) }
    var busyKey by remember { mutableStateOf<String?>(null) }
    var removal by remember { mutableStateOf<Removal?>(null) }
    val messages: SnapshotStateMap<String, String> = remember { mutableStateMapOf() }

    LaunchedEffect(resumeCount, loginVersion, reload) {
        if (!app.settings.isLoggedIn) {
            data = null
            return@LaunchedEffect
        }
        loading = true
        loadError = ""
        try {
            data = withContext(Dispatchers.IO) { app.settings.client().dashboard() }
        } catch (problem: Exception) {
            loadError = ServerClient.describe(problem)
        }
        loading = false
    }

    /** Asks chess.com (through the server) for the newest ratings. Called once per visit and by the Refresh button. */
    fun refreshChess() {
        scope.launch {
            refreshingChess = true
            messages["chess"] = ""
            try {
                data = withContext(Dispatchers.IO) { app.settings.client().refreshChess() }
            } catch (problem: Exception) {
                messages["chess"] = ServerClient.describe(problem)
            }
            refreshingChess = false
        }
    }

    LaunchedEffect(data?.chess?.username) {
        if (data?.chess?.username != null && !chessChecked) {
            chessChecked = true
            refreshChess()
        }
    }

    /** Runs a change on the server, shows a problem under the card it came from, and reloads. */
    fun act(key: String, work: () -> Unit) {
        busyKey = key
        messages[key] = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO) { work() }
                reload += 1
            } catch (problem: Exception) {
                messages[key] = ServerClient.describe(problem)
            } finally {
                busyKey = null
            }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val shown = data
        when {
            !app.settings.isLoggedIn -> SectionCard("Dashboard") {
                Secondary("Log in to your server in Settings to see your focus time, job applications, Zetamac scores and chess rating.")
                FilledButton("Open Settings", onClick = onOpenSettings, modifier = Modifier.fillMaxWidth())
            }
            shown == null -> SectionCard("Dashboard") {
                if (loading) Secondary("Loading…") else Secondary(loadError.ifEmpty { "Nothing to show yet." })
                if (!loading) QuietButton("Try again", onClick = { reload += 1 }, modifier = Modifier.fillMaxWidth())
            }
            else -> {
                if (loadError.isNotEmpty()) SectionCard("Offline") { ErrorLine(loadError) }
                val now = System.currentTimeMillis()
                if (page == Page.Jobs) JobsCard(shown.jobs, now, busyKey == "jobs", messages["jobs"].orEmpty(),
                    onAdd = { company, role -> act("jobs") { app.settings.client().addJob(company, role) } },
                    onRemove = { job ->
                        removal = Removal("the application to ${job.company}") { act("jobs") { app.settings.client().deleteJob(job.id) } }
                    })
                if (page == Page.Zetamac) ZetamacCard(shown.zetamac, now, busyKey == "zetamac", messages["zetamac"].orEmpty(),
                    onAdd = { score -> act("zetamac") { app.settings.client().addZetamac(score) } },
                    onRemove = { entry ->
                        removal = Removal("the score ${entry.score}") { act("zetamac") { app.settings.client().deleteZetamac(entry.id) } }
                    })
                if (page == Page.Chess) ChessCard(shown.chess, refreshingChess, busyKey == "chess", messages["chess"].orEmpty(),
                    onSaveName = { name ->
                        act("chess") {
                            app.settings.client().setChessUsername(name)
                        }
                        chessChecked = false
                    },
                    onRefresh = ::refreshChess)
            }
        }
    }

    removal?.let { pending ->
        AlertDialog(
            onDismissRequest = { removal = null },
            title = { Text("Remove ${pending.what}?") },
            confirmButton = {
                TextButton(onClick = { removal = null; pending.action() }) { Text("Remove", color = colors.red) }
            },
            dismissButton = { TextButton(onClick = { removal = null }) { Text("Keep it", color = colors.blue) } },
        )
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, color = colors.label, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Secondary(label)
    }
}

@Composable
private fun RemovableRow(main: String, whenText: String, removeLabel: String, onRemove: () -> Unit) {
    HorizontalDivider(color = colors.separator)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(main, color = colors.label, fontSize = 16.sp)
            Secondary(whenText)
        }
        TextLink(removeLabel, colors.red, onRemove)
    }
}

@Composable
private fun JobsCard(
    jobs: List<Job>,
    now: Long,
    busy: Boolean,
    message: String,
    onAdd: (String, String) -> Unit,
    onRemove: (Job) -> Unit,
) {
    var company by rememberSaveable { mutableStateOf("") }
    var role by rememberSaveable { mutableStateOf("") }
    SectionCard("Job applications") {
        Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Stat(jobs.size.toString(), "total")
            Stat(DashboardMath.jobsThisWeek(jobs, now).toString(), "this week")
        }
        TextInput(company, { company = it }, "Company")
        TextInput(role, { role = it }, "Role (optional)")
        FilledButton("Add", enabled = !busy && company.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
            onAdd(company, role)
            company = ""
            role = ""
        })
        ErrorLine(message)
        if (jobs.isEmpty()) Secondary("No applications yet. Add one above after you apply.")
        jobs.take(10).forEach { job ->
            RemovableRow(
                main = if (job.role.isBlank()) job.company else "${job.company}: ${job.role}",
                whenText = DashboardMath.friendlyDay(job.appliedAt, now),
                removeLabel = "Remove",
                onRemove = { onRemove(job) },
            )
        }
    }
}

@Composable
private fun ZetamacCard(
    scores: List<ZetamacScore>,
    now: Long,
    busy: Boolean,
    message: String,
    onAdd: (Int) -> Unit,
    onRemove: (ZetamacScore) -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf("") }
    val summary = DashboardMath.zetamacSummary(scores)
    val recent = DashboardMath.recentZetamac(scores, ZETAMAC_SCORES_SHOWN)
    SectionCard("Zetamac") {
        if (summary == null) {
            Secondary("No scores yet. Play a round, then add your score here.")
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Stat(summary.best.toString(), "best")
                Stat(summary.last.toString(), "last")
                Stat(summary.averageOfLastFive.toString(), "average of last 5")
            }
            LineChart(recent, height = 88.dp, tint = true)
        }
        TextInput(typed, { typed = it.filter(Char::isDigit).take(4) }, "Score", keyboardType = KeyboardType.Number)
        FilledButton("Add score", enabled = !busy && typed.isNotEmpty(), modifier = Modifier.fillMaxWidth(), onClick = {
            onAdd(typed.toInt())
            typed = ""
        })
        ErrorLine(message)
        scores.take(5).forEach { entry ->
            RemovableRow(entry.score.toString(), DashboardMath.friendlyDay(entry.playedAt, now), "Remove") { onRemove(entry) }
        }
    }
}

@Composable
private fun ChessCard(
    chess: Chess,
    refreshing: Boolean,
    busy: Boolean,
    message: String,
    onSaveName: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    var name by rememberSaveable(chess.username) { mutableStateOf(chess.username.orEmpty()) }
    val shown = CHESS_MODES.filter { it.first in chess.ratings }
    SectionCard("Chess.com rating") {
        when {
            chess.username == null ->
                Secondary("Enter your chess.com username to see your ratings here. It is a public name, not a password.")
            shown.isEmpty() -> Secondary(if (refreshing) "Checking chess.com…" else "No ratings yet. Press Refresh.")
            else -> shown.forEach { (mode, label) ->
                val rating = chess.ratings.getValue(mode)
                val series = DashboardMath.ratingSeries(chess.history, mode)
                val moved = DashboardMath.ratingChange(series)
                Column(
                    Modifier.fillMaxWidth().background(colors.field, RoundedCornerShape(14.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Secondary(label)
                    Text(rating.rating.toString(), color = colors.label, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Text(
                        (if (series.size < 2) "tracking starts today" else "${if (moved > 0) "+" else ""}$moved since ${series.first().day}") +
                            (rating.best?.let { " · best $it" } ?: ""),
                        color = if (moved > 0) colors.good else if (moved < 0) colors.red else colors.secondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (series.size > 1) LineChart(series.map { it.rating }, height = 44.dp)
                }
            }
        }
        TextInput(name, { name = it }, "chess.com username")
        FilledButton(
            if (chess.username == null) "Save" else "Change",
            enabled = !busy && name.isNotBlank() && name.trim() != chess.username,
            modifier = Modifier.fillMaxWidth(),
            onClick = { onSaveName(name.trim()) },
        )
        if (chess.username != null) {
            QuietButton(if (refreshing) "Checking…" else "Refresh", enabled = !refreshing, onClick = onRefresh, modifier = Modifier.fillMaxWidth())
        }
        ErrorLine(message)
    }
}
