package com.alexgu.alexfocus

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject

/** One set of one exercise: the weight in pounds and how many times it was lifted. */
data class LiftSet(val weight: Double, val reps: Int)

data class LiftExercise(val name: String, val sets: List<LiftSet>)

/** One visit to the gym. `uploaded` is true once the server has this version of it. */
data class Workout(val id: String, val startedAt: Long, val exercises: List<LiftExercise>, val uploaded: Boolean = false) {
    val setCount: Int get() = exercises.sumOf { it.sets.size }
}

object LiftMath {
    /** The sets of this exercise the last time it was done, newest workout first; empty if never. */
    fun lastSets(workouts: List<Workout>, exercise: String): List<LiftSet> =
        workouts.sortedByDescending { it.startedAt }
            .firstNotNullOfOrNull { workout -> workout.exercises.firstOrNull { it.name == exercise }?.sets?.takeIf { it.isNotEmpty() } }
            .orEmpty()

    /** What to fill in for set number `index` (from 0): the same set last time, or the last one before it. */
    fun suggestion(current: List<LiftSet>, previous: List<LiftSet>, index: Int): LiftSet? =
        previous.getOrNull(index) ?: current.lastOrNull() ?: previous.lastOrNull()

    fun best(workouts: List<Workout>, exercise: String): LiftSet? =
        workouts.flatMap { it.exercises }.filter { it.name == exercise }.flatMap { it.sets }
            .maxWithOrNull(compareBy<LiftSet> { it.weight }.thenBy { it.reps })

    /** The heaviest weight of each workout that had this exercise, oldest first, for the progress chart. */
    fun progress(workouts: List<Workout>, exercise: String): List<Double> =
        workouts.sortedBy { it.startedAt }.mapNotNull { workout ->
            workout.exercises.filter { it.name == exercise }.flatMap { it.sets }.maxOfOrNull { it.weight }
        }

    fun day(workout: Workout, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(workout.startedAt).atZone(zone).toLocalDate()

    fun weightText(weight: Double): String = if (weight % 1.0 == 0.0) weight.toInt().toString() else weight.toString()
}

object LiftJson {
    fun toJson(workout: Workout): JSONObject =
        JSONObject()
            .put("id", workout.id)
            .put("startedAt", workout.startedAt)
            .put("uploaded", workout.uploaded)
            .put(
                "exercises",
                JSONArray(
                    workout.exercises.map { exercise ->
                        JSONObject().put("name", exercise.name).put(
                            "sets",
                            JSONArray(exercise.sets.map { JSONObject().put("weight", it.weight).put("reps", it.reps) }),
                        )
                    },
                ),
            )

    fun parse(json: JSONObject): Workout =
        Workout(
            id = json.getString("id"),
            startedAt = json.getLong("startedAt"),
            uploaded = json.optBoolean("uploaded"),
            exercises = objects(json.getJSONArray("exercises")).map { exercise ->
                LiftExercise(
                    exercise.getString("name"),
                    objects(exercise.getJSONArray("sets")).map { LiftSet(it.getDouble("weight"), it.getInt("reps")) },
                )
            },
        )

    private fun objects(array: JSONArray): List<JSONObject> = (0 until array.length()).map { array.getJSONObject(it) }
}
