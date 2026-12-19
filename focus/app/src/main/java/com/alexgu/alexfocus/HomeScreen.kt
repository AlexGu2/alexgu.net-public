package com.alexgu.alexfocus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One card per tool with its headline number. Tapping a card opens that tool. */
@Composable
fun HomeScreen(resumeCount: Int, loginVersion: Int, onOpen: (Page) -> Unit) {
    val app = LocalContext.current.focusApp
    var dashboard by remember { mutableStateOf<Dashboard?>(null) }
    var trading by remember { mutableStateOf<Trading?>(null) }
    var problem by remember { mutableStateOf("") }
    LaunchedEffect(resumeCount, loginVersion) {
        if (!app.settings.isLoggedIn) return@LaunchedEffect
        try {
            dashboard = withContext(Dispatchers.IO) { app.settings.client().dashboard() }
            trading = withContext(Dispatchers.IO) { app.settings.client().trading() }
            problem = ""
        } catch (failure: Exception) {
            problem = ServerClient.describe(failure)
        }
    }
    val todaySeconds = remember(resumeCount) { app.sessions.secondsOn(LocalDate.now()) }
    val lastWorkout = remember(resumeCount) { app.lifts.workouts().firstOrNull { it.setCount > 0 } }
    val waiting = if (app.settings.isLoggedIn) "Loading…" else "Log in under Settings to see this."

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ErrorLine(problem)
        HomeCard(Page.Focus, onOpen, DashboardMath.formatDuration(todaySeconds), "focused today · streak ${app.rules.streak}")
        HomeCard(
            Page.Lifting,
            onOpen,
            lastWorkout?.let { "${it.setCount} sets" } ?: "No lifts yet",
            lastWorkout?.let { workout -> "${LiftMath.day(workout)}: ${workout.exercises.joinToString { it.name }}" } ?: "Tap to log your first set.",
        )
        HomeCard(
            Page.Trading,
            onOpen,
            trading?.autopilot?.let { if (it.isOn) "Autopilot on" else "Autopilot off" } ?: "Trading",
            trading?.let { "${it.books.size} paper books" } ?: waiting,
        )
        val jobs = dashboard?.jobs
        HomeCard(
            Page.Jobs,
            onOpen,
            jobs?.size?.toString() ?: "–",
            jobs?.let { "applications · ${DashboardMath.jobsThisWeek(it, System.currentTimeMillis())} this week" } ?: waiting,
        )
        val zetamac = dashboard?.let { DashboardMath.zetamacSummary(it.zetamac) }
        HomeCard(
            Page.Zetamac,
            onOpen,
            zetamac?.best?.toString() ?: "–",
            zetamac?.let { "best · last ${it.last}" } ?: if (dashboard == null) waiting else "No scores yet.",
        )
        val rating = dashboard?.chess?.ratings?.entries?.firstOrNull()
        HomeCard(
            Page.Chess,
            onOpen,
            rating?.value?.rating?.toString() ?: "–",
            rating?.let { "${it.key} rating" } ?: if (dashboard == null) waiting else "Tap to set up.",
        )
    }
}

@Composable
private fun HomeCard(page: Page, onOpen: (Page) -> Unit, headline: String, detail: String) {
    SectionCard("${page.title} ›", Modifier.clickable { onOpen(page) }) {
        BigNumber(headline)
        Secondary(detail)
    }
}
