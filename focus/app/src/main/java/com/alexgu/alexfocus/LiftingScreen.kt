package com.alexgu.alexfocus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.delay

private const val NEW_WORKOUT_AFTER_MILLISECONDS = 4 * 60 * 60 * 1000L
private val DAY_FORMAT = DateTimeFormatter.ofPattern("EEE, MMM d")

/** Today's workout: pick an exercise, log sets with last time's numbers filled in, rest, and see progress. */
@Composable
fun LiftingScreen() {
    val context = LocalContext.current
    val store = context.focusApp.lifts
    var version by remember { mutableIntStateOf(0) }
    var chosen by rememberSaveable { mutableStateOf("") }
    var newName by rememberSaveable { mutableStateOf("") }
    val exercises = remember(version) { store.exercises() }
    val workouts = remember(version) { store.workouts() }
    val now = System.currentTimeMillis()
    // A workout stays open for four hours after it started; after that the next set starts a new one.
    val current = workouts.firstOrNull { now - it.startedAt < NEW_WORKOUT_AFTER_MILLISECONDS }
    val earlier = workouts.filter { it.id != current?.id }

    fun save(workout: Workout) {
        store.save(workout)
        SyncWorker.enqueue(context)
        version += 1
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        RestCard()
        SectionCard("Exercise") {
            if (exercises.isEmpty()) Secondary("Your list is empty. Add your first exercise below.")
            exercises.forEach { name ->
                if (name == chosen) {
                    FilledButton(name, onClick = { chosen = "" }, modifier = Modifier.fillMaxWidth())
                } else {
                    QuietButton(name, onClick = { chosen = name }, modifier = Modifier.fillMaxWidth())
                }
            }
            TextInput(newName, { newName = it.take(60) }, "New exercise, e.g. Bench press")
            QuietButton("Add to my list", enabled = newName.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
                store.addExercise(newName)
                chosen = newName.trim()
                newName = ""
                version += 1
            })
        }
        if (chosen.isNotEmpty()) {
            val sets = current?.exercises?.firstOrNull { it.name == chosen }?.sets.orEmpty()
            SetsCard(
                exercise = chosen,
                sets = sets,
                previous = LiftMath.lastSets(earlier, chosen),
                onChange = { changed ->
                    val base = current ?: Workout(UUID.randomUUID().toString(), now, emptyList())
                    val others = base.exercises.filter { it.name != chosen }
                    val updated = if (changed.isEmpty()) emptyList() else listOf(LiftExercise(chosen, changed))
                    save(base.copy(exercises = others + updated))
                    if (changed.size > sets.size) RestTimer.start(context)
                },
            )
            ProgressCard(chosen, workouts)
        }
        SectionCard("History") {
            val done = workouts.filter { it.setCount > 0 }
            if (done.isEmpty()) Secondary("No workouts yet. Pick an exercise and log a set.")
            done.take(10).forEach { workout ->
                Text(LiftMath.day(workout).format(DAY_FORMAT), color = colors.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                workout.exercises.forEach { exercise ->
                    Secondary("${exercise.name}: ${exercise.sets.joinToString { "${LiftMath.weightText(it.weight)} × ${it.reps}" }}")
                }
            }
        }
    }
}

@Composable
private fun SetsCard(exercise: String, sets: List<LiftSet>, previous: List<LiftSet>, onChange: (List<LiftSet>) -> Unit) {
    val suggested = LiftMath.suggestion(sets, previous, sets.size)
    var weight by rememberSaveable(exercise, sets.size) { mutableStateOf(suggested?.let { LiftMath.weightText(it.weight) }.orEmpty()) }
    var reps by rememberSaveable(exercise, sets.size) { mutableStateOf(suggested?.reps?.toString().orEmpty()) }
    val typedWeight = weight.toDoubleOrNull()?.takeIf { it in 0.0..2000.0 }
    val typedReps = reps.toIntOrNull()?.takeIf { it in 1..200 }
    SectionCard(exercise) {
        if (previous.isNotEmpty()) {
            Secondary("Last time: ${previous.joinToString { "${LiftMath.weightText(it.weight)} × ${it.reps}" }}")
        }
        sets.forEachIndexed { index, set ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1}", Modifier.width(32.dp), color = colors.secondary, fontSize = 16.sp)
                Text("${LiftMath.weightText(set.weight)} lb × ${set.reps}", Modifier.weight(1f), color = colors.label, fontSize = 18.sp)
                TextLink("Remove", colors.red) { onChange(sets.filterIndexed { other, _ -> other != index }) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Secondary("Weight (lb)")
                TextInput(weight, { weight = it.take(7) }, "0", keyboardType = KeyboardType.Decimal)
            }
            Column(Modifier.weight(1f)) {
                Secondary("Reps")
                TextInput(reps, { reps = it.filter(Char::isDigit).take(3) }, "0", keyboardType = KeyboardType.Number)
            }
        }
        FilledButton(
            "Log set ${sets.size + 1}",
            enabled = typedWeight != null && typedReps != null,
            modifier = Modifier.fillMaxWidth(),
            onClick = { onChange(sets + LiftSet(typedWeight ?: return@FilledButton, typedReps ?: return@FilledButton)) },
        )
    }
}

@Composable
private fun RestCard() {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(RestTimer.endsAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(250)
        }
    }
    SectionCard("Rest timer") {
        val running = RestTimer.endsAt != 0L
        val seconds = if (running) ((RestTimer.endsAt - now + 999) / 1000).toInt() else RestTimer.length
        BigNumber(FocusTimer.clock(seconds))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton("−15 s", modifier = Modifier.weight(1f), onClick = {
                if (running) {
                    RestTimer.add(context, -RestTimer.STEP_SECONDS)
                } else {
                    RestTimer.length = (RestTimer.length - RestTimer.STEP_SECONDS).coerceAtLeast(RestTimer.STEP_SECONDS)
                }
            })
            QuietButton("+15 s", modifier = Modifier.weight(1f), onClick = {
                if (running) RestTimer.add(context, RestTimer.STEP_SECONDS) else RestTimer.length += RestTimer.STEP_SECONDS
            })
            QuietButton(if (running) "Skip" else "Start", modifier = Modifier.weight(1f), onClick = {
                if (running) RestTimer.stop() else RestTimer.start(context)
            })
        }
        Secondary("Starts by itself when you log a set, and chimes when it ends.")
    }
}

@Composable
private fun ProgressCard(exercise: String, workouts: List<Workout>) {
    val best = LiftMath.best(workouts, exercise) ?: return
    val progress = LiftMath.progress(workouts, exercise)
    SectionCard("Progress") {
        BigNumber("${LiftMath.weightText(best.weight)} lb")
        Secondary("Your heaviest ${exercise.lowercase()}, for ${best.reps} ${if (best.reps == 1) "rep" else "reps"}.")
        if (progress.size > 1) {
            LineChart(progress.map { it.toInt() }, height = 88.dp, tint = true)
            Secondary("Heaviest weight in each workout, oldest to newest.")
        }
    }
}
