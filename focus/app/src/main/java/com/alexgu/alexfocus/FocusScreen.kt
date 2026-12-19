package com.alexgu.alexfocus

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlinx.coroutines.delay

private val QUICK_MINUTES = listOf(15, 25, 45, 60)
private const val STEP_MINUTES = 5
private const val FOCUS_DAYS_SHOWN = 14

@Composable
fun FocusScreen(resumeCount: Int) {
    val context = LocalContext.current
    val app = context.focusApp
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(250)
        }
    }
    val active = app.active.get()
    val permissionsReady = remember(resumeCount, active) { Permissions.allGranted(context) }
    val todaySeconds = remember(active, now / 60_000) { app.sessions.secondsOn(LocalDate.now()) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (active != null) {
            RunningCard(active, now)
        } else {
            if (!permissionsReady) PermissionsCard(resumeCount)
            var strict by remember { mutableStateOf(app.rules.strict) }
            val strictReady = remember(resumeCount, strict) { !strict || Permissions.strictModeGranted(context) }
            StartCard(
                blockedReason = when {
                    !permissionsReady -> "Turn on the three permissions above first."
                    !strictReady -> "Strict mode needs the Accessibility permission below, or switch it off."
                    else -> null
                },
            )
            RulesCard(resumeCount, strict) {
                strict = it
                app.rules.strict = it
            }
        }
        SectionCard("Focus today") {
            BigNumber(DashboardMath.formatDuration(todaySeconds))
            val streak = app.rules.streak
            Secondary("Streak: $streak ${if (streak == 1) "timer" else "timers"} finished in a row.")
            FocusBars(DashboardMath.focusByDay(app.sessions.all(), FOCUS_DAYS_SHOWN, now), LocalDate.now())
        }
    }
}

