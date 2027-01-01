package com.shubhpandiya.gymtrainer

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class JournalTotalsTest {
    @Test fun restRoundsUpUntilTheDeadlineAndDoesNotGoNegative() {
        assertEquals(2L, restSecondsRemaining(5_000, 3_999))
        assertEquals(1L, restSecondsRemaining(5_000, 4_000))
        assertEquals(1L, restSecondsRemaining(5_000, 4_999))
        assertEquals(0L, restSecondsRemaining(5_000, 5_000))
        assertEquals(0L, restSecondsRemaining(5_000, 6_001))
    }

    @Test fun weeklyVolumeCountsSetsAcrossMovementsWithinInclusiveDateBounds() {
        val today = LocalDate.of(2027, 1, 2)
        val set = SetEntry(12, 0.0, 3)
        val workouts = listOf(
            Workout("Today", today, mapOf("row" to listOf(set, set), "plank" to listOf(set))),
            Workout("First day", today.minusDays(6), mapOf("pushup" to listOf(set))),
            Workout("Too old", today.minusDays(7), mapOf("row" to listOf(set))),
            Workout("Future", today.plusDays(1), mapOf("row" to listOf(set)))
        )
        assertEquals(WorkoutVolume(2, 4), workouts.weeklyVolume(today))
        assertEquals(WorkoutVolume(0, 0), emptyList<Workout>().weeklyVolume(today))
    }

    @Test fun nutrientTotalsCountExplicitZeroButDoNotCountMissingValues() {
        val foods = listOf(Food("Dal", 24, 450), Food("Rice", null, 250), Food("Tea", 0, null))
        assertEquals(NutrientTotal(24, 2), foods.nutrientTotal(Food::protein))
        assertEquals(NutrientTotal(700, 2), foods.nutrientTotal(Food::calories))
        assertNull(listOf(Food("Toast", null, null)).nutrientTotal(Food::protein))
    }
}
