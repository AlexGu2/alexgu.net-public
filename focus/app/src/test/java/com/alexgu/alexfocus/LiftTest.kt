package com.alexgu.alexfocus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LiftTest {
    @get:Rule val folder = TemporaryFolder()

    private val monday = Workout("a", 1000, listOf(LiftExercise("Bench", listOf(LiftSet(135.0, 8), LiftSet(145.0, 5)))))
    private val friday = Workout("b", 2000, listOf(LiftExercise("Bench", listOf(LiftSet(140.0, 8)))))

    @Test
    fun fillsInFromTheLastWorkout() {
        val previous = LiftMath.lastSets(listOf(friday, monday), "Bench")
        assertEquals(LiftSet(140.0, 8), LiftMath.suggestion(emptyList(), previous, 0))
        // A set beyond what was done last time repeats the one just logged.
        assertEquals(LiftSet(150.0, 3), LiftMath.suggestion(listOf(LiftSet(150.0, 3)), previous, 1))
    }

    @Test
    fun findsTheBestAndTheProgress() {
        assertEquals(LiftSet(145.0, 5), LiftMath.best(listOf(friday, monday), "Bench"))
        assertEquals(listOf(145.0, 140.0), LiftMath.progress(listOf(friday, monday), "Bench"))
    }

    @Test
    fun workoutsSurviveARestartAndAChangedOneIsSentAgain() {
        val file = File(folder.root, "lifts.json")
        LiftStore(file).apply {
            addExercise(" Bench ")
            addExercise("bench")
            save(monday)
            markUploaded(monday)
        }
        val reopened = LiftStore(file)
        assertEquals(listOf("Bench"), reopened.exercises())
        assertTrue(reopened.workouts().single().uploaded)
        reopened.save(monday.copy(exercises = friday.exercises))
        assertEquals(false, reopened.workouts().single().uploaded)
    }
}
