package com.alexgu.alexfocus

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Alex's exercise list and every workout, kept in a file on the phone so logging works with no signal. */
class LiftStore(private val file: File) {
    private data class Saved(val exercises: List<String>, val workouts: List<Workout>)

    @Synchronized
    fun exercises(): List<String> = read().exercises

    /** Newest first. */
    @Synchronized
    fun workouts(): List<Workout> = read().workouts.sortedByDescending { it.startedAt }

    @Synchronized
    fun addExercise(name: String) {
        val saved = read()
        val trimmed = name.trim()
        if (trimmed.isEmpty() || saved.exercises.any { it.equals(trimmed, ignoreCase = true) }) return
        write(saved.copy(exercises = saved.exercises + trimmed))
    }

    /** Saves a new or changed workout; a changed one is sent to the server again. */
    @Synchronized
    fun save(workout: Workout) {
        val saved = read()
        write(saved.copy(workouts = saved.workouts.filter { it.id != workout.id } + workout.copy(uploaded = false)))
    }

    /** Marks a workout sent, unless it has changed since it was sent. */
    @Synchronized
    fun markUploaded(sent: Workout) {
        val saved = read()
        write(saved.copy(workouts = saved.workouts.map { if (it == sent) it.copy(uploaded = true) else it }))
    }

    private fun read(): Saved {
        if (!file.exists()) return Saved(emptyList(), emptyList())
        // A file that cannot be read throws rather than being treated as empty, which would overwrite the history.
        val root = JSONObject(file.readText())
        val exercises = root.getJSONArray("exercises")
        val workouts = root.getJSONArray("workouts")
        return Saved(
            (0 until exercises.length()).map { exercises.getString(it) },
            (0 until workouts.length()).map { LiftJson.parse(workouts.getJSONObject(it)) },
        )
    }

    private fun write(saved: Saved) {
        val root = JSONObject()
            .put("exercises", JSONArray(saved.exercises))
            .put("workouts", JSONArray(saved.workouts.map(LiftJson::toJson)))
        // Write a new file and swap it in, so a crash half way never leaves a broken file.
        val temporary = File(file.parentFile, file.name + ".new")
        temporary.writeText(root.toString())
        if (!temporary.renameTo(file)) {
            file.delete()
            check(temporary.renameTo(file)) { "Could not save the workouts." }
        }
    }
}
