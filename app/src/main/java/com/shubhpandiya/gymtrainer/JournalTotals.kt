package com.shubhpandiya.gymtrainer

import java.time.LocalDate

internal data class WorkoutVolume(val workouts: Int, val workingSets: Int)

internal fun List<Workout>.weeklyVolume(today: LocalDate): WorkoutVolume {
    val recent = filter { it.date in today.minusDays(6)..today }
    return WorkoutVolume(recent.size, recent.sumOf { workout -> workout.movements.values.sumOf { it.size } })
}

internal data class NutrientTotal(val amount: Int, val entries: Int)

internal fun List<Food>.nutrientTotal(nutrient: (Food) -> Int?): NutrientTotal? {
    val logged = mapNotNull(nutrient)
    return if (logged.isEmpty()) null else NutrientTotal(logged.sum(), logged.size)
}

internal fun restSecondsRemaining(endMillis: Long, nowMillis: Long): Long =
    ((endMillis - nowMillis + 999) / 1000).coerceAtLeast(0)