@Composable
private fun StartCard(blockedReason: String?) {
    val context = LocalContext.current
    var minutes by rememberSaveable { mutableIntStateOf(25) }
    var length by rememberSaveable { mutableStateOf(Length.TIMER) }
    var blocking by rememberSaveable { mutableStateOf(Blocking.EVERYTHING) }
    SectionCard("Start Focus mode") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeChoice("Everything", selected = blocking == Blocking.EVERYTHING, modifier = Modifier.weight(1f)) {
                blocking = Blocking.EVERYTHING
            }
            ModeChoice("No socials", selected = blocking == Blocking.SOCIALS, modifier = Modifier.weight(1f)) {
                blocking = Blocking.SOCIALS
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeChoice("Timer", selected = length == Length.TIMER, modifier = Modifier.weight(1f)) { length = Length.TIMER }
            ModeChoice("Pomodoro", selected = length == Length.POMODORO, modifier = Modifier.weight(1f)) { length = Length.POMODORO }
            ModeChoice("Until I end", selected = length == Length.UNTIL_I_END, modifier = Modifier.weight(1f)) {
                length = Length.UNTIL_I_END
            }
        }
        if (length == Length.TIMER) TimerChoice(minutes) { minutes = it }
        val untilIEnd = length == Length.UNTIL_I_END
        FilledButton(
            "Start Focus",
            onClick = {
                when (length) {
                    Length.TIMER -> FocusController.start(context, minutes, blocking)
                    Length.POMODORO -> FocusController.startPomodoro(context, blocking)
                    Length.UNTIL_I_END -> FocusController.startOpenEnded(context, blocking)
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = blockedReason == null,
        )
        Secondary(
            when {
                blockedReason != null -> blockedReason
                length == Length.POMODORO ->
                    "4 rounds of ${Pomodoro.FOCUS_MINUTES} minutes, with ${Pomodoro.SHORT_BREAK_MINUTES}-minute breaks and a " +
                        "${Pomodoro.LONG_BREAK_MINUTES}-minute break at the end. ${Blocklist.coveredApps(blocking)} are covered " +
                        "during rounds and open during breaks."
                blocking == Blocking.SOCIALS && untilIEnd ->
                    "TikTok, Instagram, Substack and other social apps will be covered until you end Focus mode. Everything else works."
                blocking == Blocking.SOCIALS ->
                    "TikTok, Instagram, Substack and other social apps will be covered until the timer ends. Everything else works."
                untilIEnd -> "The home screen and other apps will be covered until you end Focus mode. Calls still work."
                else -> "The home screen and other apps will be covered until the timer ends. Calls still work."
            },
        )
    }
}

private enum class Length { TIMER, POMODORO, UNTIL_I_END }

@Composable
private fun ModeChoice(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Text(
        label,
        modifier = modifier
            .heightIn(min = 44.dp)
            .background(if (selected) colors.blue else colors.field, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        color = if (selected) Color.White else colors.label,
        fontWeight = FontWeight.SemiBold,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

/** The minutes picker for a timed session: minus and plus buttons and a few common lengths. */
@Composable
private fun TimerChoice(minutes: Int, onChange: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextLink("−", colors.blue) { onChange(FocusTimer.minutesAllowed(minutes - STEP_MINUTES)) }
            Text(
                "$minutes min",
                modifier = Modifier.weight(1f),
                color = colors.label,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            TextLink("+", colors.blue) { onChange(FocusTimer.minutesAllowed(minutes + STEP_MINUTES)) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QUICK_MINUTES.forEach { quick ->
                val selected = quick == minutes
                Text(
                    "$quick",
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .background(if (selected) colors.blue else colors.field, RoundedCornerShape(12.dp))
                        .clickable { onChange(quick) }
                        .padding(vertical = 12.dp),
                    color = if (selected) Color.White else colors.label,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun RunningCard(active: ActiveFocus, now: Long) {
    val context = LocalContext.current
    var leaveAskedAt by rememberSaveable { mutableLongStateOf(0L) }
    val shown = FocusTimer.shownSeconds(active, now)
    val elapsed = FocusTimer.elapsedSeconds(active, now)
    val rules = context.focusApp.rules
    val costsUnlock = FocusRules.usesUnlock(rules.strict, active, now)
    val mayEnd = FocusRules.mayEnd(rules.strict, active, now, rules.unlocksLeft)
    val covered = Blocklist.coveredApps(active.blocking)
    val title = when {
        active.isPomodoro -> Pomodoro.title(active)
        active.blocking == Blocking.SOCIALS -> "No socials mode is on"
        else -> "Focus mode is on"
    }
    SectionCard(title) {
        BigNumber(FocusTimer.clock(shown))
        if (active.isOpenEnded) {
            Secondary("So far. $covered are covered until you end Focus mode.")
        } else {
            LinearProgressIndicator(
                progress = { elapsed.toFloat() / active.plannedSeconds },
                modifier = Modifier.fillMaxWidth(),
                color = colors.blue,
                trackColor = colors.field,
            )
            Secondary(if (active.onBreak) "Every app is open until the break ends." else "$covered are covered until the timer ends.")
        }
        QuietButton(
            when {
                active.isPomodoro -> "End Pomodoro…"
                active.isOpenEnded -> "End Focus…"
                else -> "End early…"
            },
            onClick = { leaveAskedAt = now },
            modifier = Modifier.fillMaxWidth(),
            enabled = mayEnd,
        )
        if (rules.strict && !active.isOpenEnded && !active.onBreak) {
            Secondary(
                if (mayEnd) {
                    "Strict mode: ending early uses 1 of your ${rules.unlocksLeft} emergency unlocks."
                } else {
                    "Strict mode: no emergency unlocks left. Focus ends when the timer does."
                },
            )
        }
    }
    if (leaveAskedAt != 0L && mayEnd) {
        val waitLeft = FocusTimer.leaveSecondsLeft(leaveAskedAt, now)
        AlertDialog(
            onDismissRequest = { leaveAskedAt = 0L },
            title = { Text("End Focus mode?") },
            text = {
                Text(
                    if (active.onBreak) {
                        "Your Pomodoro will end now. The rounds you finished are already saved."
                    } else if (active.isOpenEnded) {
                        "Focus mode will end now. This session will be saved as ${DashboardMath.formatDuration(elapsed)}."
                    } else {
                        "Your timer will end now. You still have ${FocusTimer.clock(shown)} left. " +
                            "This session will be saved as ${DashboardMath.formatDuration(elapsed)}, and your streak " +
                            "goes back to 0." +
                            if (costsUnlock) " It uses 1 of your ${rules.unlocksLeft} emergency unlocks." else ""
                    },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = waitLeft == 0,
                    onClick = {
                        leaveAskedAt = 0L
                        FocusController.end(context)
                    },
                ) {
                    Text(if (waitLeft > 0) "Leave Focus ($waitLeft)" else "Leave Focus", color = if (waitLeft > 0) colors.secondary else colors.red)
                }
            },
            dismissButton = { TextButton(onClick = { leaveAskedAt = 0L }) { Text("Keep focusing", color = colors.blue) } },
        )
    }
}

/** What Focus mode needs from the phone, with a button for each one that is still off. */
@Composable
private fun PermissionsCard(resumeCount: Int) {
    val context = LocalContext.current
    val usage = remember(resumeCount) { Permissions.usageAccessGranted(context) }
    val overlay = remember(resumeCount) { Permissions.overlayGranted(context) }
    SectionCard("Before you start") {
        Secondary("Android needs your OK for three things before Alex Dashboard can cover other apps.")
        PermissionRow("Usage access", "So it can see which app is open.", usage) {
            context.startActivity(Permissions.usageAccessSettings(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        PermissionRow("Display over other apps", "So it can cover them.", overlay) {
            context.startActivity(Permissions.overlaySettings(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        NotificationsRow(resumeCount)
    }
}

@Composable
fun PermissionRow(title: String, why: String, granted: Boolean, onAllow: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.label, fontSize = 16.sp)
            Secondary(why)
        }
        if (granted) {
            Text("On", color = colors.good, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        } else {
            QuietButton("Allow", onClick = onAllow)
        }
    }
}

@Composable
private fun NotificationsRow(resumeCount: Int) {
    val context = LocalContext.current
    val granted = remember(resumeCount) { Permissions.notificationsGranted(context) }
    PermissionRow("Notifications", "So the timer shows while you focus.", granted) {
        (context as? MainActivity)?.askForNotifications()
    }
}
